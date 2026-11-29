package com.callinterpreter

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import com.callinterpreter.core.AsrChoice

data class LiveTurn(val id:Long,val original:String,val translation:String?=null,val language:String?=null,val translationIssue:String?=null,val completedAtMs:Long?=null,val translationLatencyMs:Long?=null)
data class LiveState(
    val session:String?=null,val source:String="en",val target:String="es",
    val status:String="Detenido",val partial:String="",val turns:List<LiveTurn> = emptyList(),
    val dropped:Long=0,val importing:Boolean=false,val asrResets:Long=0,val inputDbfs:Int=-96,val engine:AsrChoice=AsrChoice.VOSK
)
/** Single process-wide reservation monitor, also used by VoipServiceStore. */
internal object AudioReservationLock
object LiveStore {
    private val mutable=MutableStateFlow(LiveState())
    val state=mutable.asStateFlow()
    fun reserve(source:String,target:String,engine:AsrChoice=AsrChoice.VOSK):String? = synchronized(AudioReservationLock) {
        if(mutable.value.session!=null || mutable.value.importing || VoipServiceStore.isActive())return null
        val id=UUID.randomUUID().toString()
        mutable.value=LiveState(id,source,target,"Preparando sesión autorizada…",engine=engine)
        return id
    }
    fun beginImport():Boolean = synchronized(AudioReservationLock) {
        if(mutable.value.session!=null || mutable.value.importing || VoipServiceStore.isActive())return false
        mutable.update{it.copy(importing=true)};return true
    }
    fun endImport()=synchronized(AudioReservationLock){mutable.update{it.copy(importing=false)}}
    fun update(id:String,change:(LiveState)->LiveState){mutable.update{if(it.session==id)change(it) else it}}
    fun finish(id:String,status:String)=synchronized(AudioReservationLock){mutable.update{if(it.session==id)LiveState(status=status) else it}}
}
