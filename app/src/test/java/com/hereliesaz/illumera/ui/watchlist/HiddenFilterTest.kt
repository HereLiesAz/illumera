package com.hereliesaz.illumera.ui.watchlist

import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.taste.HiddenTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenFilterTest {
    private val entries = listOf(
        HiddenTitle("tt2", listOf("tt2", "tmdb:2"), "series", "Zed", "p2"),
        HiddenTitle("tt1", listOf("tt1", "tmdb:1"), "movie", null, null)
    )

    @Test
    fun entriesBecomeCardsSortedWithFallbacks() {
        val items = hiddenEntriesToItems(entries, emptyMap())
        assertEquals(listOf("tt1", "Zed"), items.map { it.name })
        assertNull(items[0].poster)
        assertEquals("series", items[1].type)
    }

    @Test
    fun resolvedArtFillsOlderEntries() {
        val art = mapOf("tt1" to MetaItem(id = "tt1", type = "movie", name = "Alpha", poster = "pa"))
        val item = hiddenEntriesToItems(entries, art).first { it.id == "tt1" }
        assertEquals("Alpha", item.name)
        assertEquals("pa", item.poster)
    }

    @Test
    fun unhideCoversEveryAliasOfTheEntry() {
        assertEquals(listOf("tt1", "tmdb:1"), hiddenIdsFor(entries, "tmdb:1"))
        assertEquals(listOf("tt9"), hiddenIdsFor(entries, "tt9"))
    }
}
