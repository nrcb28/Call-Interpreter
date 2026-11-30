package com.callinterpreter.core
import kotlin.test.*
class CallReadinessTest{
    @Test fun noSilentVoiceOnlyFallback(){
        assertFalse(CallReadiness.mayConnect(null,true,true))
        assertFalse(CallReadiness.mayConnect(false,false,true))
        assertTrue(CallReadiness.mayConnect(false,true,true))
        assertTrue(CallReadiness.mayConnect(true,false,true))
        assertFalse(CallReadiness.mayConnect(true,true,false))
    }
    @Test fun readinessRequiresEngineAndKnownTranslation(){
        assertFalse(CallReadiness.ready(null,true))
        assertFalse(CallReadiness.ready(AsrChoice.VOSK,null))
        assertFalse(CallReadiness.ready(AsrChoice.VOSK,false))
        assertTrue(CallReadiness.ready(AsrChoice.VOSK,true))
        assertTrue(CallReadiness.ready(AsrChoice.WHISPER,true))
    }
}
