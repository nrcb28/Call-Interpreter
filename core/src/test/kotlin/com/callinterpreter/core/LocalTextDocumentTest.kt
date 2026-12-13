package com.callinterpreter.core
import kotlin.test.*
class LocalTextDocumentTest{
    @Test fun timingPreserved(){
        val lines=LocalTextDocument.parse("1\r\n00:00:01,000 --> 00:00:02,000\r\nHello.\r\n",LocalDocumentKind.SRT)
        assertEquals(listOf(false,false,true,false),lines.map{it.translate})
        assertEquals("00:00:01,000 --> 00:00:02,000",lines[1].text)
    }
    @Test fun rejectInvalidIntervals() {
        for (end in listOf("00:00:00,999", "00:00:01,000", "00:60:00,000", "00:00:60,000")) {
            assertFails { LocalTextDocument.parse("1\n00:00:01,000 --> $end\nHola", LocalDocumentKind.SRT) }
        }
        assertEquals(3, LocalTextDocument.parse("1\n00:59:59,999 --> 01:00:00,000\nHola", LocalDocumentKind.SRT).size)
    }
    @Test fun rejectMalformed(){
        assertFails{LocalTextDocument.parse("1\nHello.",LocalDocumentKind.SRT)}
        assertFails{LocalTextDocument.parse("1\n00:00:01,000 --> 00:00:02,000\n<i>Hi</i>",LocalDocumentKind.SRT)}
        assertFails{LocalTextDocument.parse("x".repeat(2001),LocalDocumentKind.TXT)}
        assertFalse(LocalTextDocument.validReplacement("Hola\nAdiós"))
        assertTrue(LocalTextDocument.validReplacement("Hola."))
    }
}
