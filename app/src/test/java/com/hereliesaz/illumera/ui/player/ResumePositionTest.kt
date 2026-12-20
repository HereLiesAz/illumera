package com.hereliesaz.illumera.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ResumePositionTest {

    @Test
    fun `a mid-episode position resumes where it was`() {
        assertEquals(600_000L, resumePositionFor(600_000L, 2_700_000L))
    }

    @Test
    fun `a position within the last five minutes starts over`() {
        val duration = 60 * 60_000L
        assertEquals(0L, resumePositionFor(duration - 4 * 60_000L, duration))
        assertEquals(0L, resumePositionFor(duration, duration))
        assertEquals(0L, resumePositionFor(duration + 5_000L, duration))
    }

    @Test
    fun `a short title uses a tenth of its length as the end window`() {
        val duration = 8 * 60_000L
        assertEquals(240_000L, resumePositionFor(240_000L, duration))
        assertEquals(0L, resumePositionFor(duration - 10_000L, duration))
    }

    @Test
    fun `unknown duration or no position is left alone`() {
        assertEquals(5_000L, resumePositionFor(5_000L, null))
        assertEquals(5_000L, resumePositionFor(5_000L, 0L))
        assertEquals(0L, resumePositionFor(0L, 100_000L))
    }
}
