package com.callinterpreter.core
import kotlin.test.*
class NativeCaptionPolicyTest {
    private val pkg=NativeCaptionPolicy.PACKAGE
    @Test fun gate(){
        val id=pkg+":id/live_caption_text"
        assertTrue(NativeCaptionPolicy.candidate(pkg,id,true,true,false,false,false))
        assertFalse(NativeCaptionPolicy.candidate("com.android.systemui",id,true,true,false,false,false))
        assertFalse(NativeCaptionPolicy.candidate(pkg,pkg+":id/notification_text",true,true,false,false,false))
        assertFalse(NativeCaptionPolicy.candidate(pkg,null,true,true,false,false,false))
        assertFalse(NativeCaptionPolicy.candidate(pkg,id,true,true,true,false,false))
        assertFalse(NativeCaptionPolicy.candidate(pkg,id,true,true,false,true,false))
        assertFalse(NativeCaptionPolicy.candidate(pkg,id,true,true,false,false,true))
        assertFalse(NativeCaptionPolicy.candidate(pkg,id,true,false,false,false,false))
    }
    @Test fun boundedText(){
        assertNull(NativeCaptionPolicy.clean(" "))
        assertNull(NativeCaptionPolicy.clean("a".repeat(1001)))
        assertNull(NativeCaptionPolicy.clean("a\u0000b"))
        assertEquals("hello",NativeCaptionPolicy.clean(" hello "))
    }
}
