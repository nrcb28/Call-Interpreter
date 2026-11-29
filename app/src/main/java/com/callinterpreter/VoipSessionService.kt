package com.callinterpreter

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.net.Uri
import android.media.AudioManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

/** Owns the experimental app-to-app voice session. No system dialer privileges. */
class VoipSessionService:Service() {
    companion object {
        const val START="com.callinterpreter.voip.START"
        const val STOP="com.callinterpreter.voip.STOP"
        const val MUTE="com.callinterpreter.voip.MUTE"
        const val OWNER="owner"
        const val CHANNEL="voip-session"
        const val NOTIFICATION_ID=4201
        fun setupNotification(manager:NotificationManager){
            manager.createNotificationChannel(NotificationChannel(CHANNEL,"Llamada propia",NotificationManager.IMPORTANCE_LOW)
                .apply{lockscreenVisibility=Notification.VISIBILITY_SECRET})
        }
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var owner:String?=null
    private var controller:VoipController?=null
    private var observer:Job?=null
    private var lastMuted=false
    private var lastConnected=false
    private var telecomForeground=false
    private val manager by lazy{getSystemService(NOTIFICATION_SERVICE) as NotificationManager}
    override fun onBind(intent:Intent?):IBinder?=null
    private fun action(id:String,action:String,request:Int):PendingIntent =
        PendingIntent.getService(this,request,Intent(this,VoipSessionService::class.java).setAction(action)
            .setData(Uri.parse("callinterpreter://session/"+id+"/"+request)).putExtra(OWNER,id),PendingIntent.FLAG_IMMUTABLE)
    private fun notification(id:String,connected:Boolean,muted:Boolean):Notification {
        val open=PendingIntent.getActivity(this,NOTIFICATION_ID,Intent(this,VoipLabActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if(TelecomBridge.included && telecomForeground){
            val person=Person.Builder().setName("Call Interpreter").setImportant(true).build()
            return NotificationCompat.Builder(this,CHANNEL)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle("Llamada propia").setContentIntent(open)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET).setOngoing(true)
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(person,action(id,STOP,NOTIFICATION_ID+2)))
                .addAction(0,if(muted)"Reactivar voz" else "Silenciar",action(id,MUTE,NOTIFICATION_ID+1)).build()
        }
        return Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(if(connected)"Llamada propia activa" else "Preparando llamada propia")
            .setContentText(if(muted)"Envío de voz silenciado." else "Servicio de audio autorizado. Colgar para finalizar.")
            .setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null,if(muted)"Reactivar voz" else "Silenciar",action(id,MUTE,NOTIFICATION_ID+1)).build())
            .addAction(Notification.Action.Builder(null,"Colgar",action(id,STOP,NOTIFICATION_ID+2)).build()).build()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val id=intent?.getStringExtra(OWNER)
        when(intent?.action){
            STOP->{if(id!=null && id==owner)finish("Llamada detenida; contenido eliminado.") else if(owner==null)stopSelf();return START_NOT_STICKY}
            MUTE->{if(id!=null && id==owner)controller?.toggleMute() else if(owner==null)stopSelf();return START_NOT_STICKY}
            START->Unit
            else->{if(owner==null)stopSelf();return START_NOT_STICKY}
        }
        if(owner!=null)return START_NOT_STICKY
        val request=id?.let{VoipServiceStore.take(it)}
        if(request==null){
            if(id!=null)VoipServiceStore.finish(id,"Autorización de inicio caducada.")
            stopSelf();return START_NOT_STICKY
        }
        owner=request.owner
        lastMuted=false;lastConnected=false;telecomForeground=false
        try {
            setupNotification(manager)
            check(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            check(manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL).importance!=NotificationManager.IMPORTANCE_NONE)
            check((getSystemService(AUDIO_SERVICE) as AudioManager).mode==AudioManager.MODE_NORMAL)
            val note=notification(request.owner,false,false)
            if(Build.VERSION.SDK_INT>=30)startForeground(NOTIFICATION_ID,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION_ID,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE)
            val c=VoipController(applicationContext){
                telecomForeground=true
                val callNotification=notification(request.owner,false,false)
                if(Build.VERSION.SDK_INT>=30)
                    startForeground(NOTIFICATION_ID,callNotification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                else startForeground(NOTIFICATION_ID,callNotification)
            };controller=c
            c.connect(request.endpoint,request.invite,request.remote,request.native,true,request.asr)
            VoipServiceStore.setVoice(request.owner){draft,provider->if(draft==null)c.stopSpeech() else c.speakApproved(draft,provider)}
            observer=scope.launch(start=CoroutineStart.LAZY) {
                c.state.collect{state->
                    if(owner!=request.owner)return@collect
                    if(state.session==null){finish(state.status);return@collect}
                    VoipServiceStore.publish(request.owner,state)
                    if(lastConnected!=state.connected || lastMuted!=state.muted){
                        lastConnected=state.connected;lastMuted=state.muted
                        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){finish("Permiso de notificación retirado; llamada detenida.");return@collect}
                        if(!manager.areNotificationsEnabled()){finish("Notificaciones desactivadas; llamada detenida.");return@collect}
                        manager.notify(NOTIFICATION_ID,notification(request.owner,state.connected,state.muted))
                    }
                }
            }
            observer?.start()
        } catch(e:RuntimeException){finish("No se pudo iniciar el servicio de llamada visible.")}
        return START_NOT_STICKY
    }
    private fun finish(message:String){
        val id=owner;owner=null
        observer?.cancel();observer=null
        controller?.close();controller=null
        if(id!=null)VoipServiceStore.finish(id,message)
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onTaskRemoved(rootIntent:Intent?){finish("Llamada detenida al cerrar la tarea.");super.onTaskRemoved(rootIntent)}
    override fun onDestroy(){
        val id=owner;owner=null;observer?.cancel();controller?.close();controller=null
        if(id!=null)VoipServiceStore.finish(id,"Servicio detenido; contenido eliminado.")
        scope.cancel();super.onDestroy()
    }
}
