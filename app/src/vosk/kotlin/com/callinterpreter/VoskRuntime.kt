package com.callinterpreter

import org.vosk.Model
import org.vosk.Recognizer

internal object VoskRuntime { const val included=true }
internal class VoskModel(path:String):AutoCloseable {
    private val model=Model(path)
    fun recognizer(sampleRate:Float)=VoskRecognizer(Recognizer(model,sampleRate))
    override fun close(){model.close()}
}
internal class VoskRecognizer(private val recognizer:Recognizer):AutoCloseable {
    fun acceptWaveForm(samples:ShortArray,size:Int)=recognizer.acceptWaveForm(samples,size)
    val result:String get()=recognizer.result
    val partialResult:String get()=recognizer.partialResult
    fun reset(){recognizer.reset()}
    override fun close(){recognizer.close()}
}
