package com.callinterpreter

/** Same contract in all APK profiles. The recovery variant contains no ML Kit dependency. */
class LocalTranslation {
    private val engine=TranslationEngine()
    suspend fun ready(tag:String)=engine.ready(tag)
    suspend fun download(tag:String,wifiOnly:Boolean)=engine.download(tag,wifiOnly)
    suspend fun remove(tag:String)=engine.remove(tag)
    suspend fun translate(text:String,from:String,to:String)=engine.translate(text,from,to)
    suspend fun identify(text:String)=engine.identify(text)
    suspend fun detect(text:String)=engine.detect(text)
}
