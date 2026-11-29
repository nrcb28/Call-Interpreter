package com.callinterpreter

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.callinterpreter.core.*

/** Versioned completion marker, not a saved consent or permission grant. */
internal class SetupStore(context:Context){
    private val prefs=context.getSharedPreferences("interpreter-onboarding",Context.MODE_PRIVATE)
    fun completed()=prefs.getInt("schema",0)>=1
    fun complete(){prefs.edit().putInt("schema",1).apply()}
}
internal data class SetupPermissions(val mic:Boolean=false,val notifications:Boolean=false,val overlay:Boolean=false)
class SetupActivity:ComponentActivity(){
    companion object {
        internal fun forCaptionLanguages(context: Context, source: String, target: String) =
            Intent(context, SetupActivity::class.java)
                .putExtra("captionSource", source)
                .putExtra("captionTarget", target)
    }
    private val vm:InterpreterViewModel by viewModels()
    private var permissions by mutableStateOf(SetupPermissions())
    private var notice by mutableStateOf("")
    private var requested=false
    private val permissionLauncher=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        requested=false;refresh()
        notice=if(granted)"Permiso concedido." else "Permiso no concedido. Puedes continuar o gestionarlo en Ajustes."
    }
    private fun refresh(){
        val manager=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        permissions=SetupPermissions(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED,
            manager.areNotificationsEnabled() && (Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED),
            Settings.canDrawOverlays(this))
    }
    private fun request(permission:String){
        if(requested)return
        notice=""
        requested=true
        try{permissionLauncher.launch(permission)}catch(e:RuntimeException){requested=false;notice="No se pudo mostrar la solicitud. Usa Información de la aplicación."}
    }
    private fun openSetting(action:String){
        notice=""
        try{
            val intent=if(action==Settings.ACTION_APP_NOTIFICATION_SETTINGS)Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)
                else Intent(action,Uri.parse("package:"+packageName))
            startActivity(intent)
        }catch(e:RuntimeException){notice="Abre Ajustes > Aplicaciones > Call Interpreter manualmente."}
    }
    private fun complete(save:Boolean,source:String,native:String,tone:Tone,asr:AsrChoice,large:Boolean){
        if(vm.state.busy)return
        if(save){
            vm.setSource(source);vm.setNative(native);vm.setTone(tone);vm.savePreferences(asr,large)
        }
        SetupStore(this).complete()
        setResult(RESULT_OK)
        finish()
    }
    override fun onResume(){super.onResume();refresh()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme{
            val initial=remember{vm.preferences()}
            val captionSource = intent.getStringExtra("captionSource")?.takeIf { tag ->
                Languages.all.any { it.tag == tag }
            }
            val captionTarget = intent.getStringExtra("captionTarget")?.takeIf { tag ->
                Languages.all.any { it.tag == tag }
            }
            val fromCaptions = captionSource != null && captionTarget != null
            var page by rememberSaveable{mutableIntStateOf(if (fromCaptions) 2 else 0)}
            var source by rememberSaveable{mutableStateOf(captionSource ?: initial.source)}
            var native by rememberSaveable{mutableStateOf(captionTarget ?: initial.native)}
            var tone by rememberSaveable{mutableStateOf(initial.tone)}
            var asr by rememberSaveable{mutableStateOf(initial.asr)}
            var large by rememberSaveable{mutableStateOf(initial.largeCaptions)}
            var wifi by rememberSaveable{mutableStateOf(true)}
            val s=vm.state
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Configura Call Interpreter",style=MaterialTheme.typography.headlineMedium)
                Text("Paso "+(page+1)+" de 4",style=MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress={(page+1)/4f},modifier=Modifier.fillMaxWidth())
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    when(page){
                        0->{
                            SectionHeading("Tus idiomas","Puedes cambiarlos cuando quieras.")
                            LanguagePicker("Mi idioma",native,{native=it})
                            LanguagePicker("Idioma del interlocutor",source,{source=it})
                            TextButton(onClick={val old=source;source=native;native=old}){Text("Intercambiar idiomas")}
                            if(source==native)Text("Elige dos idiomas distintos para traducir.",color=MaterialTheme.colorScheme.error)
                            Text("Procesamiento local si los modelos están preparados. No se guarda conversación por defecto.")
                            Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("Importante: llamadas normales",style=MaterialTheme.typography.titleMedium)
                                Text("Esta app no intercepta llamadas SIM de Google Teléfono. Consulta Llamadas > Ayuda para llamadas normales y las funciones nativas de tu móvil. Para subtítulos de una llamada normal, habilita primero la función en Ajustes del teléfono. La prueba local solo puede usar el texto que Android exponga. El traductor manual está disponible sin permisos adicionales.")
                            }}
                        }
                        1->{
                            SectionHeading("Permisos opcionales","Solicita cada permiso pulsando su botón. No se inicia el micrófono ni una llamada en este asistente.")
                            PermissionCard("Micrófono","Reconocimiento de voz presencial y llamadas propias.",permissions.mic,"Solicitar micrófono"){request(Manifest.permission.RECORD_AUDIO)}
                            PermissionCard("Notificaciones","Aviso visible y control para detener sesiones de audio.",permissions.notifications,"Activar notificaciones"){
                                if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)request(Manifest.permission.POST_NOTIFICATIONS)
                                else openSetting(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            }
                            PermissionCard("Ventana sobre otras apps","Panel manual opcional; no accede al audio de Google Teléfono.",permissions.overlay,"Abrir permiso de superposición"){openSetting(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)}
                            if(!permissions.overlay){
                                Text("Si el interruptor está en gris, Android puede haber restringido los APK externos. Usa el traductor manual, PiP o pantalla dividida si están disponibles.")
                            }
                            OutlinedButton(onClick={openSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)},modifier=Modifier.fillMaxWidth()){Text("Información de la aplicación")}
                            TextButton(onClick=::refresh){Text("Actualizar estado")}
                            if(notice.isNotBlank())Text(notice)
                            Text("No se piden contactos, SMS, registro de llamadas ni captura de pantalla. El adaptador experimental de subtítulos solicita accesibilidad por separado, solo si decides probarlo. No desactives protecciones del sistema.",style=MaterialTheme.typography.bodySmall)
                        }
                        2->{
                            SectionHeading("Modelos y voz","Prepara solo los idiomas que necesitas. La descarga es opcional; no se envía conversación.")
                            Text("Idiomas: "+native+" ↔ "+source)
                            if(BuildConfig.MLKIT_INCLUDED){
                                listOf(native,source).distinct().forEach{tag->
                                    Text(Languages.all.first{it.tag==tag}.name+" · "+when(s.models[tag]){true->"Preparado";false->"Sin modelo";null->"Sin comprobar"})
                                }
                                OutlinedButton(onClick={vm.refreshModels(listOf(native,source))},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Text("Comprobar paquetes locales")}
                                if(!BuildConfig.STRICT_OFFLINE){
                                    Row{Checkbox(wifi,{wifi=it},enabled=!s.busy);Text("Solo Wi-Fi",modifier=Modifier.padding(top=10.dp))}
                                    Button(onClick={vm.prepare(listOf(native,source),wifi)},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Text("Preparar traducción local")}
                                }else Text("Edición estricta: las descargas están desactivadas.")
                            }else Text("Edición de recuperación: utiliza el repertorio de frases; no incluye ML Kit.")
                            if(s.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(s.message,style=MaterialTheme.typography.bodySmall)
                            Text("Motor de reconocimiento preferido",style=MaterialTheme.typography.titleMedium)
                            AsrChoice.entries.forEach{choice->Row{RadioButton(asr==choice,{asr=choice},enabled=!s.busy);Text(choice.name,modifier=Modifier.padding(top=10.dp))}}
                            Text("Para llamadas normales basta preparar los paquetes de texto. El diagnóstico indica si Gemini Nano o PocketTTS están disponibles. Vosk incluido: "+VoskRuntime.included+" · Whisper incluido: "+WhisperEngine.included+". Los modelos ASR y Voice Twin se importan en sus pantallas; no se descargan automáticamente.")
                        }
                        else->{
                            SectionHeading("Personalización","Tu experiencia y privacidad")
                            Text("Tono de las respuestas")
                            Tone.entries.forEach{choice->Row{RadioButton(tone==choice,{tone=choice});Text(when(choice){Tone.NEUTRAL->"Neutro";Tone.FORMAL->"Formal";Tone.CASUAL->"Informal"},modifier=Modifier.padding(top=10.dp))}}
                            Row{Checkbox(large,{large=it});Text("Subtítulos grandes",modifier=Modifier.padding(top=10.dp))}
                            Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                                Text("Resumen",style=MaterialTheme.typography.titleMedium)
                                Text("Idiomas: "+native+" ↔ "+source)
                                Text("Micrófono: "+if(permissions.mic)"autorizado" else "no autorizado")
                                Text("Notificaciones: "+if(permissions.notifications)"activadas" else "desactivadas")
                                Text("Panel flotante: "+if(permissions.overlay)"autorizado" else "opcional, no autorizado")
                                Text("No se guarda consentimiento de grabación o envío. Cada sesión requiere autorización propia. Sin permiso de superposición, usa Traducir o PiP. Para una llamada SIM, consulta las opciones nativas del sistema.")
                            }}
                        }
                    }
                }
                if (s.busy) {
                    Text("Una descarga gestionada por Android puede continuar después de cancelar la espera.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = vm::cancelWork, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancelar la espera")
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    if(page>0)OutlinedButton(onClick={page--},enabled=!s.busy,modifier=Modifier.weight(1f)){Text("Atrás")}
                    Button(onClick={if(page<3)page++ else complete(true,source,native,tone,asr,large)},enabled=!s.busy&&source!=native,modifier=Modifier.weight(1f)){Text(if(page<3)"Continuar" else "Finalizar")}
                }
                TextButton(onClick={complete(false,source,native,tone,asr,large)},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Text("Omitir y usar preferencias actuales")}
            }
        }}
    }
}
@Composable
private fun PermissionCard(title:String,description:String,allowed:Boolean,label:String,onRequest:()->Unit){
    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(title,style=MaterialTheme.typography.titleMedium)
            Text(description)
            Text(if(allowed)"Autorizado" else "No autorizado",color=if(allowed)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            if(!allowed)OutlinedButton(onClick=onRequest,modifier=Modifier.fillMaxWidth()){Text(label)}
        }
    }
}
