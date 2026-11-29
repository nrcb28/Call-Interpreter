package com.callinterpreter

import android.os.Bundle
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Voluntary text offload to an operator-controlled HTTPS API. No background calls or silent fallback. */
internal class PrivateTextApi:AutoCloseable {
    private val http=OkHttpClient.Builder().connectTimeout(6,TimeUnit.SECONDS)
        .callTimeout(25,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    suspend fun translate(origin:String,token:String,text:String,source:String,target:String):String? {
        val uri=URI(origin.trim())
        require(uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.userInfo==null&&
            uri.rawQuery==null&&uri.rawFragment==null&&uri.path.orEmpty() in listOf("","/"))
        require(token.matches(Regex("[A-Za-z0-9_-]{43}")) && text.isNotBlank() && text.length<=2000)
        val allowed=setOf("en","es","fr","de","it","pt")
        require(source in allowed && target in allowed)
        val json=JSONObject().put("text",text).put("source",source).put("target",target).toString()
        val req=Request.Builder().url(origin.trim().trimEnd('/')+"/v1/translate")
            .header("Authorization","Bearer "+token).header("Cache-Control","no-store")
            .post(json.toRequestBody("application/json".toMediaType())).build()
        return suspendCancellableCoroutine{continuation->
            val call=http.newCall(req)
            continuation.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:java.io.IOException){if(continuation.isActive)continuation.resumeWithException(e)}
                override fun onResponse(call:Call,response:Response){
                    try{
                        response.use{
                            if(!it.isSuccessful)throw IllegalStateException("HTTP "+it.code)
                            check(it.header("Content-Type")?.substringBefore(';')=="application/json")
                            val body=it.body?:error("Missing response")
                            check(body.contentLength()<=32768)
                            val buffer=java.io.ByteArrayOutputStream()
                            val chunk=ByteArray(4096)
                            body.byteStream().use{stream->
                                while(true){
                                    if(!continuation.isActive)return
                                    val n=stream.read(chunk)
                                    if(n<0)break
                                    check(buffer.size()+n<=32768)
                                    buffer.write(chunk,0,n)
                                }
                            }
                            val parsed=JSONObject(buffer.toString("UTF-8"))
                            check(parsed.optString("source")==source && parsed.optString("target")==target)
                            val value=if(parsed.isNull("translation"))null else parsed.getString("translation").take(4000)
                            if(continuation.isActive)continuation.resume(value)
                        }
                    }catch(e:Exception){if(continuation.isActive)continuation.resumeWithException(e)}
                }
            })
        }
    }
    override fun close(){http.dispatcher.cancelAll();http.connectionPool.evictAll();http.dispatcher.executorService.shutdown()}
}
class PrivateApiActivity:ComponentActivity(){
    private var epoch by mutableLongStateOf(0L)
    private var work:Job?=null
    private var result by mutableStateOf("")
    private var status by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private val client=PrivateTextApi()
    private fun invalidate(){epoch++;work?.cancel();work=null;busy=false;result="";status=""}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme {
            var origin by remember(epoch){mutableStateOf("")}
            var token by remember(epoch){mutableStateOf("")}
            var text by remember(epoch){mutableStateOf("")}
            var source by remember(epoch){mutableStateOf("en")}
            var target by remember(epoch){mutableStateOf("es")}
            var consent by remember(epoch){mutableStateOf(false)}
            val allowed=setOf("en","es","fr","de","it","pt")
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("API privada de traducción",style=MaterialTheme.typography.headlineMedium)
                Text("Opcional. Solo se envía el texto mostrado y los idiomas seleccionados a tu servidor HTTPS. El servidor puede leerlos en claro. No se envía audio, historial ni muestras de voz.")
                OutlinedTextField(origin,{origin=it.take(300);consent=false},enabled=!busy,label={Text("Origen HTTPS de tu servidor")},singleLine=true)
                OutlinedTextField(token,{token=it.take(43);consent=false},enabled=!busy,label={Text("Token temporal con permiso translate")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
                if(!busy){
                    LanguagePicker("Origen",source,{source=it;consent=false},allowed)
                    LanguagePicker("Destino",target,{target=it;consent=false},allowed)
                }
                OutlinedTextField(text,{text=it.take(2000);consent=false;result=""},enabled=!busy,label={Text("Texto exacto autorizado")},modifier=Modifier.fillMaxWidth())
                Row{Checkbox(consent,{consent=it},enabled=!busy);Text("Confío en el servidor y autorizo esta petición.",modifier=Modifier.padding(top=10.dp))}
                Button(enabled=consent&&!busy&&token.length==43&&text.isNotBlank()&&origin.startsWith("https://"),onClick={
                    val id=epoch
                    val endpoint=origin;val credential=token;val input=text;val from=source;val to=target
                    token="";consent=false;busy=true;result="";status="Procesando en servidor privado…"
                    work=lifecycleScope.launch{
                        try{
                            val translated=client.translate(endpoint,credential,input,from,to)
                            if(id==epoch){result=translated.orEmpty();status=if(translated==null)"Modelo de traducción no disponible." else "Revisa la traducción."}
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){if(id==epoch)status="Petición no disponible: revisa HTTPS, token, permisos y modelos."}
                        finally{if(id==epoch)busy=false}
                    }
                }){Text("Autorizar y traducir")}
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(status)
                if(result.isNotBlank())Text(result)
                OutlinedButton(onClick=::invalidate){Text("Cancelar y borrar")}
                OutlinedButton(onClick={finish()}){Text("Volver")}
            }
        }}
    }
    override fun onStop(){invalidate();super.onStop()}
    override fun onDestroy(){client.close();super.onDestroy()}
}
