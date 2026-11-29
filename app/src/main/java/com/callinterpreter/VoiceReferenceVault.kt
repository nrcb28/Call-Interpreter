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

/** Own-voice reference PCM only; no export, no plaintext recording file, no backup. */
internal class VoiceReferenceVault(private val context:Context) {
    companion object{
        private const val ALIAS="ci-own-voice-v1"
        const val SAMPLES=16000*8
        private val AAD="CallInterpreter/own-voice/pocket/en/v1".toByteArray()
    }
    private val file=AtomicFile(File(context.noBackupFilesDir,"own-voice-pocket.bin"))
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
    @Synchronized fun save(pcm:ByteArray){
        require(pcm.size==SAMPLES*2);check(!exists())
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key(true));c.updateAAD(AAD);require(c.iv.size==12)
        val encrypted=byteArrayOf(1)+c.iv+c.doFinal(pcm)
        val out=file.startWrite()
        try{out.write(encrypted);file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
        finally{encrypted.fill(0)}
    }
    @Synchronized fun read():ByteArray {
        val blob=file.openRead().use{
            val bytes=ByteArray(SAMPLES*2+29)
            var offset=0
            while(offset<bytes.size){val n=it.read(bytes,offset,bytes.size-offset);check(n>0);offset+=n}
            check(it.read()==-1);bytes
        }
        try{
            require(blob[0]==1.toByte())
            val c=Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,blob.copyOfRange(1,13)))
            c.updateAAD(AAD)
            return c.doFinal(blob,13,blob.size-13).also{require(it.size==SAMPLES*2)}
        }finally{blob.fill(0)}
    }
    @Synchronized fun delete(){store().deleteEntry(ALIAS);file.delete()}
}
