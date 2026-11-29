package com.callinterpreter.core
import kotlin.test.*
class MediaContractsTest {
    @Test fun boundedQueue(){
        val q=BoundedPcmQueue(2)
        fun frame(id:Long)=PcmFrame(Speaker.REMOTE,id,id*20,ByteArray(640))
        assertFalse(q.offer(frame(0)).dropped)
        assertFalse(q.offer(frame(1)).dropped)
        assertTrue(q.offer(frame(2)).dropped)
        assertEquals(1L,q.poll()?.sequence)
        q.clear();assertNull(q.poll())
    }
    @Test fun stableLanguage(){
        val s=LanguageStabilizer("es")
        assertFalse(s.observe("en",.9f))
        assertFalse(s.observe("fr",.9f))
        assertTrue(s.observe("fr",.9f))
        assertEquals("fr",s.current);assertEquals(1L,s.epoch)
    }
}
