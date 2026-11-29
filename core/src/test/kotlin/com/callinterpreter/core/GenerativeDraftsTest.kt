package com.callinterpreter.core
import kotlin.test.*
class GenerativeDraftsTest {
    @Test fun rejectSensitiveInput(){
        assertFalse(GenerativeDrafts.eligible("Send your OTP"))
        assertFalse(GenerativeDrafts.eligible("Meeting at 12"))
        assertTrue(GenerativeDrafts.eligible("Could you explain that?"))
    }
    @Test fun rejectCommitmentsAndLinks(){
        val drafts=GenerativeDrafts.parse("I promise to pay tomorrow.\nCould you clarify?\nhttps://example.com\nCould you clarify?\nThank you.\nI accept.")
        assertEquals(listOf("Could you clarify?","Thank you."),drafts)
    }
    @Test fun boundedOutput(){
        assertTrue(GenerativeDrafts.parse("x".repeat(1501)).isEmpty())
        assertEquals(3,GenerativeDrafts.parse("Hello there.\nCould you repeat?\nThank you.\nWhat do you mean?").size)
    }
}
