package com.hereliesaz.illumera.data.taste

import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.player.PlaybackTrackSelectionStore
import com.hereliesaz.illumera.data.player.SourceSelectionStore
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.trakt.TraktSyncManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class TitleRemovalServiceTest {
    private val dao = mockk<AddonDao>(relaxed = true)
    private val trakt = mockk<TraktSyncManager>(relaxed = true)
    private val sources = mockk<SourceSelectionStore>(relaxed = true)
    private val tracks = mockk<PlaybackTrackSelectionStore>(relaxed = true)
    private val profiles = mockk<ProfileConfigurationManager>(relaxed = true)
    private val dismissals = mockk<ContinueWatchingDismissals>(relaxed = true)
    private val hidden = mockk<HiddenTitlesStore>(relaxed = true)
    private lateinit var service: TitleRemovalService

    @Before
    fun setUp() {
        coEvery { profiles.withActiveProfileRuntime<Any?>(any(), any()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }
        service = TitleRemovalService(dao, trakt, sources, tracks, profiles, dismissals, hidden)
    }

    @Test
    fun removingFromContinueWatchingKeepsWatchedEpisodesAndDismisses() = runTest {
        coEvery { dao.getSeriesEpisodeHistory("tt1:%") } returns listOf(
            row("tt1:1:1", watched = true, scrobbled = true),
            row("tt1:1:2", watched = false, scrobbled = true),
        )

        service.removeFromContinueWatching(1, "tt1", "series", setOf("tt1"), traktAvailable = true)

        coVerify { dao.deleteHistoryItem("tt1:1:2") }
        coVerify(exactly = 0) { dao.deleteHistoryItem("tt1:1:1") }
        coVerify { dao.deleteSeriesNextUp(1, "tt1") }
        coVerify { trakt.deletePlaybackFromTrakt("tt1:1:2") }
        coVerify(exactly = 0) { trakt.pushSeriesEpisodesWatched(any(), any(), any()) }
        verify { dismissals.dismiss(match { "tt1" in it }, any()) }
        coVerify { profiles.saveActiveRuntimeState() }
    }

    @Test
    fun forgettingASeriesClearsEverythingIncludingTraktWatchedMarks() = runTest {
        coEvery { dao.getSeriesEpisodeHistory("tt1:%") } returns listOf(
            row("tt1:1:1", watched = true, scrobbled = true),
            row("tt1:1:2", watched = false, scrobbled = true),
        )

        service.forget(1, "tt1", "series", traktAvailable = true)

        coVerify { trakt.removeFromWatchlist(1, "tt1", "series", true) }
        coVerify { dao.deleteSeriesHistory("tt1:%") }
        coVerify { dao.deleteSeriesNextUp(1, "tt1") }
        verify { sources.clearSelectionsForPrefix("tt1") }
        verify { tracks.clearSelectionsForPrefix("tt1") }
        coVerify { trakt.deletePlaybackFromTrakt("tt1:1:1") }
        coVerify { trakt.pushSeriesEpisodesWatched("tt1", listOf(1 to 1), false, any()) }
        coVerify { profiles.saveActiveRuntimeState() }
    }

    @Test
    fun forgettingAMovieWithoutTraktStaysLocal() = runTest {
        coEvery { dao.getHistoryItem("tt9") } returns row("tt9", watched = true, scrobbled = false)

        service.forget(1, "tt9", "movie", traktAvailable = false)

        coVerify { trakt.removeFromWatchlist(1, "tt9", "movie", false) }
        coVerify { dao.deleteHistoryItem("tt9") }
        verify { sources.clearSelection("tt9") }
        coVerify(exactly = 0) { trakt.pushMovieUnwatched(any()) }
        coVerify(exactly = 0) { trakt.deletePlaybackFromTrakt(any()) }
    }

    @Test
    fun hidingDelegatesToTheStore() {
        service.hide(listOf("tt1", "tmdb:5"))
        verify { hidden.hide(listOf("tt1", "tmdb:5")) }
    }

    @Test
    fun parsesEpisodeIds() {
        assertEquals(2 to 5, TitleRemovalService.seasonEpisodeOf("tt1", "tt1:2:5"))
        assertEquals(1 to 3, TitleRemovalService.seasonEpisodeOf("kitsu:7", "kitsu:7:1:3"))
        assertNull(TitleRemovalService.seasonEpisodeOf("tt1", "tt2:2:5"))
        assertNull(TitleRemovalService.seasonEpisodeOf("tt1", "tt1"))
    }

    private fun row(id: String, watched: Boolean, scrobbled: Boolean) = WatchHistoryEntity(
        id = id, title = id, poster = null, position = 10, duration = 100, lastWatched = 1,
        type = if (id.count { it == ':' } >= 2) "series" else "movie", watched = watched, scrobbled = scrobbled
    )
}
