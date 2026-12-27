package com.hereliesaz.illumera.ui.player.base

import org.junit.Assert.assertEquals
import org.junit.Test

private const val MIN = 60_000L

class StartPositionTest {

    @Test
    fun `a resume point at or past the real end starts over`() {
        // 80% of a listed 30 minutes, in a file that is 22 minutes long.
        assertEquals(0L, startPositionOnReady(24 * MIN, 24 * MIN, 22 * MIN))
        assertEquals(0L, startPositionOnReady(21 * MIN, 21 * MIN, 22 * MIN))
    }

    @Test
    fun `a resume point inside the episode is kept`() {
        assertEquals(10 * MIN, startPositionOnReady(10 * MIN, 10 * MIN, 22 * MIN))
        // Length not known: nothing to judge it by.
        assertEquals(24 * MIN, startPositionOnReady(24 * MIN, 24 * MIN, -1L))
    }

    @Test
    fun `a source switch near the end stays where the viewer is`() {
        assertEquals(21 * MIN, startPositionOnReady(21 * MIN, 0L, 22 * MIN))
    }
}
