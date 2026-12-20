package com.hereliesaz.illumera.ui.home

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HideWatchedFocusTest {
    @After
    fun tearDown() = HideWatchedFocus.reset()

    @Test
    fun onlyThePressedRowReclaimsFocusAndOnlyOnce() {
        HideWatchedFocus.press("row-a", now = 1_000L)
        assertTrue(HideWatchedFocus.consume("row-a", now = 1_500L))
        assertFalse("one-shot", HideWatchedFocus.consume("row-a", now = 1_600L))
    }

    @Test
    fun anUnrelatedRowComposingFirstDoesNotClearThePendingPress() {
        HideWatchedFocus.press("row-a", now = 1_000L)
        assertFalse(HideWatchedFocus.consume("row-b", now = 1_100L))
        assertFalse(HideWatchedFocus.consume("grid-header", now = 1_200L))
        assertTrue("the pressed row still gets its focus", HideWatchedFocus.consume("row-a", now = 1_300L))
    }

    @Test
    fun aPressOlderThanTwoSecondsIsIgnoredAndDropped() {
        HideWatchedFocus.press("row-a", now = 1_000L)
        assertFalse(HideWatchedFocus.consume("row-a", now = 1_000L + HideWatchedFocus.VALID_MS + 1))
        assertFalse(HideWatchedFocus.consume("row-a", now = 1_000L + 10))
    }

    @Test
    fun theGridHeaderEyeConsumesLikeARow() {
        HideWatchedFocus.press("grid:movies", now = 5_000L)
        assertTrue(HideWatchedFocus.consume("grid:movies", now = 5_400L))
    }
}
