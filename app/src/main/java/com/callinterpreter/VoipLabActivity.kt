package com.callinterpreter

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.app.NotificationManager
import android.app.Activity
import android.app.KeyguardManager
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import android.os.PersistableBundle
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.callinterpreter.core.RoomInvite
import com.callinterpreter.core.SpokenDraft
import com.callinterpreter.core.SpokenReply
import com.callinterpreter.core.OfflinePhrases
import com.callinterpreter.core.AsrChoice
import com.callinterpreter.core.CallReadiness

class VoipLabActivity:ComponentActivity() {
    private var notice by mutableStateOf("")
    private var checkRevision by mutableIntStateOf(0)
    override fun onResume(){super.onResume();checkRevision++}
    private var pocketAuthAt by mutableLongStateOf(-1L)
    private var screenEpoch by mutableLongStateOf(0L)
    private var awaitingCredential=false
    private val pocketAuth=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        awaitingCredential=false
        pocketAuthAt=if(result.resultCode==Activity.RESULT_OK)SystemClock.elapsedRealtime() else -1L
        notice=if(pocketAuthAt>=0) "Perfil desbloqueado. Revisa y confirma el mensaje." else "Autenticación cancelada."
    }
    @Suppress("DEPRECATION")
    private fun unlockPocket(){
        pocketAuthAt=-1L
        val guard=getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val request=guard.createConfirmDeviceCredentialIntent("Perfil vocal local","Autoriza el uso de tu propia voz")
        if(request!=null){awaitingCredential=true;pocketAuth.launch(request)} else notice="Configura primero una credencial segura del dispositivo."
    }
    private val micPermission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        notice="Revisa permisos; autoriza y pulsa conectar de nuevo."
    }
    private fun connect(url:String,code:String,remote:String,native:String,consent:Boolean,asr:AsrChoice){
        if(!consent || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        val permissions=mutableListOf<String>()
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)permissions.add(Manifest.permission.RECORD_AUDIO)
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        if(permissions.isNotEmpty()){micPermission.launch(permissions.toTypedArray());return}
        val manager=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        VoipSessionService.setupNotification(manager)
        if(!manager.areNotificationsEnabled() || manager.getNotificationChannel(VoipSessionService.CHANNEL).importance==NotificationManager.IMPORTANCE_NONE){
            notice="Activa las notificaciones para poder colgar desde segundo plano.";return
        }
        val id=VoipServiceStore.reserve(url,code,remote,native,asr)?:run{notice="Ya hay una sesión o importación activa.";return}
        try{
            startForegroundService(Intent(this,VoipSessionService::class.java)
                .setAction(VoipSessionService.START).putExtra(VoipSessionService.OWNER,id))
        }catch(e:RuntimeException){VoipServiceStore.finish(id,"Android rechazó el inicio visible del servicio.")}
    }
    private fun copy(text:String) {
        val clip=ClipData.newPlainText("Call Interpreter",text)
        clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {InterpreterTheme {
            val s by VoipServiceStore.state.collectAsState()
            var endpoint by remember{mutableStateOf("")}
            var code by remember{mutableStateOf("")}
            val prefs=remember{PreferenceStore(this@VoipLabActivity).load()}
            var remote by remember{mutableStateOf(prefs.source)}
            var native by remember{mutableStateOf(prefs.native)}
            var callAsr by remember{mutableStateOf(prefs.asr)}
            var allowVoiceOnly by remember(remote,native,callAsr,checkRevision){mutableStateOf(false)}
            var prepared by remember(remote,native,callAsr,checkRevision){mutableStateOf<Boolean?>(null)}
            var checkText by remember(remote,native,callAsr,checkRevision){mutableStateOf("Comprobando preparación…")}
            LaunchedEffect(remote,native,callAsr,checkRevision,s.session){
                if(s.session!=null)return@LaunchedEffect
                prepared=null;allowVoiceOnly=false
                try{
                    val available=RuntimePolicy.choose(this@VoipLabActivity,remote,callAsr)
                    val direct=available==AsrChoice.WHISPER&&native=="en"
                    val mt=if(direct||remote==native)true else if(BuildConfig.MLKIT_INCLUDED)withTimeoutOrNull(6000){val engine=LocalTranslation();engine.ready(remote)&&engine.ready(native)} else false
                    val ok=CallReadiness.ready(available,mt)
                    prepared=ok
                    checkText=buildString{
                        append(if(available==null)"Falta un modelo ASR compatible o recursos suficientes." else "Motor RX previsto: "+available.name+".")
                        append(if(mt==true)" Traducción preparada según paquetes comprobados." else if(mt==null)" No se pudo comprobar MT a tiempo." else " Faltan paquetes MT para traducción libre.")
                        append(" No es una prueba de voz; los recursos pueden cambiar.")
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){prepared=false;checkText="No se pudo comprobar la preparación. Revisa modelos y recursos."}
            }
            var consent by remember{mutableStateOf(false)}
            var showCode by remember{mutableStateOf(false)}
            var draft by remember{mutableStateOf<SpokenDraft?>(null)}
            var spokenText by remember{mutableStateOf("")}
            var disclosed by remember{mutableStateOf(false)}
            var privateVoice by remember{mutableStateOf(false)}
            var localPocket by remember{mutableStateOf(false)}
            var voiceEndpoint by remember{mutableStateOf("")}
            var voiceToken by remember{mutableStateOf("")}
            val active=s.session!=null
            var manualText by remember{mutableStateOf("")}
            var manualBusy by remember{mutableStateOf(false)}
            var manualWarning by remember{mutableStateOf("")}
            var manualJob by remember{mutableStateOf<Job?>(null)}
            var manualRevision by remember{mutableLongStateOf(0L)}
            val uiScope=rememberCoroutineScope()
            fun openDraft(text:String){
                spokenText=text.take(220);disclosed=false;privateVoice=false;localPocket=false;pocketAuthAt=-1L;voiceEndpoint="";voiceToken=""
                val session=s.session?:return
                draft=SpokenDraft(session,s.turns.lastOrNull()?.id,s.remoteLang,spokenText)
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Llamada traducida",style=MaterialTheme.typography.headlineMedium)
                CallStatePanel(if(s.connected)"Llamada conectada" else if(active)"Conectando…" else "Configura tu llamada",if(s.connected)s.nativeLang+" ↔ "+s.remoteLang+" · "+(if(s.muted)"Micrófono silenciado" else "Micrófono activo") else "Dos instancias · relay WSS propio",s.connected)
                if(!active){
                    Text("No recibe llamadas de tu número SIM. Necesitas otro teléfono con Call Interpreter y un servidor relay propio. No usar para conversaciones sensibles.",color=MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick={startActivity(Intent(this@VoipLabActivity,CallHelpActivity::class.java))},modifier=Modifier.fillMaxWidth()){Text("Cómo configurar y probar una llamada")}
                }
                if(!active){
                    OutlinedTextField(endpoint,{endpoint=it.take(500);consent=false},label={Text("Dirección del relay privado (wss://…)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(code,{code=it.trim().take(43);consent=false},label={Text("Código de invitación de un solo uso")},singleLine=true,
                        visualTransformation=if(showCode)androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        OutlinedButton(onClick={RoomInvite.create().use{code=it.code};consent=false}){Text(stringResource(R.string.ui_generate))}
                        OutlinedButton(onClick={showCode=!showCode}){Text(if(showCode)"Ocultar" else "Mostrar")}
                        OutlinedButton(onClick={copy(code)},enabled=code.length==43){Text(stringResource(R.string.ui_copy))}
                    }
                    Text("Comparte el código únicamente con el interlocutor autorizado por un canal de confianza. Genera uno nuevo para cada llamada.")
                    LanguagePicker("Idioma del interlocutor",remote,{remote=it;consent=false})
                    LanguagePicker("Mi idioma",native,{native=it;consent=false})
                    Text("Reconocimiento de la voz recibida")
                    AsrChoice.entries.forEach{item->Row{RadioButton(callAsr==item,{callAsr=item;consent=false});Text(item.name,modifier=Modifier.padding(top=10.dp))}}
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.secondaryContainer)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(if(prepared==true)"Preparación de subtítulos" else "Revisa antes de conectar",style=MaterialTheme.typography.titleMedium)
                        Text(checkText)
                        if(prepared==null)LinearProgressIndicator(Modifier.fillMaxWidth())
                        OutlinedButton(onClick={checkRevision++;consent=false}){Text("Volver a comprobar")}
                        if(prepared==false){
                            OutlinedButton(onClick={startActivity(Intent(this@VoipLabActivity,SetupActivity::class.java))}){Text("Preparar paquetes de traducción")}
                            OutlinedButton(onClick={startActivity(Intent(this@VoipLabActivity,LiveInterpreterActivity::class.java))}){Text("Preparar modelo Vosk")}
                            if(WhisperEngine.included)OutlinedButton(onClick={startActivity(Intent(this@VoipLabActivity,WhisperActivity::class.java))}){Text("Preparar modelo Whisper")}
                            Row{Checkbox(allowVoiceOnly,{allowVoiceOnly=it;consent=false});Text("Acepto conectar aunque no haya traducción.",modifier=Modifier.padding(top=10.dp))}
                        }
                    }}
                    Text("ASR remoto: Vosk si está preparado; Whisper multilingüe por fragmentos si falta Vosk y hay recursos. Si no hay motor compatible, continúa la voz humana.")
                    Row{Checkbox(consent,{consent=it});Text("He informado al interlocutor de la traducción, autorizo mi micrófono y acepto el relay seleccionado.",modifier=Modifier.padding(top=8.dp))}
                    Button(onClick={connect(endpoint,code,remote,native,consent,callAsr);consent=false},enabled=CallReadiness.mayConnect(prepared,allowVoiceOnly,consent)&&code.length==43&&endpoint.startsWith("wss://"),modifier=Modifier.fillMaxWidth()){Text(if(prepared==true)"Conectar con subtítulos previstos" else "Conectar sin garantía de traducción")}
                }else{
                    Text("Puedes cambiar de aplicación. La notificación permite volver y colgar. Android puede interrumpir el servicio.")
                    OutlinedButton(onClick={startActivity(Intent(this@VoipLabActivity,CaptionActivity::class.java).putExtra("kind","voip").putExtra("session",s.session))},enabled=s.connected,modifier=Modifier.fillMaxWidth()){Text("Abrir subtítulos grandes/flotantes")}
                    if(s.connected) Text(if(s.muted)"Envío silenciado; usa la notificación para reactivar." else "Envío activo; usa la notificación para silenciar.")
                    Button(onClick={VoipServiceStore.cancelPending();stopService(Intent(this@VoipLabActivity,VoipSessionService::class.java));code="";consent=false},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error,contentColor=MaterialTheme.colorScheme.onError)){Text(stringResource(R.string.ui_hangup_clear))}
                }
                Text(s.status,style=MaterialTheme.typography.titleMedium)
                Text(s.interpreter);if(notice.isNotEmpty())Text(notice)
                Text(if(TelecomBridge.included)"Core-Telecom experimental" else "Gestión de audio propia (edición básica)")
                if(s.telecomRoute.isNotBlank())Text("Ruta Telecom: "+s.telecomRoute)
                if(active)SectionHeading("Interlocutor","Voz recibida · original y traducción")
                if(s.partial.isNotBlank()){Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.secondaryContainer)){Column(Modifier.padding(16.dp)){Text("PROVISIONAL",style=MaterialTheme.typography.labelLarge);Text(s.partial);if(s.partialTranslation.isNotBlank())Text(s.partialTranslation,style=MaterialTheme.typography.titleLarge)}}}
                s.turns.asReversed().forEach{turn->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                    Text("Interlocutor · "+(turn.language?:s.remoteLang),style=MaterialTheme.typography.labelMedium)
                    Text(turn.original.ifBlank{"Traducción directa; original no transcrito."},color=MaterialTheme.colorScheme.onSurfaceVariant);HorizontalDivider(Modifier.padding(vertical=8.dp));Text(turn.translation?:turn.translationIssue?:"Procesando…",style=MaterialTheme.typography.titleLarge)
                    turn.translationLatencyMs?.let{Text("Procesamiento: "+it+" ms",style=MaterialTheme.typography.labelSmall)}
                }}}
                Text(s.localInterpreter,style=MaterialTheme.typography.titleMedium)
                if(s.localPartial.isNotBlank()){Text("Tú (provisional): "+s.localPartial);if(s.localPartialTranslation.isNotBlank())Text("Traducción provisional: "+s.localPartialTranslation)}
                s.localTurns.asReversed().forEach{turn->Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){Column(Modifier.padding(12.dp)){
                    Text("Tú · "+s.nativeLang,style=MaterialTheme.typography.labelMedium)
                    Text(turn.original);HorizontalDivider(Modifier.padding(vertical=8.dp));Text(turn.translation?:turn.translationIssue?:"Procesando…",style=MaterialTheme.typography.titleLarge)
                    turn.translationLatencyMs?.let{Text("Procesamiento: "+it+" ms",style=MaterialTheme.typography.labelSmall)}
                    if(s.connected&&!s.muted&&!s.voiceBusy&&turn.translation!=null&&turn.translation.length<=220&&s.remoteLang in SpokenReply.supportedLanguages){
                        OutlinedButton(onClick={openDraft(turn.translation)}){Text("Revisar y transmitir mi frase traducida")}
                    }
                }}}
                if(s.connected&&!s.muted&&s.remoteLang in SpokenReply.supportedLanguages){
                    Card{Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("Redactar mi propio mensaje",style=MaterialTheme.typography.titleMedium)
                        Text("Escribe en "+s.nativeLang+"; se traduce localmente a "+s.remoteLang+" antes de aprobar.")
                        OutlinedTextField(manualText,{manualRevision++;manualJob?.cancel();manualBusy=false;manualWarning="";manualText=it.take(220)},label={Text("Mi mensaje")},modifier=Modifier.fillMaxWidth())
                        OutlinedButton(enabled=manualText.isNotBlank()&&!manualBusy&&!s.voiceBusy,onClick={
                            val initial=VoipServiceStore.state.value;val input=manualText.trim();val epoch=screenEpoch
                            val revision=++manualRevision
                            manualBusy=true;manualWarning=""
                            manualJob=uiScope.launch{
                                try{
                                    val output=OfflinePhrases.exact(input,initial.nativeLang,initial.remoteLang)?:withTimeoutOrNull(6000){LocalTranslation().translate(input,initial.nativeLang,initial.remoteLang)}
                                    val current=VoipServiceStore.state.value
                                    if(revision==manualRevision&&epoch==screenEpoch&&initial.session==current.session&&initial.turns.lastOrNull()?.id==current.turns.lastOrNull()?.id&&current.connected&&!current.muted){
                                        if(output.isNullOrBlank()||output.length>220)manualWarning="Traducción no disponible o demasiado larga. Acorta el texto o prepara los modelos."
                                        else{openDraft(output);manualWarning="Revisa especialmente nombres, cifras y negaciones."}
                                    }
                                }catch(e:CancellationException){throw e}catch(e:Exception){if(revision==manualRevision)manualWarning="No se pudo traducir localmente."}
                                finally{if(revision==manualRevision)manualBusy=false}
                            }
                        }){Text("Traducir y revisar")}
                        if(manualBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(manualWarning.isNotBlank())Text(manualWarning)
                    }}
                }
                if(s.replies.isNotEmpty()){
                    Text("Sugerencias bilingües · no se envían automáticamente",style=MaterialTheme.typography.titleMedium)
                    s.replies.forEach{reply->Card{Column(Modifier.padding(12.dp)){
                        Text(reply.foreign);Text(reply.native);OutlinedButton(onClick={copy(reply.foreign)}){Text(stringResource(R.string.ui_copy_reply))}
                        if(s.connected&&!s.muted&&!s.voiceBusy&&s.remoteLang in SpokenReply.supportedLanguages)OutlinedButton(onClick={openDraft(reply.foreign)}){Text(stringResource(R.string.ui_preview_reply))}
                    }}}
                }
                if(s.voiceStatus.isNotBlank())Text(s.voiceStatus)
                if(s.voiceBusy)OutlinedButton(onClick=VoipServiceStore::stopSpeech){Text(stringResource(R.string.ui_speech_stop))}
                Text("Eventos de pérdida TX: "+s.droppedTx+" · RX: "+s.droppedRx)
                Text("Reinicios ASR por discontinuidad: TX "+s.asrResetsTx+" · RX "+s.asrResetsRx)
                if(s.connected)Text("Nivel de entrada relativo: "+s.inputDbfs+" dBFS (no dB SPL)")
                OutlinedButton(onClick={finish()}){Text(stringResource(R.string.ui_back))}
            }
            LaunchedEffect(s.session){if(s.session!=null || s.status!="Sin llamada")code=""}
            LaunchedEffect(s.session,s.turns.lastOrNull()?.id,s.muted,screenEpoch){manualRevision++;manualJob?.cancel();manualBusy=false;manualText="";manualWarning="";draft=null;spokenText="";disclosed=false;privateVoice=false;localPocket=false;pocketAuthAt=-1L;voiceEndpoint="";voiceToken=""}
            draft?.let{pending->
                AlertDialog(onDismissRequest={draft=null;spokenText="";disclosed=false;voiceToken="";voiceEndpoint=""},
                    title={Text("Autorizar mensaje sintetizado")},
                    text={Column(Modifier.verticalScroll(rememberScrollState())){
                        Text("La síntesis se anunciará al interlocutor y sustituirá temporalmente el envío humano.")
                        if(pending.language in SpokenReply.privateLanguages)Row{Checkbox(privateVoice,{privateVoice=it;localPocket=false;disclosed=false});Text("Usar mi perfil vocal en servidor privado")}
                        if(PocketVoiceEngine.included && pending.language=="en"){
                            Row{Checkbox(localPocket,{localPocket=it;privateVoice=false;disclosed=false;pocketAuthAt=-1L});Text("Usar mi perfil vocal local PocketTTS")}
                            if(localPocket){Text("Requiere modelo instalado, referencia propia cifrada y credencial del dispositivo.");OutlinedButton(onClick={disclosed=false;unlockPocket()}){Text("Desbloquear perfil local")}}
                        }
                        if(privateVoice){
                            Text("Solo si controlas el servidor y has registrado tu propia voz. Se enviará el texto exacto y el idioma por HTTPS; no se envía la conversación completa ni muestras de voz. No hay fallback silencioso.")
                            OutlinedTextField(voiceEndpoint,{voiceEndpoint=it;disclosed=false},label={Text("https://servidor-privado")},singleLine=true)
                            OutlinedTextField(voiceToken,{voiceToken=it.take(43);disclosed=false},label={Text("Token privado")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
                        }else if(!localPocket)Text("Voz genérica instalada, sin servidor de síntesis.")
                        OutlinedTextField(spokenText,{spokenText=it.take(220);disclosed=false},label={Text("Texto exacto a transmitir")})
                        Text(SpokenReply.disclosedText(pending.copy(text=spokenText))?:"Texto no válido.")
                        Row{Checkbox(disclosed,{disclosed=it});Text("He informado al interlocutor y apruebo este texto.")}
                    }},
                    confirmButton={TextButton(enabled=disclosed&&SpokenReply.disclosedText(pending.copy(text=spokenText))!=null&&(!privateVoice||(voiceEndpoint.startsWith("https://")&&voiceToken.length==43))&&(!localPocket||pocketAuthAt>=0),
                        onClick={if(localPocket&&(pocketAuthAt<0||SystemClock.elapsedRealtime()-pocketAuthAt>=25000)){pocketAuthAt=-1L;disclosed=false;notice="Vuelve a desbloquear el perfil local."}else if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){VoipServiceStore.speak(pending.copy(text=spokenText),when{localPocket->VoiceProvider.Pocket;privateVoice->PrivateVoiceConfig(voiceEndpoint,voiceToken);else->null});draft=null;spokenText="";disclosed=false;voiceToken="";voiceEndpoint="";pocketAuthAt=-1L}}){Text(stringResource(R.string.ui_transmit))}},
                    dismissButton={TextButton(onClick={draft=null;spokenText="";disclosed=false;voiceToken="";voiceEndpoint=""}){Text(stringResource(R.string.ui_cancel))}})
            }
        }}
    }
    override fun onStop(){pocketAuthAt=-1L;if(!awaitingCredential)screenEpoch++;VoipServiceStore.stopSpeech();super.onStop()}
}
