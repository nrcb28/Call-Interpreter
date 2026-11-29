package com.callinterpreter

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import com.callinterpreter.core.AsrChoice

class LiveInterpreterActivity:ComponentActivity() {
    private var status by mutableStateOf("")
    private var version by mutableIntStateOf(0)
    private var pendingTag:String?=null
    private var pendingHash:String?=null
    private val models by lazy {VoskModels(this)}
    private val filePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tag=pendingTag;val hash=pendingHash;pendingTag=null;pendingHash=null
        if(uri!=null && tag!=null && hash!=null && LiveStore.beginImport()){
            lifecycleScope.launch {
                status="Verificando e importando…"
                try {models.install(tag,uri,hash);status="Modelo instalado y abierto por el runtime."}
                catch(e:CancellationException){throw e}
                catch(e:Exception){status="Importación rechazada: verifica SHA-256, archivo, espacio y formato."}
                catch(e:LinkageError){status="Motor nativo no compatible."}
                finally {LiveStore.endImport();version++}
            }
        }
    }
    private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        status="Revisa permisos; pulsa Iniciar nuevamente cuando estés preparado."
    }
    private fun importModel(tag:String,hash:String) {
        if(!hash.matches(Regex("[a-fA-F0-9]{64}"))){status="Introduce un SHA-256 verificado de 64 caracteres.";return}
        pendingTag=tag;pendingHash=hash
        filePicker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))
    }
    private fun deleteModel(tag:String) {
        if(!LiveStore.beginImport())return
        lifecycleScope.launch {
            try {models.remove(tag);status="Modelo retirado."}
            catch(e:CancellationException){throw e}
            catch(e:Exception){status="No se pudo retirar el modelo."}
            finally {LiveStore.endImport();version++}
        }
    }
    private fun start(source:String,target:String,consent:Boolean,choice:AsrChoice) {
        if(!consent || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        if(VoipServiceStore.isActive()){status="Ya hay una llamada propia activa.";return}
        val engine=RuntimePolicy.choose(this,source,choice)?:run{status="No hay motor preparado compatible con los recursos actuales.";return}
        if((getSystemService(AUDIO_SERVICE) as AudioManager).mode!=AudioManager.MODE_NORMAL){status="No se permite durante comunicaciones activas.";return}
        val missing=mutableListOf<String>()
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.RECORD_AUDIO)
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.POST_NOTIFICATIONS)
        if(missing.isNotEmpty()){permission.launch(missing.toTypedArray());return}
        val manager=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        LiveInterpreterService.setupNotification(manager)
        if(!manager.areNotificationsEnabled() || manager.getNotificationChannel(LiveInterpreterService.CHANNEL).importance==NotificationManager.IMPORTANCE_NONE){
            status="Activa las notificaciones para poder detener la sesión desde segundo plano.";return
        }
        val id=LiveStore.reserve(source,target,engine) ?: return
        try {
            startForegroundService(Intent(this,LiveInterpreterService::class.java)
                .setAction(LiveInterpreterService.ACTION_START).putExtra(LiveInterpreterService.EXTRA_SESSION,id))
        } catch(e:RuntimeException){LiveStore.finish(id,"Android rechazó el inicio visible del servicio.")}
    }
    private fun stop(){stopService(Intent(this,LiveInterpreterService::class.java));LiveStore.state.value.session?.let{LiveStore.finish(it,"Sesión detenida; contenido eliminado.")}}
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {InterpreterTheme {
            val s by LiveStore.state.collectAsState()
            val prefs=remember{PreferenceStore(this@LiveInterpreterActivity).load()}
            var source by remember {mutableStateOf(prefs.source.takeIf{it in VoskModels.catalog}?: "en")}
            var choice by remember{mutableStateOf(prefs.asr)}
            var target by remember {mutableStateOf(prefs.native)}
            var consent by remember {mutableStateOf(false)}
            var hash by remember {mutableStateOf("")}
            var removeConfirm by remember {mutableStateOf(false)}
            val ready=remember(source,version,s.importing){models.ready(source)}
            val active=s.session!=null
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("Intérprete presencial",style=MaterialTheme.typography.headlineMedium)
                Text(if(VoskRuntime.included)"Experimental · Vosk local · no Google Teléfono ni VoIP" else "Edición Lite: Vosk no incluido. Usa dictado local de Android si está disponible.")
                Text("La sesión de micrófono solo comienza desde esta pantalla con autorización y notificación. No se graba un archivo.")
                if(!active){
                    Text("Motor de reconocimiento")
                    AsrChoice.entries.forEach{item->Row{RadioButton(choice==item,{choice=item;consent=false});Text(item.name,modifier=Modifier.padding(top=10.dp))}}
                    Text("AUTO prioriza Vosk. Whisper exige modelo multilingüe y recursos suficientes; procesa fragmentos de hasta seis segundos y detecta idioma acústico por fragmento.")
                    Text("Idioma ASR de origen (Vosk)")
                    LanguagePicker("Origen ASR (15 modelos candidatos)",source,{source=it;hash=""},VoskModels.catalog.keys)
                    LanguagePicker("Traducción a",target,{target=it})
                    Text("Modelo: "+VoskModels.catalog[source])
                    Text(if(ready)"Modelo ASR instalado" else "Modelo ASR ausente")
                    if(!ready){
                        Text("Descarga el ZIP oficial. Verifica su procedencia y SHA-256 antes de importarlo. No se distribuyen pesos en este repositorio.")
                        if(!BuildConfig.STRICT_OFFLINE)OutlinedButton(onClick={startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://alphacephei.com/vosk/models")))}){Text("Catálogo oficial Vosk")}
                        OutlinedTextField(hash,{hash=it.take(64)},label={Text("SHA-256 verificado")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        Button(onClick={importModel(source,hash)},enabled=VoskRuntime.included&&!s.importing&&hash.length==64){Text("Importar ZIP")}
                    } else OutlinedButton(onClick={removeConfirm=true},enabled=!s.importing){Text(stringResource(R.string.ui_remove_model))}
                    Text("Prepara también los modelos de traducción de ambos idiomas desde el centro de idiomas principal.")
                    Row{Checkbox(consent,{consent=it});Text("Autorizo el micrófono para esta conversación presencial y he informado a los participantes.",modifier=Modifier.padding(top=8.dp))}
                    Button(onClick={start(source,target,consent,choice);consent=false},enabled=RuntimePolicy.choose(this@LiveInterpreterActivity,source,choice)!=null&&consent&&!s.importing,modifier=Modifier.fillMaxWidth()){Text("Iniciar interpretación continua")}
                } else {
                    Text("Motor: "+s.engine.name+" · "+(if(s.engine==AsrChoice.WHISPER)"detección acústica" else s.source)+" → "+s.target)
                    if(s.engine==AsrChoice.WHISPER&&s.target=="en")Text("Whisper traduce directamente al inglés; no genera transcripción original ni necesita otro paquete MT.")
                    Button(onClick={stop();consent=false},modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_stop_clear))}
                    Text("Puedes ir a Inicio o bloquear la pantalla; Android puede detener el servicio. La notificación permite volver y detener.")
                    OutlinedButton(onClick={startActivity(Intent(this@LiveInterpreterActivity,CaptionActivity::class.java).putExtra("kind","live").putExtra("session",s.session))}){Text("Abrir subtítulos grandes/flotantes")}
                }
                if(s.importing)LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(s.status);if(status.isNotBlank())Text(status)
                if(s.partial.isNotBlank())Text("Provisional: "+s.partial)
                if(s.dropped>0)Text("Eventos de pérdida: "+s.dropped+" · reinicios ASR: "+s.asrResets,color=MaterialTheme.colorScheme.error)
                if(active)Text("Nivel de entrada relativo: "+s.inputDbfs+" dBFS (no dB SPL)")
                s.turns.asReversed().forEach{turn->Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp)){
                        Text(stringResource(R.string.ui_original)+(turn.language?.let{" · "+it}?:""),style=MaterialTheme.typography.labelMedium);Text(turn.original.ifBlank{"Original no transcrito (traducción directa)."})
                        Text(stringResource(R.string.ui_translation),style=MaterialTheme.typography.labelMedium);Text(turn.translation?:"Procesando…")
                    }
                }}
                OutlinedButton(onClick={finish()}){Text(stringResource(R.string.ui_back))}
            }
            if(removeConfirm)AlertDialog(onDismissRequest={removeConfirm=false},title={Text("Retirar modelo local")},text={Text("Tendrás que volver a importarlo para usar ASR.")},
                confirmButton={TextButton(onClick={removeConfirm=false;deleteModel(source)}){Text("Retirar")}},
                dismissButton={TextButton(onClick={removeConfirm=false}){Text(stringResource(R.string.ui_cancel))}})
        }}
    }
}
