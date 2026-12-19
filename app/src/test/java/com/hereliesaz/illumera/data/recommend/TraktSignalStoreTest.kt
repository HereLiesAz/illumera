package com.hereliesaz.illumera.data.recommend

import android.content.Context
import com.google.gson.Gson
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedMovie
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedShow
import com.hereliesaz.illumera.data.profile.ForkCategory
import com.hereliesaz.illumera.data.profile.ProfileScopedPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TraktSignalStoreTest {
    private lateinit var context: Context
    private lateinit var active: MutableStateFlow<Int?>
    private lateinit var store: TraktSignalStore
    private val gson = Gson()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(TraktSignalStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        active = MutableStateFlow(1)
        store = TraktSignalStore(
            context.getSharedPreferences(TraktSignalStore.PREFS, Context.MODE_PRIVATE),
            active, CoroutineScope(Dispatchers.Unconfined)
        )
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(TraktSignalStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private val watchedMoviesJson = """
        [{"plays":3,"last_watched_at":"2024-05-01T10:00:00.000Z","last_updated_at":"2024-05-01T10:00:00.000Z",
          "reset_at":null,"movie":{"title":"Heat","year":1995,"ids":{"trakt":1,"slug":"heat","imdb":"tt0113277","tmdb":949},
          "genres":["action","crime"]}}]"""
    private val watchedShowsJson = """
        [{"plays":3,"last_watched_at":"2024-06-01T10:00:00.000Z","reset_at":null,
          "show":{"title":"Dark","year":2017,"ids":{"trakt":2,"imdb":"tt5753856","tmdb":70523}},
          "seasons":[{"number":1,"episodes":[{"number":1,"plays":2,"last_watched_at":"2024-06-01T10:00:00.000Z"},
                                              {"number":2,"plays":1,"last_watched_at":"2024-05-01T10:00:00.000Z"}]}]}]"""

    private fun movies() = gson.fromJson(watchedMoviesJson, Array<TraktWatchedMovie>::class.java).toList()
    private fun shows() = gson.fromJson(watchedShowsJson, Array<TraktWatchedShow>::class.java).toList()

    @Test
    fun watchedFixtureRecordsPlaysDatesAndGenres() {
        store.recordWatched(1, movies(), shows())
        val s = store.snapshot()
        val heat = s.find("tmdb:949")!!
        assertEquals(3, heat.plays)
        assertEquals(listOf("action", "crime"), heat.genres)
        assertNotNull(heat.lastWatched)
        val dark = s.find("tt5753856:1:2")!!
        assertEquals(3, dark.plays) // 2 + 1 episode plays
        assertEquals(2, dark.distinct)
        assertTrue(s.hasWatchedSnapshot)
        assertEquals(setOf("tt0113277", "tmdb:949", "tt5753856", "tmdb:70523"), s.watchedAliases())
    }

    @Test
    fun aTitleNoLongerWatchedOnTraktHasItsPlaysReset() {
        store.recordWatched(1, movies(), shows())
        store.recordWatched(1, emptyList(), shows())
        assertEquals(0, store.snapshot().find("tt0113277")?.plays ?: 0)
    }

    @Test
    fun stremioSignalsOnlyGrowAndKeepRemovedFlag() {
        store.recordStremio(1, "tt1", "movie", "One", 2, 5_000, 1f, 100L, removed = false)
        store.recordStremio(1, "tt1", "movie", "One", 1, 1_000, 0.2f, 50L, removed = true)
        val t = store.snapshot().find("tt1")!!
        assertEquals(2, t.stremioTimes)
        assertEquals(5_000L, t.stremioTimeMs)
        assertEquals(1f, t.stremioCompletion, 0f)
        assertEquals(100L, t.stremioLast)
        assertTrue(t.stremioRemoved)
    }

    @Test
    fun traktDisconnectWipesTraktPartOnlyAndStremioSignOutTheOther() {
        store.recordWatched(1, movies(), shows())
        store.update(1) { e ->
            e.edit(listOf("tt0113277"), "movie", "Heat") { it.copy(rating = 9, hidden = setOf("recommendations")) }
            e.cursors["trakt_ratings_at"] = "x"
        }
        store.recordStremio(1, "tt0113277", "movie", "Heat", 1, 10, 1f, 5L, removed = false)

        store.clearTrakt(1)
        val heat = store.snapshot().find("tt0113277")!!
        assertNull(heat.rating)
        assertEquals(0, heat.plays)
        assertTrue(heat.hidden.isEmpty())
        assertEquals(1, heat.stremioTimes)
        assertNull(store.snapshot().find("tt5753856"))
        assertFalse(store.snapshot().cursors.keys.any { it.startsWith("trakt_") })

        store.clearStremio(1)
        assertNull(store.snapshot().find("tt0113277"))
    }

    @Test
    fun signalsArePerProfileAndSurviveARestart() {
        store.update(1) { e -> e.edit(listOf("tt1"), "movie", "One") { it.copy(rating = 8) } }
        store.update(2) { e -> e.edit(listOf("tt2"), "movie", "Two") { it.copy(rating = 3) } }
        assertNull(store.snapshot().find("tt2"))
        active.value = 2
        assertEquals(3, store.snapshot().find("tt2")!!.rating)

        val reopened = TraktSignalStore(
            context.getSharedPreferences(TraktSignalStore.PREFS, Context.MODE_PRIVATE),
            MutableStateFlow(1), CoroutineScope(Dispatchers.Unconfined)
        )
        assertEquals(8, reopened.snapshot().find("tt1")!!.rating)
    }

    @Test
    fun versionRisesOnEveryChangeAndNotOnNoOps() {
        store.update(1) { e -> e.edit(listOf("tt1"), "movie", "One") { it.copy(rating = 8) } }
        val v = store.snapshot().version
        assertFalse(store.update(1) { e -> e.edit(listOf("tt1"), "movie", "One") { it.copy(rating = 8) } })
        assertEquals(v, store.snapshot().version)
        store.update(1) { e -> e.edit(listOf("tt1"), "movie", "One") { it.copy(rating = 9) } }
        assertTrue(store.snapshot().version > v)
    }

    @Test
    fun forkTasteCategoryCopiesSignalsAndDeleteClearsThem() {
        store.update(1) { e -> e.edit(listOf("tt1", "tmdb:1"), "movie", "One") { it.copy(rating = 10) } }
        assertTrue(ProfileScopedPrefs.copyCategories(context, setOf(ForkCategory.TASTE), 1, 7))
        val forked = TraktSignalStore(
            context.getSharedPreferences(TraktSignalStore.PREFS, Context.MODE_PRIVATE),
            MutableStateFlow(7), CoroutineScope(Dispatchers.Unconfined)
        )
        assertEquals(10, forked.snapshot().find("tmdb:1")!!.rating)

        // A fork that doesn't pick Taste starts clean.
        ProfileScopedPrefs.clearAll(context, 7)
        val bare = TraktSignalStore(
            context.getSharedPreferences(TraktSignalStore.PREFS, Context.MODE_PRIVATE),
            MutableStateFlow(7), CoroutineScope(Dispatchers.Unconfined)
        )
        assertNull(bare.snapshot().find("tt1"))
        assertNotNull("the source profile keeps its signals", store.snapshotFor(1).find("tt1"))
    }

    @Test
    fun forkWithoutTasteDoesNotCopySignals() {
        store.update(1) { e -> e.edit(listOf("tt1"), "movie", "One") { it.copy(rating = 10) } }
        assertTrue(ProfileScopedPrefs.copyCategories(context, setOf(ForkCategory.SETTINGS), 1, 8))
        assertNull(store.snapshotFor(8).find("tt1"))
    }
}
