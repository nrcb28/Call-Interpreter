package com.callinterpreter

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import com.callinterpreter.core.SpokenDraft
import com.callinterpreter.core.AsrChoice

/** A process-only handoff from a visible, explicitly authorized Activity to its service.
 * No invite, endpoint or conversation is put into a persisted Intent or SavedState.
 */
internal data class VoipStart(val owner:String,val endpoint:String,val invite:String,val remote:String,
    val native:String,val expiresAt:Long,val asr:AsrChoice)
object VoipServiceStore {
    private val mutable=MutableStateFlow(VoipState())
    val state=mutable.asStateFlow()
    private var owner:String?=null
    private var pending:VoipStart?=null
    private var voice:((SpokenDraft?,VoiceProvider?)->Unit)?=null
    @Synchronized internal fun setVoice(id:String,handler:(SpokenDraft?,VoiceProvider?)->Unit){if(owner==id)voice=handler}
    @Synchronized internal fun speak(draft:SpokenDraft,provider:VoiceProvider?=null){if(mutable.value.session==draft.session)voice?.invoke(draft,provider)}
    @Synchronized fun stopSpeech(){voice?.invoke(null,null)}
    @Synchronized fun isActive()=owner!=null
    @Synchronized internal fun reserve(endpoint:String,invite:String,remote:String,native:String,asr:AsrChoice=AsrChoice.AUTO):String? {
        if(owner!=null || LiveStore.state.value.session!=null || LiveStore.state.value.importing)return null
        val id=UUID.randomUUID().toString()
        owner=id
        pending=VoipStart(id,endpoint,invite,remote,native,SystemClock.elapsedRealtime()+15_000,asr)
        mutable.value=VoipState(session=id,status="Iniciando servicio de llamada…",remoteLang=remote,nativeLang=native)
        return id
    }
    @Synchronized internal fun take(id:String):VoipStart? {
        if(owner!=id)return null
        val start=pending?:return null
        pending=null
        return start.takeIf{SystemClock.elapsedRealtime()<it.expiresAt}
    }
    @Synchronized internal fun cancelPending():Boolean {
        val request=pending?:return false
        finish(request.owner,"Inicio cancelado; contenido eliminado.")
        return true
    }
    @Synchronized internal fun publish(id:String,state:VoipState){if(owner==id)mutable.value=state}
    @Synchronized internal fun finish(id:String,status:String){
        if(owner!=id)return
        owner=null;pending=null;voice=null;mutable.value=VoipState(status=status)
    }
}
