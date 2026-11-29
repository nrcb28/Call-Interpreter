package com.callinterpreter.core
import kotlin.test.*
class OfflinePhrasesTest{
    @Test fun exactOnly(){
        assertEquals("Hola.",OfflinePhrases.exact("Hello.","en","es"))
        assertNull(OfflinePhrases.exact("Hello, John.","en","es"))
        assertNull(OfflinePhrases.exact("I understand.","en","es"))
        assertNull(OfflinePhrases.exact("Hello.","en","ja"))
    }
    @Test fun reverseAndConflict(){
        val custom=OfflinePhrases.parseTsv("en\tes\tHello.\tBuenas.")
        assertNull(OfflinePhrases.exact("Hello.","en","es",custom))
        assertEquals("Hello.",OfflinePhrases.exact("Buenas.","es","en",custom))
    }
    @Test fun limits(){
        assertFails{OfflinePhrases.parseTsv("xx\tes\tHello.\tHola.")}
        assertFails{OfflinePhrases.parseTsv("en\tes\tHello.\t")}
        assertFails{OfflinePhrases.parseTsv("en\tes\tHello.\t\u202eHola.")}
        assertFails{OfflinePhrases.parseTsv(List(251){"en\tes\tHello.\tHola."}.joinToString("\n"))}
    }
    @Test fun catalog(){assertEquals(33,OfflinePhrases.builtIn.size);assertEquals(33,OfflinePhrases.search("","en","pt").size)}
}
