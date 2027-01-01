package com.hereliesaz.illumera.ui.search

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Down from the search field must land at the start of the first result row. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television")
class SearchScreenFocusTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun downFromTheFieldFocusesTheFirstResult() {
        // The qualifier alone does not make this a TV: without leanback the touch layout runs.
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        val movies = (1..3).map { MetaItem(id = "tt$it", type = "movie", name = "Movie $it") }
        val viewModel = mockk<SearchViewModel>(relaxed = true) {
            every { state } returns MutableStateFlow(
                SearchViewModel.SearchState(query = "m", results = movies, movies = movies, completedQuery = "m")
            )
            every { hiddenIds } returns MutableStateFlow(emptySet())
        }
        val entry = FocusRequester()
        compose.setContent {
            SearchScreen(
                entryRequester = entry,
                drawerRequester = FocusRequester(),
                viewModel = viewModel,
                currentProfile = null,
                onMovieClick = {}
            )
        }
        // The first card must be composed before Down can name it; a loaded runner is late (#470).
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Movie 1"), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasSetTextAction()).requestFocus()
        compose.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.isFocused()).assert(
            androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("Movie 1")) or
                androidx.compose.ui.test.hasContentDescription("Movie 1")
        )
    }
}
