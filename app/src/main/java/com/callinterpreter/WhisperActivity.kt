package com.callinterpreter

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.callinterpreter.core.SpeechFrames
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Optional finite-file, multilingual acoustic ASR laboratory. Not cellular audio. */
class WhisperActivity:ComponentActivity(){
    private var status by mutableStateOf("")
    private var text by mutableStateOf("")
    private var hash by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var ready by mutableStateOf(false)
    private var consent=false
    private var pendingEnglish=false
    private var revision=0L
    private var work:Job?=null
    private val model by lazy{File(noBackupFilesDir,"whisper-multilingual.bin")}
    private val modelPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null && !busy && LiveStore.beginImport())runTask{
            try{
            val expected=hash
            require(expected.matches(Regex("[a-fA-F0-9]{64}")))
            withContext(Dispatchers.IO){
                val stage=File.createTempFile("whisper-",".tmp",noBackupFilesDir)
                try{
                    val digest=MessageDigest.getInstance("SHA-256")
                    var size=0L
                    contentResolver.openInputStream(uri)!!.use{input->
                        stage.outputStream().use{output->
                            val buffer=ByteArray(32768)
                            while(true){
                                ensureActive();val n=input.read(buffer);if(n<0)break
                                size+=n;require(size<=220L*1024*1024)
                                digest.update(buffer,0,n);output.write(buffer,0,n)
                            }
                        }
                    }
                    val actual=digest.digest().joinToString(""){"%02x".format(it)}
                    require(actual.equals(expected,true))
                    check(!model.exists()&&stage.renameTo(model))
                }finally{stage.delete()}
            }
            ready=true;hash="";status="Archivo verificado; compatibilidad se comprobará al transcribir."
            }finally{LiveStore.endImport()}
        }
    }
    private val audioPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val allowed=consent;consent=false
        val english=pendingEnglish;pendingEnglish=false
        if(uri!=null && allowed && !busy && model.exists() && LiveStore.beginImport())runTask{
            try{
            val id=revision
            val result=withContext(Dispatchers.IO){
                val bytes=contentResolver.openInputStream(uri)!!.use{stream->
                    val out=java.io.ByteArrayOutputStream()
                    val buffer=ByteArray(8192)
                    while(true){
                        ensureActive();val n=stream.read(buffer);if(n<0)break
                        require(out.size()+n<=SpeechFrames.MAX_BYTES);out.write(buffer,0,n)
                    }
                    out.toByteArray()
                }
                val pcm=try{SpeechFrames.fromWav(bytes)}finally{bytes.fill(0)}
                val buffer=ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val floats=FloatArray(buffer.remaining()){buffer.get()/32768f}
                pcm.fill(0)
                try{WhisperEngine.transcribe(model.absolutePath,floats,english)}finally{floats.fill(0f)}
            }
            if(id==revision){text=result.getOrNull(1).orEmpty().take(10000);status=(if(english)"Traducción directa al inglés · idioma detectado: " else "Idioma acústico detectado: ")+result.getOrNull(0).orEmpty()}
            }finally{LiveStore.endImport()}
        }
    }
    private fun runTask(action:suspend ()->Unit){
        busy=true;text="";status="Procesando localmente…"
        work=lifecycleScope.launch{
            try{action()}catch(e:CancellationException){throw e}
            catch(e:Exception){status="Archivo o modelo no compatible. Comprueba SHA-256, formato, RAM y versión."}
            catch(e:LinkageError){status="Biblioteca Whisper no disponible."}
            finally{busy=false}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ready=model.exists()
        setContent{InterpreterTheme {
            val live by LiveStore.state.collectAsState()
            val voip by VoipServiceStore.state.collectAsState()
            var approved by remember{mutableStateOf(false)}
            var english by remember{mutableStateOf(false)}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Whisper multilingüe",style=MaterialTheme.typography.headlineMedium)
                Text("Laboratorio local: detecta idioma acústico y transcribe WAV PCM16 autorizado de hasta 20 s; no captura llamadas.")
                if(!WhisperEngine.included)Text("Compilación básica: usa -PenableWhisper=true para incluir el motor experimental.")
                else{
                    Text(if(ready)"Modelo importado" else "Importa ggml-tiny.bin o ggml-base.bin multilingüe (no .en).")
                    if(!ready){
                        OutlinedTextField(hash,{hash=it.take(64)},label={Text("SHA-256 verificado")},singleLine=true)
                        Button(onClick={modelPicker.launch(arrayOf("application/octet-stream","*/*"))},enabled=!busy&&hash.length==64){Text(stringResource(R.string.ui_import_model))}
                    }else{
                        OutlinedButton(onClick={if(LiveStore.beginImport()){try{ready=!model.delete();text="";status=if(ready)"No se pudo borrar." else "Modelo retirado."}finally{LiveStore.endImport()}}},enabled=!busy){Text(stringResource(R.string.ui_remove_model))}
                        Row{Checkbox(approved,{approved=it});Text("Tengo autorización para procesar este audio.")}
                        Row{Checkbox(english,{english=it;approved=false});Text("Traducir directamente al inglés, sin otro modelo MT")}
                        Button(onClick={consent=approved;pendingEnglish=english;approved=false;audioPicker.launch(arrayOf("audio/wav","audio/x-wav","audio/*"))},
                            enabled=approved&&!busy&&voip.session==null&&live.session==null&&!live.importing){Text(if(english)"Traducir archivo al inglés" else "Transcribir archivo local")}
                    }
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(status)
                if(text.isNotBlank())Text(text)
                OutlinedButton(onClick={text="";finish()},enabled=!busy){Text(stringResource(R.string.ui_back))}
            }
        }}
    }
    override fun onStop(){revision++;text="";work?.cancel();super.onStop()}
    override fun onDestroy(){work?.cancel();consent=false;super.onDestroy()}
}
