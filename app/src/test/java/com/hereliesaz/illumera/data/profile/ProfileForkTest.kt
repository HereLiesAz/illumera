package com.hereliesaz.illumera.data.profile

import android.content.Context
import com.google.gson.Gson
import com.hereliesaz.illumera.data.auth.StremioAuthManager
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.AddonEntity
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProfileForkTest {
    private lateinit var context: Context
    private lateinit var dao: AddonDao
    private lateinit var authManager: StremioAuthManager
    private lateinit var manager: ProfileConfigurationManager
    private val gson = Gson()

    private val source = ProfileEntity(
        id = 1, name = "Alex", themeId = "midnight", avatarRef = "avatar_3",
        playerPreference = "external", watchedThreshold = 70, navPosition = "top"
    )

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        cleanup()
        dao = mockk(relaxed = true)
        authManager = mockk(relaxed = true)
        every { authManager.copyCredentialsBetweenProfiles(any(), any()) } returns true
        coEvery { dao.getProfileById(1) } returns source
        every { dao.getProfiles() } returns flowOf(listOf(source))
        coEvery { dao.insertProfile(any()) } returns 5L
        manager = ProfileConfigurationManager(
            context, dao, authManager, mockk<AddonRepository>(relaxed = true), ProfileMutationCoordinator(dao)
        )
    }

    @After
    fun tearDown() = cleanup()

    private fun cleanup() {
        context.getSharedPreferences("profile_configuration_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ProfileScopedPrefs.scopes.forEach {
            context.getSharedPreferences(it.prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        }
        File(context.filesDir, "profile_snapshots").deleteRecursively()
        File(context.filesDir, "avatars").deleteRecursively()
    }

    private fun snapshotFile(id: Int) = File(File(context.filesDir, "profile_snapshots"), "profile_$id.json")

    private fun writeSourceSnapshot() {
        val snap = ProfileRuntimeSnapshot(
            addons = listOf(AddonEntity(transportUrl = "https://a.example", id = "a", name = "A", version = "1",
                description = "", iconUrl = null, isTrusted = false, isEnabled = true, nickname = null, catalogsJson = "[]")),
            watchHistory = listOf(
                WatchHistoryEntity("tt1", "Real", null, position = 600_000, duration = 1_000_000, lastWatched = 1, type = "movie"),
                WatchHistoryEntity("tt2", "Bookmark", null, position = 0, duration = 0, lastWatched = 1, type = "movie")
            )
        )
        snapshotFile(1).apply { parentFile?.mkdirs(); writeText(gson.toJson(snap)) }
        context.getSharedPreferences("profile_configuration_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("default_addons_v2_1", true).putBoolean("baked_originals_v1_1", true)
            .putBoolean("baked_torrentio_v1_1", true).commit()
    }

    @Test
    fun forkCopiesSnapshotFlagsAndScopedPrefsAndIsNotPending() = runTest {
        writeSourceSnapshot()
        context.getSharedPreferences("illumera_taste", Context.MODE_PRIVATE).edit().putString("p1", "[x]").commit()
        context.getSharedPreferences("illumera_row_sorts", Context.MODE_PRIVATE).edit().putString("1|row", "NEWEST").commit()

        val result = manager.forkProfile(1, "  Copy  ", ForkCategory.ALL)

        assertEquals(5, result.getOrThrow())
        val forked = gson.fromJson(snapshotFile(5).readText(), ProfileRuntimeSnapshot::class.java)
        assertEquals(1, forked.addons.size)
        assertEquals(listOf("tt1"), forked.watchHistory.map { it.id })
        val flags = context.getSharedPreferences("profile_configuration_prefs", Context.MODE_PRIVATE)
        assertTrue(flags.getBoolean("default_addons_v2_5", false))
        assertTrue(flags.getBoolean("baked_originals_v1_5", false))
        assertTrue(flags.getBoolean("baked_torrentio_v1_5", false))
        assertFalse(manager.needsInitialSetup(5))
        assertEquals("[x]", context.getSharedPreferences("illumera_taste", Context.MODE_PRIVATE).getString("p5", null))
        assertEquals("NEWEST", context.getSharedPreferences("illumera_row_sorts", Context.MODE_PRIVATE).getString("5|row", null))
        verify { authManager.copyCredentialsBetweenProfiles(1, 5) }
        coVerify { dao.copyLibraryForProfile(1, 5) }
        coVerify { dao.copyRecentSearchesForProfile(1, 5) }
        // Not activated.
        assertNull(manager.getLastActiveProfileId())
    }

    @Test
    fun uncheckedHistoryAndStremioAreNotCopied() = runTest {
        writeSourceSnapshot()
        val result = manager.forkProfile(1, "Copy", setOf(ForkCategory.ADDONS_AND_LAYOUT))

        assertTrue(result.isSuccess)
        val forked = gson.fromJson(snapshotFile(5).readText(), ProfileRuntimeSnapshot::class.java)
        assertTrue(forked.watchHistory.isEmpty())
        verify(exactly = 0) { authManager.copyCredentialsBetweenProfiles(any(), any()) }
        verify { authManager.clearCredentialsForProfile(5) }
        coVerify(exactly = 0) { dao.copyLibraryForProfile(any(), any()) }
    }

    @Test
    fun customAvatarIsDuplicatedAndSurvivesSourceDeletion() = runTest {
        writeSourceSnapshot()
        val avatars = File(context.filesDir, "avatars").apply { mkdirs() }
        val original = File(avatars, "orig.png").apply { writeText("png-bytes") }
        val withAvatar = source.copy(avatarRef = "custom:${original.absolutePath}")
        coEvery { dao.getProfileById(1) } returns withAvatar
        val inserted = io.mockk.slot<ProfileEntity>()
        coEvery { dao.insertProfile(capture(inserted)) } returns 5L

        assertTrue(manager.forkProfile(1, "Copy", ForkCategory.ALL).isSuccess)

        val newRef = inserted.captured.avatarRef
        assertTrue(newRef.startsWith("custom:"))
        val copy = File(newRef.removePrefix("custom:"))
        assertNotEquals(original.absolutePath, copy.absolutePath)
        assertEquals("png-bytes", copy.readText())

        original.delete()
        manager.deleteProfileState(1)
        assertTrue(copy.exists())
        assertTrue(snapshotFile(5).exists())
        assertFalse(snapshotFile(1).exists())
    }

    @Test
    fun missingSnapshotFailsWithoutCreatingAProfile() = runTest {
        coEvery { dao.getRuntimeOwnerProfileId() } returns 2

        val result = manager.forkProfile(1, "Copy", ForkCategory.ALL)

        assertTrue(result.isFailure)
        coVerify(exactly = 0) { dao.insertProfile(any()) }
    }

    @Test
    fun failedStremioCopyRemovesTheHalfCreatedProfile() = runTest {
        writeSourceSnapshot()
        every { authManager.copyCredentialsBetweenProfiles(any(), any()) } returns false

        val result = manager.forkProfile(1, "Copy", ForkCategory.ALL)

        assertTrue(result.isFailure)
        coVerify { dao.deleteProfileCascading(5) }
        assertFalse(snapshotFile(5).exists())
    }

    @Test
    fun connectionFailureRunsCleanup() = runTest {
        writeSourceSnapshot()
        val connections = object : ProfileForkConnections {
            var cleaned: Int? = null
            override suspend fun copy(sourceProfileId: Int, targetProfileId: Int, categories: Set<ForkCategory>) {
                throw IllegalStateException("no secure storage")
            }
            override fun cleanup(targetProfileId: Int) { cleaned = targetProfileId }
        }

        val result = manager.forkProfile(1, "Copy", ForkCategory.ALL, connections)

        assertTrue(result.isFailure)
        assertEquals(5, connections.cleaned)
        coVerify { dao.deleteProfileCascading(5) }
    }

    @Test
    fun blankNameAndPendingSourceAreRejected() = runTest {
        assertTrue(manager.forkProfile(1, "   ", ForkCategory.ALL).isFailure)
        manager.markPendingSetup(1)
        assertTrue(manager.forkProfile(1, "Copy", ForkCategory.ALL).isFailure)
    }

    // ── pure helpers ──

    @Test
    fun buildProfileAppliesOnlySelectedCategories() {
        val settingsOnly = ProfileFork.buildProfile(source, "New", setOf(ForkCategory.SETTINGS), "avatar_9")
        assertEquals(0, settingsOnly.id)
        assertEquals("New", settingsOnly.name)
        assertEquals("external", settingsOnly.playerPreference)
        assertEquals("illumera", settingsOnly.themeId)
        assertEquals("avatar_1", settingsOnly.avatarRef)

        val look = ProfileFork.buildProfile(source, "New", setOf(ForkCategory.AVATAR_AND_THEME), "avatar_9")
        assertEquals("midnight", look.themeId)
        assertEquals("avatar_9", look.avatarRef)
        assertEquals("internal", look.playerPreference)

        val layout = ProfileFork.buildProfile(source, "New", setOf(ForkCategory.ADDONS_AND_LAYOUT), "avatar_9")
        assertEquals("top", layout.navPosition)
        assertEquals(ProfileEntity(name = "x").watchedThreshold, layout.watchedThreshold)
    }

    @Test
    fun scopedPrefsKeyRewritingMatchesEachStoresFormat() {
        fun rewrite(file: String, key: String) =
            ProfileScopedPrefs.scopes.first { it.prefsName == file }.rewrite(key, 1, 7)
        assertEquals("p7", rewrite("illumera_taste", "p1"))
        assertEquals("p7_more", rewrite("illumera_personal_rows", "p1_more"))
        assertEquals("c7", rewrite("illumera_auto_played", "c1"))
        assertEquals("7|row", rewrite("illumera_row_sorts", "1|row"))
        assertEquals("7_movies_action_title_order", rewrite("illumera_screen_genres", "1_movies_action_title_order"))
        assertEquals("sort_7", rewrite("illumera_watchlist_ui", "sort_1"))
        assertEquals("7.autoplay", rewrite("illumera_cinematic_audio", "1.autoplay"))
        assertEquals("stream_p7:tt1:2:3", rewrite("source_selection_prefs", "stream_p1:tt1:2:3"))
        assertEquals("subtitleDelay_p7:tt1", rewrite("playback_track_selection_prefs", "subtitleDelay_p1:tt1"))
        assertEquals("p7:series_tt9", rewrite("episode_browse_prefs", "p1:series_tt9"))
        assertEquals("p7", rewrite("illumera_hidden_titles", "p1"))
        assertEquals("p7", rewrite("illumera_cw_dismissals", "p1"))
        assertEquals("7|tt1", rewrite("trakt_history_outbox", "1|tt1"))
        assertNull(rewrite("trakt_history_outbox", "10|tt1"))
        // Another profile whose id merely starts with 1 is never matched.
        assertNull(rewrite("illumera_taste", "p10"))
        assertNull(rewrite("illumera_row_sorts", "10|row"))
        assertNull(rewrite("illumera_screen_genres", "10_movies"))
    }

    @Test
    fun deleteProfileStateClearsEveryScopedStoreIncludingTorrentioFlag() {
        context.getSharedPreferences("illumera_taste", Context.MODE_PRIVATE).edit().putString("p3", "x").putString("p30", "y").commit()
        context.getSharedPreferences("illumera_screen_genres", Context.MODE_PRIVATE).edit()
            .putString("3_movies_drama_title_order", "NEWEST").commit()
        context.getSharedPreferences("trakt_watchlist_pending", Context.MODE_PRIVATE).edit().putString("3|tt1", "ADD|movie").commit()
        context.getSharedPreferences("profile_configuration_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("baked_torrentio_v1_3", true).commit()

        manager.deleteProfileState(3)

        assertNull(context.getSharedPreferences("illumera_taste", Context.MODE_PRIVATE).getString("p3", null))
        assertEquals("y", context.getSharedPreferences("illumera_taste", Context.MODE_PRIVATE).getString("p30", null))
        assertFalse(context.getSharedPreferences("illumera_screen_genres", Context.MODE_PRIVATE).contains("3_movies_drama_title_order"))
        assertFalse(context.getSharedPreferences("trakt_watchlist_pending", Context.MODE_PRIVATE).contains("3|tt1"))
        assertFalse(context.getSharedPreferences("profile_configuration_prefs", Context.MODE_PRIVATE).contains("baked_torrentio_v1_3"))
    }

    private fun seedTraktState() {
        context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE).edit()
            .putString("p1_entries", """[{"key":"tt1","ids":["tt1"],"type":"movie","synced":true}]""").commit()
        context.getSharedPreferences("illumera_trakt_signals", Context.MODE_PRIVATE).edit().putString(
            "p1_signals",
            """{"version":3,"titles":[{"ids":["tt1"],"type":"movie","rating":10,"ratedFromTrakt":true}],
               "cursors":{"trakt_ratings_at":"2024-01-01T00:00:00.000Z","trakt_hidden_at":"x","other":"keep"}}"""
        ).commit()
    }

    @Test
    fun forkWithTasteButNotTraktDropsTraktProvenance() = runTest {
        writeSourceSnapshot()
        seedTraktState()

        assertTrue(manager.forkProfile(1, "Copy", setOf(ForkCategory.TASTE)).isSuccess)

        val entries = context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE).getString("p5_entries", null)!!
        assertTrue("hide kept, provenance gone", entries.contains("\"tt1\"") && entries.contains("\"synced\":false"))
        val blob = com.google.gson.JsonParser.parseString(
            context.getSharedPreferences("illumera_trakt_signals", Context.MODE_PRIVATE).getString("p5_signals", null)!!
        ).asJsonObject
        val title = blob.getAsJsonArray("titles")[0].asJsonObject
        assertEquals(10, title.get("rating").asInt)
        assertFalse(title.get("ratedFromTrakt").asBoolean)
        assertFalse(blob.getAsJsonObject("cursors").has("trakt_ratings_at"))
        assertFalse(blob.getAsJsonObject("cursors").has("trakt_hidden_at"))
        assertEquals("keep", blob.getAsJsonObject("cursors").get("other").asString)
        // The source keeps its own.
        assertTrue(context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE)
            .getString("p1_entries", null)!!.contains("\"synced\":true"))
    }

    @Test
    fun forkWithTasteAndTraktKeepsTraktProvenance() = runTest {
        writeSourceSnapshot()
        seedTraktState()

        assertTrue(manager.forkProfile(1, "Copy", setOf(ForkCategory.TASTE, ForkCategory.TRAKT)).isSuccess)

        assertTrue(context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE)
            .getString("p5_entries", null)!!.contains("\"synced\":true"))
        val signals = context.getSharedPreferences("illumera_trakt_signals", Context.MODE_PRIVATE).getString("p5_signals", null)!!
        assertTrue(signals.contains("\"ratedFromTrakt\":true") && signals.contains("trakt_ratings_at"))
    }
}
