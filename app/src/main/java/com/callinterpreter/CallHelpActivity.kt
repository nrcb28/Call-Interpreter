package com.callinterpreter

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

/** Platform help, not a call adapter. No audio, call log, or accessibility-service access. */
class CallHelpActivity:ComponentActivity(){
    private var status by mutableStateOf("")
    private var result by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var job:Job?=null
    private var epoch=0L
    private val sample="The meeting has been moved to Friday afternoon."
    private fun open(intent:Intent){
        try{startActivity(intent)}catch(e:RuntimeException){status="No se pudo abrir esta pantalla. Busca la opción desde Ajustes o consulta al fabricante."}
    }
    private fun official(url:String){if(!BuildConfig.STRICT_OFFLINE)open(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
    private fun test(){
        if(busy)return
        val id=++epoch
        result="";status="Comprobando modelos EN/ES…";busy=true
        job=lifecycleScope.launch{
            try{
                if(!BuildConfig.MLKIT_INCLUDED){status="Esta edición no incluye traducción neuronal.";return@launch}
                val engine=LocalTranslation()
                val ready=withTimeoutOrNull(6000){engine.ready("en")&&engine.ready("es")}
                if(id!=epoch)return@launch
                if(ready!=true){status=if(ready==null)"No se pudo comprobar a tiempo." else "Falta el paquete español. Abre Configuración inicial y prepara EN/ES.";return@launch}
                val translation=withTimeoutOrNull(8000){engine.translate(sample,"en","es")}
                if(id==epoch){
                    if(translation.isNullOrBlank()){status="No se obtuvo una traducción."}
                    else{result=translation;status="El motor local devolvió una traducción. Revisa el resultado. Esta prueba no comprueba el reconocimiento de voz ni la telefonía."}
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(id==epoch)status="No se pudo ejecutar el motor de texto local. Comprueba los modelos y los recursos."}
            finally{if(id==epoch)busy=false}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme{
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                Text("Ayuda y pruebas",style=MaterialTheme.typography.headlineMedium)
                Text("Guía de llamadas, modelos y solución de problemas. Dispositivo: "+Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE)
                CallStatePanel("Llamadas telefónicas normales","Call Interpreter no recibe ni traduce automáticamente el audio de una llamada SIM en Google Teléfono. El permiso de superposición no proporciona acceso al audio.",false)
                SectionHeading("1. Opciones nativas del teléfono","Las siguientes funciones son del sistema, no de Call Interpreter. Su disponibilidad depende del modelo y región.")
                Text("Busca Subtítulos instantáneos (Live Caption) en Ajustes o en los controles de volumen. Si está disponible, activa subtítulos de llamadas, añade inglés y revisa si permite traducir a español. En Pixel compatibles se requiere activar Traducción instantánea. Algunos teléfonos solo transcriben, sin traducir.")
                Text("Nothing Phone (1): Ajustes > Accesibilidad > Subtítulos automáticos. Activa el interruptor principal. En Idiomas instala inglés, selecciona Siempre en Subtitular llamadas, activa Escribir respuestas durante llamadas y elige la voz del sistema. Verifica primero que Google Teléfono muestre los subtítulos en una llamada de prueba.")
                OutlinedButton(onClick={open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))},modifier=Modifier.fillMaxWidth()){Text("Abrir opciones de accesibilidad")}
                OutlinedButton(onClick={open(Intent(Settings.ACTION_SETTINGS))},modifier=Modifier.fillMaxWidth()){Text("Abrir Ajustes del dispositivo")}
                Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text("Google Teléfono: pasos según modelo",style=MaterialTheme.typography.titleMedium)
                    Text("Pixel 10: Teléfono > menú > Ajustes > Traducción de voz. Activa la función, selecciona español y descarga inglés si se solicita.")
                    Text("Pixel 11 o posterior compatible: Ajustes > Sistema > Traducción instantánea > Llamadas. Añade los idiomas.")
                    Text("Durante una llamada compatible, abre Asistencia de llamadas, selecciona Traducción de voz o Traducción instantánea y el idioma inglés. Informa al interlocutor y escucha el aviso del sistema.")
                    Text("Otros Android: instalar Google Teléfono no garantiza estas funciones. Comprueba las opciones del fabricante; si no existen, el APK no puede habilitarlas.")
                    OutlinedButton(onClick={
                        try{startActivity(Intent(Intent.ACTION_DIAL).setPackage("com.google.android.dialer"))}
                        catch(e:RuntimeException){open(Intent(Intent.ACTION_DIAL))}
                    },modifier=Modifier.fillMaxWidth()){Text("Abrir Teléfono (sin marcar)")}
                }}
                Text("No cambiamos tu marcador predeterminado ni solicitamos permisos telefónicos. No hay un acceso público a las pistas de audio de una llamada SIM.")
                if(!BuildConfig.STRICT_OFFLINE){
                    TextButton(onClick={official("https://support.google.com/accessibility/answer/9350862?hl=es")}){Text("Guía oficial de subtítulos de Google")}
                    TextButton(onClick={official("https://support.google.com/android/answer/12623953?hl=es")}){Text("Ayuda oficial sobre ajustes restringidos")}
                    TextButton(onClick={official("https://support.google.com/pixelphone/answer/16477051?hl=es")}){Text("Guía oficial de traducción de llamadas Pixel")}
                }
                SectionHeading("Alternativa con dos dispositivos","Si tu móvil no dispone de traducción nativa, puedes probar una llamada en altavoz en un teléfono y usar el intérprete presencial de Call Interpreter en otro dispositivo, con conocimiento y consentimiento de todos los participantes. Es reconocimiento acústico ambiental, no acceso digital al audio de la llamada. La calidad depende del ruido, volumen y modelos; no sustituye la traducción nativa ni transmite respuestas automáticamente.")
                FeatureTile("Subtítulos nativos · prueba local","Adaptador limitado, depende de vistas accesibles que Android exponga",R.drawable.ic_ci_translate){open(Intent(this@CallHelpActivity,NativeCaptionActivity::class.java))}
                SectionHeading("2. Asistente manual","Escribe texto, traduce y revisa una respuesta; copia o muestra una traducción terminada en PiP si el teléfono lo admite.")
                if(callingActivity!=null)Button(onClick={setResult(RESULT_OK);finish()},modifier=Modifier.fillMaxWidth()){Text("Abrir traductor manual")}
                else Text("Regresa a Inicio > Llamadas > Asistente manual para abrirlo.")
                Text("La ventana flotante no escucha otras apps. No hace falta conceder superposición para traducir texto.")
                SectionHeading("3. Probar traducción real en el dispositivo","Prueba del motor neuronal con texto fijo, sin micrófono, relay ni simulación.")
                Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(sample)
                    Button(onClick=::test,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Probar inglés → español")}
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(result.isNotBlank())Text(result,style=MaterialTheme.typography.titleLarge)
                    if(status.isNotBlank())Text(status)
                }}
                SectionHeading("4. Probar reconocimiento de voz","Prepara Vosk inglés o Whisper multilingüe y el paquete español. Habla una frase en inglés en una conversación presencial, con consentimiento.")
                FeatureTile("Interpretación presencial","Configurar/importar modelos, iniciar y verificar subtítulos",R.drawable.ic_ci_mic){open(Intent(this@CallHelpActivity,LiveInterpreterActivity::class.java))}
                FeatureTile("Whisper","Importar un modelo local o probar un WAV autorizado",R.drawable.ic_ci_mic){open(Intent(this@CallHelpActivity,WhisperActivity::class.java))}
                if(!BuildConfig.STRICT_OFFLINE){
                    SectionHeading("5. Llamadas propias por Internet o red privada","No usa tu número SIM ni recibe llamadas normales. Requiere dos instancias y un relay WSS propio previamente desplegado.")
                    Text("En ambos teléfonos: prepara modelos e idiomas, introduce la misma dirección WSS e invitación nueva, informa a ambas personas y conecta. Configura inglés como idioma del interlocutor y español como tu idioma. Habla y comprueba original, traducción provisional y definitiva. Si el motor no está listo, la app avisa antes de conectar.")
                    FeatureTile("Configurar llamada VoIP","Abrir conexión privada y comprobación previa",R.drawable.ic_ci_call){open(Intent(this@CallHelpActivity,VoipLabActivity::class.java))}
                    TextButton(onClick={official("https://github.com/nrcb28/Call-Interpreter/blob/main/docs/VOIP_LAB.md")}){Text("Documentación de instalación del relay")}
                }
                SectionHeading("6. Solución de problemas")
                Text("Sin subtítulos: comprueba modalidad, permisos, modelos, batería/recursos y que la voz llega a la sesión. Sin voz sintetizada: prepara una voz local compatible y revisa el mensaje antes de autorizar su envío. Sin ventana flotante: utiliza PiP o pantalla dividida. Ninguna de estas opciones añade acceso a una llamada SIM.")
                FeatureTile("Diagnóstico","Comprobar motores, paquetes y permisos",R.drawable.ic_ci_settings){open(Intent(this@CallHelpActivity,CompatibilityActivity::class.java))}
                OutlinedButton(onClick={finish()},modifier=Modifier.fillMaxWidth()){Text("Volver")}
            }
        }}
    }
    override fun onStop(){epoch++;job?.cancel();busy=false;result="";status="";super.onStop()}
}
