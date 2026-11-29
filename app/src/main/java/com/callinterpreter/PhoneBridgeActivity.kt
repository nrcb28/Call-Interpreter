package com.callinterpreter

import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PhoneBridgeActivity:ComponentActivity(){
    private var running by mutableStateOf(false)
    private var mini by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var original by mutableStateOf("")
    private var translated by mutableStateOf("")
    private var job:Job?=null
    private var generation=0L
    private val current=AtomicReference<Call?>(null)
    private val http=OkHttpClient.Builder().callTimeout(5,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private fun stop(message:String=""){
        generation++;running=false;job?.cancel();job=null;current.getAndSet(null)?.cancel()
        original="";translated="";status=message
    }
    private fun start(origin:String,token:String){
        if(BuildConfig.STRICT_OFFLINE||running)return
        val valid=runCatching{URI(origin).let{it.scheme=="https"&&!it.host.isNullOrBlank()&&it.userInfo==null&&it.rawQuery==null&&it.rawFragment==null&&it.path.orEmpty() in listOf("","/")}}.getOrDefault(false)
        if(!valid||!token.matches(Regex("[A-Za-z0-9_-]{43}"))){status="Revisa HTTPS y token temporal.";return}
        val id=++generation
        running=true;status="Conectando a la centralita…"
        job=lifecycleScope.launch{
            try{
                while(isActive&&generation==id){
                    if((getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceLocked){stop("Pantalla bloqueada.");return@launch}
                    val data=withContext(Dispatchers.IO){
                        val request=Request.Builder().url(origin.trimEnd('/')+"/v1/phone/captions").header("Authorization","Bearer "+token).header("Cache-Control","no-store").build()
                        val call=http.newCall(request);current.set(call)
                        try{
                            call.execute().use{response->
                                check(response.isSuccessful)
                                val body=response.body?:error("Missing response")
                                check(body.contentLength()<=160000)
                                val out=java.io.ByteArrayOutputStream()
                                val chunk=ByteArray(4096)
                                body.byteStream().use{input->
                                    while(true){ensureActive();val n=input.read(chunk);if(n<0)break;check(out.size()+n<=160000);out.write(chunk,0,n)}
                                }
                                JSONObject(out.toString("UTF-8"))
                            }
                        }finally{current.compareAndSet(call,null)}
                    }
                    if(id!=generation)return@launch
                    if(!data.getBoolean("active")){stop("Sesión finalizada o caducada.");return@launch}
                    val lines=data.getJSONArray("lines")
                    val last=lines.optJSONObject(lines.length()-1)
                    original=last?.optString("text","").orEmpty().take(2000)
                    translated=if(last==null||last.isNull("translation"))"" else last.optString("translation").take(2000)
                    status=if(last==null)"Esperando audio de la centralita…" else "Conectado · mezcla de participantes · pérdidas "+data.optInt("dropped")
                    delay(1000)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(id==generation)stop("Conexión finalizada: verifica servidor, token y certificado.")}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme{
            var endpoint by remember{mutableStateOf("")}
            var token by remember{mutableStateOf("")}
            var consent by remember{mutableStateOf(false)}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(if(mini)8.dp else 16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(!mini){
                    Text("Teléfono · centralita privada",style=MaterialTheme.typography.headlineMedium)
                    Text("Solo funciona en una llamada ya encaminada por tu centralita. No captura Google Teléfono. El servidor procesa audio en claro y devuelve subtítulos; todas las personas deben consentir. No se modifica tu número ni se inicia ninguna llamada.")
                    if(!running){
                        OutlinedTextField(endpoint,{endpoint=it.take(300);consent=false},label={Text("Origen HTTPS privado")},singleLine=true)
                        OutlinedTextField(token,{token=it.take(43);consent=false},label={Text("Token temporal de subtítulos")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
                        Row{Checkbox(consent,{consent=it});Text("Autorización de todos los participantes.")}
                        Button(onClick={val secret=token;token="";consent=false;start(endpoint.trim(),secret)},enabled=consent&&token.length==43&&!BuildConfig.STRICT_OFFLINE){Text("Conectar subtítulos")}
                    }
                    if(running&&packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)){
                        Button(onClick={if(!runCatching{enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build())}.getOrDefault(false))status="PiP no disponible; utiliza pantalla dividida."}){Text("Mostrar sobre la llamada (PiP)")}
                    }
                    if(running)OutlinedButton(onClick={stop("Desconectado.")}){Text("Detener y borrar")}
                    TextButton(onClick={runCatching{startActivity(Intent(Intent.ACTION_DIAL))}}){Text("Abrir marcador (no inicia llamada)")}
                }
                Text(status,style=MaterialTheme.typography.labelMedium)
                if(!mini&&original.isNotBlank())Text(original)
                Text(translated.ifBlank{if(original.isNotBlank())"Traducción no disponible"else ""},style=MaterialTheme.typography.titleLarge)
                if(!mini)TextButton(onClick={finish()}){Text("Volver")}
            }
        }}
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig);mini=isInPictureInPictureMode
    }
    override fun onStop(){if(!isInPictureInPictureMode)stop();super.onStop()}
    override fun onDestroy(){stop();http.dispatcher.executorService.shutdown();http.connectionPool.evictAll();super.onDestroy()}
}
