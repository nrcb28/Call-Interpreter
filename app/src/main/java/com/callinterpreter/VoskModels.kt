package com.callinterpreter

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import org.vosk.Model

/** Experimental imports: a user must verify the archive hash and origin independently.
 * No executable downloads, no automatic model activation, no writing outside app-private storage.
 */
class VoskModels(private val context:Context) {
    companion object {
        val catalog=mapOf("en" to "vosk-model-small-en-us-0.15","es" to "vosk-model-small-es-0.42")
        const val MAX_ARCHIVE=150L*1024*1024
        const val MAX_EXPANDED=500L*1024*1024
    }
    private val root=File(context.noBackupFilesDir,"vosk-models")
    fun location(tag:String):File=File(root,requireNotNull(catalog[tag]))
    fun ready(tag:String):Boolean {
        if(tag !in catalog)return false
        val model=location(tag)
        return model.isDirectory && File(model,"am/final.mdl").isFile &&
            File(model,"conf/model.conf").isFile && File(model,"graph").isDirectory
    }
    suspend fun install(tag:String,uri:Uri,expectedSha:String)=withContext(Dispatchers.IO) {
        require(expectedSha.matches(Regex("[a-fA-F0-9]{64}")))
        val target=location(tag)
        check(!target.exists()){"Retira el modelo anterior primero"}
        check(root.mkdirs() || root.isDirectory)
        check(root.usableSpace>MAX_EXPANDED+MAX_ARCHIVE)
        val stage=File(root,".stage-"+UUID.randomUUID())
        check(stage.mkdir())
        try {
            val archive=File(stage,"archive.zip")
            val digest=MessageDigest.getInstance("SHA-256")
            val buffer=ByteArray(32*1024)
            var compressed=0L
            context.contentResolver.openInputStream(uri)!!.use { input ->
                archive.outputStream().use { out ->
                    while(true){
                        ensureActive()
                        val n=input.read(buffer);if(n<0)break
                        compressed+=n;check(compressed<=MAX_ARCHIVE)
                        digest.update(buffer,0,n);out.write(buffer,0,n)
                    }
                }
            }
            val actual=digest.digest().joinToString(""){"%02x".format(it)}
            check(actual.equals(expectedSha,true)){"Hash incorrecto"}
            val extracted=File(stage,"payload");check(extracted.mkdir())
            var expanded=0L;var count=0
            val prefix=requireNotNull(catalog[tag])+"/"
            val seen=HashSet<String>()
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while(true){
                    ensureActive()
                    val entry=zip.nextEntry ?: break
                    check(++count<=15000)
                    val name=entry.name
                    check(!name.contains('\\') && name.startsWith(prefix))
                    val relative=name.removePrefix(prefix).trimEnd('/')
                    if(relative.isEmpty()){check(entry.isDirectory);zip.closeEntry();continue}
                    check(relative.split('/').none{it.isBlank()||it=="."||it==".."})
                    check(seen.add(relative))
                    val dest=File(extracted,relative)
                    check(dest.canonicalPath.startsWith(extracted.canonicalPath+File.separator))
                    if(entry.isDirectory){check(dest.mkdirs()||dest.isDirectory)}
                    else {
                        check(dest.parentFile!!.mkdirs()||dest.parentFile!!.isDirectory)
                        check(!dest.exists())
                        dest.outputStream().use { out ->
                            while(true){
                                ensureActive()
                                val n=zip.read(buffer);if(n<0)break
                                expanded+=n;check(expanded<=MAX_EXPANDED)
                                out.write(buffer,0,n)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            check(File(extracted,"am/final.mdl").isFile && File(extracted,"conf/model.conf").isFile && File(extracted,"graph").isDirectory)
            // Validate that native runtime can open the model before moving it into the active directory.
            Model(extracted.absolutePath).use { }
            ensureActive()
            check(extracted.renameTo(target))
        } finally {stage.deleteRecursively()}
    }
    suspend fun remove(tag:String)=withContext(Dispatchers.IO){check(location(tag).deleteRecursively())}
}
