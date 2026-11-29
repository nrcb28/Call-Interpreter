package com.callinterpreter

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class NativeCaptionState(val connected:Boolean=false,val phase:Int=0,
    val epoch:Long=0,val expires:Long=0,val candidates:List<String> = emptyList(),
    val selected:String?=null,val caption:String="",val observedAt:Long=0,val status:String="Inactivo")
/** Only main-thread callers; the activity owns session lifetime. Never persisted. */
internal object NativeCaptionSession {
    private val mutable=MutableStateFlow(NativeCaptionState())
    val state=mutable.asStateFlow()
    fun connected(value:Boolean){
        if(!value)stop("Servicio desconectado.")
        mutable.value=mutable.value.copy(connected=value)
    }
    fun probe(){
        val old=mutable.value
        if(!old.connected)return
        mutable.value=NativeCaptionState(true,1,old.epoch+1,SystemClock.elapsedRealtime()+90000,status="Buscando únicamente identificadores de subtítulos durante la llamada.")
    }
    fun candidate(id:String){
        val s=mutable.value
        if(s.phase==1&&id !in s.candidates&&s.candidates.size<12)mutable.value=s.copy(candidates=s.candidates+id)
    }
    fun arm(id:String){
        val s=mutable.value
        if(s.phase!=1||id !in s.candidates||SystemClock.elapsedRealtime()>=s.expires)return
        mutable.value=s.copy(phase=2,epoch=s.epoch+1,expires=SystemClock.elapsedRealtime()+600000,selected=id,caption="",observedAt=0,status="Esperando texto autorizado de la vista seleccionada.")
    }
    fun accept(id:String,text:String){
        val s=mutable.value
        if(s.phase==2&&id==s.selected&&text!=s.caption&&SystemClock.elapsedRealtime()<s.expires)
            mutable.value=s.copy(caption=text,observedAt=SystemClock.elapsedRealtime(),status="Texto recibido de la vista seleccionada.")
    }
    fun stop(message:String="Sesión detenida."){
        val s=mutable.value
        mutable.value=NativeCaptionState(connected=s.connected,epoch=s.epoch+1,status=message)
    }
}
