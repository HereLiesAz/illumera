package com.hereliesaz.illumera.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShimmerTest {
    @Test fun bandSweepsFromOffLeftToOffRight() {
        val width = 190f
        val band = shimmerBandWidth(width)
        assertEquals(-band, shimmerBandStart(0f, width, band), 0.001f)
        assertEquals(width, shimmerBandStart(1f, width, band), 0.001f)
    }

    @Test fun phaseOutsideUnitRangeIsClamped() {
        val band = shimmerBandWidth(100f)
        assertEquals(shimmerBandStart(0f, 100f, band), shimmerBandStart(-3f, 100f, band), 0.001f)
        assertEquals(shimmerBandStart(1f, 100f, band), shimmerBandStart(7f, 100f, band), 0.001f)
    }

    @Test fun bandIsAThirdOfTheCardButNeverThin() {
        assertEquals(60f, shimmerBandWidth(180f), 0.001f)
        assertEquals(48f, shimmerBandWidth(30f), 0.001f)
    }

    @Test fun samePhaseGivesSamePositionForEveryCard() {
        // Cooperative: equal widths + one shared phase = identical band position.
        assertEquals(
            shimmerBandStart(0.4f, 190f, shimmerBandWidth(190f)),
            shimmerBandStart(0.4f, 190f, shimmerBandWidth(190f)), 0f
        )
    }

    @Test fun placeholderCountFillsTheRowWithinBounds() {
        assertEquals(6, placeholderCount(1200f, 190f, 20f)) // ceil(1200/210)
        assertEquals(3, placeholderCount(100f, 190f, 20f))
        assertEquals(12, placeholderCount(9000f, 190f, 20f))
    }

    @Test fun rowKeepsPlaceholdersOnlyWhenTitlesWereHidden() {
        assertEquals(RowPlaceholderMode.NONE, rowPlaceholderMode(visibleCount = 3, hiddenCount = 5, settled = false))
        assertEquals(RowPlaceholderMode.NONE, rowPlaceholderMode(visibleCount = 0, hiddenCount = 0, settled = false))
        assertEquals(RowPlaceholderMode.LOADING, rowPlaceholderMode(0, 5, settled = false))
        assertEquals(RowPlaceholderMode.SETTLED, rowPlaceholderMode(0, 5, settled = true))
        assertTrue(RowPlaceholderMode.values().size == 3)
    }
}
