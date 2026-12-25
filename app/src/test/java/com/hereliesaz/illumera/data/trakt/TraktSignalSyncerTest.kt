package com.hereliesaz.illumera.data.trakt

import android.content.Context
import com.google.gson.Gson
import com.hereliesaz.illumera.data.model.trakt.TraktHiddenItem
import com.hereliesaz.illumera.data.model.trakt.TraktHistoryItem
import com.hereliesaz.illumera.data.model.trakt.TraktLastActivities
import com.hereliesaz.illumera.data.model.trakt.TraktRatingItem
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.model.trakt.TraktSyncResponse
import com.hereliesaz.illumera.data.recommend.TasteProfile
import com.hereliesaz.illumera.data.recommend.TraktSignalStore
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import com.hereliesaz.illumera.data.taste.HiddenTitlesStore
import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteEntry
import com.hereliesaz.illumera.data.taste.TasteStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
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
class TraktSignalSyncerTest {
    private lateinit var context: Context
    private lateinit var api: TraktSyncApiService
    private lateinit var store: TraktSignalStore
    private lateinit var taste: TasteStore
    private lateinit var outbox: TraktRatingOutbox
    private lateinit var settings: TraktRatingSettings
    private lateinit var auth: TraktAuthManager
    private lateinit var syncer: TraktSignalSyncer
    private lateinit var hiddenStore: HiddenTitlesStore
    private lateinit var pendingChanges: TraktPendingChangeStore
    private val gson = Gson()
    private val verdicts = MutableStateFlow<Map<String, TasteEntry>>(emptyMap())
    private val applied = mutableListOf<TasteStore.Change>()

    private val names = listOf(TraktSignalStore.PREFS, TraktRatingOutbox.PREFS, TraktRatingSettings.PREFS, "illumera_hidden_titles", "trakt_pending_changes")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        names.forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        api = mockk()
        auth = mockk()
        every { auth.getAccessToken() } returns "token"
        taste = mockk(relaxed = true)
        every { taste.entries } returns verdicts
        every { taste.setAll(any(), any()) } answers { applied += secondArg<List<TasteStore.Change>>() }
        store = TraktSignalStore(prefs(TraktSignalStore.PREFS), MutableStateFlow(1), CoroutineScope(Dispatchers.Unconfined))
        outbox = TraktRatingOutbox(prefs(TraktRatingOutbox.PREFS))
        settings = TraktRatingSettings(prefs(TraktRatingSettings.PREFS), MutableStateFlow(1), CoroutineScope(Dispatchers.Unconfined))
        hiddenStore = HiddenTitlesStore(prefs("illumera_hidden_titles"), MutableStateFlow(1), CoroutineScope(Dispatchers.Unconfined))
        pendingChanges = TraktPendingChangeStore(context)
        syncer = TraktSignalSyncer(api, store, taste, outbox, settings, auth, hiddenStore, pendingChanges)
    }

    @After
    fun tearDown() = names.forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }

    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private val movieRatingsJson = """
        [{"rated_at":"2024-01-01T00:00:00.000Z","rating":10,"type":"movie",
          "movie":{"title":"Heat","year":1995,"ids":{"trakt":1,"imdb":"tt0113277","tmdb":949},"genres":["action","crime"]}},
         {"rated_at":"2024-01-02T00:00:00.000Z","rating":3,"type":"movie",
          "movie":{"title":"Bad","year":2000,"ids":{"trakt":3,"imdb":"tt0000003","tmdb":3}}},
         {"rated_at":"2024-01-03T00:00:00.000Z","rating":5,"type":"movie",
          "movie":{"title":"Meh","year":2001,"ids":{"trakt":4,"imdb":"tt0000004","tmdb":4}}}]"""
    private val showRatingsJson = """
        [{"rated_at":"2024-02-01T00:00:00.000Z","rating":8,"type":"show",
          "show":{"title":"Dark","year":2017,"ids":{"trakt":2,"imdb":"tt5753856","tmdb":70523},"genres":["drama"]}}]"""

    private fun ratings(json: String) = gson.fromJson(json, Array<TraktRatingItem>::class.java).toList()
    private fun ok() = Response.success(TraktSyncResponse(null, null, null, null))

    private fun stubRatings(movies: String = movieRatingsJson, shows: String = showRatingsJson) {
        coEvery { api.getMovieRatings(any()) } returns Response.success(ratings(movies))
        coEvery { api.getShowRatings(any()) } returns Response.success(ratings(shows))
    }

    private fun activities(json: String) = gson.fromJson(json, TraktLastActivities::class.java)

    @Test
    fun ratingsFixtureIsStoredAndUpdatesVerdicts() = runTest {
        stubRatings()
        assertTrue(syncer.syncRatings(1))

        val s = store.snapshot()
        assertEquals(10, s.find("tmdb:949")!!.rating)
        assertEquals(3, s.find("tt0000003")!!.rating)
        assertEquals(5, s.find("tt0000004")!!.rating)
        assertEquals(8, s.find("tt5753856")!!.rating)
        assertEquals(listOf("action", "crime"), s.find("tt0113277")!!.genres)
        // >=9 Love, 7-8 Like, <=3 Dislike; 5 is neutral so no verdict.
        val byTitle = applied.associateBy { it.title }
        assertEquals(Taste.LOVE, byTitle["Heat"]!!.taste)
        assertEquals(Taste.DISLIKE, byTitle["Bad"]!!.taste)
        assertEquals(Taste.LIKE, byTitle["Dark"]!!.taste)
        assertNull(byTitle["Meh"])
        assertEquals(listOf("action", "crime"), byTitle["Heat"]!!.genres)
        assertTrue("tt0113277" in byTitle["Heat"]!!.ids && "tmdb:949" in byTitle["Heat"]!!.ids)
    }

    @Test
    fun aRatingRemovedOnTraktClearsItAndTheVerdictItProduced() = runTest {
        stubRatings()
        syncer.syncRatings(1)
        verdicts.value = mapOf("tt0113277" to TasteEntry("tt0113277", "movie", "Heat", Taste.LOVE))
        applied.clear()

        stubRatings(movies = "[]")
        syncer.syncRatings(1)

        assertNull(store.snapshot().find("tt0113277"))
        assertTrue(applied.any { it.title == "Heat" && it.taste == null })
    }

    @Test
    fun aTraktRatingBecomingNeutralClearsItsImportedVerdict() = runTest {
        val rated = """[{"rated_at":"2024-01-01T00:00:00.000Z","rating":3,"type":"movie","movie":{"title":"Bad","ids":{"imdb":"tt0000003"}}}]"""
        stubRatings(movies = rated, shows = "[]")
        syncer.syncRatings(1)
        verdicts.value = mapOf("tt0000003" to TasteEntry("tt0000003", "movie", "Bad", Taste.DISLIKE))
        applied.clear()

        val neutral = rated.replace("\"rating\":3", "\"rating\":5")
        stubRatings(movies = neutral, shows = "[]")
        syncer.syncRatings(1)

        assertTrue(applied.any { it.title == "Bad" && it.taste == null })
    }

    @Test
    fun aVerdictAlreadyMatchingTheRatingIsNotRewritten() = runTest {
        verdicts.value = mapOf("tt0113277" to TasteEntry("tt0113277", "movie", "Heat", Taste.LOVE))
        stubRatings()
        syncer.syncRatings(1)
        assertTrue(applied.none { it.title == "Heat" })
    }

    @Test
    fun pendingLocalRatingBeatsThePulledOne() = runTest {
        outbox.mark(1, "tt0113277", "movie", 2)
        stubRatings()
        syncer.syncRatings(1)
        assertNull(store.snapshot().find("tt0113277"))
        assertTrue(applied.none { it.title == "Heat" })
    }

    @Test
    fun lastActivitiesGatesEveryFetchAndSurvivesARestart() = runTest {
        stubRatings()
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHistory(any(), any(), any(), any()) } returns Response.success(emptyList())
        val a = activities("""{"movies":{"rated_at":"2024-03-01T00:00:00.000Z","watched_at":"2024-03-02T00:00:00.000Z"},
            "shows":{"rated_at":"2024-02-01T00:00:00.000Z"},"episodes":{"watched_at":"2024-03-03T00:00:00.000Z"}}""")

        assertTrue(syncer.syncChanged(1, a))
        assertTrue("same timestamps: nothing to fetch", !syncer.syncChanged(1, a))
        coVerify(exactly = 1) { api.getMovieRatings(any()) }
        coVerify(exactly = 1) { api.getHistory("movies", any(), any(), any()) }

        // A new process with the same stored cursors still doesn't refetch.
        val restarted = TraktSignalSyncer(api, store, taste, outbox, settings, auth, hiddenStore, pendingChanges)
        assertTrue(!restarted.syncChanged(1, a))

        val b = activities("""{"movies":{"rated_at":"2024-04-01T00:00:00.000Z","watched_at":"2024-03-02T00:00:00.000Z"},
            "shows":{"rated_at":"2024-02-01T00:00:00.000Z"},"episodes":{"watched_at":"2024-03-03T00:00:00.000Z"}}""")
        assertTrue(syncer.syncChanged(1, b))
        coVerify(exactly = 2) { api.getMovieRatings(any()) }
        coVerify(exactly = 1) { api.getHistory("movies", any(), any(), any()) }
    }

    @Test
    fun aFailedFetchDoesNotAdvanceTheCursor() = runTest {
        coEvery { api.getMovieRatings(any()) } returns Response.error(500, "".toResponseBody("text/plain".toMediaType()))
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        val a = activities("""{"movies":{"rated_at":"2024-03-01T00:00:00.000Z"}}""")
        assertTrue(syncer.syncChanged(1, a))
        assertNull(store.snapshot().cursors[TraktSignalSyncer.CUR_RATINGS])
        assertTrue(syncer.syncChanged(1, a)) // retried
    }

    @Test
    fun hiddenFixtureFillsSectionsAndExcludes() = runTest {
        val recs = gson.fromJson(
            """[{"hidden_at":"2024-01-01T00:00:00.000Z","type":"movie","movie":{"title":"Nope","ids":{"imdb":"tt0000009","tmdb":9}}}]""",
            Array<TraktHiddenItem>::class.java
        ).toList()
        val dropped = gson.fromJson(
            """[{"hidden_at":"2024-01-01T00:00:00.000Z","type":"show","show":{"title":"Quit","ids":{"imdb":"tt0000010","tmdb":10}}}]""",
            Array<TraktHiddenItem>::class.java
        ).toList()
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHidden("recommendations", "movie", any(), any()) } returns Response.success(recs)
        coEvery { api.getHidden("dropped", "show", any(), any()) } returns Response.success(dropped)

        assertTrue(syncer.syncHidden(1))

        val s = store.snapshot()
        assertEquals(setOf("recommendations"), s.find("tt0000009")!!.hidden)
        assertEquals(setOf("dropped"), s.find("tmdb:10")!!.hidden)
        val profile = TasteProfile(s, emptyMap(), 0)
        assertTrue(profile.isExcluded("tmdb:9"))
        assertTrue(profile.isExcluded("tt0000010"))
        assertTrue(profile.isBlockedSeed("tt0000010"))
    }

    @Test
    fun anUnsupportedHiddenSectionReadsAsEmptyButAServerErrorDoesNot() = runTest {
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHidden("calendar", any(), any(), any()) } returns
            Response.error(422, "".toResponseBody("text/plain".toMediaType()))
        assertTrue(syncer.syncHidden(1))
        coEvery { api.getHidden("calendar", any(), any(), any()) } returns
            Response.error(503, "".toResponseBody("text/plain".toMediaType()))
        assertTrue(!syncer.syncHidden(1))
    }

    /** Recommendations drives the app's own hides, so no error there may read as "nothing hidden". */
    @Test
    fun anUnreadableRecommendationsSectionNeverCountsAsSynced() = runTest {
        coEvery { api.getHidden("recommendations", any(), any(), any()) } returns
            Response.error(422, "".toResponseBody("text/plain".toMediaType()))
        assertTrue(!syncer.syncHidden(1))
    }

    @Test
    fun historyIsPagedKeepsFirstAndLastWatchedAndContinuesFromItsCursor() = runTest {
        fun items(json: String) = gson.fromJson(json, Array<TraktHistoryItem>::class.java).toList()
        val page1 = items("""[{"id":1,"watched_at":"2024-05-02T00:00:00.000Z","type":"movie","movie":{"title":"Heat","ids":{"imdb":"tt1","tmdb":1}}}]""")
        val page2 = items("""[{"id":2,"watched_at":"2023-01-02T00:00:00.000Z","type":"movie","movie":{"title":"Heat","ids":{"imdb":"tt1","tmdb":1}}}]""")
        val headers = Headers.headersOf("X-Pagination-Page-Count", "2")
        coEvery { api.getHistory("movies", null, 1, any()) } returns Response.success(page1, headers)
        coEvery { api.getHistory("movies", null, 2, any()) } returns Response.success(page2, headers)
        val episodes = items("""[{"id":3,"watched_at":"2024-05-03T00:00:00.000Z","type":"episode","show":{"title":"Dark","ids":{"imdb":"tt2","tmdb":2}},"episode":{"season":1,"number":1}}]""")
        coEvery { api.getHistory("episodes", null, any(), any()) } returns Response.success(episodes)

        assertTrue(syncer.syncHistory(1))

        val heat = store.snapshot().find("tt1")!!
        assertEquals(java.time.Instant.parse("2023-01-02T00:00:00Z").toEpochMilli(), heat.firstWatched)
        assertEquals(java.time.Instant.parse("2024-05-02T00:00:00Z").toEpochMilli(), heat.lastWatched)
        assertEquals("series", store.snapshot().find("tmdb:2")!!.type)
        assertEquals("2024-05-02T00:00:00.000Z", store.snapshot().cursors[TraktSignalSyncer.CUR_HIST_MOVIES])

        // The next run asks only for what is newer than the cursor.
        coEvery { api.getHistory("movies", "2024-05-02T00:00:00.000Z", any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHistory("episodes", "2024-05-03T00:00:00.000Z", any(), any()) } returns Response.success(emptyList())
        assertTrue(syncer.syncHistory(1))
        coVerify { api.getHistory("movies", "2024-05-02T00:00:00.000Z", 1, any()) }
        assertEquals(heat.firstWatched, store.snapshot().find("tt1")!!.firstWatched)
    }

    // ── Write-back ──

    @Test
    fun loveLikeDislikeAreSentAs10_8_2() = runTest {
        val body = slot<TraktSyncRequest>()
        coEvery { api.addRatings(capture(body)) } returns ok()
        for ((verdict, rating) in listOf(Taste.LOVE to 10, Taste.LIKE to 8, Taste.DISLIKE to 2)) {
            syncer.pushVerdict(1, listOf("tt1", "tmdb:1"), "movie", "One", verdict)
            val sent = body.captured.movies!!.single()
            assertEquals(rating, sent.rating)
            assertEquals("tt1", sent.ids.imdb)
        }
        assertTrue(outbox.pending(1).isEmpty())
        assertEquals(2, store.snapshot().find("tt1")!!.rating)
    }

    @Test
    fun clearingAVerdictRemovesTheRatingOnTrakt() = runTest {
        coEvery { api.removeRatings(any()) } returns ok()
        syncer.pushVerdict(1, listOf("tt5"), "series", "Show", null)
        coVerify { api.removeRatings(match { it.shows!!.single().ids.imdb == "tt5" }) }
        assertTrue(outbox.pending(1).isEmpty())
        assertNull(store.snapshot().find("tt5")?.rating)
    }

    @Test
    fun aFailedWriteStaysQueuedAndIsRetriedAndLatestChangeWins() = runTest {
        coEvery { api.addRatings(any()) } returns Response.error(503, "".toResponseBody("text/plain".toMediaType()))
        coEvery { api.removeRatings(any()) } returns Response.error(503, "".toResponseBody("text/plain".toMediaType()))
        syncer.pushVerdict(1, listOf("tt1"), "movie", "One", Taste.LOVE)
        assertEquals(listOf(10), outbox.pending(1).map { it.rating })
        syncer.pushVerdict(1, listOf("tt1"), "movie", "One", null)
        assertEquals(listOf<Int?>(null), outbox.pending(1).map { it.rating })

        coEvery { api.removeRatings(any()) } returns ok()
        syncer.drainOutbox(1)
        assertTrue(outbox.pending(1).isEmpty())
        coVerify { api.removeRatings(any()) }
    }

    @Test
    fun aRequestThatThrowsStaysQueued() = runTest {
        coEvery { api.addRatings(any()) } throws java.io.IOException("offline")
        syncer.pushVerdict(1, listOf("tt1"), "movie", "One", Taste.LIKE)
        assertEquals(1, outbox.pending(1).size)
    }

    @Test
    fun writeBackIsOnByDefaultCanBeTurnedOffAndNeedsAConnection() = runTest {
        assertTrue(settings.isEnabled(1))
        coEvery { api.addRatings(any()) } returns ok()

        settings.setEnabled(false)
        syncer.pushVerdict(1, listOf("tt1"), "movie", "One", Taste.LOVE)
        coVerify(exactly = 0) { api.addRatings(any()) }
        assertEquals("the verdict still counts locally", 10, store.snapshot().find("tt1")!!.rating)

        settings.setEnabled(true)
        every { auth.getAccessToken() } returns null
        syncer.pushVerdict(1, listOf("tt2"), "movie", "Two", Taste.LOVE)
        coVerify(exactly = 0) { api.addRatings(any()) }
    }

    @Test
    fun verdictsSetBeforeConnectingAreQueuedOnFirstRatingsSync() = runTest {
        verdicts.value = mapOf(
            "tt7" to TasteEntry("tt7", "movie", "Seven", Taste.LIKE),
            "tmdb:7" to TasteEntry("tmdb:7", "movie", "Seven", Taste.LIKE)
        )
        stubRatings()
        coEvery { api.addRatings(any()) } returns ok()
        syncer.syncRatings(1)
        coVerify(exactly = 1) { api.addRatings(match { it.movies!!.single().rating == 8 && it.movies!!.single().ids.imdb == "tt7" }) }
    }

    private fun recsJson(vararg imdb: String) = gson.fromJson(
        imdb.joinToString(prefix = "[", postfix = "]") {
            """{"hidden_at":"2024-01-01T00:00:00.000Z","type":"movie","movie":{"title":"T$it","ids":{"imdb":"$it"}}}"""
        },
        Array<TraktHiddenItem>::class.java
    ).toList()

    private fun stubRecs(vararg imdb: String) {
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHidden("recommendations", "movie", any(), any()) } returns Response.success(recsJson(*imdb))
    }

    @Test
    fun aTitleHiddenOnTraktIsHiddenInTheAppAndUnhiddenWhenTraktDropsIt() = runTest {
        stubRecs("tt0000042")
        assertTrue(syncer.syncHidden(1))
        assertTrue(hiddenStore.ids.value.contains("tt0000042"))

        stubRecs()
        assertTrue(syncer.syncHidden(1))
        assertTrue(hiddenStore.ids.value.isEmpty())
    }

    @Test
    fun aLocalOnlyHideSurvivesATraktSync() = runTest {
        hiddenStore.hide(listOf("tt0000050"), "movie", "Mine")
        stubRecs()
        assertTrue(syncer.syncHidden(1))
        assertTrue(hiddenStore.ids.value.contains("tt0000050"))
    }

    @Test
    fun aQueuedHideChangeIsNotUndoneBySync() = runTest {
        hiddenStore.hide(listOf("tt0000060"), "movie", "Sent", synced = true)
        pendingChanges.mark(1, TraktPendingChangeStore.Kind.HIDDEN, "tt0000060", "movie", TraktPendingChangeStore.Op.ADD)
        stubRecs()
        assertTrue(syncer.syncHidden(1))
        assertTrue(hiddenStore.ids.value.contains("tt0000060"))
        // A queued un-hide stays un-hidden even though Trakt still lists it.
        pendingChanges.mark(1, TraktPendingChangeStore.Kind.HIDDEN, "tt0000061", "movie", TraktPendingChangeStore.Op.REMOVE)
        stubRecs("tt0000061")
        assertTrue(syncer.syncHidden(1))
        assertTrue(!hiddenStore.ids.value.contains("tt0000061"))
    }

    @Test
    fun anUnreadableRecommendationsListDoesNotUnhideAnything() = runTest {
        stubRecs("tt0000070")
        syncer.syncHidden(1)
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHidden("recommendations", "movie", any(), any()) } returns
            Response.error(403, "".toResponseBody("text/plain".toMediaType()))
        assertFalse("an incomplete recommendations read must be retried", syncer.syncHidden(1))
        assertTrue(hiddenStore.ids.value.contains("tt0000070"))
    }

    private fun status(code: Int) = Response.error<TraktSyncResponse>(code, "".toResponseBody("text/plain".toMediaType()))

    @Test
    fun acknowledgingAnOlderRatingDoesNotClearANewerOutboxEntry() {
        outbox.mark(1, "tt1", "movie", 8, 1_000L)
        val acknowledged = outbox.pending(1).single()
        outbox.mark(1, "tt1", "movie", 10, 2_000L)

        assertFalse(outbox.clearIfMatches(1, acknowledged))
        assertEquals(10, outbox.pending(1).single().rating)
        assertEquals(2_000L, outbox.pending(1).single().atMs)
    }

    // ── Outbox 4xx handling ──

    @Test
    fun recoverableClientErrorsKeepTheVerdictQueuedAndPermanentOnesDropIt() = runTest {
        for (code in listOf(401, 403, 408, 420, 423, 429)) {
            outbox.clear(1, "tt1")
            coEvery { api.addRatings(any()) } returns status(code)
            syncer.pushVerdict(1, listOf("tt1"), "movie", "One", Taste.LOVE)
            assertEquals("$code stays queued", 1, outbox.pending(1).size)
        }
        for (code in listOf(400, 404, 409, 422)) {
            outbox.clear(1, "tt1")
            coEvery { api.addRatings(any()) } returns status(code)
            syncer.pushVerdict(1, listOf("tt1"), "movie", "One", Taste.LOVE)
            assertTrue("$code is dropped", outbox.pending(1).isEmpty())
        }
    }

    // ── Rating provenance ──

    @Test
    fun aLocalOnlyRatingIsNotErasedAsRemovedOnTrakt() = runTest {
        // Write-back off: the verdict is recorded locally and never sent.
        settings.setEnabled(false)
        syncer.pushVerdict(1, listOf("tt7"), "movie", "Seven", Taste.LOVE)
        verdicts.value = mapOf("tt7" to TasteEntry("tt7", "movie", "Seven", Taste.LOVE))
        settings.setEnabled(true)
        coEvery { api.addRatings(any()) } returns ok()
        applied.clear()

        stubRatings() // Trakt has no rating for tt7
        syncer.syncRatings(1)

        assertEquals(10, store.snapshot().find("tt7")!!.rating)
        assertTrue("the verdict must not be cleared", applied.none { it.title == "Seven" && it.taste == null })
    }

    @Test
    fun aVerdictSetBeforeConnectingIsQueuedNotWipedOnTheFirstSync() = runTest {
        // Production path: the verdict is recorded through pushVerdict while Trakt is not connected.
        every { auth.getAccessToken() } returns null
        syncer.pushVerdict(1, listOf("tt7", "tmdb:7"), "movie", "Seven", Taste.LIKE)
        verdicts.value = mapOf("tt7" to TasteEntry("tt7", "movie", "Seven", Taste.LIKE))
        every { auth.getAccessToken() } returns "token"
        coEvery { api.addRatings(any()) } returns ok()
        stubRatings()

        syncer.syncRatings(1)

        coVerify(exactly = 1) { api.addRatings(match { it.movies!!.single().ids.imdb == "tt7" && it.movies!!.single().rating == 8 }) }
        assertEquals(8, store.snapshot().find("tt7")!!.rating)
        assertTrue(applied.none { it.title == "Seven" && it.taste == null })
    }

    @Test
    fun aRatingSeenOnTraktIsClearedWhenItIsRemovedThere() = runTest {
        coEvery { api.addRatings(any()) } returns ok()
        syncer.pushVerdict(1, listOf("tt0113277"), "movie", "Heat", Taste.LOVE) // confirmed push
        stubRatings(movies = "[]", shows = "[]")
        syncer.syncRatings(1)
        assertNull("a confirmed push later gone from Trakt is a removal", store.snapshot().find("tt0113277")?.rating)
    }

    // ── tmdb id shared by a movie and a show ──

    @Test
    fun aMovieAndAShowSharingATmdbIdKeepTheirOwnRatings() = runTest {
        stubRatings(
            movies = """[{"rated_at":"2024-01-01T00:00:00.000Z","rating":10,"type":"movie","movie":{"title":"M","ids":{"tmdb":5}}}]""",
            shows = """[{"rated_at":"2024-01-01T00:00:00.000Z","rating":2,"type":"show","show":{"title":"S","ids":{"tmdb":5}}}]"""
        )
        syncer.syncRatings(1)

        val snap = store.snapshot()
        assertEquals(10, snap.findTyped("movie", "tmdb:5")!!.rating)
        assertEquals(2, snap.findTyped("series", "tmdb:5")!!.rating)
        assertEquals(2, snap.titles.size)

        // One of them removed on Trakt leaves the other alone.
        stubRatings(movies = "[]", shows = """[{"rated_at":"2024-01-01T00:00:00.000Z","rating":2,"type":"show","show":{"title":"S","ids":{"tmdb":5}}}]""")
        syncer.syncRatings(1)
        assertNull(store.snapshot().findTyped("movie", "tmdb:5"))
        assertEquals(2, store.snapshot().findTyped("series", "tmdb:5")!!.rating)
    }

    // ── Hide / un-hide race ──

    @Test
    fun aHideMadeWhileTheFetchIsInFlightIsNotRevertedByIt() = runTest {
        hiddenStore.hide(listOf("tt0000081"), "movie", "Old", synced = true)
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHidden("recommendations", "movie", any(), any()) } coAnswers {
            // The viewer hides a title (synced as soon as the push is queued) mid-fetch.
            hiddenStore.hide(listOf("tt0000082"), "movie", "New", synced = true)
            Response.success(emptyList())
        }
        assertTrue(syncer.syncHidden(1))
        assertTrue("hid during the fetch: kept", hiddenStore.ids.value.contains("tt0000082"))
        assertTrue("hid before the fetch and absent remotely: removed", !hiddenStore.ids.value.contains("tt0000081"))
    }

    @Test
    fun anUnhideMadeWhileTheFetchIsInFlightIsNotRevertedByIt() = runTest {
        hiddenStore.hide(listOf("tt0000083"), "movie", "Gone", synced = true)
        coEvery { api.getHidden(any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { api.getHidden("recommendations", "movie", any(), any()) } coAnswers {
            // Trakt's (stale) list still has it; the viewer un-hides it before the response lands.
            hiddenStore.unhide(listOf("tt0000083"))
            Response.success(recsJson("tt0000083"))
        }
        assertTrue(syncer.syncHidden(1))
        assertTrue(!hiddenStore.ids.value.contains("tt0000083"))
    }
}
