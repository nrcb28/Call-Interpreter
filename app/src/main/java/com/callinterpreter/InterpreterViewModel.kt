package com.callinterpreter

import android.app.Application
import android.os.SystemClock
import android.os.PowerManager
import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.callinterpreter.core.*
import kotlinx.coroutines.*

data class ScreenState(
    val source:String="en",val native:String="es",val extra:List<String> = emptyList(),
    val tone:Tone=Tone.NEUTRAL,val mode:Mode=Mode.PHONE_COMPANION,
    val input:String="",val history:List<Segment> = emptyList(),val replies:List<Reply> = emptyList(),
    val models:Map<String,Boolean> = emptyMap(),val busy:Boolean=false,
    val message:String="Selecciona idiomas y prepara los modelos.",val latencyMs:Long?=null,
    val active:Boolean=false,val paused:Boolean=false,
    val glossary:List<GlossaryEntry> = emptyList(),val notes:List<ExtractiveNote> = emptyList(),
    val latencies:List<Long> = emptyList(),val degraded:Boolean=false,
    val autoLanguage:Boolean=false,val languageHint:String="",
    val nanoStatus:String="Sin comprobar",val nanoBusy:Boolean=false,val nanoReplies:List<Reply> = emptyList()
)
class InterpreterViewModel(app:Application):AndroidViewModel(app) {
    private val preferences=PreferenceStore(app)
    private val defaults=preferences.load()
    var state by mutableStateOf(ScreenState(source=defaults.source,native=defaults.native,tone=defaults.tone)); private set
    internal var pendingSharedText by mutableStateOf<String?>(null)
    fun savePreferences(asr:AsrChoice,large:Boolean){preferences.save(UserPreferences(state.source,state.native,state.tone,asr,large));state=state.copy(message="Preferencias locales guardadas; no se guarda conversación.")}
    fun resetPreferences(){preferences.clear();if(!state.active){setSource("en");setNative("es");setTone(Tone.NEUTRAL)}}
    internal fun preferences()=preferences.load()
    fun reloadPreferences(){
        if(state.active||state.busy)return
        val prefs=preferences.load()
        setSource(prefs.source);setNative(prefs.native);setTone(prefs.tone)
    }
    private val engine=LocalTranslation()
    private val gate=RevisionGate()
    private var remoteLanguage=LanguageStabilizer(state.source)
    fun toggleAutoLanguage(value:Boolean){invalidate();remoteLanguage=LanguageStabilizer(state.source);state=state.copy(autoLanguage=value,languageHint="")}
    private val power=app.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val memory=app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private fun currentTier():QualityTier {
        val info=ActivityManager.MemoryInfo().also{memory.getMemoryInfo(it)}
        return quality(RuntimeSignals(thermalSevere=power.currentThermalStatus>=PowerManager.THERMAL_STATUS_SEVERE,
            lowMemory=info.lowMemory,batterySaver=power.isPowerSaveMode))
    }
    fun addGlossary(term:String,replacement:String) {
        val entry=GlossaryEntry(state.source,state.native,term.trim(),replacement.trim())
        if(!Glossary.valid(entry)){state=state.copy(message="Término inválido o idiomas iguales.");return}
        invalidate()
        state=state.copy(glossary=(state.glossary.filterNot{it.from==entry.from&&it.to==entry.to&&it.term==entry.term}+entry).takeLast(40),
            message="Glosario temporal actualizado.")
    }
    fun removeGlossary(entry:GlossaryEntry){invalidate();state=state.copy(glossary=state.glossary-entry)}
    fun historyText():String=state.history.joinToString("\n\n"){turn->
        (if(turn.speaker==Speaker.LOCAL)"LOCAL" else "REMOTE")+" ["+turn.source+"]\n"+turn.original+
            turn.translations.entries.joinToString(""){ "\n["+it.key+"] "+it.value }
    }
    fun notes(){if(state.active)state=state.copy(notes=SessionNotes.extract(state.history,state.native))}
    fun clearNotes(){state=state.copy(notes=emptyList())}
    fun diagnostics():String = org.json.JSONObject().apply {
        put("schema",1);put("samples",state.latencies.size)
        put("p50_ms",Latencies.percentile(state.latencies,.5)?:org.json.JSONObject.NULL)
        put("p95_ms",Latencies.percentile(state.latencies,.95)?:org.json.JSONObject.NULL)
        put("tier",currentTier().name);put("engine",if(BuildConfig.MLKIT_INCLUDED)"MLKit" else "phrasebook")
        put("android_api",android.os.Build.VERSION.SDK_INT)
    }.toString(2)

    private var work:Job?=null
    private var nanoJob:Job?=null
    private var visible=false
    private var nanoEpoch=0L
    private fun invalidateNano(){nanoEpoch++;nanoJob?.cancel();nanoJob=null;state=state.copy(nanoBusy=false,nanoReplies=emptyList())}
    fun setVisible(value:Boolean){visible=value;if(!value)invalidateNano()}
    val nanoIncluded get()=NanoEngine.included
    private fun invalidate() { invalidateNano();work?.cancel(); work=null; gate.invalidate(); state=state.copy(busy=false,replies=emptyList()) }
    fun setSource(tag:String) { invalidate();remoteLanguage.manual(tag); state=state.copy(source=tag,languageHint="") }
    fun setNative(tag:String) { invalidate(); state=state.copy(native=tag,extra=state.extra.filter { it!=tag }) }
    fun toggleExtra(tag:String) {
        if(tag==state.native) return
        val old=state.extra
        if(tag !in old && old.size>=2) return
        invalidate(); state=state.copy(extra=if(tag in old) old-tag else old+tag)
    }
    fun setTone(tone:Tone) { invalidate(); state=state.copy(tone=tone) }
    fun setMode(mode:Mode) {
        if (state.mode == mode) return
        end()
        state = state.copy(mode = mode)
    }
    fun input(value:String) { invalidate(); state=state.copy(input=value.take(4000)) }
    fun start(authorized:Boolean) {
        if(!authorized || !Capabilities.current(state.mode).manualText) return
        gate.reset();remoteLanguage=LanguageStabilizer(state.source); state=state.copy(active=true,paused=false,message="Sesión de texto local activa.")
    }
    fun pause() { invalidate(); state=state.copy(paused=true,message="Sesión en pausa.") }
    fun resume() { if(state.active) state=state.copy(paused=false,message="Sesión activa.") }
    fun end() { invalidate(); gate.reset(); state=state.copy(active=false,paused=false,input="",history=emptyList(),latencyMs=null,notes=emptyList(),glossary=emptyList(),latencies=emptyList(),degraded=false,message="Sesión detenida; texto eliminado de la interfaz.") }
    private fun launchTask(block:suspend ()->Unit) {
        invalidate()
        state=state.copy(busy=true)
        work=viewModelScope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { state=state.copy(message="Operación no disponible. Comprueba los modelos y el dispositivo.") }
            finally { if(isActive) state=state.copy(busy=false) }
        }
    }
    fun refreshModels(tags: List<String> = Languages.all.map { it.tag }) = launchTask {
        val requested = tags.distinct()
        val result = mutableMapOf<String, Boolean>()
        val completed = withTimeoutOrNull(15_000L) {
            for (tag in requested) result[tag] = engine.ready(tag)
            true
        } == true
        state = state.copy(models = (state.models - requested.toSet()) + result, message = if (completed) {
            "Estado de los modelos actualizado."
        } else {
            "Se agotó el tiempo para comprobar los modelos. Los paquetes pendientes siguen sin comprobar."
        })
    }
    fun prepare(tags:List<String>,wifi:Boolean) {
        if(!BuildConfig.MLKIT_INCLUDED){state=state.copy(message="Edición de recuperación: sin descarga de modelos ML Kit.");return}
        if(BuildConfig.STRICT_OFFLINE){state=state.copy(message="Edición estricta: no descarga modelos. Usa paquetes locales ya preparados o el modo frases.");return}
        if(state.active || LiveStore.state.value.session!=null || LiveStore.state.value.importing || VoipServiceStore.isActive()) {
            state=state.copy(message="Finaliza la sesión de audio antes de modificar modelos.");return
        }
        launchTask {
            if(!LiveStore.beginImport()){state=state.copy(message="Hay una sesión o gestión de modelos activa.");return@launchTask}
            try {
                val completed = withTimeoutOrNull(180_000L) {
                    for (tag in tags.distinct()) {
                        state = state.copy(message = "Preparando paquete: " + tag)
                        engine.download(tag, wifi)
                        state = state.copy(models = state.models + (tag to engine.ready(tag)))
                    }
                    true
                } == true
                state = state.copy(message = if (completed) {
                    "Preparación terminada. Verifica sin conexión."
                } else {
                    "Se agotó el tiempo de preparación. La descarga puede continuar en el sistema. Comprueba los paquetes antes de reintentar."
                })
            } finally {
                LiveStore.endImport()
            }
        }
    }
    fun delete(tag:String) {
        if(!BuildConfig.MLKIT_INCLUDED)return
        if(state.active || LiveStore.state.value.session!=null || LiveStore.state.value.importing || VoipServiceStore.isActive()) {
            state=state.copy(message="Finaliza la sesión de audio antes de eliminar modelos.");return
        }
        launchTask {
            if(!LiveStore.beginImport()){state=state.copy(message="Hay una sesión o gestión de modelos activa.");return@launchTask}
            try {
                val installed = withTimeoutOrNull(15_000L) {
                    engine.remove(tag)
                    engine.ready(tag)
                }
                state = if (installed == null) {
                    state.copy(models = state.models - tag, message = "Se agotó el tiempo de eliminación. Vuelve a comprobar el paquete.")
                } else {
                    state.copy(models = state.models + (tag to installed), message = "Estado actualizado.")
                }
            } finally {
                LiveStore.endImport()
            }
        }
    }
    fun detect() {
        val text=state.input.trim()
        if(text.isBlank()) return
        launchTask {
            val result=engine.detect(text)
            state=state.copy(message=if(result==null) "Idioma incierto; selecciona manualmente." else "Idioma sugerido: "+result+" (confirma en el selector).")
        }
    }
    fun cancelWork() { invalidate(); state=state.copy(message="Operación cancelada; una descarga gestionada por el SDK podría continuar.") }
    fun translate(speaker:Speaker) {
        val snapshot=state
        val original=snapshot.input.trim()
        if(!snapshot.active || snapshot.paused || original.isBlank()) return
        launchTask {
            val key=gate.begin()
            val started=SystemClock.elapsedRealtime()
            var from=if(speaker==Speaker.LOCAL) snapshot.native else snapshot.source
            if(speaker==Speaker.REMOTE && snapshot.autoLanguage){
                val identification=try{withTimeoutOrNull(1500){engine.identify(original)}}catch(e:CancellationException){throw e}catch(e:Exception){null}
                if(identification!=null && gate.accepts(key)){
                    val (tag,confidence)=identification
                    if(remoteLanguage.observe(tag,confidence)){
                        from=remoteLanguage.current
                        state=state.copy(source=from,languageHint="Idioma textual cambiado a "+from)
                    }else if(tag!=from){
                        state=state.copy(languageHint="Posible idioma "+tag+"; se conserva "+from+". Confirma manualmente.")
                    }else state=state.copy(languageHint="")
                }
            }
            val tier=currentTier()
            val maxTargets=when(tier){QualityTier.FULL->3;QualityTier.ECONOMY->2;else->1}
            val requested = (if (speaker == Speaker.LOCAL) listOf(snapshot.source)
                else (listOf(snapshot.native) + snapshot.extra).distinct()).filterNot { it == from }
            if (requested.isEmpty()) {
                state = state.copy(message = "Elige un idioma de destino distinto del original.")
                return@launchTask
            }
            val targets=requested.take(maxTargets)
            val degraded=targets.size<requested.size
            val outputs=linkedMapOf<String,String>()
            val flags=mutableSetOf<String>()
            for(target in targets) {
                try {
                    val exact=if(from!=target&&snapshot.glossary.none{it.from==from&&it.to==target})OfflinePhrases.exact(original,from,target)else null
                    if(exact!=null){outputs[target]=exact;flags.add("PHRASEBOOK_EXACT:"+target);flags+=LinguisticRisk.flags(original,exact,from,target);continue}
                    val protected=Glossary.protect(original,from,target,snapshot.glossary)
                    val attempt=withTimeoutOrNull(6000){engine.translate(protected.text,from,target)}
                    if(attempt==null){flags.add("TIMEOUT:"+target);continue}
                    val restored=protected.restore(attempt)
                    val result=if(restored!=null)restored else {
                        flags.add("GLOSSARY_UNCERTAIN:"+target)
                        withTimeoutOrNull(6000){engine.translate(original,from,target)}
                            ?:run{flags.add("TIMEOUT:"+target);null}
                    }
                    if(result==null)continue
                    outputs[target]=result
                    flags+=LinguisticRisk.flags(original,result,from,target)
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { flags.add("MODEL_UNAVAILABLE:"+target) }
            }
            if(!gate.accepts(key)) return@launchTask
            val turn=Segment(key.turn,key.revision,speaker,original,from,outputs,flags)
            val latency=SystemClock.elapsedRealtime()-started
            state=state.copy(history=(state.history+turn).takeLast(12),input="",notes=emptyList(),latencyMs=latency,latencies=(state.latencies+latency).takeLast(200),degraded=degraded,
                message=if(outputs.isEmpty()) "No hay traducción disponible; el original se conserva." else "Turno procesado localmente.")
            if(speaker==Speaker.REMOTE) {
                val replies=mutableListOf<Reply>()
                for((intent,english) in ContextualReplies.english(listOfNotNull(original,outputs[snapshot.native]).joinToString("\n"),snapshot.tone)) {
                    try {
                        val foreign=OfflinePhrases.exact(english,"en",from)?:withTimeoutOrNull(2500){engine.translate(english,"en",from)}?:continue
                        val native=OfflinePhrases.exact(english,"en",snapshot.native)?:withTimeoutOrNull(2500){engine.translate(english,"en",snapshot.native)}?:continue
                        replies.add(Reply(foreign,native,intent))
                    } catch(e:CancellationException) { throw e } catch(e:Exception) { /* unavailable model */ }
                }
                if(replies.size<3){
                    for(english in listOf("Could you repeat that?","Please speak more slowly.","I need to check first.")){
                        if(replies.size>=3)break
                        val foreign=OfflinePhrases.exact(english,"en",from)?:continue
                        val native=OfflinePhrases.exact(english,"en",snapshot.native)?:continue
                        if(replies.none{it.foreign==foreign})replies.add(Reply(foreign,native,"offline-phrase"))
                    }
                }
                if(gate.accepts(key)) state=state.copy(replies=replies)
            }
        }
    }
    fun checkNano(prepare:Boolean=false){
        if(BuildConfig.STRICT_OFFLINE)return
        if(!visible || state.active || state.busy || state.nanoBusy)return
        invalidateNano()
        val epoch=nanoEpoch
        state=state.copy(nanoBusy=true,nanoStatus=if(prepare)"Preparando modelo…" else "Comprobando…")
        nanoJob=viewModelScope.launch{
            try{
                val status=withTimeoutOrNull(if(prepare)120_000L else 5000L){
                    if(prepare)NanoEngine.prepare() else NanoEngine.status()
                }?:"Tiempo de espera agotado."
                if(epoch==nanoEpoch&&visible)state=state.copy(nanoStatus=status)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==nanoEpoch)state=state.copy(nanoStatus="Motor no disponible; se mantienen plantillas.")}
            catch(e:LinkageError){if(epoch==nanoEpoch)state=state.copy(nanoStatus="Motor incompatible con este dispositivo.")}
            finally{if(epoch==nanoEpoch)state=state.copy(nanoBusy=false)}
        }
    }
    fun suggestNano(){
        val s=state
        val last=s.history.lastOrNull()?:return
        if(!NanoEngine.included||!visible||!s.active||s.paused||s.busy||s.nanoBusy||
            last.speaker!=Speaker.REMOTE||last.source !in setOf("es","en")||
            s.native !in setOf("es","en")||s.source !in setOf("es","en")||
            !GenerativeDrafts.eligible(last.original)||currentTier()!=QualityTier.FULL){
            state=state.copy(nanoStatus="IA avanzada no disponible para este contexto o perfil; utiliza las plantillas.")
            return
        }
        invalidateNano()
        val epoch=nanoEpoch
        state=state.copy(nanoBusy=true,nanoStatus="Generando borradores locales…")
        nanoJob=viewModelScope.launch{
            try{
                val raw=withTimeoutOrNull(8000){NanoEngine.generate(GenerativeDrafts.prompt(s.history,s.tone))}
                val drafts=GenerativeDrafts.parse(raw.orEmpty())
                val replies=mutableListOf<Reply>()
                for(english in drafts){
                    val foreign=withTimeoutOrNull(2500){engine.translate(english,"en",s.source)}?:continue
                    val native=withTimeoutOrNull(2500){engine.translate(english,"en",s.native)}?:continue
                    replies.add(Reply(foreign,native,"draft"))
                }
                if(epoch==nanoEpoch&&visible)state=state.copy(nanoReplies=replies,nanoStatus=if(replies.isEmpty())"Sin borradores válidos; utiliza las plantillas." else "Borradores locales: revisa el significado antes de usar.")
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==nanoEpoch)state=state.copy(nanoStatus="Falló la IA avanzada; utiliza las plantillas.")}
            catch(e:LinkageError){if(epoch==nanoEpoch)state=state.copy(nanoStatus="Motor incompatible.")}
            finally{if(epoch==nanoEpoch)state=state.copy(nanoBusy=false)}
        }
    }
    fun editReply(reply:Reply) { input(reply.native); state=state.copy(message="Edita la respuesta y traduce como turno propio.") }
    override fun onCleared() { nanoJob?.cancel();work?.cancel(); gate.reset(); super.onCleared() }
}
