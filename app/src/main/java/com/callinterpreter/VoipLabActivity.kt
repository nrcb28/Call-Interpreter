package com.callinterpreter

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.callinterpreter.core.RoomInvite

class VoipLabActivity:ComponentActivity() {
    private val controller by lazy{VoipController(this)}
    private var notice by mutableStateOf("")
    private val micPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){
        notice=if(it)"Permiso concedido; pulsa conectar de nuevo." else "Permiso denegado."
    }
    private fun connect(url:String,code:String,remote:String,native:String,consent:Boolean){
        if(!consent)return
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){micPermission.launch(Manifest.permission.RECORD_AUDIO);return}
        controller.connect(url,code,remote,native,consent)
    }
    private fun copy(text:String) {
        val clip=ClipData.newPlainText("Call Interpreter",text)
        clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {MaterialTheme{
            val s by controller.state.collectAsState()
            var endpoint by remember{mutableStateOf("")}
            var code by remember{mutableStateOf("")}
            var remote by remember{mutableStateOf("en")}
            var native by remember{mutableStateOf("es")}
            var consent by remember{mutableStateOf(false)}
            var showCode by remember{mutableStateOf(false)}
            val active=s.session!=null
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Llamada propia · laboratorio",style=MaterialTheme.typography.headlineMedium)
                Text("Dos instancias de Call Interpreter. Relay WSS autogestionado; no Google Teléfono, PSTN ni SIP.")
                Text("Prototipo experimental de PCM cifrado, no WebRTC ni protocolo auditado. No usar para conversaciones sensibles.")
                if(!active){
                    OutlinedTextField(endpoint,{endpoint=it},label={Text("Relay wss://servidor")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(code,{code=it.trim().take(43)},label={Text("Código de invitación de un solo uso")},singleLine=true,
                        visualTransformation=if(showCode)androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        OutlinedButton(onClick={RoomInvite.create().use{code=it.code}}){Text("Generar")}
                        OutlinedButton(onClick={showCode=!showCode}){Text(if(showCode)"Ocultar" else "Mostrar")}
                        OutlinedButton(onClick={copy(code)},enabled=code.length==43){Text("Copiar")}
                    }
                    Text("Comparte el código únicamente con el interlocutor autorizado por un canal de confianza. Genera uno nuevo para cada llamada.")
                    LanguagePicker("Idioma del interlocutor",remote,{remote=it})
                    LanguagePicker("Mi idioma",native,{native=it})
                    Text("ASR remoto experimental: 15 idiomas candidatos Vosk. Sin modelo compatible instalado, funciona solo voz.")
                    Row{Checkbox(consent,{consent=it});Text("He informado al interlocutor de la traducción, autorizo mi micrófono y acepto el relay seleccionado.",modifier=Modifier.padding(top=8.dp))}
                    Button(onClick={connect(endpoint,code,remote,native,consent);consent=false},enabled=consent&&code.length==43&&endpoint.startsWith("wss://"),modifier=Modifier.fillMaxWidth()){Text("Conectar")}
                }else{
                    Text("Mantén esta pantalla abierta. La llamada termina al abandonar la actividad.")
                    if(s.connected)OutlinedButton(onClick=controller::toggleMute){Text(if(s.muted)"Reactivar envío de voz" else "Silenciar envío de voz")}
                    Button(onClick={controller.end();code="";consent=false},modifier=Modifier.fillMaxWidth()){Text("Colgar y borrar")}
                }
                Text(s.status,style=MaterialTheme.typography.titleMedium)
                Text(s.interpreter);if(notice.isNotEmpty())Text(notice)
                if(s.partial.isNotBlank())Text("Provisional: "+s.partial)
                s.turns.asReversed().forEach{turn->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                    Text("Interlocutor · "+remote,style=MaterialTheme.typography.labelMedium)
                    Text(turn.original);HorizontalDivider();Text(turn.translation?:"Procesando…")
                }}}
                if(s.replies.isNotEmpty()){
                    Text("Sugerencias bilingües · no se envían automáticamente",style=MaterialTheme.typography.titleMedium)
                    s.replies.forEach{reply->Card{Column(Modifier.padding(12.dp)){
                        Text(reply.foreign);Text(reply.native);OutlinedButton(onClick={copy(reply.foreign)}){Text("Copiar respuesta")}
                    }}}
                }
                Text("Discontinuidades TX: "+s.droppedTx+" · RX: "+s.droppedRx)
                OutlinedButton(onClick={finish()}){Text("Volver")}
            }
            LaunchedEffect(s.session){if(s.session==null && s.status!="Sin llamada")code=""}
        }}
    }
    override fun onStop(){if(controller.state.value.session!=null)controller.end("Llamada finalizada al salir de la pantalla.");super.onStop()}
    override fun onDestroy(){controller.close();super.onDestroy()}
}
