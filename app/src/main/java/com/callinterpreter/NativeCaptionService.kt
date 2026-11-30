package com.callinterpreter

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import com.callinterpreter.core.NativeCaptionPolicy
import com.callinterpreter.core.NativeCaptionProbeObservation

/** Opt-in accessibility bridge: only an event's own visible, non-sensitive caption node.
 * No root-window traversal, screenshots, gestures, text injection or notification reading.
 */
class NativeCaptionService:AccessibilityService(){
    override fun onServiceConnected(){super.onServiceConnected();NativeCaptionSession.connected(true)}
    override fun onAccessibilityEvent(event:AccessibilityEvent?){
        val s=NativeCaptionSession.state.value
        if(s.phase==0||event==null)return
        if(!NativeCaptionSession.valid((getSystemService(AUDIO_SERVICE) as AudioManager).mode==AudioManager.MODE_IN_CALL,
            (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceLocked ||
                !(getSystemService(POWER_SERVICE) as PowerManager).isInteractive))return
        if (event.packageName?.toString() != NativeCaptionPolicy.PACKAGE ||
            !NativeCaptionSession.isEventFromCurrentPhase(event.eventTime)) return
        if (event.isPassword || (Build.VERSION.SDK_INT >= 34 && event.isAccessibilityDataSensitive)) {
            NativeCaptionSession.observeProbe(NativeCaptionProbeObservation.REJECTED)
            return
        }
        val textChanged = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                (event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT) != 0)
        if (!textChanged) {
            NativeCaptionSession.observeProbe(NativeCaptionProbeObservation.NON_TEXT_EVENT)
            return
        }

        // Consult the event source only. The app never uses the node's text in the probe.
        val node = if (Build.VERSION.SDK_INT >= 33) event.getSource(0) else event.source
        if (node == null) {
            NativeCaptionSession.observeProbe(NativeCaptionProbeObservation.NO_SOURCE)
            return
        }
        try {
            val nodePackage = node.packageName?.toString()
            val viewId = node.viewIdResourceName
            val candidate = NativeCaptionPolicy.candidate(
                nodePackage, viewId, event.windowId, node.windowId,
                node.className?.toString() == "android.widget.TextView", node.isVisibleToUser,
                node.isEditable, node.isPassword, Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive
            )
            if (s.phase == 1) {
                val observation = when {
                    candidate != null -> NativeCaptionProbeObservation.ELIGIBLE
                    nodePackage == NativeCaptionPolicy.PACKAGE && viewId == null -> NativeCaptionProbeObservation.NO_VIEW_ID
                    else -> NativeCaptionProbeObservation.REJECTED
                }
                NativeCaptionSession.observeProbe(observation)
                if (candidate != null) NativeCaptionSession.candidate(candidate)
            } else if (candidate != null) {
                NativeCaptionSession.accept(candidate) { node.text }
            }
        }finally{
            @Suppress("DEPRECATION")
            node.recycle()
        }
    }
    override fun onInterrupt(){NativeCaptionSession.stop("Servicio interrumpido.")}
    override fun onUnbind(intent:android.content.Intent?):Boolean{
        NativeCaptionSession.connected(false);return super.onUnbind(intent)
    }
    override fun onDestroy(){NativeCaptionSession.connected(false);super.onDestroy()}
}
