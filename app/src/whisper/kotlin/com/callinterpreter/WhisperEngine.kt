package com.callinterpreter

object WhisperEngine {
    val included=true
    private val loaded by lazy { runCatching {System.loadLibrary("ci_whisper")}.isSuccess }
    fun transcribe(model:String,pcm:FloatArray):Array<String>{
        check(loaded);require(pcm.isNotEmpty()&&pcm.size<=320000)
        return nativeTranscribe(model,pcm)
    }
    private external fun nativeTranscribe(model:String,pcm:FloatArray):Array<String>
}
