package com.callinterpreter

import android.content.*
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.callinterpreter.core.*
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Bundled exact phrases and user-imported, RAM-only TSV entries. No model or network required. */
class PhrasebookActivity:ComponentActivity(){
    private var custom by mutableStateOf<List<OfflinePhrase>>(emptyList())
    private var status by mutableStateOf("")
    private var hash by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var work:Job?=null
    private var generation=0L
    private var pendingHash:String?=null
    private val picker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val expected=pendingHash;pendingHash=null
        if(uri!=null&&!busy&&expected!=null){
            hash="";val id=++generation;busy=true
            work=lifecycleScope.launch{
                try{
                    val loaded=withContext(Dispatchers.IO){
                        require(expected.matches(Regex("[a-fA-F0-9]{64}")))
                        val bytes=contentResolver.openInputStream(uri)!!.use{stream->
                            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096)
                            while(true){ensureActive();val n=stream.read(buffer);if(n<0)break;if(n==0)continue;require(out.size()+n<=65536);out.write(buffer,0,n)}
                            out.toByteArray()
                        }
                        try{
                            val actual=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
                            require(actual.equals(expected,true))
                            val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                            OfflinePhrases.parseTsv(decoder.decode(ByteBuffer.wrap(bytes)).toString())
                        }finally{bytes.fill(0)}
                    }
                    if(id==generation){custom=loaded;status="Paquete temporal importado: "+loaded.size+" frases. Traducciones aportadas por el usuario, no verificadas lingüísticamente."}
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(id==generation)status="Archivo rechazado: revisa SHA-256, UTF-8, idiomas y formato TSV."}
                finally{if(id==generation)busy=false}
            }
        }
    }
    private fun copy(value:String){
        val clip=ClipData.newPlainText("Call Interpreter",value)
        clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{InterpreterTheme {
            var source by remember{mutableStateOf("es")}
            var target by remember{mutableStateOf("en")}
            var query by remember{mutableStateOf("")}
            var category by remember{mutableStateOf("all")}
            var onlyCustom by remember{mutableStateOf(false)}
            val entries=OfflinePhrases.search(query,source,target,custom).filter{(category=="all"||it.category==category)&&(!onlyCustom||it.imported)}
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Frases sin Internet",style=MaterialTheme.typography.headlineMedium)
                Text("33 frases incluidas en seis idiomas. Busca o selecciona frases completas; no traduce texto libre.")
                LanguagePicker("Origen",source,{source=it})
                LanguagePicker("Destino",target,{target=it})
                OutlinedTextField(query,{query=it.take(240)},label={Text("Buscar frase")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Row{OutlinedButton(onClick={val old=source;source=target;target=old}){Text("Intercambiar")};TextButton(onClick={query=""}){Text("Limpiar búsqueda")}}
                var expanded by remember{mutableStateOf(false)}
                Box{
                    OutlinedButton(onClick={expanded=true}){Text("Categoría: "+category)}
                    DropdownMenu(expanded,{expanded=false}){
                        listOf("all","greeting","clarification","travel","money","schedule","security","help","custom").forEach{item->DropdownMenuItem(text={Text(item)},onClick={category=item;expanded=false})}
                    }
                }
                var importing by remember{mutableStateOf(false)}
                TextButton(onClick={importing=!importing}){Text("Importar paquete TSV temporal")}
                if(importing){
                    Text("Formato: idioma origen, tabulador, destino, tabulador, frase, tabulador, traducción. Hasta 250 filas y 64 KiB.")
                    OutlinedTextField(hash,{hash=it.take(64)},label={Text("SHA-256 verificado")},singleLine=true)
                    Row{Button(onClick={pendingHash=hash;picker.launch(arrayOf("text/*","application/octet-stream"))},enabled=!busy&&hash.length==64){Text("Importar")};TextButton(onClick={generation++;work?.cancel();busy=false;custom=emptyList();status="Paquete retirado.";onlyCustom=false}){Text("Retirar")}}
                    Row{Checkbox(onlyCustom,{onlyCustom=it});Text("Solo importadas")}
                }
                if(status.isNotBlank())Text(status)
                Text(entries.size.toString()+" coincidencias")
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    items(entries,key={it.id}){entry->Card(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(12.dp)){
                            Text(entry.texts.getValue(source));Text(entry.texts.getValue(target),style=MaterialTheme.typography.titleLarge)
                            if(entry.imported)Text("Aportada por el usuario",style=MaterialTheme.typography.labelSmall)
                            TextButton(onClick={copy(entry.texts.getValue(target))}){Text("Copiar traducción")}
                        }
                    }}
                }
                OutlinedButton(onClick={finish()}){Text("Volver")}
            }
        }}
    }
    override fun onStop(){generation++;work?.cancel();busy=false;custom=emptyList();hash="";status="";super.onStop()}
    override fun onDestroy(){pendingHash=null;super.onDestroy()}
}
