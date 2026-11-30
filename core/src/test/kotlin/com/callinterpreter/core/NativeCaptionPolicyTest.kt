package com.callinterpreter.core
import kotlin.test.*
class NativeCaptionPolicyTest {
    private val pkg=NativeCaptionPolicy.PACKAGE
    @Test fun gate(){
        val id=pkg+":id/live_caption_text"
        assertEquals(NativeCaptionCandidate(10, id), NativeCaptionPolicy.candidate(pkg,id,10,10,true,true,false,false,false))
        assertNull(NativeCaptionPolicy.candidate("com.android.systemui",id,10,10,true,true,false,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,pkg+":id/notification_text",10,10,true,true,false,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,null,10,10,true,true,false,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,10,10,true,true,true,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,10,10,true,true,false,true,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,10,10,true,true,false,false,true))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,10,10,true,false,false,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,10,10,false,true,false,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,10,11,true,true,false,false,false))
        assertNull(NativeCaptionPolicy.candidate(pkg,id,-1,-1,true,true,false,false,false))
    }
    @Test fun boundedText(){
        assertNull(NativeCaptionPolicy.clean(" "))
        assertNull(NativeCaptionPolicy.clean("a".repeat(1001)))
        assertNull(NativeCaptionPolicy.clean("a\u0000b"))
        assertEquals("hello",NativeCaptionPolicy.clean(" hello "))
    }
}
