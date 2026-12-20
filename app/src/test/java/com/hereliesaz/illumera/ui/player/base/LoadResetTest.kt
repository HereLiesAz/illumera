package com.hereliesaz.illumera.ui.player.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression: a new episode inherited the previous one's end-of-file playhead and autoplay skipped it. */
class LoadResetTest {

    private val endOfPrevious = PlayerUiState(
        isReady = true, isPlaying = true, isEnded = true, hasRenderedFirstFrame = true,
        positionMs = 2_990_000L, durationMs = 3_000_000L, errorMessage = "x"
    )

    @Test
    fun `a new load drops the previous playhead`() {
        val s = endOfPrevious.resetForNewLoad()
        assertEquals(0L, s.positionMs)
        assertEquals(0L, s.durationMs)
        assertFalse(s.isPlaying)
        assertFalse(s.isEnded)
        assertFalse(s.isReady)
        assertTrue(s.isBuffering)
        assertEquals(null, s.errorMessage)
    }

    @Test
    fun `a new load keeps unrelated state`() {
        val s = endOfPrevious.copy(playbackSpeed = 1.5f, subtitleDelayMs = 250L).resetForNewLoad()
        assertEquals(1.5f, s.playbackSpeed)
        assertEquals(250L, s.subtitleDelayMs)
    }
}
