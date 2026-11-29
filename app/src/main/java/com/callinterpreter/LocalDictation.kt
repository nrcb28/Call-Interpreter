package com.callinterpreter

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Foreground, one utterance only. Never uses the generic/network recognizer. */
class LocalDictation(private val context:Context) {
    private var recognizer:SpeechRecognizer?=null
    private var generation=0L
    fun available():Boolean = Build.VERSION.SDK_INT>=31 &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    fun start(tag:String,status:(String)->Unit,result:(String)->Unit) {
        cancel()
        if(Build.VERSION.SDK_INT<31 || !available()) {status("ASR local no disponible.");return}
        val token=generation
        try {
            val r=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer=r
            r.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(params:Bundle?) { if(token==generation)status("Escuchando…") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB:Float) {}
                override fun onBufferReceived(buffer:ByteArray?) {}
                override fun onEndOfSpeech() { if(token==generation)status("Procesando voz local…") }
                override fun onError(error:Int) {
                    if(token!=generation)return
                    cancel()
                    status("Dictado no disponible (código "+error+"). Revisa el idioma y sus modelos.")
                }
                override fun onResults(results:Bundle?) {
                    if(token!=generation)return
                    val text=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    cancel()
                    if(text.isNullOrBlank())status("No se reconoció texto.") else result(text)
                }
                override fun onPartialResults(partialResults:Bundle?) {
                    if(token==generation)status("Escuchando… (resultado provisional)")
                }
                override fun onEvent(eventType:Int,params:Bundle?) {}
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,tag)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
            })
        } catch(e:RuntimeException) {cancel();status("No se pudo iniciar el reconocimiento local.")}
    }
    fun cancel() {
        generation++
        val r=recognizer;recognizer=null
        if(r!=null){runCatching { r.cancel() };runCatching { r.destroy() }}
    }
}
