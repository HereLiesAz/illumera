package com.hereliesaz.illumera.ui.player.base

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression: a finished episode's end state must not re-fire autoplay once the latch releases. */
class EndConsumedTest {
    @Test fun staysConsumedWhileEpisodeStillEnded() =
        assertFalse(endConsumedShouldReset(isEnded = true, positionMs = 100_000, durationMs = 100_000))

    @Test fun staysConsumedInsideEndWindowWithoutEnded() =
        assertFalse(endConsumedShouldReset(isEnded = false, positionMs = 99_000, durationMs = 100_000))

    @Test fun resetsOnceNewMediaLoads() =
        assertTrue(endConsumedShouldReset(isEnded = false, positionMs = 0, durationMs = 0))

    @Test fun resetsWhenPlayingEarlyInNewEpisode() =
        assertTrue(endConsumedShouldReset(isEnded = false, positionMs = 5_000, durationMs = 2_400_000))
}
