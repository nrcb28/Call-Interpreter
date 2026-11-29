package com.callinterpreter

/** Lite build excludes native Vosk/JNA entirely; never pretends that recognition is available. */
internal object VoskRuntime { const val included=false }
internal class VoskModel(path:String):AutoCloseable {
    init { error("Vosk is not included in this build") }
    fun recognizer(sampleRate:Float):VoskRecognizer=error("Vosk unavailable")
    override fun close(){}
}
internal class VoskRecognizer:AutoCloseable {
    fun acceptWaveForm(samples:ShortArray,size:Int):Boolean=error("Vosk unavailable")
    val result:String get()=error("Vosk unavailable")
    val partialResult:String get()=error("Vosk unavailable")
    fun reset(){}
    override fun close(){}
}
