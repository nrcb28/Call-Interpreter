package com.callinterpreter

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Explicitly saved text only. One snapshot, no automatic history, no backup. */
internal class EncryptedHistory(private val context:Context) {
    companion object{
        private const val ALIAS="ci-history-v1"
        private const val MAX=256*1024
        private val AAD="CallInterpreter/history/v1".toByteArray(Charsets.UTF_8)
    }
    private val file=AtomicFile(File(context.noBackupFilesDir,"history-v1.bin"))
    private fun store()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    fun exists()=file.baseFile.exists()
    private fun key(create:Boolean):SecretKey {
        val ks=store()
        (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        check(create && !exists())
        check((context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure)
        val spec=KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(true)
        if(Build.VERSION.SDK_INT>=30)spec.setUserAuthenticationParameters(30,KeyProperties.AUTH_DEVICE_CREDENTIAL)
        else { @Suppress("DEPRECATION") spec.setUserAuthenticationValidityDurationSeconds(30) }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run{init(spec.build());generateKey()}
    }
    @Synchronized fun save(text:String) {
        val plain=text.toByteArray(Charsets.UTF_8)
        try{
            require(plain.isNotEmpty() && plain.size<=MAX)
            val c=Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE,key(true));c.updateAAD(AAD)
            require(c.iv.size==12)
            val bytes=byteArrayOf(1)+c.iv+c.doFinal(plain)
            val stream=file.startWrite()
            try {stream.write(bytes);file.finishWrite(stream)}
            catch(e:Exception){file.failWrite(stream);throw e}
        }finally{plain.fill(0)}
    }
    @Synchronized fun read():String{
        val blob=file.openRead().use{stream->
            val result=stream.readNBytesCompat(MAX+30)
            require(result.size in 30..MAX+29 && stream.read()==-1)
            result
        }
        require(blob[0]==1.toByte())
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,blob.copyOfRange(1,13)))
        c.updateAAD(AAD)
        val plain=c.doFinal(blob,13,blob.size-13)
        return try{plain.toString(Charsets.UTF_8)}finally{plain.fill(0);blob.fill(0)}
    }
    @Synchronized fun delete(){store().deleteEntry(ALIAS);file.delete()}
    private fun java.io.InputStream.readNBytesCompat(max:Int):ByteArray {
        val out=java.io.ByteArrayOutputStream()
        val buffer=ByteArray(8192)
        while(out.size()<max){
            val n=read(buffer,0,minOf(buffer.size,max-out.size()))
            if(n<0)break
            if(n==0)break
            out.write(buffer,0,n)
        }
        return out.toByteArray()
    }
}
