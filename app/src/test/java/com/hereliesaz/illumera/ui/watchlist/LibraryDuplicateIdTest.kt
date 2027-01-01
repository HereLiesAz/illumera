package com.hereliesaz.illumera.ui.watchlist

import com.hereliesaz.illumera.data.model.stremio.MetaItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Library grid keys cards by type and id: two cards with one key crash it. */
class LibraryDuplicateIdTest {
    private fun entry(id: String, name: String, year: String?) = WatchlistViewModel.LibraryEntry(
        MetaItem(id = id, type = "movie", name = name, releaseInfo = year), 0L, 0L, false, 0
    )

    @Test fun `a late year match never yields the same id twice`() {
        val merged = aggregateLibraryEntries(
            listOf(entry("tmdb:1", "Dune", "2021"), entry("tt9", "Dune: Part One", null), entry("tt9", "Dune", "2021"))
        )
        val ids = merged.map { it.item.id }
        assertEquals(ids.distinct(), ids)
    }
}
