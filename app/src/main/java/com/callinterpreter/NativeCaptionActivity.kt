package com.callinterpreter

import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Bundle
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.callinterpreter.core.ContextualReplies
import com.callinterpreter.core.NativeCaptionCandidate
import com.callinterpreter.core.NativeCaptionProbeObservation
import com.callinterpreter.core.NativeCaptionSample
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class NativeCaptionActivity:ComponentActivity(){
    private companion object {
        const val STOP_NATIVE_CAPTIONS = "com.callinterpreter.STOP_NATIVE_CAPTIONS"
    }

    private fun enterCaptionPip() {
        val stopIntent = Intent(this, NativeCaptionActivity::class.java)
            .setAction(STOP_NATIVE_CAPTIONS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val action = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Detener y borrar",
            "Detener subtítulos y borrar el texto",
            PendingIntent.getActivity(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)
        )
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
            .setActions(listOf(action)).build()
        if (!runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)) {
            notice = "PiP no disponible. Prueba pantalla dividida."
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == STOP_NATIVE_CAPTIONS) {
            NativeCaptionSession.stop()
            finish()
        }
    }

    private var mini by mutableStateOf(false)
    private var notice by mutableStateOf("")
    private var registered=false
    private var removeModeListener: (() -> Unit)? = null

    @RequiresApi(31)
    private fun observeCallMode(audio: AudioManager): () -> Unit {
        val listener = AudioManager.OnModeChangedListener { mode ->
            // Stop on a transition away from call mode even between polling ticks.
            if (!isDestroyed && mode != AudioManager.MODE_IN_CALL) {
                NativeCaptionSession.valid(inCall = false, locked = false)
            }
        }
        audio.addOnModeChangedListener(mainExecutor, listener)
        return { audio.removeOnModeChangedListener(listener) }
    }
    private var modelCheckRevision by mutableIntStateOf(0)
    override fun onResume(){super.onResume();modelCheckRevision++}
    private val screenOff=object:BroadcastReceiver(){override fun onReceive(context:Context?,intent:Intent?){NativeCaptionSession.stop("Pantalla apagada.");finish()}}
    private fun callActive()=(getSystemService(AUDIO_SERVICE) as AudioManager).mode==AudioManager.MODE_IN_CALL
    private fun locked() = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceLocked ||
        !(getSystemService(POWER_SERVICE) as PowerManager).isInteractive

    private fun sessionCurrent(epoch: Long) = NativeCaptionSession.valid(callActive(), locked()) &&
        NativeCaptionSession.state.value.epoch == epoch

    private fun captionCurrent(epoch: Long, revision: Long) =
        sessionCurrent(epoch) && NativeCaptionSession.mayPublish(epoch, revision)

    private suspend fun localResult(transform: suspend () -> String): String? =
        try {
            withTimeoutOrNull(6000) { transform() }?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_MODERATE) {
            NativeCaptionSession.stop("Memoria insuficiente. Se detuvo la sesión local.")
        }
    }
    private fun copy(text: String, label: String = "Respuesta revisada") {
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    private fun probeDetails(counts: Map<NativeCaptionProbeObservation, Int>): String {
        fun count(observation: NativeCaptionProbeObservation) = counts[observation] ?: 0
        return listOf(
            "Eventos de Live Caption · ${counts.values.sum()}",
            "Sin cambio de texto · ${count(NativeCaptionProbeObservation.NON_TEXT_EVENT)}",
            "Sin fuente accesible · ${count(NativeCaptionProbeObservation.NO_SOURCE)}",
            "Sin identificador de vista · ${count(NativeCaptionProbeObservation.NO_VIEW_ID)}",
            "Protegidos o fuera del filtro · ${count(NativeCaptionProbeObservation.REJECTED)}",
            "Con vista elegible · ${count(NativeCaptionProbeObservation.ELIGIBLE)}",
        ).joinToString("\n")
    }

    private fun settings(){
        NativeCaptionSession.stop()
        try{startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
        catch(e:RuntimeException){notice="Abre Ajustes > Accesibilidad manualmente."}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if (intent.action == STOP_NATIVE_CAPTIONS) {
            NativeCaptionSession.stop()
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        NativeCaptionSession.stop()
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        registered=true
        if (Build.VERSION.SDK_INT >= 31) {
            val audio = getSystemService(AudioManager::class.java)
            if (audio != null) removeModeListener = runCatching { observeCallMode(audio) }.getOrNull()
        }
        setContent{InterpreterTheme{
            val s by NativeCaptionSession.state.collectAsState()
            val prefs=remember(modelCheckRevision){PreferenceStore(this@NativeCaptionActivity).load()}
            var source by remember(prefs.source){mutableStateOf(prefs.source)}
            var target by remember(prefs.native){mutableStateOf(prefs.native)}
            var consent by remember(modelCheckRevision, s.epoch){mutableStateOf(false)}
            var verified by remember(s.epoch){mutableStateOf(false)}
            var chosen by remember(s.epoch){mutableStateOf<NativeCaptionCandidate?>(null)}
            var inCall by remember{mutableStateOf(false)}
            var now by remember{mutableLongStateOf(SystemClock.elapsedRealtime())}
            var modelsReady by remember(source,target){mutableStateOf<Boolean?>(null)}
            LaunchedEffect(source, target, modelCheckRevision) {
                modelsReady = null
                modelsReady = BuildConfig.MLKIT_INCLUDED && try {
                    withTimeoutOrNull(6000) {
                        val engine = LocalTranslation()
                        engine.ready(source) && engine.ready(target)
                    } == true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
            }
            val revision = s.revision
            val generation = s.captionGeneration
            var translated by remember(s.epoch, generation) { mutableStateOf<Pair<NativeCaptionSample, String>?>(null) }
            var failedRevision by remember(s.epoch, generation) { mutableLongStateOf(0L) }
            var replies by remember(s.epoch, generation) {
                mutableStateOf<Pair<List<String>, List<Pair<String, String>>>?>(null)
            }
            var reply by remember(s.epoch, mini) { mutableStateOf("") }
            var replyRequest by remember(s.epoch, mini) { mutableStateOf<String?>(null) }
            var reviewed by remember(s.epoch, mini) { mutableStateOf("") }
            var replyFailed by remember(s.epoch, mini) { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                while (isActive) {
                    val deviceLocked = locked()
                    inCall = callActive() && !deviceLocked
                    NativeCaptionSession.valid(inCall, deviceLocked)
                    now = SystemClock.elapsedRealtime()
                    delay(250)
                }
            }
            val epoch = s.epoch
            LaunchedEffect(epoch, generation, source, target) {
                if (s.phase != 2) return@LaunchedEffect
                val engine = LocalTranslation()
                // One inference at a time. A fresh completed result can be shown with its own original
                // even if a newer revision is waiting. A clear, call end or timeout invalidates it.
                NativeCaptionSession.state.map { NativeCaptionSample.from(it) }.distinctUntilChanged()
                    .collect { sample ->
                        if (sample == null || !sessionCurrent(epoch) ||
                            !sample.canDisplayIn(NativeCaptionSession.state.value, SystemClock.elapsedRealtime())) {
                            return@collect
                        }
                        val result = localResult { engine.translate(sample.text, source, target) }
                        if (!sessionCurrent(epoch) ||
                            !sample.canDisplayIn(NativeCaptionSession.state.value, SystemClock.elapsedRealtime())) {
                            return@collect
                        }
                        if (result == null) failedRevision = sample.revision
                        else translated = sample to result
                    }
            }
            val templatePhrases = if (source == "en" && !mini && s.caption.isNotEmpty())
                ContextualReplies.english(s.caption, prefs.tone).map { it.second }
            else emptyList()
            LaunchedEffect(epoch, generation, source, target, prefs.tone, mini) {
                if (s.phase != 2 || source != "en" || mini) return@LaunchedEffect
                val engine = LocalTranslation()
                val localizedTemplates = mutableMapOf<String, String>()
                NativeCaptionSession.state.map { state ->
                    if (state.caption.isEmpty() || state.epoch != epoch ||
                        state.captionGeneration != generation) emptyList()
                    else ContextualReplies.english(state.caption, prefs.tone).map { it.second }
                }.distinctUntilChanged().collect { phrases ->
                    if (phrases.isEmpty()) {
                        replies = null
                        return@collect
                    }
                    val drafts = mutableListOf<Pair<String, String>>()
                    for (phrase in phrases) {
                        if (!sessionCurrent(epoch) ||
                            NativeCaptionSession.state.value.captionGeneration != generation) return@collect
                        val localized = localizedTemplates[phrase]
                            ?: localResult { engine.translate(phrase, source, target) }
                        if (localized != null) {
                            localizedTemplates[phrase] = localized
                            drafts.add(phrase to localized)
                            if (sessionCurrent(epoch) &&
                                NativeCaptionSession.state.value.captionGeneration == generation) {
                                replies = phrases to drafts.toList()
                            }
                        }
                    }
                }
            }
            val requestedReply = replyRequest
            LaunchedEffect(epoch, requestedReply, mini) {
                if (requestedReply == null || mini || !sessionCurrent(epoch)) return@LaunchedEffect
                val result = localResult { LocalTranslation().translate(requestedReply, target, source) }
                if (sessionCurrent(epoch) && requestedReply == replyRequest && !mini) {
                    reviewed = result.orEmpty().take(1000)
                    replyFailed = result == null
                    replyRequest = null
                }
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(if(mini)8.dp else 16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(!mini){
                    Text("Subtítulos nativos · experimental",style=MaterialTheme.typography.headlineMedium)
                    Text("Solo si Android expone el texto de una vista de Live Caption compatible. No se accede al audio, a otras aplicaciones ni a texto protegido. La prueba puede no encontrar ningún elemento.")
                    val serviceStatus = "Servicio de accesibilidad · " + if (s.connected) "conectado" else "no conectado"
                    val callStatus = "Modo de llamada del sistema · " + if (inCall) "detectado" else "no detectado"
                    Text(serviceStatus)
                    Text(callStatus)
                    if(s.phase==0){
                        LanguagePicker("Idioma del interlocutor",source,{source=it;consent=false})
                        LanguagePicker("Mi idioma",target,{target=it;consent=false})
                        OutlinedButton(onClick=::settings,modifier=Modifier.fillMaxWidth()){Text("Gestionar servicio de accesibilidad")}
                        Text("En Nothing Phone (1), abre Ajustes > Accesibilidad > Subtítulos automáticos. Activa Subtitular llamadas si aparece y comprueba primero que se ven subtítulos en Google Teléfono. El ahorro de batería puede desactivar los subtítulos del sistema.")
                        Text("Abre esta pantalla con la llamada en curso. Si el teléfono lo permite, usa pantalla dividida para mantener visibles ambas aplicaciones.")
                        Text(when(modelsReady){true->"Paquetes locales preparados";false->"Faltan modelos o no se pudieron comprobar.";null->"Comprobando modelos locales…"})
                        if(modelsReady==false)TextButton(onClick={modelCheckRevision++}){Text("Volver a comprobar modelos")}
                        if(modelsReady==false)OutlinedButton(onClick={NativeCaptionSession.stop();startActivity(SetupActivity.forCaptionLanguages(this@NativeCaptionActivity, source, target))}){Text("Preparar idiomas")}
                        Row {
                            Checkbox(consent, { consent = it })
                            Text("He informado a todos los participantes. Autorizo esta prueba local, visible y temporal.")
                        }
                        Button(
                            onClick = {
                                if (callActive() && !locked()) NativeCaptionSession.probe()
                                consent = false
                            },
                            enabled = s.connected && inCall && consent,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Buscar vista de subtítulos (90 s)") }
                        Text("Puedes buscar sin preparar los paquetes de traducción.")
                    }
                    if(s.phase==1){
                        Text("Durante la búsqueda la app solo utiliza los identificadores que entrega Android. Pide una frase de prueba sin información privada.")
                        if(s.candidates.isEmpty())Text("No hay vistas compatibles todavía. Si no aparece ninguna, no se puede usar este adaptador.")
                        s.candidates.forEach { candidate ->
                            Row {
                                RadioButton(chosen == candidate, { chosen = candidate; verified = false })
                                Text("${candidate.viewId} · ventana ${candidate.windowId}")
                            }
                        }
                        chosen?.let { candidate ->
                            when {
                                source == target -> Text("Elige dos idiomas distintos antes de traducir.")
                                modelsReady == null -> Text("Comprobando paquetes locales…")
                                modelsReady != true -> {
                                    Text("La vista está disponible para confirmar. Prepara los idiomas para traducir.")
                                    OutlinedButton(onClick = {
                                        NativeCaptionSession.stop()
                                        startActivity(SetupActivity.forCaptionLanguages(this@NativeCaptionActivity, source, target))
                                    }) { Text("Preparar idiomas") }
                                }
                                else -> {
                                    Row {
                                        Checkbox(verified, { verified = it })
                                        Text("Autorizo leer únicamente esta vista durante esta llamada de prueba.")
                                    }
                                    Button(
                                        onClick = { if (sessionCurrent(epoch)) NativeCaptionSession.arm(candidate) },
                                        enabled = verified
                                    ) { Text("Probar traducción automática (hasta 10 min)") }
                                }
                            }
                        }
                    }
                    if(s.phase==0) TextButton(onClick={
                        startActivity(ManualTranslatorHandoff.intent(this@NativeCaptionActivity, source, target))
                        finish()
                    }) { Text("Abrir traductor manual") }
                    if(s.phase!=0){
                        if (s.phase == 2) {
                            Text("Si cambias de llamada, detén la sesión y vuelve a autorizarla. Android puede mantener el mismo modo durante el cambio.")
                            if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                                OutlinedButton(onClick=::enterCaptionPip) { Text("Abrir PiP para ver subtítulos") }
                                Text("Usa pantalla dividida para redactar respuestas. Abrir PiP borra el borrador y ampliarlo o cerrarlo termina la sesión.")
                            }
                        }
                        Button(onClick={NativeCaptionSession.stop();notice=""},modifier=Modifier.fillMaxWidth()){Text("Detener y borrar")}
                    }
                    if (s.phase != 2) {
                        val probe = s.probeCounts?.let(::probeDetails)
                        if (probe != null) Text(probe, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            val report = listOfNotNull(
                                "Call Interpreter Full ${BuildConfig.VERSION_NAME} · API ${Build.VERSION.SDK_INT}",
                                serviceStatus, callStatus, s.status, probe
                            ).joinToString("\n")
                            copy(report, "Diagnóstico de subtítulos")
                            notice = "Diagnóstico copiado sin texto de la conversación."
                        }) { Text("Copiar diagnóstico") }
                    }
                    if(notice.isNotBlank())Text(notice)
                }
                Text(s.status,style=MaterialTheme.typography.labelMedium)
                if (s.phase != 0 && !mini) {
                    val seconds = ((s.expires - now).coerceAtLeast(0L) + 999) / 1000
                    Text("Tiempo restante de esta fase · $seconds s")
                }
                if (s.phase == 2) {
                    val currentTranslation = translated?.takeIf { it.first.canDisplayIn(s, maxOf(now, s.observedAt)) }
                    val updatesPending = currentTranslation != null && currentTranslation.first.revision < revision
                    val currentReplies = replies?.takeIf { it.first == templatePhrases }
                        ?.second.orEmpty()
                    val original = currentTranslation?.first?.text ?: s.caption
                    if (!mini && original.isNotBlank()) {
                        Text("Original · subtítulo provisional", style = MaterialTheme.typography.labelLarge)
                        Text(original)
                    }
                    if (!mini) Text("Revisiones de subtítulo recibidas · $revision", style = MaterialTheme.typography.labelMedium)
                    if (!mini || updatesPending) {
                        Text(
                            if (updatesPending) "Última traducción disponible" else "Traducción local",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Text(
                        currentTranslation?.second ?: when {
                            s.caption.isEmpty() -> "Esperando subtítulos…"
                            failedRevision == revision -> "No se pudo traducir. Comprueba los paquetes locales."
                            else -> "Traduciendo…"
                        },
                        style = if (prefs.largeCaptions && !mini) MaterialTheme.typography.headlineSmall
                            else MaterialTheme.typography.titleLarge
                    )
                    if (!mini) {
                        if (currentReplies.isNotEmpty()) {
                            SectionHeading("Plantillas de respuesta", "Revisa antes de copiar. Pega manualmente en las respuestas de la llamada si el sistema lo permite.")
                        }
                        currentReplies.forEach { (foreign, native) ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(native)
                                    Text(foreign, style = MaterialTheme.typography.titleMedium)
                                    OutlinedButton(onClick = { if (captionCurrent(epoch, revision)) copy(foreign) }) {
                                        Text("Copiar plantilla")
                                    }
                                }
                            }
                        }
                        SectionHeading("Redacta tu respuesta", "Traduce de tu idioma al del interlocutor y revisa el resultado antes de copiarlo.")
                        OutlinedTextField(
                            reply, {
                                reply = it.take(1000)
                                reviewed = ""
                                replyFailed = false
                            }, enabled = replyRequest == null, label = { Text("Tu respuesta") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = {
                                if (sessionCurrent(epoch)) {
                                    reviewed = ""
                                    replyFailed = false
                                    replyRequest = reply.trim()
                                }
                            }, enabled = reply.isNotBlank() && replyRequest == null
                        ) { Text(if (replyRequest == null) "Traducir respuesta localmente" else "Traduciendo respuesta…") }
                        if (replyFailed) Text("No se pudo traducir la respuesta. Comprueba los modelos.")
                        if (reviewed.isNotEmpty()) {
                            OutlinedTextField(reviewed, { reviewed = it.take(1000) },
                                modifier = Modifier.fillMaxWidth(), label = { Text("Traducción editable") })
                            OutlinedButton(onClick = { if (sessionCurrent(epoch)) copy(reviewed) },
                                enabled = reviewed.isNotBlank()) { Text("Copiar respuesta revisada") }
                        }
                    }
                }
                if(!mini)TextButton(onClick={NativeCaptionSession.stop();finish()}){Text("Cerrar")}
            }
        }}
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig)
        if (mini && !isInPictureInPictureMode) NativeCaptionSession.stop("Se cerró la ventana PiP.")
        mini=isInPictureInPictureMode
    }
    override fun onStop(){if(!isInPictureInPictureMode)NativeCaptionSession.stop();super.onStop()}
    override fun onDestroy() {
        removeModeListener?.let { runCatching(it) }
        if (registered) runCatching { unregisterReceiver(screenOff) }
        NativeCaptionSession.stop()
        super.onDestroy()
    }
}
