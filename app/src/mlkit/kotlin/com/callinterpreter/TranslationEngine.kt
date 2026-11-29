package com.callinterpreter

import com.callinterpreter.core.Languages
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.*
import com.google.mlkit.nl.languageid.LanguageIdentification
import kotlinx.coroutines.tasks.await

internal class TranslationEngine {
    private val manager=RemoteModelManager.getInstance()
    private fun model(tag:String)=TranslateRemoteModel.Builder(Languages.engine(tag)).build()
    suspend fun ready(tag:String):Boolean = Languages.engine(tag)=="en" || manager.isModelDownloaded(model(tag)).await()
    suspend fun download(tag:String,wifiOnly:Boolean) {
        check(!BuildConfig.STRICT_OFFLINE){"Downloads disabled in strict offline build"}
        if (ready(tag)) return
        val builder=DownloadConditions.Builder()
        if(wifiOnly) builder.requireWifi()
        manager.download(model(tag),builder.build()).await()
    }
    suspend fun remove(tag:String) { if(Languages.engine(tag)!="en") manager.deleteDownloadedModel(model(tag)).await() }
    suspend fun translate(text:String,from:String,to:String):String {
        if(from==to) return text
        check(ready(from) && ready(to)) { "Faltan modelos locales" }
        val client=Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(Languages.engine(from)).setTargetLanguage(Languages.engine(to)).build())
        try { return client.translate(text).await() } finally { client.close() }
    }
    suspend fun identify(text:String):Pair<String,Float>? {
        if(text.trim().length<12)return null
        val client=LanguageIdentification.getClient()
        try {
            val best=client.identifyPossibleLanguages(text).await().maxByOrNull{it.confidence}?:return null
            val tag=Languages.all.firstOrNull{it.engineTag==best.languageTag}?.tag?:return null
            return tag to best.confidence
        }finally{client.close()}
    }
    suspend fun detect(text:String):String? {
        val client=LanguageIdentification.getClient()
        try {
            val result=client.identifyLanguage(text).await()
            return Languages.all.firstOrNull { it.engineTag==result }?.tag
        } finally { client.close() }
    }
}
