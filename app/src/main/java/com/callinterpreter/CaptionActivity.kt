package com.callinterpreter

import android.app.PictureInPictureParams
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/** Displays already-authorized in-memory captions; no microphone, overlay permission or other app access. */
class CaptionActivity:ComponentActivity(){
    private var original by mutableStateOf("")
    private var translated by mutableStateOf("")
    private var speaker by mutableStateOf("")
    private var mini by mutableStateOf(false)
    private var registered=false
    private var pipNotice by mutableStateOf("")
    private val screenOff=object:BroadcastReceiver(){override fun onReceive(context:Context?,intent:Intent?){clearAndFinish()}}
    private fun clearAndFinish(){original="";translated="";speaker="";finish()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val kind=intent.getStringExtra("kind")
        val id=intent.getStringExtra("session")
        if(id==null||kind !in setOf("live","voip","manual")){finish();return}
        if(kind=="manual"){
            val value=ManualCaptionHandoff.take(id)?:run{finish();return}
            original=value.original;translated=value.translation;speaker="Traducción manual · "+value.language
        }
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        registered=true
        val large=PreferenceStore(this).load().largeCaptions
        setContent{InterpreterTheme {
            Surface(Modifier.fillMaxSize()){
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(if(mini)8.dp else 16.dp),verticalArrangement=Arrangement.Center){
                    Text(speaker,style=MaterialTheme.typography.labelMedium)
                    if(!mini&&original.isNotBlank())Text(original.takeLast(300),style=MaterialTheme.typography.bodyMedium)
                    Text(translated.ifBlank{"Esperando subtítulos…"}.takeLast(if(mini)180 else 600),fontSize=if(mini)16.sp else if(large)30.sp else 22.sp)
                    if(!mini){
                        Text(if(kind=="manual")"Vista de una traducción seleccionada. No capta audio ni texto de otras aplicaciones. No se guarda." else "Solo contenido de esta sesión propia. No se guarda ni se muestra al bloquear el teléfono.")
                        if(packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
                            Button(onClick={
                                val entered=runCatching{enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build())}.getOrDefault(false)
                                if(!entered)pipNotice="Android no permitió PiP. Revisa Imagen en imagen en Ajustes o utiliza pantalla dividida."
                            }){Text("Ventana flotante (PiP)")}
                        if(pipNotice.isNotBlank())Text(pipNotice,color=MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick=::clearAndFinish){Text("Cerrar subtítulos")}
                    }
                }
            }
        }}
        if(kind=="manual")return
        lifecycleScope.launch{
            if(kind=="live")LiveStore.state.collect{s->
                if(s.session!=id){clearAndFinish();return@collect}
                speaker="Presencial · "+(s.turns.lastOrNull()?.language?:s.source)
                original=s.turns.lastOrNull()?.original.orEmpty()
                translated=s.turns.lastOrNull()?.translation.orEmpty()
            }else VoipServiceStore.state.collect{s->
                if(s.session!=id){clearAndFinish();return@collect}
                speaker="Interlocutor · "+(if(s.partial.isNotBlank())s.remoteLang else s.turns.lastOrNull()?.language?:s.remoteLang)
                original=if(s.partial.isNotBlank())s.partial else s.turns.lastOrNull()?.original.orEmpty()
                translated=if(s.partial.isNotBlank())s.partialTranslation.let{if(it.isBlank())"Provisional: "+s.partial else "Provisional: "+it} else s.turns.lastOrNull()?.let{it.translation?:it.translationIssue}.orEmpty()
            }
        }
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:android.content.res.Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig);mini=isInPictureInPictureMode
    }
    override fun onStop(){if(!isInPictureInPictureMode)clearAndFinish();super.onStop()}
    override fun onDestroy(){if(registered)runCatching{unregisterReceiver(screenOff)};original="";translated="";super.onDestroy()}
}
