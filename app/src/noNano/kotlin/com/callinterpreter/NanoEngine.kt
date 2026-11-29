package com.callinterpreter

/** Default artifact remains independent of the experimental AICore dependency. */
object NanoEngine {
    val included=false
    suspend fun status():String="Gemini Nano no incluido en esta compilación."
    suspend fun prepare():String=status()
    suspend fun generate(prompt:String):String?=null
}
