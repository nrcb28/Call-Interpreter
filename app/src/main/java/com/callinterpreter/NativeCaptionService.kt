package com.callinterpreter

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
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
        if(SystemClock.elapsedRealtime()>=s.expires||
            (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceLocked||
            (getSystemService(AUDIO_SERVICE) as AudioManager).mode!=AudioManager.MODE_IN_CALL){
            NativeCaptionSession.stop("Llamada finalizada, bloqueo o tiempo agotado.");return
        }
        if(event.packageName?.toString()!=NativeCaptionPolicy.PACKAGE||event.isPassword||
            event.eventType !in setOf(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED))return
        if(Build.VERSION.SDK_INT>=34&&event.isAccessibilityDataSensitive)return
        val node=event.source?:return
        try{
            val id=node.viewIdResourceName
            if(!NativeCaptionPolicy.candidate(node.packageName?.toString(),id,node.className?.toString()=="android.widget.TextView",
                    node.isVisibleToUser,node.isEditable,node.isPassword,Build.VERSION.SDK_INT>=34&&node.isAccessibilityDataSensitive))return
            if(id==null)return
            if(s.phase==1){NativeCaptionSession.candidate(id);return}
            if(s.selected!=id)return
            NativeCaptionPolicy.clean(node.text)?.let{NativeCaptionSession.accept(id,it)}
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
