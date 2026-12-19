package com.hereliesaz.illumera.ui.player.base

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoplayLatchTest {

    @Test
    fun `a fired hand-off nothing took up releases the latch`() {
        assertTrue(autoplayLatchShouldReset(fired = true, handOffInProgress = false, attempts = 1))
    }

    @Test
    fun `a hand-off in progress keeps the latch`() {
        assertFalse(autoplayLatchShouldReset(fired = true, handOffInProgress = true, attempts = 1))
    }

    @Test
    fun `an unfired latch has nothing to release`() {
        assertFalse(autoplayLatchShouldReset(fired = false, handOffInProgress = false, attempts = 1))
    }

    @Test
    fun `the latch stays set after the attempts are used up`() {
        assertTrue(autoplayLatchShouldReset(true, false, AUTOPLAY_MAX_HAND_OFF_ATTEMPTS - 1))
        assertFalse(autoplayLatchShouldReset(true, false, AUTOPLAY_MAX_HAND_OFF_ATTEMPTS))
    }

    @Test
    fun `a playhead at the end without ENDED is stalled`() {
        assertTrue(isEndWindowStalled(positionMs = 99_000L, durationMs = 100_000L, isBuffering = false, bufferingForMs = 0L))
        assertFalse(isEndWindowStalled(90_000L, 100_000L, false, 0L))
    }

    @Test
    fun `buffering long inside the end window is stalled, elsewhere it is not`() {
        assertTrue(isEndWindowStalled(100_000L - 30_000L, 100_000L, true, END_WINDOW_BUFFERING_STALL_MS))
        assertFalse(isEndWindowStalled(100_000L - 30_000L, 100_000L, true, END_WINDOW_BUFFERING_STALL_MS - 1))
        // Mid-episode buffering is the player's business, not the end of the episode.
        assertFalse(isEndWindowStalled(10_000L, 600_000L, true, 60_000L))
    }

    @Test
    fun `unknown duration is never an end`() {
        assertFalse(isEndWindowStalled(5_000L, 0L, true, 60_000L))
    }
}
