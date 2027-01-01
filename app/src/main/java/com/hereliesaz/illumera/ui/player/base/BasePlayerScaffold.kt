package com.hereliesaz.illumera.ui.player.base

import com.hereliesaz.illumera.ui.components.bubbleWidthDp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.LocalContext
import com.hereliesaz.illumera.ui.browser.openInAppBrowser
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled._3dRotation
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerticalAlignCenter
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Info as InfoOutlined
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.res.painterResource
import com.hereliesaz.illumera.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.hereliesaz.illumera.data.model.debrid.DebridSourceEntry
import com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import com.hereliesaz.illumera.data.model.stremio.Stream
import com.hereliesaz.illumera.data.torrent.TorrentProgress
import com.hereliesaz.illumera.ui.details.GlassSidebar
import com.hereliesaz.illumera.ui.details.GlassSidebarScaffold
import com.hereliesaz.illumera.ui.details.SidebarState
import com.hereliesaz.illumera.ui.util.touchClick
import com.hereliesaz.illumera.ui.components.ButtonEmphasis
import com.hereliesaz.illumera.ui.components.buttonColors
import java.text.Collator
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import coil.compose.AsyncImage

private const val CONTROLS_AUTO_HIDE_MS = 3_000L
private const val SEEK_OVERLAY_AUTO_HIDE_MS = 1_500L

// A back press this soon after the controls / seek overlay timed out on their own is the user
// trying to dismiss them (they were on screen a moment ago), not asking to leave playback.
private const val BACK_AFTER_AUTO_HIDE_GRACE_MS = 1_000L
private const val PAUSE_OVERLAY_IDLE_MS = 10_000L
private const val CONSUME_BACK_WINDOW_MS = 500L

private enum class PlayerPanel {
    NONE,
    SOURCES,
    AUDIO,
    SUBTITLES,
    EPISODES
}

private data class PanelItem(
    val id: String,
    val title: String,
    val subtitle: String? = null
)

private data class PlayerHeaderInfo(
    val primaryText: String,
    val secondaryText: String?
)

private data class SubtitleLanguageGroup(
    val key: String,
    val displayName: String,
    val tracks: List<PlayerTrackOption>,
    val isOffGroup: Boolean = false
)

private data class AudioLanguageGroup(
    val key: String,
    val displayName: String,
    val tracks: List<PlayerTrackOption>
)

private val seriesEpisodePattern = Regex(
    pattern = """^\s*[Ss]\s*(\d+)\s*[:x]?\s*[Ee]\s*(\d+)\s*-\s*(.+)$"""
)


@Composable
fun BasePlayerScaffold(
    playbackController: PlayerPlaybackController,
    renderSurface: PlayerRenderSurface,
    title: String,
    mediaType: String,
    seriesTitle: String? = null,
    logoUrl: String? = null,
    onBack: () -> Unit,
    onPlaybackCompleted: () -> Unit = onBack,
    skipSegmentInfo: SkipSegmentInfo? = null,
    nextEpisodeInfo: NextEpisodeInfo? = null,
    onAutoplayNextEpisode: ((currentSourceUrl: String?) -> Unit)? = null,
    autoplayEnabled: Boolean = false,
    autoplayThresholdMode: String = "percentage",
    autoplayThresholdPercent: Int = 95,
    autoplayThresholdSeconds: Int = 30,
    episodes: List<MetaVideo> = emptyList(),
    currentPlaybackId: String? = null,
    onEpisodeSelected: ((episode: MetaVideo, currentSourceUrl: String?) -> Unit)? = null,
    episodeSwitchSources: List<PlayerSourceOption>? = null,
    isEpisodeSwitchLoading: Boolean = false,
    episodeSwitchTitle: String? = null,
    onEpisodeSwitchSourceSelected: ((sourceUrl: String) -> Unit)? = null,
    onEpisodeSwitchDismissed: (() -> Unit)? = null,
    /**
     * The session's sources for this title. The player only knows its own list once it has a
     * video, so until then (a debrid or torrent wait) the source controls use this one, and
     * their picks go to [onSkipSourceBeforeLoad] / [onSelectSourceBeforeLoad].
     */
    availableSources: List<PlayerSourceOption> = emptyList(),
    /** Every torrent source this playback sent to debrid, listed with its progress while loading. */
    debridSources: List<DebridSourceEntry> = emptyList(),
    /** Where each torrent source stands in the viewer's debrid services, by lowercase info hash. */
    debridStatuses: Map<String, DebridSourceStatus> = emptyMap(),
    /** Reads the debrid accounts again so [debridStatuses] stays current; null when there is none. */
    onRefreshDebridStatuses: (suspend () -> Unit)? = null,
    onSkipSourceBeforeLoad: (() -> Unit)? = null,
    onSelectSourceBeforeLoad: ((sourceId: String) -> Unit)? = null,
    torrentProgress: TorrentProgress? = null,
    /** What the app is doing around playback (source fallback, debrid wait); keeps the loading overlay up. */
    playbackStatus: String? = null,
    isTrailer: Boolean = false,
    /** What the info panel says about the playing title; null hides the Info button. */
    playerInfo: PlayerInfo? = null,
    /** Whether the info panel shows with the controls: one setting for every video. */
    infoPanelEnabled: Boolean = false,
    onInfoPanelEnabledChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by playbackController.uiState.collectAsStateWithLifecycle()
    val sources by playbackController.sourceOptions.collectAsStateWithLifecycle()
    val excludedSourceIds by playbackController.excludedSourceIds.collectAsStateWithLifecycle()
    val sourceListDisabled by playbackController.sourceListDisabled.collectAsStateWithLifecycle()
    val audioTracks by playbackController.audioTracks.collectAsStateWithLifecycle()
    val subtitleTracks by playbackController.subtitleTracks.collectAsStateWithLifecycle()

    val currentSourceUrl = sources.firstOrNull { it.id == uiState.currentSourceId }?.url
    // Before the player has a video it has no source list; the session's list stands in.
    val sourcesNotLoaded = sources.isEmpty() && availableSources.isNotEmpty()
    val selectableSources = if (sourcesNotLoaded) availableSources else sources

    val containerFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val seekBarFocusRequester = remember { FocusRequester() }
    val nextEpisodeFocusRequester = remember { FocusRequester() }
    val skipIntroFocusRequester = remember { FocusRequester() }
    val playNextFocusRequester = remember { FocusRequester() }

    var activePanel by remember { mutableStateOf(PlayerPanel.NONE) }
    var showControls by remember { mutableStateOf(true) }
    var showSeekOverlay by remember { mutableStateOf(false) }
    var chromeAutoHiddenAtMs by remember { mutableStateOf(0L) }
    // Soundtrack of what's playing: "tt…" for a movie, "tt…:season:episode" for an episode.
    val soundtrackTarget = remember(currentPlaybackId, mediaType, isTrailer) {
        val parts = currentPlaybackId?.split(':').orEmpty()
        val imdbId = parts.firstOrNull()?.takeIf { !isTrailer && it.matches(Regex("tt\\d+")) }
        when {
            imdbId == null -> null
            mediaType == "movie" -> Triple(imdbId, null, null)
            else -> Triple(imdbId, parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(2)?.toIntOrNull())
        }
    }
    var showSoundtrack by remember { mutableStateOf(false) }
    if (showSoundtrack && soundtrackTarget != null) {
        // Songs of this episode (or movie) in order of appearance. The top slot is for
        // the song playing now once recognition exists (see stremio-soundtrack RECOGNITION.md).
        com.hereliesaz.illumera.ui.soundtrack.SoundtrackDialog(
            type = if (mediaType == "movie") "movie" else "series",
            imdbId = soundtrackTarget.first,
            season = soundtrackTarget.second,
            episode = soundtrackTarget.third,
            onDismiss = { showSoundtrack = false }
        )
    }
    // Frame-packed 3D on a display that can't show it: offer one eye at its true aspect.
    val stereoContext = androidx.compose.ui.platform.LocalContext.current
    val currentSource = sources.firstOrNull { it.id == uiState.currentSourceId }
    val detectedStereo = remember(currentSource?.id) {
        currentSource?.let {
            Stereo3d.detect(it.title, it.name, it.description, it.fileName, it.label)
        } ?: StereoLayout.OFF
    }
    var stereoPromptSourceId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentSource?.id) {
        // Each source starts as its full frame; the choice is per source.
        if (uiState.stereoLayout != StereoLayout.OFF) playbackController.setStereoLayout(StereoLayout.OFF)
        stereoPromptSourceId = currentSource?.id?.takeIf {
            !isTrailer && detectedStereo != StereoLayout.OFF && !Stereo3d.displaySupports3d(stereoContext)
        }
    }
    if (stereoPromptSourceId != null && stereoPromptSourceId == currentSource?.id) {
        val playIn2dFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { playIn2dFocus.requestFocus() } }
        com.hereliesaz.illumera.ui.addons.VoidDialog(
            onDismissRequest = { stereoPromptSourceId = null },
            title = "3D video"
        ) {
            Text(
                "This source is 3D and Disable 3D is on. Play it in 2D?",
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.hereliesaz.illumera.ui.addons.VoidButton(
                    text = "Play in 2D",
                    focusRequester = playIn2dFocus,
                    onClick = {
                        playbackController.setStereoLayout(detectedStereo)
                        stereoPromptSourceId = null
                    }
                )
                com.hereliesaz.illumera.ui.addons.VoidButton(
                    text = "Keep 3D",
                    onClick = { stereoPromptSourceId = null }
                )
                com.hereliesaz.illumera.ui.addons.VoidButton(
                    text = "Turn off Disable 3D",
                    onClick = {
                        Stereo3d.setDisplaySupports3d(stereoContext, true)
                        stereoPromptSourceId = null
                    }
                )
            }
        }
    }
    var showPauseOverlay by remember { mutableStateOf(false) }
    var showSubtitleOffsetBar by remember { mutableStateOf(false) }
    var showSubtitleSizeBar by remember { mutableStateOf(false) }
    var showSubtitleDelayBar by remember { mutableStateOf(false) }
    var showSubtitleColorBar by remember { mutableStateOf(false) }
    var pendingPreviewSeekPosition by remember { mutableStateOf<Long?>(null) }
    var hideControlsSignal by remember { mutableIntStateOf(0) }
    var hideSeekOverlaySignal by remember { mutableIntStateOf(0) }
    var interactionSignal by remember { mutableIntStateOf(0) }

    // Set when onPreviewKeyEvent already handled a back key, so the BackHandler dispatch
    // that follows the same press is swallowed. Cleared by the next non-back key or after
    // a short window, so a later back press (e.g. one that never reached the key handler)
    // isn't silently dropped.
    var consumeNextBackHandler by remember { mutableStateOf(false) }
    LaunchedEffect(consumeNextBackHandler) {
        if (consumeNextBackHandler) {
            delay(CONSUME_BACK_WINDOW_MS)
            consumeNextBackHandler = false
        }
    }

    // Set when the sources panel was opened by handleBackAction() reacting to a dead
    // source, rather than by the user tapping the sources control — closing it in that
    // case should exit to Details (the video is unplayable) instead of returning to the
    // error overlay it was opened from.
    var sourcesPanelOpenedFromError by remember { mutableStateOf(false) }

    // Set when the sources panel was opened as the last stop of the back-key hierarchy
    // (playing → sources list → exit), rather than by the user tapping the sources
    // control — closing it in that case should exit the player, same as the dead-source
    // case above, instead of just returning to the still-playing video underneath.
    var sourcesPanelOpenedAsBackStop by remember { mutableStateOf(false) }

    val hasError = !uiState.errorMessage.isNullOrBlank()

    // --- Autoplay next episode (reset when playback controller changes, i.e. new episode) ---
    // Reset only when the episode changes (controller or playback id), so Back/dismissing a
    // hand-off keeps autoplay from re-firing for the same episode.
    var autoplayCancelled by remember(playbackController, currentPlaybackId) { mutableStateOf(false) }
    var countdownSeconds by remember(playbackController) { mutableIntStateOf(10) }
    var countdownActive by remember(playbackController) { mutableStateOf(false) }
    // Countdown-expiry, STATE_ENDED and the manual "next episode" buttons can all fire
    // onAutoplayNextEpisode for the same episode transition (e.g. ended arrives the same
    // tick the countdown hits zero) — this latch makes sure only one of them triggers it.
    // It only blocks while a hand-off is in progress: once the episode-switch loading/source
    // list that the hand-off opened is dismissed it is reset, so the manual buttons work again.
    var autoplayFired by remember(playbackController) { mutableStateOf(false) }
    var handOffSeen by remember(playbackController) { mutableStateOf(false) }
    // The end of one episode hands off once. The latch above is released when the hand-off ends,
    // but the finished episode's end state can outlive that: without this the ENDED / stall
    // effects fired again and skipped the episode that had just started.
    var endConsumed by remember(playbackController) { mutableStateOf(false) }
    LaunchedEffect(uiState.isEnded, uiState.positionMs, uiState.durationMs, autoplayFired) {
        if (endConsumedShouldReset(uiState.isEnded, uiState.positionMs, uiState.durationMs, autoplayFired)) {
            endConsumed = false
        }
    }
    LaunchedEffect(isEpisodeSwitchLoading, episodeSwitchSources != null) {
        if (isEpisodeSwitchLoading || episodeSwitchSources != null) {
            handOffSeen = true
        } else if (handOffSeen) {
            handOffSeen = false
            autoplayFired = false
        }
    }

    // A hand-off the session never took up (its handler found no next episode, or the sources
    // call failed before any loading state showed) must not leave the latch set for good.
    var handOffAttempts by remember(playbackController) { mutableIntStateOf(0) }
    val handOffInProgressNow by rememberUpdatedState(isEpisodeSwitchLoading || episodeSwitchSources != null)

    /** The single path to the next episode: latches [autoplayFired] and stops the countdown. */
    fun fireNext(): Boolean {
        if (autoplayFired) return false
        val handler = onAutoplayNextEpisode ?: return false
        autoplayFired = true
        endConsumed = true
        countdownActive = false
        handOffAttempts++
        handler(currentSourceUrl)
        return true
    }

    LaunchedEffect(handOffAttempts) {
        if (handOffAttempts == 0) return@LaunchedEffect
        delay(AUTOPLAY_HAND_OFF_TIMEOUT_MS)
        if (autoplayLatchShouldReset(autoplayFired, handOffInProgressNow, handOffAttempts)) {
            autoplayFired = false
        }
    }

    val isNearCompletion = remember(uiState.positionMs, uiState.durationMs, skipSegmentInfo, autoplayThresholdMode, autoplayThresholdPercent, autoplayThresholdSeconds, hasError) {
        if (hasError) return@remember false
        val duration = uiState.durationMs
        val position = uiState.positionMs
        if (duration <= 0L) false
        else {
            // Priority 1: Outro timestamp from IntroDB
            // An outro at or past this file's end belongs to a different cut; use the threshold.
            val outroStart = skipSegmentInfo?.outroStartMs?.takeIf { it in 1 until duration }
            if (outroStart != null) {
                position >= outroStart
            } else if (autoplayThresholdMode == "introdb") {
                // Only IntroDB mode — no fallback threshold
                false
            } else {
                // Configurable threshold fallback
                if (autoplayThresholdMode == "time") {
                    val remaining = duration - position
                    remaining <= autoplayThresholdSeconds * 1000L
                } else {
                    val ratio = position.toDouble() / duration.toDouble()
                    ratio >= autoplayThresholdPercent / 100.0
                }
            }
        }
    }

    // Skip intro visibility — never show during error
    val showSkipIntro = remember(uiState.positionMs, skipSegmentInfo, hasError) {
        if (hasError) return@remember false
        val info = skipSegmentInfo ?: return@remember false
        val start = info.introStartMs ?: return@remember false
        val end = info.introEndMs ?: return@remember false
        start > 0 && end > start && uiState.positionMs in start..end
    }

    // A freshly requested episode is not eligible for the near-end countdown until its own
    // first frame is rendered. This excludes stale/placeholder progress during source hand-off.
    val shouldShowNextEpisode = mayStartAutoplayCountdown(uiState.isReady, uiState.hasRenderedFirstFrame) &&
        autoplayEnabled &&
        isNearCompletion &&
        nextEpisodeInfo != null &&
        onAutoplayNextEpisode != null &&
        !autoplayCancelled &&
        uiState.errorMessage.isNullOrBlank()

    val overlayVisible = countdownActive && nextEpisodeInfo != null && !autoplayCancelled
    val showPlayNextButton = uiState.isEnded &&
        (!autoplayEnabled || autoplayCancelled || !countdownActive) &&
        nextEpisodeInfo != null &&
        onAutoplayNextEpisode != null

    // Start countdown when near completion
    LaunchedEffect(shouldShowNextEpisode) {
        if (shouldShowNextEpisode) {
            countdownSeconds = 10
            countdownActive = true
            // A hand-off already under way keeps its latch; clearing it let a second fire through.
            if (!handOffInProgressNow) autoplayFired = false
        } else {
            countdownActive = false
        }
    }

    // Countdown timer — pauses when video is paused or buffering
    LaunchedEffect(countdownActive, uiState.isPlaying) {
        if (!countdownActive || !uiState.isPlaying) return@LaunchedEffect
        while (countdownSeconds > 0) {
            delay(1_000L)
            if (!countdownActive) return@LaunchedEffect
            countdownSeconds--
        }
        // Countdown finished
        if (countdownActive && !autoplayCancelled && !autoplayFired) {
            if (onAutoplayNextEpisode == null) {
                com.hereliesaz.illumera.crash.AppErrors.e("Autoplay", "Countdown reached zero with no next-episode handler")
            }
            fireNext()
        }
    }

    // The episode ended: autoplay goes on even if the countdown never started (IntroDB-only
    // mode without an outro, unknown duration), as long as the viewer didn't cancel it.
    LaunchedEffect(
        uiState.isEnded, autoplayFired, endConsumed, nextEpisodeInfo != null, autoplayEnabled, autoplayCancelled, hasError
    ) {
        if (uiState.isEnded && !endConsumed &&
            autoplayMayFire(autoplayEnabled, nextEpisodeInfo != null, autoplayCancelled, autoplayFired, hasError)
        ) {
            fireNext()
        }
    }

    // The coroutine must observe current player state without restarting its no-progress timer
    // on every progress emission. LaunchedEffect's keys intentionally exclude position/playing.
    val latestUiState by rememberUpdatedState(uiState)
    LaunchedEffect(
        playbackController, uiState.isEnded, autoplayFired, endConsumed, nextEpisodeInfo != null,
        autoplayEnabled, autoplayCancelled, hasError, uiState.durationMs
    ) {
        if (latestUiState.isEnded || endConsumed || latestUiState.durationMs <= 0L ||
            !autoplayMayFire(autoplayEnabled, nextEpisodeInfo != null, autoplayCancelled, autoplayFired, hasError)
        ) return@LaunchedEffect
        val progress = PositionProgressTracker()
        while (true) {
            delay(1_000L)
            val current = latestUiState
            if (current.isEnded) return@LaunchedEffect
            val now = android.os.SystemClock.elapsedRealtime()
            val noProgress = progress.poll(current.positionMs, now)
            if (isEndWindowStalled(
                    current.positionMs, current.durationMs, current.isPlaying, current.playWhenReady, noProgress
                )
            ) {
                fireNext()
                return@LaunchedEffect
            }
        }
    }

    // An exhausted queue should leave the player through the normal session-end
    // callback so progress is saved and Details is restored. Do not interrupt a
    // pending episode/source selection or an autoplay handoff.
    var completionExitFired by remember(playbackController, currentPlaybackId) {
        mutableStateOf(false)
    }
    LaunchedEffect(
        playbackController,
        currentPlaybackId,
        uiState.isEnded,
        hasError,
        nextEpisodeInfo,
        isEpisodeSwitchLoading,
        episodeSwitchSources,
        episodeSwitchTitle,
        autoplayFired
    ) {
        if (uiState.isEnded && !hasError && nextEpisodeInfo == null &&
            !isEpisodeSwitchLoading && episodeSwitchSources == null &&
            episodeSwitchTitle == null && !autoplayFired && !completionExitFired
        ) {
            completionExitFired = true
            onPlaybackCompleted()
        }
    }

    // Re-focus buttons when controls hide
    LaunchedEffect(showControls, overlayVisible, showPlayNextButton) {
        if (!showControls) {
            when {
                overlayVisible -> runCatching { nextEpisodeFocusRequester.requestFocus() }
                showPlayNextButton -> runCatching { playNextFocusRequester.requestFocus() }
                showSkipIntro -> runCatching { skipIntroFocusRequester.requestFocus() }
            }
        }
    }

    // Also re-focus skip intro when it first appears and controls are not showing
    LaunchedEffect(showSkipIntro) {
        if (showSkipIntro && !showControls && !overlayVisible) {
            runCatching { skipIntroFocusRequester.requestFocus() }
        }
    }

    val headerInfo = remember(title, mediaType, seriesTitle) {
        resolveHeaderInfo(
            title = title,
            mediaType = mediaType,
            seriesTitle = seriesTitle
        )
    }
    val panelOpen = activePanel != PlayerPanel.NONE

    // --- Info panel: what is playing, over the video while the controls show ---
    val infoPanelFocusRequester = remember { FocusRequester() }
    var infoPanelFocused by remember { mutableStateOf(false) }
    var infoPageIndex by remember(currentPlaybackId) { mutableIntStateOf(0) }
    val currentEpisode = remember(episodes, currentPlaybackId, mediaType) {
        val parts = currentPlaybackId?.split(':').orEmpty()
        val season = parts.getOrNull(parts.size - 2)?.toIntOrNull()
        val number = parts.lastOrNull()?.toIntOrNull()
        if (mediaType == "movie" || season == null || number == null) null
        else episodes.firstOrNull { it.season == season && it.episode == number }
    }
    val infoPages = remember(playerInfo, currentEpisode) {
        playerInfo?.let { buildInfoPages(it, currentEpisode) }.orEmpty()
    }
    val showInfoControl = !isTrailer && playerInfo != null && onInfoPanelEnabledChange != null
    val infoPanelVisible = showInfoControl && infoPanelEnabled && infoPages.isNotEmpty() &&
        showControls && !panelOpen && !showSubtitleOffsetBar && !showSubtitleSizeBar &&
        !showSubtitleDelayBar && !showSubtitleColorBar && uiState.errorMessage.isNullOrBlank()
    LaunchedEffect(infoPanelVisible) {
        if (!infoPanelVisible) infoPanelFocused = false
    }
    val displayPositionMs = pendingPreviewSeekPosition ?: uiState.positionMs
    val isPlaybackIntended = uiState.playWhenReady
    val showLoadingOverlay = uiState.errorMessage.isNullOrBlank() &&
        (uiState.isBuffering || !uiState.hasRenderedFirstFrame || playbackStatus != null)
    val canShowPauseOverlay = !isPlaybackIntended &&
        !uiState.isBuffering &&
        uiState.isReady &&
        uiState.hasRenderedFirstFrame &&
        !panelOpen &&
        !showSubtitleOffsetBar &&
        !showSubtitleSizeBar &&
        !showSubtitleDelayBar &&
        !showSubtitleColorBar &&
        uiState.errorMessage.isNullOrBlank()

    fun markInteraction() {
        interactionSignal++
        showPauseOverlay = false
    }

    fun scheduleHideControls() {
        hideControlsSignal++
    }

    fun showControlsTemporarily() {
        showControls = true
        showSeekOverlay = false
        scheduleHideControls()
    }

    fun showSeekOverlayTemporarily() {
        showSeekOverlay = true
        hideSeekOverlaySignal++
    }

    fun closePanel() {
        markInteraction()
        if (activePanel == PlayerPanel.SOURCES && (sourcesPanelOpenedFromError || sourcesPanelOpenedAsBackStop)) {
            // Opened in place of exiting (a dead source, or as the terminal hop of the
            // back-key hierarchy) — closing it should exit the player rather than
            // return to whatever was underneath (a now-meaningless error overlay, or
            // the still-playing video).
            sourcesPanelOpenedFromError = false
            sourcesPanelOpenedAsBackStop = false
            activePanel = PlayerPanel.NONE
            onBack()
            return
        }
        activePanel = PlayerPanel.NONE
        if (showControls) {
            scheduleHideControls()
        }
    }

    // Back-key hierarchy terminal step: leaving an actively playing source goes to its
    // sources list first (mirroring "back while browsing episodes" landing on the season
    // tabs before closing) rather than jumping straight out of the player. A second back
    // (closePanel(), via sourcesPanelOpenedAsBackStop above) then actually exits. Skipped
    // when there's only one source, since there's nothing meaningful to show a list of.
    fun exitPlaybackOrShowSourcesList() {
        if (!sourceListDisabled && sources.size > 1) {
            markInteraction()
            sourcesPanelOpenedAsBackStop = true
            activePanel = PlayerPanel.SOURCES
            showControls = true
            showSeekOverlay = false
        } else {
            onBack()
        }
    }

    fun handleBackAction() {
        when {
            episodeSwitchSources != null || isEpisodeSwitchLoading -> {
                autoplayCancelled = true
                countdownActive = false
                onEpisodeSwitchDismissed?.invoke()
                activePanel = PlayerPanel.EPISODES
                showControls = true
            }
            !uiState.errorMessage.isNullOrBlank() && !panelOpen -> {
                // A dead/unavailable source: go straight to the source list instead of
                // exiting the player. A second back (closePanel, above) exits to Details.
                if (!sourceListDisabled && sources.size > 1) {
                    markInteraction()
                    sourcesPanelOpenedFromError = true
                    activePanel = PlayerPanel.SOURCES
                    showControls = true
                    showSeekOverlay = false
                } else {
                    onBack()
                }
            }
            showSubtitleDelayBar -> {
                markInteraction()
                showSubtitleDelayBar = false
            }
            showSubtitleSizeBar -> {
                markInteraction()
                showSubtitleSizeBar = false
            }
            showSubtitleOffsetBar -> {
                markInteraction()
                showSubtitleOffsetBar = false
            }
            showSubtitleColorBar -> {
                markInteraction()
                showSubtitleColorBar = false
            }
            showPauseOverlay -> {
                markInteraction()
                showPauseOverlay = false
                showControls = true
                showSeekOverlay = false
                if (isPlaybackIntended) {
                    scheduleHideControls()
                }
            }
            panelOpen -> closePanel()
            // Checked before the generic showControls branch below: the countdown overlay's
            // "Press back to cancel" caption promises this exact action, and controls can be
            // visible at the same time as the countdown, so showControls must not shadow it.
            overlayVisible -> {
                autoplayCancelled = true
                countdownActive = false
                showControls = true
                scheduleHideControls()
            }
            showControls -> {
                if (uiState.isEnded && nextEpisodeInfo == null) {
                    exitPlaybackOrShowSourcesList()
                    return
                }
                markInteraction()
                showControls = false
                showSeekOverlay = false
            }
            // The seek bar shown by left/right (or media keys) with the controls hidden:
            // back dismisses it, same as it dismisses the full controls.
            showSeekOverlay -> {
                markInteraction()
                showSeekOverlay = false
                pendingPreviewSeekPosition = null
            }
            // Controls / seek bar just timed out under the user's thumb: swallow this back.
            SystemClock.elapsedRealtime() - chromeAutoHiddenAtMs < BACK_AFTER_AUTO_HIDE_GRACE_MS -> {
                chromeAutoHiddenAtMs = 0L
                markInteraction()
            }
            else -> exitPlaybackOrShowSourcesList()
        }
    }

    fun previewSeekBy(deltaMs: Long) {
        val maxDuration = uiState.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
        val basePosition = pendingPreviewSeekPosition ?: uiState.positionMs.coerceAtLeast(0L)
        val target = (basePosition + deltaMs)
            .coerceAtLeast(0L)
            .coerceAtMost(maxDuration)
        pendingPreviewSeekPosition = target
        showSeekOverlayTemporarily()
    }

    fun commitPreviewSeek() {
        val target = pendingPreviewSeekPosition ?: return
        playbackController.seekTo(target)
        pendingPreviewSeekPosition = null
        showSeekOverlayTemporarily()
    }

    BackHandler {
        if (consumeNextBackHandler) {
            consumeNextBackHandler = false
        } else {
            handleBackAction()
        }
    }

    val episodeSwitchOpen = episodeSwitchSources != null || isEpisodeSwitchLoading

    LaunchedEffect(showControls, isPlaybackIntended, panelOpen, showSubtitleOffsetBar, showSubtitleSizeBar, showSubtitleDelayBar, showSubtitleColorBar, hideControlsSignal, episodeSwitchOpen, infoPanelFocused) {
        // Reading the panel takes longer than the hide delay; Back is the way out of it.
        if (infoPanelFocused) return@LaunchedEffect
        if (!showControls || !isPlaybackIntended || panelOpen || showSubtitleOffsetBar || showSubtitleSizeBar || showSubtitleDelayBar || showSubtitleColorBar) return@LaunchedEffect
        if (!uiState.errorMessage.isNullOrBlank()) return@LaunchedEffect
        if (episodeSwitchOpen) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MS)
        if (showControls && isPlaybackIntended && !panelOpen && !showSubtitleOffsetBar && !showSubtitleSizeBar && !showSubtitleDelayBar && !showSubtitleColorBar) {
            chromeAutoHiddenAtMs = SystemClock.elapsedRealtime()
            showControls = false
        }
    }

    LaunchedEffect(showSeekOverlay, showControls, hideSeekOverlaySignal) {
        if (!showSeekOverlay || showControls) return@LaunchedEffect
        delay(SEEK_OVERLAY_AUTO_HIDE_MS)
        if (showSeekOverlay && !showControls) {
            chromeAutoHiddenAtMs = SystemClock.elapsedRealtime()
            showSeekOverlay = false
        }
    }

    LaunchedEffect(canShowPauseOverlay, interactionSignal) {
        if (!canShowPauseOverlay) {
            showPauseOverlay = false
            return@LaunchedEffect
        }
        delay(PAUSE_OVERLAY_IDLE_MS)
        if (canShowPauseOverlay) {
            showControls = false
            showSeekOverlay = false
            showPauseOverlay = true
        }
    }

    LaunchedEffect(showControls, panelOpen, showSubtitleOffsetBar, showSubtitleSizeBar, showSubtitleDelayBar, showSubtitleColorBar, hasError, episodeSwitchOpen) {
        if (showSubtitleOffsetBar || showSubtitleSizeBar || showSubtitleDelayBar || showSubtitleColorBar) return@LaunchedEffect
        if (overlayVisible || showPlayNextButton || showSkipIntro || hasError) return@LaunchedEffect
        if (episodeSwitchOpen) return@LaunchedEffect

        if (showControls && !panelOpen) {
            delay(250)
            runCatching { playPauseFocusRequester.requestFocus() }
        } else if (!showControls && !panelOpen) {
            runCatching { containerFocusRequester.requestFocus() }
        }
    }

    // Close panels when episode switch source sidebar or loading spinner appears
    LaunchedEffect(episodeSwitchSources, isEpisodeSwitchLoading) {
        if (episodeSwitchSources != null || isEpisodeSwitchLoading) {
            activePanel = PlayerPanel.NONE
            showControls = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { containerFocusRequester.requestFocus() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(containerFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (isBackKey(keyEvent.nativeKeyEvent.keyCode)) {
                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        handleBackAction()
                        consumeNextBackHandler = true
                    }
                    return@onPreviewKeyEvent true
                }

                if (!isBackKey(keyEvent.nativeKeyEvent.keyCode) &&
                    (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN ||
                        keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP)
                ) {
                    consumeNextBackHandler = false
                    markInteraction()
                }

                if (keyEvent.nativeKeyEvent.keyCode != KeyEvent.KEYCODE_CAPTIONS) {
                    return@onPreviewKeyEvent false
                }

                if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_UP) {
                    return@onPreviewKeyEvent true
                }

                if (!panelOpen && !episodeSwitchOpen && subtitleTracks.isNotEmpty()) {
                    showControls = true
                    activePanel = PlayerPanel.SUBTITLES
                }
                true
            }
            .onKeyEvent { keyEvent ->
                if (!isBackKey(keyEvent.nativeKeyEvent.keyCode) &&
                    (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN ||
                        keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP)
                ) {
                    consumeNextBackHandler = false
                    markInteraction()
                }

                // During error, only let back key through (handled in onPreviewKeyEvent)
                if (hasError) return@onKeyEvent false
                if (panelOpen || episodeSwitchOpen) return@onKeyEvent false

                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!showControls) {
                                commitPreviewSeek()
                                return@onKeyEvent true
                            }
                        }
                    }
                    return@onKeyEvent false
                }

                if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
                    return@onKeyEvent false
                }

                when (keyEvent.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> {
                        if (!showControls) {
                            playbackController.togglePlayPause()
                            showControlsTemporarily()
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!showControls) {
                            previewSeekBy(adaptiveSeekDeltaMs(keyEvent.nativeKeyEvent.repeatCount))
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!showControls) {
                            previewSeekBy(-adaptiveSeekDeltaMs(keyEvent.nativeKeyEvent.repeatCount))
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!showControls) {
                            showControlsTemporarily()
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!showControls) {
                            showControlsTemporarily()
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        playbackController.togglePlayPause()
                        showControlsTemporarily()
                        true
                    }

                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        playbackController.seekBy(10_000L)
                        if (showControls) scheduleHideControls() else showSeekOverlayTemporarily()
                        true
                    }

                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        playbackController.seekBy(-10_000L)
                        if (showControls) scheduleHideControls() else showSeekOverlayTemporarily()
                        true
                    }

                    else -> false
                }
            }
            .pointerInput(showControls, panelOpen, episodeSwitchOpen, hasError) {
                detectTapGestures(onTap = {
                    if (hasError || panelOpen || episodeSwitchOpen) return@detectTapGestures
                    markInteraction()
                    if (showControls) {
                        showControls = false
                        showSeekOverlay = false
                    } else {
                        showControlsTemporarily()
                    }
                })
            }
    ) {
        // Darken + blur the video behind any sliding-in panel (sources, episodes,
        // subtitles, audio) so it's unmistakable which layer is actually interactive,
        // and behind the loading step feed so its text stands clear.
        val videoBlur by animateDpAsState(
            targetValue = if (panelOpen || episodeSwitchOpen || showLoadingOverlay) 16.dp else 0.dp,
            animationSpec = tween(durationMillis = 300),
            label = "player_video_blur"
        )
        ComposePlayerSurface(
            renderSurface = renderSurface,
            modifier = Modifier.fillMaxSize().blur(videoBlur)
        )

        AnimatedVisibility(
            visible = showPauseOverlay,
            enter = fadeIn(animationSpec = tween(320)),
            exit = fadeOut(animationSpec = tween(220))
        ) {
            PauseBrandOverlay(
                logoUrl = logoUrl,
                primaryText = headerInfo.primaryText
            )
        }

        AnimatedVisibility(
            visible = showLoadingOverlay,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(120))
        ) {
            LoadingOverlay(
                snapshot = LoadingSnapshot(
                    torrentProgress = torrentProgress,
                    isReady = uiState.isReady,
                    hasRenderedFirstFrame = uiState.hasRenderedFirstFrame,
                    isBuffering = uiState.isBuffering,
                    statusMessage = playbackStatus
                ),
                debridSources = debridSources,
                statuses = debridStatuses,
                onRefreshStatuses = onRefreshDebridStatuses
            )
        }

        AnimatedVisibility(
            visible = !isTrailer && showControls && !panelOpen && !showSubtitleOffsetBar && !showSubtitleSizeBar && !showSubtitleDelayBar && !showSubtitleColorBar && uiState.errorMessage.isNullOrBlank(),
            enter = slideInVertically(animationSpec = tween(200)) { -it } + fadeIn(animationSpec = tween(200)),
            exit = slideOutVertically(animationSpec = tween(200)) { -it } + fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 74.dp, end = 36.dp)
        ) {
            PlayerHeader(
                primaryText = headerInfo.primaryText,
                secondaryText = headerInfo.secondaryText,
                durationMs = uiState.durationMs,
                positionMs = displayPositionMs,
                isPlaying = isPlaybackIntended
            )
        }

        if (showControls && !panelOpen) {
            Mvc3dReadout(Modifier.align(Alignment.TopStart).padding(24.dp))
        }

        AnimatedVisibility(
            visible = showControls && !panelOpen && !showSubtitleOffsetBar && !showSubtitleSizeBar && !showSubtitleDelayBar && !showSubtitleColorBar && uiState.errorMessage.isNullOrBlank(),
            enter = slideInVertically(animationSpec = tween(200)) { it } + fadeIn(animationSpec = tween(200)),
            exit = slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(animationSpec = tween(200))
        ) {
            PlayerControlsOverlay(
                currentPositionMs = displayPositionMs,
                durationMs = uiState.durationMs,
                isPlaying = isPlaybackIntended,
                showSourceControl = !isTrailer && !sourceListDisabled && selectableSources.size > 1,
                showNextSourceControl = !isTrailer && !sourceListDisabled && selectableSources.count { it.id !in excludedSourceIds } > 1,
                showNextEpisodeControl = !isTrailer && nextEpisodeInfo != null && onAutoplayNextEpisode != null,
                showAudioControl = !isTrailer && audioTracks.isNotEmpty(),
                showSubtitleControl = !isTrailer && subtitleTracks.isNotEmpty(),
                playPauseFocusRequester = playPauseFocusRequester,
                seekBarFocusRequester = seekBarFocusRequester,
                onPlayPause = {
                    markInteraction()
                    playbackController.togglePlayPause()
                    showControlsTemporarily()
                },
                onSeekBy = { deltaMs ->
                    markInteraction()
                    pendingPreviewSeekPosition = null
                    playbackController.seekBy(deltaMs)
                    scheduleHideControls()
                },
                onNextSource = {
                    markInteraction()
                    if (sourcesNotLoaded) {
                        onSkipSourceBeforeLoad?.invoke()
                    } else {
                        val currentIndex = sources.indexOfFirst { it.id == uiState.currentSourceId }
                        val ordered = if (currentIndex >= 0) {
                            sources.drop(currentIndex + 1) + sources.take(currentIndex + 1)
                        } else {
                            sources
                        }
                        ordered.firstOrNull { it.id != uiState.currentSourceId && it.id !in excludedSourceIds }
                            ?.let { playbackController.selectSource(it.id) }
                    }
                    showControlsTemporarily()
                },
                onNextEpisode = {
                    markInteraction()
                    fireNext()
                },
                onShowSourcesPanel = {
                    markInteraction()
                    activePanel = PlayerPanel.SOURCES
                    showControls = true
                    showSeekOverlay = false
                },
                onShowAudioPanel = {
                    markInteraction()
                    activePanel = PlayerPanel.AUDIO
                    showControls = true
                    showSeekOverlay = false
                },
                onShowSubtitlePanel = {
                    markInteraction()
                    activePanel = PlayerPanel.SUBTITLES
                    showControls = true
                    showSeekOverlay = false
                },
                onToggleResizeMode = {
                    markInteraction()
                    val nextMode = when (uiState.resizeMode) {
                        0 -> 4 // Fit -> Zoom
                        4 -> 3 // Zoom -> Fill
                        3 -> 5 // Fill -> Encoded Zoom
                        else -> 0 // Encoded Zoom -> Fit
                    }
                    playbackController.setResizeMode(nextMode)
                    showControlsTemporarily()
                },
                showSoundtrackControl = soundtrackTarget != null,
                showStereoControl = detectedStereo != StereoLayout.OFF || uiState.stereoLayout != StereoLayout.OFF,
                stereoLayout = uiState.stereoLayout,
                onCycleStereo = {
                    markInteraction()
                    // 3D → 2D (detected packing) → 2D (other packing, if detection guessed wrong) → 3D
                    val first = detectedStereo.takeIf { it != StereoLayout.OFF } ?: StereoLayout.SIDE_BY_SIDE
                    val second = if (first == StereoLayout.SIDE_BY_SIDE) StereoLayout.TOP_BOTTOM else StereoLayout.SIDE_BY_SIDE
                    playbackController.setStereoLayout(
                        when (uiState.stereoLayout) {
                            StereoLayout.OFF -> first
                            first -> second
                            else -> StereoLayout.OFF
                        }
                    )
                    showControlsTemporarily()
                },
                onShowSoundtrack = {
                    markInteraction()
                    showSoundtrack = true
                },
                showEpisodesControl = episodes.isNotEmpty() && onEpisodeSelected != null,
                onShowEpisodesPanel = {
                    markInteraction()
                    activePanel = PlayerPanel.EPISODES
                    showControls = true
                    showSeekOverlay = false
                },
                onResetHideTimer = {
                    markInteraction()
                    scheduleHideControls()
                },
                onExitPlayer = onBack,
                showInfoControl = showInfoControl,
                infoEnabled = infoPanelEnabled,
                onToggleInfo = {
                    markInteraction()
                    onInfoPanelEnabledChange?.invoke(!infoPanelEnabled)
                    scheduleHideControls()
                },
                infoPanelVisible = infoPanelVisible,
                infoPages = infoPages,
                infoPageIndex = infoPageIndex,
                onInfoPageChange = { infoPageIndex = it },
                infoPanelFocusRequester = infoPanelFocusRequester,
                onInfoPanelFocusChange = { infoPanelFocused = it }
            )
        }

        AnimatedVisibility(
            visible = showSeekOverlay && !showControls && !panelOpen && uiState.errorMessage.isNullOrBlank(),
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            SeekOverlay(
                currentPositionMs = displayPositionMs,
                durationMs = uiState.durationMs
            )
        }

        if (!uiState.errorMessage.isNullOrBlank()) {
            val context = LocalContext.current
            val pageUrl = if (isUnreadableSourceMessage(uiState.errorMessage)) {
                sources.firstOrNull { it.id == uiState.currentSourceId }?.url
                    ?.takeIf { it.startsWith("http", ignoreCase = true) }
            } else null
            PlayerErrorOverlay(
                errorMessage = uiState.errorMessage.orEmpty(),
                onBack = onBack,
                onSwitchSource = if (sources.size > 1) {
                    {
                        markInteraction()
                        sourcesPanelOpenedFromError = true
                        activePanel = PlayerPanel.SOURCES
                        showControls = true
                        showSeekOverlay = false
                    }
                } else null,
                onRetry = {
                    markInteraction()
                    playbackController.retryPlayback()
                },
                // A source that is a web page rather than a video file can still be looked at:
                // open its address in the app's browser.
                onOpenPage = pageUrl?.let { url ->
                    { context.openInAppBrowser(url) }
                }
            )
        }

        PlayerSourceSidebar(
            visible = activePanel == PlayerPanel.SOURCES,
            title = headerInfo.primaryText,
            onClose = { closePanel() },
            sources = selectableSources,
            currentSourceId = if (sourcesNotLoaded) availableSources.firstOrNull()?.id else uiState.currentSourceId,
            excludedSourceIds = excludedSourceIds,
            sourceListDisabled = sourceListDisabled,
            debridStatuses = debridStatuses,
            onRefreshDebridStatuses = onRefreshDebridStatuses,
            onToggleSourceExcluded = { sourceId ->
                playbackController.setSourceExcluded(sourceId, sourceId !in excludedSourceIds)
            },
            onToggleSourceListDisabled = {
                playbackController.setSourceListDisabled(!sourceListDisabled)
            },
            onSelectSource = { sourceId ->
                if (sourcesNotLoaded) onSelectSourceBeforeLoad?.invoke(sourceId)
                else playbackController.selectSource(sourceId)
                // A real attempt to play the new source, not a dismissal — don't exit to Details.
                sourcesPanelOpenedFromError = false
                sourcesPanelOpenedAsBackStop = false
                closePanel()
                showSubtitleOffsetBar = false
                showSubtitleSizeBar = false
                showSubtitleDelayBar = false
                showSubtitleColorBar = false
            }
        )

        PlayerEpisodeSidebar(
            visible = activePanel == PlayerPanel.EPISODES && episodeSwitchSources == null && !isEpisodeSwitchLoading,
            episodes = episodes,
            currentPlaybackId = currentPlaybackId,
            onClose = { closePanel() },
            onEpisodeSelected = { episode ->
                onEpisodeSelected?.invoke(episode, currentSourceUrl)
            }
        )

        EpisodeSwitchSourceSidebar(
            visible = episodeSwitchSources != null,
            title = episodeSwitchTitle ?: "",
            sources = episodeSwitchSources,
            onClose = {
                autoplayCancelled = true
                countdownActive = false
                onEpisodeSwitchDismissed?.invoke()
                activePanel = PlayerPanel.EPISODES
                showControls = true
            },
            onSelectSource = { sourceUrl ->
                onEpisodeSwitchSourceSelected?.invoke(sourceUrl)
            }
        )

        // Centered loading spinner for auto-resolve paths (binge group, auto-select)
        if (isEpisodeSwitchLoading && episodeSwitchSources == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        AudioSelectionSidePanel(
            visible = activePanel == PlayerPanel.AUDIO,
            title = "Audio Tracks",
            audioTracks = audioTracks,
            selectedAudioId = uiState.selectedAudioTrackId,
            onClose = { closePanel() },
            onSelectTrack = { trackId ->
                markInteraction()
                playbackController.selectAudioTrack(trackId)
            }
        )

        SubtitleSelectionSidePanel(
            visible = activePanel == PlayerPanel.SUBTITLES,
            title = "Subtitles",
            subtitleTracks = subtitleTracks,
            selectedSubtitleId = uiState.selectedSubtitleTrackId,
            onClose = { closePanel() },
            onSelectTrack = { trackId ->
                markInteraction()
                playbackController.selectSubtitleTrack(trackId)
            },
            onShowOffsetBar = {
                closePanel()
                showSubtitleOffsetBar = true
            },
            onShowSizeBar = {
                closePanel()
                showSubtitleSizeBar = true
            },
            onShowDelayBar = {
                closePanel()
                showSubtitleDelayBar = true
            },
            onShowColorBar = {
                closePanel()
                showSubtitleColorBar = true
            }
        )

        SubtitleOffsetTopBar(
            visible = showSubtitleOffsetBar,
            offsetPercent = uiState.subtitleVerticalOffsetPercent,
            isPlaying = isPlaybackIntended,
            onPlayPause = {
                markInteraction()
                playbackController.togglePlayPause()
            },
            onDecrement = {
                markInteraction()
                playbackController.setSubtitleVerticalOffset(uiState.subtitleVerticalOffsetPercent - 1)
            },
            onIncrement = {
                markInteraction()
                playbackController.setSubtitleVerticalOffset(uiState.subtitleVerticalOffsetPercent + 1)
            },
            onClose = {
                markInteraction()
                showSubtitleOffsetBar = false
                showControls = true
                scheduleHideControls()
                runCatching { playPauseFocusRequester.requestFocus() }
            }
        )

        SubtitleSizeTopBar(
            visible = showSubtitleSizeBar,
            sizePercent = uiState.subtitleSizePercent,
            isPlaying = isPlaybackIntended,
            onPlayPause = {
                markInteraction()
                playbackController.togglePlayPause()
            },
            onDecrement = {
                markInteraction()
                playbackController.setSubtitleSize(uiState.subtitleSizePercent - 10)
            },
            onIncrement = {
                markInteraction()
                playbackController.setSubtitleSize(uiState.subtitleSizePercent + 10)
            },
            onClose = {
                markInteraction()
                showSubtitleSizeBar = false
                showControls = true
                scheduleHideControls()
                runCatching { playPauseFocusRequester.requestFocus() }
            }
        )

        SubtitleDelayTopBar(
            visible = showSubtitleDelayBar,
            delayMs = uiState.subtitleDelayMs,
            isPlaying = isPlaybackIntended,
            onPlayPause = {
                markInteraction()
                playbackController.togglePlayPause()
            },
            onDecrement = {
                markInteraction()
                playbackController.setSubtitleDelay(uiState.subtitleDelayMs - 100L)
            },
            onIncrement = {
                markInteraction()
                playbackController.setSubtitleDelay(uiState.subtitleDelayMs + 100L)
            },
            onClose = {
                markInteraction()
                showSubtitleDelayBar = false
                showControls = true
                scheduleHideControls()
                runCatching { playPauseFocusRequester.requestFocus() }
            }
        )

        SubtitleColorTopBar(
            visible = showSubtitleColorBar,
            currentTextColor = uiState.subtitleTextColor,
            currentBackgroundColor = uiState.subtitleBackgroundColor,
            isPlaying = isPlaybackIntended,
            onPlayPause = {
                markInteraction()
                playbackController.togglePlayPause()
            },
            onSetTextColor = { color ->
                markInteraction()
                playbackController.setSubtitleTextColor(color)
            },
            onSetBackgroundColor = { color ->
                markInteraction()
                playbackController.setSubtitleBackgroundColor(color)
            },
            onClose = {
                markInteraction()
                showSubtitleColorBar = false
                showControls = true
                scheduleHideControls()
                runCatching { playPauseFocusRequester.requestFocus() }
            }
        )

        // Animate bottom padding so buttons move above controls when visible
        val controlsVisible = showControls && !panelOpen && !showSubtitleOffsetBar && !showSubtitleSizeBar && !showSubtitleDelayBar && !showSubtitleColorBar && uiState.errorMessage.isNullOrBlank()
        val buttonBottomPadding by animateDpAsState(
            targetValue = if (controlsVisible) 120.dp else 32.dp,
            animationSpec = tween(200),
            label = "buttonBottomPadding"
        )

        // Skip intro button
        AnimatedVisibility(
            visible = showSkipIntro && !overlayVisible && !panelOpen,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = buttonBottomPadding)
        ) {
            SkipIntroButton(
                onSkip = {
                    skipSegmentInfo?.introEndMs?.let { endMs ->
                        playbackController.seekTo(endMs)
                    }
                },
                focusRequester = skipIntroFocusRequester
            )
        }

        // Next episode countdown button
        AnimatedVisibility(
            visible = countdownActive && nextEpisodeInfo != null && !autoplayCancelled && !panelOpen,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = buttonBottomPadding)
        ) {
            nextEpisodeInfo?.let { info ->
                NextEpisodeButton(
                    info = info,
                    countdownSeconds = countdownSeconds,
                    onPlayNow = { fireNext() },
                    focusRequester = nextEpisodeFocusRequester
                )
            }
        }

        // Play next episode button (shown after ended + user cancelled countdown)
        AnimatedVisibility(
            visible = showPlayNextButton,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = buttonBottomPadding)
        ) {
            PlayNextEpisodeButton(
                onPlayNext = { fireNext() },
                focusRequester = playNextFocusRequester
            )
        }
    }
}

@Composable
private fun NextEpisodeButton(
    info: NextEpisodeInfo,
    countdownSeconds: Int,
    onPlayNow: () -> Unit,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "nextEpScale")
    val colors = buttonColors(focused = isFocused)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .height(40.dp)
                .scale(scale)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.container)
                .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
                .clickable(interactionSource = interactionSource, indication = null) { onPlayNow() }
                .focusRequester(focusRequester)
                .focusable(interactionSource = interactionSource)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.SkipNext,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                "NEXT EPISODE IN $countdownSeconds...",
                color = colors.content,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Press back to cancel",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(0.5f)
        )
    }
}

@Composable
private fun PlayNextEpisodeButton(
    onPlayNext: () -> Unit,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "playNextScale")
    val colors = buttonColors(focused = isFocused)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Row(
        modifier = Modifier
            .padding(32.dp)
            .height(40.dp)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onPlayNext() }
            .focusRequester(focusRequester)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.SkipNext,
            contentDescription = null,
            tint = colors.content,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            "PLAY NEXT EPISODE",
            color = colors.content,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}

@Composable
private fun SkipIntroButton(
    onSkip: () -> Unit,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "skipIntroScale")
    val colors = buttonColors(focused = isFocused)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Row(
        modifier = Modifier
            .padding(32.dp)
            .height(40.dp)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onSkip() }
            .focusRequester(focusRequester)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.SkipNext,
            contentDescription = null,
            tint = colors.content,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            "SKIP INTRO",
            color = colors.content,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}

@Composable
private fun PlayerControlsOverlay(
    currentPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    showSourceControl: Boolean,
    showNextSourceControl: Boolean,
    showNextEpisodeControl: Boolean,
    showAudioControl: Boolean,
    showSubtitleControl: Boolean,
    playPauseFocusRequester: FocusRequester,
    seekBarFocusRequester: FocusRequester,
    onPlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onNextSource: () -> Unit,
    onNextEpisode: () -> Unit,
    onShowSourcesPanel: () -> Unit,
    onShowAudioPanel: () -> Unit,
    onShowSubtitlePanel: () -> Unit,
    onToggleResizeMode: () -> Unit,
    showEpisodesControl: Boolean = false,
    onShowEpisodesPanel: () -> Unit = {},
    showSoundtrackControl: Boolean = false,
    showStereoControl: Boolean = false,
    stereoLayout: StereoLayout = StereoLayout.OFF,
    onCycleStereo: () -> Unit = {},
    onShowSoundtrack: () -> Unit = {},
    onResetHideTimer: () -> Unit,
    onExitPlayer: () -> Unit,
    showInfoControl: Boolean = false,
    infoEnabled: Boolean = false,
    onToggleInfo: () -> Unit = {},
    infoPanelVisible: Boolean = false,
    infoPages: List<InfoPage> = emptyList(),
    infoPageIndex: Int = 0,
    onInfoPageChange: (Int) -> Unit = {},
    infoPanelFocusRequester: FocusRequester = remember { FocusRequester() },
    onInfoPanelFocusChange: (Boolean) -> Unit = {}
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.15f to Color.Black.copy(alpha = 0.05f),
                            0.3f to Color.Black.copy(alpha = 0.14f),
                            0.45f to Color.Black.copy(alpha = 0.28f),
                            0.6f to Color.Black.copy(alpha = 0.44f),
                            0.75f to Color.Black.copy(alpha = 0.60f),
                            0.88f to Color.Black.copy(alpha = 0.74f),
                            1.0f to Color.Black.copy(alpha = 0.82f)
                        )
                    )
                )
        )

        if (infoPanelVisible) {
            PlayerInfoPanel(
                pages = infoPages,
                pageIndex = infoPageIndex,
                onPageChange = onInfoPageChange,
                focusRequester = infoPanelFocusRequester,
                downFocusRequester = seekBarFocusRequester,
                onInteraction = onResetHideTimer,
                onFocusChange = onInfoPanelFocusChange,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 28.dp, bottom = 164.dp)
                    .fillMaxWidth(0.55f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 28.dp, vertical = 20.dp)
        ) {
            FocusableSeekBar(
                currentPosition = currentPositionMs,
                duration = durationMs,
                onSeekBy = onSeekBy,
                onFocused = onResetHideTimer,
                focusRequester = seekBarFocusRequester,
                downFocusRequester = playPauseFocusRequester,
                upFocusRequester = if (infoPanelVisible) infoPanelFocusRequester else null
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ControlButton(
                        icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        onClick = onPlayPause,
                        focusRequester = playPauseFocusRequester,
                        onFocused = onResetHideTimer,
                        upFocusRequester = seekBarFocusRequester,
                        buttonSize = 54.dp,
                        iconSize = 29.dp
                    )

                    if (showNextEpisodeControl) {
                        ControlButton(
                            icon = Icons.Default.SkipNext,
                            contentDescription = "Next episode",
                            onClick = onNextEpisode,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 20.dp
                        )
                    }

                    if (showNextSourceControl) {
                        ControlButton(
                            icon = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Next source",
                            onClick = onNextSource,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 20.dp
                        )
                    }

                    if (showSubtitleControl) {
                        ControlButton(
                            icon = Icons.Default.ClosedCaption,
                            contentDescription = "Subtitles",
                            onClick = onShowSubtitlePanel,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 18.dp
                        )
                    }

                    if (showAudioControl) {
                        ControlButton(
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Audio tracks",
                            onClick = onShowAudioPanel,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 20.dp
                        )
                    }

                    if (showEpisodesControl) {
                        ControlButton(
                            icon = Icons.Default.VideoLibrary,
                            contentDescription = "Episodes",
                            onClick = onShowEpisodesPanel,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 18.dp
                        )
                    }

                    if (showSoundtrackControl) {
                        ControlButton(
                            icon = Icons.Default.MusicNote,
                            contentDescription = "Soundtrack",
                            onClick = onShowSoundtrack,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 18.dp
                        )
                    }

                    if (showStereoControl) {
                        ControlButton(
                            icon = Icons.Default._3dRotation,
                            contentDescription = when (stereoLayout) {
                                StereoLayout.OFF -> "Play in 2D"
                                StereoLayout.SIDE_BY_SIDE -> "2D (side-by-side) — switch to top-bottom"
                                StereoLayout.TOP_BOTTOM -> "2D (top-bottom) — back to 3D"
                            },
                            label = when (stereoLayout) {
                                StereoLayout.OFF -> "Play in 2D"
                                StereoLayout.SIDE_BY_SIDE -> "Top-bottom"
                                StereoLayout.TOP_BOTTOM -> "Back to 3D"
                            },
                            onClick = onCycleStereo,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 18.dp
                        )
                    }

                    ControlButton(
                        icon = Icons.Default.AspectRatio,
                        contentDescription = "Aspect Ratio / Resize Mode",
                        label = "Aspect ratio",
                        onClick = onToggleResizeMode,
                        onFocused = onResetHideTimer,
                        buttonSize = 44.dp,
                        iconSize = 18.dp
                    )

                    if (showSourceControl || showAudioControl || showSubtitleControl) {
                        ControlButton(
                            icon = Icons.Default.SwapHoriz,
                            contentDescription = "More sources",
                            onClick = onShowSourcesPanel,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 18.dp
                        )
                    }

                    // Shows or hides the info panel for every video.
                    if (showInfoControl) {
                        ControlButton(
                            icon = if (infoEnabled) Icons.Filled.Info else Icons.Outlined.InfoOutlined,
                            contentDescription = if (infoEnabled) "Hide info" else "Show info",
                            onClick = onToggleInfo,
                            onFocused = onResetHideTimer,
                            buttonSize = 44.dp,
                            iconSize = 18.dp,
                            active = infoEnabled
                        )
                    }

                    // Last in the row: exit directly to the current title's Details, never the sources
                    // panel or the next queue item.
                    ControlButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Exit player",
                        onClick = onExitPlayer,
                        onFocused = onResetHideTimer,
                        buttonSize = 44.dp,
                        iconSize = 20.dp
                    )
                }

                Text(
                    text = "${formatTime(currentPositionMs)} \u2022 ${formatTime(durationMs)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.95f)
                )
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    buttonSize: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    /** A toggle that is on: drawn brighter than a plain button when not focused. */
    active: Boolean = false,
    /** Shown when focused; [contentDescription] when it is short enough to read. */
    label: String = contentDescription
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val colors = buttonColors(
        focused = isFocused,
        emphasis = if (active) ButtonEmphasis.Selected else ButtonEmphasis.Normal
    )
    // A circle when square, a pill once it has bubbled out; animated as on the details screen.
    val shape = RoundedCornerShape(percent = 50)
    val border = Border(BorderStroke(colors.borderWidth, colors.border), shape = shape)
    val width by animateDpAsState(
        targetValue = if (isFocused) bubbleWidthDp(buttonSize.value.toInt(), label).dp else buttonSize,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "bubbleWidth"
    )
    val textAlpha by animateFloatAsState(if (isFocused) 1f else 0f, tween(200), label = "textAlpha")
    val textOffset by animateDpAsState(
        targetValue = if (isFocused) 0.dp else (-8).dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "textOffset"
    )

    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .width(width)
            .height(buttonSize)
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester)
                else Modifier
            )
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onFocusChanged {
                if (it.isFocused) onFocused?.invoke()
            }
            .touchClick(onClick = onClick),
        colors = IconButtonDefaults.colors(
            containerColor = colors.container,
            focusedContainerColor = colors.container,
            contentColor = colors.content,
            focusedContentColor = colors.content
        ),
        border = IconButtonDefaults.border(border = border, focusedBorder = border),
        shape = IconButtonDefaults.shape(shape = shape)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize)
            )
            if (isFocused) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = label.uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer {
                        alpha = textAlpha
                        translationX = textOffset.toPx()
                    }
                )
            }
        }
    }
}

@Composable
private fun FocusableSeekBar(
    currentPosition: Long,
    duration: Long,
    onSeekBy: (Long) -> Unit,
    onFocused: () -> Unit,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val latestPosition = rememberUpdatedState(currentPosition)
    val latestDuration = rememberUpdatedState(duration)
    // Tracks the position last requested mid-drag, so consecutive scrub deltas stack
    // against each other rather than against the player's actual (async, laggier)
    // reported position — otherwise a fast drag would stutter/overshoot.
    var lastRequestedPositionMs by remember { mutableStateOf<Long?>(null) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            // Visually a 4-5dp track inside an 18dp box (see ProgressBar below), but the
            // touch area is grown to Android's 48dp minimum target size so it's easy to
            // grab and drag with a finger. Only drags seek (a plain tap doesn't); D-pad
            // left/right seek when focused. The bar stays centered within it.
            .height(48.dp)
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester)
                else Modifier
            )
            .focusProperties {
                if (downFocusRequester != null) down = downFocusRequester
                if (upFocusRequester != null) up = upFocusRequester
            }
            .onFocusChanged {
                if (it.isFocused) onFocused()
            }
            .pointerInput(Unit) {
                fun seekToRatio(ratio: Float) {
                    val totalDuration = latestDuration.value
                    if (totalDuration <= 0) return
                    val target = (ratio.coerceIn(0f, 1f) * totalDuration).toLong()
                    val base = lastRequestedPositionMs ?: latestPosition.value
                    onSeekBy(target - base)
                    lastRequestedPositionMs = target
                }
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (size.width > 0) {
                            onFocused()
                            seekToRatio(offset.x / size.width.toFloat())
                        }
                    },
                    onDragEnd = { lastRequestedPositionMs = null },
                    onDragCancel = { lastRequestedPositionMs = null },
                    onHorizontalDrag = { change, _ ->
                        if (size.width > 0) {
                            seekToRatio(change.position.x / size.width.toFloat())
                        }
                    }
                )
            }
            .onKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
                    return@onKeyEvent false
                }
                when (keyEvent.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onFocused()
                        onSeekBy(adaptiveSeekDeltaMs(keyEvent.nativeKeyEvent.repeatCount))
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onFocused()
                        onSeekBy(-adaptiveSeekDeltaMs(keyEvent.nativeKeyEvent.repeatCount))
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.Center
    ) {
        ProgressBar(
            currentPosition = currentPosition,
            duration = duration,
            isFocused = isFocused
        )
    }
}

@Composable
private fun ProgressBar(
    currentPosition: Long,
    duration: Long,
    isFocused: Boolean = false
) {
    val progress = if (duration > 0) {
        (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(100),
        label = "progress"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp)
    ) {
        val trackHeight = if (isFocused) 5.dp else 4.dp
        val thumbSize = if (isFocused) 12.dp else 9.dp
        val clampedProgress = animatedProgress.coerceIn(0f, 1f)
        val thumbOffset = (maxWidth - thumbSize) * clampedProgress

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .height(trackHeight)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.34f))
        )

        val primaryColor = MaterialTheme.colorScheme.primary

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(clampedProgress)
                .height(trackHeight)
                .clip(RoundedCornerShape(999.dp))
                .background(primaryColor)
        )

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = thumbOffset)
                .size(thumbSize)
                .clip(CircleShape)
                .background(primaryColor)
        )
    }
}

@Composable
private fun SeekOverlay(
    currentPositionMs: Long,
    durationMs: Long
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        ProgressBar(
            currentPosition = currentPositionMs,
            duration = durationMs
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${formatTime(currentPositionMs)} / ${formatTime(durationMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.9f)
            )
        }
    }
}

@Composable
private fun PlayerHeader(
    primaryText: String,
    secondaryText: String?,
    durationMs: Long = 0L,
    positionMs: Long = 0L,
    isPlaying: Boolean = true
) {
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = primaryText,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!secondaryText.isNullOrBlank()) {
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (durationMs > 0L && isPlaying) {
            val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
            val endTime = remember(remainingMs / 60_000) {
                val formatter = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
                formatter.format(java.util.Date(System.currentTimeMillis() + remainingMs))
            }
            Text(
                text = "Ends at $endTime",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun PauseBrandOverlay(
    logoUrl: String?,
    primaryText: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 66.dp, end = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = logoUrl,
                    contentDescription = primaryText,
                    // Was a hardcoded 360dp with no surrounding width constraint — on a
                    // phone screen (minus this Column's 102dp of horizontal padding)
                    // that overflows past the screen edge. Cap instead of fix.
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                        .height(120.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(
                    text = primaryText,
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PlayerErrorOverlay(
    errorMessage: String,
    onBack: () -> Unit,
    onSwitchSource: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onOpenPage: (() -> Unit)? = null
) {
    val backFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { backFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusable(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            PlayerStatusPill(
                text = errorMessage,
                background = Color(0xFF8B1E1E).copy(alpha = 0.85f)
            )
            Spacer(modifier = Modifier.height(24.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlayerErrorButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = "BACK",
                    onClick = onBack,
                    focusRequester = backFocusRequester
                )
                if (onRetry != null) {
                    PlayerErrorButton(
                        icon = Icons.Default.Refresh,
                        label = "RETRY",
                        onClick = onRetry
                    )
                }
                if (onSwitchSource != null) {
                    PlayerErrorButton(
                        icon = Icons.Default.SwapHoriz,
                        label = "SWITCH SOURCE",
                        onClick = onSwitchSource
                    )
                }
                if (onOpenPage != null) {
                    PlayerErrorButton(
                        icon = Icons.Default.Refresh,
                        label = "OPEN PAGE",
                        onClick = onOpenPage
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerErrorButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "errorBtnScale")
    val colors = buttonColors(focused = isFocused)

    Row(
        modifier = Modifier
            .height(40.dp)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusRequester(focusRequester)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = colors.content,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            label,
            color = colors.content,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}

@Composable
private fun PlayerStatusPill(
    text: String,
    background: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The most debrid rows the loading overlay lists; older ones fold into "+N more". */
private const val MAX_DEBRID_ROWS = 8

@Composable
private fun LoadingOverlay(
    snapshot: LoadingSnapshot,
    debridSources: List<DebridSourceEntry>,
    statuses: Map<String, DebridSourceStatus>,
    onRefreshStatuses: (suspend () -> Unit)?
) {
    // Where each source sent to debrid stands; read again every few seconds while any is listed.
    val listed = debridSources.isNotEmpty()
    LaunchedEffect(listed, onRefreshStatuses) {
        while (listed && onRefreshStatuses != null) {
            onRefreshStatuses()
            delay(com.hereliesaz.illumera.data.debrid.DEBRID_PROGRESS_POLL_MS)
        }
    }

    // The video behind is blurred by the scaffold; this darkens it and shows the step feed.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        LoadingStepFeed(snapshot = snapshot)
        // Immediately under the feed (its newest row ends just below the center), in the same
        // type: every source this title sent to debrid, each with its own progress. A source the
        // app could not tell apart by hash still shows as one row, from the live snapshot.
        val rows = if (debridSources.isNotEmpty()) {
            debridSources.map { entry -> DebridRow(entry.label, statuses[entry.infoHash]) }
        } else if (snapshot.isDebrid) {
            val percent = snapshot.debridPercent()
            listOf(
                DebridRow(
                    "Debrid",
                    percent?.let { DebridSourceStatus(DebridSourceStatus.Kind.DOWNLOADING, it) }
                        ?: DebridSourceStatus(DebridSourceStatus.Kind.ADDING)
                )
            )
        } else emptyList()
        if (rows.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.fillMaxHeight(0.5f))
                Spacer(Modifier.height(20.dp))
                val shown = rows.takeLast(MAX_DEBRID_ROWS)
                Column(
                    modifier = Modifier.width(460.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    shown.forEach { row -> DebridProgressRow(row) }
                    val hidden = rows.size - shown.size
                    if (hidden > 0) {
                        Text(
                            text = "+$hidden more",
                            color = Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

private data class DebridRow(val label: String, val status: DebridSourceStatus?)

@Composable
private fun DebridProgressRow(row: DebridRow) {
    val status = row.status
    val detail = when (status?.kind) {
        DebridSourceStatus.Kind.READY -> "100%"
        DebridSourceStatus.Kind.ADDING -> "adding"
        DebridSourceStatus.Kind.DOWNLOADING -> status?.percent?.let { "$it%" } ?: "downloading"
        null -> "not added"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "${row.label} · $detail",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        val barModifier = Modifier.fillMaxWidth().padding(top = 2.dp)
        when {
            status?.kind == DebridSourceStatus.Kind.ADDING ->
                LinearProgressIndicator(
                    modifier = barModifier,
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.25f)
                )
            else -> LinearProgressIndicator(
                progress = {
                    when (status?.kind) {
                        DebridSourceStatus.Kind.READY -> 1f
                        DebridSourceStatus.Kind.DOWNLOADING -> (status?.percent ?: 0) / 100f
                        else -> 0f
                    }
                },
                modifier = barModifier,
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.25f)
            )
        }
    }
}

@Composable
private fun BoxScope.AudioSelectionSidePanel(
    visible: Boolean,
    title: String,
    audioTracks: List<PlayerTrackOption>,
    selectedAudioId: String?,
    onClose: () -> Unit,
    onSelectTrack: (String?) -> Unit
) {
    if (!visible) return

    val languageGroups = remember(audioTracks) {
        buildAudioLanguageGroups(audioTracks)
    }
    val selectedGroupKeyFromTrack = remember(languageGroups, selectedAudioId) {
        resolveSelectedAudioLanguageKey(
            groups = languageGroups,
            selectedAudioId = selectedAudioId
        )
    }

    var selectedLanguageKey by remember(visible, selectedGroupKeyFromTrack, languageGroups) {
        mutableStateOf(
            selectedGroupKeyFromTrack ?: languageGroups.firstOrNull()?.key
        )
    }
    var optimisticSelectedAudioId by remember(visible) {
        mutableStateOf<String?>(null)
    }
    val effectiveSelectedAudioId = optimisticSelectedAudioId ?: selectedAudioId

    val selectedLanguageGroup = languageGroups.firstOrNull { it.key == selectedLanguageKey }
        ?: languageGroups.firstOrNull()
    val selectedLanguageTracks = selectedLanguageGroup?.tracks.orEmpty()
    val selectedTrackIndex = remember(selectedLanguageTracks, effectiveSelectedAudioId) {
        val index = selectedLanguageTracks.indexOfFirst { track -> track.id == effectiveSelectedAudioId }
        if (index >= 0) index else 0
    }
    val selectedLanguageIndex = remember(languageGroups, selectedLanguageKey) {
        val index = languageGroups.indexOfFirst { group -> group.key == selectedLanguageKey }
        if (index >= 0) index else 0
    }
    val languageGroupsStructureKey = remember(languageGroups) {
        languageGroups.joinToString(separator = "|") { group ->
            "${group.key}:${group.tracks.size}"
        }
    }

    val languageFocusRequesters = remember(languageGroups.size) {
        List(languageGroups.size) { FocusRequester() }
    }
    val trackFocusRequesters = remember(selectedLanguageTracks.size) {
        List(selectedLanguageTracks.size) { FocusRequester() }
    }
    val selectedTrackFocusRequester = trackFocusRequesters.getOrNull(selectedTrackIndex)
    val panelScope = rememberCoroutineScope()
    val languageListState = rememberLazyListState()
    val trackListState = rememberLazyListState()
    val selectedTrack = remember(audioTracks, effectiveSelectedAudioId) {
        audioTracks.firstOrNull { track -> track.id == effectiveSelectedAudioId }
            ?: audioTracks.firstOrNull { track -> track.selected }
    }
    val currentSelectionText = remember(selectedTrack, selectedLanguageGroup) {
        when {
            selectedTrack == null -> "Current: None"
            else -> {
                val language = selectedLanguageGroup?.displayName?.takeIf { it.isNotBlank() } ?: "Unknown"
                val format = selectedTrack.audioFormat
                if (format != null) "Current: $language - $format" else "Current: $language"
            }
        }
    }
    var lastFocusedLanguageIndex by remember(visible, languageGroupsStructureKey) {
        mutableIntStateOf(selectedLanguageIndex)
    }

    LaunchedEffect(visible, languageGroupsStructureKey) {
        if (!visible || languageGroups.isEmpty()) return@LaunchedEffect

        val targetKey = selectedGroupKeyFromTrack
            ?: selectedLanguageKey
            ?: languageGroups.firstOrNull()?.key
            ?: return@LaunchedEffect
        selectedLanguageKey = targetKey

        val targetIndex = languageGroups.indexOfFirst { group -> group.key == targetKey }
            .takeIf { it >= 0 }
            ?: 0
        lastFocusedLanguageIndex = targetIndex

        runCatching { languageListState.scrollToItem(targetIndex) }
        withFrameNanos { }
        runCatching { languageFocusRequesters[targetIndex].requestFocus() }
    }

    LaunchedEffect(selectedAudioId, languageGroups) {
        val key = resolveSelectedAudioLanguageKey(languageGroups, selectedAudioId) ?: return@LaunchedEffect
        selectedLanguageKey = key
    }
    LaunchedEffect(selectedAudioId) {
        if (
            selectedAudioId != null &&
            optimisticSelectedAudioId != null &&
            selectedAudioId == optimisticSelectedAudioId
        ) {
            optimisticSelectedAudioId = null
        }
    }

    val moveFocusToSelectedTrack = remember(
        selectedLanguageTracks,
        selectedTrackIndex,
        selectedTrackFocusRequester
    ) {
        {
            if (selectedLanguageTracks.isEmpty() || selectedTrackFocusRequester == null) {
                true
            } else {
                panelScope.launch {
                    runCatching { trackListState.scrollToItem(selectedTrackIndex) }
                    withFrameNanos { }
                    runCatching { selectedTrackFocusRequester.requestFocus() }
                }
                true
            }
        }
    }
    val requestAudioSelection: (String?) -> Unit = remember(
        panelScope,
        effectiveSelectedAudioId,
        onSelectTrack
    ) {
        { targetTrackId ->
            if (targetTrackId != null && targetTrackId != effectiveSelectedAudioId) {
                optimisticSelectedAudioId = targetTrackId
                panelScope.launch {
                    onSelectTrack(targetTrackId)
                }
            }
        }
    }

    GlassSidebarScaffold(
        visible = visible,
        onDismiss = onClose,
        panelWidth = 500.dp,
        panelPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 14.dp),
        overlayAlpha = 0.45f,
        enter = EnterTransition.None,
        exit = slideOutHorizontally(
            targetOffsetX = { it },
            animationSpec = tween(durationMillis = 180)
        ) + fadeOut(animationSpec = tween(durationMillis = 120))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = currentSelectionText,
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Languages",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(0.46f)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = "Tracks",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(0.54f)
                )
            }

            Row(
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                ) {
                    LazyColumn(
                        state = languageListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        itemsIndexed(
                            items = languageGroups,
                            key = { _, group -> group.key }
                        ) { index, group ->
                            AudioLanguageListItem(
                                group = group,
                                selectedLanguage = group.key == selectedLanguageGroup?.key,
                                activeTrackInGroup = group.tracks.any { it.id == effectiveSelectedAudioId },
                                rightFocusRequester = selectedTrackFocusRequester,
                                onMoveRight = moveFocusToSelectedTrack,
                                focusRequester = languageFocusRequesters[index],
                                onFocused = {
                                    lastFocusedLanguageIndex = index
                                },
                                onClick = {
                                    selectedLanguageKey = group.key
                                    val topTrack = group.tracks.firstOrNull() ?: return@AudioLanguageListItem
                                    requestAudioSelection(topTrack.id)
                                }
                            )
                        }
                        item {
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.3f))
                )

                Box(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                ) {
                    if (selectedLanguageTracks.isEmpty()) {
                        Text(
                            text = "No audio tracks available",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.align(Alignment.TopStart)
                        )
                    } else {
                        LazyColumn(
                            state = trackListState,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            itemsIndexed(
                                items = selectedLanguageTracks,
                                key = { _, track -> track.id }
                            ) { index, track ->
                                AudioVariantListItem(
                                    track = track,
                                    selected = track.id == effectiveSelectedAudioId,
                                    leftFocusRequester = languageFocusRequesters.getOrNull(lastFocusedLanguageIndex),
                                    focusRequester = trackFocusRequesters.getOrNull(index),
                                    onClick = { requestAudioSelection(track.id) }
                                )
                            }
                            item {
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioLanguageListItem(
    group: AudioLanguageGroup,
    selectedLanguage: Boolean,
    activeTrackInGroup: Boolean,
    onClick: () -> Unit,
    onMoveRight: (() -> Boolean)? = null,
    rightFocusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val targetBackground = when {
        isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.95f)
        selectedLanguage -> Color.White.copy(alpha = 0.22f)
        else -> Color.Transparent
    }

    val background by animateColorAsState(
        targetValue = targetBackground,
        animationSpec = tween(durationMillis = 120),
        label = "audioLanguageBackground"
    )
    val textColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.98f),
        animationSpec = tween(durationMillis = 120),
        label = "audioLanguageText"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selectedLanguage && !isFocused) Color.White.copy(alpha = 0.38f) else Color.Transparent,
        animationSpec = tween(durationMillis = 120),
        label = "audioLanguageBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.01f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "audioLanguageScale"
    )

    val labelText = buildString {
        if (activeTrackInGroup) append("\u2022 ")
        append(group.displayName)
    }

    Box(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (rightFocusRequester != null) right = rightFocusRequester
            }
            .onFocusChanged { focusState ->
                if (focusState.isFocused) onFocused()
            }
            .onPreviewKeyEvent { keyEvent ->
                if (
                    keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                ) {
                    onMoveRight?.invoke() == true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.titleMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AudioVariantListItem(
    track: PlayerTrackOption,
    selected: Boolean,
    onClick: () -> Unit,
    leftFocusRequester: FocusRequester? = null,
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val targetBackground = when {
        isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.93f)
        selected -> Color.White.copy(alpha = 0.22f)
        else -> Color.Transparent
    }

    val background by animateColorAsState(
        targetValue = targetBackground,
        animationSpec = tween(durationMillis = 120),
        label = "audioVariantBackground"
    )
    val textColor by animateColorAsState(
        targetValue = when {
            isFocused -> MaterialTheme.colorScheme.onPrimary
            else -> Color.White.copy(alpha = if (selected) 1f else 0.92f)
        },
        animationSpec = tween(durationMillis = 120),
        label = "audioVariantText"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
            selected -> Color.White.copy(alpha = 0.3f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 120),
        label = "audioVariantBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.01f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "audioVariantScale"
    )

    val formatChip = remember(track.audioFormat) {
        track.audioFormat
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    val labelText = buildString {
        if (selected) append("\u2022 ")
        append(track.label)
    }

    Box(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (leftFocusRequester != null) left = leftFocusRequester
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = labelText,
                style = MaterialTheme.typography.titleMedium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (formatChip != null) {
                SubtitleMetaChip(
                    text = formatChip,
                    inverted = isFocused
                )
            }
        }
    }
}

@Composable
private fun BoxScope.SubtitleSelectionSidePanel(
    visible: Boolean,
    title: String,
    subtitleTracks: List<PlayerTrackOption>,
    selectedSubtitleId: String?,
    onClose: () -> Unit,
    onSelectTrack: (String?) -> Unit,
    onShowOffsetBar: () -> Unit = {},
    onShowSizeBar: () -> Unit = {},
    onShowDelayBar: () -> Unit = {},
    onShowColorBar: () -> Unit = {}
) {
    if (!visible) return

    val languageGroups = remember(subtitleTracks) {
        buildSubtitleLanguageGroups(subtitleTracks)
    }
    val selectedGroupKeyFromTrack = remember(languageGroups, selectedSubtitleId) {
        resolveSelectedSubtitleLanguageKey(
            groups = languageGroups,
            selectedSubtitleId = selectedSubtitleId
        )
    }

    var selectedLanguageKey by remember(visible, selectedGroupKeyFromTrack, languageGroups) {
        mutableStateOf(
            selectedGroupKeyFromTrack ?: languageGroups.firstOrNull()?.key
        )
    }
    var optimisticSelectedSubtitleId by remember(visible) {
        mutableStateOf<String?>(null)
    }
    val effectiveSelectedSubtitleId = optimisticSelectedSubtitleId ?: selectedSubtitleId

    val selectedLanguageGroup = languageGroups.firstOrNull { it.key == selectedLanguageKey }
        ?: languageGroups.firstOrNull()
    // "None" heads every subtitle list, so subtitles can be turned off from any language.
    val subtitleOffTrack = remember(subtitleTracks) { subtitleTracks.firstOrNull { isSubtitleOffTrack(it) } }
    val selectedLanguageTracks = if (selectedLanguageGroup?.isOffGroup == true) {
        listOfNotNull(subtitleOffTrack)
    } else {
        listOfNotNull(subtitleOffTrack) + selectedLanguageGroup?.tracks.orEmpty()
    }
    val selectedTrackIndex = remember(selectedLanguageTracks, effectiveSelectedSubtitleId) {
        val index = selectedLanguageTracks.indexOfFirst { track -> track.id == effectiveSelectedSubtitleId }
        if (index >= 0) index else 0
    }
    val selectedLanguageIndex = remember(languageGroups, selectedLanguageKey) {
        val index = languageGroups.indexOfFirst { group -> group.key == selectedLanguageKey }
        if (index >= 0) index else 0
    }
    val languageGroupsStructureKey = remember(languageGroups) {
        languageGroups.joinToString(separator = "|") { group ->
            "${group.key}:${group.tracks.size}"
        }
    }

    val languageFocusRequesters = remember(languageGroups.size) {
        List(languageGroups.size) { FocusRequester() }
    }
    val trackFocusRequesters = remember(selectedLanguageTracks.size) {
        List(selectedLanguageTracks.size) { FocusRequester() }
    }
    val selectedTrackFocusRequester = trackFocusRequesters.getOrNull(selectedTrackIndex)
    val panelScope = rememberCoroutineScope()
    val languageListState = rememberLazyListState()
    val trackListState = rememberLazyListState()
    val selectedTrack = remember(subtitleTracks, effectiveSelectedSubtitleId) {
        subtitleTracks.firstOrNull { track -> track.id == effectiveSelectedSubtitleId }
            ?: subtitleTracks.firstOrNull { track -> track.selected }
    }
    val currentSelectionText = remember(selectedTrack, selectedLanguageGroup) {
        when {
            selectedTrack == null || isSubtitleOffTrack(selectedTrack) -> "Current: None"
            else -> {
                val language = selectedLanguageGroup?.displayName?.takeIf { it.isNotBlank() } ?: "Unknown"
                "Current: $language - ${selectedTrack.label}"
            }
        }
    }
    var lastFocusedLanguageIndex by remember(visible, languageGroupsStructureKey) {
        mutableIntStateOf(selectedLanguageIndex)
    }

    LaunchedEffect(visible, languageGroupsStructureKey) {
        if (!visible || languageGroups.isEmpty()) return@LaunchedEffect

        val targetKey = selectedGroupKeyFromTrack
            ?: selectedLanguageKey
            ?: languageGroups.firstOrNull()?.key
            ?: return@LaunchedEffect
        selectedLanguageKey = targetKey

        val targetIndex = languageGroups.indexOfFirst { group -> group.key == targetKey }
            .takeIf { it >= 0 }
            ?: 0
        lastFocusedLanguageIndex = targetIndex

        runCatching { languageListState.scrollToItem(targetIndex) }
        withFrameNanos { }
        runCatching { languageFocusRequesters[targetIndex].requestFocus() }
    }

    LaunchedEffect(selectedSubtitleId, languageGroups) {
        val key = resolveSelectedSubtitleLanguageKey(languageGroups, selectedSubtitleId) ?: return@LaunchedEffect
        selectedLanguageKey = key
    }
    LaunchedEffect(selectedSubtitleId) {
        if (
            selectedSubtitleId != null &&
            optimisticSelectedSubtitleId != null &&
            selectedSubtitleId == optimisticSelectedSubtitleId
        ) {
            optimisticSelectedSubtitleId = null
        }
    }

    val moveFocusToSelectedSubtitle = remember(
        selectedLanguageTracks,
        selectedTrackIndex,
        selectedTrackFocusRequester
    ) {
        {
            if (selectedLanguageTracks.isEmpty() || selectedTrackFocusRequester == null) {
                true
            } else {
                panelScope.launch {
                    runCatching { trackListState.scrollToItem(selectedTrackIndex) }
                    withFrameNanos { }
                    runCatching { selectedTrackFocusRequester.requestFocus() }
                }
                true
            }
        }
    }
    val requestSubtitleSelection: (String?) -> Unit = remember(
        panelScope,
        effectiveSelectedSubtitleId,
        onSelectTrack
    ) {
        { targetTrackId ->
            val resolvedTargetId = targetTrackId ?: SUBTITLE_OFF_TRACK_ID
            if (resolvedTargetId != effectiveSelectedSubtitleId) {
                optimisticSelectedSubtitleId = resolvedTargetId
                panelScope.launch {
                    onSelectTrack(targetTrackId)
                }
            }
        }
    }

    GlassSidebarScaffold(
        visible = visible,
        onDismiss = onClose,
        panelWidth = 500.dp,
        panelPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 14.dp),
        overlayAlpha = 0.45f,
        enter = EnterTransition.None,
        exit = slideOutHorizontally(
            targetOffsetX = { it },
            animationSpec = tween(durationMillis = 180)
        ) + fadeOut(animationSpec = tween(durationMillis = 120))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onShowOffsetBar,
                    colors = IconButtonDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.size(36.dp).touchClick(onClick = onShowOffsetBar)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VerticalAlignCenter,
                        contentDescription = "Subtitle offset",
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onShowSizeBar,
                    colors = IconButtonDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.size(36.dp).touchClick(onClick = onShowSizeBar)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FormatSize,
                        contentDescription = "Subtitle size",
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onShowDelayBar,
                    colors = IconButtonDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.size(36.dp).touchClick(onClick = onShowDelayBar)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Timer,
                        contentDescription = "Subtitle delay",
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onShowColorBar,
                    colors = IconButtonDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.size(36.dp).touchClick(onClick = onShowColorBar)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.palette_icon),
                        contentDescription = "Subtitle color",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = currentSelectionText,
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Languages",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(0.46f)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = "Subtitles",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(0.54f)
                )
            }

            Row(
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                ) {
                    LazyColumn(
                        state = languageListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        itemsIndexed(
                            items = languageGroups,
                            key = { _, group -> group.key }
                        ) { index, group ->
                            SubtitleLanguageListItem(
                                group = group,
                                selectedLanguage = group.key == selectedLanguageGroup?.key,
                                activeTrackInGroup = group.tracks.any { it.id == effectiveSelectedSubtitleId },
                                rightFocusRequester = selectedTrackFocusRequester,
                                onMoveRight = moveFocusToSelectedSubtitle,
                                focusRequester = languageFocusRequesters[index],
                                onFocused = {
                                    lastFocusedLanguageIndex = index
                                },
                                onClick = {
                                    selectedLanguageKey = group.key
                                    val topTrack = group.tracks.firstOrNull() ?: return@SubtitleLanguageListItem
                                    requestSubtitleSelection(topTrack.id)
                                }
                            )
                        }
                        item {
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.3f))
                )

                Box(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                ) {
                    if (selectedLanguageGroup?.isOffGroup == true) {
                        Text(
                            text = "Subtitles are off",
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.align(Alignment.TopStart)
                        )
                    } else if (selectedLanguageTracks.isEmpty()) {
                        Text(
                            text = "No subtitles available",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.align(Alignment.TopStart)
                        )
                    } else {
                        LazyColumn(
                            state = trackListState,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            itemsIndexed(
                                items = selectedLanguageTracks,
                                key = { _, track -> track.id }
                            ) { index, track ->
                                SubtitleVariantListItem(
                                    track = track,
                                    selected = track.id == effectiveSelectedSubtitleId,
                                    leftFocusRequester = languageFocusRequesters.getOrNull(lastFocusedLanguageIndex),
                                    focusRequester = trackFocusRequesters.getOrNull(index),
                                    enabled = track.supported,
                                    onClick = { requestSubtitleSelection(track.id) }
                                )
                            }
                            item {
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleLanguageListItem(
    group: SubtitleLanguageGroup,
    selectedLanguage: Boolean,
    activeTrackInGroup: Boolean,
    onClick: () -> Unit,
    onMoveRight: (() -> Boolean)? = null,
    rightFocusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val targetBackground = when {
        isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.95f)
        selectedLanguage -> Color.White.copy(alpha = 0.22f)
        else -> Color.Transparent
    }

    val background by animateColorAsState(
        targetValue = targetBackground,
        animationSpec = tween(durationMillis = 120),
        label = "subtitleLanguageBackground"
    )
    val textColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.98f),
        animationSpec = tween(durationMillis = 120),
        label = "subtitleLanguageText"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selectedLanguage && !isFocused) Color.White.copy(alpha = 0.38f) else Color.Transparent,
        animationSpec = tween(durationMillis = 120),
        label = "subtitleLanguageBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.01f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "subtitleLanguageScale"
    )

    val labelText = buildString {
        if (activeTrackInGroup) append("\u2022 ")
        append(group.displayName)
    }

    Box(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (rightFocusRequester != null) right = rightFocusRequester
            }
            .onFocusChanged { focusState ->
                if (focusState.isFocused) onFocused()
            }
            .onPreviewKeyEvent { keyEvent ->
                if (
                    keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                ) {
                    onMoveRight?.invoke() == true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.titleMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SubtitleVariantListItem(
    track: PlayerTrackOption,
    selected: Boolean,
    onClick: () -> Unit,
    leftFocusRequester: FocusRequester? = null,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val targetBackground = when {
        !enabled -> Color.White.copy(alpha = 0.06f)
        isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.93f)
        selected -> Color.White.copy(alpha = 0.22f)
        else -> Color.Transparent
    }

    val background by animateColorAsState(
        targetValue = targetBackground,
        animationSpec = tween(durationMillis = 120),
        label = "subtitleVariantBackground"
    )
    val textColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.White.copy(alpha = 0.48f)
            isFocused -> MaterialTheme.colorScheme.onPrimary
            else -> Color.White.copy(alpha = if (selected) 1f else 0.92f)
        },
        animationSpec = tween(durationMillis = 120),
        label = "subtitleVariantText"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused && enabled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
            selected -> Color.White.copy(alpha = 0.3f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 120),
        label = "subtitleVariantBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (isFocused && enabled) 1.01f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "subtitleVariantScale"
    )
    val formatChip = remember(track.subtitleFormat) {
        track.subtitleFormat
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.uppercase(Locale.ROOT)
    }
    val chips = remember(track) { buildSubtitleTrackChips(track) }
    val displayLabel = remember(track.label, track.language, track.id) {
        buildSubtitleVariantDisplayLabel(track)
    }

    val labelText = buildString {
        if (selected) append("\u2022 ")
        append(displayLabel)
    }

    Box(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (leftFocusRequester != null) left = leftFocusRequester
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.titleMedium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (formatChip != null) {
                    SubtitleMetaChip(
                        text = formatChip,
                        inverted = isFocused
                    )
                }
            }
            if (chips.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach { chip ->
                        SubtitleMetaChip(
                            text = chip,
                            inverted = isFocused
                        )
                    }
                }
            }
        }
    }
}

// --- SUBTITLE COLOR PRESETS FOR PLAYER ---

private val PLAYER_TEXT_COLORS = listOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Gray" to 0xFFBDBDBD.toInt(),
    "Yellow" to 0xFFFFEB3B.toInt(),
    "Cyan" to 0xFF00BCD4.toInt(),
    "Red" to 0xFFF44336.toInt(),
    "Orange" to 0xFFFF9800.toInt(),
    "Green" to 0xFF8BC34A.toInt()
)

private val PLAYER_BACKGROUND_COLORS = listOf(
    "None" to 0x00000000,
    "Black" to 0xFF000000.toInt(),
    "Semi" to 0x80000000.toInt(),
    "Dark" to 0xFF212121.toInt()
)

@Composable
private fun PlayerSubtitleColorChip(
    color: Color,
    isSelected: Boolean,
    isTransparent: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.15f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "subtitleColorChipScale"
    )

    Box(
        modifier = modifier
            .size(24.dp)
            .scale(scale)
            .clip(CircleShape)
            .then(
                if (isTransparent) {
                    Modifier
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                } else {
                    Modifier.background(color)
                }
            )
            .then(
                if (isSelected) Modifier.border(2.dp, Color.White, CircleShape)
                else if (isFocused) Modifier.border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                else Modifier
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(interactionSource = interactionSource)
    )
}

@Composable
private fun SubtitleMetaChip(
    text: String,
    inverted: Boolean
) {
    val background = if (inverted) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.14f)
    val contentColor = if (inverted) Color.Black.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.9f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

internal fun PlayerSourceOption.toSourceUiStream(): Stream =
    addonStream?.copy(
        url = url,
        sourceSelectionId = id
    ) ?: Stream(
        name = name,
        title = title ?: label,
        description = description,
        url = url,
        fileIdx = fileIdx.takeIf { it >= 0 },
        addonTransportUrl = addonTransportUrl,
        addonDisplayName = addonDisplayName,
        sourceSelectionId = id
    )

@Composable
private fun BoxScope.PlayerSourceSidebar(
    visible: Boolean,
    title: String,
    sources: List<PlayerSourceOption>,
    currentSourceId: String?,
    excludedSourceIds: Set<String>,
    sourceListDisabled: Boolean,
    onToggleSourceExcluded: (String) -> Unit,
    onToggleSourceListDisabled: () -> Unit,
    onClose: () -> Unit,
    onSelectSource: (String) -> Unit,
    debridStatuses: Map<String, DebridSourceStatus> = emptyMap(),
    onRefreshDebridStatuses: (suspend () -> Unit)? = null
) {
    val sourceStreams = remember(sources) {
        sources.sortedBy { it.displayRank }.map(PlayerSourceOption::toSourceUiStream)
    }
    // Which sources are being added to, or already in, a debrid service; refreshed while open.
    LaunchedEffect(visible, onRefreshDebridStatuses) {
        while (visible && onRefreshDebridStatuses != null) {
            onRefreshDebridStatuses()
            delay(com.hereliesaz.illumera.data.debrid.DEBRID_PROGRESS_POLL_MS)
        }
    }

    val sidebarState = if (visible) {
        SidebarState.Sources(
            streamTitle = title,
            streams = sourceStreams,
            selectedStreamId = currentSourceId
        )
    } else {
        SidebarState.Closed
    }

    GlassSidebar(
        state = sidebarState,
        excludedSourceIds = excludedSourceIds,
        sourceListDisabled = sourceListDisabled,
        debridStatuses = debridStatuses,
        onToggleSourceExcluded = { stream ->
            val sourceId = stream.sourceSelectionId ?: stream.addonTransportUrl ?: stream.url
            if (sourceId != null) onToggleSourceExcluded(sourceId)
        },
        onToggleSourceListDisabled = onToggleSourceListDisabled,
        onEpisodeSelected = {},
        onSourceSelected = { stream ->
            val sourceId = stream.sourceSelectionId ?: stream.addonTransportUrl ?: stream.url ?: return@GlassSidebar
            onSelectSource(sourceId)
        },
        onBack = onClose,
        onDismiss = onClose
    )
}

@Composable
private fun BoxScope.PlayerEpisodeSidebar(
    visible: Boolean,
    episodes: List<MetaVideo>,
    currentPlaybackId: String?,
    onClose: () -> Unit,
    onEpisodeSelected: (MetaVideo) -> Unit
) {
    val sidebarState = if (visible) {
        SidebarState.Episodes(episodes)
    } else {
        SidebarState.Closed
    }

    GlassSidebar(
        state = sidebarState,
        currentEpisodeId = currentPlaybackId,
        onEpisodeSelected = onEpisodeSelected,
        onSourceSelected = {},
        onBack = onClose,
        onDismiss = onClose
    )
}

@Composable
private fun BoxScope.EpisodeSwitchSourceSidebar(
    visible: Boolean,
    title: String,
    sources: List<PlayerSourceOption>?,
    onClose: () -> Unit,
    onSelectSource: (String) -> Unit
) {
    val sourceStreams = remember(sources) {
        sources?.map(PlayerSourceOption::toSourceUiStream)
    }

    val sidebarState = if (visible) {
        SidebarState.Sources(
            streamTitle = title,
            streams = sourceStreams,
            selectedStreamId = null
        )
    } else {
        SidebarState.Closed
    }

    GlassSidebar(
        state = sidebarState,
        onEpisodeSelected = {},
        onSourceSelected = { stream ->
            val url = stream.url ?: return@GlassSidebar
            onSelectSource(url)
        },
        onBack = onClose,
        onDismiss = onClose
    )
}

@Composable
private fun BoxScope.SelectionSidePanel(
    visible: Boolean,
    title: String,
    items: List<PanelItem>,
    selectedId: String?,
    onClose: () -> Unit,
    onSelect: (PanelItem) -> Unit
) {
    if (!visible) return

    val firstItemFocusRequester = remember { FocusRequester() }

    LaunchedEffect(visible, items) {
        if (!visible || items.isEmpty()) return@LaunchedEffect
        delay(120)
        runCatching { firstItemFocusRequester.requestFocus() }
    }

    GlassSidebarScaffold(
        visible = visible,
        onDismiss = onClose,
        panelWidth = 500.dp,
        overlayAlpha = 0.45f,
        enter = slideInHorizontally(
            initialOffsetX = { it },
            animationSpec = tween(durationMillis = 220)
        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
        exit = slideOutHorizontally(
            targetOffsetX = { it },
            animationSpec = tween(durationMillis = 180)
        ) + fadeOut(animationSpec = tween(durationMillis = 120))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxHeight()
            ) {
                itemsIndexed(items) { index, item ->
                    PanelListItem(
                        item = item,
                        selected = item.id == selectedId,
                        focusRequester = if (index == 0) firstItemFocusRequester else null,
                        onClick = { onSelect(item) }
                    )
                }
                item {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun PanelListItem(
    item: PanelItem,
    selected: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val targetBackground = when {
        isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
        selected -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.06f)
    }

    val background by animateColorAsState(
        targetValue = targetBackground,
        animationSpec = tween(durationMillis = 120),
        label = "panelItemBackground"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = tween(durationMillis = 120),
        label = "panelItemBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.02f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "panelItemScale"
    )

    Box(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.subtitle.isNullOrBlank()) {
                    Text(
                        text = item.subtitle,
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun buildSubtitleTrackChips(track: PlayerTrackOption): List<String> {
    if (isSubtitleOffTrack(track)) return emptyList()

    val chips = mutableListOf<String>()
    chips += if (track.isExternal) "Add-on" else "Embedded"

    if (!track.supported) {
        chips += "Unsupported"
    }

    return chips.distinct()
}

private fun buildSubtitleVariantDisplayLabel(track: PlayerTrackOption): String {
    val baseLabel = track.label.trim().ifBlank { "Subtitle" }
    if (isSubtitleOffTrack(track)) return baseLabel

    if (!isGenericSubtitleDescriptorLabel(baseLabel)) return baseLabel

    val languageName = subtitleLanguageDisplayName(
        groupKey = subtitleLanguageKey(track.language),
        rawLanguage = track.language
    ).takeIf { displayName ->
        displayName.isNotBlank() &&
            !displayName.equals("Unknown", ignoreCase = true) &&
            !displayName.equals("Off", ignoreCase = true) &&
            !displayName.equals("None", ignoreCase = true)
    } ?: return baseLabel

    if (labelAlreadyContainsLanguage(baseLabel, languageName, track.language)) return baseLabel

    return "$languageName [$baseLabel]"
}

private fun isGenericSubtitleDescriptorLabel(rawLabel: String): Boolean {
    val normalized = rawLabel
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    return normalized in setOf(
        "cc",
        "cc1",
        "cc2",
        "cc3",
        "cc4",
        "sdh",
        "forced",
        "caption",
        "captions",
        "closed caption",
        "closed captions",
        "hearing impaired"
    )
}

private fun labelAlreadyContainsLanguage(
    label: String,
    displayLanguage: String,
    rawLanguage: String?
): Boolean {
    val normalizedLabel = label.lowercase(Locale.ROOT)
    if (normalizedLabel.contains(displayLanguage.lowercase(Locale.ROOT))) return true

    val primaryLanguageCode = rawLanguage
        ?.trim()
        ?.replace('_', '-')
        ?.substringBefore('-')
        ?.lowercase(Locale.ROOT)
        ?.takeIf { it.isNotEmpty() }
        ?: return false

    return Regex("""\b${Regex.escape(primaryLanguageCode)}\b""").containsMatchIn(normalizedLabel)
}

private fun buildSubtitleLanguageGroups(
    subtitleTracks: List<PlayerTrackOption>
): List<SubtitleLanguageGroup> {
    if (subtitleTracks.isEmpty()) return emptyList()

    val groups = mutableListOf<SubtitleLanguageGroup>()
    val offTrack = subtitleTracks.firstOrNull { isSubtitleOffTrack(it) }

    if (offTrack != null) {
        groups += SubtitleLanguageGroup(
            key = "__off__",
            displayName = offTrack.label.ifBlank { "None" },
            tracks = listOf(offTrack),
            isOffGroup = true
        )
    }

    val groupedByLanguage = linkedMapOf<String, MutableList<PlayerTrackOption>>()
    subtitleTracks
        .filterNot { track -> offTrack != null && track.id == offTrack.id }
        .forEach { track ->
            val languageKey = subtitleLanguageKey(track.language)
            groupedByLanguage.getOrPut(languageKey) { mutableListOf() }.add(track)
        }

    val sortedLanguageGroups = groupedByLanguage.map { (languageKey, tracks) ->
        SubtitleLanguageGroup(
            key = languageKey,
            displayName = subtitleLanguageDisplayName(
                groupKey = languageKey,
                rawLanguage = tracks.firstOrNull()?.language
            ),
            tracks = tracks.toList()
        )
    }.let { groupsToSort ->
        val collator = Collator.getInstance(Locale.getDefault()).apply {
            strength = Collator.PRIMARY
        }
        groupsToSort.sortedWith { a, b ->
            val aUnknown = a.key == "und"
            val bUnknown = b.key == "und"
            if (aUnknown != bUnknown) {
                return@sortedWith if (aUnknown) 1 else -1
            }
            val byName = collator.compare(a.displayName, b.displayName)
            if (byName != 0) byName else a.key.compareTo(b.key)
        }
    }

    groups += sortedLanguageGroups

    return groups
}

private fun resolveSelectedSubtitleLanguageKey(
    groups: List<SubtitleLanguageGroup>,
    selectedSubtitleId: String?
): String? {
    if (groups.isEmpty()) return null

    val selectedTrackIdFromOptions = groups
        .asSequence()
        .flatMap { group -> group.tracks.asSequence() }
        .firstOrNull { track -> track.selected }
        ?.id

    val resolvedSelectedId = selectedSubtitleId
        ?: selectedTrackIdFromOptions
        ?: SUBTITLE_OFF_TRACK_ID
    return groups.firstOrNull { group ->
        group.tracks.any { track -> track.id == resolvedSelectedId }
    }?.key ?: groups.firstOrNull()?.key
}

private fun subtitleLanguageKey(language: String?): String = normalizeLanguageToIso2(language)

private fun subtitleLanguageDisplayName(groupKey: String, rawLanguage: String?): String {
    if (groupKey == "__off__") return "None"
    if (groupKey == "und") return "Unknown"
    if (groupKey.contains('-')) {
        val canonicalDisplay = Locale.forLanguageTag(groupKey).displayName
            .trim()
            .takeIf { it.isNotEmpty() && !it.equals(groupKey, ignoreCase = true) }
        if (canonicalDisplay != null) return canonicalDisplay
    }

    if (groupKey.length in 2..3) {
        val canonicalDisplay = Locale.forLanguageTag(groupKey).displayLanguage
            .trim()
            .takeIf { it.isNotEmpty() && !it.equals(groupKey, ignoreCase = true) }
        if (canonicalDisplay != null) return canonicalDisplay
    }

    val normalizedTag = rawLanguage
        ?.trim()
        ?.replace('_', '-')
        ?.takeIf { it.isNotEmpty() }

    if (groupKey == "und" && normalizedTag == null) {
        return "Unknown"
    }

    val tag = normalizedTag ?: groupKey
    val localeLanguage = Locale.forLanguageTag(tag).displayLanguage
        .trim()
        .takeIf { it.isNotEmpty() }

    return localeLanguage ?: tag
}

private fun isSubtitleOffTrack(track: PlayerTrackOption): Boolean {
    return track.id == SUBTITLE_OFF_TRACK_ID ||
        (track.language.isNullOrBlank() &&
            (track.label.equals("off", ignoreCase = true) || track.label.equals("none", ignoreCase = true)))
}

private fun buildAudioLanguageGroups(
    audioTracks: List<PlayerTrackOption>
): List<AudioLanguageGroup> {
    if (audioTracks.isEmpty()) return emptyList()

    val groupedByLanguage = linkedMapOf<String, MutableList<PlayerTrackOption>>()
    audioTracks.forEach { track ->
        val languageKey = subtitleLanguageKey(track.language)
        groupedByLanguage.getOrPut(languageKey) { mutableListOf() }.add(track)
    }

    return groupedByLanguage.map { (languageKey, tracks) ->
        AudioLanguageGroup(
            key = languageKey,
            displayName = subtitleLanguageDisplayName(
                groupKey = languageKey,
                rawLanguage = tracks.firstOrNull()?.language
            ),
            tracks = tracks.toList()
        )
    }.let { groupsToSort ->
        val collator = Collator.getInstance(Locale.getDefault()).apply {
            strength = Collator.PRIMARY
        }
        groupsToSort.sortedWith { a, b ->
            val aUnknown = a.key == "und"
            val bUnknown = b.key == "und"
            if (aUnknown != bUnknown) {
                return@sortedWith if (aUnknown) 1 else -1
            }
            val byName = collator.compare(a.displayName, b.displayName)
            if (byName != 0) byName else a.key.compareTo(b.key)
        }
    }
}

private fun resolveSelectedAudioLanguageKey(
    groups: List<AudioLanguageGroup>,
    selectedAudioId: String?
): String? {
    if (groups.isEmpty()) return null

    val selectedTrackIdFromOptions = groups
        .asSequence()
        .flatMap { group -> group.tracks.asSequence() }
        .firstOrNull { track -> track.selected }
        ?.id

    val resolvedSelectedId = selectedAudioId
        ?: selectedTrackIdFromOptions
        ?: return groups.firstOrNull()?.key

    return groups.firstOrNull { group ->
        group.tracks.any { track -> track.id == resolvedSelectedId }
    }?.key ?: groups.firstOrNull()?.key
}



private fun formatTime(millis: Long): String {
    if (millis <= 0L) return "0:00"

    val hours = TimeUnit.MILLISECONDS.toHours(millis)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
    val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60

    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%d:%02d", minutes, seconds)
    }
}

private fun resolveHeaderInfo(
    title: String,
    mediaType: String,
    seriesTitle: String?
): PlayerHeaderInfo {
    val cleanTitle = title.trim().ifBlank { "Untitled" }
    val cleanSeriesTitle = seriesTitle?.trim()?.takeIf { it.isNotBlank() }
    val isSeries = mediaType.equals("series", ignoreCase = true) ||
        mediaType.equals("tv", ignoreCase = true)

    if (!isSeries) {
        return PlayerHeaderInfo(primaryText = cleanTitle, secondaryText = null)
    }

    val normalizedEpisodeLine = normalizeEpisodeLine(cleanTitle)
    val primary = cleanSeriesTitle ?: cleanTitle
    val secondary = when {
        normalizedEpisodeLine != null && cleanSeriesTitle != null -> normalizedEpisodeLine
        cleanSeriesTitle != null && !cleanTitle.equals(cleanSeriesTitle, ignoreCase = true) -> cleanTitle
        else -> null
    }?.takeUnless { candidate ->
        candidate.equals(primary, ignoreCase = true)
    }

    return PlayerHeaderInfo(
        primaryText = primary,
        secondaryText = secondary
    )
}

private fun normalizeEpisodeLine(rawTitle: String): String? {
    val match = seriesEpisodePattern.find(rawTitle.trim()) ?: return null
    val season = match.groupValues[1].toIntOrNull() ?: return null
    val episode = match.groupValues[2].toIntOrNull() ?: return null
    val episodeTitle = match.groupValues[3].trim()
    return "S$season E$episode - $episodeTitle"
}

private fun adaptiveSeekDeltaMs(repeatCount: Int): Long {
    return when {
        repeatCount >= 8 -> 30_000L
        repeatCount >= 3 -> 20_000L
        else -> 10_000L
    }
}

private fun isBackKey(keyCode: Int): Boolean {
    return keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE
}

@Composable
private fun BoxScope.SubtitleOffsetTopBar(
    visible: Boolean,
    offsetPercent: Int,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onClose: () -> Unit
) {
    if (!visible) return

    val playPauseFocus = remember { FocusRequester() }
    val decrementFocus = remember { FocusRequester() }
    val incrementFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { decrementFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(animationSpec = tween(180)),
        exit = fadeOut(animationSpec = tween(140)),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 32.dp)
    ) {
        Row(
            modifier = Modifier
                .background(
                    color = Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onPlayPause,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.15f),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(44.dp)
                    .focusRequester(playPauseFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = decrementFocus
                        up = playPauseFocus
                        down = playPauseFocus
                    }
                .touchClick(onClick = onPlayPause)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = onDecrement,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(decrementFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = incrementFocus
                        up = decrementFocus
                        down = decrementFocus
                    }
                .touchClick(onClick = onDecrement)
            ) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = "Decrease offset",
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = "${offsetPercent}%",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(56.dp),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center
            )

            IconButton(
                onClick = onIncrement,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(incrementFocus)
                    .focusProperties {
                        left = decrementFocus
                        right = closeFocus
                        up = incrementFocus
                        down = incrementFocus
                    }
                .touchClick(onClick = onIncrement)
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Increase offset",
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(closeFocus)
                    .focusProperties {
                        left = incrementFocus
                        right = closeFocus
                        up = closeFocus
                        down = closeFocus
                    }
                .touchClick(onClick = onClose)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close offset bar",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun BoxScope.SubtitleSizeTopBar(
    visible: Boolean,
    sizePercent: Int,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onClose: () -> Unit
) {
    if (!visible) return

    val playPauseFocus = remember { FocusRequester() }
    val decrementFocus = remember { FocusRequester() }
    val incrementFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { decrementFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(animationSpec = tween(180)),
        exit = fadeOut(animationSpec = tween(140)),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 32.dp)
    ) {
        Row(
            modifier = Modifier
                .background(
                    color = Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onPlayPause,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.15f),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(44.dp)
                    .focusRequester(playPauseFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = decrementFocus
                        up = playPauseFocus
                        down = playPauseFocus
                    }
                .touchClick(onClick = onPlayPause)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = onDecrement,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(decrementFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = incrementFocus
                        up = decrementFocus
                        down = decrementFocus
                    }
                .touchClick(onClick = onDecrement)
            ) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = "Decrease size",
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = "${sizePercent}%",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(56.dp),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center
            )

            IconButton(
                onClick = onIncrement,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(incrementFocus)
                    .focusProperties {
                        left = decrementFocus
                        right = closeFocus
                        up = incrementFocus
                        down = incrementFocus
                    }
                .touchClick(onClick = onIncrement)
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Increase size",
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(closeFocus)
                    .focusProperties {
                        left = incrementFocus
                        right = closeFocus
                        up = closeFocus
                        down = closeFocus
                    }
                .touchClick(onClick = onClose)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close size bar",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun BoxScope.SubtitleDelayTopBar(
    visible: Boolean,
    delayMs: Long,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onClose: () -> Unit
) {
    if (!visible) return

    val playPauseFocus = remember { FocusRequester() }
    val decrementFocus = remember { FocusRequester() }
    val incrementFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { decrementFocus.requestFocus() }
    }

    val delayText = remember(delayMs) {
        val seconds = delayMs / 1000.0
        when {
            delayMs > 0L -> "+%.1fs".format(seconds)
            delayMs < 0L -> "%.1fs".format(seconds)
            else -> "0.0s"
        }
    }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(animationSpec = tween(180)),
        exit = fadeOut(animationSpec = tween(140)),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 32.dp)
    ) {
        Row(
            modifier = Modifier
                .background(
                    color = Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onPlayPause,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.15f),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(44.dp)
                    .focusRequester(playPauseFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = decrementFocus
                        up = playPauseFocus
                        down = playPauseFocus
                    }
                .touchClick(onClick = onPlayPause)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = onDecrement,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(decrementFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = incrementFocus
                        up = decrementFocus
                        down = decrementFocus
                    }
                .touchClick(onClick = onDecrement)
            ) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = "Decrease delay",
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = delayText,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(64.dp),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center
            )

            IconButton(
                onClick = onIncrement,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(incrementFocus)
                    .focusProperties {
                        left = decrementFocus
                        right = closeFocus
                        up = incrementFocus
                        down = incrementFocus
                    }
                .touchClick(onClick = onIncrement)
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Increase delay",
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(closeFocus)
                    .focusProperties {
                        left = incrementFocus
                        right = closeFocus
                        up = closeFocus
                        down = closeFocus
                    }
                .touchClick(onClick = onClose)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close delay bar",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun BoxScope.SubtitleColorTopBar(
    visible: Boolean,
    currentTextColor: Int,
    currentBackgroundColor: Int,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onSetTextColor: (Int) -> Unit,
    onSetBackgroundColor: (Int) -> Unit,
    onClose: () -> Unit
) {
    if (!visible) return

    val playPauseFocus = remember { FocusRequester() }
    val firstTextChipFocus = remember { FocusRequester() }
    val lastTextChipFocus = remember { FocusRequester() }
    val firstBgChipFocus = remember { FocusRequester() }
    val lastBgChipFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstTextChipFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(animationSpec = tween(180)),
        exit = fadeOut(animationSpec = tween(140)),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 32.dp)
    ) {
        Row(
            modifier = Modifier
                .background(
                    color = Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Play/Pause button
            IconButton(
                onClick = onPlayPause,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.15f),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(44.dp)
                    .focusRequester(playPauseFocus)
                    .focusProperties {
                        left = playPauseFocus
                        right = firstTextChipFocus
                        up = playPauseFocus
                        down = playPauseFocus
                    }
                .touchClick(onClick = onPlayPause)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(26.dp)
                )
            }

            // Color chip columns
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val textColorCount = PLAYER_TEXT_COLORS.size
                val bgColorCount = PLAYER_BACKGROUND_COLORS.size

                // Text color row — block up to prevent escape
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.onPreviewKeyEvent {
                        it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown
                    }
                ) {
                    Text(
                        text = "Text",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.width(32.dp)
                    )
                    PLAYER_TEXT_COLORS.forEachIndexed { index, (_, colorValue) ->
                        val chipModifier = when (index) {
                            0 -> Modifier
                                .focusRequester(firstTextChipFocus)
                                .focusProperties { left = playPauseFocus }
                            textColorCount - 1 -> Modifier
                                .focusRequester(lastTextChipFocus)
                                .focusProperties { right = closeFocus }
                            else -> Modifier
                        }
                        PlayerSubtitleColorChip(
                            color = Color(colorValue),
                            isSelected = currentTextColor == colorValue,
                            onClick = { onSetTextColor(colorValue) },
                            modifier = chipModifier
                        )
                    }
                }

                // Background color row — block down to prevent escape
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.onPreviewKeyEvent {
                        it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown
                    }
                ) {
                    Text(
                        text = "BG",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.width(32.dp)
                    )
                    PLAYER_BACKGROUND_COLORS.forEachIndexed { index, (_, colorValue) ->
                        val chipModifier = when (index) {
                            0 -> Modifier
                                .focusRequester(firstBgChipFocus)
                                .focusProperties { left = playPauseFocus }
                            bgColorCount - 1 -> Modifier
                                .focusRequester(lastBgChipFocus)
                                .focusProperties { right = closeFocus }
                            else -> Modifier
                        }
                        PlayerSubtitleColorChip(
                            color = Color(colorValue),
                            isSelected = currentBackgroundColor == colorValue,
                            isTransparent = colorValue == 0x00000000,
                            onClick = { onSetBackgroundColor(colorValue) },
                            modifier = chipModifier
                        )
                    }
                }
            }

            // Close button
            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(closeFocus)
                    .focusProperties {
                        left = lastTextChipFocus
                        right = closeFocus
                        up = closeFocus
                        down = closeFocus
                    }
                .touchClick(onClick = onClose)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close color bar",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/**
 * Diagnostic line for Blu-ray 3D (MVC) streams, shown with the controls: how many video
 * samples carried a second eye that was removed, how many passed unchanged, the decoder
 * and the frame rate. Hidden for streams without MVC data.
 */
@Composable
private fun Mvc3dReadout(modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val stripped = MvcStats.stripped.get()
            text = if (stripped == 0L) null else buildString {
                append("3D → 2D · stripped ").append(stripped).append('/').append(MvcStats.samples.get())
                append(" · unchanged ").append(MvcStats.passedThrough.get())
                MvcStats.frameRate.takeIf { it > 0f }?.let { append(" · ").append(String.format(java.util.Locale.US, "%.3f fps", it)) }
                MvcStats.decoderName?.let { append(" · ").append(it) }
            }
            delay(1000)
        }
    }
    text?.let {
        androidx.compose.material3.Text(
            it,
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
            modifier = modifier
        )
    }
}
