package com.hereliesaz.illumera.data.taste

import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.ui.home.HomeViewModel
import com.hereliesaz.illumera.ui.home.withoutDisliked
import com.hereliesaz.illumera.ui.search.SearchViewModel
import com.hereliesaz.illumera.ui.search.withoutHiddenTitles
import com.hereliesaz.illumera.domain.HomeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HiddenTitlesFilterTest {
    private fun item(id: String) = MetaItem(id = id, type = "movie", name = id)

    @Test
    fun hiddenIdsAreDropped() {
        val items = listOf(item("a"), item("b"), item("c"))
        assertEquals(listOf("a", "c"), items.withoutHidden(setOf("b")) { it.id }.map { it.id })
        assertSame(items, items.withoutHidden(emptySet()) { it.id })
    }

    @Test
    fun searchResultsLeaveHiddenTitlesOut() {
        val state = SearchViewModel.SearchState(
            results = listOf(item("a"), item("b")),
            movies = listOf(item("a"), item("b")),
            series = emptyList()
        )
        val shown = state.withoutHiddenTitles(setOf("a"))
        assertEquals(listOf("b"), shown.results.map { it.id })
        assertEquals(listOf("b"), shown.movies.map { it.id })
    }

    @Test
    fun hiddenTitlesRideTheDislikedFilterOnHomeRows() {
        val state = HomeViewModel.HomeState(
            rows = listOf(HomeRow(configId = "row", title = "Row", items = listOf(item("a"), item("b")))),
            dislikedIds = setOf("a")
        )
        assertEquals(listOf("b"), withoutDisliked(state).rows.single().items.map { it.id })
    }
}
