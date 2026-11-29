package com.callinterpreter.core

import kotlin.test.*

class StreamContinuityTest{
    @Test fun contiguousAndLost(){
        val tracker=StreamContinuity()
        assertFalse(tracker.observe(0));assertFalse(tracker.observe(1))
        assertTrue(tracker.observe(5));assertEquals(3L,tracker.missing)
        assertFalse(tracker.observe(6));assertEquals(1L,tracker.resets)
    }
    @Test fun duplicateAndRestart(){
        val tracker=StreamContinuity()
        assertFalse(tracker.observe(100));assertTrue(tracker.observe(100))
        assertTrue(tracker.observe(0));assertFalse(tracker.observe(1))
        assertEquals(2L,tracker.resets);assertEquals(0L,tracker.missing)
        tracker.reset();assertFalse(tracker.observe(999))
    }
    @Test fun invalidSequence(){assertFailsWith<IllegalArgumentException>{StreamContinuity().observe(-1)}}
    @Test fun levelBounds(){
        assertEquals(-96,AudioLevel.dbfs(shortArrayOf()))
        assertEquals(-96,AudioLevel.dbfs(ShortArray(320)))
        assertTrue(AudioLevel.dbfs(ShortArray(320){16384}) in -7..-5)
        assertTrue(AudioLevel.dbfs(ShortArray(320){Short.MIN_VALUE}) in -1..0)
    }
}
