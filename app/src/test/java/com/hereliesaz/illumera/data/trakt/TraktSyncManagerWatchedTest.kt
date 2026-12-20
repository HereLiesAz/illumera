package com.hereliesaz.illumera.data.trakt

import android.content.Context
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.model.trakt.TraktMovie
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.model.trakt.TraktSyncResponse
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedMovie
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class TraktSyncManagerWatchedTest {
    private lateinit var api: TraktSyncApiService
    private lateinit var auth: TraktAuthManager
    private lateinit var dao: AddonDao
    private lateinit var outbox: TraktHistoryOutbox
    private lateinit var manager: TraktSyncManager

    private val watchedLocal = WatchHistoryEntity(
        id = "tt1", title = "Film", poster = null, position = 0L, duration = 0L,
        lastWatched = 1_700_000_000_000L, type = "movie", watched = true, scrobbled = true
    )

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("trakt_history_outbox", Context.MODE_PRIVATE).edit().clear().commit()
        api = mockk()
        auth = mockk()
        dao = mockk(relaxed = true)
        val profiles = mockk<ProfileConfigurationManager>()
        every { profiles.getLastActiveProfileId() } returns 1
        every { auth.getAccessToken() } returns "token"
        outbox = TraktHistoryOutbox(context)
        manager = TraktSyncManager(
            api, auth, dao, profiles, TraktWatchlistPendingStore(context), outbox, mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), TraktPendingChangeStore(context)
        )
        coEvery { dao.getAllWatchHistoryOnce() } returns listOf(watchedLocal)
        coEvery { dao.getSeriesNextUp(any(), any()) } returns null
    }

    private fun ok() = Response.success(TraktSyncResponse(null, null, null, null))
    private fun err(code: Int) = Response.error<TraktSyncResponse>(code, "".toResponseBody(null))

    @Test
    fun failedPushStaysInOutboxThenClearsWhenTraktAccepts() = runTest {
        coEvery { api.addToHistory(any()) } returns err(500) andThen ok()

        assertFalse(manager.pushMovieWatched("tt1", 1_700_000_000_000L))
        assertEquals(1, outbox.pending(1).size)
        assertEquals(TraktHistoryOutbox.Op.ADD, outbox.pending(1).single().op)

        manager.drainHistoryOutbox(1)
        assertTrue(outbox.pending(1).isEmpty())
        coVerify(exactly = 2) {
            api.addToHistory(match { it.movies?.single()?.watchedAt == "2023-11-14T22:13:20Z" })
        }
    }

    @Test
    fun reverseSyncRequeuesLocalWatchedInsteadOfDeleting() = runTest {
        coEvery { api.getWatchedMovies() } returns Response.success(emptyList())
        coEvery { api.getWatchedShows() } returns Response.success(emptyList())
        coEvery { api.addToHistory(any()) } returns err(500)

        manager.syncSeriesNextUp()

        coVerify(exactly = 0) { dao.deleteHistoryItem(any()) }
        assertEquals(listOf("tt1"), outbox.pending(1).map { it.id })
    }

    @Test
    fun rateLimitedWatchedFetchSkipsReverseStep() = runTest {
        val limited = Response.error<List<TraktWatchedMovie>>(
            429, "".toResponseBody(null)
        )
        coEvery { api.getWatchedMovies() } returns limited
        coEvery { api.getWatchedShows() } returns Response.success(emptyList())

        manager.syncSeriesNextUp()

        assertTrue(outbox.pending(1).isEmpty())
        coVerify(exactly = 0) { dao.deleteHistoryItem(any()) }
    }

    @Test
    fun movieAlreadyOnTraktIsNotRequeued() = runTest {
        val onTrakt = TraktWatchedMovie(TraktMovie(title = "Film", year = null, ids = TraktIds(imdb = "tt1")), lastWatchedAt = "2024-01-01T00:00:00Z")
        coEvery { api.getWatchedMovies() } returns Response.success(listOf(onTrakt))
        coEvery { api.getWatchedShows() } returns Response.success(emptyList())

        manager.syncSeriesNextUp()

        assertTrue(outbox.pending(1).isEmpty())
    }

    @Test
    fun explicitUnwatchOverridesQueuedWatch() = runTest {
        coEvery { api.addToHistory(any()) } returns err(500)
        coEvery { api.removeFromHistory(any()) } returns err(500)
        manager.pushMovieWatched("tt1")
        manager.pushMovieUnwatched("tt1")
        assertEquals(TraktHistoryOutbox.Op.REMOVE, outbox.pending(1).single().op)
    }

    @Test
    fun anInFlightAddResponseDoesNotWipeANewerQueuedRemove() = runTest {
        coEvery { api.addToHistory(any()) } coAnswers {
            // While the ADD is on the wire the viewer marks the movie unwatched (queued).
            outbox.mark(1, "tt1", TraktHistoryOutbox.Op.REMOVE, atMs = 2_000_000_000_000L)
            ok()
        }
        manager.pushMovieWatched("tt1", 1_700_000_000_000L)

        val pending = outbox.pending(1).single()
        assertEquals(TraktHistoryOutbox.Op.REMOVE, pending.op)
        assertEquals(2_000_000_000_000L, pending.atMs)
    }

    @Test
    fun outboxClearIfUnchangedMatchesOpAndTimestamp() {
        outbox.mark(1, "tt1", TraktHistoryOutbox.Op.ADD, 10L)
        outbox.clearIfUnchanged(1, "tt1", TraktHistoryOutbox.Op.REMOVE, 10L)
        outbox.clearIfUnchanged(1, "tt1", TraktHistoryOutbox.Op.ADD, 9L)
        assertEquals(1, outbox.pending(1).size)
        outbox.clearIfUnchanged(1, "tt1", TraktHistoryOutbox.Op.ADD, 10L)
        assertTrue(outbox.pending(1).isEmpty())
    }

    @Test
    fun requeueingAnOlderSendKeepsTheNewerQueuedChange() {
        outbox.mark(1, "tt1", TraktHistoryOutbox.Op.REMOVE, 50L)
        outbox.markUnlessNewer(1, "tt1", TraktHistoryOutbox.Op.ADD, 10L)
        assertEquals(TraktHistoryOutbox.Op.REMOVE, outbox.pending(1).single().op)
    }
}
