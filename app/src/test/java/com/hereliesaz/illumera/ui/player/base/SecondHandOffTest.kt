package com.hereliesaz.illumera.ui.player.base

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MIN = 60_000L

class SecondHandOffTest {

    @Test
    fun `the end is not re-armed while the next episode is being found`() {
        // The countdown fired two minutes early; the old episode plays on.
        assertFalse(endConsumedShouldReset(false, 40 * MIN, 42 * MIN, handOffPending = true))
        assertTrue(endConsumedShouldReset(false, 40 * MIN, 42 * MIN, handOffPending = false))
    }

    @Test
    fun `a player still holding the previous episode cannot hand off`() {
        assertTrue(holdsPreviousVideo(loadedUrl = "one", videoUrl = "two"))
        assertTrue(holdsPreviousVideo(loadedUrl = "one", videoUrl = ""))
        assertFalse(holdsPreviousVideo(loadedUrl = "two", videoUrl = "two"))
        // Nothing loaded yet: there is no previous episode to mistake for this one.
        assertFalse(holdsPreviousVideo(loadedUrl = null, videoUrl = ""))
    }
}
