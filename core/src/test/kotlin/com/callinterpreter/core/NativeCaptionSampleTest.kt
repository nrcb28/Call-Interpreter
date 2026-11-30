package com.callinterpreter.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNotNull

class NativeCaptionSampleTest {
    private val first = NativeCaptionState(
        connected = true,
        phase = 2,
        epoch = 1,
        captionGeneration = 1,
        revision = 1,
        caption = "The train",
        observedAt = 500,
        expires = 30_000
    )

    @Test fun aFinishedTranslationCanBeShownWithItsOwnOriginalWhileUpdatesContinue() {
        val sample = assertNotNull(NativeCaptionSample.from(first))
        val next = first.copy(revision = 3, caption = "The train leaves at nine", observedAt = 1_000)
        assertTrue(sample.canDisplayIn(next, 1_500))
        assertEquals("The train", sample.text)
        assertFalse(sample.canDisplayIn(next, 15_500))
    }

    @Test fun aClearOrSessionChangeInvalidatesAnInFlightResultEvenAfterNewTextArrives() {
        val sample = assertNotNull(NativeCaptionSample.from(first))
        val cleared = first.copy(caption = "", captionGeneration = 2)
        val resumed = cleared.copy(revision = 2, caption = "The bus", observedAt = 600)
        assertFalse(sample.canDisplayIn(cleared, 600))
        assertFalse(sample.canDisplayIn(resumed, 700))
        assertFalse(sample.canDisplayIn(first.copy(epoch = 2), 700))
        assertFalse(sample.canDisplayIn(first.copy(expires = 700), 700))
    }
}
