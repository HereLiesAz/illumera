package com.hereliesaz.illumera.ui.components

import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.trakt.TraktIntegration
import com.hereliesaz.illumera.data.trakt.TraktSyncManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Network I/O must run after the global runtime mutex is released, not under it. */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaActionsViewModelLockTest {
    @Volatile private var inLock = false
    @Volatile private var watchlistPushRan = false
    private val violations = mutableListOf<String>()
    private lateinit var trakt: TraktSyncManager
    private lateinit var integration: TraktIntegration
    private lateinit var viewModel: MediaActionsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val profiles = mockk<ProfileConfigurationManager>(relaxed = true)
        every { profiles.activeProfileId } returns MutableStateFlow<Int?>(1)
        every { profiles.getLastActiveProfileId() } returns 1
        coEvery { profiles.withActiveProfileRuntime<Any?>(any(), any()) } coAnswers {
            inLock = true
            try { secondArg<suspend () -> Any?>().invoke() } finally { inLock = false }
        }
        val repository = mockk<AddonRepository>(relaxed = true)
        coEvery { repository.resolveMetaDetails(any(), any(), any()) } returns
            MetaItem(id = "tt1", type = "movie", name = "One")
        val dao = mockk<AddonDao>(relaxed = true)
        coEvery { dao.isInWatchlist(any(), any()) } returns false
        trakt = mockk(relaxed = true)
        coEvery { trakt.isInTraktCollection(any()) } answers { if (inLock) violations += "collection"; false }
        coEvery { trakt.isTraktConnected() } answers { if (inLock) violations += "connected"; true }
        coEvery { trakt.pushMovieWatched(any(), any()) } answers { if (inLock) violations += "watched"; true }
        coEvery { trakt.addToWatchlistLocal(any(), any()) } returns { watchlistPushRan = true; if (inLock) violations += "watchlistPush" }
        integration = mockk(relaxed = true)
        coEvery { integration.setInCollection(any(), any(), any()) } answers { if (inLock) violations += "collectionWrite"; true }
        viewModel = MediaActionsViewModel(
            dao, repository, trakt, mockk(relaxed = true), profiles, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), integration, mockk(relaxed = true), mockk(relaxed = true)
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val movie = MediaActionTarget(id = "tt1", type = "movie", title = "One")

    @Test
    fun readsAndCollectionWritesRunOutsideTheLock() = runTest {
        viewModel.loadState(movie)
        viewModel.traktTitleState(movie)
        viewModel.setTraktCollection(movie, true)
        assertEquals(emptyList<String>(), violations)
        coVerify { integration.setInCollection("tt1", "movie", true) }
    }

    @Test
    fun togglingWatchedPushesToTraktAfterTheLockIsReleased() = runTest {
        viewModel.toggleWatched(movie, currentlyWatched = false)
        coVerify(timeout = 3000) { trakt.pushMovieWatched("tt1", any()) }
        assertTrue(violations.toString(), violations.isEmpty())
    }

    @Test
    fun togglingTheWatchlistPushesAfterTheLockIsReleased() = runTest {
        viewModel.toggleWatchlist(movie)
        io.mockk.coVerify(timeout = 3000) { trakt.addToWatchlistLocal(any(), any()) }
        val deadline = System.currentTimeMillis() + 3000
        while (!watchlistPushRan && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertTrue(watchlistPushRan)
        assertTrue(violations.toString(), violations.isEmpty())
    }

    @Test
    fun togglingTheTraktLibraryWritesAfterTheLockIsReleased() = runTest {
        viewModel.toggleTraktLibrary(movie, currentlyInLibrary = false)
        coVerify(timeout = 3000) { integration.setInCollection("tt1", "movie", true) }
        assertTrue(violations.toString(), violations.isEmpty())
    }
}
