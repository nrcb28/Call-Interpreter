package com.callinterpreter

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.*
import android.os.Build
import android.os.IBinder
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import org.json.JSONObject
import com.callinterpreter.core.*
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Authorized face-to-face sessions only. No cellular audio, no automatic restart.
 * A bounded queue isolates capture from decoding; translation never blocks either.
 */
class LiveInterpreterService:Service() {
    companion object {
        const val ACTION_START="com.callinterpreter.live.START"
        const val ACTION_STOP="com.callinterpreter.live.STOP"
        const val CHANNEL="live-interpreter"
        const val ID=4101
        const val EXTRA_SESSION="session"
        fun setupNotification(manager:NotificationManager) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL,"Interpretación presencial",NotificationManager.IMPORTANCE_LOW).apply{
                lockscreenVisibility=Notification.VISIBILITY_SECRET
            })
        }
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var worker:Job?=null
    private var activeId:String?=null
    private val recorder=AtomicReference<AudioRecord?>()
    private val audioManager by lazy {getSystemService(AUDIO_SERVICE) as AudioManager}
    private fun captureAllowed()=checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED &&
        audioManager.mode==AudioManager.MODE_NORMAL
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==ACTION_STOP){
            val requested=intent.getStringExtra(EXTRA_SESSION)
            if(requested!=null && requested==activeId)stopSession("Sesión detenida; contenido eliminado.")
            else if(activeId==null)stopSelf()
            return START_NOT_STICKY
        }
        if(activeId!=null)return START_NOT_STICKY
        val id=intent?.getStringExtra(EXTRA_SESSION)
        val state=LiveStore.state.value
        if(intent?.action!=ACTION_START || id==null || state.session!=id || !captureAllowed()){
            if(id!=null)LiveStore.finish(id,"No se autorizó el micrófono o hay una comunicación activa.")
            stopSelf();return START_NOT_STICKY
        }
        activeId=id
        try {
            val manager=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            setupNotification(manager)
            check(manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL).importance!=NotificationManager.IMPORTANCE_NONE)
            val stop=PendingIntent.getService(this,ID,Intent(this,LiveInterpreterService::class.java).setAction(ACTION_STOP)
                .setData(Uri.parse("callinterpreter://live/"+id)).putExtra(EXTRA_SESSION,id),
                PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,ID+1,Intent(this,LiveInterpreterActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification=Notification.Builder(this,CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Interpretación presencial activa")
                .setContentText("Procesamiento local. Pulsa Detener para liberar el micrófono.")
                .setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true)
                .setContentIntent(open).addAction(Notification.Action.Builder(null,"Detener",stop).build()).build()
            if(Build.VERSION.SDK_INT>=30)startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE)
        } catch(e:RuntimeException){
            stopSession("No se pudo iniciar el servicio visible.");return START_NOT_STICKY
        }
        worker=scope.launch {
            var end="Sesión terminada."
            try {withContext(Dispatchers.IO){runCapture(id,state.source,state.target,state.engine)}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){end="Interpretación detenida: revisa micrófono, modelos y recursos."}
            catch(e:LinkageError){end="Motor nativo no compatible con este dispositivo."}
            finally {
                if(activeId==id){
                    LiveStore.finish(id,end);activeId=null
                    stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }
    @SuppressLint("MissingPermission")
    private suspend fun runCapture(id:String,source:String,target:String,engine:AsrChoice) {
        val models=VoskModels(this)
        check(RuntimePolicy.choose(this,source,engine)==engine)
        val translator=LocalTranslation()
        // Even with no MT model, retain local transcript and exact bundled phrase matches.
        val model=if(engine==AsrChoice.VOSK)VoskModel(models.location(source).absolutePath)else null
        try {
            val recognizer=model?.recognizer(16000f)
            try {
                currentCoroutineContext().ensureActive()
                check(captureAllowed())
                val minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                check(minimum>0)
                val record=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,
                    AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum,6400))
                recorder.set(record)
                val dropped=AtomicLong()
                val pcm=Channel<AsrFrame<ShortArray>>(50,BufferOverflow.DROP_OLDEST,onUndeliveredElement={it.payload.fill(0);dropped.incrementAndGet()})
                val finals=Channel<LiveTurn>(8,BufferOverflow.DROP_OLDEST,onUndeliveredElement={lost->
                    dropped.incrementAndGet();LiveStore.update(id){st->st.copy(turns=st.turns.map{if(it.id==lost.id)it.copy(translation="Omitida por sobrecarga; conserva el original.")else it})}
                })
                try {
                    check(record.state==AudioRecord.STATE_INITIALIZED)
                    currentCoroutineContext().ensureActive()
                    record.startRecording()
                    check(record.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                    LiveStore.update(id){it.copy(status="Escuchando presencialmente · "+engine.name+" local")}
                    coroutineScope {
                        launch(Dispatchers.IO) {
                            val frame=ShortArray(320)
                            var lastCheck=0L;var sequence=0L;var lastMeter=0L
                            try {
                                while(isActive) {
                                    val now=SystemClock.elapsedRealtime()
                                    if(now-lastCheck>500){
                                        check(captureAllowed() && record.activeRecordingConfiguration?.isClientSilenced!=true)
                                        lastCheck=now
                                    }
                                    var offset=0
                                    while(offset<frame.size && isActive){
                                        val n=record.read(frame,offset,frame.size-offset,AudioRecord.READ_NON_BLOCKING)
                                        if(n<0)error("Audio no disponible")
                                        if(n==0){delay(5);continue}
                                        offset+=n
                                    }
                                    if(!isActive)break
                                    val sample=frame.copyOf()
                                    if(pcm.trySend(AsrFrame(sequence++,sample)).isFailure)sample.fill(0)
                                    if(now-lastMeter>=500){lastMeter=now;LiveStore.update(id){it.copy(inputDbfs=AudioLevel.dbfs(frame),dropped=dropped.get())}}
                                }
                            } finally {frame.fill(0);pcm.close()}
                        }
                        launch(Dispatchers.Default) {
                            if(recognizer==null){decodeWhisper(id,pcm,finals,dropped,target=="en");return@launch}
                            var turnId=0L;var partialTime=0L;val continuity=StreamContinuity()
                            try {
                                for(packet in pcm){
                                    val frame=packet.payload
                                    try {
                                        if(continuity.observe(packet.sequence)){
                                            recognizer.reset();LiveStore.update(id){it.copy(partial="",asrResets=continuity.resets,dropped=dropped.get())}
                                        }
                                        val complete=recognizer.acceptWaveForm(frame,frame.size)
                                        if(complete){
                                            val text=JSONObject(recognizer.result).optString("text").trim().take(4000)
                                            if(text.isNotEmpty()){
                                                val turn=LiveTurn(++turnId,text)
                                                LiveStore.update(id){it.copy(partial="",turns=(it.turns+turn).takeLast(12),dropped=dropped.get())}
                                                finals.trySend(turn)
                                            }
                                        } else if(SystemClock.elapsedRealtime()-partialTime>=350) {
                                            partialTime=SystemClock.elapsedRealtime()
                                            val text=JSONObject(recognizer.partialResult).optString("partial").take(1000)
                                            LiveStore.update(id){it.copy(partial=text,dropped=dropped.get())}
                                        }
                                    } finally {frame.fill(0)}
                                }
                            } finally {finals.close()}
                        }
                        launch(Dispatchers.IO) {
                            for(turn in finals){
                                val translation=try {withTimeoutOrNull(4000){OfflinePhrases.exact(turn.original,turn.language?:source,target)?:translator.translate(turn.original,turn.language?:source,target)}}
                                    catch(e:CancellationException){throw e}
                                    catch(e:Exception){null}
                                LiveStore.update(id){s->s.copy(turns=s.turns.map{if(it.id==turn.id)it.copy(translation=translation ?: "Traducción no disponible; conserva el original.") else it},dropped=dropped.get())}
                            }
                        }
                    }
                } finally {
                    recorder.compareAndSet(record,null)
                    runCatching {record.stop()};record.release()
                    pcm.cancel();finals.cancel()
                }
            }finally{recognizer?.close()}
        }finally{model?.close()}
    }
    private suspend fun decodeWhisper(id:String,pcm:Channel<AsrFrame<ShortArray>>,finals:Channel<LiveTurn>,dropped:AtomicLong,directEnglish:Boolean){
        val chunks=Channel<FloatArray>(2,BufferOverflow.DROP_OLDEST,onUndeliveredElement={it.fill(0f);dropped.incrementAndGet()})
        try{
            coroutineScope{
                launch(Dispatchers.Default){
                    val continuity=StreamContinuity()
                    SpeechChunker().use{chunker->
                        try{
                            for(packet in pcm){
                                try{
                                    if(continuity.observe(packet.sequence)){
                                        chunker.reset();LiveStore.update(id){it.copy(asrResets=continuity.resets,partial="")}
                                    }
                                    val chunk=chunker.accept(packet.payload)
                                    if(chunk!=null&&chunks.trySend(chunk).isFailure)chunk.fill(0f)
                                }finally{packet.payload.fill(0)}
                            }
                        }finally{chunks.close()}
                    }
                }
                launch(Dispatchers.Default){
                    var turnId=0L
                    for(chunk in chunks){
                        try{
                            if(RuntimePolicy.tier(this@LiveInterpreterService)!=QualityTier.FULL)
                                error("Insufficient resources for Whisper")
                            val result=WhisperEngine.transcribe(RuntimePolicy.whisperModel(this@LiveInterpreterService).absolutePath,chunk,directEnglish)
                            ensureActive()
                            val detected=result.getOrNull(0).orEmpty()
                            val tag=Languages.all.firstOrNull{it.engineTag==detected}?.tag
                            val text=result.getOrNull(1).orEmpty().trim().take(4000)
                            if(text.isNotBlank()){
                                val turn=if(directEnglish)LiveTurn(++turnId,"",text,tag?:detected.take(12)) else LiveTurn(++turnId,text,if(tag==null)"Idioma no disponible para traducción." else null,tag)
                                LiveStore.update(id){it.copy(turns=(it.turns+turn).takeLast(12),dropped=dropped.get())}
                                if(!directEnglish&&tag!=null)finals.trySend(turn)
                            }
                        }finally{chunk.fill(0f)}
                    }
                }
            }
        }finally{chunks.cancel();finals.close()}
    }
    private fun stopSession(message:String) {
        val id=activeId
        activeId=null
        worker?.cancel();worker=null
        recorder.get()?.let{runCatching{it.stop()}}
        if(id!=null)LiveStore.finish(id,message)
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onTaskRemoved(rootIntent:Intent?) {stopSession("Sesión detenida.");super.onTaskRemoved(rootIntent)}
    override fun onDestroy(){
        val id=activeId;activeId=null
        worker?.cancel();recorder.get()?.let{runCatching{it.stop()}}
        if(id!=null)LiveStore.finish(id,"Servicio detenido; contenido eliminado.")
        scope.cancel();super.onDestroy()
    }
}
