package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.model.trakt.TraktMovie
import com.hereliesaz.illumera.data.model.trakt.TraktPlaybackEpisode
import com.hereliesaz.illumera.data.model.trakt.TraktPlaybackItem
import com.hereliesaz.illumera.data.model.trakt.TraktShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktPlaybackImportTest {
    private fun movie(progress: Float, runtime: Int?) = TraktPlaybackItem(
        1L, progress, "movie", null,
        TraktMovie("Film", 2020, TraktIds(imdb = "tt1"), runtime = runtime), null, null
    )

    private fun episode(progress: Float, runtime: Int?) = TraktPlaybackItem(
        2L, progress, "episode", null, null,
        TraktShow("Show", 2020, TraktIds(imdb = "tt2")), TraktPlaybackEpisode(2, 3, "Ep", runtime = runtime)
    )

    private fun row(id: String, last: Long, watched: Boolean = false, position: Long = 1_000_000L) =
        WatchHistoryEntity(id, "t", null, position = position, duration = 6_000_000L, lastWatched = last,
            type = "movie", watched = watched)

    @Test
    fun convertsPercentAndRuntimeToMilliseconds() {
        assertEquals(1_800_000L to 7_200_000L, traktPlaybackPosition(25f, 120))
    }

    @Test
    fun noRuntimeOrFinishedOrTinyProgressImportsNothing() {
        assertNull(traktPlaybackPosition(25f, null))
        assertNull(traktPlaybackPosition(25f, 0))
        assertNull(traktPlaybackPosition(96f, 120))
        assertNull(traktPlaybackPosition(0.01f, 120)) // under the 5 s floor
        assertNull(traktPlaybackPosition(Float.NaN, 120))
    }

    @Test
    fun buildsMovieAndEpisodeRows() {
        val m = traktPlaybackEntry(movie(50f, 100), 10L)!!
        assertEquals("tt1", m.entity.id)
        assertEquals(3_000_000L, m.entity.position)
        assertEquals(6_000_000L, m.entity.duration)
        assertEquals(false, m.entity.watched); assertTrue(m.entity.scrobbled)
        val e = traktPlaybackEntry(episode(50f, 40), 10L)!!
        assertEquals("tt2:2:3", e.entity.id); assertEquals("series", e.entity.type); assertEquals("tt2", e.entity.seriesId)
        assertNull(traktPlaybackEntry(movie(50f, null), 10L))
    }

    @Test
    fun mergeNeverOverwritesNewerLocalWatchedBlockedOrUnwatchedRows() {
        val incoming = traktPlaybackEntry(movie(50f, 100), 1_000L)!!
        // New row.
        assertEquals(1, mergeTraktPlayback(emptyList(), listOf(incoming), emptySet(), emptyMap()).size)
        // Local touched after the remote pause keeps its own position.
        assertTrue(mergeTraktPlayback(listOf(row("tt1", 2_000L)), listOf(incoming), emptySet(), emptyMap()).isEmpty())
        // Watched is monotonic.
        assertTrue(mergeTraktPlayback(listOf(row("tt1", 500L, watched = true)), listOf(incoming), emptySet(), emptyMap()).isEmpty())
        // Being deleted / dismissed here.
        assertTrue(mergeTraktPlayback(emptyList(), listOf(incoming), setOf("tt1"), emptyMap()).isEmpty())
        // Unwatched/removed here after the remote pause.
        assertTrue(mergeTraktPlayback(emptyList(), listOf(incoming), emptySet(), mapOf("tt1" to 1_500L)).isEmpty())
        // Older local progress is replaced by the remote position.
        val merged = mergeTraktPlayback(listOf(row("tt1", 500L)), listOf(incoming), emptySet(), emptyMap())
        assertEquals(3_000_000L, merged.single().position)
        assertNotNull(merged.single().lastWatched)
        assertEquals(1_000L, merged.single().lastWatched)
    }
}
