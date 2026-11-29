package com.callinterpreter

import android.content.Context
import com.callinterpreter.core.SpeechFrames
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Optional English-only model, user-enrolled local reference. No network client. */
internal object PocketVoiceEngine {
    const val included=true
    suspend fun render(context:Context,text:String):ByteArray=withContext(Dispatchers.Default){
        require(text.startsWith("Synthesized voice message. ")&&text.length<=247)
        val models=PocketModels(context);check(models.ready())
        val pcm=VoiceReferenceVault(context).read()
        val data=ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val reference=FloatArray(data.remaining()){data.get()/32768f}
        pcm.fill(0)
        fun path(name:String)=File(models.directory,name).absolutePath
        val pocket=OfflineTtsPocketModelConfig(
            lmFlow=path("lm_flow.int8.onnx"),lmMain=path("lm_main.int8.onnx"),
            encoder=path("encoder.onnx"),decoder=path("decoder.int8.onnx"),
            textConditioner=path("text_conditioner.onnx"),vocabJson=path("vocab.json"),
            tokenScoresJson=path("token_scores.json"),voiceEmbeddingCacheCapacity=1)
        val config=OfflineTtsConfig(model=OfflineTtsModelConfig(pocket=pocket,numThreads=2,debug=false,provider="cpu"))
        val job=currentCoroutineContext()
        var tts:OfflineTts?=null
        try{
            tts=OfflineTts(config=config)
            val audio=tts.generateWithConfigAndCallback(text,GenerationConfig(
                referenceAudio=reference,referenceSampleRate=16000,numSteps=2)){if(job.isActive)1 else 0}
            try{
                job.ensureActive()
                val rate=audio.sampleRate;val count=audio.samples.size
                require(rate in 8000..48000 && count in 1..rate*SpeechFrames.MAX_SECONDS)
                val wav=ByteBuffer.allocate(44+count*2).order(ByteOrder.LITTLE_ENDIAN)
                wav.put("RIFF".toByteArray()).putInt(36+count*2).put("WAVEfmt ".toByteArray()).putInt(16)
                wav.putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
                wav.put("data".toByteArray()).putInt(count*2)
                for(sample in audio.samples){require(sample.isFinite());wav.putShort((sample.coerceIn(-1f,1f)*30000f).roundToInt().toShort())}
                val bytes=wav.array()
                try{SpeechFrames.fromWav(bytes)}finally{bytes.fill(0)}
            }finally{audio.samples.fill(0f)}
        }finally{reference.fill(0f);tts?.release()}
    }
}
