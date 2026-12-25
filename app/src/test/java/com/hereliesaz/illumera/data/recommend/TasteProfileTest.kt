package com.hereliesaz.illumera.data.recommend

import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteProfileTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun signals(vararg titles: TitleSignal) =
        ProfileSignals(titles.associateBy { it.key }, emptyMap(), 1)

    private fun profile(vararg titles: TitleSignal, tastes: Map<String, TasteEntry> = emptyMap()) =
        TasteProfile(signals(*titles), tastes, now)

    private fun t(id: String, block: (TitleSignal) -> TitleSignal = { it }) =
        block(TitleSignal(ids = listOf(id), title = id))

    @Test
    fun ratingBeatsRecency() {
        val p = profile(t("tt-old-loved") { it.copy(rating = 10, lastWatched = now - 400 * day) })
        val lovedLongAgo = p.affinity(listOf("tt-old-loved"))
        val unratedYesterday = p.affinity(listOf("tt-new"), now - day)
        assertTrue("$lovedLongAgo vs $unratedYesterday", lovedLongAgo > unratedYesterday)
    }

    @Test
    fun withNoSignalsOrderIsPlainRecency() {
        val p = profile()
        assertTrue(p.affinity(listOf("a"), now - day) > p.affinity(listOf("b"), now - 30 * day))
    }

    @Test
    fun lowRatingsAndHiddenAndDroppedAndRemovedAreExcluded() {
        val p = profile(
            t("tt-low") { it.copy(rating = 4) },
            t("tt-ok") { it.copy(rating = 5) },
            t("tt-hidden") { it.copy(hidden = setOf("recommendations")) },
            t("tt-dropped") { it.copy(hidden = setOf("dropped")) },
            t("tt-calendar") { it.copy(hidden = setOf("calendar")) },
            t("tt-removed") { it.copy(stremioSeen = true, stremioRemoved = true) }
        )
        assertTrue(p.isExcluded("tt-low"))
        assertFalse(p.isExcluded("tt-ok"))
        assertTrue(p.isExcluded("tt-hidden"))
        assertTrue(p.isExcluded("tt-dropped"))
        assertFalse("hidden from the calendar only is not a recommendation block", p.isExcluded("tt-calendar"))
        assertTrue(p.isExcluded("tt-removed"))
    }

    @Test
    fun dislikeVerdictExcludesAndEpisodeIdsMatchTheirShow() {
        val p = profile(tastes = mapOf("tt9" to TasteEntry("tt9", "series", "Nine", Taste.DISLIKE)))
        assertTrue(p.isExcluded("tt9:1:2"))
        assertTrue(p.isBlockedSeed("tt9"))
    }

    @Test
    fun aliasMatchesAcrossImdbAndTmdbIds() {
        val p = profile(TitleSignal(ids = listOf("tt1", "tmdb:5"), rating = 2))
        assertTrue(p.isExcluded("tmdb:5"))
        assertEquals(2, p.ratingOf("tmdb:5"))
    }

    @Test
    fun rewatchRaisesAffinityAndRemovalLowersIt() {
        val base = profile(t("tt-a") { it.copy(plays = 1) }).affinity(listOf("tt-a"))
        val rewatched = profile(t("tt-a") { it.copy(plays = 3) }).affinity(listOf("tt-a"))
        val showRewatch = profile(t("tt-s") { it.copy(plays = 20, distinct = 10) }).affinity(listOf("tt-s"))
        val showOnce = profile(t("tt-s") { it.copy(plays = 10, distinct = 10) }).affinity(listOf("tt-s"))
        assertTrue(rewatched > base)
        assertTrue(showRewatch > showOnce)
        val removed = profile(t("tt-a") { it.copy(stremioSeen = true, stremioRemoved = true, stremioCompletion = 1f) })
            .affinity(listOf("tt-a"))
        val kept = profile(t("tt-a") { it.copy(stremioSeen = true, stremioCompletion = 1f) }).affinity(listOf("tt-a"))
        assertTrue(removed < kept)
    }

    @Test
    fun removedButWatchedTitleStillMaySeedButIsNotSuggested() {
        val p = profile(t("tt-a") { it.copy(stremioSeen = true, stremioRemoved = true) })
        assertTrue(p.isExcluded("tt-a"))
        assertFalse(p.isBlockedSeed("tt-a"))
    }

    @Test
    fun stremioCompletionSeparatesFinishedFromAbandoned() {
        val finished = profile(t("a") { it.copy(stremioSeen = true, stremioTimes = 1, stremioCompletion = 1f) }).affinity(listOf("a"))
        val abandoned = profile(t("a") { it.copy(stremioSeen = true, stremioCompletion = 0.05f) }).affinity(listOf("a"))
        assertTrue(finished > abandoned)
    }

    @Test
    fun seedOrderFollowsAffinity() {
        val p = profile(
            t("loved") { it.copy(rating = 9, lastWatched = now - 200 * day) },
            t("meh") { it.copy(rating = 6, lastWatched = now - day) }
        )
        val order = listOf("meh" to now - day, "unknown" to now - 2 * day, "loved" to now - 200 * day)
            .sortedByDescending { (id, last) -> p.affinity(listOf(id), last) }.map { it.first }
        assertEquals(listOf("loved", "meh", "unknown"), order)
    }

    @Test
    fun genreWeightsCountRatingsOnceAndVerdictsWithoutRatings() {
        val p = profile(
            TitleSignal(ids = listOf("tt1", "tmdb:1"), title = "One", type = "movie", rating = 10, genres = listOf("science-fiction")),
            tastes = mapOf(
                "tt1" to TasteEntry("tt1", "movie", "One", Taste.LOVE, listOf("science-fiction")),
                "tmdb:1" to TasteEntry("tmdb:1", "movie", "One", Taste.LOVE, listOf("science-fiction")),
                "tt2" to TasteEntry("tt2", "movie", "Two", Taste.DISLIKE, listOf("horror"))
            )
        )
        val w = p.genreWeights()
        assertEquals(4.5, w["science fiction"]!!, 1e-9)
        assertEquals(-1.0, w["horror"]!!, 1e-9)
        val ids = GenreIds.toIdWeights(w)
        assertEquals(4.5, ids[878]!!, 1e-9)
    }

    @Test
    fun verdictRatingMappingRoundTrips() {
        assertEquals(10, TasteProfile.ratingFor(Taste.LOVE))
        assertEquals(8, TasteProfile.ratingFor(Taste.LIKE))
        assertEquals(2, TasteProfile.ratingFor(Taste.DISLIKE))
        assertEquals(Taste.LOVE, TasteProfile.tasteFor(9))
        assertEquals(Taste.LOVE, TasteProfile.tasteFor(10))
        assertEquals(Taste.LIKE, TasteProfile.tasteFor(7))
        assertEquals(Taste.LIKE, TasteProfile.tasteFor(8))
        assertEquals(Taste.DISLIKE, TasteProfile.tasteFor(3))
        assertEquals(null, TasteProfile.tasteFor(5))
    }

    @Test
    fun exclusionKeyIgnoresPlaysButTracksNewExclusions() {
        val a = profile(t("tt1") { it.copy(plays = 1) }).exclusionKey
        val b = profile(t("tt1") { it.copy(plays = 5, lastWatched = now) }).exclusionKey
        val c = profile(t("tt1") { it.copy(rating = 1) }).exclusionKey
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test
    fun tmdbAliasesAndTasteVerdictsUseTheCandidateMediaType() {
        val p = profile(
            TitleSignal(ids = listOf("tmdb:5", "tt-movie"), type = "movie", rating = 2),
            TitleSignal(ids = listOf("tmdb:5", "tt-series"), type = "series", rating = 8),
            tastes = mapOf("tmdb:5" to TasteEntry("tmdb:5", "movie", "Movie", Taste.DISLIKE))
        )
        assertTrue(p.isExcludedForType("movie", "tmdb:5"))
        assertFalse(p.isExcludedForType("series", "tmdb:5"))
    }
}
