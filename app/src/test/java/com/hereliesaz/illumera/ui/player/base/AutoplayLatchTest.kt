package com.hereliesaz.illumera.ui.player.base

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoplayLatchTest {

    @Test
    fun `callbacks from an older load are rejected`() {
        assertFalse(isCurrentPlaybackLoad(startupPreparedToken = 4L, loadToken = 5L))
        assertFalse(isCurrentPlaybackLoad(startupPreparedToken = null, loadToken = 0L))
        assertTrue(isCurrentPlaybackLoad(startupPreparedToken = 5L, loadToken = 5L))
    }

    @Test
    fun `near-end autoplay waits for the new media first frame`() {
        assertFalse(mayStartAutoplayCountdown(isReady = false, hasRenderedFirstFrame = false))
        assertFalse(mayStartAutoplayCountdown(isReady = true, hasRenderedFirstFrame = false))
        assertFalse(mayStartAutoplayCountdown(isReady = false, hasRenderedFirstFrame = true))
        assertTrue(mayStartAutoplayCountdown(isReady = true, hasRenderedFirstFrame = true))
    }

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
    fun `terminal playhead stalled while playback requested can recover missing ENDED`() {
        assertTrue(isEndWindowStalled(99_000L, 100_000L, false, true, END_WINDOW_NO_PROGRESS_MS))
        assertFalse(isEndWindowStalled(97_999L, 100_000L, false, true, END_WINDOW_NO_PROGRESS_MS))
        assertFalse(isEndWindowStalled(99_000L, 100_000L, true, true, END_WINDOW_NO_PROGRESS_MS))
        assertFalse(isEndWindowStalled(99_000L, 100_000L, false, false, END_WINDOW_NO_PROGRESS_MS))
        assertFalse(isEndWindowStalled(99_000L, 100_000L, false, true, END_WINDOW_NO_PROGRESS_MS - 1))
    }

    @Test
    fun `buffering with thirty seconds remaining is not completion`() {
        // The old 15-second buffering branch fired here, although 30 seconds remained.
        assertFalse(isEndWindowStalled(70_000L, 100_000L, false, true, 60_000L))
    }

    @Test
    fun `unknown duration or position cannot be treated as terminal`() {
        assertFalse(isEndWindowStalled(5_000L, 0L, false, true, 60_000L))
        assertFalse(isEndWindowStalled(0L, 100_000L, false, true, 60_000L))
    }

    @Test
    fun `progress tracker restarts its still timer when position changes`() {
        val tracker = PositionProgressTracker()
        assertTrue(tracker.poll(1_000L, 10_000L) == 0L)
        assertTrue(tracker.poll(1_000L, 11_000L) == 1_000L)
        assertTrue(tracker.poll(1_000L, 13_000L) == 3_000L)
        assertTrue(tracker.poll(1_500L, 14_000L) == 0L)
    }

    @Test
    fun `a dismissed hand-off is not fired again by the ended or stall effects`() {
        assertFalse(autoplayMayFire(true, true, cancelled = true, fired = false, hasError = false))
        assertTrue(autoplayMayFire(true, true, cancelled = false, fired = false, hasError = false))
        assertFalse(autoplayMayFire(true, true, false, fired = true, hasError = false))
        assertFalse(autoplayMayFire(false, true, false, false, false))
        assertFalse(autoplayMayFire(true, false, false, false, false))
        assertFalse(autoplayMayFire(true, true, false, false, hasError = true))
    }
}
