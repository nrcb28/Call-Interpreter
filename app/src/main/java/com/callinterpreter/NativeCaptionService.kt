package com.callinterpreter

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import com.callinterpreter.core.NativeCaptionPolicy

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
        if(event.packageName?.toString()!=NativeCaptionPolicy.PACKAGE||event.isPassword||
            !NativeCaptionSession.isEventFromCurrentPhase(event.eventTime))return
        val textChanged = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                (event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT) != 0)
        if (!textChanged) return
        if(Build.VERSION.SDK_INT>=34&&event.isAccessibilityDataSensitive)return
        // The platform may include text in events and source nodes. Do not use it in the probe.
        // Request only the source node on API 33+, without prefetching related nodes.
        val node = (if (Build.VERSION.SDK_INT >= 33) event.getSource(0) else event.source) ?: return
        try{
            val candidate = NativeCaptionPolicy.candidate(
                node.packageName?.toString(), node.viewIdResourceName, event.windowId, node.windowId,
                node.className?.toString() == "android.widget.TextView", node.isVisibleToUser,
                node.isEditable, node.isPassword, Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive
            ) ?: return
            if (s.phase == 1) NativeCaptionSession.candidate(candidate)
            else NativeCaptionSession.accept(candidate) { node.text }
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
