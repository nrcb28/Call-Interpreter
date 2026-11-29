package com.callinterpreter.core
import kotlin.test.*
class LocalTextDocumentTest{
    @Test fun timingPreserved(){
        val lines=LocalTextDocument.parse("1\r\n00:00:01,000 --> 00:00:02,000\r\nHello.\r\n",LocalDocumentKind.SRT)
        assertEquals(listOf(false,false,true,false),lines.map{it.translate})
        assertEquals("00:00:01,000 --> 00:00:02,000",lines[1].text)
    }
    @Test fun rejectMalformed(){
        assertFails{LocalTextDocument.parse("1\nHello.",LocalDocumentKind.SRT)}
        assertFails{LocalTextDocument.parse("1\n00:00:01,000 --> 00:00:02,000\n<i>Hi</i>",LocalDocumentKind.SRT)}
        assertFails{LocalTextDocument.parse("x".repeat(2001),LocalDocumentKind.TXT)}
        assertFalse(LocalTextDocument.validReplacement("Hola\nAdiós"))
        assertTrue(LocalTextDocument.validReplacement("Hola."))
    }
}
