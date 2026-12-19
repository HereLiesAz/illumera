package com.hereliesaz.illumera.ui.search

import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.trakt.TraktTitle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TraktSearchMergeTest {
    private fun item(id: String) = MetaItem(id = id, type = "movie", name = id)
    private fun t(imdb: String) = TraktTitle("movie", imdb, 2020, TraktIds(imdb = imdb))

    @Test
    fun traktMatchesComeFirstInTraktOrderThenTheRestThenResolvedExtras() = runBlocking {
        val found = listOf(item("tt1"), item("tt2"), item("tt3"))
        val out = mergeTraktSearch(found, listOf(t("tt3"), t("tt9"), t("tt1"))) { item(it.ids.imdb!!) }
        assertEquals(listOf("tt3", "tt1", "tt2", "tt9"), out.map { it.id })
    }

    @Test
    fun noTraktResultsLeavesTheListUntouchedAndUnresolvableExtrasAreDropped() = runBlocking {
        val found = listOf(item("tt1"), item("tt2"))
        assertEquals(found, mergeTraktSearch(found, emptyList()) { null })
        assertEquals(found, mergeTraktSearch(found, listOf(t("tt9"))) { null })
    }
}
