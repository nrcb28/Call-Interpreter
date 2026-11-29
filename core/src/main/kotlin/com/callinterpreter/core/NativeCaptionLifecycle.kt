package com.callinterpreter.core

data class NativeCaptionState(val connected:Boolean=false,val phase:Int=0,
    val epoch:Long=0,val expires:Long=0,val candidates:List<String> = emptyList(),
    val selected:String?=null,val caption:String="",val observedAt:Long=0,val status:String="Inactivo")

/** Pure transitions, injected monotonic clock. No platform permission grant or capture. */
class NativeCaptionLifecycle(private val now:()->Long) {
    var state=NativeCaptionState()
        private set
    fun connected(value:Boolean){
        if(!value)stop("Servicio desconectado.")
        state=state.copy(connected=value)
    }
    fun valid(inCall:Boolean,locked:Boolean):Boolean{
        if(state.phase!=0&&(!state.connected||!inCall||locked||now()>=state.expires))
            stop("Llamada finalizada, bloqueo o tiempo agotado.")
        return state.phase!=0
    }
    private fun active(phase:Int):Boolean{
        if(state.phase!=0&&now()>=state.expires)stop("Tiempo agotado.")
        return state.connected&&state.phase==phase
    }
    private fun allowedId(id:String)=NativeCaptionPolicy.candidate(NativeCaptionPolicy.PACKAGE,id,true,true,false,false,false)
    fun probe(){
        if(!state.connected||state.phase!=0)return
        state=NativeCaptionState(true,1,state.epoch+1,now()+90000,status="Buscando únicamente identificadores de subtítulos durante la llamada.")
    }
    fun candidate(id:String){
        if(active(1)&&allowedId(id)&&id !in state.candidates&&state.candidates.size<12)state=state.copy(candidates=state.candidates+id)
    }
    fun arm(id:String){
        if(!active(1)||id !in state.candidates)return
        state=state.copy(phase=2,epoch=state.epoch+1,expires=now()+600000,selected=id,caption="",observedAt=0,status="Esperando texto autorizado de la vista seleccionada.")
    }
    fun accept(id:String,text:String){
        if(!active(2)||id!=state.selected)return
        val safe=NativeCaptionPolicy.clean(text)?:return
        if(safe!=state.caption)state=state.copy(caption=safe,observedAt=now(),status="Texto recibido de la vista seleccionada.")
    }
    fun stop(message:String="Sesión detenida."){
        state=NativeCaptionState(connected=state.connected,epoch=state.epoch+1,status=message)
    }
}
