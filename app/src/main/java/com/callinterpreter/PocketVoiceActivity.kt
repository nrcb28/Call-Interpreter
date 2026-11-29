package com.callinterpreter

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sqrt

/** Foreground own-voice enrollment; reference encrypted after device credential confirmation. */
class PocketVoiceActivity:ComponentActivity(){
    private val models by lazy{PocketModels(this)}
    private val vault by lazy{VoiceReferenceVault(this)}
    private var status by mutableStateOf("")
    private var hash by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var ready by mutableStateOf(false)
    private var profile by mutableStateOf(false)
    private var pending by mutableStateOf<ByteArray?>(null)
    private var action:String?=null
    private var worker:Job?=null
    private val recorder=AtomicReference<AudioRecord?>()
    private val player=AtomicReference<AudioTrack?>()
    private var previewText=""
    private var generation=0L
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){status="Revisa el permiso y vuelve a iniciar el alta."}
    private val auth=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val op=action;action=null
        if(result.resultCode!=Activity.RESULT_OK||op==null){pending?.fill(0);pending=null;previewText="";status="Autorización cancelada.";return@registerForActivityResult}
        when(op){
            "save"->{
                val pcm=pending;pending=null
                if(pcm!=null)task{
                    try{check(noAudioSession());withContext(Dispatchers.IO){vault.save(pcm)};profile=true;status="Perfil propio cifrado guardado."}
                    finally{pcm.fill(0)}
                }
            }
            "preview"->{val approved=previewText;previewText="";task{
                check(noAudioSession());val pcm=PocketVoiceEngine.render(this,approved)
                try{withContext(Dispatchers.IO){play(pcm)}}finally{pcm.fill(0)}
                status="Previsualización terminada."
            }}
            "delete"->task{check(noAudioSession());withContext(Dispatchers.IO){vault.delete()};profile=false;status="Perfil y clave retirados."}
        }
    }
    private val picker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&noAudioSession()&&!busy)task{models.install(uri,hash);ready=true;hash="";status="Paquete comprobado; runtime pendiente de prueba."}
    }
    private fun noAudioSession()=!VoipServiceStore.isActive()&&LiveStore.state.value.session==null&&
        (getSystemService(AUDIO_SERVICE) as AudioManager).mode==AudioManager.MODE_NORMAL
    @Suppress("DEPRECATION")
    private fun authorize(op:String){
        val guard=getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if(!guard.isDeviceSecure){pending?.fill(0);pending=null;status="Configura un bloqueo seguro de pantalla.";return}
        val intent=guard.createConfirmDeviceCredentialIntent("Call Interpreter","Autoriza tu perfil vocal local.")
        if(intent==null){pending?.fill(0);pending=null;status="No se pudo desbloquear.";return}
        action=op;auth.launch(intent)
    }
    private fun task(block:suspend ()->Unit){
        val id=++generation;busy=true;status="Procesando…"
        worker=lifecycleScope.launch{
            try{block()}catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==id)status="Operación no disponible: revisa credencial, permisos, modelo y recursos."}
            catch(e:LinkageError){if(generation==id)status="Motor nativo no compatible."}
            finally{if(generation==id)busy=false}
        }
    }
    @SuppressLint("MissingPermission")
    private suspend fun capture():ByteArray=withContext(Dispatchers.IO){
        check(noAudioSession()&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
        val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);check(min>0)
        val record=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
        recorder.set(record)
        val samples=ShortArray(VoiceReferenceVault.SAMPLES)
        try{
            check(record.state==AudioRecord.STATE_INITIALIZED)
            ensureActive();record.startRecording();check(record.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            var offset=0
            while(offset<samples.size){
                ensureActive();check(noAudioSession()&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
                val n=record.read(samples,offset,minOf(320,samples.size-offset),AudioRecord.READ_BLOCKING);check(n>0);offset+=n
            }
            var sum=0.0;var clipped=0
            for(s in samples){val normalized=s/32768.0;sum+=normalized*normalized;if(abs(s.toInt())>=32100)clipped++}
            check(sqrt(sum/samples.size)>.008&&clipped<samples.size/100)
            val out=ByteBuffer.allocate(samples.size*2).order(ByteOrder.LITTLE_ENDIAN)
            out.asShortBuffer().put(samples);out.array()
        }finally{samples.fill(0);recorder.compareAndSet(record,null);runCatching{record.stop()};record.release()}
    }
    private fun enroll(){
        if(busy||profile||!noAudioSession())return
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){permission.launch(Manifest.permission.RECORD_AUDIO);return}
        task{
            status="Grabando 8 segundos de tu voz. Lee la frase."
            val pcm=capture()
            pending?.fill(0);pending=pcm
            status="Grabación temporal preparada. Desbloquea para guardarla cifrada."
        }
    }
    private suspend fun play(pcm:ByteArray){
        check(noAudioSession())
        val min=AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);check(min>0)
        val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min,pcm.size)).setTransferMode(AudioTrack.MODE_STATIC).build()
        player.set(track)
        try{
            check(track.state==AudioTrack.STATE_INITIALIZED);check(track.write(pcm,0,pcm.size)==pcm.size)
            track.play();delay(pcm.size/32L+150)
        }finally{player.compareAndSet(track,null);runCatching{track.stop()};track.release()}
    }
    private fun stop(){
        generation++;worker?.cancel();worker=null;busy=false
        recorder.get()?.let{runCatching{it.stop()}}
        player.get()?.let{runCatching{it.stop()}}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ready=models.ready();profile=vault.exists()
        setContent{InterpreterTheme {
            var own by remember{mutableStateOf(false)}
            var approve by remember{mutableStateOf(false)}
            var text by remember{mutableStateOf("Hello, this is a local voice synthesis test.")}
            val phrase=remember{listOf("Hoy describo una habitación luminosa, con plantas y libros. Sigue hablando de forma natural.","Voy a contar lo que aprendí esta semana y cómo organizo mi día. Sigue hablando.","Today I am describing a quiet place with a garden, some books and music. Keep speaking naturally.").random()}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Voice Twin local · PocketTTS",style=MaterialTheme.typography.headlineMedium)
                Text("Experimental, modelo inglés. Solo tu propia voz. No es autenticación, ni prueba de identidad.")
                if(!PocketVoiceEngine.included)Text("Compila con -PenablePocket=true y el AAR verificado.")
                else{
                    Text(if(ready)"Modelo importado" else "Importa el paquete PocketTTS preparado y verificado.")
                    if(!ready){
                        OutlinedTextField(hash,{hash=it.take(64)},label={Text("SHA-256 del ZIP")},singleLine=true)
                        Button(onClick={picker.launch(arrayOf("application/zip","application/octet-stream"))},enabled=!busy&&noAudioSession()&&hash.length==64){Text("Importar paquete")}
                    }else OutlinedButton(onClick={task{check(noAudioSession());withContext(Dispatchers.IO){models.delete()};ready=false}},enabled=!busy&&noAudioSession()){Text("Retirar modelo")}
                    Text(if(profile)"Perfil propio local cifrado" else "Sin perfil vocal")
                    if(!profile){
                        Text(phrase)
                        Row{Checkbox(own,{own=it});Text("Confirmo que solo se grabará mi voz y autorizo el tratamiento local.")}
                        Button(onClick={enroll();own=false},enabled=own&&!busy&&noAudioSession()){Text("Grabar mi voz (8 s)")}
                        if(pending!=null&&!busy){
                            Button(onClick={authorize("save")}){Text("Desbloquear y guardar referencia")}
                            OutlinedButton(onClick={pending?.fill(0);pending=null;status="Referencia descartada."}){Text("Descartar")}
                        }
                    }else{
                        OutlinedButton(onClick={authorize("delete")},enabled=!busy&&noAudioSession()){Text("Revocar perfil y clave")}
                        OutlinedTextField(text,{text=it.take(220);approve=false},label={Text("Texto inglés de prueba")})
                        Row{Checkbox(approve,{approve=it});Text("Apruebo este texto para previsualización local.")}
                        Button(onClick={previewText="Synthesized voice message. "+text.trim();approve=false;authorize("preview")},
                            enabled=approve&&ready&&!busy&&noAudioSession()&&text.isNotBlank()){Text("Desbloquear y escuchar")}
                    }
                }
                if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());OutlinedButton(onClick={stop();status="Cancelado."}){Text("Cancelar")}}
                Text(status)
                OutlinedButton(onClick={finish()}){Text("Volver")}
            }
        }}
    }
    override fun onStop(){stop();if(action==null){pending?.fill(0);pending=null;previewText=""};super.onStop()}
    override fun onDestroy(){stop();pending?.fill(0);pending=null;previewText="";super.onDestroy()}
}
