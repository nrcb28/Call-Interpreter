package com.callinterpreter.core
import kotlin.test.*
class SpeechChunkerTest{
    @Test fun silenceDoesNotGenerate(){SpeechChunker().use{c->repeat(500){assertNull(c.accept(ShortArray(320)))}}}
    @Test fun speechAndSilence(){
        SpeechChunker().use{c->
            repeat(12){assertNull(c.accept(ShortArray(320){8000}))}
            repeat(29){assertNull(c.accept(ShortArray(320)))}
            assertEquals(42*320,c.accept(ShortArray(320))!!.size)
        }
    }
    @Test fun maximumAndReset(){
        SpeechChunker(maxFrames=50).use{c->
            repeat(49){assertNull(c.accept(ShortArray(320){8000}))}
            assertEquals(16000,c.accept(ShortArray(320){8000})!!.size)
            repeat(10){c.accept(ShortArray(320){8000})};c.reset()
            repeat(30){assertNull(c.accept(ShortArray(320)))}
        }
    }
    @Test fun selection(){
        assertEquals(AsrChoice.VOSK,AsrSelection.choose(AsrChoice.AUTO,true,true,QualityTier.FULL))
        assertEquals(AsrChoice.WHISPER,AsrSelection.choose(AsrChoice.AUTO,false,true,QualityTier.FULL))
        assertNull(AsrSelection.choose(AsrChoice.WHISPER,true,true,QualityTier.ECONOMY))
        assertNull(AsrSelection.choose(AsrChoice.AUTO,true,true,QualityTier.STOP))
    }
}
