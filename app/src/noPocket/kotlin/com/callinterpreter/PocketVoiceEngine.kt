package com.callinterpreter

import android.content.Context
internal object PocketVoiceEngine {
    const val included=false
    suspend fun render(context:Context,text:String):ByteArray=error("PocketTTS not included")
}
