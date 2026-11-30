package com.callinterpreter.core
import kotlin.test.*

class NativeCaptionLifecycleTest{
    private val id=NativeCaptionCandidate(10, NativeCaptionPolicy.PACKAGE+":id/live_caption_text")
    private val other=NativeCaptionCandidate(10, NativeCaptionPolicy.PACKAGE+":id/caption_text")
    @Test fun noTextBeforeTwoSeparatePhases(){
        val m=NativeCaptionLifecycle{0}
        m.probe();m.candidate(id);m.arm(id);m.accept(id) { error("Read before probe") }
        assertEquals(0,m.state.phase);assertEquals("",m.state.caption)
        m.connected(true);m.probe();m.accept(id) { error("Read during probe") };m.arm(id)
        assertEquals(1,m.state.phase);assertEquals("",m.state.caption)
        m.candidate(NativeCaptionCandidate(10, "com.example:id/live_caption_text"))
        assertTrue(m.state.candidates.isEmpty())
        m.candidate(id);m.candidate(id);assertEquals(listOf(id),m.state.candidates)
        m.arm(other);assertEquals(1,m.state.phase)
        m.arm(id);m.accept(other) { error("Read from a different view") };assertEquals("",m.state.caption)
        m.accept(id) { "  hello " };assertEquals("hello",m.state.caption)
        m.accept(id) { "\u0000" };assertEquals("hello",m.state.caption)
    }
    @Test fun expiresAtExactBoundary(){
        var time=0L
        val m=NativeCaptionLifecycle{time}
        m.connected(true);m.probe();m.candidate(id)
        time=90000;m.arm(id)
        assertEquals(0,m.state.phase);assertTrue(m.state.candidates.isEmpty())
        m.probe();m.candidate(id);m.arm(id);m.accept(id) { "hello" }
        time+=599999;assertTrue(m.valid(true,false))
        time++;assertFalse(m.valid(true,false));assertEquals("",m.state.caption)
    }
    @Test fun callEndLockDisconnectInvalidateAndClear(){
        val m=NativeCaptionLifecycle{0}
        fun arm(){m.connected(true);m.probe();m.candidate(id);m.arm(id);m.accept(id) { "hello" }}
        arm();val first=m.state.epoch
        assertFalse(m.valid(false,false));assertTrue(m.state.epoch>first);assertEquals("",m.state.caption)
        m.accept(id) { error("Read after call end") };assertEquals("",m.state.caption)
        arm();assertFalse(m.valid(true,true));assertNull(m.state.selected)
        arm();m.connected(false);assertFalse(m.state.connected);assertEquals(0,m.state.phase);assertEquals("",m.state.caption)
    }
    @Test fun cannotRestartAnActiveSessionWithoutStopping(){
        val m=NativeCaptionLifecycle{0}
        m.connected(true);m.probe();m.candidate(id);m.arm(id)
        val state=m.state;m.probe();assertEquals(state,m.state)
        m.stop();m.probe();assertTrue(m.state.epoch>state.epoch);assertTrue(m.state.candidates.isEmpty())
    }
    @Test fun duplicateDoesNotRenewObservation(){
        var time=0L
        val m=NativeCaptionLifecycle{time}
        m.connected(true);m.probe();m.candidate(id);m.arm(id)
        time=100;m.accept(id) { "hello" };time=200;m.accept(id) { "hello" }
        assertEquals(100L,m.state.observedAt)
        m.accept(id) { "next" };assertEquals(200L,m.state.observedAt)
    }
    @Test fun publicationRejectsRevisionsFromEarlierTextAndClosedSessions() {
        var time = 0L
        val m = NativeCaptionLifecycle { time }
        m.connected(true); m.probe(); m.candidate(id); m.arm(id)
        m.accept(id) { "first" }
        val first = m.state
        assertTrue(m.mayPublish(first.epoch, first.revision))
        m.accept(id) { "second" }
        m.accept(id) { "first" }
        assertFalse(m.mayPublish(first.epoch, first.revision))
        val current = m.state
        time = 15_000L
        assertFalse(m.mayPublish(current.epoch, current.revision))
        assertEquals("", m.state.caption)
        m.accept(id) { "third" }
        val latest = m.state
        m.stop()
        assertFalse(m.mayPublish(latest.epoch, latest.revision))
        assertEquals("", m.state.caption)
    }

    @Test fun probeWithNoCandidateReportsTheResultOfThatAttempt() {
        var time = 0L
        val m = NativeCaptionLifecycle { time }
        m.connected(true); m.probe()
        time = 90_000L
        assertFalse(m.valid(true, false))
        assertTrue(m.state.status.contains("en esta prueba"))
    }

    @Test fun probeCountsOnlyDuringConsentAndCanBeReviewedAfterExpiry() {
        var time = 0L
        val m = NativeCaptionLifecycle { time }
        val noSource = NativeCaptionProbeObservation.NO_SOURCE
        m.connected(true)
        m.observeProbe(noSource)
        assertNull(m.state.probeCounts)
        m.probe()
        assertEquals(emptyMap(), m.state.probeCounts)
        m.observeProbe(noSource)
        time = 90_000
        m.observeProbe(noSource)
        assertEquals(0, m.state.phase)
        assertEquals(mapOf(noSource to 1), m.state.probeCounts)
        assertTrue(m.state.candidates.isEmpty())
        assertEquals("", m.state.caption)
        m.stop()
        assertNull(m.state.probeCounts)
    }

    @Test fun probeCountsAreDiscardedWhenTranslationStartsOrPhoneLocks() {
        val m = NativeCaptionLifecycle { 0 }
        m.connected(true)
        m.probe()
        m.observeProbe(NativeCaptionProbeObservation.ELIGIBLE)
        m.candidate(id)
        m.arm(id)
        m.observeProbe(NativeCaptionProbeObservation.ELIGIBLE)
        assertNull(m.state.probeCounts)
        m.stop()
        m.probe()
        m.observeProbe(NativeCaptionProbeObservation.NON_TEXT_EVENT)
        m.valid(inCall = true, locked = true)
        assertNull(m.state.probeCounts)
    }

    @Test fun selectedViewInAnotherWindowStopsWithoutReadingText() {
        val m = NativeCaptionLifecycle { 0 }
        m.connected(true); m.probe(); m.candidate(id); m.arm(id)
        m.accept(id) { "First text" }
        val old = m.state
        m.accept(id.copy(windowId = 11)) { error("Read from a different window") }
        assertEquals(0, m.state.phase)
        assertEquals("", m.state.caption)
        assertFalse(m.mayPublish(old.epoch, old.revision))
    }

    @Test fun blankTextClearsTheCaptionAndInvalidatesTheGeneration() {
        val m = NativeCaptionLifecycle { 0 }
        m.connected(true); m.probe(); m.candidate(id); m.arm(id)
        m.accept(id) { "Hello" }
        val original = m.state
        m.accept(id) { " " }
        assertEquals("", m.state.caption)
        assertEquals(original.captionGeneration + 1, m.state.captionGeneration)
        assertFalse(m.mayPublish(original.epoch, original.revision))
        m.accept(id) { "Hello" }
        assertEquals(original.revision + 1, m.state.revision)
        assertEquals("Hello", m.state.caption)
    }

    @Test fun expiredCaptionCannotReappearWithoutAChange() {
        var time = 0L
        val m = NativeCaptionLifecycle { time }
        m.connected(true); m.probe(); m.candidate(id); m.arm(id)
        m.accept(id) { "Hello" }
        time = 15_000L
        m.accept(id) { "Hello" }
        assertEquals("", m.state.caption)
        assertEquals(1L, m.state.captionGeneration)
        m.accept(id) { "" }
        m.accept(id) { "Hello" }
        assertEquals("Hello", m.state.caption)
        assertEquals(2L, m.state.revision)
    }

    @Test fun authorizedViewHasSeparateFirstTextDeadline() {
        var time = 0L
        val m = NativeCaptionLifecycle { time }
        m.connected(true); m.probe(); m.candidate(id); m.arm(id)
        time = 29_999L
        assertTrue(m.valid(true, false))
        time++
        m.accept(id) { error("Read after first-text timeout") }
        assertEquals(0, m.state.phase)
        assertTrue(m.state.status.contains("vista seleccionada no entregó texto"))
    }
}
