package com.hereliesaz.illumera.data.recommend

import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedVerdictTest {
    @Test
    fun thumbsUpOnAnUnratedSeedIsALike() {
        val v = SeedVerdict.onApprove(wasApproved = false, current = null)
        assertTrue(v.approved); assertTrue(v.change); assertEquals(Taste.LIKE, v.taste)
    }

    @Test
    fun thumbsUpKeepsALoveAndWritesNothing() {
        val v = SeedVerdict.onApprove(wasApproved = false, current = Taste.LOVE)
        assertTrue(v.approved); assertFalse(v.change)
    }

    @Test
    fun pressingThumbsUpAgainClearsALikeButNotALove() {
        val clearLike = SeedVerdict.onApprove(wasApproved = true, current = Taste.LIKE)
        assertFalse(clearLike.approved); assertTrue(clearLike.change); assertNull(clearLike.taste)
        val keepLove = SeedVerdict.onApprove(wasApproved = true, current = Taste.LOVE)
        assertFalse(keepLove.approved); assertFalse(keepLove.change)
    }

    @Test
    fun thumbsDownIsDontLike() {
        val v = SeedVerdict.onReject(Taste.LIKE)
        assertTrue(v.change); assertEquals(Taste.DISLIKE, v.taste); assertFalse(v.approved)
        assertFalse(SeedVerdict.onReject(Taste.DISLIKE).change)
    }

    @Test
    fun approvedSeedsIncludeLikesPulledFromTrakt() {
        val tastes = mapOf(
            "tt1" to TasteEntry("tt1", "movie", "A", Taste.LIKE),
            "tmdb:5" to TasteEntry("tmdb:5", "movie", "B", Taste.LOVE),
            "tt2" to TasteEntry("tt2", "movie", "C", Taste.DISLIKE)
        )
        assertEquals(setOf("tt0", "tt1"), SeedVerdict.approvedSeeds(setOf("tt0"), tastes))
    }
}
