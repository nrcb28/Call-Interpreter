package com.callinterpreter.core
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.*
class SpeechFramesTest {
    private fun wav(rate:Int=16000,samples:Int=320):ByteArray {
        val b=ByteBuffer.allocate(44+samples*2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36+samples*2).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(samples*2)
        repeat(samples){b.putShort(1000)}
        return b.array()
    }
    @Test fun resamplingAndPadding(){
        assertEquals(640,SpeechFrames.fromWav(wav()).size)
        assertEquals(640,SpeechFrames.fromWav(wav(32000,640)).size)
        assertEquals(1280,SpeechFrames.fromWav(wav(16000,321)).size)
    }
    @Test fun rejectsMalformed(){
        assertFails{SpeechFrames.fromWav(ByteArray(44))}
        val bad=wav();bad[20]=3;assertFails{SpeechFrames.fromWav(bad)}
    }
    @Test fun clearsQueue(){
        val q=SpeechBuffer();q.replace(ByteArray(1280){42})
        assertEquals(42.toByte(),q.next()!![0]);q.clear();assertNull(q.next())
    }
    @Test fun disclosure(){
        assertTrue(SpokenReply.disclosedText(SpokenDraft("s",1,"es","Hola"))!!.startsWith("Mensaje de voz sintetizada"))
        assertNull(SpokenReply.disclosedText(SpokenDraft("s",1,"fr","Bonjour")))
    }
}
