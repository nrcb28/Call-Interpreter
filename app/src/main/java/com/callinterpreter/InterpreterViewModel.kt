package com.callinterpreter

import android.app.Application
import android.os.SystemClock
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
    val active:Boolean=false,val paused:Boolean=false
)
class InterpreterViewModel(app:Application):AndroidViewModel(app) {
    var state by mutableStateOf(ScreenState()); private set
    private val engine=LocalTranslation()
    private val gate=RevisionGate()
    private var work:Job?=null
    private fun invalidate() { work?.cancel(); work=null; gate.invalidate(); state=state.copy(busy=false,replies=emptyList()) }
    fun setSource(tag:String) { invalidate(); state=state.copy(source=tag) }
    fun setNative(tag:String) { invalidate(); state=state.copy(native=tag,extra=state.extra.filter { it!=tag }) }
    fun toggleExtra(tag:String) {
        if(tag==state.native) return
        val old=state.extra
        if(tag !in old && old.size>=2) return
        invalidate(); state=state.copy(extra=if(tag in old) old-tag else old+tag)
    }
    fun setTone(tone:Tone) { invalidate(); state=state.copy(tone=tone) }
    fun setMode(mode:Mode) { end(); state=state.copy(mode=mode) }
    fun input(value:String) { invalidate(); state=state.copy(input=value.take(4000)) }
    fun start(authorized:Boolean) {
        if(!authorized || !Capabilities.current(state.mode).manualText) return
        gate.reset(); state=state.copy(active=true,paused=false,message="Sesión de texto local activa.")
    }
    fun pause() { invalidate(); state=state.copy(paused=true,message="Sesión en pausa.") }
    fun resume() { if(state.active) state=state.copy(paused=false,message="Sesión activa.") }
    fun end() { invalidate(); gate.reset(); state=state.copy(active=false,paused=false,input="",history=emptyList(),latencyMs=null,message="Sesión detenida; texto eliminado de la interfaz.") }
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
    fun refreshModels()=launchTask {
        val result=mutableMapOf<String,Boolean>()
        for(lang in Languages.all) result[lang.tag]=engine.ready(lang.tag)
        state=state.copy(models=result,message="Estado de los modelos actualizado.")
    }
    fun prepare(tags:List<String>,wifi:Boolean) {
        if(state.active) return
        launchTask {
            for(tag in tags.distinct()) {
                state=state.copy(message="Preparando paquete: "+tag)
                engine.download(tag,wifi)
                state=state.copy(models=state.models+(tag to engine.ready(tag)))
            }
            state=state.copy(message="Preparación terminada. Verifica sin conexión.")
        }
    }
    fun delete(tag:String) {
        if(state.active) return
        launchTask {
            engine.remove(tag)
            state=state.copy(models=state.models+(tag to engine.ready(tag)),message="Estado actualizado.")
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
            val from=if(speaker==Speaker.LOCAL) snapshot.native else snapshot.source
            val targets=if(speaker==Speaker.LOCAL) listOf(snapshot.source) else (listOf(snapshot.native)+snapshot.extra).distinct()
            val outputs=linkedMapOf<String,String>()
            val flags=mutableSetOf<String>()
            for(target in targets) {
                try {
                    val result=engine.translate(original,from,target)
                    outputs[target]=result
                    flags+=LinguisticRisk.flags(original,result)
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { flags.add("MODEL_UNAVAILABLE:"+target) }
            }
            if(!gate.accepts(key)) return@launchTask
            val turn=Segment(key.turn,key.revision,speaker,original,from,outputs,flags)
            state=state.copy(history=(state.history+turn).takeLast(12),input="",latencyMs=SystemClock.elapsedRealtime()-started,
                message=if(outputs.isEmpty()) "No hay traducción disponible; el original se conserva." else "Turno procesado localmente.")
            if(speaker==Speaker.REMOTE) {
                val replies=mutableListOf<Reply>()
                for((intent,english) in Templates.english(snapshot.tone)) {
                    try {
                        val foreign=engine.translate(english,"en",snapshot.source)
                        val native=engine.translate(english,"en",snapshot.native)
                        replies.add(Reply(foreign,native,intent))
                    } catch(e:CancellationException) { throw e } catch(e:Exception) { /* unavailable model */ }
                }
                if(gate.accepts(key)) state=state.copy(replies=replies)
            }
        }
    }
    fun editReply(reply:Reply) { input(reply.native); state=state.copy(message="Edita la respuesta y traduce como turno propio.") }
    override fun onCleared() { work?.cancel(); gate.reset(); super.onCleared() }
}
