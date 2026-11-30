package com.callinterpreter

import android.os.SystemClock
import com.callinterpreter.core.NativeCaptionCandidate
import com.callinterpreter.core.NativeCaptionLifecycle
import com.callinterpreter.core.NativeCaptionProbeObservation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Main-thread-only adapter. No saved consent or text. */
internal object NativeCaptionSession {
    private val lifecycle=NativeCaptionLifecycle(SystemClock::elapsedRealtime)
    private val mutable=MutableStateFlow(lifecycle.state)
    private var phaseStartedUptime = 0L
    val state=mutable.asStateFlow()
    private fun update(action: () -> Unit) {
        val previousEpoch = lifecycle.state.epoch
        action()
        val current = lifecycle.state
        if (current.phase != 0 && current.epoch != previousEpoch) {
            phaseStartedUptime = SystemClock.uptimeMillis()
        }
        mutable.value = current
    }
    // AccessibilityEvent.eventTime uses uptime, unlike the elapsed-realtime session deadlines.
    fun isEventFromCurrentPhase(eventUptime: Long) = eventUptime >= phaseStartedUptime

    fun connected(value:Boolean)=update{lifecycle.connected(value)}
    fun probe()=update{lifecycle.probe()}
    fun observeProbe(observation: NativeCaptionProbeObservation) = update { lifecycle.observeProbe(observation) }
    fun candidate(candidate: NativeCaptionCandidate) = update { lifecycle.candidate(candidate) }
    fun arm(candidate: NativeCaptionCandidate) = update { lifecycle.arm(candidate) }
    fun accept(candidate: NativeCaptionCandidate, readText: () -> CharSequence?) =
        update { lifecycle.accept(candidate, readText) }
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
