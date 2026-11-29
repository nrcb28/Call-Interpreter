package com.callinterpreter

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.flow.collect

/** Only called from a visible, explicitly authorized Activity via its ViewModel. */
object NanoEngine {
    val included=true
    private fun describe(status:Int)=when(status){
        FeatureStatus.AVAILABLE->"Gemini Nano disponible en el dispositivo."
        FeatureStatus.DOWNLOADABLE->"Modelo local descargable."
        FeatureStatus.DOWNLOADING->"Modelo local descargándose."
        else->"Gemini Nano no compatible o no disponible."
    }
    suspend fun status():String {
        val client=Generation.getClient()
        try {return describe(client.checkStatus())} finally {client.close()}
    }
    suspend fun prepare():String {
        val client=Generation.getClient()
        try {
            if(client.checkStatus()==FeatureStatus.DOWNLOADABLE)client.download().collect{}
            return describe(client.checkStatus())
        } finally {client.close()}
    }
    suspend fun generate(prompt:String):String? {
        val client=Generation.getClient()
        try {
            if(client.checkStatus()!=FeatureStatus.AVAILABLE)return null
            return client.generateContent(prompt).candidates.firstOrNull()?.text
        } finally {client.close()}
    }
}
