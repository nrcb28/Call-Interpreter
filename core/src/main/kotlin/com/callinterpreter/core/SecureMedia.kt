package com.callinterpreter.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private fun ByteArray.hex()=joinToString(""){"%02x".format(it)}
private fun derive(secret:ByteArray,label:String):ByteArray {
    val mac=Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(secret,"HmacSHA256"))
    return mac.doFinal(label.toByteArray(Charsets.UTF_8))
}
/** A single-use high-entropy invitation. Treat all returned values as secrets. */
class RoomInvite private constructor(secret:ByteArray):AutoCloseable {
    private val secretBytes=secret.copyOf()
    private val auth=derive(secretBytes,"call-interpreter/relay/v1")
    private val media=derive(secretBytes,"call-interpreter/media/v1")
    val roomId:String=MessageDigest.getInstance("SHA-256").digest(auth).hex()
    val code:String get(){check(!closed);return Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytes)}
    val authorization:String get(){check(!closed);return "Bearer "+auth.hex()}
    private var closed=false
    fun codec():SecureMedia {check(!closed);return SecureMedia(media,roomId)}
    override fun close(){closed=true;secretBytes.fill(0);auth.fill(0);media.fill(0)}
    companion object {
        fun create():RoomInvite {
            val secret=ByteArray(32).also{SecureRandom().nextBytes(it)}
            return try {RoomInvite(secret)} finally {secret.fill(0)}
        }
        fun parse(code:String):RoomInvite {
            require(code.matches(Regex("[A-Za-z0-9_-]{43}")))
            val bytes=Base64.getUrlDecoder().decode(code)
            return try {
                require(bytes.size==32 && Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)==code)
                RoomInvite(bytes)
            } finally {bytes.fill(0)}
        }
    }
}
data class OpenFrame(val pcm:ByteArray,val gap:Long)
/** Experimental protocol; keys/prefixes scoped to one call and two endpoints. */
class SecureMedia internal constructor(key:ByteArray,roomId:String):AutoCloseable {
    companion object {const val PCM_BYTES=640;const val PACKET_BYTES=668}
    private val keyBytes=key.copyOf()
    private val aad=("call-interpreter/pcm/v1:"+roomId).toByteArray(Charsets.UTF_8)
    private val prefix=ByteArray(8).also{SecureRandom().nextBytes(it)}
    private var sendSeq=0L
    private var peerPrefix:ByteArray?=null
    private var receiveSeq=-1L
    private var closed=false
    @Synchronized fun seal(pcm:ByteArray):ByteArray {
        check(!closed);require(pcm.size==PCM_BYTES);check(sendSeq<=0xffffffffL)
        val nonce=ByteBuffer.allocate(12).put(prefix).putInt(sendSeq++.toInt()).array()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,SecretKeySpec(keyBytes,"AES"),GCMParameterSpec(128,nonce))
        cipher.updateAAD(aad)
        return nonce+cipher.doFinal(pcm)
    }
    @Synchronized fun open(packet:ByteArray):OpenFrame {
        check(!closed);require(packet.size==PACKET_BYTES)
        val nonce=packet.copyOfRange(0,12)
        val sender=nonce.copyOfRange(0,8)
        require(!sender.contentEquals(prefix))
        require(peerPrefix==null || sender.contentEquals(peerPrefix!!))
        val seq=ByteBuffer.wrap(nonce,8,4).int.toLong() and 0xffffffffL
        require(seq>receiveSeq)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(keyBytes,"AES"),GCMParameterSpec(128,nonce))
        cipher.updateAAD(aad)
        val pcm=cipher.doFinal(packet,12,packet.size-12)
        val gap=seq-receiveSeq-1
        peerPrefix=sender;receiveSeq=seq
        return OpenFrame(pcm,gap)
    }
    @Synchronized override fun close(){closed=true;keyBytes.fill(0);prefix.fill(0);peerPrefix?.fill(0)}
}
