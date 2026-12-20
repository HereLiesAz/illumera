package com.hereliesaz.illumera.ui.player.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerInfoPanelTest {
    // v2 rules queue coroutines (StandardTestDispatcher); these tests rely on immediate dispatch.
    @Suppress("DEPRECATION")
    @get:Rule
    val compose = createComposeRule()

    private class FakeController(initial: PlayerUiState) : PlayerPlaybackController {
        override val backendType = PlayerBackendType.EXOPLAYER
        val state = MutableStateFlow(initial)
        override val uiState: StateFlow<PlayerUiState> = state
        override val sourceOptions = MutableStateFlow<List<PlayerSourceOption>>(emptyList())
        override val excludedSourceIds = MutableStateFlow<Set<String>>(emptySet())
        override val sourceListDisabled = MutableStateFlow(false)
        override val audioTracks = MutableStateFlow<List<PlayerTrackOption>>(emptyList())
        override val subtitleTracks = MutableStateFlow<List<PlayerTrackOption>>(emptyList())
        override fun load(request: PlayerLoadRequest) {}
        override fun retryPlayback() {}
        override fun play() {}
        override fun pause() {}
        override fun seekTo(positionMs: Long) {}
        override fun seekBy(deltaMs: Long) {}
        override fun setPlaybackSpeed(speed: Float) {}
        override fun selectSource(sourceId: String) {}
        override fun setSourceExcluded(sourceId: String, excluded: Boolean) {}
        override fun setSourceListDisabled(disabled: Boolean) {}
        override fun selectAudioTrack(trackId: String?) {}
        override fun selectSubtitleTrack(trackId: String?) {}
        override fun setSubtitleVerticalOffset(percent: Int) {}
        override fun setSubtitleSize(percent: Int) {}
        override fun setSubtitleDelay(delayMs: Long) {}
        override fun setSubtitleTextColor(color: Int) {}
        override fun setSubtitleBackgroundColor(color: Int) {}
        override fun setResizeMode(mode: Int) {}
        override fun release() {}
    }

    private object FakeSurface : PlayerRenderSurface {
        override val backendType = PlayerBackendType.EXOPLAYER
        @Composable override fun Content(modifier: Modifier) {}
    }

    // Paused with no frame yet: the controls stay up (no auto-hide, no pause overlay).
    private fun controller() = FakeController(
        PlayerUiState(durationMs = 100_000L, positionMs = 1_000L, playWhenReady = false)
    )

    private val info = PlayerInfo(
        title = "The Movie",
        releaseDate = "2020-07-04T00:00:00.000Z",
        overview = List(150) { "word$it" }.joinToString(" ")
    )

    private fun setContent(
        playerInfo: PlayerInfo?,
        enabled: Boolean,
        onChange: ((Boolean) -> Unit)? = {}
    ) {
        compose.setContent {
            var on by remember { mutableStateOf(enabled) }
            BasePlayerScaffold(
                playbackController = controller(),
                renderSurface = FakeSurface,
                title = "The Movie",
                mediaType = "movie",
                onBack = {},
                playerInfo = playerInfo,
                infoPanelEnabled = on,
                onInfoPanelEnabledChange = onChange?.let { cb -> { v: Boolean -> on = v; cb(v) } }
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun `the info button only exists when there is info`() {
        setContent(playerInfo = null, enabled = false)
        compose.onNodeWithContentDescription("Show info").assertDoesNotExist()
    }

    @Test
    fun `clicking the info button reports the new setting`() {
        val changes = mutableListOf<Boolean>()
        setContent(playerInfo = info, enabled = false, onChange = { changes += it })
        compose.onNodeWithContentDescription("Show info").performClick()
        compose.waitForIdle()
        assertEquals(listOf(true), changes)
    }

    @Test
    fun `the panel shows the title with its release date when enabled`() {
        setContent(playerInfo = info, enabled = true)
        compose.onNodeWithTag("player_info_title").assertTextEquals("The Movie")
        compose.onNodeWithTag("player_info_release_date")
            .assertTextEquals(formatReleaseDate(info.releaseDate)!!)
    }

    @Test
    fun `the panel is absent while the setting is off`() {
        setContent(playerInfo = info, enabled = false)
        compose.onNodeWithTag("player_info_panel").assertDoesNotExist()
    }

    @Test
    fun `right pages through a long overview`() {
        setContent(playerInfo = info, enabled = true)
        val before = firstBody()
        compose.onNodeWithTag("player_info_panel").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("player_info_panel").performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        val after = firstBody()
        assert(before != after) { "Right did not change the page" }
        // Left goes back, and swallows at the first page.
        compose.onNodeWithTag("player_info_panel").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        assertEquals(before, firstBody())
    }

    @Test
    fun `back closes the controls and the panel with them`() {
        setContent(playerInfo = info, enabled = true)
        compose.onNodeWithTag("player_info_panel").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("player_info_panel").performKeyInput { pressKey(Key.Back) }
        compose.waitForIdle()
        compose.onNodeWithTag("player_info_panel").assertDoesNotExist()
    }

    private fun firstBody(): String =
        compose.onNodeWithTag("player_info_body").fetchSemanticsNode().config
            .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)
            ?.joinToString("") { text -> text.text }.orEmpty()
}
