package com.hereliesaz.illumera.ui.home

import com.hereliesaz.illumera.data.model.stremio.MetaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GridHideWatchedTest {
    private val items = listOf(MetaItem(id = "tt1"), MetaItem(id = "tt2"), MetaItem(id = "tt3"))

    @Test
    fun hidesWatchedOnlyWhenAsked() {
        assertEquals(listOf("tt2"), gridVisibleItems(items, setOf("tt1", "tt3"), true).map { it.id })
        assertSame(items, gridVisibleItems(items, setOf("tt1"), false))
        assertSame(items, gridVisibleItems(items, emptySet(), true))
    }

    @Test
    fun anEmptiedGridKeepsPagingAndShowsPlaceholders() {
        assertTrue(gridNeedsMoreWhenEmpty(visibleCount = 0, hiddenCount = 3))
        assertFalse(gridNeedsMoreWhenEmpty(visibleCount = 0, hiddenCount = 0))
        assertFalse(gridNeedsMoreWhenEmpty(visibleCount = 2, hiddenCount = 3))
    }

    @Test
    fun defaultsFollowTheSourceTab() {
        val filter = RowWatchedFilter(mapOf("row-b" to true), defaultHidden = false) { _, _ -> }
        assertFalse(filter.hides("row-a"))
        assertTrue(filter.hides("row-b"))
        assertTrue(RowWatchedFilter(emptyMap(), true) { _, _ -> }.hides("row-a"))
    }
}
