package com.callinterpreter

import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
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
import com.callinterpreter.core.ContextualReplies
import kotlinx.coroutines.*

class NativeCaptionActivity:ComponentActivity(){
    private var mini by mutableStateOf(false)
    private var notice by mutableStateOf("")
    private var registered=false
    private var modelCheckRevision by mutableIntStateOf(0)
    override fun onResume(){super.onResume();modelCheckRevision++}
    private val screenOff=object:BroadcastReceiver(){override fun onReceive(context:Context?,intent:Intent?){NativeCaptionSession.stop("Pantalla apagada.");finish()}}
    private fun callActive()=(getSystemService(AUDIO_SERVICE) as AudioManager).mode==AudioManager.MODE_IN_CALL
    private fun locked()=(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceLocked
    private fun copy(text:String){
        val clip=ClipData.newPlainText("Respuesta revisada",text)
        clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    private fun settings(){
        NativeCaptionSession.stop()
        try{startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
        catch(e:RuntimeException){notice="Abre Ajustes > Accesibilidad manualmente."}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        NativeCaptionSession.stop()
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        registered=true
        setContent{InterpreterTheme{
            val s by NativeCaptionSession.state.collectAsState()
            val prefs=remember{PreferenceStore(this@NativeCaptionActivity).load()}
            var source by remember{mutableStateOf(prefs.source)}
            var target by remember{mutableStateOf(prefs.native)}
            var consent by remember{mutableStateOf(false)}
            var verified by remember(s.epoch){mutableStateOf(false)}
            var chosen by remember(s.epoch){mutableStateOf("")}
            var inCall by remember{mutableStateOf(false)}
            var modelsReady by remember(source,target){mutableStateOf<Boolean?>(null)}
            LaunchedEffect(source,target,s.phase,modelCheckRevision){
                if(s.phase==0){
                    modelsReady=null
                    modelsReady=try{withTimeoutOrNull(6000){val engine=LocalTranslation();engine.ready(source)&&engine.ready(target)}==true}
                    catch(e:CancellationException){throw e}catch(e:Exception){false}
                }
            }
            var translated by remember(s.epoch){mutableStateOf("")}
            var translatedOriginal by remember(s.epoch){mutableStateOf("")}
            var error by remember(s.epoch){mutableStateOf("")}
            var replies by remember(s.epoch){mutableStateOf<List<Pair<String,String>>>(emptyList())}
            LaunchedEffect(Unit){
                while(isActive){
                    inCall=callActive()
                    NativeCaptionSession.valid(inCall,locked())
                    delay(500)
                }
            }
            LaunchedEffect(s.epoch,source,target){
                val engine=LocalTranslation()
                var previous=""
                while(isActive){
                    val state=NativeCaptionSession.state.value
                    if(state.phase!=2||state.caption.isBlank()||state.caption==previous){delay(300);continue}
                    val text=state.caption
                    previous=text
                    val epoch=state.epoch
                    try{
                        val result=withTimeoutOrNull(6000){engine.translate(text,source,target)}
                        if(NativeCaptionSession.state.value.epoch!=epoch)return@LaunchedEffect
                        translatedOriginal=text;translated=result.orEmpty()
                        error=if(result.isNullOrBlank())"Traducción no disponible; prepara los modelos." else ""
                        replies=emptyList()
                        if(result!=null&&source=="en"){
                            val drafts=withTimeoutOrNull(6000){
                                ContextualReplies.english(text,prefs.tone).map{(_,phrase)->phrase to engine.translate(phrase,"en",target)}
                            }
                            if(NativeCaptionSession.state.value.epoch==epoch)replies=drafts.orEmpty()
                        }
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){if(NativeCaptionSession.state.value.epoch==epoch){translated="";translatedOriginal=text;replies=emptyList();error="No se pudo traducir localmente. Comprueba los paquetes."}}
                    delay(300)
                }
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(if(mini)8.dp else 16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(!mini){
                    Text("Subtítulos nativos · experimental",style=MaterialTheme.typography.headlineMedium)
                    Text("Solo si Android expone el texto de una vista de Live Caption compatible. No se accede al audio, a otras aplicaciones ni a texto protegido. La prueba puede no encontrar ningún elemento.")
                    Text("Servicio: "+if(s.connected)"conectado" else "no autorizado o desconectado")
                    Text("Llamada SIM detectada: "+if(inCall)"sí" else "no")
                    if(s.phase==0){
                        LanguagePicker("Idioma del interlocutor",source,{source=it;consent=false})
                        LanguagePicker("Mi idioma",target,{target=it;consent=false})
                        OutlinedButton(onClick=::settings,modifier=Modifier.fillMaxWidth()){Text("Gestionar servicio de accesibilidad")}
                        Text("En Ajustes, activa Subtítulos automáticos y subtitular llamadas. Android puede impedir autorizar este servicio; no desactives protecciones.")
                        Text(when(modelsReady){true->"Paquetes locales preparados";false->"Faltan modelos o no se pudieron comprobar.";null->"Comprobando modelos locales…"})
                        if(modelsReady==false)TextButton(onClick={modelCheckRevision++}){Text("Volver a comprobar modelos")}
                        if(modelsReady==false)OutlinedButton(onClick={NativeCaptionSession.stop();startActivity(Intent(this@NativeCaptionActivity,SetupActivity::class.java))}){Text("Preparar idiomas")}
                        Row{Checkbox(consent,{consent=it});Text("He informado a todos los participantes. Autorizo esta prueba local, visible y temporal.")}
                        Button(onClick={NativeCaptionSession.probe();consent=false},enabled=s.connected&&inCall&&consent&&source!=target&&BuildConfig.MLKIT_INCLUDED&&modelsReady==true,modifier=Modifier.fillMaxWidth()){Text("Buscar vista de subtítulos (90 s)")}
                    }
                    if(s.phase==1){
                        Text("La búsqueda solo comprueba identificadores de vistas; no lee el texto. Haz que el interlocutor diga una frase de prueba sin información privada.")
                        if(s.candidates.isEmpty())Text("No hay vistas compatibles todavía. Si no aparece ninguna, no se puede usar este adaptador.")
                        s.candidates.forEach{id->Row{RadioButton(chosen==id,{chosen=id;verified=false});Text(id)}}
                        if(chosen.isNotBlank()){
                            Row{Checkbox(verified,{verified=it});Text("Autorizo leer únicamente esta vista durante esta llamada de prueba.")}
                            Button(onClick={NativeCaptionSession.arm(chosen)},enabled=verified){Text("Probar traducción automática (10 min)")}
                        }
                    }
                    if(s.phase!=0){
                        if(packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
                            OutlinedButton(onClick={if(!runCatching{enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build())}.getOrDefault(false))notice="PiP no disponible; prueba pantalla dividida."}){Text("Abrir PiP para ver la llamada")}
                        OutlinedButton(onClick={NativeCaptionSession.stop();notice=""}){Text("Detener y borrar")}
                    }
                    if(notice.isNotBlank())Text(notice)
                }
                Text(s.status,style=MaterialTheme.typography.labelMedium)
                if(s.phase==1&&mini)Text("Vistas candidatas: "+s.candidates.size+". Amplía para revisar.")
                if(s.phase==2){
                    if(!mini&&translatedOriginal.isNotBlank())Text(translatedOriginal,style=MaterialTheme.typography.bodyMedium)
                    if(translatedOriginal.isNotBlank()&&translatedOriginal!=s.caption)Text("Traducción anterior · actualizando…",style=MaterialTheme.typography.labelSmall)
                    Text(translated.ifBlank{error.ifBlank{"Esperando subtítulos…"}},style=MaterialTheme.typography.titleLarge)
                    if(!mini){
                        Text("Texto provisional del sistema; puede estar incompleto o repetirse. Comprueba el significado.")
                        if(translatedOriginal==s.caption&&replies.isNotEmpty())SectionHeading("Respuestas sugeridas","Revisa y copia para pegar manualmente en Escribir respuestas durante llamadas.")
                        if(translatedOriginal==s.caption)replies.forEach{(foreign,native)->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                            Text(native);Text(foreign,style=MaterialTheme.typography.titleMedium)
                            OutlinedButton(onClick={copy(foreign)}){Text("Copiar respuesta en inglés")}
                        }}}
                    }
                }
                if(!mini)TextButton(onClick={NativeCaptionSession.stop();finish()}){Text("Cerrar")}
            }
        }}
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig);mini=isInPictureInPictureMode
    }
    override fun onStop(){if(!isInPictureInPictureMode)NativeCaptionSession.stop();super.onStop()}
    override fun onDestroy(){if(registered)runCatching{unregisterReceiver(screenOff)};NativeCaptionSession.stop();super.onDestroy()}
}
