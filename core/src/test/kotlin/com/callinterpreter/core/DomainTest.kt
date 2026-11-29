package com.callinterpreter.core
import kotlin.test.*

class DomainTest {
    @Test fun catalog() { assertEquals(30,Languages.all.size); assertEquals(30,Languages.all.map { it.tag }.toSet().size) }
    @Test fun noCellularCapture() { assertFalse(Capabilities.current(Mode.PHONE_COMPANION).remoteAudio) }
    @Test fun staleResults() { val g=RevisionGate(); val a=g.begin(); val b=g.begin(); assertFalse(g.accepts(a)); assertTrue(g.accepts(b)); g.reset(); assertFalse(g.accepts(b)) }
    @Test fun risk() { assertTrue("NUMBER_MISMATCH" in LinguisticRisk.flags("100","200")) }
    @Test fun resourcePolicy() { assertEquals(QualityTier.STOP,quality(RuntimeSignals(permissionRevoked=true))); assertEquals(QualityTier.ESSENTIAL,quality(RuntimeSignals(thermalSevere=true))) }
    @Test fun approvalsAreBoundAndSingleUse() {
        var time=0L
        val gate=VoiceApprovalGate { time }
        val key=RevisionGate().begin()
        val p=VoiceProfile("p","candidate",setOf("en"),1,true)
        val d=VoiceDraft(key,"en","Please repeat","p",1)
        val a=gate.approve(d,p,true,false)
        assertFalse(gate.consume(a,d.copy(text="Changed"),p,key,true,false))
        val b=gate.approve(d,p,true,false)
        assertTrue(gate.consume(b,d,p,key,true,false))
        assertFalse(gate.consume(b,d,p,key,true,false))
        val c=gate.approve(d,p,true,false)
        time=31000
        assertFalse(gate.consume(c,d,p,key,true,false))
        assertFailsWith<IllegalArgumentException>{ gate.approve(d,p,true,true) }
    }
}
