package com.callinterpreter

import com.callinterpreter.core.OfflinePhrases

/** Explicit recovery implementation, not a neural translator. */
internal class TranslationEngine {
    suspend fun ready(tag:String):Boolean=false
    suspend fun download(tag:String,wifiOnly:Boolean):Unit=error("ML Kit not included")
    suspend fun remove(tag:String):Unit=error("ML Kit not included")
    suspend fun translate(text:String,from:String,to:String):String =
        OfflinePhrases.exact(text,from,to)?:error("Neural MT not included; only exact local phrases")
    suspend fun identify(text:String):Pair<String,Float>?=null
    suspend fun detect(text:String):String?=null
}
