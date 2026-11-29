package com.callinterpreter

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.callinterpreter.core.RoomInvite

class WebRtcActivity:ComponentActivity(){
    private var status by mutableStateOf("Sin llamada")
    private var active by mutableStateOf(false)
    private var muted by mutableStateOf(false)
    private val engine by lazy{RtcEngine(this){status=it;if(it.contains("detenido")||it.contains("salido"))active=false}}
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){status="Revisa el permiso y vuelve a conectar."}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme {
            var endpoint by remember{mutableStateOf("")}
            var invite by remember{mutableStateOf("")}
            var stun by remember{mutableStateOf("")}
            var consent by remember{mutableStateOf(false)}
            var showCode by remember{mutableStateOf(false)}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("WebRTC · laboratorio",style=MaterialTheme.typography.headlineMedium)
                Text("Audio humano entre dos instalaciones. DTLS-SRTP, señalización WSS de confianza. Sin traducción, voz sintética, SIP ni llamadas del sistema en este laboratorio.")
                if(!RtcEngine.included)Text("Compilación básica: usa -PenableWebRtc=true.")
                else if(!active){
                    OutlinedTextField(endpoint,{endpoint=it},label={Text("wss://relay")},singleLine=true)
                    OutlinedTextField(invite,{invite=it.take(43)},label={Text("Invitación privada")},singleLine=true,
                        visualTransformation=if(showCode)androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation())
                    Row{OutlinedButton(onClick={RoomInvite.create().use{invite=it.code}}){Text(stringResource(R.string.ui_generate))};TextButton(onClick={showCode=!showCode}){Text(if(showCode)"Ocultar" else "Mostrar")}}
                    OutlinedTextField(stun,{stun=it},label={Text("STUN propio opcional")},singleLine=true)
                    Text("Sin STUN/TURN por defecto; el servidor de señalización verá SDP/ICE. Usa solo infraestructura y participantes de confianza.")
                    Row{Checkbox(consent,{consent=it});Text("Autorizo audio y señalización con este interlocutor.")}
                    Button(onClick={
                        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)permission.launch(Manifest.permission.RECORD_AUDIO)
                        else{active=true;muted=false;engine.start(endpoint,invite,stun);invite=""}
                        consent=false
                    },enabled=consent&&invite.length==43&&endpoint.startsWith("wss://")){Text(stringResource(R.string.ui_connect))}
                }else{
                    Text("Mantén la pantalla visible. Salir detiene el laboratorio.")
                    OutlinedButton(onClick={muted=!muted;engine.mute(muted)}){Text(if(muted)"Reactivar" else "Silenciar")}
                    Button(onClick={engine.close();active=false;status="Llamada finalizada."}){Text(stringResource(R.string.ui_hangup))}
                }
                Text(status)
                OutlinedButton(onClick={finish()}){Text(stringResource(R.string.ui_back))}
            }
        }}
    }
    override fun onStop(){if(active){engine.close();active=false;status="Llamada detenida al salir."};super.onStop()}
    override fun onDestroy(){engine.close();super.onDestroy()}
}
