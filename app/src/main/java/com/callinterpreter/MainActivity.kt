package com.callinterpreter

import android.content.*
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import android.media.AudioManager
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import com.callinterpreter.core.*
import java.util.Locale

internal const val OPEN_MANUAL_TRANSLATOR = "com.callinterpreter.OPEN_MANUAL_TRANSLATOR"

class MainActivity:ComponentActivity() {
    private companion object {
        const val HAD_PENDING_SHARED_TEXT = "hadPendingSharedText"
    }

    private fun reviewIntent(incoming: Intent) {
        vm.pendingSharedText = null
        if (incoming.action == OPEN_MANUAL_TRANSLATOR) {
            manualFallback(ManualTranslatorHandoff.take(incoming))
            return
        }
        if (incoming.type != "text/plain") return
        val extra = when (incoming.action) {
            Intent.ACTION_SEND -> Intent.EXTRA_TEXT
            Intent.ACTION_PROCESS_TEXT -> Intent.EXTRA_PROCESS_TEXT
            else -> return
        }
        vm.pendingSharedText = runCatching {
            val text = incoming.getCharSequenceExtra(extra) ?: return@runCatching null
            incoming.removeExtra(extra)
            if (text.length !in 1..4000) return@runCatching null
            text.toString().takeIf { value ->
                value.isNotBlank() && value.none { it.isISOControl() && it !in "\n\r\t" }
            }
        }.getOrNull()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        reviewIntent(intent)
    }

    private val vm:InterpreterViewModel by viewModels()
    private var tts:TextToSpeech?=null
    private var ttsReady=false
    private var dictationStatus by mutableStateOf("")
    private var requestedSpeaker:Speaker?=null
    private var overlayAllowed by mutableStateOf(false)
    private var overlayHelp by mutableStateOf(false)
    private var overlayNotice by mutableStateOf("")
    private var manualFallbackRequest by mutableIntStateOf(0)
    private var setupRevision by mutableIntStateOf(0)
    private val guideLauncher=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->if(result.resultCode==RESULT_OK)manualFallback()}
    private fun openGuide(){stopDictation();stopPreview();guideLauncher.launch(Intent(this,CallHelpActivity::class.java))}
    private val setupLauncher=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        if(result.resultCode==RESULT_OK){vm.reloadPreferences();setupRevision++}
        overlayAllowed=Settings.canDrawOverlays(this)
    }
    private fun openSetup(){
        if(vm.state.active||vm.state.busy||VoipServiceStore.isActive()||LiveStore.state.value.session!=null||LiveStore.state.value.importing)return
        stopDictation();stopPreview();setupLauncher.launch(Intent(this,SetupActivity::class.java))
    }
    private val dictation by lazy { LocalDictation(this) }
    private val audioPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val speaker=requestedSpeaker;requestedSpeaker=null
        if(allowed && speaker!=null) startDictation(speaker)
        else dictationStatus="Permiso de micrófono no concedido."
    }
    private fun startDictation(speaker:Speaker) {
        val s=vm.state
        if(BuildConfig.STRICT_OFFLINE){dictationStatus="Edición estricta: usa Vosk o Whisper locales.";return}
        if(s.mode!=Mode.FACE_TO_FACE || !s.active || s.paused || s.busy) return
        if((getSystemService(AUDIO_SERVICE) as AudioManager).mode!=AudioManager.MODE_NORMAL || (LiveStore.state.value.session!=null || VoipServiceStore.isActive())){dictationStatus="Micrófono no disponible: hay otra sesión o comunicación activa.";return}
        if(!dictation.available()) {dictationStatus="Reconocimiento local no disponible en este dispositivo.";return}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            requestedSpeaker=speaker;audioPermission.launch(Manifest.permission.RECORD_AUDIO);return
        }
        val tag=if(speaker==Speaker.LOCAL)s.native else s.source
        dictation.start(tag,{dictationStatus=it},{result->
            val current=vm.state
            if(current.mode==Mode.FACE_TO_FACE && current.active && !current.paused &&
                current.native==s.native && current.source==s.source) {
                vm.input(result)
                dictationStatus="Dictado terminado; revisa el texto antes de traducir."
            }
        })
    }
    private fun stopDictation() {requestedSpeaker=null;if(!BuildConfig.STRICT_OFFLINE)dictation.cancel();dictationStatus=""}

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(!VoipServiceStore.isActive())cacheDir.listFiles()?.filter{it.name.startsWith("ci-tts-")&&it.name.endsWith(".wav")}?.forEach{it.delete()}
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(!BuildConfig.STRICT_OFFLINE)tts=TextToSpeech(this){ ttsReady=it==TextToSpeech.SUCCESS }
        if (savedInstanceState == null) {
            reviewIntent(intent)
        } else if (savedInstanceState.getBoolean(HAD_PENDING_SHARED_TEXT) && vm.pendingSharedText == null) {
            android.widget.Toast.makeText(this, "El texto compartido ya no está disponible. Vuelve a compartirlo.", android.widget.Toast.LENGTH_LONG).show()
        }
        setContent { InterpreterTheme { InterpreterScreen(vm,::overlay,::copy,::preview,::stopPreview,::startDictation,::stopDictation,dictationStatus,{stopDictation();stopPreview();startActivity(Intent(this,LiveInterpreterActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,VoipLabActivity::class.java))},{text->HistoryHandoff.clear();if(text.isNotBlank())HistoryHandoff.offer(text);startActivity(Intent(this,HistoryActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,WhisperActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,WebRtcActivity::class.java))},{url->runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}} ,{stopDictation();stopPreview();startActivity(Intent(this,PocketVoiceActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,CompatibilityActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,PrivateApiActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,PhrasebookActivity::class.java))},{stopDictation();stopPreview();startActivity(Intent(this,LocalDocumentActivity::class.java))},overlayAllowed,manualFallbackRequest,::openSetup,setupRevision,::manualCaption,::manualFallback,::openGuide,{stopDictation();stopPreview();startActivity(Intent(this,NativeCaptionActivity::class.java))})
            vm.pendingSharedText?.let { incoming ->
                AlertDialog(
                    onDismissRequest = { vm.pendingSharedText = null },
                    title = { Text("Abrir texto compartido") },
                    text = { Text("Puedes revisar el texto en el traductor antes de solicitar una traducción.") },
                    confirmButton = {
                        TextButton(onClick = {
                            vm.input(incoming)
                            vm.pendingSharedText = null
                            manualFallback()
                        }) { Text("Revisar texto") }
                    },
                    dismissButton = { TextButton(onClick = { vm.pendingSharedText = null }) { Text("Cancelar") } }
                )
            }
            if(overlayHelp)OverlayPermissionHelp(overlayNotice,{overlayHelp=false},
                {openOverlaySettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)},
                {openOverlaySettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)},::manualFallback)
        } }
        if(savedInstanceState==null && vm.pendingSharedText==null && intent.action!=OPEN_MANUAL_TRANSLATOR && !SetupStore(this).completed())openSetup()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(HAD_PENDING_SHARED_TEXT, vm.pendingSharedText != null)
    }

    private fun overlay() {
        overlayAllowed=Settings.canDrawOverlays(this)
        overlayNotice=""
        if(!overlayAllowed){overlayHelp=true;return}
        try{startService(Intent(this,ManualOverlayService::class.java))}
        catch(e:RuntimeException){overlayNotice="Android no permitió abrir el panel. Puedes usar el traductor manual sin este permiso.";overlayHelp=true}
    }
    private fun openOverlaySettings(action:String){
        try{
            startActivity(Intent(action,Uri.parse("package:"+packageName)))
            overlayHelp=false
        }catch(e:RuntimeException){
            overlayNotice="No se pudo abrir esta pantalla. Busca Call Interpreter en Ajustes → Aplicaciones."
        }
    }
    private fun manualFallback(languages: ManualTranslatorHandoff.LanguagePair? = null){
        overlayHelp=false
        stopDictation();stopPreview()
        // Do not discard an active session just to navigate to the workspace.
        if (!vm.state.active && !vm.state.busy) {
            if (vm.state.mode != Mode.PHONE_COMPANION) {
                val input = vm.state.input
                vm.setMode(Mode.PHONE_COMPANION)
                if (input.isNotBlank()) vm.input(input)
            }
            if (languages != null) {
                if (vm.state.source != languages.source) vm.setSource(languages.source)
                if (vm.state.native != languages.target) vm.setNative(languages.target)
            }
        }
        manualFallbackRequest++
    }
    private fun manualCaption(original:String,translation:String,language:String){
        if(!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)){
            android.widget.Toast.makeText(this,"Tu dispositivo no admite PiP; usa pantalla dividida.",android.widget.Toast.LENGTH_LONG).show();return
        }
        stopDictation();stopPreview()
        val id=ManualCaptionHandoff.offer(original,translation,language)
        try{startActivity(Intent(this,CaptionActivity::class.java).putExtra("kind","manual").putExtra("session",id))}
        catch(e:RuntimeException){ManualCaptionHandoff.clear();android.widget.Toast.makeText(this,"No se pudo abrir la ventana de traducción.",android.widget.Toast.LENGTH_SHORT).show()}
    }
    private fun copy(text:String) {
        val clip=ClipData.newPlainText("Call Interpreter",text)
        clip.description.extras=PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    private fun preview(text:String,tag:String):Boolean {
        val engine=tts ?: return false
        if(!ttsReady || (getSystemService(AUDIO_SERVICE) as AudioManager).mode!=AudioManager.MODE_NORMAL || (LiveStore.state.value.session!=null || VoipServiceStore.isActive())) return false
        val locale=Locale.forLanguageTag(tag)
        val voice=engine.voices?.firstOrNull { !it.isNetworkConnectionRequired && it.locale.language==locale.language } ?: return false
        if(engine.setVoice(voice)!=TextToSpeech.SUCCESS) return false
        return engine.speak(text,TextToSpeech.QUEUE_FLUSH,null,"preview")==TextToSpeech.SUCCESS
    }
    private fun stopPreview() { tts?.stop() }
    override fun onResume(){super.onResume();overlayAllowed=Settings.canDrawOverlays(this);vm.setVisible(true)}
    override fun onStop() {vm.setVisible(false);stopPreview();stopDictation();super.onStop() }
    override fun onDestroy() { tts?.shutdown(); tts=null; super.onDestroy() }
}

@Composable
private fun OverlayPermissionHelp(notice:String,onDismiss:()->Unit,onAppInfo:()->Unit,onPermission:()->Unit,onManual:()->Unit){
    AlertDialog(
        onDismissRequest=onDismiss,
        title={Text("Panel flotante no disponible")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Android requiere autorización expresa para mostrar el panel sobre otras aplicaciones.")
            if(android.os.Build.VERSION.SDK_INT>=35){
                Text("En Android 15 o posterior, los APK instalados desde archivos pueden tener este ajuste restringido.")
                Text("Si el sistema restringe el permiso, sigue con el traductor manual o usa PiP o pantalla dividida si el dispositivo lo permite.")
                OutlinedButton(onClick=onAppInfo,modifier=Modifier.fillMaxWidth()){Text("Información de la aplicación")}
            }
            Text("Después, revisa el permiso «Mostrar sobre otras aplicaciones». Si el dispositivo lo impide, usa el traductor manual o la pantalla dividida cuando Android lo permita. No hace falta desactivar Play Protect.")
            OutlinedButton(onClick=onPermission,modifier=Modifier.fillMaxWidth()){Text("Abrir permiso de superposición")}
            if(notice.isNotBlank())Text(notice,color=MaterialTheme.colorScheme.error)
            Text("El panel solo traduce texto introducido manualmente. No accede al audio de Google Teléfono.",style=MaterialTheme.typography.bodySmall)
        }},
        confirmButton={TextButton(onClick=onManual){Text("Usar sin permiso")}},
        dismissButton={TextButton(onClick=onDismiss){Text("Cerrar")}}
    )
}

@Composable
internal fun LanguagePicker(label:String,value:String,onSelect:(String)->Unit,allowed:Set<String> = Languages.all.map{it.tag}.toSet()) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    Column {
        Text(label,style=MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick={ expanded=true },modifier=Modifier.fillMaxWidth()) {
                Text(Languages.all.first { it.tag==value }.name+" · "+value)
            }
            DropdownMenu(expanded=expanded,onDismissRequest={ expanded=false; query="" }) {
                OutlinedTextField(query,{ query=it },label={ Text(stringResource(R.string.ui_search_language)) },singleLine=true,modifier=Modifier.padding(8.dp))
                Languages.all.filter { it.tag in allowed && (it.name.contains(query,true)||it.tag.contains(query,true)) }.forEach { lang ->
                    DropdownMenuItem(text={ Text(lang.name+" · "+lang.tag) },onClick={ onSelect(lang.tag); expanded=false; query="" })
                }
            }
        }
    }
}
@Composable
private fun InterpreterScreen(vm:InterpreterViewModel,openOverlay:()->Unit,copy:(String)->Unit,
    preview:(String,String)->Boolean,stopPreview:()->Unit,startDictation:(Speaker)->Unit,stopDictation:()->Unit,dictationStatus:String,openLive:()->Unit,openVoip:()->Unit,openHistory:(String)->Unit,openWhisper:()->Unit,openWebRtc:()->Unit,openSip:(String)->Unit,openPocket:()->Unit,openCompatibility:()->Unit,openPrivateApi:()->Unit,openPhrases:()->Unit,openDocuments:()->Unit,overlayAllowed:Boolean,manualFallbackRequest:Int,openSetup:()->Unit,setupRevision:Int,openManualCaption:(String,String,String)->Unit,openManualTranslator:()->Unit,openGuide:()->Unit,openNativeCaption:()->Unit) {
    val s=vm.state
    var page by rememberSaveable { mutableIntStateOf(if(s.input.isNotBlank())1 else 0) }
    LaunchedEffect(manualFallbackRequest){if(manualFallbackRequest>0)page=1}
    var consent by remember { mutableStateOf(false) }
    var preferredAsr by remember(setupRevision){mutableStateOf(vm.preferences().asr)}
    var largeCaptions by remember(setupRevision){mutableStateOf(vm.preferences().largeCaptions)}
    var wifiOnly by remember { mutableStateOf(true) }
    var packageTag by remember { mutableStateOf("es") }
    var secondary by remember { mutableStateOf("fr") }
    var showModels by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var previewText by remember { mutableStateOf<Pair<String,String>?>(null) }
    var showGlossary by remember { mutableStateOf(false) }
    var showSip by remember{mutableStateOf(false)}
    var sipUrl by remember{mutableStateOf("")}
    var term by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    LaunchedEffect(s.source,s.native,s.mode,s.active,s.paused){previewText=null;stopPreview()}
    LaunchedEffect(s.active){if(!s.active){term="";replacement=""}}
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Icon(painterResource(R.drawable.ic_ci_launcher),contentDescription=null,tint=androidx.compose.ui.graphics.Color.Unspecified,modifier=Modifier.size(40.dp))
            Column(Modifier.weight(1f)){Text("Call Interpreter",style=MaterialTheme.typography.titleLarge);Text("Traducción privada",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
            if(s.active)TextButton(onClick={page=1}){Text(if(s.paused)"Pausada" else "Sesión activa")}
        }
        val scroll=key(page){rememberScrollState()}
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal=20.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        if(page==0){
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
                Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text("TU VOZ, SIN FRONTERAS",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("Habla en tu idioma.",style=MaterialTheme.typography.headlineLarge,color=MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("Traduce texto y conversaciones propias. Las llamadas normales dependen de las funciones del sistema.")
                    Button(onClick={stopDictation();stopPreview();page=1},modifier=Modifier.fillMaxWidth()){Text(if(s.active)"Volver a mi traducción" else "Traducir ahora")}
                }
            }
            FeatureTile("¿Te han llamado en otro idioma?","Consulta opciones para llamadas normales y cómo probar la traducción",R.drawable.ic_ci_call,openGuide)
            SectionHeading("Conversaciones","Elige la modalidad que necesitas")
            if(!BuildConfig.STRICT_OFFLINE)FeatureTile("Llamada VoIP propia","Requiere otra instancia y relay · subtítulos locales",R.drawable.ic_ci_call,openVoip)
            FeatureTile("Interpretación presencial","Reconocimiento continuo en el dispositivo",R.drawable.ic_ci_mic,openLive)
            FeatureTile("Subtítulos de llamadas (experimental)","Prueba local con Live Caption, sin capturar audio",R.drawable.ic_ci_translate,openNativeCaption)
            FeatureTile("Teléfono normal","Guía de traducción del sistema · sin captura de llamadas SIM",R.drawable.ic_ci_translate,openGuide)
            SectionHeading("Sin conexión","Herramientas disponibles según tu edición y modelos")
            FeatureTile("Frases esenciales","Repertorio integrado en seis idiomas",R.drawable.ic_ci_translate,openPhrases)
            FeatureTile("Documentos y subtítulos","Traduce archivos TXT y SRT",R.drawable.ic_ci_file,openDocuments)
            FeatureTile("Estado del dispositivo","Consulta motores, modelos y compatibilidad",R.drawable.ic_ci_settings,openCompatibility)
        }
        if(page==4){
            SectionHeading("Llamadas","Elige entre telefonía del sistema y llamadas propias.")
            CallStatePanel("Teléfono normal / Google Teléfono","No se traduce automáticamente desde Call Interpreter. Consulta las opciones nativas de tu dispositivo.",false)
            FeatureTile("Traducir subtítulos nativos (prueba)","Comprueba si el sistema comparte una vista de Live Caption",R.drawable.ic_ci_translate,openNativeCaption)
            FeatureTile("Ayuda para llamadas normales","Subtítulos instantáneos y traducción del sistema",R.drawable.ic_ci_call,openGuide)
            FeatureTile("Asistente manual","Escribe, traduce y muestra la traducción en PiP",R.drawable.ic_ci_translate,openManualTranslator)
            FeatureTile("Panel de superposición",if(overlayAllowed)"Autorizado · solo texto manual" else "Permiso opcional · alternativa PiP disponible",R.drawable.ic_ci_translate,openOverlay)
            if(!BuildConfig.STRICT_OFFLINE){
                FeatureTile("VoIP propia","Dos instancias, relay privado y modelos preparados",R.drawable.ic_ci_call,openVoip)
                FeatureTile("WebRTC","Laboratorio de voz propia · sin traducción nativa",R.drawable.ic_ci_call,openWebRtc)
            }
            FeatureTile("Probar traducción","Prueba real de texto EN/ES y guía de voz",R.drawable.ic_ci_mic,openGuide)
            FeatureTile("Configuración y permisos","Idiomas, modelos y autorizaciones",R.drawable.ic_ci_settings,openSetup)
        }
        if(page==1){
        SectionHeading("Traducir","Selecciona idiomas y revisa cada mensaje antes de utilizarlo.")
        Text(if(VoskRuntime.included)"ALPHA · Procesamiento local · Historial opcional cifrado" else "ALPHA LITE · Sin Vosk/JNA · Historial opcional cifrado",style=MaterialTheme.typography.labelMedium)
        if(!BuildConfig.MLKIT_INCLUDED)Text("Edición de recuperación: solo frases pretraducidas y funciones sin ML Kit. No incluye traducción neuronal ni detección textual de idioma.",color=MaterialTheme.colorScheme.error)
        if(BuildConfig.STRICT_OFFLINE)Text("Edición estricta: APK sin permiso INTERNET. Importa modelos desde archivos locales. El dictado y TTS de proveedores externos están desactivados.",style=MaterialTheme.typography.bodyMedium)
        Text("Controles principales localizados ES/EN/FR/DE/IT/PT según idioma del sistema; mensajes avanzados todavía en español.",style=MaterialTheme.typography.labelSmall)
        Card { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_modality),style=MaterialTheme.typography.titleMedium)
            Mode.entries.filter{!BuildConfig.STRICT_OFFLINE||it!=Mode.VOIP}.forEach { mode ->
                Row { RadioButton(selected=s.mode==mode,onClick={ if (s.mode != mode) { stopDictation();stopPreview();vm.setMode(mode);consent=false } }); Text(when(mode) {
                    Mode.PHONE_COMPANION -> "Google Teléfono · texto manual"
                    Mode.FACE_TO_FACE -> "Presencial · texto manual"
                    Mode.VOIP -> "VoIP · laboratorio app a app"
                },modifier=Modifier.padding(top=12.dp)) }
            }
            Text(when(s.mode) {
                Mode.PHONE_COMPANION -> "Audio remoto no disponible. No se accede a las llamadas del sistema."
                Mode.FACE_TO_FACE -> "Texto y dictado local breve cuando Android lo permite; no ASR continuo."
                Mode.VOIP -> "Laboratorio independiente: requiere relay WSS propio y otra instancia. Sin telefonía pública ni Google Teléfono."
            })
            if(s.mode==Mode.PHONE_COMPANION) OutlinedButton(onClick=openOverlay) { Text("Abrir panel flotante manual") }
            if(s.mode==Mode.FACE_TO_FACE) OutlinedButton(onClick=openLive) {Text("Interpretación continua presencial (experimental)")}
            if(s.mode==Mode.VOIP&&!BuildConfig.STRICT_OFFLINE) {
                OutlinedButton(onClick=openVoip) {Text("Abrir llamada experimental app a app")}
                OutlinedButton(onClick=openWebRtc){Text("Laboratorio WebRTC nativo")}
                OutlinedButton(onClick={showSip=true}){Text("Laboratorio SIP en navegador")}
                if(showSip){
                    Text("Cliente SIP independiente: sirve sip_lab/public por HTTPS. Sin traducción ni credenciales compartidas.")
                    OutlinedTextField(sipUrl,{sipUrl=it.take(500)},label={Text("URL HTTPS de tu laboratorio")},singleLine=true)
                    Button(onClick={openSip(sipUrl.trim());showSip=false;sipUrl=""},enabled=runCatching{java.net.URI(sipUrl.trim()).let{it.scheme=="https"&&!it.host.isNullOrBlank()&&it.userInfo==null}}.getOrDefault(false)){Text(stringResource(R.string.ui_open_browser))}
                }
            }
        } }
        LanguagePicker("Idioma del interlocutor",s.source,{stopDictation();vm.setSource(it)})
        LanguagePicker("Mi idioma",s.native,{stopDictation();vm.setNative(it)})
        Row{Checkbox(s.autoLanguage,{stopDictation();vm.toggleAutoLanguage(it)},enabled=BuildConfig.MLKIT_INCLUDED);Text("Estabilizar idioma del texto remoto (no ASR acústico)",modifier=Modifier.padding(top=10.dp))}
        if(s.languageHint.isNotBlank())Text(s.languageHint)
        LanguagePicker("Destino adicional (máximo dos)",secondary,{secondary=it})
        OutlinedButton(onClick={ vm.toggleExtra(secondary) }) { Text(if(secondary in s.extra) "Quitar destino" else "Añadir destino") }
        Text("Destinos: "+(listOf(s.native)+s.extra).joinToString(", "))
        Text("Tono de las respuestas")
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Tone.entries.forEach { tone -> FilterChip(selected=s.tone==tone,onClick={vm.setTone(tone)},label={Text(when(tone){Tone.NEUTRAL->"Neutral";Tone.FORMAL->"Formal";Tone.CASUAL->"Informal"})}) }
        }
        } // configuration in translation
        if(page==3){
        SectionHeading("Ajustes","Idiomas, privacidad, recursos y diagnóstico")
        OutlinedButton(onClick={showModels=!showModels},modifier=Modifier.fillMaxWidth()) { Text(if(showModels) "Cerrar centro de idiomas" else "Centro de idiomas y modelos") }
        if(showModels) {
            Card { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ui_translation_packs),style=MaterialTheme.typography.titleMedium)
                Text("El soporte de voz y ASR es independiente. Las descargas usan Internet; traducción sin backend de contenido.")
                Row { Checkbox(wifiOnly,{wifiOnly=it}); Text("Descargar solo por Wi-Fi",modifier=Modifier.padding(top=12.dp)) }
                Button(onClick={vm.prepare(listOf(s.source,s.native)+s.extra,wifiOnly)},enabled=BuildConfig.MLKIT_INCLUDED&&!BuildConfig.STRICT_OFFLINE&&!s.active&&!s.busy){Text(stringResource(R.string.ui_prepare_models))}
                LanguagePicker("Paquete individual",packageTag,{packageTag=it})
                Text(if(packageTag=="en") "Inglés: base del motor" else when(s.models[packageTag]){true->"Instalado";false->"No instalado";null->"Estado sin comprobar"})
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={vm.prepare(listOf(packageTag),wifiOnly)},enabled=BuildConfig.MLKIT_INCLUDED&&!BuildConfig.STRICT_OFFLINE&&!s.active&&!s.busy){Text(stringResource(R.string.ui_download))}
                    OutlinedButton(onClick={vm.delete(packageTag)},enabled=BuildConfig.MLKIT_INCLUDED&&!s.active&&!s.busy&&packageTag!="en"){Text(stringResource(R.string.ui_delete))}
                }
                OutlinedButton(onClick={vm.refreshModels()},enabled=!s.busy){Text(stringResource(R.string.ui_check_models))}
                if (s.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    OutlinedButton(onClick = vm::cancelWork) { Text("Cancelar la espera") }
                }
                Text(s.message, style = MaterialTheme.typography.bodySmall)
            } }
        }
        } // model settings
        if(page==1){
        if(!s.active) {
            Row { Checkbox(consent,{consent=it}); Text("He informado a los participantes y tengo autorización para procesar este texto.",modifier=Modifier.padding(top=8.dp)) }
            Button(onClick={vm.start(consent)},enabled=consent&&s.mode!=Mode.VOIP&&!s.busy,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_start_manual))}
        } else {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick={if(s.paused) vm.resume() else {stopDictation();stopPreview();vm.pause()}}){Text(if(s.paused)"Continuar" else "Pausar")}
                Button(onClick={stopDictation();stopPreview();vm.end();consent=false;previewText=null}){Text(stringResource(R.string.ui_stop_clear))}
            }
        }
        if(!BuildConfig.STRICT_OFFLINE && s.mode==Mode.FACE_TO_FACE && s.active && !s.paused) {
            Text("Dictado local breve (Android 12+ compatible). No se utiliza durante llamadas.")
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick={startDictation(Speaker.LOCAL)},enabled=!s.busy){Text(stringResource(R.string.ui_local_voice))}
                OutlinedButton(onClick={startDictation(Speaker.REMOTE)},enabled=!s.busy){Text(stringResource(R.string.ui_other_voice))}
                TextButton(onClick=stopDictation){Text(stringResource(R.string.ui_stop))}
            }
            if(dictationStatus.isNotBlank()) Text(dictationStatus)
        }
        SectionHeading("Mensaje","Escribe o dicta el texto que quieres interpretar.")
        OutlinedTextField(value=s.input,onValueChange={stopDictation();vm.input(it)},label={Text(stringResource(R.string.ui_source_text))},modifier=Modifier.fillMaxWidth(),minLines=4)
        OutlinedButton(onClick=vm::detect,enabled=BuildConfig.MLKIT_INCLUDED&&s.active&&!s.paused&&!s.busy&&s.input.isNotBlank()){Text(stringResource(R.string.ui_identify))}
        val distinctLanguages = s.source != s.native
        val remoteDestination = distinctLanguages || s.extra.any { it != s.source } || s.autoLanguage
        if (!distinctLanguages) Text("Para traducir tu respuesta, elige un idioma distinto para el interlocutor.")
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={vm.translate(Speaker.REMOTE)},enabled=remoteDestination&&s.active&&!s.paused&&!s.busy&&s.input.isNotBlank(),modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_remote))}
            Button(onClick={vm.translate(Speaker.LOCAL)},enabled=distinctLanguages&&s.active&&!s.paused&&!s.busy&&s.input.isNotBlank(),modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_my_reply))}
        }
        if(s.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); OutlinedButton(onClick=vm::cancelWork){Text(stringResource(R.string.ui_cancel_operation))} }
        Text(s.message,style=MaterialTheme.typography.bodyMedium)
        if(s.degraded)Text("Ahorro de recursos: destinos secundarios limitados.",color=MaterialTheme.colorScheme.error)
        OutlinedButton(onClick={showGlossary=!showGlossary}){Text("Glosario temporal ("+s.glossary.size+")")}
        if(showGlossary) {
            Text("Coincidencia exacta "+s.source+" → "+s.native+". No se almacena al cerrar la sesión.")
            OutlinedTextField(term,{term=it.take(80)},label={Text("Término original")})
            OutlinedTextField(replacement,{replacement=it.take(120)},label={Text("Traducción preferida")})
            Button(onClick={vm.addGlossary(term,replacement);term="";replacement=""},enabled=term.isNotBlank()&&replacement.isNotBlank()&&!s.busy){Text("Añadir término")}
            s.glossary.forEach{entry->Row{
                Text(entry.from+" → "+entry.to+": "+entry.term+" / "+entry.replacement,modifier=Modifier.weight(1f))
                TextButton(onClick={vm.removeGlossary(entry)}){Text("Quitar")}
            }}
        }
        if(s.history.isNotEmpty())SectionHeading("Conversación","Original y traducciones por separado")
        s.history.asReversed().forEach { turn ->
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=if(turn.speaker==Speaker.LOCAL)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text((if(turn.speaker==Speaker.LOCAL)"Tú" else "Interlocutor")+" · "+turn.source,style=MaterialTheme.typography.labelLarge)
                Text(turn.original)
                turn.translations.forEach { (tag,text) ->
                    HorizontalDivider()
                    Text(tag,style=MaterialTheme.typography.labelMedium)
                    Text(text,style=MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick={copy(text)}) {Text(stringResource(R.string.ui_copy))}
                    if(s.mode==Mode.PHONE_COMPANION)TextButton(onClick={openManualCaption(turn.original,text,tag)}){Text("Mostrar traducción en ventana PiP")}
                }
                val phraseTargets=turn.risks.filter{it.startsWith("PHRASEBOOK_EXACT:")}
                if(phraseTargets.isNotEmpty())Text("Frase pretraducida local: "+phraseTargets.joinToString{it.substringAfter(":")})
                val warnings=turn.risks.filterNot{it.startsWith("PHRASEBOOK_EXACT:")}
                if(warnings.isNotEmpty()) Text("Revisar: "+warnings.joinToString(", "),color=MaterialTheme.colorScheme.error)
            } }
        }
        if(s.replies.isNotEmpty()) {
            Text("Sugerencias bilingües · revisar antes de usar",style=MaterialTheme.typography.titleLarge)
            s.replies.forEach { reply ->
                Card { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(reply.foreign,style=MaterialTheme.typography.titleMedium)
                    Text(reply.native)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick={copy(reply.foreign)}){Text(stringResource(R.string.ui_copy))}
                        OutlinedButton(onClick={vm.editReply(reply)}){Text(stringResource(R.string.ui_edit))}
                    }
                    if(!BuildConfig.STRICT_OFFLINE && s.mode==Mode.FACE_TO_FACE) OutlinedButton(onClick={previewText=reply.foreign to s.source}){Text("Previsualizar voz genérica")}
                } }
            }
        }
        if(notice.isNotEmpty()) Text(notice)
        if(!BuildConfig.STRICT_OFFLINE&&s.mode==Mode.FACE_TO_FACE) OutlinedButton(onClick=stopPreview){Text("Detener reproducción")}
        if(s.active && s.history.isNotEmpty()){
            OutlinedButton(onClick=vm::notes){Text("Extraer notas de la sesión")}
            if(s.notes.isNotEmpty()){
                Text("Extractos para revisión (no son acuerdos inferidos)",style=MaterialTheme.typography.titleMedium)
                s.notes.forEach{note->Text((if(note.isQuestion)"Pregunta · " else "Extracto · ")+note.language+": "+note.text)}
                Row{
                    TextButton(onClick={copy(s.notes.joinToString("\\n"){it.language+": "+it.text})}){Text("Copiar extractos")}
                    TextButton(onClick=vm::clearNotes){Text(stringResource(R.string.ui_hide))}
                }
            }
        }
        } // translation workspace
        if(page==2){
        SectionHeading("Herramientas","Modelos locales y funciones avanzadas")
        Card{Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("IA generativa local · Gemini Nano",style=MaterialTheme.typography.titleMedium)
            if(!vm.nanoIncluded)Text("Edición básica: las respuestas locales por intención siguen disponibles. Compilación avanzada opcional.")
            else{
                Text(s.nanoStatus)
                Text("Experimental, solo ES/EN, dispositivo compatible y Activity visible. No envía respuestas ni utiliza IA en nube como respaldo.")
                if(!s.active){
                    OutlinedButton(onClick={vm.checkNano()},enabled=!s.busy&&!s.nanoBusy){Text("Comprobar disponibilidad")}
                    OutlinedButton(onClick={vm.checkNano(true)},enabled=!s.busy&&!s.nanoBusy){Text("Preparar modelo local")}
                }else if(!s.paused){
                    OutlinedButton(onClick=vm::suggestNano,enabled=!s.busy&&!s.nanoBusy&&s.history.isNotEmpty()){Text("Solicitar borradores locales")}
                    s.nanoReplies.forEach{reply->
                        Text(reply.foreign);Text(reply.native)
                        Row{
                            TextButton(onClick={vm.editReply(reply)}){Text("Revisar y editar")}
                            TextButton(onClick={copy(reply.foreign)}){Text("Copiar borrador")}
                        }
                    }
                }
                if(s.nanoBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }}
        Card{Column(Modifier.padding(12.dp)){
            Text("Historial local opcional",style=MaterialTheme.typography.titleMedium)
            Text("No se guarda automáticamente. Una copia cifrada requiere autorización y desbloqueo.")
            if(s.active&&s.history.isNotEmpty())OutlinedButton(onClick={openHistory(vm.historyText())}){Text("Revisar y guardar copia")}
            OutlinedButton(onClick={openHistory("")}){Text(stringResource(R.string.ui_open_history))}
        }}
        FeatureTile("Whisper","Transcripción y traducción de voz local",R.drawable.ic_ci_mic,openWhisper)
        FeatureTile("Voice Twin","Perfil de voz local · PocketTTS",R.drawable.ic_ci_mic,openPocket)
        FeatureTile("Frases sin Internet","Repertorio y paquetes importados",R.drawable.ic_ci_translate,openPhrases)
        FeatureTile("Traductor de archivos","TXT y SRT con formato conservado",R.drawable.ic_ci_file,openDocuments)
        if(!BuildConfig.STRICT_OFFLINE){
            FeatureTile("API privada","Traducción voluntaria en tu propio servidor",R.drawable.ic_ci_lock,openPrivateApi)
            FeatureTile("WebRTC","Laboratorio de llamadas propias",R.drawable.ic_ci_call,openWebRtc)
        }
        }
        if(page==3){
        OutlinedButton(onClick=openSetup,enabled=!s.active&&!s.busy,modifier=Modifier.fillMaxWidth()){Text("Configuración inicial y permisos")}
        FeatureTile("Ayuda y pruebas","Guías de llamadas, modelos, permisos y diagnóstico",R.drawable.ic_ci_file,openGuide)
        FeatureTile("Compatibilidad","Comprueba los recursos y modelos disponibles",R.drawable.ic_ci_settings,openCompatibility)
        Card{Column(Modifier.padding(12.dp)){
            Text("Preferencias locales",style=MaterialTheme.typography.titleMedium)
            Text("Guarda idiomas actuales, tono, motor preferido y tamaño de subtítulos. Nunca texto, credenciales ni autorizaciones.")
            AsrChoice.entries.forEach{item->Row{RadioButton(preferredAsr==item,{preferredAsr=item});Text(item.name,modifier=Modifier.padding(top=10.dp))}}
            Row{Checkbox(largeCaptions,{largeCaptions=it});Text("Subtítulos grandes",modifier=Modifier.padding(top=10.dp))}
            Button(enabled=!s.active,onClick={vm.savePreferences(preferredAsr,largeCaptions)}){Text("Guardar preferencias")}
            OutlinedButton(enabled=!s.active,onClick={vm.resetPreferences();preferredAsr=AsrChoice.AUTO;largeCaptions=true}){Text("Restablecer preferencias")}
        }}
        Text(stringResource(R.string.ui_diagnostics),style=MaterialTheme.typography.titleLarge)
        Text("Motor: "+(if(BuildConfig.MLKIT_INCLUDED)"ML Kit" else "frases exactas")+" · ASR: no conectado · Voice Twin: no conectado")
        Text("Último tiempo de traducción: "+(s.latencyMs?.let{it.toString()+" ms"}?:"sin medición"))
        Text("P50/P95 (ms): "+(Latencies.percentile(s.latencies,.5)?.toString()?:"—")+" / "+(Latencies.percentile(s.latencies,.95)?.toString()?:"—"))
        OutlinedButton(onClick={copy(vm.diagnostics())}){Text("Copiar diagnóstico sin contenido")}
        Text("Sesiones: RAM por defecto. Historial persistente solo por petición explícita.")
        }
        Spacer(Modifier.height(8.dp))
        }
        NavigationBar(containerColor=MaterialTheme.colorScheme.surface){
            val labels=listOf("Inicio","Traducir","Herram.","Ajustes","Llamadas")
            val symbols=listOf(R.drawable.ic_ci_home,R.drawable.ic_ci_translate,R.drawable.ic_ci_tools,R.drawable.ic_ci_settings,R.drawable.ic_ci_call)
            labels.forEachIndexed{index,label->NavigationBarItem(selected=page==index,onClick={if(page!=index){stopDictation();stopPreview();previewText=null;consent=false;page=index}},icon={Icon(painterResource(symbols[index]),contentDescription=null,modifier=Modifier.size(23.dp))},label={Text(label,style=MaterialTheme.typography.labelSmall)},alwaysShowLabel=true)}
        }
    }
    previewText?.let { (text,tag) ->
        AlertDialog(onDismissRequest={previewText=null},title={Text("Escuchar voz genérica")},
            text={Text("Solo para una prueba presencial fuera de llamadas telefónicas. No es tu voz personalizada.")},
            confirmButton={TextButton(onClick={notice=if(preview(text,tag))"Reproducción local solicitada." else "Voz sin conexión no disponible.";previewText=null}){Text(stringResource(R.string.ui_listen))}},
            dismissButton={TextButton(onClick={previewText=null}){Text(stringResource(R.string.ui_cancel))}})
    }
}
