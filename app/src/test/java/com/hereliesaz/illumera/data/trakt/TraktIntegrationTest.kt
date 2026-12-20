package com.hereliesaz.illumera.data.trakt

import android.content.Context
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.model.trakt.TraktSyncResponse
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class TraktIntegrationTest {
    private lateinit var api: TraktSyncApiService
    private lateinit var sync: TraktSyncManager
    private lateinit var auth: TraktAuthManager
    private lateinit var pending: TraktPendingChangeStore
    private lateinit var outbox: TraktHistoryOutbox
    private lateinit var watchlistPending: TraktWatchlistPendingStore
    private lateinit var hidden: com.hereliesaz.illumera.data.taste.HiddenTitlesStore
    private lateinit var integration: TraktIntegration

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        listOf("trakt_pending_changes", "trakt_history_outbox", "trakt_watchlist_pending").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        api = mockk()
        sync = mockk(relaxed = true)
        auth = mockk()
        every { auth.getAccessToken() } returns "token"
        val profiles = mockk<ProfileConfigurationManager>()
        every { profiles.getLastActiveProfileId() } returns 1
        pending = TraktPendingChangeStore(context)
        outbox = TraktHistoryOutbox(context)
        watchlistPending = TraktWatchlistPendingStore(context)
        hidden = mockk(relaxed = true)
        integration = TraktIntegration(sync, auth, api, profiles, outbox, watchlistPending, pending, hidden)
    }

    private fun ok() = Response.success(TraktSyncResponse(null, null, null, null))
    private fun err(code: Int) = Response.error<TraktSyncResponse>(code, "".toResponseBody(null))

    @Test
    fun collectionChangeStaysQueuedUntilTraktAccepts() = runTest {
        coEvery { sync.pushAddToCollection("tt1", "movie") } returns false andThen true

        assertFalse(integration.setInCollection("tt1", "movie", true))
        assertEquals(1, pending.pending(1, TraktPendingChangeStore.Kind.COLLECTION).size)

        integration.drainPending()
        assertTrue(pending.pending(1).isEmpty())
    }

    @Test
    fun laterCollectionChangeReplacesQueuedOne() = runTest {
        coEvery { sync.pushAddToCollection(any(), any()) } returns false
        coEvery { sync.pushRemoveFromCollection(any(), any()) } returns false

        integration.setInCollection("tt1", "movie", true)
        integration.setInCollection("tt1", "movie", false)

        val queued = pending.pending(1)
        assertEquals(1, queued.size)
        assertEquals(TraktPendingChangeStore.Op.REMOVE, queued.single().op)
    }

    @Test
    fun dislikeHidesOnlyTheRecommendationsSection() = runTest {
        val section = slot<String>()
        coEvery { api.addHiddenItems(capture(section), any()) } returns ok()

        assertTrue(integration.setHiddenFromRecommendations("tt1", "movie", true))

        assertEquals("recommendations", section.captured)
        assertTrue(pending.pending(1).isEmpty())
    }

    @Test
    fun failedHiddenPushIsQueuedAndExposedToReaders() = runTest {
        coEvery { api.addHiddenItems(any(), any()) } returns err(500)

        assertFalse(integration.setHiddenFromRecommendations("tt1", "series", true))

        assertEquals(setOf("tt1"), integration.pendingHiddenIds(1))
    }

    @Test
    fun titlesTraktCannotIdentifyAreNeverQueued() = runTest {
        assertFalse(integration.setHiddenFromRecommendations("kitsu:1", "series", true))
        assertFalse(integration.setInCollection("kitsu:1", "series", true))
        assertTrue(pending.pending(1).isEmpty())
        coVerify(exactly = 0) { api.addHiddenItems(any(), any<TraktSyncRequest>()) }
    }

    @Test
    fun queuedPlaybackDeleteIsRetriedByDrainAndClearedOnSuccess() = runTest {
        pending.mark(1, TraktPendingChangeStore.Kind.PLAYBACK_DELETE, "tt1:1:2", "playback", TraktPendingChangeStore.Op.REMOVE)
        coEvery { sync.retryPlaybackDelete("tt1:1:2") } returns false andThen true

        integration.drainPending()
        assertEquals(1, pending.pending(1, TraktPendingChangeStore.Kind.PLAYBACK_DELETE).size)

        integration.drainPending()
        assertTrue(pending.pending(1).isEmpty())
    }

    @Test
    fun playbackDeleteQueueIsClearedWithTheRestOnDisconnect() {
        pending.mark(1, TraktPendingChangeStore.Kind.PLAYBACK_DELETE, "tt1", "playback", TraktPendingChangeStore.Op.REMOVE)
        integration.clearDerivedState(1)
        assertTrue(pending.pending(1).isEmpty())
    }

    @Test
    fun nothingIsQueuedWhenTraktIsNotConnected() = runTest {
        every { auth.getAccessToken() } returns null
        assertFalse(integration.setHiddenFromRecommendations("tt1", "movie", true))
        assertTrue(pending.pending(1).isEmpty())
    }

    @Test
    fun clearDerivedStateDropsEveryQueueOfThatProfileOnly() {
        pending.mark(1, TraktPendingChangeStore.Kind.HIDDEN, "tt1", "movie", TraktPendingChangeStore.Op.ADD)
        pending.mark(2, TraktPendingChangeStore.Kind.HIDDEN, "tt2", "movie", TraktPendingChangeStore.Op.ADD)
        outbox.mark(1, "tt1", TraktHistoryOutbox.Op.ADD)
        outbox.mark(2, "tt2", TraktHistoryOutbox.Op.ADD)
        watchlistPending.mark(1, "tt1", "movie", TraktWatchlistPendingStore.Op.ADD)

        integration.clearDerivedState(1)

        assertTrue(pending.pending(1).isEmpty())
        assertTrue(outbox.pending(1).isEmpty())
        assertTrue(watchlistPending.pending(1).isEmpty())
        assertEquals(1, pending.pending(2).size)
        assertEquals(1, outbox.pending(2).size)
        assertNull(integration.status.value.lastSuccessAtMs)
    }

    @Test
    fun recordSyncKeepsLastSuccessWhenALaterSyncFails() {
        integration.recordSync(null)
        val at = integration.status.value.lastSuccessAtMs
        integration.recordSync("Trakt history: timeout")
        assertEquals(at, integration.status.value.lastSuccessAtMs)
        assertEquals("Trakt history: timeout", integration.status.value.lastError)
    }

    @Test
    fun unhideQueuesAndSendsRecommendationsRemoval() = runTest {
        val section = slot<String>()
        coEvery { api.removeHiddenItems(capture(section), any()) } returns err(500)

        assertTrue(integration.unhideTitle(listOf("tt1", "tmdb:5"), "movie"))

        assertEquals("recommendations", section.captured)
        // The failed removal stays queued so a Trakt-hidden import never re-hides the title.
        assertTrue(integration.pendingHiddenIds(1).containsAll(listOf("tt1", "tmdb:5")))
        assertEquals(TraktPendingChangeStore.Op.REMOVE, pending.pending(1).first().op)
    }

    @Test
    fun aDislikeAndAHideOfTheSameTitleKeepSeparateQueuedChanges() = runTest {
        coEvery { api.addHiddenItems(any(), any()) } returns err(500)
        coEvery { api.removeHiddenItems(any(), any()) } returns err(500)

        integration.setHiddenFromRecommendations("tt1", "movie", true) // Dislike
        integration.unhideTitle(listOf("tt1"), "movie")                // Library Unhide

        val queued = pending.pending(1).associateBy { it.kind }
        assertEquals(TraktPendingChangeStore.Op.ADD, queued.getValue(TraktPendingChangeStore.Kind.HIDDEN_DISLIKE).op)
        assertEquals(TraktPendingChangeStore.Op.REMOVE, queued.getValue(TraktPendingChangeStore.Kind.HIDDEN).op)
    }

    @Test
    fun drainResendsAQueuedDislikeHide() = runTest {
        coEvery { api.addHiddenItems(any(), any()) } returns err(500) andThen ok()
        integration.setHiddenFromRecommendations("tt1", "movie", true)
        assertEquals(1, pending.pending(1, TraktPendingChangeStore.Kind.HIDDEN_DISLIKE).size)

        integration.drainPending()
        assertTrue(pending.pending(1).isEmpty())
    }

    @Test
    fun unhidingADislikedTitleNeverTouchesTheAccount() = runTest {
        assertFalse(integration.unhideTitle(listOf("tt1"), "movie", disliked = true))
        assertTrue(pending.pending(1).isEmpty())
        coVerify(exactly = 0) { api.removeHiddenItems(any(), any<TraktSyncRequest>()) }
    }
}
