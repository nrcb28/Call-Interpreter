package com.callinterpreter

import android.content.Context
import android.net.Uri
import android.telecom.DisconnectCause
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

/** Only owned, outgoing app-to-app calls. No role dialer, no PSTN, no incoming-call registration. */
internal class TelecomBridge(private val context:Context):AutoCloseable{
    companion object {const val included=true}
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var control:CallControlScope?=null
    private var closing=false
    private var registered=false
    suspend fun activate(id:String,onDisconnected:()->Unit,onMute:(Boolean)->Unit,onRoute:(String)->Unit):Boolean {
        check(!closing)
        val ready=CompletableDeferred<Boolean>()
        val manager=CallsManager(context)
        try{
            manager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
            registered=true
        }catch(e:Exception){return false}
        scope.launch{
            try{
                val attributes=CallAttributesCompat(
                    displayName="Call Interpreter",
                    address=Uri.parse("callinterpreter:"+id),
                    direction=CallAttributesCompat.DIRECTION_OUTGOING,
                    callType=CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
                    callCapabilities=0
                )
                manager.addCall(attributes,
                    { throw IllegalStateException("Incoming calls not supported") },
                    { onDisconnected() },
                    { if(closing)throw IllegalStateException("Call ended") },
                    {
                        // This prototype has no hold: immediately stop owned microphone and playback.
                        onDisconnected()
                        throw IllegalStateException("Hold is not implemented")
                    }
                ){
                    control=this
                    scope.launch{
                        try{
                            if(closing)return@launch
                            val success=setActive() is CallControlResult.Success
                            ready.complete(success)
                            if(!success)return@launch
                            launch{isMuted.collect{onMute(it)}}
                            launch{currentCallEndpoint.collect{onRoute(it.toString().take(120))}}
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){ready.complete(false);if(!closing)onDisconnected()}
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){ready.complete(false)}
            finally{ready.complete(false);control=null;if(!closing&&registered)onDisconnected()}
        }
        return withTimeoutOrNull(6500){ready.await()}==true
    }
    override fun close(){
        if(closing)return
        closing=true
        scope.launch{
            try{withTimeoutOrNull(3000){control?.disconnect(DisconnectCause(DisconnectCause.LOCAL))}}
            finally{scope.cancel();control=null}
        }
    }
}
