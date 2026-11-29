package com.callinterpreter

import android.Manifest
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.speech.SpeechRecognizer
import android.system.Os
import android.system.OsConstants
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.callinterpreter.core.Languages
import com.callinterpreter.core.SpokenReply
import kotlinx.coroutines.*

data class CompatibilitySnapshot(val api:Int,val pageBytes:Long,val abis:String,val availableMiB:Long,
    val freeStorageMiB:Long,val lowMemory:Boolean,val thermal:Int,val saver:Boolean,
    val mic:Boolean,val notifications:Boolean,val secureLock:Boolean,val onDeviceDictation:Boolean)
class CompatibilityActivity:ComponentActivity(){
    private var snapshot by mutableStateOf<CompatibilitySnapshot?>(null)
    private var packs by mutableStateOf<Map<String,Boolean>>(emptyMap())
    private var loading by mutableStateOf(false)
    private var scanStatus by mutableStateOf("")
    private var job:Job?=null
    private fun scan(){
        val am=getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val power=getSystemService(Context.POWER_SERVICE) as PowerManager
        val guard=getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val manager=getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val memory=ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
        snapshot=CompatibilitySnapshot(Build.VERSION.SDK_INT,runCatching{Os.sysconf(OsConstants._SC_PAGESIZE)}.getOrDefault(-1),
            Build.SUPPORTED_ABIS.joinToString(", "),memory.availMem/1048576,noBackupFilesDir.usableSpace/1048576,
            memory.lowMemory,power.currentThermalStatus,power.isPowerSaveMode,
            checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED,
            manager.areNotificationsEnabled(),guard.isDeviceSecure,
            Build.VERSION.SDK_INT>=31 && runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(this)}.getOrDefault(false))
    }
    private fun scanModels(){
        if(loading)return
        loading=true;scanStatus="Consultando paquetes locales…";packs=emptyMap()
        job=lifecycleScope.launch{
            try{
                val result=linkedMapOf<String,Boolean>()
                val engine=LocalTranslation()
                for(lang in Languages.all){
                    currentCoroutineContext().ensureActive()
                    val ready=withTimeoutOrNull(2000){engine.ready(lang.tag)}
                    if(ready!=null)result[lang.tag]=ready
                    packs=result.toMap()
                }
                scanStatus="Paquetes consultados: "+result.size+"/"+Languages.all.size
            }catch(e:CancellationException){throw e}
            catch(e:Exception){scanStatus="Consulta incompleta; revisa el SDK de traducción."}
            finally{loading=false}
        }
    }
    override fun onResume(){super.onResume();scan()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme {
            val s=snapshot
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Compatibilidad del dispositivo",style=MaterialTheme.typography.headlineMedium)
                Text("Comprobación de configuración, no certificación funcional. No inicia audio, descarga modelos ni envía datos.")
                if(s!=null){
                    Card{Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text("Android API "+s.api+" · mínimo 29")
                        Text("ABI: "+s.abis)
                        Text("Página de memoria: "+(if(s.pageBytes>0)(s.pageBytes/1024).toString()+" KiB" else "sin dato"))
                        Text("RAM disponible: "+s.availableMiB+" MiB")
                        Text("Espacio interno libre: "+s.freeStorageMiB+" MiB")
                        Text("Presión de RAM: "+s.lowMemory+" · térmica: "+s.thermal+" · ahorro: "+s.saver)
                        Text("Micrófono autorizado: "+s.mic+" · notificaciones: "+s.notifications)
                        Text("Bloqueo seguro: "+s.secureLock)
                        Text("Dictado Android local disponible: "+s.onDeviceDictation)
                        if(s.pageBytes==16384L&&VoskRuntime.included)Text("16 KiB: comprueba las bibliotecas nativas. Si no funcionan, prueba Lite.",color=MaterialTheme.colorScheme.error)
                    }}
                    Text("Permiso INTERNET concedido: "+(checkSelfPermission(Manifest.permission.INTERNET)==PackageManager.PERMISSION_GRANTED))
                    Text("Modo estricto: "+BuildConfig.STRICT_OFFLINE)
                    Text("Traducción neuronal ML Kit incluida: "+BuildConfig.MLKIT_INCLUDED)
                    Text("Motores incluidos en este APK",style=MaterialTheme.typography.titleMedium)
                    Text("Vosk: "+VoskRuntime.included+" · Whisper: "+WhisperEngine.included)
                    Text("Gemini Nano: "+NanoEngine.included+" · PocketTTS: "+PocketVoiceEngine.included)
                    Text("Core-Telecom: "+TelecomBridge.included+" · WebRTC: "+RtcEngine.included)
                    Text("Un motor incluido no implica modelo descargado ni funcionamiento verificado.")
                }
                OutlinedButton(onClick=::scan){Text("Actualizar dispositivo")}
                Button(onClick=::scanModels,enabled=!loading){Text("Consultar modelos de traducción")}
                if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(scanStatus)
                Languages.all.forEach{lang->
                    val mt=when(packs[lang.tag]){true->"listo";false->"ausente";null->"sin comprobar"}
                    val asr=if(lang.tag !in VoskModels.catalog||!VoskRuntime.included)"no incluido" else if(VoskModels(this@CompatibilityActivity).ready(lang.tag))"archivo instalado" else "ausente"
                    val voice=if(lang.tag in SpokenReply.supportedLanguages)"candidato" else "sin aviso vocal"
                    Text(lang.name+" · MT "+mt+" · ASR "+asr+" · TTS "+voice)
                }
                OutlinedButton(onClick={finish()}){Text("Volver")}
            }
        }}
    }
    override fun onStop(){job?.cancel();loading=false;super.onStop()}
}
