package com.callinterpreter

import android.os.SystemClock
import com.callinterpreter.core.NativeCaptionLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Main-thread-only adapter. No saved consent or text. */
internal object NativeCaptionSession {
    private val lifecycle=NativeCaptionLifecycle(SystemClock::elapsedRealtime)
    private val mutable=MutableStateFlow(lifecycle.state)
    val state=mutable.asStateFlow()
    private fun update(action:()->Unit){action();mutable.value=lifecycle.state}
    fun connected(value:Boolean)=update{lifecycle.connected(value)}
    fun probe()=update{lifecycle.probe()}
    fun candidate(id:String)=update{lifecycle.candidate(id)}
    fun arm(id:String)=update{lifecycle.arm(id)}
    fun accept(id:String,text:String)=update{lifecycle.accept(id,text)}
    fun valid(inCall:Boolean,locked:Boolean):Boolean{
        val valid=lifecycle.valid(inCall,locked)
        mutable.value=lifecycle.state
        return valid
    }
    fun mayPublish(epoch: Long, revision: Long): Boolean {
        val allowed = lifecycle.mayPublish(epoch, revision)
        mutable.value = lifecycle.state
        return allowed
    }
    fun stop(message:String="Sesión detenida.")=update{lifecycle.stop(message)}
}
