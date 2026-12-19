package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.tmdb.traktAgreementBonus
import com.hereliesaz.illumera.domain.ScreenGenreRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktRatingIndexTest {
    @Test
    fun ratingSortFoldsInTraktsRatingWhenKnown() {
        TraktRatingIndex.put("ttidx1", 9.5, 10_000)
        TraktRatingIndex.put("ttidx2", 2.0, 50) // under the vote floor: ignored
        val items = listOf(
            MetaItem(id = "ttidx2", name = "b", imdbRating = "7.0"),
            MetaItem(id = "ttidx1", name = "a", imdbRating = "6.9"),
            MetaItem(id = "ttidx3", name = "c", imdbRating = null)
        )
        val sorted = ScreenGenreRows.sortTitles(items, ScreenGenreRows.TitleOrder.RATING).map { it.id }
        // ttidx1: merged of 6.9 and 9.5 beats ttidx2's catalog-only 7.0; no rating sorts last.
        assertEquals(listOf("ttidx1", "ttidx2", "ttidx3"), sorted)
    }

    @Test
    fun indexIgnoresMissingValues() {
        TraktRatingIndex.put(null, 8.0, 100)
        TraktRatingIndex.put("ttidx9", null, 100)
        assertNull(TraktRatingIndex.get("ttidx9"))
    }

    @Test
    fun agreementBonusRewardsTraktsEarlierPicks() {
        assertEquals(0.0, traktAgreementBonus(null), 0.0)
        assertTrue(traktAgreementBonus(0) > traktAgreementBonus(10))
        assertTrue(traktAgreementBonus(30) >= 2.0)
    }

    @Test
    fun trailersAndDebridPreviewsAreNeverScrobbled() {
        assertTrue(isNonScrobbleId("trailer_tt1"))
        assertTrue(isNonScrobbleId("debrid_abc"))
        assertEquals(false, isNonScrobbleId("tt1:1:2"))
    }
}
