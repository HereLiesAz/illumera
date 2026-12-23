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

    private fun stalled(
        pos: Long = 99_000L, dur: Long = 100_000L, playing: Boolean = false, wantsPlay: Boolean = true,
        buffering: Boolean = false, bufferingFor: Long = 0L, still: Long = END_WINDOW_NO_PROGRESS_MS
    ) = isEndWindowStalled(pos, dur, playing, wantsPlay, buffering, bufferingFor, still)

    @Test
    fun `a wanting-to-play playhead frozen at the end without ENDED is stalled`() {
        assertTrue(stalled())
        assertFalse(stalled(pos = 90_000L))
    }

    @Test
    fun `healthy playback pause and seek in the last seconds are not stalls`() {
        assertFalse(stalled(playing = true, still = 0L))
        assertFalse(stalled(playing = true))
        assertFalse(stalled(wantsPlay = false))
        assertFalse(stalled(still = END_WINDOW_NO_PROGRESS_MS - 1))
    }

    @Test
    fun `buffering long inside the end window is stalled, elsewhere it is not`() {
        assertTrue(stalled(pos = 70_000L, buffering = true, bufferingFor = END_WINDOW_BUFFERING_STALL_MS, still = 0L))
        assertFalse(stalled(pos = 70_000L, buffering = true, bufferingFor = END_WINDOW_BUFFERING_STALL_MS - 1, still = 0L))
        assertFalse(stalled(pos = 10_000L, dur = 600_000L, buffering = true, bufferingFor = 60_000L))
    }

    @Test
    fun `unknown duration is never an end`() {
        assertFalse(stalled(pos = 5_000L, dur = 0L, buffering = true, bufferingFor = 60_000L))
    }

    @Test
    fun `progress tracker reports how long the playhead held still`() {
        val t = PositionProgressTracker()
        assertTrue(t.poll(1_000L, 10_000L) == 0L)
        assertTrue(t.poll(1_000L, 11_000L) == 1_000L)
        assertTrue(t.poll(1_000L, 13_000L) == 3_000L)
        assertTrue(t.poll(1_500L, 14_000L) == 0L)
    }

    @Test
    fun `a dismissed hand-off is not fired again by the ended or stall effects`() {
        // Back/dismissal sets cancelled=true and the latch resets (fired=false): must not re-fire.
        assertFalse(autoplayMayFire(true, true, cancelled = true, fired = false, hasError = false))
        // New episode: cancelled reset.
        assertTrue(autoplayMayFire(true, true, cancelled = false, fired = false, hasError = false))
        assertFalse(autoplayMayFire(true, true, false, fired = true, hasError = false))
        assertFalse(autoplayMayFire(false, true, false, false, false))
        assertFalse(autoplayMayFire(true, false, false, false, false))
        assertFalse(autoplayMayFire(true, true, false, false, hasError = true))
    }
}
