package com.callinterpreter

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

internal class PocketModels(private val context:Context){
    companion object{
        val names=setOf("lm_flow.int8.onnx","lm_main.int8.onnx","encoder.onnx","decoder.int8.onnx",
            "text_conditioner.onnx","vocab.json","token_scores.json")
        const val LIMIT=400L*1024*1024
    }
    val directory=File(context.noBackupFilesDir,"pocket-model-v1")
    fun ready()=directory.isDirectory&&names.all{File(directory,it).let{f->f.isFile&&f.length()>0}}
    suspend fun install(uri:Uri,expected:String)=withContext(Dispatchers.IO){
        require(expected.matches(Regex("[a-fA-F0-9]{64}")));check(!directory.exists())
        val root=context.noBackupFilesDir;check(root.usableSpace>LIMIT*2)
        val stage=File(root,"pocket-stage-"+UUID.randomUUID());check(stage.mkdir())
        try{
            val zipFile=File(stage,"archive.zip")
            val digest=MessageDigest.getInstance("SHA-256")
            val buffer=ByteArray(32768);var compressed=0L
            context.contentResolver.openInputStream(uri)!!.use{input->
                zipFile.outputStream().use{output->
                    while(true){
                        ensureActive();val n=input.read(buffer);if(n<0)break
                        compressed+=n;check(compressed<=LIMIT)
                        digest.update(buffer,0,n);output.write(buffer,0,n)
                    }
                }
            }
            check(digest.digest().joinToString(""){"%02x".format(it)}.equals(expected,true))
            val payload=File(stage,"payload");check(payload.mkdir())
            val seen=HashSet<String>();var expanded=0L
            ZipInputStream(zipFile.inputStream().buffered()).use{zip->
                while(true){
                    ensureActive();val entry=zip.nextEntry?:break
                    check(!entry.isDirectory&&entry.name in names&&seen.add(entry.name))
                    val target=File(payload,entry.name)
                    target.outputStream().use{out->
                        while(true){
                            ensureActive();val n=zip.read(buffer);if(n<0)break
                            expanded+=n;check(expanded<=LIMIT);out.write(buffer,0,n)
                        }
                    }
                    check(target.length()>0);zip.closeEntry()
                }
            }
            check(seen==names);ensureActive();check(payload.renameTo(directory))
        }finally{stage.deleteRecursively()}
    }
    fun delete(){check(directory.deleteRecursively())}
}
