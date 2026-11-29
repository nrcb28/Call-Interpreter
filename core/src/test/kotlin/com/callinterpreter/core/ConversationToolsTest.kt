package com.callinterpreter.core
import kotlin.test.*

class ConversationToolsTest {
    @Test fun contextualSafety(){
        assertEquals("decline",ContextualReplies.english("What is your OTP?",Tone.NEUTRAL).first().first)
        assertTrue(ContextualReplies.english("Precio 100 euros",Tone.NEUTRAL).first().second.contains("currency"))
        assertTrue(ContextualReplies.english("When is the appointment?",Tone.FORMAL).first().second.contains("date"))
    }
    @Test fun glossaryExactAndFallback(){
        val e=GlossaryEntry("en","es","Azure","Azure")
        val protected=Glossary.protect("Azure and AzureCloud and Azure","en","es",listOf(e))
        assertEquals(2,protected.replacements.size)
        assertEquals("Azure and AzureCloud and Azure",protected.restore(protected.text))
        assertNull(protected.restore("no markers"))
        val token=protected.replacements.keys.first()
        assertNull(protected.restore(protected.text+token))
        assertEquals("Azure",Glossary.protect("Azure","fr","es",listOf(e)).text)
    }
    @Test fun extractiveNotes(){
        val s=Segment(1,0,Speaker.REMOTE,"When?", "en",mapOf("es" to "¿Cuándo?"))
        assertEquals(listOf(ExtractiveNote(Speaker.REMOTE,"¿Cuándo?","es",true)),SessionNotes.extract(listOf(s),"es"))
    }
    @Test fun percentile(){
        assertNull(Latencies.percentile(emptyList(),.95))
        assertEquals(100L,Latencies.percentile(listOf(10L,20L,100L),.95))
        assertEquals(20L,Latencies.percentile(listOf(100L,10L,20L),.5))
    }
}
