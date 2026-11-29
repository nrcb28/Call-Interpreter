package com.callinterpreter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import com.callinterpreter.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.*

data class VoipState(
    val session:String?=null,val connected:Boolean=false,val status:String="Sin llamada",
    val interpreter:String="Sin ASR",val partial:String="",val turns:List<LiveTurn> = emptyList(),
    val replies:List<Reply> = emptyList(),val muted:Boolean=false,
    val droppedTx:Long=0,val droppedRx:Long=0,val asrResetsRx:Long=0,val asrResetsTx:Long=0,val inputDbfs:Int=-96,
    val remoteLang:String="en",val nativeLang:String="es",
    val voiceStatus:String="",val voiceBusy:Boolean=false,
    val telecomRoute:String="",val localInterpreter:String="ASR TX sin preparar",val localPartial:String="",val localTurns:List<LiveTurn> = emptyList()
)

/** Experimental app-to-app transport, owned by a visible foreground service. Never operates on a cellular call. */
class VoipController(private val context:Context,private val onTelecomReady:()->Unit={}):AutoCloseable {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val client=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val mutable=MutableStateFlow(VoipState())
    val state=mutable.asStateFlow()
    private val audio=context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    @Volatile private var current:Session?=null

    private class Session(val codec:SecureMedia,val remoteLang:String,val nativeLang:String) {
        val id=UUID.randomUUID().toString()
        val droppedTx=AtomicLong();val droppedRx=AtomicLong()
        val muted=AtomicBoolean(false);val asrEnabled=AtomicBoolean(false)
        val rx=Channel<ByteArray>(32,BufferOverflow.DROP_OLDEST,onUndeliveredElement={it.fill(0);droppedRx.incrementAndGet()})
        val playback=Channel<ByteArray>(15,BufferOverflow.DROP_OLDEST,onUndeliveredElement={it.fill(0);droppedRx.incrementAndGet()})
        val asr=Channel<AsrFrame<ByteArray>>(50,BufferOverflow.DROP_OLDEST,onUndeliveredElement={it.payload.fill(0)})
        val txAsr=Channel<AsrFrame<ShortArray>>(50,BufferOverflow.DROP_OLDEST,onUndeliveredElement={it.payload.fill(0)})
        val txAsrEnabled=AtomicBoolean(false)
        val record=AtomicReference<AudioRecord?>();val track=AtomicReference<AudioTrack?>()
        var ws:WebSocket?=null;var mediaJob:Job?=null;var joinWatchdog:Job?=null
        var focus:AudioFocusRequest?=null;var previousMode:Int?=null
        val telecomMute=AtomicBoolean(false)
        var telecom:TelecomBridge?=null
        val speech=SpeechBuffer();val voiceEpoch=AtomicLong();val voiceLock=Any()
        var speechTurn:Long?=null
        var voiceJob:Job?=null;var synth:OfflineSpeech?=null
    }

    private fun update(s:Session,transform:(VoipState)->VoipState) {
        mutable.update{if(it.session==s.id)transform(it) else it}
    }
    private fun endpoint(base:String,room:String):String {
        val uri=URI(base.trim())
        require(uri.scheme=="wss" && !uri.host.isNullOrBlank() && uri.userInfo==null &&
            uri.rawQuery==null && uri.rawFragment==null && uri.path.orEmpty() in listOf("","/"))
        return base.trim().trimEnd('/')+"/v1/rooms/"+room
    }

    fun connect(base:String,code:String,remote:String,native:String,consented:Boolean) {
        if(current!=null)return
        if(!consented || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED ||
            audio.mode!=AudioManager.MODE_NORMAL || LiveStore.state.value.session!=null){
            mutable.value=VoipState(status="Faltan autorización o micrófono disponible.");return
        }
        try {
            RoomInvite.parse(code.trim()).use { invite ->
                val request=Request.Builder().url(endpoint(base,invite.roomId))
                    .header("Authorization",invite.authorization).build()
                val s=Session(invite.codec(),remote,native)
                current=s;mutable.value=VoipState(session=s.id,status="Conectando al relay WSS…",remoteLang=remote,nativeLang=native)
                s.joinWatchdog=scope.launch{delay(125_000);if(current===s&&!state.value.connected)end("Tiempo de espera agotado; genera una nueva invitación.")}
                s.ws=client.newWebSocket(request,object:WebSocketListener(){
                    override fun onOpen(webSocket:WebSocket,response:Response) {
                        scope.launch{if(current===s)update(s){it.copy(status="Conectado al relay; esperando participante.")}}
                    }
                    override fun onMessage(webSocket:WebSocket,text:String) {
                        scope.launch {
                            if(current!==s)return@launch
                            when(text) {
                                "waiting" -> update(s){it.copy(status="Esperando al segundo participante…")}
                                "ready" -> startMedia(s)
                                "peer_left" -> end("El otro participante ha salido.")
                                else -> end("Protocolo de relay no reconocido.")
                            }
                        }
                    }
                    override fun onMessage(webSocket:WebSocket,bytes:ByteString) {
                        if(current!==s)return
                        if(bytes.size!=SecureMedia.PACKET_BYTES){scope.launch{if(current===s)end("Trama de media inválida.")};return}
                        val packet=bytes.toByteArray()
                        if(s.rx.trySend(packet).isFailure)packet.fill(0)
                    }
                    override fun onClosing(webSocket:WebSocket,code:Int,reason:String){scope.launch{if(current===s)end("Conexión cerrada.")}}
                    override fun onClosed(webSocket:WebSocket,code:Int,reason:String){scope.launch{if(current===s)end("Conexión cerrada.")}}
                    override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){scope.launch{if(current===s)end("Fallo de conexión; revisa certificado y relay.")}}
                })
            }
        } catch(e:Exception) {
            end("Endpoint WSS o código de invitación inválidos.")
        }
    }

    private fun startMedia(s:Session) {
        if(current!==s || s.mediaJob!=null)return
        s.joinWatchdog?.cancel();s.joinWatchdog=null
        val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        s.mediaJob=scope.launch {
            try {
                check(audio.mode==AudioManager.MODE_NORMAL && LiveStore.state.value.session==null)
                if(TelecomBridge.included){
                    val bridge=TelecomBridge(context);s.telecom=bridge
                    onTelecomReady()
                    check(bridge.activate(s.id,
                        {if(current===s)end("Telecom finalizó la llamada.")},
                        {muted->s.telecomMute.set(muted);if(muted)stopSpeech()},
                        {route->update(s){it.copy(telecomRoute=route)}}))
                }else{
                    val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(attrs).setOnAudioFocusChangeListener { change ->
                            if(change<0)scope.launch{if(current===s)end("Audio interrumpido por el sistema.")}
                        }.build()
                    check(audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                    s.focus=focus;s.previousMode=audio.mode
                    audio.mode=AudioManager.MODE_IN_COMMUNICATION
                }
                withContext(Dispatchers.IO){media(s,attrs)}
            } catch(e:CancellationException){throw e}
            catch(e:Exception){if(current===s)end("Llamada interrumpida por error de audio o transporte.")}
            catch(e:LinkageError){if(current===s)end("Motor nativo no compatible.")}
            finally {if(current===s)end("Llamada finalizada.")}
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun media(s:Session,attrs:AudioAttributes) {
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
        val minIn=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val minOut=AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
        check(minIn>0 && minOut>0)
        val record=AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,16000,AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,maxOf(minIn,6400))
        s.record.set(record)
        var track:AudioTrack?=null
        var aec:AcousticEchoCanceler?=null
        try {
            val output=AudioTrack.Builder().setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minOut,3200)).setTransferMode(AudioTrack.MODE_STREAM).build()
            track=output;s.track.set(output)
            check(record.state==AudioRecord.STATE_INITIALIZED && output.state==AudioTrack.STATE_INITIALIZED)
            if(AcousticEchoCanceler.isAvailable())runCatching{aec=AcousticEchoCanceler.create(record.audioSessionId);aec?.enabled=true}
            currentCoroutineContext().ensureActive()
            record.startRecording();output.play()
            check(record.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            update(s){it.copy(connected=true,status="Llamada propia activa · PCM cifrado")}
            coroutineScope {
                launch(Dispatchers.IO){
                    val samples=ShortArray(320);var lastCheck=0L;var sequence=0L;var lastMeter=0L
                    try {
                        while(isActive) {
                            val now=SystemClock.elapsedRealtime()
                            if(now-lastCheck>500){
                                check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED &&
                                    (TelecomBridge.included || audio.mode==AudioManager.MODE_IN_COMMUNICATION) &&
                                    record.activeRecordingConfiguration?.isClientSilenced!=true)
                                update(s){it.copy(droppedTx=s.droppedTx.get(),droppedRx=s.droppedRx.get())}
                                lastCheck=now
                            }
                            var offset=0
                            while(offset<samples.size && isActive){
                                val n=record.read(samples,offset,samples.size-offset,AudioRecord.READ_NON_BLOCKING)
                                if(n<0)error("Audio read failed")
                                if(n==0){delay(5);continue}
                                offset+=n
                            }
                            if(!isActive)break
                            if(now-lastMeter>=500){lastMeter=now;update(s){it.copy(inputDbfs=if(s.muted.get()||s.telecomMute.get())-96 else AudioLevel.dbfs(samples))}}
                            val frameSequence=sequence++
                            synchronized(s.voiceLock){
                                if(s.speech.active() && state.value.turns.lastOrNull()?.id!=s.speechTurn)s.speech.clear()
                                if(s.txAsrEnabled.get() && !s.muted.get() && !s.telecomMute.get() && !s.speech.active()){
                                    val copy=samples.copyOf();if(s.txAsr.trySend(AsrFrame(frameSequence,copy)).isFailure)copy.fill(0)
                                }
                                val pcm=if(s.muted.get()||s.telecomMute.get())ByteArray(640) else s.speech.next() ?: ByteArray(640).also{
                                    ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples)
                                }
                                samples.fill(0)
                                try{
                                    if(current===s){
                                        val packet=s.codec.seal(pcm)
                                        try{
                                            val ws=s.ws ?: error("No transport")
                                            if(ws.queueSize()>32_000L)s.droppedTx.incrementAndGet()
                                            else check(ws.send(packet.toByteString()))
                                        }finally{packet.fill(0)}
                                    }
                                }finally{pcm.fill(0)}
                            }
                        }
                    } finally {samples.fill(0)}
                }
                launch(Dispatchers.Default) {
                    var rejected=0;var sequence=-1L
                    for(packet in s.rx){
                        val frame=try{s.codec.open(packet)}catch(e:Exception){rejected++;s.droppedRx.incrementAndGet();null}
                            finally {packet.fill(0)}
                        if(frame==null){check(rejected<8);continue}
                        rejected=0;s.droppedRx.addAndGet(frame.gap);sequence+=frame.gap+1
                        val pcm=frame.pcm
                        if(s.asrEnabled.get()){
                            val copy=pcm.copyOf();if(s.asr.trySend(AsrFrame(sequence,copy)).isFailure)copy.fill(0)
                        }
                        if(s.playback.trySend(pcm).isFailure)pcm.fill(0)
                    }
                }
                launch(Dispatchers.IO) {
                    for(pcm in s.playback){
                        try {
                            var offset=0
                            while(offset<pcm.size && isActive){
                                val n=output.write(pcm,offset,pcm.size-offset,AudioTrack.WRITE_NON_BLOCKING)
                                if(n<0)error("Audio write failed")
                                if(n==0){delay(5);continue}
                                offset+=n
                            }
                        } finally {pcm.fill(0)}
                    }
                }
                launch(Dispatchers.Default){
                    try{localInterpreter(s)}catch(e:CancellationException){throw e}
                    catch(e:Exception){update(s){it.copy(localInterpreter="ASR TX no disponible; voz humana continúa.")}}
                    catch(e:LinkageError){update(s){it.copy(localInterpreter="ASR TX nativo incompatible.")}}
                    finally{s.txAsrEnabled.set(false);s.txAsr.cancel()}
                }
                launch(Dispatchers.Default) {
                    try {remoteInterpreter(s)}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){update(s){it.copy(interpreter="ASR no disponible; la llamada continúa.")}}
                    catch(e:LinkageError){update(s){it.copy(interpreter="ASR nativo no compatible; la llamada continúa.")}}
                    finally {s.asrEnabled.set(false);s.asr.cancel()}
                }
            }
        } finally {
            s.record.compareAndSet(record,null);s.track.set(null)
            runCatching{record.stop()};record.release()
            track?.let{runCatching{it.stop()};runCatching{it.release()}};runCatching{aec?.release()}
        }
    }

    private suspend fun localInterpreter(s:Session) {
        val models=VoskModels(context);val translator=LocalTranslation()
        if(!models.ready(s.nativeLang)||!translator.ready(s.nativeLang)||!translator.ready(s.remoteLang)){
            update(s){it.copy(localInterpreter="Prepara modelo ASR de tu idioma y modelos MT para subtítulos TX.")};return
        }
        val am=context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val power=context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val mem=android.app.ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
        if(mem.lowMemory||power.isPowerSaveMode||power.currentThermalStatus>=android.os.PowerManager.THERMAL_STATUS_SEVERE){
            update(s){it.copy(localInterpreter="ASR TX omitido por recursos; voz humana continúa.")};return
        }
        Model(models.location(s.nativeLang).absolutePath).use{model->
            Recognizer(model,16000f).use{recognizer->
                currentCoroutineContext().ensureActive()
                s.txAsrEnabled.set(true);update(s){it.copy(localInterpreter="ASR TX local; traducción de tu voz")}
                val finals=Channel<LiveTurn>(6,BufferOverflow.DROP_OLDEST,onUndeliveredElement={lost->
                    update(s){st->st.copy(localTurns=st.localTurns.map{if(it.id==lost.id)it.copy(translation="Omitida por sobrecarga.")else it})}
                })
                try{
                    coroutineScope{
                        launch(Dispatchers.IO){
                            for(turn in finals){
                                val translated=try{withTimeoutOrNull(4000){translator.translate(turn.original,s.nativeLang,s.remoteLang)}}
                                    catch(e:CancellationException){throw e}catch(e:Exception){null}
                                update(s){st->st.copy(localTurns=st.localTurns.map{if(it.id==turn.id)it.copy(translation=translated?:"Traducción no disponible.") else it})}
                            }
                        }
                        launch(Dispatchers.Default){
                            var id=0L;var lastPartial=0L;val continuity=StreamContinuity()
                            try{
                                for(packet in s.txAsr){
                                    val samples=packet.payload
                                    try{
                                        if(s.muted.get()||s.telecomMute.get()||s.speech.active()){recognizer.reset();continuity.reset();continue}
                                        if(continuity.observe(packet.sequence)){recognizer.reset();update(s){it.copy(localPartial="",asrResetsTx=continuity.resets)}}
                                        if(recognizer.acceptWaveForm(samples,samples.size)){
                                            val text=JSONObject(recognizer.result).optString("text").trim().take(4000)
                                            if(text.isNotBlank()){
                                                val turn=LiveTurn(++id,text)
                                                update(s){it.copy(localPartial="",localTurns=(it.localTurns+turn).takeLast(12))}
                                                finals.trySend(turn)
                                            }
                                        }else if(SystemClock.elapsedRealtime()-lastPartial>=350){
                                            lastPartial=SystemClock.elapsedRealtime()
                                            update(s){it.copy(localPartial=JSONObject(recognizer.partialResult).optString("partial").take(1000))}
                                        }
                                    }finally{samples.fill(0)}
                                }
                            }finally{finals.close()}
                        }
                    }
                }finally{finals.cancel()}
            }
        }
    }

    private suspend fun remoteInterpreter(s:Session) {
        val models=VoskModels(context);val translator=LocalTranslation()
        if(!models.ready(s.remoteLang)||!translator.ready(s.remoteLang)||!translator.ready(s.nativeLang)){
            update(s){it.copy(interpreter="Prepara el modelo ASR remoto y los idiomas ML Kit; voz humana disponible.")};return
        }
        Model(models.location(s.remoteLang).absolutePath).use { model ->
            Recognizer(model,16000f).use { recognizer ->
                currentCoroutineContext().ensureActive();s.asrEnabled.set(true)
                update(s){it.copy(interpreter="ASR RX local; traducción del interlocutor")}
                val finals=Channel<LiveTurn>(8,BufferOverflow.DROP_OLDEST,onUndeliveredElement={lost->
                    update(s){st->st.copy(turns=st.turns.map{if(it.id==lost.id)it.copy(translation="Omitida por sobrecarga.")else it})}
                })
                try {
                    coroutineScope {
                        launch(Dispatchers.IO){
                            for(turn in finals){
                                val translated=try{withTimeoutOrNull(4000){translator.translate(turn.original,s.remoteLang,s.nativeLang)}}
                                    catch(e:CancellationException){throw e}catch(e:Exception){null}
                                update(s){st->st.copy(turns=st.turns.map{if(it.id==turn.id)it.copy(translation=translated?:"Traducción no disponible.") else it})}
                                if(state.value.turns.lastOrNull()?.id==turn.id){
                                    val replies=mutableListOf<Reply>()
                                    for((intent,english) in ContextualReplies.english(listOfNotNull(turn.original,translated).joinToString("\n"),Tone.NEUTRAL)){
                                        try{
                                            val foreign=withTimeoutOrNull(2000){translator.translate(english,"en",s.remoteLang)}?:continue
                                            val native=withTimeoutOrNull(2000){translator.translate(english,"en",s.nativeLang)}?:continue
                                            replies.add(Reply(foreign,native,intent))
                                        }catch(e:CancellationException){throw e}catch(e:Exception){break}
                                    }
                                    update(s){if(it.turns.lastOrNull()?.id==turn.id)it.copy(replies=replies) else it}
                                }
                            }
                        }
                        launch(Dispatchers.Default){
                            var turnId=0L;var lastPartial=0L;val continuity=StreamContinuity()
                            try {
                                for(packet in s.asr){
                                    val pcm=packet.payload
                                    val samples=ShortArray(pcm.size/2)
                                    try {
                                        if(continuity.observe(packet.sequence)){recognizer.reset();update(s){it.copy(partial="",asrResetsRx=continuity.resets,replies=emptyList())}}
                                        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
                                        if(recognizer.acceptWaveForm(samples,samples.size)){
                                            val text=JSONObject(recognizer.result).optString("text").trim().take(4000)
                                            if(text.isNotBlank()){
                                                val turn=LiveTurn(++turnId,text)
                                                update(s){it.copy(partial="",turns=(it.turns+turn).takeLast(12),replies=emptyList())}
                                                finals.trySend(turn)
                                            }
                                        } else if(SystemClock.elapsedRealtime()-lastPartial>=350){
                                            lastPartial=SystemClock.elapsedRealtime()
                                            val text=JSONObject(recognizer.partialResult).optString("partial").take(1000)
                                            update(s){it.copy(partial=text)}
                                        }
                                    } finally {samples.fill(0);pcm.fill(0)}
                                }
                            } finally {finals.close()}
                        }
                    }
                } finally {finals.cancel()}
            }
        }
    }

    internal fun speakApproved(draft:SpokenDraft,provider:VoiceProvider?=null){
        val s=current?:return
        val st=state.value
        if(!st.connected||st.muted||s.telecomMute.get()||st.session!=draft.session||draft.language!=s.remoteLang||
            st.turns.lastOrNull()?.id!=draft.turn||st.voiceBusy||s.speech.active())return
        if(provider==VoiceProvider.Pocket && (draft.language!="en" || !PocketVoiceEngine.included))return
        if(provider is PrivateVoiceConfig && draft.language !in SpokenReply.privateLanguages)return
        val disclosed=SpokenReply.disclosedText(draft)?:return
        val epoch=s.voiceEpoch.incrementAndGet()
        update(s){it.copy(voiceBusy=true,voiceStatus=when(provider){null->"Preparando voz genérica local…";VoiceProvider.Pocket->"Preparando perfil vocal local…";is PrivateVoiceConfig->"Solicitando síntesis al servidor privado autorizado…"})}
        s.voiceJob=scope.launch{
            val engine=OfflineSpeech(context);s.synth=engine
            try{
                val pcm=when(provider){null->engine.render(disclosed,draft.language);VoiceProvider.Pocket->PocketVoiceEngine.render(context,disclosed);is PrivateVoiceConfig->PrivateVoiceClient().use{it.render(provider,disclosed,draft.language)}}
                try{
                    synchronized(s.voiceLock){
                        check(current===s && s.voiceEpoch.get()==epoch && !s.muted.get() && !s.telecomMute.get() &&
                            state.value.turns.lastOrNull()?.id==draft.turn)
                        s.speechTurn=draft.turn
                        s.speech.replace(pcm)
                    }
                }finally{pcm.fill(0)}
                update(s){it.copy(voiceStatus="Enviando voz sintetizada al canal propio.")}
                while(s.speech.active()&&isActive)delay(40)
                if(current===s&&s.voiceEpoch.get()==epoch)update(s){it.copy(voiceStatus=if(it.turns.lastOrNull()?.id==draft.turn)"Envío terminado." else "Envío interrumpido al cambiar el turno.")}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(current===s&&s.voiceEpoch.get()==epoch)update(s){it.copy(voiceStatus="Síntesis no disponible o contexto cambiado. No se envió un nuevo borrador.")}}
            catch(e:LinkageError){if(current===s&&s.voiceEpoch.get()==epoch)update(s){it.copy(voiceStatus="Motor vocal nativo no disponible. No se envió el borrador.")}}
            finally{
                engine.close();if(s.synth===engine)s.synth=null
                if(s.voiceEpoch.get()==epoch)update(s){it.copy(voiceBusy=false)}
            }
        }
    }
    fun stopSpeech(){
        val s=current?:return
        synchronized(s.voiceLock){s.voiceEpoch.incrementAndGet();s.speech.clear();s.speechTurn=null}
        s.voiceJob?.cancel();s.voiceJob=null;s.synth?.close()
        update(s){it.copy(voiceBusy=false,voiceStatus="Síntesis detenida; no se puede retirar audio ya enviado.")}
    }
    fun toggleMute() {
        val s=current ?: return
        val muted=!s.muted.get();s.muted.set(muted);if(muted)stopSpeech();update(s){it.copy(muted=muted,localPartial=if(muted)"" else it.localPartial)}
    }
    fun end(message:String="Llamada finalizada; contenido eliminado.") {
        val s=current
        if(s!=null)stopSpeech()
        current=null;mutable.value=VoipState(status=message)
        if(s==null)return
        s.ws?.cancel();s.joinWatchdog?.cancel();s.mediaJob?.cancel()
        s.rx.cancel();s.playback.cancel();s.asr.cancel();s.txAsr.cancel()
        s.record.get()?.let{runCatching{it.stop()}}
        s.track.get()?.let{runCatching{it.pause();it.flush();it.stop()}}
        synchronized(s.voiceLock){s.codec.close()}
        s.telecom?.close();s.telecom=null
        s.focus?.let{runCatching{audio.abandonAudioFocusRequest(it)}}
        s.previousMode?.let{if(audio.mode==AudioManager.MODE_IN_COMMUNICATION)runCatching{audio.mode=it}}
    }
    override fun close(){end();scope.cancel();client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()}
}
