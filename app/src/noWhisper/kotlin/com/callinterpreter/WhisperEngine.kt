package com.callinterpreter

object WhisperEngine {
    val included=false
    fun transcribe(model:String,pcm:FloatArray,translateToEnglish:Boolean=false):Array<String> = error("Whisper not included")
}
