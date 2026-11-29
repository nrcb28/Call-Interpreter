package com.callinterpreter

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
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
import kotlinx.coroutines.*

/** Only a deliberate, short-lived RAM handoff; no transcript in an Intent. */
object HistoryHandoff {
    private var pending:String?=null
    fun offer(text:String){pending=text.take(60_000)}
    fun take():String?=pending.also{pending=null}
    fun clear(){pending=null}
}
class HistoryActivity:ComponentActivity(){
    private val vault by lazy{EncryptedHistory(this)}
    private var source by mutableStateOf<String?>(null)
    private var content by mutableStateOf("")
    private var status by mutableStateOf("")
    private var exists by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var action:String?=null
    private var operation:Job?=null
    private var epoch=0L
    private val auth=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val op=action;action=null
        if(result.resultCode==Activity.RESULT_OK && op!=null)runOperation(op)
        else status="Autorización cancelada."
    }
    @Suppress("DEPRECATION")
    private fun authorize(op:String){
        if(busy||action!=null)return
        val guard=getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if(!guard.isDeviceSecure){status="Configura un bloqueo seguro de pantalla.";return}
        val intent=guard.createConfirmDeviceCredentialIntent("Call Interpreter","Autoriza el acceso al historial local.")
        if(intent==null){status="Autenticación no disponible.";return}
        action=op;auth.launch(intent)
    }
    private fun runOperation(op:String){
        val id=++epoch
        busy=true
        operation=lifecycleScope.launch{
            try{
                val result=withContext(Dispatchers.IO){
                    when(op){
                        "save"->{vault.save(requireNotNull(source));""}
                        "read"->vault.read()
                        "delete"->{vault.delete();""}
                        else->error("Unknown action")
                    }
                }
                if(id!=epoch)return@launch
                content=result;exists=vault.exists()
                if(op=="save"){source=null;status="Copia cifrada guardada."}
                else status=if(op=="delete")"Copia y clave retiradas." else "Copia desbloqueada temporalmente."
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(id==epoch)status="No se pudo acceder: revisa bloqueo, clave y almacenamiento."}
            finally{if(id==epoch)busy=false}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        source=HistoryHandoff.take();exists=vault.exists()
        setContent{InterpreterTheme {
            var consent by remember{mutableStateOf(false)}
            var deleteConfirm by remember{mutableStateOf(false)}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(stringResource(R.string.ui_encrypted_history),style=MaterialTheme.typography.headlineMedium)
                Text("Desactivado por defecto. Solo una copia de texto local por petición, protegida con clave Android Keystore y bloqueo de pantalla. No se guarda audio.")
                if(source!=null){
                    Text("Guardar reemplaza la copia anterior. Confirma la autorización de las personas implicadas y revisa lo que vas a conservar.")
                    Text(source.orEmpty())
                    Row{Checkbox(consent,{consent=it});Text("Autorizo conservar este texto localmente.",modifier=Modifier.padding(top=10.dp))}
                    Button(onClick={authorize("save");consent=false},enabled=consent&&!busy){Text(stringResource(R.string.ui_save_history))}
                }
                Text(if(exists)"Hay una copia local." else "No hay copia local.")
                OutlinedButton(onClick={authorize("read")},enabled=exists&&!busy){Text(stringResource(R.string.ui_unlock_history))}
                OutlinedButton(onClick={deleteConfirm=true},enabled=exists&&!busy){Text("Eliminar copia")}
                if(content.isNotEmpty()){Text(content);OutlinedButton(onClick={content=""}){Text(stringResource(R.string.ui_hide))}}
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(status)
                OutlinedButton(onClick={finish()}){Text(stringResource(R.string.ui_back))}
            }
            if(deleteConfirm)AlertDialog(onDismissRequest={deleteConfirm=false},title={Text(stringResource(R.string.ui_delete_history))},
                text={Text("Se retira la clave y la copia local. No afecta al contenido ya compartido.")},
                confirmButton={TextButton(onClick={deleteConfirm=false;authorize("delete")}){Text(stringResource(R.string.ui_delete))}},
                dismissButton={TextButton(onClick={deleteConfirm=false}){Text(stringResource(R.string.ui_cancel))}})
        }}
    }
    override fun onStop(){content="";if(action==null){epoch++;operation?.cancel();busy=false;source=null};super.onStop()}
    override fun onDestroy(){source=null;content="";HistoryHandoff.clear();super.onDestroy()}
}
