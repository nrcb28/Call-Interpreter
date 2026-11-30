package com.callinterpreter

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import com.callinterpreter.core.*
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal class DocumentExportState : ViewModel() {
    // Retain the confirmed export while the picker is open across configuration changes.
    var pendingText: String? = null
    override fun onCleared() {
        pendingText = null
    }
}

class LocalDocumentActivity:ComponentActivity(){
    private companion object {
        const val PENDING_IMPORT_KIND = "pendingImportKind"
    }

    private var lines by mutableStateOf<List<DocumentLine>>(emptyList())
    private var result by mutableStateOf("")
    private var status by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var documentProgress by mutableIntStateOf(0)
    private var work:Job?=null
    private var epoch=0L
    private var pendingKind:LocalDocumentKind?=null
    private val exportState: DocumentExportState by viewModels()
    private val picker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val kind=pendingKind;pendingKind=null
        if (uri == null) return@registerForActivityResult
        if (kind == null) {
            status = "Se perdió la selección de formato. Vuelve a abrir el archivo."
        } else {
            val id=++epoch;busy=true
            work=lifecycleScope.launch{
                try{
                    val parsed=withContext(Dispatchers.IO){
                        val bytes=contentResolver.openInputStream(uri)!!.use{stream->
                            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096)
                            while(true){ensureActive();val n=stream.read(buffer);if(n<0)break;if(n==0)continue;require(out.size()+n<=LocalTextDocument.MAX_BYTES);out.write(buffer,0,n)}
                            out.toByteArray()
                        }
                        try{
                            val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                            LocalTextDocument.parse(decoder.decode(ByteBuffer.wrap(bytes)).toString(),kind)
                        }finally{bytes.fill(0)}
                    }
                    if(id==epoch){lines=parsed;result="";status="Archivo leído: "+parsed.count{it.translate}+" líneas traducibles."}
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(id==epoch)status="Archivo no compatible: UTF-8, TXT/SRT simple y límites de tamaño."}
                finally{if(id==epoch)busy=false}
            }
        }
    }
    private val exporter=registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){uri->
        val output = exportState.pendingText
        exportState.pendingText = null
        if (uri == null) return@registerForActivityResult
        if (output == null) {
            status = "La traducción ya no está disponible. El archivo seleccionado puede haber quedado vacío. Vuelve a traducir para exportarla."
        } else {
            val id=++epoch;busy=true
            work=lifecycleScope.launch{
                try{
                    withContext(Dispatchers.IO){contentResolver.openOutputStream(uri,"wt")!!.use{it.write(output.toByteArray(Charsets.UTF_8))}}
                    if(id==epoch)status="Copia exportada al destino elegido. Su protección depende del proveedor de archivos."
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(id==epoch)status="No se pudo completar la escritura; comprueba el archivo de destino."}
                finally{if(id==epoch)busy=false}
            }
        }
    }
    private fun clear(){epoch++;work?.cancel();work=null;lines=emptyList();result="";status="";busy=false;documentProgress=0}
    private fun translate(from:String,to:String){
        if(busy||lines.isEmpty()||from==to)return
        if (!LiveStore.beginImport()) {
            status = "Espera a que termine la sesión de audio o la preparación de modelos antes de traducir."
            return
        }
        val id=++epoch;val snapshot=lines
        busy=true;result="";documentProgress=0;status="Traduciendo localmente…"
        work=lifecycleScope.launch{
            try{
                val engine=LocalTranslation()
                val output=ArrayList<String>();var skipped=0;var exactCount=0
                val prepared=try{withTimeoutOrNull(4000){engine.ready(from)&&engine.ready(to)}==true}catch(e:CancellationException){throw e}catch(e:Exception){false}
                for((index,line) in snapshot.withIndex()){
                    ensureActive()
                    if(!line.translate){output.add(line.text);continue}
                    val exact=OfflinePhrases.exact(line.text,from,to)
                    val translated=if(exact!=null){exactCount++;exact}
                    else if(prepared)try{withTimeoutOrNull(4000){engine.translate(line.text,from,to)}}catch(e:CancellationException){throw e}catch(e:Exception){null}
                    else null
                    if(translated==null||!LocalTextDocument.validReplacement(translated)){output.add(line.text);skipped++}
                    else output.add(translated)
                    documentProgress=(index+1)*100/snapshot.size
                }
                if(id==epoch){
                    result=output.joinToString("\n")
                    status="Terminado: "+exactCount+" coincidencias del repertorio; "+skipped+" líneas conservadas sin traducir. Revisa antes de exportar."
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(id==epoch)status="No se pudo completar la traducción."}
            finally{LiveStore.endImport();if(id==epoch)busy=false}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        pendingKind = savedInstanceState?.getString(PENDING_IMPORT_KIND)?.let { saved ->
            LocalDocumentKind.entries.firstOrNull { it.name == saved }
        }
        setContent{InterpreterTheme {
            var source by rememberSaveable { mutableStateOf("en") }
            var target by rememberSaveable { mutableStateOf("es") }
            var kind by rememberSaveable { mutableStateOf(LocalDocumentKind.TXT) }
            var confirm by remember{mutableStateOf(false)}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Traductor local de archivos",style=MaterialTheme.typography.headlineMedium)
                Text("TXT y SRT sin etiquetas: máximo 64 KiB, 500 líneas. Usa archivos locales del dispositivo, no proveedores de nube. Sin guardar automáticamente; conserva líneas sin traducción.")
                if(!busy){
                    LocalDocumentKind.entries.forEach{item->Row{RadioButton(kind==item,{kind=item;clear()});Text(item.name,modifier=Modifier.padding(top=10.dp))}}
                    Button(onClick={pendingKind=kind;picker.launch(arrayOf("text/*","application/octet-stream"))}){Text("Abrir archivo")}
                    LanguagePicker("Origen",source,{source=it;result="";confirm=false})
                    LanguagePicker("Destino",target,{target=it;result="";confirm=false})
                }
                if (source == target) Text("Elige un idioma de destino distinto del original.")
                if(lines.isNotEmpty())Button(onClick={confirm=false;translate(source,target)},enabled=!busy&&source!=target){Text("Traducir sin Internet")}
                if(busy)LinearProgressIndicator(progress={documentProgress/100f},modifier=Modifier.fillMaxWidth())
                Text(status)
                if(result.isNotEmpty()){
                    Text(result.take(6000))
                    if(result.length>6000)Text("Vista previa parcial; la exportación incluye todas las líneas.")
                    Text("La exportación es texto sin cifrar. Elige almacenamiento local solo si tienes autorización.")
                    Row{Checkbox(confirm,{confirm=it},enabled=!busy);Text("Autorizo guardar esta copia.",modifier=Modifier.padding(top=10.dp))}
                    OutlinedButton(onClick={exportState.pendingText=result;confirm=false;exporter.launch(if(kind==LocalDocumentKind.SRT)"translated.srt" else "translated.txt")},enabled=confirm&&!busy){Text("Exportar copia")}
                }
                OutlinedButton(onClick={confirm=false;exportState.pendingText=null;clear()}){Text("Cancelar y borrar")}
                OutlinedButton(onClick={finish()}){Text("Volver")}
            }
        }}
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PENDING_IMPORT_KIND, pendingKind?.name)
    }

    override fun onStop(){clear();super.onStop()}
}
