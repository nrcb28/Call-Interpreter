package com.callinterpreter

object WhisperEngine {
    val included=true
    private val loaded by lazy { runCatching {System.loadLibrary("ci_whisper")}.isSuccess }
    fun transcribe(model:String,pcm:FloatArray,translateToEnglish:Boolean=false):Array<String>{
        check(loaded);require(pcm.isNotEmpty()&&pcm.size<=320000)
        return nativeTranscribe(model,pcm,translateToEnglish)
    }
    private external fun nativeTranscribe(model:String,pcm:FloatArray,translateToEnglish:Boolean):Array<String>
}
