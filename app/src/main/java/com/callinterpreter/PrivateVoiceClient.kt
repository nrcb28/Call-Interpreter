package com.callinterpreter

import com.callinterpreter.core.SpeechFrames
import com.callinterpreter.core.SpokenReply
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Separately opted-in private server. No profile/audio upload, no redirect, no implicit fallback. */
internal sealed interface VoiceProvider { data object Pocket:VoiceProvider }
internal class PrivateVoiceConfig(val endpoint:String,val token:String):VoiceProvider {
    override fun toString()="PrivateVoiceConfig(redacted)"
}
internal class PrivateVoiceClient:AutoCloseable {
    private val client=OkHttpClient.Builder().connectTimeout(6,TimeUnit.SECONDS)
        .callTimeout(35,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    suspend fun render(config:PrivateVoiceConfig,text:String,language:String):ByteArray {
        val uri=URI(config.endpoint.trim())
        require(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null &&
            uri.rawQuery==null && uri.rawFragment==null && uri.path.orEmpty() in listOf("","/"))
        require(config.token.matches(Regex("[A-Za-z0-9_-]{43}")) && language in SpokenReply.privateLanguages)
        val json=JSONObject().put("text",text).put("language",language)
            .put("confirmed",true).put("disclosed",true).toString()
        val request=Request.Builder().url(config.endpoint.trim().trimEnd('/')+"/v1/synthesize")
            .header("Authorization","Bearer "+config.token)
            .post(json.toRequestBody("application/json".toMediaType())).build()
        return suspendCancellableCoroutine{continuation->
            val call=client.newCall(request)
            continuation.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:java.io.IOException){if(continuation.isActive)continuation.resumeWithException(e)}
                override fun onResponse(call:Call,response:Response){
                    try{
                        response.use{
                            check(it.isSuccessful && it.header("Content-Type")?.substringBefore(';')=="audio/wav")
                            val body=it.body?:error("Missing body")
                            val length=body.contentLength()
                            check(length<0 || length<=SpeechFrames.MAX_BYTES)
                            val out=java.io.ByteArrayOutputStream()
                            val buffer=ByteArray(8192)
                            body.byteStream().use{stream->
                                while(true){
                                    if(!continuation.isActive)return
                                    val n=stream.read(buffer)
                                    if(n<0)break
                                    check(out.size()+n<=SpeechFrames.MAX_BYTES)
                                    out.write(buffer,0,n)
                                }
                            }
                            val bytes=out.toByteArray()
                            val pcm=try{SpeechFrames.fromWav(bytes)}finally{bytes.fill(0)}
                            if(continuation.isActive)continuation.resume(pcm) else pcm.fill(0)
                        }
                    }catch(e:Exception){if(continuation.isActive)continuation.resumeWithException(e)}
                }
            })
        }
    }
    override fun close(){client.dispatcher.cancelAll();client.connectionPool.evictAll();client.dispatcher.executorService.shutdown()}
}
