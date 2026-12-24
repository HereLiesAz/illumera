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
    fun `buffering and a stalled playhead cannot hand off without ENDED`() {
        assertFalse(autoplayMayFireOnEnded(false, true, true, false, false, false))
        assertFalse(autoplayMayFireOnEnded(false, true, true, false, false, true))
        assertTrue(autoplayMayFireOnEnded(true, true, true, false, false, false))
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
