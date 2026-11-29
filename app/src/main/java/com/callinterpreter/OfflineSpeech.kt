package com.callinterpreter

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.callinterpreter.core.SpeechFrames
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import java.util.UUID

/** Uses only a voice marked local by the installed Android TTS provider. No cloud fallback. */
internal class OfflineSpeech(private val context:Context):AutoCloseable {
    private var engine:TextToSpeech?=null
    private var closed=false
    suspend fun render(text:String,tag:String):ByteArray=withContext(Dispatchers.Main.immediate){
        check(!closed)
        val ready=CompletableDeferred<Int>()
        val tts=TextToSpeech(context){ready.complete(it)}
        engine=tts
        val file=File.createTempFile("ci-tts-",".wav",context.cacheDir)
        try{
            check(withTimeout(5000){ready.await()}==TextToSpeech.SUCCESS)
            val locale=Locale.forLanguageTag(tag)
            val voice=tts.voices.orEmpty().filter{
                !it.isNetworkConnectionRequired && it.locale.language==locale.language &&
                    (tag!="zh-Hans"||it.locale.script=="Hans"||it.locale.country in setOf("CN","SG")) &&
                    !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }.maxByOrNull{it.quality}?:error("Offline voice unavailable")
            check(tts.setVoice(voice)==TextToSpeech.SUCCESS)
            val id=UUID.randomUUID().toString()
            val completion=CompletableDeferred<Boolean>()
            tts.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                override fun onStart(utteranceId:String?){}
                override fun onDone(utteranceId:String?){if(utteranceId==id)completion.complete(true)}
                @Deprecated("Legacy TTS callback")
                override fun onError(utteranceId:String?){if(utteranceId==id)completion.complete(false)}
                override fun onStop(utteranceId:String?,interrupted:Boolean){if(utteranceId==id)completion.complete(false)}
            })
            check(tts.synthesizeToFile(text,Bundle(),file,id)==TextToSpeech.SUCCESS)
            check(withTimeout(12000){completion.await()})
            withContext(Dispatchers.IO){
                check(file.length() in 44L..SpeechFrames.MAX_BYTES.toLong())
                val bytes=file.readBytes()
                try{SpeechFrames.fromWav(bytes)}finally{bytes.fill(0)}
            }
        }finally{
            runCatching{tts.stop()};runCatching{tts.shutdown()}
            if(engine===tts)engine=null
            file.delete()
        }
    }
    override fun close(){closed=true;engine?.let{runCatching{it.stop()}}}
}
