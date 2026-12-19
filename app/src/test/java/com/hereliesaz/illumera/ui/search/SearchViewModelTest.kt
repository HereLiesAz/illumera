package com.hereliesaz.illumera.ui.search

import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.RecentSearchEntity
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.torrentclaw.TorrentClawIntegration
import com.hereliesaz.illumera.data.model.debrid.DebridResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: AddonRepository
    private lateinit var dao: AddonDao
    private lateinit var profileManager: ProfileConfigurationManager
    private lateinit var torrentClaw: TorrentClawIntegration
    private lateinit var activeProfileId: MutableStateFlow<Int?>

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = mockk()
        dao = mockk(relaxed = true)
        profileManager = mockk()
        torrentClaw = mockk()
        coEvery { torrentClaw.search(any()) } returns DebridResult.Success(emptyList())
        activeProfileId = MutableStateFlow(7)
        every { profileManager.activeProfileId } returns activeProfileId
        coEvery { dao.getRecentSearches(7) } returns emptyList()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initLoadsRecentSearchesForActiveProfile() = runTest(dispatcher) {
        coEvery { dao.getRecentSearches(7) } returns listOf(
            RecentSearchEntity(7, "alien", 20),
            RecentSearchEntity(7, "matrix", 10)
        )

        val viewModel = newViewModel()
        advanceUntilIdle()

        assertEquals(listOf("alien", "matrix"), viewModel.state.value.recentSearches)
    }

    @Test
    fun recentSearchesFollowActiveProfileChanges() = runTest(dispatcher) {
        coEvery { dao.getRecentSearches(7) } returns listOf(RecentSearchEntity(7, "alien", 20))
        coEvery { dao.getRecentSearches(8) } returns listOf(RecentSearchEntity(8, "arrival", 30))

        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(listOf("alien"), viewModel.state.value.recentSearches)

        activeProfileId.value = 8
        advanceUntilIdle()
        assertEquals(listOf("arrival"), viewModel.state.value.recentSearches)

        activeProfileId.value = null
        advanceUntilIdle()
        assertTrue(viewModel.state.value.recentSearches.isEmpty())
    }

    @Test
    fun profileSwitchClearsQueryResultsAndFailure() = runTest(dispatcher) {
        coEvery { repository.searchMovies("x") } throws IllegalStateException("network")
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onQueryChange("x")
        advanceUntilIdle()
        assertTrue(viewModel.state.value.searchFailed)

        activeProfileId.value = 8
        advanceUntilIdle()

        assertEquals("", viewModel.state.value.query)
        assertTrue(viewModel.state.value.results.isEmpty())
        assertFalse(viewModel.state.value.searchFailed)
    }

    @Test
    fun liveSearchIsDebouncedAndPartitionsMovieAndSeriesResults() = runTest(dispatcher) {
        val movie = MetaItem(id = "m", type = "movie", name = "Movie")
        val series = MetaItem(id = "s", type = "series", name = "Series")
        coEvery { repository.searchMovies("matrix") } returns listOf(movie, series)
        coEvery { dao.getRecentSearches(7) } returnsMany listOf(
            emptyList(),
            listOf(RecentSearchEntity(7, "matrix", 1))
        )
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("matrix")
        advanceTimeBy(349)
        coVerify(exactly = 0) { repository.searchMovies(any()) }

        advanceTimeBy(1)
        advanceUntilIdle()

        assertEquals(listOf(movie, series), viewModel.state.value.results)
        assertEquals(listOf(movie), viewModel.state.value.movies)
        assertEquals(listOf(series), viewModel.state.value.series)
        assertFalse(viewModel.state.value.isLoading)
        coVerify(exactly = 1) { dao.upsertRecentSearch(match { it.profileId == 7 && it.query == "matrix" }) }
        coVerify(exactly = 1) { dao.trimRecentSearches(7) }
    }

    @Test
    fun rapidQueryChangesCancelOlderDebouncedSearch() = runTest(dispatcher) {
        coEvery { repository.searchMovies(any()) } returns emptyList()
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("ma")
        advanceTimeBy(200)
        viewModel.onQueryChange("matrix")
        advanceTimeBy(350)
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.searchMovies("ma") }
        coVerify(exactly = 1) { repository.searchMovies("matrix") }
    }

    @Test
    fun blankQueryClearsResultsAndFailureStateWithoutNetworkCall() = runTest(dispatcher) {
        coEvery { repository.searchMovies("x") } throws IllegalStateException("network")
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onQueryChange("x")
        advanceTimeBy(350)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.searchFailed)

        viewModel.onQueryChange("   ")

        assertTrue(viewModel.state.value.results.isEmpty())
        assertFalse(viewModel.state.value.searchFailed)
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun singleCharacterSearchRunsButIsNotAddedToRecents() = runTest(dispatcher) {
        coEvery { repository.searchMovies("x") } returns emptyList()
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("x")
        advanceTimeBy(350)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.searchMovies("x") }
        coVerify(exactly = 0) { dao.upsertRecentSearch(any()) }
    }

    @Test
    fun appendAndRemoveCharacterDelegateToQueryEditing() = runTest(dispatcher) {
        coEvery { repository.searchMovies(any()) } returns emptyList()
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.appendCharacter("a")
        viewModel.appendCharacter("b")
        assertEquals("ab", viewModel.state.value.query)

        viewModel.removeCharacter()
        assertEquals("a", viewModel.state.value.query)
        viewModel.removeCharacter()
        assertEquals("", viewModel.state.value.query)
        viewModel.removeCharacter()
        assertEquals("", viewModel.state.value.query)
    }

    @Test
    fun selectRecentSearchBypassesDebounce() = runTest(dispatcher) {
        coEvery { repository.searchMovies("alien") } returns emptyList()
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.selectRecentSearch("alien")
        advanceUntilIdle()

        assertEquals("alien", viewModel.state.value.query)
        coVerify(exactly = 1) { repository.searchMovies("alien") }
    }

    @Test
    fun torrentClawResultsMergeWithoutDuplicatingAddonTitles() = runTest(dispatcher) {
        val existing = MetaItem(id = "tt1375666", type = "movie", name = "Inception")
        val newShow = MetaItem(id = "tt0903747", type = "series", name = "Breaking Bad")
        coEvery { repository.searchMovies("in") } returns listOf(existing)
        coEvery { torrentClaw.search("in") } returns DebridResult.Success(listOf(existing.copy(name = "Alias"), newShow))
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("in")
        advanceUntilIdle()

        assertEquals(listOf(existing, newShow), viewModel.state.value.results)
        assertEquals(listOf(existing), viewModel.state.value.movies)
        assertEquals(listOf(newShow), viewModel.state.value.series)
    }

    @Test
    fun addonResultsAppearBeforeSlowTorrentClawCompletes() = runTest(dispatcher) {
        val addonMovie = MetaItem(id = "tt1375666", type = "movie", name = "Inception")
        val clawShow = MetaItem(id = "tt0903747", type = "series", name = "Breaking Bad")
        val slowResponse = CompletableDeferred<DebridResult<List<MetaItem>>>()
        coEvery { repository.searchMovies("in") } returns listOf(addonMovie)
        coEvery { torrentClaw.search("in") } coAnswers { slowResponse.await() }
        val viewModel = newViewModel()
        runCurrent()

        viewModel.onQueryChange("in")
        advanceTimeBy(350)
        runCurrent()

        assertEquals(listOf(addonMovie), viewModel.state.value.results)
        assertFalse("Addon results must be visible while TorrentClaw is pending", viewModel.state.value.isLoading)
        slowResponse.complete(DebridResult.Success(listOf(clawShow)))
        advanceUntilIdle()

        assertEquals(listOf(addonMovie, clawShow), viewModel.state.value.results)
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun torrentClawFailureDoesNotHideWorkingAddonSearch() = runTest(dispatcher) {
        val movie = MetaItem(id = "tt1375666", type = "movie", name = "Inception")
        coEvery { repository.searchMovies("in") } returns listOf(movie)
        coEvery { torrentClaw.search("in") } returns DebridResult.Failure("429")
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onQueryChange("in")
        advanceUntilIdle()

        assertEquals(listOf(movie), viewModel.state.value.results)
        assertFalse(viewModel.state.value.searchFailed)
    }

    @Test
    fun searchNowRunsTheTypedQueryWithoutWaitingForTheDebounce() = runTest(dispatcher) {
        val movie = MetaItem(id = "m", type = "movie", name = "Movie")
        coEvery { repository.searchMovies("alien") } returns listOf(movie)
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onQueryChange("alien")

        viewModel.searchNow()
        runCurrent() // well inside the 350 ms debounce

        coVerify(exactly = 1) { repository.searchMovies("alien") }
        assertEquals("alien", viewModel.state.value.completedQuery)
        assertEquals(listOf(movie), viewModel.state.value.movies)
        // the debounced run it replaced does not search a second time
        advanceUntilIdle()
        coVerify(exactly = 1) { repository.searchMovies("alien") }
    }

    @Test
    fun searchNowWithNothingTypedDoesNothing() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.searchNow()
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.searchMovies(any()) }
        assertEquals("", viewModel.state.value.completedQuery)
    }

    @Test
    fun completedQueryNamesTheQueryTheShownResultsBelongTo() = runTest(dispatcher) {
        coEvery { repository.searchMovies(any()) } returns emptyList()
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("ali")
        assertEquals("", viewModel.state.value.completedQuery) // typed, not yet searched
        advanceUntilIdle()
        assertEquals("ali", viewModel.state.value.completedQuery)

        viewModel.onQueryChange("")
        assertEquals("", viewModel.state.value.completedQuery)
    }

    private fun newViewModel() = SearchViewModel(
        repository, dao, profileManager, torrentClaw,
        io.mockk.mockk<com.hereliesaz.illumera.data.taste.HiddenTitlesStore>(relaxed = true),
        io.mockk.mockk<com.hereliesaz.illumera.data.trakt.TraktPublicRepository>(relaxed = true)
    )
}
