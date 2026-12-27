// The whole backend is built on Media3's unstable player APIs (renderers, media sources,
// load-error policies); opt in once here rather than per call site.
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.hereliesaz.illumera.ui.player.base

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import okhttp3.ConnectionPool
import com.hereliesaz.illumera.data.net.guardCleartext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import io.github.assrender.AssExtractorsFactory
import io.github.assrender.AssHandler
import io.github.assrender.AssRenderersFactory
import io.github.assrender.SubtitleOverlayView
import java.util.Locale
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield


private val BRACKET_CONTENT_REGEX = Regex("\\[[^\\]]*]")
private val NON_LETTER_DIGIT_REGEX = Regex("[^\\p{L}\\p{N}]")
private val WHITESPACE_REGEX = Regex("\\s+")
// "CC" as a standalone word in a subtitle label ("English CC", "[cc]"), not inside "Accent".
private val CC_WORD_REGEX = Regex("(?<![\\p{L}\\p{N}])cc(?![\\p{L}\\p{N}])")
private const val AUDIO_SWITCH_RECOVERY_DELAY_MS = 1_500L
private const val AUDIO_SWITCH_RECOVERY_SEEK_BACK_MS = 500L
private const val IO_AUTO_RETRY_DELAY_MS = 450L
private const val AUDIO_AUTO_RETRY_DELAY_MS = 1_200L
private const val MAX_IO_AUTO_RETRIES_PER_SOURCE = 1
private const val MAX_AUDIO_AUTO_RETRIES_PER_SOURCE = 3
private const val MAX_RUNTIME_CHECK_RETRIES_PER_SOURCE = 1

internal fun shouldAdvanceSourceForHttpStatus(
    responseCode: Int,
    hasRetried416: Boolean = false
): Boolean = responseCode != 416 || hasRetried416

// A source error this close to the end means the file finished, not that the source is bad.
// Wider than ExoPlayer's read-ahead (50s by default, 30s for torrents): the read past the
// last byte fails while the playhead is still up to that far behind it.
internal const val END_OF_STREAM_WINDOW_MS = 60_000L

internal fun isWithinEndWindow(positionMs: Long, durationMs: Long): Boolean =
    durationMs > 0L && positionMs > 0L && durationMs - positionMs <= END_OF_STREAM_WINDOW_MS

/**
 * What the error screen says. A source the player cannot read as video (an HTML page where a video
 * file was expected, or a format it has no parser for) gets a plain sentence; the code stays in
 * brackets for reports. Other failures keep their code, with the HTTP status or runtime detail.
 */
internal fun playbackErrorText(code: String, httpStatus: Int?, runtimeDetail: String?): String = when {
    code.equals(UNREADABLE_SOURCE_CODE, ignoreCase = true) || code.equals("ERROR_CODE_PARSING_CONTAINER_MALFORMED", ignoreCase = true) ->
        "This source isn't a video file the player can read. It may be a web page. ($code)"
    httpStatus != null -> "$code (HTTP $httpStatus)"
    runtimeDetail != null -> "$code: $runtimeDetail"
    else -> code
}

/** The error Media3 reports when the address does not lead to a container it can parse. */
internal const val UNREADABLE_SOURCE_CODE = "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED"

/** True when [errorMessage] (as built by [playbackErrorText]) is the unreadable-source error. */
internal fun isUnreadableSourceMessage(errorMessage: String?): Boolean =
    errorMessage?.contains(UNREADABLE_SOURCE_CODE, ignoreCase = true) == true

internal fun isFailedRuntimeCheckCode(errorCodeName: String): Boolean =
    errorCodeName.equals("ERROR_CODE_FAILED_RUNTIME_CHECK", ignoreCase = true)

internal enum class AdaptiveStreamKind { HLS, DASH, PROGRESSIVE }

private val PROGRESSIVE_EXTENSIONS = setOf(
    "mkv", "mp4", "m4v", "webm", "avi", "mov", "ts", "m2ts", "mts", "flv", "wmv", "mpg", "mpeg", "3gp", "ogv"
)

/**
 * Classifies a stream as HLS / DASH / progressive. An explicit MediaItem mime type wins,
 * then the URL path's file extension (.m3u8 / .mpd). Path segments such as `/hls/`,
 * `/dash/` or `/playlist` are only a weak hint, used when the path has no known
 * progressive file extension — a debrid link like `/dash/Movie.mkv` stays progressive.
 * Query strings are ignored so `?redirect=foo.m3u8` cannot flip the decision.
 */
internal fun detectAdaptiveStreamKind(path: String?, mimeType: String?): AdaptiveStreamKind {
    when (mimeType?.lowercase(Locale.US)) {
        "application/x-mpegurl", "application/vnd.apple.mpegurl" -> return AdaptiveStreamKind.HLS
        "application/dash+xml" -> return AdaptiveStreamKind.DASH
    }
    val lowerPath = path.orEmpty().lowercase(Locale.US)
    val extension = lowerPath.substringAfterLast('/').substringAfterLast('.', "")
    when (extension) {
        "m3u8" -> return AdaptiveStreamKind.HLS
        "mpd" -> return AdaptiveStreamKind.DASH
    }
    if (extension in PROGRESSIVE_EXTENSIONS) return AdaptiveStreamKind.PROGRESSIVE
    val segments = lowerPath.split('/').filter { it.isNotEmpty() }
    return when {
        segments.any { it == "hls" || it == "playlist" } -> AdaptiveStreamKind.HLS
        segments.any { it == "dash" } -> AdaptiveStreamKind.DASH
        else -> AdaptiveStreamKind.PROGRESSIVE
    }
}

/**
 * Track-language match: exact normalized code first is handled by callers; this is the
 * primary-subtag comparison (e.g. "pt-br" vs "pt") used as the fallback, mirroring
 * StreamSortingService.languageCodesMatch.
 */
internal fun languagePrimarySubtagsMatch(a: String?, b: String?): Boolean {
    val left = normalizeLanguageToIso2(a)
    val right = normalizeLanguageToIso2(b)
    if (left == "und" || right == "und") return false
    return left.substringBefore('-').equals(right.substringBefore('-'), ignoreCase = true)
}

class ExoPlayerBackend(
    private val appContext: Context,
    private val playbackSettings: PlaybackSettings = PlaybackSettings(),
    activity: Activity? = null
) : PlayerPlaybackController, PlayerRenderSurface {

    private val directLinkRouter = com.hereliesaz.illumera.data.torrent.DirectLinkRouter.from(appContext)

    private val frameRateManager: FrameRateManager? =
        if (playbackSettings.frameRateMatching && activity != null) FrameRateManager(activity) else null

    /**
     * Called when the user selects a magnet source in the player.
     * The lambda receives (magnetUrl, fileIdx, fileName, onReady) where onReady should be
     * called with the localhost proxy URL once the torrent stream is ready.
     */
    /** Logical-source events are synchronous so rapid fallback cannot misattribute outcomes. */
    var onStartupSourceSelected: ((String) -> Unit)? = null
    var onStartupFailure: ((String) -> Unit)? = null
    var onStartupFrame: ((String, Long) -> Unit)? = null

    var onMagnetSourceSelected: ((magnetUrl: String, fileIdx: Int, fileName: String, onReady: (localUrl: String) -> Unit, onError: (message: String) -> Unit) -> Unit)? = null

    /**
     * Resolves the external subtitle set for a concrete source immediately before a
     * live source switch. The switch then uses the existing current-position rebuild,
     * so source-specific subtitle hooks do not require a second reload.
     */
    var onResolveSourceSubtitles: (suspend (PlayerSourceOption) -> List<PlayerSubtitleSource>)? = null

    /**
     * Finds the video behind a source that turned out to be a web page. Asked once per source when
     * the player reports the container as unreadable; the result replaces the source's address
     * and headers and playback restarts on it.
     */
    var onResolveWebPage: (suspend (PlayerSourceOption) -> com.hereliesaz.illumera.data.web.ResolvedWebVideo?)? = null
    private val webPagesTried = mutableSetOf<String>()

    override val backendType: PlayerBackendType = PlayerBackendType.EXOPLAYER

    private val scopeJob = SupervisorJob()
    private val scope = CoroutineScope(scopeJob + Dispatchers.Main)

    private val _uiState = MutableStateFlow(PlayerUiState())

    // Decoded video dimensions (pixel-aspect corrected), used to shape the PiP window.
    private val _videoSize = MutableStateFlow(0 to 0)
    val videoSize: StateFlow<Pair<Int, Int>> = _videoSize.asStateFlow()
    override val uiState: StateFlow<PlayerUiState> = _uiState

    private val _sourceOptions = MutableStateFlow<List<PlayerSourceOption>>(emptyList())
    override val sourceOptions: StateFlow<List<PlayerSourceOption>> = _sourceOptions
    private val _excludedSourceIds = MutableStateFlow<Set<String>>(emptySet())
    override val excludedSourceIds: StateFlow<Set<String>> = _excludedSourceIds
    private val _sourceListDisabled = MutableStateFlow(false)
    override val sourceListDisabled: StateFlow<Boolean> = _sourceListDisabled

    private val _audioTracks = MutableStateFlow<List<PlayerTrackOption>>(emptyList())
    override val audioTracks: StateFlow<List<PlayerTrackOption>> = _audioTracks

    private val _subtitleTracks = MutableStateFlow<List<PlayerTrackOption>>(emptyList())
    override val subtitleTracks: StateFlow<List<PlayerTrackOption>> = _subtitleTracks

    private val _playerReady = MutableStateFlow<ExoPlayer?>(null)

    private var playbackVolume = 1f

    /** Apply volume to the current player and to one created after source warmup. */
    fun setVolume(volume: Float) {
        playbackVolume = volume.coerceIn(0f, 1f)
        exoPlayer?.volume = playbackVolume
    }

    private var released = false
    private var loadToken = 0L
    // A newly selected magnet or a suspended prepare can still leave the previous
    // media item on the player. Its callbacks must not train the new source.
    private var startupPreparedToken: Long? = null

    private fun reportStartupFailure() {
        if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
        currentSourceId?.let { onStartupFailure?.invoke(it) }
    }
    private var sourceSelectionGeneration = 0L
    private var exoPlayer: ExoPlayer? = null
    private var progressJob: Job? = null
    private var sourceSubtitleResolutionJob: Job? = null
    private var audioSwitchRecoveryJob: Job? = null
    private val resolvedTorrentUrls = mutableMapOf<String, String>()
    private var assHandler: AssHandler? = null

    private fun getOrCreateAssHandler(): AssHandler {
        assHandler?.let { return it }
        val overlay = SubtitleOverlayView(appContext)
        val handler = AssHandler(appContext, overlay)
        handler.onAssTrackDetected = {
            // Hide ExoPlayer's subtitle view when ASS track is detected
            scope.launch(Dispatchers.Main) {
                playerView?.subtitleView?.visibility = android.view.View.GONE
            }
        }
        assHandler = handler
        return handler
    }

    private fun syncAssTrackWithExoPlayer(tracks: Tracks) {
        val handler = assHandler ?: return
        // Count ALL text tracks (not just ASS) to match AssTrackOutput numbering
        var textTrackIndex = 0
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val mime = format.sampleMimeType ?: ""
                val isAss = mime == "text/x-ssa" || mime == "text/x-ass" || mime == androidx.media3.common.MimeTypes.TEXT_SSA
                if (group.isTrackSelected(i)) {
                    if (isAss) {
                        handler.selectTrack(textTrackIndex)
                        playerView?.subtitleView?.visibility = android.view.View.GONE
                    } else {
                        handler.clearOverlay()
                        playerView?.subtitleView?.visibility = android.view.View.VISIBLE
                    }
                    return
                }
                textTrackIndex++
            }
        }
    }

    /** Find the text track index for a given TrackLocator by counting ALL text tracks */
    private fun findAssTrackIndex(tracks: Tracks, locator: TrackLocator): Int {
        var textIndex = 0
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                if (group.mediaTrackGroup == locator.trackGroup && i == locator.trackIndex) {
                    val mime = group.getTrackFormat(i).sampleMimeType ?: ""
                    val isAss = mime == "text/x-ssa" || mime == "text/x-ass" || mime == MimeTypes.TEXT_SSA
                    return if (isAss) textIndex else -1
                }
                textIndex++
            }
        }
        return -1
    }

    private var loadRequest: PlayerLoadRequest? = null
    private var currentSourceId: String? = null
    private var pendingAudioTrackId: String? = null
    private var pendingSubtitleTrackId: String? = null
    private var hasAppliedAudioLanguagePref = false
    // The viewer chose an audio track in the panel: no language rule overrides it.
    private var userPickedAudioTrack = false
    private var hasAppliedSubtitleLanguagePref = false

    private var externalSubtitleSources: Map<String, PlayerSubtitleSource> = emptyMap()
    // External subtitle ids built into the media source now playing. Subtitles that arrive
    // later are listed at once but only become playable after a rebuild of the source.
    private var loadedExternalSubtitleIds: Set<String> = emptySet()
    // Whether the viewer wants subtitles in this session (a remembered or chosen non-"None" track).
    private var wantsSubtitles = false
    private var externalSubtitleLabelKeys: Map<String, String?> = emptyMap()

    // A late-arriving external subtitle shown without rebuilding the source (OutOfBandSubtitle).
    private var outOfBandSubtitleId: String? = null
    private var outOfBandSubtitle: OutOfBandSubtitle? = null
    private var outOfBandJob: Job? = null
    private var outOfBandShownCues: List<androidx.media3.common.text.Cue> = emptyList()
    private val outOfBandCache = mutableMapOf<String, OutOfBandSubtitle>()

    private fun replaceExternalSubtitles(subtitles: List<PlayerSubtitleSource>) {
        val normalized = subtitles.mapIndexed { index, subtitle ->
            val normalizedId = subtitle.id.trim().ifBlank { "ext_$index" }
            val normalizedLabel = subtitle.label.ifBlank { "Subtitle ${index + 1}" }
            subtitle.copy(id = normalizedId, label = normalizedLabel)
        }

        loadRequest = loadRequest?.copy(subtitles = normalized)
        externalSubtitleSources = normalized.associateBy { subtitle ->
            externalSubtitleTrackId(subtitle.id)
        }
        externalSubtitleLabelKeys = externalSubtitleSources.mapValues { (_, source) ->
            normalizedSubtitleLabelKey(source.label)
        }

        subtitleFormatHintsByTrackId.clear()
        subtitleFormatHintsByLabelLanguage.clear()
        subtitleFormatHintsByLabel.clear()
    }
    private val _okHttpClientLazy: Lazy<OkHttpClient> = lazy {
        OkHttpClient.Builder()
            .connectTimeout(8000, TimeUnit.MILLISECONDS)
            .readTimeout(8000, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .guardCleartext()
            .build()
    }
    private val okHttpClient: OkHttpClient by _okHttpClientLazy
    private val _torrentOkHttpClientLazy: Lazy<OkHttpClient> = lazy {
        OkHttpClient.Builder()
            .connectTimeout(8000, TimeUnit.MILLISECONDS)
            .readTimeout(120_000, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .build()
    }
    private val torrentOkHttpClientLazy: OkHttpClient by _torrentOkHttpClientLazy
    private var forcedSubtitleTrackId: String? = null
    private var ioAutoRetrySourceId: String? = null
    private var ioAutoRetryCountForCurrentSource: Int = 0
    private var hasRetriedCurrentSourceAfter416: Boolean = false
    private var pendingErrorFallbackPosition: Pair<String, Long>? = null
    private var runtimeCheckRetrySourceId: String? = null
    private var runtimeCheckRetryCountForCurrentSource: Int = 0
    private var pendingHintTrackRefresh: Boolean = false
    private var hintTrackRefreshJob: Job? = null
    private var pendingStartPositionMs: Long = 0L
    /** The start position asked for by [load]: a saved resume point, not a mid-play switch. */
    private var savedResumePositionMs = 0L
    private var isTorrentStream: Boolean = false
    private var cachedIsTvDevice: Boolean? = null
    private val sharedExtractorsFactory by lazy { createExtractorsFactory() }
    private val subtitleFormatHintsByTrackId = mutableMapOf<String, String>()
    private val subtitleFormatHintsByLabelLanguage = mutableMapOf<String, String>()
    private val subtitleFormatHintsByLabel = mutableMapOf<String, String>()
    private var playerView: PlayerView? = null
    private var subtitleVerticalOffsetPercent: Int = 0
    private var subtitleSizePercent: Int = 100
    private val subtitleDelayUs = AtomicLong(0L)
    private var subtitleTextColor: Int = 0xFFFFFFFF.toInt()
    private var subtitleBackgroundColor: Int = 0x00000000
    private var lastCueGroup: androidx.media3.common.text.CueGroup? = null
    private companion object {
        private const val DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION = 0.08f
        private const val MIN_SUBTITLE_OFFSET_PERCENT = -20
        private const val MAX_SUBTITLE_OFFSET_PERCENT = 20
        private const val DEFAULT_SUBTITLE_BASE_FONT_SIZE_SP = 24f
        private const val MIN_SUBTITLE_SIZE_PERCENT = 50
        private const val MAX_SUBTITLE_SIZE_PERCENT = 200
        private const val MIN_SUBTITLE_DELAY_MS = -10_000L
        private const val MAX_SUBTITLE_DELAY_MS = 10_000L
        private const val OUT_OF_BAND_SUBTITLE_TICK_MS = 50L
    }

    private data class TrackLocator(
        val trackGroup: TrackGroup,
        val trackIndex: Int
    )

    private val audioTrackLocators = mutableMapOf<String, TrackLocator>()
    private val subtitleTrackLocators = mutableMapOf<String, TrackLocator>()

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
            _uiState.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    isReady = playbackState == Player.STATE_READY,
                    isEnded = playbackState == Player.STATE_ENDED
                )
            }
            if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                _uiState.update { state -> state.copy(errorMessage = null) }
                ioAutoRetrySourceId = currentSourceId
                ioAutoRetryCountForCurrentSource = 0
                runtimeCheckRetrySourceId = currentSourceId
                runtimeCheckRetryCountForCurrentSource = 0
            }
            if (playbackState == Player.STATE_READY) {
                val pendingSeekMs = pendingStartPositionMs
                if (pendingSeekMs > 0L) {
                    pendingStartPositionMs = 0L
                    exoPlayer?.let { p ->
                        val startMs = startPositionOnReady(pendingSeekMs, savedResumePositionMs, p.duration)
                        if (startMs <= 0L) return@let
                        p.setSeekParameters(
                            if (isTorrentStream) SeekParameters.NEXT_SYNC
                            else SeekParameters.CLOSEST_SYNC
                        )
                        p.seekTo(startMs)
                    }
                }
                if (pendingHintTrackRefresh) {
                    pendingHintTrackRefresh = false
                    scheduleHintTrackRefresh()
                }
            }
            updateProgressLoopState()
            updateProgressState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
            _uiState.update { it.copy(isPlaying = isPlaying) }
            updateProgressLoopState()
            updateProgressState()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
            _uiState.update { it.copy(playWhenReady = playWhenReady) }
            updateProgressLoopState()
            updateProgressState()
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _videoSize.value = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt() to videoSize.height
            }
        }

        override fun onRenderedFirstFrame() {
            if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
            if (!_uiState.value.hasRenderedFirstFrame) {
                currentSourceId?.let { onStartupFrame?.invoke(it, exoPlayer?.duration ?: 0L) }
            }
            _uiState.update { it.copy(hasRenderedFirstFrame = true) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            refreshTrackOptions(tracks)
            applyPendingTrackSelections()
            if (playbackSettings.assRendererEnabled) syncAssTrackWithExoPlayer(tracks)
        }

        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            if (outOfBandSubtitleId != null) {
                // PlayerView applies the player's cues too; put ours back after it.
                playerView?.subtitleView?.let { sv -> sv.post { if (outOfBandSubtitleId != null) sv.setCues(outOfBandShownCues) } }
                return
            }
            lastCueGroup = cueGroup
            applyTransformedCues()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
            // A source failing in the last stretch has played to its end: servers often answer
            // the read past the last byte with 416 or drop the connection. Treat it as the end of
            // the episode, or the retries below restart it or switch to the next source.
            if (isSourceErrorAtEnd(error)) {
                _uiState.update { it.copy(isEnded = true, isBuffering = false, errorMessage = null) }
                return
            }
            if (retryAfterFailedRuntimeCheck(error)) return
            // A web page where a video file was expected: find the video on the page.
            if (tryResolveWebPage(error)) return
            if (retryFromStartAfter416(error)) return
            // A non-2xx response means the current media URL itself was rejected. When
            // ranked fallback is enabled, advance immediately instead of retrying the same
            // protected/expired URL and showing ERROR_CODE_IO_BAD_HTTP_STATUS again.
            if (tryNextSourceOnBadHttpStatus(error)) return
            if (attemptAutoRetryFromIoError(error)) return
            // The same-source retries are spent (e.g. ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            // again): this source's host is unreachable, so move on rather than stop.
            if (tryNextSourceAfterIoFailure(error)) return
            // Parsing errors near the end of a stream are common with some sources.
            // Treat them as playback completion instead of showing an error.
            if (isParsingErrorNearEnd(error)) {
                _uiState.update { it.copy(isEnded = true, isBuffering = false) }
                return
            }
            // Container-level parsing errors mid-stream usually mean this source is corrupt
            // or incompatible. If other sources are loaded, silently switch to the next one
            // rather than showing an error overlay.
            if (tryNextSourceOnParsingError(error)) return
            if (error.errorCodeName.startsWith("ERROR_CODE_IO_") || error.errorCodeName.contains("PARSING")) {
                reportStartupFailure()
            }
            _uiState.update {
                it.copy(
                    errorMessage = playbackErrorMessage(error),
                    isBuffering = false
                )
            }
        }
    }

    private var appliedVideoFrameRate: Float = 0f

    private val analyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            MvcStats.decoderName = decoderName
        }

        override fun onDownstreamFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            mediaLoadData: MediaLoadData
        ) {
            // Frame rate matching: detect video track format changes
            if (mediaLoadData.trackType == C.TRACK_TYPE_VIDEO && frameRateManager != null) {
                val rawRate = mediaLoadData.trackFormat?.frameRate ?: Format.NO_VALUE.toFloat()
                if (rawRate > 0f) {
                    val snapped = frameRateManager.snapToStandardRate(rawRate)
                    if (snapped != appliedVideoFrameRate) {
                        appliedVideoFrameRate = snapped
                        scope.launch(Dispatchers.Main) {
                            frameRateManager.matchDisplayToFrameRate(snapped)
                        }
                    }
                }
            }
            if (mediaLoadData.trackType != C.TRACK_TYPE_TEXT) return
            val trackFormat = mediaLoadData.trackFormat ?: return
            val formatTag = inferSubtitleFormatTag(format = trackFormat, externalUrl = null) ?: return

            var didUpdateHint = false
            val explicitId = trackFormat.id?.trim()?.takeIf { it.isNotEmpty() }
            if (explicitId != null) {
                val stableId = externalSubtitleTrackId(explicitId)
                if (subtitleFormatHintsByTrackId[stableId] != formatTag) {
                    subtitleFormatHintsByTrackId[stableId] = formatTag
                    didUpdateHint = true
                }
            }
            subtitleLabelLanguageKey(trackFormat.label, trackFormat.language)?.let { key ->
                if (subtitleFormatHintsByLabelLanguage[key] != formatTag) {
                    subtitleFormatHintsByLabelLanguage[key] = formatTag
                    didUpdateHint = true
                }
            }
            normalizedSubtitleLabelKey(trackFormat.label)?.let { key ->
                if (subtitleFormatHintsByLabel[key] != formatTag) {
                    subtitleFormatHintsByLabel[key] = formatTag
                    didUpdateHint = true
                }
            }
            if (!didUpdateHint) return
            val livePlayer = exoPlayer ?: return
            if (livePlayer.playbackState != Player.STATE_READY) {
                pendingHintTrackRefresh = true
                return
            }
            scheduleHintTrackRefresh()
        }
    }

    @Composable
    override fun Content(modifier: Modifier) {
        val player by _playerReady.collectAsStateWithLifecycle()
        val currentUiState by _uiState.collectAsStateWithLifecycle()
        if (player != null) {
            AndroidView(
                modifier = modifier.fillMaxSize(),
                factory = { context ->
                    android.widget.FrameLayout(context).apply {
                        // PlayerView
                        val pv = PlayerView(context).apply {
                            this.player = player
                            useController = false
                            keepScreenOn = true
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            applySubtitleOffset(this, subtitleVerticalOffsetPercent)
                            applySubtitleSize(this, subtitleSizePercent)
                            applySubtitleCaptionStyle(this)
                            playerView = this
                        }
                        addView(pv, android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                        ))

                        // ASS subtitle overlay as sibling ON TOP of PlayerView
                        if (playbackSettings.assRendererEnabled) {
                            val overlay = assHandler?.overlayView ?: SubtitleOverlayView(context)
                            // The handler's overlay outlives this view tree; when the player view
                            // is rebuilt it is still attached to the old frame (crash #140).
                            (overlay.parent as? android.view.ViewGroup)?.removeView(overlay)
                            addView(overlay, android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                            ))
                        }
                    }
                },
                update = { frame ->
                    val pv = frame.getChildAt(0) as? PlayerView
                    if (pv != null) {
                        pv.keepScreenOn = player?.isPlaying == true
                        applyVideoResizeMode(pv, currentUiState.resizeMode)
                        applySubtitleOffset(pv, currentUiState.subtitleVerticalOffsetPercent)
                        applySubtitleSize(pv, currentUiState.subtitleSizePercent)
                        applySubtitleCaptionStyle(pv)
                    }
                }
            )
        } else {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }
    }

    override fun load(request: PlayerLoadRequest) {
        if (released) return
        savedResumePositionMs = request.startPositionMs
        sourceSubtitleResolutionJob?.cancel()
        sourceSubtitleResolutionJob = null
        sourceSelectionGeneration++
        loadToken++
        _excludedSourceIds.value = emptySet()
        _sourceListDisabled.value = false
        webPagesTried.clear()

        // Stop the previous item before the asynchronous source build begins. Otherwise it can
        // continue advancing (or publish STATE_ENDED) during the gap and its progress can be
        // mistaken for the newly requested episode.
        exoPlayer?.let { previousPlayer ->
            previousPlayer.playWhenReady = false
            previousPlayer.stop()
        }

        // Emit loading state immediately so Compose can render the spinner
        _uiState.update { it.resetForNewLoad() }

        // Run all normalization and preparation in a coroutine to avoid blocking the main thread
        scope.launch {
            yield() // Let Compose render loading state before any heavy work

            if (released) return@launch

            subtitleFormatHintsByTrackId.clear()
            subtitleFormatHintsByLabelLanguage.clear()
            subtitleFormatHintsByLabel.clear()

            val normalizedSubtitles = request.subtitles.mapIndexed { index, subtitle ->
                val normalizedId = subtitle.id.trim().ifBlank { "ext_$index" }
                val normalizedLabel = subtitle.label.ifBlank { "Subtitle ${index + 1}" }
                subtitle.copy(id = normalizedId, label = normalizedLabel)
            }
            val normalizedRequest = request.copy(subtitles = normalizedSubtitles)

            loadRequest = normalizedRequest
            externalSubtitleSources = normalizedSubtitles.associateBy { subtitle ->
                externalSubtitleTrackId(subtitle.id)
            }
            externalSubtitleLabelKeys = externalSubtitleSources.mapValues { (_, source) ->
                normalizedSubtitleLabelKey(source.label)
            }
            pendingAudioTrackId = normalizedRequest.preferredAudioTrackId
            pendingSubtitleTrackId = normalizeSubtitleSelectionId(normalizedRequest.preferredSubtitleTrackId)
            wantsSubtitles = pendingSubtitleTrackId.let { !it.isNullOrBlank() && it != SUBTITLE_OFF_TRACK_ID }
            forcedSubtitleTrackId = pendingSubtitleTrackId?.takeIf { it in externalSubtitleSources.keys }
            hasAppliedAudioLanguagePref = false
            userPickedAudioTrack = false
            hasAppliedSubtitleLanguagePref = false

            val defaultSource = PlayerSourceOption(
                id = "default",
                url = normalizedRequest.mediaUrl,
                label = normalizedRequest.title.ifBlank { "Source" },
                title = normalizedRequest.title.ifBlank { "Source" }
            )
            val normalizedSources = normalizedRequest.sources
                .mapIndexed { index, source ->
                    val id = source.id.ifBlank { "source_$index" }
                    val label = source.label.ifBlank { "Source ${index + 1}" }
                    source.copy(id = id, label = label)
                }
                .distinctBy { it.id }
                .ifEmpty { listOf(defaultSource) }

            _sourceOptions.value = normalizedSources
            // Match by URL first; if no match (e.g. torrent magnet resolved to localhost),
            // use defaultSource for playback but track the first source as current
            val initialSource = normalizedSources.firstOrNull { it.url == normalizedRequest.mediaUrl }
            if (initialSource != null) {
                currentSourceId = initialSource.id
                prepareSource(
                    source = initialSource,
                    startPositionMs = request.startPositionMs,
                    autoPlay = request.autoPlay
                )
            } else {
                // A resolved torrent URL is a playable localhost URL while the source
                // option must retain its logical magnet URI. Keep the resolved URL
                // separately so switching away and back can re-open the torrent instead
                // of trying to use a localhost URL whose backing torrent was dropped.
                val firstSource = normalizedSources.firstOrNull()
                if (firstSource != null) {
                    currentSourceId = firstSource.id
                    val resolvedSource = firstSource.copy(url = normalizedRequest.mediaUrl)
                    // Keep the logical source option intact, but remember the URL actually
                    // prepared. This applies to torrents and to debrid placeholders that were
                    // upgraded to a ready URL before PlayerScreen loaded.
                    resolvedTorrentUrls[firstSource.id] = normalizedRequest.mediaUrl
                    prepareSource(
                        source = resolvedSource,
                        startPositionMs = request.startPositionMs,
                        autoPlay = request.autoPlay
                    )
                } else {
                    currentSourceId = defaultSource.id
                    prepareSource(
                        source = defaultSource,
                        startPositionMs = request.startPositionMs,
                        autoPlay = request.autoPlay
                    )
                }
            }
        }
    }

    override fun play() {
        if (released) return
        val player = exoPlayer ?: return
        val wasPaused = !player.playWhenReady
        player.play()
        if (wasPaused && player.playbackState == Player.STATE_READY && !isTorrentStream) {
            // Force a codec flush on resume to prevent indefinite buffering on
            // certain MKV files. EXACT seek parameters keep the playhead where the
            // viewer paused; CLOSEST_SYNC would jump to the nearest keyframe, which
            // can be seconds away.
            val pos = player.currentPosition.coerceAtLeast(0L)
            player.setSeekParameters(SeekParameters.EXACT)
            player.seekTo(pos)
        }
    }

    override fun pause() {
        if (released) return
        exoPlayer?.pause()
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        pendingStartPositionMs = 0L
        val player = exoPlayer ?: return
        player.setSeekParameters(
            if (isTorrentStream) SeekParameters.NEXT_SYNC
            else SeekParameters.CLOSEST_SYNC
        )
        player.seekTo(positionMs.coerceAtLeast(0L))
        updateProgressState()
    }

    override fun seekBy(deltaMs: Long) {
        if (released) return
        pendingStartPositionMs = 0L
        val player = exoPlayer ?: return
        player.setSeekParameters(
            if (deltaMs >= 0L) SeekParameters.NEXT_SYNC else SeekParameters.PREVIOUS_SYNC
        )
        val duration = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, duration)
        player.seekTo(target)
        updateProgressState()
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (released) return
        val safeSpeed = speed.coerceIn(0.25f, 2.0f)
        exoPlayer?.setPlaybackSpeed(safeSpeed)
        _uiState.update { it.copy(playbackSpeed = safeSpeed) }
    }

    override fun setSourceExcluded(sourceId: String, excluded: Boolean) {
        _excludedSourceIds.update { current ->
            if (excluded) current + sourceId else current - sourceId
        }
    }

    override fun setSourceListDisabled(disabled: Boolean) {
        _sourceListDisabled.value = disabled
    }

    override fun selectSource(sourceId: String) {
        if (released) return
        if (sourceId == currentSourceId) return
        val source = _sourceOptions.value.firstOrNull { it.id == sourceId } ?: return
        onStartupSourceSelected?.invoke(sourceId)
        val resolver = onResolveSourceSubtitles

        sourceSubtitleResolutionJob?.cancel()
        sourceSubtitleResolutionJob = null
        sourceSelectionGeneration++
        val generation = sourceSelectionGeneration
        _uiState.update { it.copy(errorMessage = null, isBuffering = resolver != null || it.isBuffering) }

        if (resolver == null) {
            selectSourceAfterSubtitleResolution(sourceId, source)
            return
        }

        // Switch now; the new source's subtitles follow. Waiting for every subtitle addon
        // before switching held the stream on a spinner for up to the slowest addon's timeout.
        // The previous source's subtitles may be specific to that file, so none carry over.
        replaceExternalSubtitles(emptyList())
        selectSourceAfterSubtitleResolution(sourceId, source)
        sourceSubtitleResolutionJob = scope.launch {
            val resolvedSubtitles = try {
                resolver(source)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (released || generation != sourceSelectionGeneration) return@launch
            addExternalSubtitles(resolvedSubtitles)
        }
    }

    /**
     * Subtitles found after playback started. They join the subtitle menu at once without
     * touching playback. The source is rebuilt at the current position (a brief rebuffer)
     * only when the viewer wants subtitles, so a forced-language track can be applied, or
     * later when the viewer picks one of the new tracks.
     */
    fun addExternalSubtitles(subtitles: List<PlayerSubtitleSource>, forMediaUrl: String? = null) {
        if (released) return
        val request = loadRequest ?: return
        // A list meant for another video (an episode change racing its load) is dropped;
        // that load carries its own subtitles.
        if (forMediaUrl != null && forMediaUrl != request.mediaUrl) return
        val knownUrls = request.subtitles.mapTo(HashSet()) { it.url }
        val added = subtitles.filter { it.url.isNotBlank() && it.url !in knownUrls }
        if (added.isEmpty()) return
        replaceExternalSubtitles(request.subtitles + added)
        exoPlayer?.let { refreshTrackOptions(it.currentTracks) }
        // Subtitles are wanted but none is showing (the remembered or forced-language track
        // wasn't available yet): pick it from the new arrivals. Shown out of band, no reload.
        val current = _uiState.value.selectedSubtitleTrackId
        if (wantsSubtitles && (current == null || current == SUBTITLE_OFF_TRACK_ID)) {
            val remembered = normalizeSubtitleSelectionId(
                _uiState.value.subtitleChoiceToRemember ?: request.preferredSubtitleTrackId
            )
            val options = _subtitleTracks.value.filter { it.id != SUBTITLE_OFF_TRACK_ID }
            val target = resolveForcedTrack(options, subtitleLanguagePolicy(remembered), remembered) { tracks, language ->
                findSubtitleTrackByLanguage(tracks, language)
            } ?: remembered?.takeIf { id -> options.any { it.id == id } }
            if (target != null) selectSubtitleTrack(target)
        }
    }

    private fun stopOutOfBandSubtitle() {
        outOfBandJob?.cancel()
        outOfBandJob = null
        if (outOfBandSubtitleId == null) return
        outOfBandSubtitleId = null
        outOfBandSubtitle = null
        outOfBandShownCues = emptyList()
        playerView?.subtitleView?.setCues(emptyList())
    }

    /** Fetch, parse and draw [id] over the video, tracking playback position and subtitle delay. */
    private fun startOutOfBandSubtitle(id: String, source: PlayerSubtitleSource) {
        stopOutOfBandSubtitle()
        outOfBandSubtitleId = id
        if (playbackSettings.assRendererEnabled) assHandler?.clearOverlay()
        playerView?.subtitleView?.visibility = android.view.View.VISIBLE
        outOfBandJob = scope.launch {
            val headers = subtitleRequestHeaders(source.url)
            val parsed = outOfBandCache[source.url] ?: withContext(Dispatchers.IO) {
                val requestBuilder = okhttp3.Request.Builder().url(source.url)
                headers.forEach { (name, value) -> requestBuilder.header(name, value) }
                val call = okHttpClient.newCall(requestBuilder.build())
                // Cancel the in-flight call when the subtitle is switched or playback stops.
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
                try {
                    runCatching {
                        call.execute().use { response ->
                            if (!response.isSuccessful) return@use null
                            response.body.bytes().let { OutOfBandSubtitle.parse(it, inferSubtitleMimeType(source.url)) }
                        }
                    }.getOrNull()
                } finally {
                    cancelHandle?.dispose()
                }
            }?.also { outOfBandCache[source.url] = it }
            if (outOfBandSubtitleId != id) return@launch
            if (parsed == null) {
                outOfBandSubtitleId = null
                _uiState.update { it.copy(selectedSubtitleTrackId = SUBTITLE_OFF_TRACK_ID) }
                exoPlayer?.let { refreshTrackOptions(it.currentTracks) }
                return@launch
            }
            outOfBandSubtitle = parsed
            while (outOfBandSubtitleId == id) {
                val player = exoPlayer ?: break
                val positionUs = player.currentPosition * 1000L - subtitleDelayUs.get()
                val cues = parsed.cuesAt(positionUs)
                if (cues != outOfBandShownCues) {
                    outOfBandShownCues = cues
                    lastCueGroup = androidx.media3.common.text.CueGroup(cues, positionUs.coerceAtLeast(0L))
                    playerView?.subtitleView?.setCues(cues)
                    applyTransformedCues()
                }
                delay(OUT_OF_BAND_SUBTITLE_TICK_MS)
            }
        }
    }

    /**
     * The current source's request headers, applied to an out-of-band subtitle only when
     * it is served from the same host (ExoPlayer's in-band path sends them for every load
     * through the source's data source; a third-party subtitle host must not get them).
     */
    private fun subtitleRequestHeaders(subtitleUrl: String): Map<String, String> {
        val source = loadRequest?.sources?.firstOrNull { it.id == currentSourceId } ?: return emptyMap()
        if (source.requestHeaders.isEmpty()) return emptyMap()
        val subtitleHost = runCatching { Uri.parse(subtitleUrl).host }.getOrNull() ?: return emptyMap()
        val sourceHost = runCatching { Uri.parse(source.url).host }.getOrNull() ?: return emptyMap()
        return if (subtitleHost.equals(sourceHost, ignoreCase = true)) source.requestHeaders else emptyMap()
    }

    private fun selectSourceAfterSubtitleResolution(sourceId: String, source: PlayerSourceOption) {
        if (released) return

        // Magnet URLs need TorrentService — delegate to the callback.
        if (source.url.startsWith("magnet:")) {
            val handler = onMagnetSourceSelected
            if (handler != null) {
                // The requested magnet becomes the logical selection immediately, before
                // resolution succeeds, so errors/retry are attributed to the source the
                // user actually chose. Advancing the token also invalidates older callbacks.
                loadToken++
                val selectionToken = loadToken
                currentSourceId = sourceId
                _uiState.update { it.copy(errorMessage = null, isBuffering = true, currentSourceId = sourceId) }
                handler(
                    source.url,
                    source.fileIdx,
                    source.fileName,
                    { localUrl ->
                        if (released || loadToken != selectionToken || currentSourceId != sourceId) return@handler
                        resolvedTorrentUrls[sourceId] = localUrl
                        switchToSource(sourceId, source.copy(url = localUrl))
                    },
                    { message ->
                        if (released || loadToken != selectionToken || currentSourceId != sourceId) return@handler
                        _uiState.update {
                            it.copy(
                                errorMessage = message.ifBlank { "Unable to open torrent source" },
                                isBuffering = false,
                                currentSourceId = sourceId
                            )
                        }
                    }
                )
                return
            }
        }

        switchToSource(sourceId, source)
    }

    private fun switchToSource(sourceId: String, source: PlayerSourceOption) {
        val player = exoPlayer
        val fallbackPosition = pendingErrorFallbackPosition
            ?.takeIf { it.first == sourceId }
            ?.second
        if (pendingErrorFallbackPosition?.first == sourceId) {
            pendingErrorFallbackPosition = null
        }
        val lastPosition = fallbackPosition
            ?: player?.currentPosition
            ?: _uiState.value.positionMs
        val wasPlaying = player?.playWhenReady ?: _uiState.value.playWhenReady
        val currentSpeed = player?.playbackParameters?.speed ?: _uiState.value.playbackSpeed

        loadToken++
        pendingAudioTrackId = null
        pendingSubtitleTrackId = null
        hasAppliedAudioLanguagePref = false
        userPickedAudioTrack = false
        hasAppliedSubtitleLanguagePref = false
        currentSourceId = sourceId
        stopOutOfBandSubtitle()

        val persistedOffset = playbackSettings.subtitleOffset
        subtitleVerticalOffsetPercent = persistedOffset
        lastCueGroup = null
        _uiState.update { it.copy(subtitleVerticalOffsetPercent = persistedOffset) }
        playerView?.let { applySubtitleOffset(it, persistedOffset) }

        prepareSource(
            source = source,
            startPositionMs = lastPosition,
            autoPlay = wasPlaying
        )
        setPlaybackSpeed(currentSpeed)
    }

    override fun selectAudioTrack(trackId: String?) {
        if (released) return
        if (!trackId.isNullOrBlank()) userPickedAudioTrack = true
        applyAudioTrack(trackId)
    }

    private fun applyAudioTrack(trackId: String?) {
        if (released) return
        val id = trackId?.takeIf { it.isNotBlank() } ?: return
        val player = exoPlayer ?: return
        val shouldResumeAfterSwitch = player.playWhenReady
        val locator = audioTrackLocators[id]
        if (locator == null) {
            pendingAudioTrackId = id
            return
        }

        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        builder.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
        builder.setOverrideForType(
            TrackSelectionOverride(locator.trackGroup, listOf(locator.trackIndex))
        )
        player.trackSelectionParameters = builder.build()
        if (shouldResumeAfterSwitch) {
            player.playWhenReady = true
            scheduleAudioSwitchRecovery(player)
        }
        pendingAudioTrackId = null
        _uiState.update { it.copy(selectedAudioTrackId = id) }
        refreshTrackOptions(player.currentTracks)
    }

    override fun selectSubtitleTrack(trackId: String?) {
        if (released) return
        val player = exoPlayer ?: return
        val id = normalizeSubtitleSelectionId(trackId) ?: SUBTITLE_OFF_TRACK_ID
        _uiState.update { it.copy(subtitleChoiceToRemember = null) }
        stopOutOfBandSubtitle()
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)

        wantsSubtitles = id != SUBTITLE_OFF_TRACK_ID
        if (id == SUBTITLE_OFF_TRACK_ID) {
            forcedSubtitleTrackId = null
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            player.trackSelectionParameters = builder.build()
            pendingSubtitleTrackId = null
            _uiState.update { it.copy(selectedSubtitleTrackId = SUBTITLE_OFF_TRACK_ID) }
            refreshTrackOptions(player.currentTracks)
            // Stop ASS rendering when subtitles are turned off
            if (playbackSettings.assRendererEnabled) assHandler?.clearOverlay()
            return
        }

        val locator = subtitleTrackLocators[id]
        if (locator != null) {
            forcedSubtitleTrackId = null
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(
                TrackSelectionOverride(locator.trackGroup, listOf(locator.trackIndex))
            )
            player.trackSelectionParameters = builder.build()
            pendingSubtitleTrackId = null
            _uiState.update { it.copy(selectedSubtitleTrackId = id) }
            refreshTrackOptions(player.currentTracks)

            // Switch ASS renderer to matching track, or clear if non-ASS
            if (playbackSettings.assRendererEnabled) {
                val format = locator.trackGroup.getFormat(locator.trackIndex)
                val mime = format.sampleMimeType ?: ""
                val isAss = mime == "text/x-ssa" || mime == "text/x-ass" || mime == androidx.media3.common.MimeTypes.TEXT_SSA
                if (isAss) {
                    val assIndex = findAssTrackIndex(player.currentTracks, locator)
                    if (assIndex >= 0) assHandler?.selectTrack(assIndex)
                    playerView?.subtitleView?.visibility = android.view.View.GONE
                } else {
                    assHandler?.clearOverlay()
                    playerView?.subtitleView?.visibility = android.view.View.VISIBLE
                }
            }
            return
        }

        // A subtitle that arrived after this source was built: the player can't load it without
        // a rebuild, so it is drawn out of band and the player's own text track is turned off.
        val lateSubtitle = externalSubtitleSources[id]
        if (lateSubtitle != null && id !in loadedExternalSubtitleIds) {
            forcedSubtitleTrackId = null
            pendingSubtitleTrackId = null
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            player.trackSelectionParameters = builder.build()
            _uiState.update { it.copy(selectedSubtitleTrackId = id) }
            refreshTrackOptions(player.currentTracks)
            startOutOfBandSubtitle(id, lateSubtitle)
            return
        }

        // External or not-yet-available track — mark as pending so it gets
        // applied once onTracksChanged fires with the locator available.
        forcedSubtitleTrackId = if (id in externalSubtitleSources.keys) id else null
        pendingSubtitleTrackId = id
        _uiState.update { it.copy(selectedSubtitleTrackId = id) }
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        player.trackSelectionParameters = builder.build()
    }

    override fun setSubtitleVerticalOffset(percent: Int) {
        if (released) return
        val clamped = percent.coerceIn(MIN_SUBTITLE_OFFSET_PERCENT, MAX_SUBTITLE_OFFSET_PERCENT)
        subtitleVerticalOffsetPercent = clamped
        _uiState.update { it.copy(subtitleVerticalOffsetPercent = clamped) }
        playerView?.let { applySubtitleOffset(it, clamped) }
        applyTransformedCues()
    }

    override fun setSubtitleSize(percent: Int) {
        if (released) return
        val clamped = percent.coerceIn(MIN_SUBTITLE_SIZE_PERCENT, MAX_SUBTITLE_SIZE_PERCENT)
        subtitleSizePercent = clamped
        _uiState.update { it.copy(subtitleSizePercent = clamped) }
        playerView?.let { applySubtitleSize(it, clamped) }
        applyTransformedCues()
    }

    override fun setSubtitleDelay(delayMs: Long) {
        if (released) return
        val clamped = delayMs.coerceIn(MIN_SUBTITLE_DELAY_MS, MAX_SUBTITLE_DELAY_MS)
        subtitleDelayUs.set(clamped * 1000L)
        _uiState.update { it.copy(subtitleDelayMs = clamped) }
    }

    override fun setSubtitleTextColor(color: Int) {
        if (released) return
        subtitleTextColor = color
        _uiState.update { it.copy(subtitleTextColor = color) }
        playerView?.let { applySubtitleCaptionStyle(it) }
    }

    override fun setSubtitleBackgroundColor(color: Int) {
        if (released) return
        subtitleBackgroundColor = color
        _uiState.update { it.copy(subtitleBackgroundColor = color) }
        playerView?.let { applySubtitleCaptionStyle(it) }
    }

    override fun setResizeMode(mode: Int) {
        if (released) return
        val normalizedMode = if (mode in 0..5) mode else 0
        _uiState.update { it.copy(resizeMode = normalizedMode) }
        playerView?.let { applyVideoResizeMode(it, normalizedMode) }
    }

    /** The content frame already carrying the stereo re-layout listener (one per view tree). */
    private var stereoLayoutListenerView: android.view.View? = null

    override fun setStereoLayout(layout: StereoLayout) {
        if (released) return
        _uiState.update { it.copy(stereoLayout = layout) }
        playerView?.let { applyVideoResizeMode(it, _uiState.value.resizeMode) }
    }

    private fun applyVideoResizeMode(pv: PlayerView, mode: Int) {
        val stereo = _uiState.value.stereoLayout
        val encodedZoom = mode == 5 && stereo == StereoLayout.OFF
        pv.resizeMode = if (encodedZoom || stereo != StereoLayout.OFF) AspectRatioFrameLayout.RESIZE_MODE_FIT else mode

        val contentFrame = pv.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame)
        val targetView = contentFrame ?: pv.videoSurfaceView
        if (targetView != null && stereoLayoutListenerView !== targetView) {
            // The eye transform depends on the laid-out frame; redo it whenever that changes.
            stereoLayoutListenerView = targetView
            targetView.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                if (r - l != oldR - oldL || b - t != oldB - oldT) {
                    playerView?.let { applyVideoResizeMode(it, _uiState.value.resizeMode) }
                }
            }
        }
        if (targetView != null && stereo != StereoLayout.OFF) {
            applyStereoEyeTransform(pv, targetView, stereo)
            return
        }
        val scale = if (encodedZoom) 1.34f else 1.0f
        if (targetView != null && (targetView.scaleX != scale || targetView.scaleY != scale ||
                targetView.translationX != 0f || targetView.translationY != 0f || targetView.clipBounds != null)
        ) {
            targetView.translationX = 0f
            targetView.translationY = 0f
            targetView.clipBounds = null
            targetView.pivotX = targetView.width / 2f
            targetView.pivotY = targetView.height / 2f
            targetView.scaleX = scale
            targetView.scaleY = scale
            targetView.requestLayout()
            targetView.invalidate()
        }
    }

    /**
     * Shows the left (side-by-side) or top (top-bottom) eye only: clip the frame to that eye,
     * scale it to fit the screen at the eye's true aspect, and centre it.
     */
    private fun applyStereoEyeTransform(pv: PlayerView, frame: android.view.View, layout: StereoLayout) {
        val fw = frame.width.toFloat()
        val fh = frame.height.toFloat()
        val pw = pv.width.toFloat()
        val ph = pv.height.toFloat()
        if (fw <= 0f || fh <= 0f || pw <= 0f || ph <= 0f) return
        val eyeAspect = Stereo3d.eyeAspect(layout, fw / fh)
        val (targetW, targetH) = if (pw / ph > eyeAspect) ph * eyeAspect to ph else pw to pw / eyeAspect
        if (layout == StereoLayout.SIDE_BY_SIDE) {
            frame.clipBounds = android.graphics.Rect(0, 0, (fw / 2f).toInt(), fh.toInt())
            frame.pivotX = fw / 4f
            frame.pivotY = fh / 2f
            frame.scaleX = targetW / (fw / 2f)
            frame.scaleY = targetH / fh
            frame.translationX = fw / 4f
            frame.translationY = 0f
        } else {
            frame.clipBounds = android.graphics.Rect(0, 0, fw.toInt(), (fh / 2f).toInt())
            frame.pivotX = fw / 2f
            frame.pivotY = fh / 4f
            frame.scaleX = targetW / fw
            frame.scaleY = targetH / (fh / 2f)
            frame.translationX = 0f
            frame.translationY = fh / 4f
        }
        frame.invalidate()
    }

    private fun applySubtitleCaptionStyle(pv: PlayerView) {
        pv.subtitleView?.setStyle(
            CaptionStyleCompat(
                subtitleTextColor,
                subtitleBackgroundColor,
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK,
                android.graphics.Typeface.DEFAULT
            )
        )
    }

    private fun applySubtitleSize(pv: PlayerView, percent: Int) {
        pv.subtitleView?.apply {
            val scaledSize = DEFAULT_SUBTITLE_BASE_FONT_SIZE_SP * (percent / 100f)
            setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, scaledSize)
            setApplyEmbeddedFontSizes(false)
        }
    }

    private fun applySubtitleOffset(pv: PlayerView, percent: Int) {
        pv.subtitleView?.apply {
            val fraction = (DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION + percent / 100f)
                .coerceIn(0f, 0.5f)
            setBottomPaddingFraction(fraction)
            // Apply explicit bottom padding for stronger offset into letterbox areas
            post {
                val extraPadding = (height * (percent / 400f)).toInt().coerceAtLeast(0)
                setPadding(paddingLeft, paddingTop, paddingRight, extraPadding)
            }
        }
    }

    private fun applyTransformedCues() {
        val cueGroup = lastCueGroup ?: return
        val offset = subtitleVerticalOffsetPercent
        val sizeScale = subtitleSizePercent
        val needsOffset = offset != 0
        val needsSize = sizeScale != 100
        if (!needsOffset && !needsSize) return
        val sv = playerView?.subtitleView ?: return
        val hasBitmapOrPositionedCues = cueGroup.cues.any { cue ->
            cue.line != androidx.media3.common.text.Cue.DIMEN_UNSET ||
                cue.bitmap != null
        }
        if (!hasBitmapOrPositionedCues) return
        val scaleFactor = sizeScale / 100f
        val transformed = cueGroup.cues.map { cue ->
            var builder: androidx.media3.common.text.Cue.Builder? = null
            // Offset: shift line position for positioned cues
            if (needsOffset &&
                cue.line != androidx.media3.common.text.Cue.DIMEN_UNSET &&
                cue.lineType == androidx.media3.common.text.Cue.LINE_TYPE_FRACTION
            ) {
                val newLine = (cue.line - offset / 100f).coerceIn(0f, 1f)
                builder = (builder ?: cue.buildUpon())
                    .setLine(newLine, androidx.media3.common.text.Cue.LINE_TYPE_FRACTION)
            }
            // Size: scale bitmap cues and re-center horizontally
            if (needsSize && cue.bitmap != null) {
                val b = builder ?: cue.buildUpon()
                if (cue.size != androidx.media3.common.text.Cue.DIMEN_UNSET) {
                    val oldSize = cue.size
                    val newSize = oldSize * scaleFactor
                    b.setSize(newSize)
                    // Adjust horizontal position to keep the bitmap centered
                    if (cue.position != androidx.media3.common.text.Cue.DIMEN_UNSET) {
                        val newPosition = when (cue.positionAnchor) {
                            androidx.media3.common.text.Cue.ANCHOR_TYPE_START ->
                                (cue.position + (oldSize - newSize) / 2f).coerceIn(0f, 1f)
                            androidx.media3.common.text.Cue.ANCHOR_TYPE_END ->
                                (cue.position - (oldSize - newSize) / 2f).coerceIn(0f, 1f)
                            else -> cue.position // ANCHOR_TYPE_MIDDLE: already centered
                        }
                        b.setPosition(newPosition)
                    }
                }
                if (cue.bitmapHeight != androidx.media3.common.text.Cue.DIMEN_UNSET) {
                    b.setBitmapHeight(cue.bitmapHeight * scaleFactor)
                }
                builder = b
            }
            builder?.build() ?: cue
        }
        // Use post to apply after PlayerView's internal cue handling
        sv.post { sv.setCues(transformed) }
    }

    /** The player, for the floating window (FloatingPlayer) to borrow its video output. */
    fun floatingSource(): ExoPlayer? = exoPlayer

    /** Puts the video back on the full-screen view after the floating window gave it up. */
    fun reattachVideo() {
        val pv = playerView ?: return
        val player = exoPlayer ?: return
        pv.player = null
        pv.player = player
    }

    override fun release() {
        startupPreparedToken = null
        onStartupSourceSelected = null
        onStartupFailure = null
        onStartupFrame = null
        released = true
        com.hereliesaz.illumera.ui.player.FloatingPlayer.hide(appContext)
        frameRateManager?.restoreOriginalMode()
        assHandler?.release()
        assHandler = null

        sourceSubtitleResolutionJob?.cancel()
        sourceSubtitleResolutionJob = null
        stopOutOfBandSubtitle()
        outOfBandCache.clear()
        scopeJob.cancel()
        stopProgressLoop()
        audioSwitchRecoveryJob = null

        exoPlayer?.let { player ->
            player.removeListener(playerListener)
            player.removeAnalyticsListener(analyticsListener)
            player.release()
        }
        exoPlayer = null
        _playerReady.value = null
        playerView = null
        lastCueGroup = null
        subtitleDelayUs.set(0L)

        listOf(
            if (_okHttpClientLazy.isInitialized()) _okHttpClientLazy.value else null,
            if (_torrentOkHttpClientLazy.isInitialized()) _torrentOkHttpClientLazy.value else null
        ).filterNotNull().forEach { client ->
            Thread {
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdown()
            }.start()
        }

        _audioTracks.value = emptyList()
        _subtitleTracks.value = emptyList()
        externalSubtitleSources = emptyMap()
        externalSubtitleLabelKeys = emptyMap()
        forcedSubtitleTrackId = null
        subtitleFormatHintsByTrackId.clear()
        subtitleFormatHintsByLabelLanguage.clear()
        subtitleFormatHintsByLabel.clear()
        ioAutoRetrySourceId = null
        ioAutoRetryCountForCurrentSource = 0
        pendingErrorFallbackPosition = null
        runtimeCheckRetrySourceId = null
        runtimeCheckRetryCountForCurrentSource = 0
        pendingStartPositionMs = 0L
        pendingHintTrackRefresh = false
        hintTrackRefreshJob?.cancel()
        hintTrackRefreshJob = null
    }

    /**
     * Pre-create ExoPlayer and localhost OkHttpClient so they're ready when
     * the torrent stream URL arrives. Called while pieces are still downloading.
     */
    fun warmup() {
        if (released) return
        isTorrentStream = true
        scope.launch {
            withContext(Dispatchers.IO) { getOrCreateOkHttpClient(isLocalhost = true) }
            ensurePlayer()
        }
    }

    private fun prepareSource(
        source: PlayerSourceOption,
        startPositionMs: Long,
        autoPlay: Boolean,
        resetSourceRetryBudget: Boolean = true
    ) {
        val request = loadRequest ?: return

        if (resetSourceRetryBudget) {
            ioAutoRetrySourceId = source.id
            ioAutoRetryCountForCurrentSource = 0
            hasRetriedCurrentSourceAfter416 = false
        }

        audioSwitchRecoveryJob?.cancel()
        audioSwitchRecoveryJob = null

        _uiState.update {
            it.copy(
                currentSourceId = source.id,
                isBuffering = true,
                hasRenderedFirstFrame = false,
                errorMessage = null
            )
        }

        val token = loadToken

        scope.launch {
            val playerPreWarmed = exoPlayer != null

            // Yield so Compose can render the loading/buffering state before heavy work.
            // Skip when player is pre-warmed (torrent) since there's no heavy work.
            if (!playerPreWarmed) yield()

            // Initialize OkHttpClient off the main thread to avoid blocking UI
            withContext(Dispatchers.IO) { getOrCreateOkHttpClient() }

            // Include ALL external subtitles upfront as sidecar sources.
            // SingleSampleMediaSource is lazy — it won't download until the
            // renderer actually selects the track, so this is cheap.
            // Ensure AssHandler exists before media source creation
            if (playbackSettings.assRendererEnabled) getOrCreateAssHandler()

            // Media3 never sniffs a sidecar: a null MIME becomes text/x-unknown, which no text
            // renderer supports ("Unsupported"). Addon URLs often have no extension (OpenSubtitles
            // serves /file/<id>), so those skip the sidecar and take the out-of-band path, which
            // sniffs the content.
            val sidecarSubtitles = externalSubtitleSources
                .filterValues { inferSubtitleMimeType(it.url) != null }
            loadedExternalSubtitleIds = sidecarSubtitles.keys
            val mediaSource = withContext(Dispatchers.Default) {
                val subtitleConfigs = sidecarSubtitles.map { (_, subtitle) ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                        .setId(externalSubtitleTrackId(subtitle.id))
                        .setLabel(subtitle.label)
                        .setLanguage(subtitle.language)
                        .setRoleFlags(C.ROLE_FLAG_SUBTITLE)
                        .also { builder ->
                            builder.setMimeType(inferSubtitleMimeType(subtitle.url))
                        }
                        .build()
                }
                val mediaItem = MediaItem.Builder()
                    .setUri(source.url)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(request.title)
                            .setDisplayTitle(request.title)
                            .build()
                    )
                    .setSubtitleConfigurations(subtitleConfigs)
                    .build()
                createMediaSource(source.url, mediaItem, source.requestHeaders)
            }

            if (loadToken != token || released) return@launch

            // Create ExoPlayer inside coroutine so UI can render between yields.
            // Skip yield when pre-warmed — player already exists, nothing heavy.
            if (!playerPreWarmed) yield()
            val player = ensurePlayer()
            if (released) return@launch

            // Let Compose process _playerReady and create the PlayerView/surface
            // before prepare() starts. Without this, audio auto-starts with no surface.
            // When pre-warmed, surface is already created — skip the yield.
            if (!playerPreWarmed) yield()

            // If a separate audio URL is provided (YouTube adaptive streams),
            // merge video + audio sources for high-quality playback.
            // For YouTube adaptive streams, use chunked data source for both
            // video and audio to prevent YouTube's download throttling.
            val finalMediaSource = if (!request.separateAudioUrl.isNullOrBlank()) {
                val ytSourceFactory = DefaultMediaSourceFactory(
                    com.hereliesaz.illumera.data.trailer.YoutubeChunkedDataSourceFactory()
                )
                val videoSource = ytSourceFactory.createMediaSource(MediaItem.fromUri(source.url))
                val audioSource = ytSourceFactory.createMediaSource(MediaItem.fromUri(request.separateAudioUrl))
                MergingMediaSource(videoSource, audioSource)
            } else {
                mediaSource
            }

            // Re-check staleness: the yields above are suspension points where a
            // competing prepareSource() call (another source switch, or the
            // auto-retry path) can have already advanced loadToken. Without this,
            // whichever call happens to reach setMediaSource()/prepare() last wins
            // by scheduling luck rather than by request order, and can load the
            // wrong source onto the shared player.
            if (loadToken != token || released) return@launch

            MvcStats.reset()
            player.setMediaSource(finalMediaSource)
            startupPreparedToken = token

            // Defer the seek to STATE_READY instead of seeking before prepare().
            // Seeking before prepare() on large MKV forces Cues parsing before any
            // data can flow. Preparing from position 0 is fast; the seek on READY
            // is near-instant because metadata is already parsed.
            pendingStartPositionMs = startPositionMs.coerceAtLeast(0L)

            player.playWhenReady = autoPlay
            player.prepare()
            updateProgressLoopState()
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val trackSelector = DefaultTrackSelector(appContext).apply {
            setParameters(
                buildUponParameters()
                    .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
                    .setTunnelingEnabled(playbackSettings.tunnelingEnabled)
                    // Start in the preferred language before applyAudioLanguagePolicy overrides,
                    // so the first audible frames aren't ExoPlayer's default-flagged dub.
                    .setPreferredAudioLanguages(
                        *listOf(
                            playbackSettings.preferredAudioLanguage,
                            playbackSettings.preferredAudioLanguageSecondary
                        ).map { it.trim() }.filter { it.isNotEmpty() && it != "#off" }.toTypedArray()
                    )
            )
        }

        val loadControl = if (isTorrentStream) {
            // Torrent: start playback with minimal buffered data (500ms vs default 2500ms).
            // Data arrives piece-by-piece so waiting for 2.5s of buffer wastes time.
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 5_000,
                    /* maxBufferMs = */ 30_000,
                    /* bufferForPlaybackMs = */ 500,
                    /* bufferForPlaybackAfterRebufferMs = */ 1_500
                )
                .build()
        } else {
            DefaultLoadControl.Builder().build()
        }

        val renderersFactory = if (playbackSettings.assRendererEnabled) {
            val handler = getOrCreateAssHandler()
            AssRenderersFactory(appContext, handler)
                .setExtensionRendererMode(playbackSettings.decoderPriority)
                .setMapDV7ToHevc(playbackSettings.mapDV7ToHevc)
                .setMediaCodecSelector(MvcStats.codecSelector)
        } else {
            SubtitleDelayRenderersFactory(appContext, subtitleDelayUs::get)
                .setExtensionRendererMode(playbackSettings.decoderPriority)
                .setMapDV7ToHevc(playbackSettings.mapDV7ToHevc)
                .setMediaCodecSelector(MvcStats.codecSelector)
        }

        val mediaSourceFactory = if (playbackSettings.assRendererEnabled) {
            val handler = getOrCreateAssHandler()
            DefaultMediaSourceFactory(appContext, forDisplay(AssExtractorsFactory(handler)))
        } else {
            DefaultMediaSourceFactory(appContext, forDisplay(sharedExtractorsFactory))
        }

        val player = ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build().apply { volume = playbackVolume }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        player.setAudioAttributes(audioAttributes, true)
        player.setHandleAudioBecomingNoisy(true)
        if (frameRateManager != null) {
            player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        }
        assHandler?.player = player
        player.addListener(playerListener)
        player.addAnalyticsListener(analyticsListener)
        exoPlayer = player
        _playerReady.value = player
        updateProgressLoopState()
        return player
    }

    private fun isTvDevice(): Boolean {
        cachedIsTvDevice?.let { return it }
        val pm = appContext.packageManager

        val result = when {
            (appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
                ?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION -> true
            pm.hasSystemFeature("amazon.hardware.fire_tv") -> true
            !hasSafChooser(pm) -> true
            Build.VERSION.SDK_INT < 30 && (
                (!pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
                    !pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) ||
                pm.hasSystemFeature("android.hardware.hdmi.cec") ||
                Build.MANUFACTURER.equals("zidoo", ignoreCase = true)
            ) -> true
            else -> false
        }
        cachedIsTvDevice = result
        return result
    }

    private fun hasSafChooser(pm: PackageManager): Boolean {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
        }
        return intent.resolveActivity(pm) != null
    }

    /** On a 2D display, Blu-ray 3D (MVC) is played as its base view only; see MvcStripExtractors. */
    private fun forDisplay(factory: androidx.media3.extractor.ExtractorsFactory): androidx.media3.extractor.ExtractorsFactory =
        if (Stereo3d.displaySupports3d(appContext)) factory else MvcStripExtractorsFactory(factory)

    private fun createExtractorsFactory(): DefaultExtractorsFactory {
        return DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
            .setTsExtractorTimestampSearchBytes(1_500 * TsExtractor.TS_PACKET_SIZE)
    }

    private fun createMediaSource(
        sourceUrl: String,
        mediaItem: MediaItem,
        requestHeaders: Map<String, String> = emptyMap()
    ): MediaSource {
        val sourceUri = Uri.parse(sourceUrl)
        val isHttp = sourceUri.scheme?.lowercase(Locale.US)?.startsWith("http") == true

        if (!isHttp) {
            // A local file / content URI is never the torrent loopback stream; don't
            // inherit the previous source's torrent seek/buffer behaviour.
            isTorrentStream = false
            return DefaultMediaSourceFactory(appContext, forDisplay(sharedExtractorsFactory))
                .createMediaSource(mediaItem)
        }

        val userInfo = sourceUri.userInfo
        val isLocalhost = sourceUri.host == "127.0.0.1" || sourceUri.host == "localhost"
        isTorrentStream = isLocalhost

        val streamHeaders = requestHeaders.toMutableMap()
        if (!userInfo.isNullOrEmpty() && userInfo.contains(':')) {
            val authorization = "Basic " + Base64.getEncoder()
                .encodeToString(userInfo.toByteArray(Charsets.UTF_8))
            streamHeaders["Authorization"] = authorization
        }

        val httpFactory = createHttpDataSourceFactory(
            isLocalhost = isLocalhost,
            requestHeaders = streamHeaders
        )
        // "Require VPN" with no VPN up: the stream itself (not HLS/DASH segments, not the
        // torrent loopback) is fetched through debrid when it can be. Resolved on the loader thread.
        val router = if (isLocalhost) null else directLinkRouter
        val okHttpFactory: androidx.media3.datasource.DataSource.Factory = if (router == null) httpFactory
        else androidx.media3.datasource.ResolvingDataSource.Factory(httpFactory) { spec ->
            if (spec.uri.toString() == sourceUrl) spec.withUri(Uri.parse(router.route(sourceUrl))) else spec
        }

        val streamKind = detectAdaptiveStreamKind(
            sourceUri.path,
            mediaItem.localConfiguration?.mimeType
        )
        val isHls = streamKind == AdaptiveStreamKind.HLS
        val isDash = streamKind == AdaptiveStreamKind.DASH

        val subtitleConfigs = mediaItem.localConfiguration
            ?.subtitleConfigurations.orEmpty()
        val mainMediaItem = if (subtitleConfigs.isNotEmpty()) {
            mediaItem.buildUpon().setSubtitleConfigurations(emptyList()).build()
        } else {
            mediaItem
        }

        val mainSource = when {
            isHls -> HlsMediaSource.Factory(okHttpFactory)
                .setAllowChunklessPreparation(true)
                .createMediaSource(mainMediaItem)
            isDash -> DashMediaSource.Factory(okHttpFactory)
                .createMediaSource(mainMediaItem)
            else -> {
                val handler = assHandler
                val factory = if (playbackSettings.assRendererEnabled && handler != null) {
                    DefaultMediaSourceFactory(okHttpFactory, forDisplay(AssExtractorsFactory(handler)))
                } else {
                    DefaultMediaSourceFactory(okHttpFactory, forDisplay(DefaultExtractorsFactory()))
                }
                factory.createMediaSource(mainMediaItem)
            }
        }

        if (subtitleConfigs.isEmpty()) return mainSource

        // Never forward stream cookies/auth headers to unrelated subtitle hosts.
        val subtitleFactory = createHttpDataSourceFactory(isLocalhost = false)
        val subtitleSources = subtitleConfigs.map { config ->
            // A slow or broken subtitle host must never stall or fail the video: one retry,
            // then the track just ends.
            // Deprecated in favour of loading sideloaded subtitles through the main source, which
            // can't treat a broken subtitle host as end-of-track; kept for that reason.
            @Suppress("DEPRECATION")
            SingleSampleMediaSource.Factory(subtitleFactory)
                .setTreatLoadErrorsAsEndOfStream(true)
                .setLoadErrorHandlingPolicy(
                    androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(1)
                )
                .createMediaSource(config, C.TIME_UNSET)
        }
        return MergingMediaSource(mainSource, *subtitleSources.toTypedArray())
    }

    private fun createHttpDataSourceFactory(
        isLocalhost: Boolean,
        requestHeaders: Map<String, String> = emptyMap()
    ): OkHttpDataSource.Factory {
        return OkHttpDataSource.Factory(getOrCreateOkHttpClient(isLocalhost))
            .setUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            )
            .also { factory ->
                if (requestHeaders.isNotEmpty()) {
                    factory.setDefaultRequestProperties(requestHeaders)
                }
            }
    }

    private fun getOrCreateOkHttpClient(isLocalhost: Boolean = false): OkHttpClient {
        return if (isLocalhost) torrentOkHttpClientLazy else okHttpClient
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                updateProgressState()
                delay(500L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun updateProgressLoopState() {
        val player = exoPlayer
        val shouldRun = player?.isPlaying == true
        if (shouldRun) startProgressLoop() else stopProgressLoop()
    }


    private fun updateProgressState() {
        if (!isCurrentPlaybackLoad(startupPreparedToken, loadToken)) return
        val player = exoPlayer ?: return
        val duration = player.duration.takeIf { it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)
        val buffered = player.bufferedPosition.coerceAtLeast(0L)
        val speed = player.playbackParameters.speed

        _uiState.update {
            it.copy(
                durationMs = duration,
                positionMs = position,
                bufferedPositionMs = if (player.isPlaying) buffered else it.bufferedPositionMs,
                isPlaying = player.isPlaying,
                playWhenReady = player.playWhenReady,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                isReady = player.playbackState == Player.STATE_READY,
                playbackSpeed = speed,
                currentSourceId = currentSourceId ?: it.currentSourceId
            )
        }
    }

    private fun attemptAutoRetryFromIoError(error: PlaybackException): Boolean {
        if (!isRecoverableError(error)) return false

        val player = exoPlayer ?: return false
        val sourceId = currentSourceId ?: return false
        if (ioAutoRetrySourceId != sourceId) {
            ioAutoRetrySourceId = sourceId
            ioAutoRetryCountForCurrentSource = 0
        }

        val isAudioError = isAudioTrackError(error)
        val maxRetries = if (isAudioError) MAX_AUDIO_AUTO_RETRIES_PER_SOURCE else MAX_IO_AUTO_RETRIES_PER_SOURCE
        if (ioAutoRetryCountForCurrentSource >= maxRetries) {
            return false
        }

        val logicalSource = _sourceOptions.value.firstOrNull { option -> option.id == sourceId } ?: return false
        val source = resolvedTorrentUrls[sourceId]?.let { logicalSource.copy(url = it) } ?: logicalSource
        val resumePosition = pendingStartPositionMs.takeIf { it > 0L }
            ?: player.currentPosition.coerceAtLeast(0L)
        val shouldAutoPlay = player.playWhenReady

        ioAutoRetryCountForCurrentSource += 1
        val tokenAtRetry = loadToken
        val retryDelay = if (isAudioError) AUDIO_AUTO_RETRY_DELAY_MS else IO_AUTO_RETRY_DELAY_MS
        _uiState.update {
            it.copy(
                errorMessage = "Reconnecting...",
                isBuffering = true
            )
        }

        scope.launch {
            delay(retryDelay)
            if (released || loadToken != tokenAtRetry) return@launch
            prepareSource(
                source = source,
                startPositionMs = resumePosition,
                autoPlay = shouldAutoPlay,
                resetSourceRetryBudget = false
            )
        }
        return true
    }

    override fun retryPlayback() {
        if (released) return
        val player = exoPlayer ?: return
        val sourceId = currentSourceId ?: return
        val logicalSource = _sourceOptions.value.firstOrNull { it.id == sourceId } ?: return

        loadToken++
        val retryToken = loadToken
        ioAutoRetryCountForCurrentSource = 0
        hasRetriedCurrentSourceAfter416 = false

        val resumePosition = pendingStartPositionMs.takeIf { it > 0L }
            ?: player.currentPosition.coerceAtLeast(0L)
        val shouldAutoPlay = player.playWhenReady

        _uiState.update {
            it.copy(errorMessage = null, isBuffering = true)
        }

        if (logicalSource.url.startsWith("magnet:", ignoreCase = true)) {
            val handler = onMagnetSourceSelected
            if (handler != null) {
                handler(
                    logicalSource.url,
                    logicalSource.fileIdx,
                    logicalSource.fileName,
                    { localUrl ->
                        if (released || loadToken != retryToken || currentSourceId != sourceId) return@handler
                        resolvedTorrentUrls[sourceId] = localUrl
                        prepareSource(
                            source = logicalSource.copy(url = localUrl),
                            startPositionMs = resumePosition,
                            autoPlay = shouldAutoPlay,
                            resetSourceRetryBudget = true
                        )
                    },
                    { message ->
                        if (released || loadToken != retryToken || currentSourceId != sourceId) return@handler
                        _uiState.update {
                            it.copy(
                                errorMessage = message.ifBlank { "Unable to reopen torrent source" },
                                isBuffering = false
                            )
                        }
                    }
                )
                return
            }
        }

        val preparedSource = resolvedTorrentUrls[sourceId]?.let { logicalSource.copy(url = it) } ?: logicalSource
        prepareSource(
            source = preparedSource,
            startPositionMs = resumePosition,
            autoPlay = shouldAutoPlay,
            resetSourceRetryBudget = true
        )
    }

    /**
     * Any error once playback or loading has reached the final [END_OF_STREAM_WINDOW_MS] of
     * the file. The episode has been watched: it ends here, and never retries or switches to
     * another source, which only replayed it.
     */
    private fun isSourceErrorAtEnd(@Suppress("UNUSED_PARAMETER") error: PlaybackException): Boolean {
        val player = exoPlayer ?: return false
        val duration = player.duration.takeIf { it > 0 } ?: _uiState.value.durationMs
        val position = player.currentPosition.takeIf { it > 0 } ?: _uiState.value.positionMs
        val buffered = player.bufferedPosition.takeIf { it > 0 } ?: _uiState.value.bufferedPositionMs
        return isWithinEndWindow(maxOf(position, buffered), duration)
    }

    private fun isParsingErrorNearEnd(error: PlaybackException): Boolean {
        val codeName = error.errorCodeName.uppercase(Locale.US)
        if (!codeName.contains("PARSING")) return false
        val player = exoPlayer ?: return false
        val duration = player.duration.takeIf { it > 0 } ?: _uiState.value.durationMs
        val position = player.currentPosition.takeIf { it > 0 } ?: _uiState.value.positionMs
        if (duration <= 0) return false
        val ratio = position.toDouble() / duration.toDouble()
        return ratio >= 0.80
    }

    private fun tryNextSourceOnBadHttpStatus(error: PlaybackException): Boolean {
        val httpCause = findHttpResponseError(error) ?: return false
        if (!isPlaybackSourceHttpFailure(httpCause)) return false
        if (!shouldAdvanceSourceForHttpStatus(httpCause.responseCode, hasRetriedCurrentSourceAfter416)) return false
        if (
            _sourceListDisabled.value ||
            loadRequest?.sourceAutoFallbackEnabled != true
        ) return false

        val sources = _sourceOptions.value
        if (sources.size <= 1) return false

        val currentIdx = sources.indexOfFirst { it.id == currentSourceId }
        if (currentIdx < 0) return false

        val excluded = _excludedSourceIds.value
        val nextSource = sources
            .drop(currentIdx + 1)
            .firstOrNull { it.id !in excluded }
            ?: return false

        val resumePosition = pendingStartPositionMs.takeIf { it > 0L }
            ?: exoPlayer?.currentPosition?.coerceAtLeast(0L)
            ?: _uiState.value.positionMs.coerceAtLeast(0L)
        pendingErrorFallbackPosition = nextSource.id to resumePosition
        reportStartupFailure()
        selectSource(nextSource.id)
        return true
    }

    private fun tryNextSourceAfterIoFailure(error: PlaybackException): Boolean {
        val codeName = error.errorCodeName.uppercase(Locale.US)
        // Network/source I/O only: audio-track and decoder errors are not the source's fault.
        if (!codeName.startsWith("ERROR_CODE_IO_") || !isRecoverableError(error)) return false
        if (
            _sourceListDisabled.value ||
            loadRequest?.sourceAutoFallbackEnabled != true
        ) return false
        val sources = _sourceOptions.value
        if (sources.size <= 1) return false
        val currentIdx = sources.indexOfFirst { it.id == currentSourceId }
        if (currentIdx < 0) return false
        val excluded = _excludedSourceIds.value
        val nextSource = sources.drop(currentIdx + 1).firstOrNull { it.id !in excluded } ?: return false
        val resumePosition = pendingStartPositionMs.takeIf { it > 0L }
            ?: exoPlayer?.currentPosition?.coerceAtLeast(0L)
            ?: _uiState.value.positionMs.coerceAtLeast(0L)
        pendingErrorFallbackPosition = nextSource.id to resumePosition
        reportStartupFailure()
        selectSource(nextSource.id)
        return true
    }

    /**
     * The source's address leads to a web page, not a video. Fetches the page and plays the video
     * it carries (see [onResolveWebPage]); if there is none, falls back to the next source or the
     * error screen as before. Tried once per source and address, so a page that yields a bad
     * address can't loop.
     */
    private fun tryResolveWebPage(error: PlaybackException): Boolean {
        if (!error.errorCodeName.equals(UNREADABLE_SOURCE_CODE, ignoreCase = true)) return false
        val resolver = onResolveWebPage ?: return false
        val source = _sourceOptions.value.firstOrNull { it.id == currentSourceId } ?: return false
        if (!source.url.startsWith("http", ignoreCase = true)) return false
        if (!webPagesTried.add("${source.id}|${source.url}")) return false
        val token = loadToken
        _uiState.update { it.copy(isBuffering = true, errorMessage = null) }
        scope.launch {
            val resolved = try {
                resolver(source)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (released || loadToken != token || currentSourceId != source.id) return@launch
            if (resolved != null && resolved.url != source.url) {
                val updated = source.copy(url = resolved.url, requestHeaders = source.requestHeaders + resolved.headers)
                // Retry and later switches play the video, not the page.
                _sourceOptions.update { list -> list.map { if (it.id == source.id) updated else it } }
                switchToSource(source.id, updated)
            } else if (!tryNextSourceOnParsingError(error)) {
                _uiState.update { it.copy(errorMessage = playbackErrorMessage(error), isBuffering = false) }
            }
        }
        return true
    }

    private fun tryNextSourceOnParsingError(error: PlaybackException): Boolean {
        val codeName = error.errorCodeName.uppercase(Locale.US)
        if (
            !codeName.contains("PARSING") ||
            _sourceListDisabled.value ||
            loadRequest?.sourceAutoFallbackEnabled != true
        ) return false
        val sources = _sourceOptions.value
        if (sources.size <= 1) return false
        val currentIdx = sources.indexOfFirst { it.id == currentSourceId }
        if (currentIdx < 0) return false
        val excluded = _excludedSourceIds.value
        val nextSource = sources.drop(currentIdx + 1).firstOrNull { it.id !in excluded } ?: return false
        reportStartupFailure()
        selectSource(nextSource.id)
        return true
    }

    private fun isAudioTrackError(error: PlaybackException): Boolean {
        val codeName = error.errorCodeName.uppercase(Locale.US)
        return codeName == "ERROR_CODE_AUDIO_TRACK_INIT_FAILED" ||
            codeName == "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED"
    }

    private fun isRecoverableError(error: PlaybackException): Boolean {
        val codeName = error.errorCodeName.uppercase(Locale.US)

        if (codeName == "ERROR_CODE_AUDIO_TRACK_INIT_FAILED" ||
            codeName == "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED"
        ) {
            return true
        }
        // The system took the hardware decoder for another app or overlay. Nothing is wrong
        // with the source; re-preparing at the same position gets a decoder back.
        if (codeName == "ERROR_CODE_DECODING_RESOURCES_RECLAIMED") return true

        if (!codeName.startsWith("ERROR_CODE_IO_")) return false
        if (codeName == "ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED") return false
        if (codeName == "ERROR_CODE_IO_NO_PERMISSION") return false
        if (codeName == "ERROR_CODE_IO_FILE_NOT_FOUND") return false
        return true
    }

    private fun retryAfterFailedRuntimeCheck(error: PlaybackException): Boolean {
        if (!isFailedRuntimeCheckCode(error.errorCodeName)) return false

        val sourceId = currentSourceId ?: return false
        if (runtimeCheckRetrySourceId != sourceId) {
            runtimeCheckRetrySourceId = sourceId
            runtimeCheckRetryCountForCurrentSource = 0
        }
        if (runtimeCheckRetryCountForCurrentSource >= MAX_RUNTIME_CHECK_RETRIES_PER_SOURCE) return false

        val logicalSource = _sourceOptions.value.firstOrNull { it.id == sourceId } ?: return false
        val source = resolvedTorrentUrls[sourceId]?.let { logicalSource.copy(url = it) } ?: logicalSource
        val player = exoPlayer
        val resumePosition = pendingStartPositionMs.takeIf { it > 0L }
            ?: player?.currentPosition?.coerceAtLeast(0L)
            ?: _uiState.value.positionMs.coerceAtLeast(0L)
        val shouldAutoPlay = player?.playWhenReady ?: _uiState.value.playWhenReady

        runtimeCheckRetryCountForCurrentSource += 1
        loadToken++
        val recoveryToken = loadToken
        _uiState.update {
            it.copy(
                errorMessage = "Recovering player...",
                isBuffering = true
            )
        }

        // Media3 reports FAILED_RUNTIME_CHECK for an invalid player/API state. Rebuild the
        // player once, after the error callback unwinds, instead of driving the failed
        // instance through another state transition.
        scope.launch {
            yield()
            if (released || loadToken != recoveryToken) return@launch

            val failedPlayer = exoPlayer
            if (failedPlayer != null) {
                failedPlayer.removeListener(playerListener)
                failedPlayer.removeAnalyticsListener(analyticsListener)
                playerView?.player = null
                failedPlayer.release()
                if (exoPlayer === failedPlayer) {
                    exoPlayer = null
                    _playerReady.value = null
                }
            }

            if (released || loadToken != recoveryToken) return@launch
            prepareSource(
                source = source,
                startPositionMs = resumePosition,
                autoPlay = shouldAutoPlay,
                resetSourceRetryBudget = false
            )
        }
        return true
    }

    private fun retryFromStartAfter416(error: PlaybackException): Boolean {
        if (hasRetriedCurrentSourceAfter416) return false
        val httpCause = findHttpResponseError(error) ?: return false
        if (httpCause.responseCode != 416 || !isPlaybackSourceHttpFailure(httpCause)) return false

        val sourceId = currentSourceId ?: return false
        val logicalSource = _sourceOptions.value.firstOrNull { it.id == sourceId } ?: return false
        val source = resolvedTorrentUrls[sourceId]?.let { logicalSource.copy(url = it) } ?: logicalSource
        val shouldAutoPlay = exoPlayer?.playWhenReady ?: true

        hasRetriedCurrentSourceAfter416 = true
        pendingStartPositionMs = 0L
        _uiState.update { it.copy(errorMessage = null, isBuffering = true) }

        prepareSource(
            source = source,
            startPositionMs = 0L,
            autoPlay = shouldAutoPlay,
            resetSourceRetryBudget = false
        )
        return true
    }

    private fun findHttpResponseError(error: Throwable): HttpDataSource.InvalidResponseCodeException? {
        var current: Throwable? = error
        while (current != null) {
            if (current is HttpDataSource.InvalidResponseCodeException) return current
            current = current.cause
        }
        return null
    }

    private fun isPlaybackSourceHttpFailure(
        error: HttpDataSource.InvalidResponseCodeException
    ): Boolean {
        val failedUrl = error.dataSpec.uri.toString()
        val separateAudioUrl = loadRequest?.separateAudioUrl
        if (!separateAudioUrl.isNullOrBlank() && failedUrl == separateAudioUrl) return false
        if (externalSubtitleSources.values.any { it.url == failedUrl }) return false
        return true
    }

    private fun playbackErrorMessage(error: PlaybackException): String {
        val status = findHttpResponseError(error)?.responseCode
        val code = error.errorCodeName.ifBlank { error.message ?: "Playback error" }
        val runtimeDetail = if (isFailedRuntimeCheckCode(code)) {
            error.cause?.message?.takeIf { it.isNotBlank() } ?: error.message?.takeIf { it.isNotBlank() }
        } else null
        return playbackErrorText(code, status, runtimeDetail)
    }

    private fun scheduleAudioSwitchRecovery(player: ExoPlayer) {
        audioSwitchRecoveryJob?.cancel()
        val tokenAtSwitch = loadToken
        audioSwitchRecoveryJob = scope.launch {
            delay(AUDIO_SWITCH_RECOVERY_DELAY_MS)
            if (released || loadToken != tokenAtSwitch) return@launch
            val livePlayer = exoPlayer ?: return@launch
            if (livePlayer !== player) return@launch
            if (!livePlayer.playWhenReady) return@launch

            val stalledAfterSwitch = livePlayer.playbackState == Player.STATE_BUFFERING
            if (!stalledAfterSwitch) return@launch

            val position = livePlayer.currentPosition.coerceAtLeast(0L)
            val duration = livePlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
            val target = if (position > AUDIO_SWITCH_RECOVERY_SEEK_BACK_MS) {
                position - AUDIO_SWITCH_RECOVERY_SEEK_BACK_MS
            } else {
                (position + AUDIO_SWITCH_RECOVERY_SEEK_BACK_MS).coerceAtMost(duration)
            }

            livePlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            livePlayer.seekTo(target)
        }
    }

    private fun refreshTrackOptions(tracks: Tracks) {
        audioTrackLocators.clear()
        subtitleTrackLocators.clear()

        val audioOptions = mutableListOf<PlayerTrackOption>()
        var selectedAudioId: String? = null
        val subtitleOptionsRaw = mutableListOf<PlayerTrackOption>()
        var selectedSubtitleId: String? = null
        val claimedExternalSubtitleIds = mutableSetOf<String>()

        tracks.groups.forEachIndexed { groupIndex, group ->
            val trackType = group.type
            val mediaTrackGroup = group.mediaTrackGroup
            for (trackIndex in 0 until mediaTrackGroup.length) {
                val format = mediaTrackGroup.getFormat(trackIndex)
                val isSupported = group.isTrackSupported(trackIndex)
                when (trackType) {
                    C.TRACK_TYPE_AUDIO -> {
                        if (!isSupported) continue
                        val id = stableTrackId("a", groupIndex, trackIndex, format.id)
                        val selected = group.isTrackSelected(trackIndex)
                        audioTrackLocators[id] = TrackLocator(mediaTrackGroup, trackIndex)
                        if (selected) selectedAudioId = id
                        audioOptions += PlayerTrackOption(
                            id = id,
                            label = buildAudioTrackLabel(format, audioOptions.size + 1),
                            language = format.language,
                            selected = selected,
                            audioFormat = inferAudioFormatTag(format)
                        )
                    }

                    C.TRACK_TYPE_TEXT -> {
                        val rawId = stableTrackId("s", groupIndex, trackIndex, format.id)
                        val matchedExternalId = if (rawId in externalSubtitleSources.keys) {
                            rawId
                        } else {
                            matchExternalSubtitleId(
                                format = format,
                                claimedExternalIds = claimedExternalSubtitleIds
                            )
                        }
                        val id = matchedExternalId ?: rawId
                        val selected = group.isTrackSelected(trackIndex)
                        val externalSubtitle = externalSubtitleSources[id]
                        if (externalSubtitle != null) {
                            claimedExternalSubtitleIds += id
                        }
                        subtitleTrackLocators[id] = TrackLocator(mediaTrackGroup, trackIndex)
                        if (selected) selectedSubtitleId = id
                        subtitleOptionsRaw += PlayerTrackOption(
                            id = id,
                            label = externalSubtitle?.label?.takeIf { it.isNotBlank() } ?: buildSubtitleTrackLabel(
                                format = format,
                                fallbackIndex = subtitleOptionsRaw.size + 1
                            ),
                            language = externalSubtitle?.language ?: format.language,
                            selected = selected,
                            supported = isSupported,
                            isExternal = externalSubtitle != null,
                            roleFlags = format.roleFlags or (externalSubtitle?.let(::inferExternalSubtitleRoleFlags)
                                ?: 0),
                            selectionFlags = format.selectionFlags or (externalSubtitle
                                ?.let(::inferExternalSubtitleSelectionFlags) ?: 0),
                            subtitleFormat = resolveSubtitleFormatTag(
                                optionId = id,
                                format = format,
                                externalUrl = externalSubtitle?.url
                            )
                        )
                    }
                }
            }
        }

        val mergedSubtitleOptions = subtitleOptionsRaw.toMutableList()
        externalSubtitleSources.forEach { (stableId, subtitleSource) ->
            if (mergedSubtitleOptions.none { option -> option.id == stableId }) {
                mergedSubtitleOptions += PlayerTrackOption(
                    id = stableId,
                    label = buildExternalSubtitleLabel(subtitleSource, mergedSubtitleOptions.size + 1),
                    language = subtitleSource.language,
                    supported = true,
                    isExternal = true,
                    roleFlags = inferExternalSubtitleRoleFlags(subtitleSource),
                    selectionFlags = inferExternalSubtitleSelectionFlags(subtitleSource),
                    subtitleFormat = inferSubtitleFormatTagFromUrl(subtitleSource.url)
                )
            }
        }

        val optionById = mergedSubtitleOptions.associateBy { option -> option.id }
        val availableSubtitleIds = optionById.keys
        val selectableSubtitleIds = optionById
            .asSequence()
            .filter { (_, option) -> option.supported }
            .map { (id, _) -> id }
            .toSet()
        val previousSelectedSubtitleId = _uiState.value.selectedSubtitleTrackId
        val resolvedSelectedSubtitleId = when {
            previousSelectedSubtitleId == SUBTITLE_OFF_TRACK_ID -> SUBTITLE_OFF_TRACK_ID
            selectedSubtitleId != null && selectedSubtitleId in selectableSubtitleIds -> selectedSubtitleId
            previousSelectedSubtitleId != null && previousSelectedSubtitleId in selectableSubtitleIds -> {
                previousSelectedSubtitleId
            }
            forcedSubtitleTrackId != null && forcedSubtitleTrackId in selectableSubtitleIds -> {
                forcedSubtitleTrackId
            }
            else -> SUBTITLE_OFF_TRACK_ID
        }

        _audioTracks.value = audioOptions
        _subtitleTracks.value = buildList {
            add(
                PlayerTrackOption(
                    id = SUBTITLE_OFF_TRACK_ID,
                    label = "None",
                    selected = resolvedSelectedSubtitleId == SUBTITLE_OFF_TRACK_ID
                )
            )
            mergedSubtitleOptions.forEach { option ->
                add(option.copy(selected = option.id == resolvedSelectedSubtitleId))
            }
        }

        _uiState.update {
            it.copy(
                selectedAudioTrackId = selectedAudioId ?: it.selectedAudioTrackId,
                selectedSubtitleTrackId = resolvedSelectedSubtitleId
            )
        }
    }

    private fun matchExternalSubtitleId(
        format: Format,
        claimedExternalIds: Set<String>
    ): String? {
        val formatLabelKey = normalizedSubtitleLabelKey(format.label) ?: return null
        val formatLanguageKey = normalizedSubtitleLanguageKey(format.language)

        val exactMatches = externalSubtitleSources
            .asSequence()
            .filter { (id, _) ->
                id !in claimedExternalIds &&
                    externalSubtitleLabelKeys[id] == formatLabelKey
            }
            .toList()

        val candidateMatches = if (exactMatches.isNotEmpty()) {
            exactMatches
        } else {
            // Fallback for addons that mutate labels between source declaration and loaded text track.
            externalSubtitleSources
                .asSequence()
                .filter { (id, _) ->
                    if (id in claimedExternalIds) return@filter false
                    val sourceLabelKey = externalSubtitleLabelKeys[id] ?: return@filter false
                    sourceLabelKey.contains(formatLabelKey) || formatLabelKey.contains(sourceLabelKey)
                }
                .toList()
        }

        if (candidateMatches.isEmpty()) return null

        return candidateMatches
            .firstOrNull { (_, source) ->
                val sourceLanguageKey = normalizedSubtitleLanguageKey(source.language)
                sourceLanguageKey == null ||
                    formatLanguageKey == null ||
                    subtitleLanguagesRoughlyMatch(sourceLanguageKey, formatLanguageKey)
            }
            ?.key
            ?: candidateMatches.first().key
    }

    private fun applyPendingTrackSelections() {
        applyAudioLanguagePolicy()

        // Subtitles stay off until the user turns them on (a remembered non-"None" pick).
        // Once on, a forced language is used whenever the source has it; a source without
        // it starts with subtitles off. The missing check waits for the track list (audio
        // present) so a not-yet-parsed source isn't mistaken for one without the language.
        val subtitleId = pendingSubtitleTrackId
        val userTurnedSubtitlesOn = !subtitleId.isNullOrBlank() && subtitleId != SUBTITLE_OFF_TRACK_ID
        if (!hasAppliedSubtitleLanguagePref) {
            if (!userTurnedSubtitlesOn) {
                // A forced language, or the profile's default when nothing was remembered, turns
                // subtitles on as soon as a track in it is known. Otherwise they stay off.
                val languages = subtitleLanguagePolicy(subtitleId)
                val options = _subtitleTracks.value.filter { it.id != SUBTITLE_OFF_TRACK_ID }
                val match = languages.firstNotNullOfOrNull { findSubtitleTrackByLanguage(options, it) }
                if (match != null) {
                    selectSubtitleTrack(match.id)
                    hasAppliedSubtitleLanguagePref = true
                    return
                }
                selectSubtitleTrack(SUBTITLE_OFF_TRACK_ID)
                // Off for now: a track in that language arriving late is applied by addExternalSubtitles.
                if (languages.isNotEmpty()) wantsSubtitles = true
                hasAppliedSubtitleLanguagePref = true
                return
            }
            val forcedSubtitleLanguages = forcedSubtitleLanguages()
            if (forcedSubtitleLanguages.isNotEmpty()) {
                val subtitleOptions = _subtitleTracks.value.filter { it.id != SUBTITLE_OFF_TRACK_ID }
                val forcedSubtitleId = resolveForcedTrack(
                    subtitleOptions, forcedSubtitleLanguages, subtitleId
                ) { tracks, language -> findSubtitleTrackByLanguage(tracks, language) }
                val forcedSubtitleMissing = _audioTracks.value.isNotEmpty() &&
                    forcedSubtitleLanguages.none { findSubtitleTrackByLanguage(subtitleOptions, it) != null }
                if (forcedSubtitleId != null) {
                    selectSubtitleTrack(forcedSubtitleId)
                    hasAppliedSubtitleLanguagePref = true
                    return
                }
                if (forcedSubtitleMissing) {
                    selectSubtitleTrack(SUBTITLE_OFF_TRACK_ID)
                    // Off only for this source: the user still wants subtitles next time, and
                    // a forced-language track that arrives late (addExternalSubtitles) is applied.
                    wantsSubtitles = true
                    _uiState.update { it.copy(subtitleChoiceToRemember = subtitleId) }
                    hasAppliedSubtitleLanguagePref = true
                    return
                }
            }
        }
        if (userTurnedSubtitlesOn) selectSubtitleTrack(subtitleId)
    }

    /**
     * Picks the audio track. Tracks often arrive over several onTracksChanged calls, so a
     * choice is only final (hasAppliedAudioLanguagePref) once it is the best possible: a
     * forced or primary-language track, or the remembered track. A secondary-language or
     * English fallback is applied but stays open to upgrade when a better track shows up;
     * before, it settled at once and blocked the forced/primary track arriving later.
     */
    private fun applyAudioLanguagePolicy() {
        if (userPickedAudioTrack || hasAppliedAudioLanguagePref) return
        val tracks = _audioTracks.value
        if (tracks.isEmpty()) return
        fun use(id: String, final: Boolean) {
            if (_uiState.value.selectedAudioTrackId != id) applyAudioTrack(id)
            if (final) {
                hasAppliedAudioLanguagePref = true
                pendingAudioTrackId = null
            }
        }
        // A forced language wins over a remembered track in another language: a source
        // chosen because it carries that language must actually play it.
        val remembered = pendingAudioTrackId?.takeIf { id -> tracks.any { it.id == id } }
        resolveForcedTrack(tracks, forcedAudioLanguages(), remembered) { t, language ->
            findTrackByLanguage(t, language)
        }?.let { return use(it, final = true) }
        val primary = playbackSettings.preferredAudioLanguage.trim()
        val primaryMatch = primary.takeIf { it.isNotEmpty() && it != "#off" }
            ?.let { findTrackByLanguage(tracks, it) }
        // Remembered ids are positional ("audio:g1:t0") and can point at a different language
        // in a different file. Trust one only when it is in a preferred language or no
        // primary-language track is on offer; settle only when it is in a preferred language,
        // so a primary track parsed later can still replace it.
        if (remembered != null) {
            val rememberedTrack = tracks.first { it.id == remembered }
            val preferred = listOf(primary, playbackSettings.preferredAudioLanguageSecondary.trim())
                .filter { it.isNotEmpty() && it != "#off" }
            val inPreferred = preferred.any {
                normalizeLanguageToIso2(rememberedTrack.language) == normalizeLanguageToIso2(it) ||
                    languagePrimarySubtagsMatch(rememberedTrack.language, it)
            }
            if (inPreferred || preferred.isEmpty()) return use(remembered, final = true)
            if (primaryMatch == null) return use(remembered, final = false)
        }
        primaryMatch?.let { return use(it.id, final = true) }
        resolvePreferredAudioTrack()?.let { use(it, final = false) }
    }

    /** Subtitle languages to start in: the forced ones, else the profile's default when no pick is remembered. */
    private fun subtitleLanguagePolicy(rememberedId: String?): List<String> {
        forcedSubtitleLanguages().takeIf { it.isNotEmpty() }?.let { return it }
        if (!rememberedId.isNullOrBlank()) return emptyList()
        return listOf(
            playbackSettings.preferredSubtitleLanguage,
            playbackSettings.preferredSubtitleLanguageSecondary
        ).map { it.trim() }.filter { it.isNotEmpty() && it != "#off" }.distinct()
    }

    private fun forcedAudioLanguages(): List<String> = forcedLanguages(
        playbackSettings.sourceAudioLanguageRequirement,
        playbackSettings.preferredAudioLanguage,
        playbackSettings.preferredAudioLanguageSecondary
    )

    private fun forcedSubtitleLanguages(): List<String> = forcedLanguages(
        playbackSettings.sourceSubtitleLanguageRequirement,
        playbackSettings.preferredSubtitleLanguage,
        playbackSettings.preferredSubtitleLanguageSecondary
    )

    private fun forcedLanguages(mode: String, primary: String, secondary: String): List<String> =
        when (mode) {
            "primary" -> listOf(primary)
            "primary_or_secondary" -> listOf(primary, secondary)
            else -> emptyList()
        }.map { it.trim() }.filter { it.isNotEmpty() && it != "#off" }.distinct()

    /**
     * The track to select for a forced language, or null when nothing is forced, the
     * source has no such track (a non-matching fallback source), or the remembered track
     * is already in a forced language.
     */
    private fun resolveForcedTrack(
        tracks: List<PlayerTrackOption>,
        languages: List<String>,
        rememberedId: String?,
        find: (List<PlayerTrackOption>, String) -> PlayerTrackOption?
    ): String? {
        if (languages.isEmpty() || tracks.isEmpty()) return null
        val forcedKeys = languages.map { normalizeLanguageToIso2(it) }.toSet()
        val remembered = rememberedId?.let { id -> tracks.firstOrNull { it.id == id } }
        if (remembered != null && (
                normalizeLanguageToIso2(remembered.language) in forcedKeys ||
                    languages.any { languagePrimarySubtagsMatch(remembered.language, it) }
                )
        ) return null
        return languages.firstNotNullOfOrNull { find(tracks, it) }?.id
    }

    private fun resolvePreferredAudioTrack(): String? {
        val primary = playbackSettings.preferredAudioLanguage.trim()
        val secondary = playbackSettings.preferredAudioLanguageSecondary.trim()

        val options = _audioTracks.value
        if (options.isEmpty()) return null

        if (primary.isNotEmpty()) {
            val match = findTrackByLanguage(options, primary)
            if (match != null) return match.id
        }
        if (secondary.isNotEmpty()) {
            val match = findTrackByLanguage(options, secondary)
            if (match != null) return match.id
        }
        // No language configured, or none of the configured ones is on offer: still choose
        // English over whatever ExoPlayer's own heuristic would land on, when a track is
        // tagged as English or its label says so. Leaves other sources untouched.
        findTrackByLanguage(options, "en")?.let { return it.id }
        return null
    }

    private fun findTrackByLanguage(
        tracks: List<PlayerTrackOption>,
        preferredLanguage: String
    ): PlayerTrackOption? {
        val prefKey = normalizeLanguageToIso2(preferredLanguage)
        if (prefKey == "und") return null
        return tracks.firstOrNull { track ->
            normalizeLanguageToIso2(track.language) == prefKey
        } ?: tracks.firstOrNull { track ->
            languagePrimarySubtagsMatch(track.language, prefKey)
        } ?: tracks.firstOrNull { track ->
            // Language tag missing or "und" but the label names it ("English").
            normalizeLanguageToIso2(track.language) == "und" &&
                trackLabelMatchesLanguage(track.label, prefKey)
        }
    }

    private fun findSubtitleTrackByLanguage(
        tracks: List<PlayerTrackOption>,
        preferredLanguage: String
    ): PlayerTrackOption? {
        val prefKey = normalizeLanguageToIso2(preferredLanguage)
        if (prefKey == "und") return null
        // Prefer non-forced, non-SDH tracks
        val normalMatch = tracks.firstOrNull { track ->
            normalizeLanguageToIso2(track.language) == prefKey &&
                (track.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) == 0 &&
                (track.selectionFlags and C.SELECTION_FLAG_FORCED) == 0
        }
        if (normalMatch != null) return normalMatch
        tracks.firstOrNull { track ->
            normalizeLanguageToIso2(track.language) == prefKey
        }?.let { return it }
        // Primary-subtag fallback ("pt-br" track for a "pt" preference), same order.
        return tracks.firstOrNull { track ->
            languagePrimarySubtagsMatch(track.language, prefKey) &&
                (track.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) == 0 &&
                (track.selectionFlags and C.SELECTION_FLAG_FORCED) == 0
        } ?: tracks.firstOrNull { track ->
            languagePrimarySubtagsMatch(track.language, prefKey)
        } ?: tracks.firstOrNull { track ->
            // Language tag missing or "und" but the label names it ("English").
            normalizeLanguageToIso2(track.language) == "und" &&
                (track.selectionFlags and C.SELECTION_FLAG_FORCED) == 0 &&
                trackLabelMatchesLanguage(track.label, prefKey)
        }
    }

    private fun scheduleHintTrackRefresh() {
        hintTrackRefreshJob?.cancel()
        hintTrackRefreshJob = scope.launch {
            delay(120L)
            val livePlayer = exoPlayer ?: return@launch
            if (released) return@launch
            refreshTrackOptions(livePlayer.currentTracks)
        }
    }

    private fun stableTrackId(
        prefix: String,
        groupIndex: Int,
        trackIndex: Int,
        explicitId: String?
    ): String {
        val cleanExplicit = explicitId?.trim()?.takeIf { it.isNotEmpty() }
        return if (cleanExplicit != null) {
            if (cleanExplicit.startsWith("$prefix:")) cleanExplicit else "$prefix:$cleanExplicit"
        } else {
            "$prefix:g$groupIndex:t$trackIndex"
        }
    }

    private fun buildAudioTrackLabel(format: Format, fallbackIndex: Int): String {
        val label = format.label?.trim()?.takeIf { it.isNotEmpty() }
        if (label != null) return label

        val language = format.language?.trim()?.takeIf { it.isNotEmpty() }
        if (language != null) {
            val displayLanguage = Locale.forLanguageTag(language).displayLanguage
            if (displayLanguage.isNotBlank()) return displayLanguage
            return language.uppercase(Locale.US)
        }

        return "Audio $fallbackIndex"
    }

    private fun inferAudioFormatTag(format: Format): String? {
        val sampleMime = format.sampleMimeType?.lowercase(Locale.US)
        val codecs = format.codecs?.lowercase(Locale.US)
        val label = format.label?.lowercase(Locale.US)
        val channelCount = format.channelCount

        // Determine base codec name
        val codecTag = when {
            // Dolby Digital Plus / E-AC-3 (check before AC-3)
            sampleMime == MimeTypes.AUDIO_E_AC3 ||
                sampleMime == MimeTypes.AUDIO_E_AC3_JOC ||
                codecs?.contains("ec-3") == true ||
                codecs?.contains("eac3") == true ||
                codecs?.contains("ec3") == true ||
                label?.contains("e-ac-3") == true ||
                label?.contains("eac3") == true ||
                label?.contains("dolby digital plus") == true -> "EAC3"

            // Dolby AC-3
            sampleMime == MimeTypes.AUDIO_AC3 ||
                codecs?.contains("ac-3") == true ||
                codecs?.contains("ac3") == true ||
                label?.contains("ac-3") == true ||
                label?.contains("dolby digital") == true -> "AC3"

            // Dolby AC-4
            sampleMime == MimeTypes.AUDIO_AC4 ||
                codecs?.contains("ac-4") == true ||
                codecs?.contains("ac4") == true -> "AC4"

            // Dolby TrueHD / Atmos
            sampleMime == "audio/true-hd" ||
                sampleMime == "audio/truehd" ||
                sampleMime == MimeTypes.AUDIO_TRUEHD ||
                codecs?.contains("truehd") == true ||
                codecs?.contains("mlp") == true ||
                label?.contains("truehd") == true ||
                label?.contains("atmos") == true -> "TrueHD"

            // DTS-HD Master Audio
            sampleMime == "audio/vnd.dts.hd" ||
                sampleMime == MimeTypes.AUDIO_DTS_HD ||
                codecs?.contains("dtshd") == true ||
                codecs?.contains("dts-hd") == true ||
                label?.contains("dts-hd") == true ||
                label?.contains("dts hd") == true -> "DTS-HD"

            // DTS:X
            sampleMime == "audio/vnd.dts.uhd;profile=p2" ||
                codecs?.contains("dtsx") == true ||
                codecs?.contains("dts:x") == true ||
                label?.contains("dts:x") == true ||
                label?.contains("dtsx") == true -> "DTS:X"

            // DTS (base)
            sampleMime == MimeTypes.AUDIO_DTS ||
                sampleMime == MimeTypes.AUDIO_DTS_EXPRESS ||
                codecs?.contains("dts") == true ||
                label?.contains("dts") == true -> "DTS"

            // Opus
            sampleMime == MimeTypes.AUDIO_OPUS ||
                codecs?.contains("opus") == true -> "Opus"

            // Vorbis
            sampleMime == MimeTypes.AUDIO_VORBIS ||
                codecs?.contains("vorbis") == true -> "Vorbis"

            // FLAC
            sampleMime == MimeTypes.AUDIO_FLAC ||
                sampleMime == "audio/x-flac" ||
                codecs?.contains("flac") == true ||
                codecs?.contains("fLaC") == true -> "FLAC"

            // ALAC
            sampleMime == MimeTypes.AUDIO_ALAC ||
                codecs?.contains("alac") == true -> "ALAC"

            // PCM variants
            sampleMime?.startsWith("audio/raw") == true ||
                sampleMime?.contains("pcm") == true -> "PCM"

            // AAC-HE / HE-AAC v2 (check before AAC)
            codecs?.contains("mp4a.40.5") == true ||
                codecs?.contains("mp4a.40.29") == true ||
                label?.contains("he-aac") == true -> "HE-AAC"

            // AAC
            sampleMime == MimeTypes.AUDIO_AAC ||
                codecs?.contains("mp4a") == true ||
                codecs?.contains("aac") == true -> "AAC"

            // MP3
            sampleMime == MimeTypes.AUDIO_MPEG ||
                codecs?.contains("mp3") == true ||
                codecs?.contains("mp4a.6b") == true -> "MP3"

            // WMA
            sampleMime?.contains("wma") == true ||
                sampleMime?.contains("x-ms-wma") == true -> "WMA"

            else -> null
        } ?: return null

        // Append channel layout suffix
        val channelSuffix = when {
            channelCount <= 0 || channelCount == Format.NO_VALUE -> null
            channelCount == 1 -> "Mono"
            channelCount == 2 -> "Stereo"
            channelCount in 5..6 -> "5.1"
            channelCount in 7..8 -> "7.1"
            else -> "${channelCount}ch"
        }

        return if (channelSuffix != null) "$codecTag $channelSuffix" else codecTag
    }

    private fun buildSubtitleTrackLabel(format: Format, fallbackIndex: Int): String {
        val label = format.label?.trim()?.takeIf { it.isNotEmpty() }
        if (label != null) return label

        val language = format.language?.trim()?.takeIf { it.isNotEmpty() }
        if (language != null) {
            val displayLanguage = Locale.forLanguageTag(language).displayLanguage
            return if (displayLanguage.isNotBlank()) displayLanguage else language.uppercase(Locale.US)
        }

        return "Subtitle $fallbackIndex"
    }

    private fun resolveSubtitleFormatTag(
        optionId: String,
        format: Format,
        externalUrl: String?
    ): String? {
        subtitleFormatHintsByTrackId[optionId]?.let { return it }
        subtitleLabelLanguageKey(format.label, format.language)?.let { key ->
            subtitleFormatHintsByLabelLanguage[key]?.let { return it }
        }
        normalizedSubtitleLabelKey(format.label)?.let { key ->
            subtitleFormatHintsByLabel[key]?.let { return it }
        }
        return inferSubtitleFormatTag(
            format = format,
            externalUrl = externalUrl
        )
    }

    private fun inferSubtitleFormatTag(
        format: Format,
        externalUrl: String?
    ): String? {
        inferSubtitleFormatTagFromUrl(externalUrl)?.let { return it }

        val sampleMime = format.sampleMimeType?.lowercase(Locale.US)
        val containerMime = format.containerMimeType?.lowercase(Locale.US)
        val codecs = format.codecs?.lowercase(Locale.US)
        val label = format.label?.lowercase(Locale.US)
        val id = format.id?.lowercase(Locale.US)

        formatTagFromMime(sampleMime)?.let { return it }
        formatTagFromMime(containerMime)?.let { return it }
        formatTagFromText(codecs)?.let { return it }
        formatTagFromText(label)?.let { return it }
        formatTagFromText(id)?.let { return it }

        // If this is an external subtitle and URL doesn't reveal extension,
        // fallback to the same mime heuristic used when we build SubtitleConfiguration.
        if (!externalUrl.isNullOrBlank()) {
            formatTagFromMime(inferSubtitleMimeType(externalUrl))?.let { return it }
        }

        // Embedded tracks often expose vendor-specific mime/codec values.
        // Show a compact generic subtype tag instead of dropping the format badge.
        genericFormatTag(sampleMime)?.let { return it }
        genericFormatTag(containerMime)?.let { return it }
        genericFormatTag(codecs)?.let { return it }
        return null
    }

    /**
     * Format tag from the URL path (its file extension) or an explicit `format=` query
     * parameter. Host names and other query text are ignored: "assets.example.com" or
     * "?ref=pgs" must not produce an ASS / PGS badge.
     */
    private fun inferSubtitleFormatTagFromUrl(url: String?): String? {
        val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val path = uri.path.orEmpty().lowercase(Locale.US)
        val formatParam = runCatching { uri.getQueryParameter("format") }.getOrNull()
            ?.lowercase(Locale.US)?.trim()?.takeIf { it.isNotEmpty() }

        return formatTagFromText(path)
            ?: formatParam?.let { formatTagFromText("format=$it") }
    }

    private fun formatTagFromMime(mimeType: String?): String? {
        val mime = mimeType?.lowercase(Locale.US)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            mime == MimeTypes.APPLICATION_SUBRIP || mime.contains("subrip") -> "SRT"
            mime == MimeTypes.TEXT_VTT || mime == "application/x-mp4-vtt" || mime == "application/mp4vtt" || mime.contains("webvtt") || mime.contains("wvtt") || mime.endsWith("/vtt") -> "VTT"
            mime == MimeTypes.TEXT_SSA || mime == "text/x-ssa" || mime == "text/x-ass" || mime.contains("ssa") || mime.contains("ass") -> "ASS"
            mime == MimeTypes.APPLICATION_TTML || mime.contains("ttml") || mime.contains("dfxp") -> "TTML"
            mime == "application/pgs" || mime.contains("pgs") || mime.contains("sup") || mime.contains("hdmv") -> "PGS"
            mime == "application/dvbsubs" || mime.contains("dvbsub") -> "DVB"
            mime.contains("dvd_subtitle") || mime.contains("vobsub") -> "VOBSUB"
            mime == "application/x-quicktime-tx3g" || mime.contains("tx3g") -> "TX3G"
            mime == "application/cea-608" || mime.contains("cea-608") || mime.contains("cea608") -> "CEA-608"
            mime == "application/cea-708" || mime.contains("cea-708") || mime.contains("cea708") -> "CEA-708"
            mime.contains("sub") -> "SUB"
            else -> null
        }
    }

    private fun formatTagFromText(text: String?): String? {
        val value = text?.lowercase(Locale.US)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (value.contains("media3_cues")) return null
        return when {
            value.contains(".srt") || value.contains("subrip") || value.contains("format=srt") -> "SRT"
            value.contains(".vtt") || value.contains(".webvtt") || value.contains("webvtt") || value.contains("wvtt") || value.contains("format=vtt") -> "VTT"
            value.contains(".ass") || value.contains(".ssa") || value.contains("s_text/ass") || value.contains("s_text/ssa") || value.contains("format=ass") || value.contains("format=ssa") -> "ASS"
            value.contains("s_text/utf8") || value.contains("srt") -> "SRT"
            value.contains(".ttml") || value.contains(".dfxp") || value.contains("stpp") || value.contains("format=ttml") -> "TTML"
            value.contains(".pgs") || value.contains(".sup") || value.contains("pgs") || value.contains("hdmv") || value.contains("format=pgs") -> "PGS"
            value.contains("dvbsub") || value.contains("dvbsubs") -> "DVB"
            value.contains("dvd_subtitle") || value.contains("vobsub") -> "VOBSUB"
            value.contains("tx3g") -> "TX3G"
            value.contains("cea-608") || value.contains("cea608") -> "CEA-608"
            value.contains("cea-708") || value.contains("cea708") -> "CEA-708"
            value.contains(".sub") || value.contains(" format=sub") || value.contains("format=sub") -> "SUB"
            else -> null
        }
    }

    private fun genericFormatTag(rawValue: String?): String? {
        val value = rawValue?.lowercase(Locale.US)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Reject container MIME types – they describe the file wrapper, not the subtitle codec.
        if (
            value.startsWith("video/") ||
            value.startsWith("audio/") ||
            value.startsWith("application/x-matroska") ||
            value.contains("matroska") ||
            value.contains("webm") ||
            value.contains("mp4")
        ) {
            return null
        }
        val tail = value.substringAfterLast('/').substringBefore(';').substringBefore('+').trim()
        if (tail.isBlank()) return null
        val normalized = tail
            .removePrefix("x-")
            .replace('-', '_')
            .uppercase(Locale.US)
        if (
            normalized == "MEDIA3_CUES" ||
            normalized == "CUES" ||
            normalized == "TEXT" ||
            normalized == "UNKNOWN"
        ) {
            return null
        }
        return normalized.takeIf { it.length in 2..14 }
    }

    private fun normalizeSubtitleSelectionId(rawId: String?): String? {
        val cleanId = rawId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (cleanId == SUBTITLE_OFF_TRACK_ID) return SUBTITLE_OFF_TRACK_ID
        if (cleanId in externalSubtitleSources.keys) return cleanId

        val stableId = externalSubtitleTrackId(cleanId)
        return if (stableId in externalSubtitleSources.keys) stableId else cleanId
    }

    private fun externalSubtitleTrackId(subtitleId: String): String {
        val cleanId = subtitleId.trim().ifBlank { "ext_unknown" }
        return if (cleanId.startsWith("s:")) cleanId else "s:$cleanId"
    }

    private fun buildExternalSubtitleLabel(
        subtitleSource: PlayerSubtitleSource,
        fallbackIndex: Int
    ): String {
        val cleanLabel = subtitleSource.label.trim().takeIf { it.isNotEmpty() }
        if (cleanLabel != null) return cleanLabel

        val language = subtitleSource.language?.trim()?.takeIf { it.isNotEmpty() }
        if (language != null) {
            val displayLanguage = Locale.forLanguageTag(language).displayLanguage
            if (displayLanguage.isNotBlank()) return displayLanguage
            return language.uppercase(Locale.US)
        }

        return "Subtitle $fallbackIndex"
    }

    private fun inferExternalSubtitleRoleFlags(subtitleSource: PlayerSubtitleSource): Int {
        val label = subtitleSource.label.lowercase(Locale.ROOT)
        var flags = 0
        if (
            label.contains("sdh") ||
            CC_WORD_REGEX.containsMatchIn(label) ||
            label.contains("hearing impaired")
        ) {
            flags = flags or C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND or C.ROLE_FLAG_CAPTION
        }
        return flags
    }

    private fun inferExternalSubtitleSelectionFlags(subtitleSource: PlayerSubtitleSource): Int {
        val label = subtitleSource.label.lowercase(Locale.ROOT)
        return if (label.contains("forced")) C.SELECTION_FLAG_FORCED else 0
    }

    private fun normalizedSubtitleLabelKey(rawLabel: String?): String? {
        return rawLabel
            ?.lowercase(Locale.ROOT)
            ?.replace(BRACKET_CONTENT_REGEX, " ")
            ?.replace(NON_LETTER_DIGIT_REGEX, " ")
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun normalizedSubtitleLanguageKey(rawLanguage: String?): String? {
        return rawLanguage
            ?.trim()
            ?.replace('_', '-')
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?.substringBefore('-')
    }

    private fun subtitleLanguagesRoughlyMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.startsWith(b) || b.startsWith(a)) return true
        val aLocale = Locale.forLanguageTag(a).language
        val bLocale = Locale.forLanguageTag(b).language
        return aLocale.isNotBlank() && bLocale.isNotBlank() && aLocale == bLocale
    }

    private fun subtitleLabelLanguageKey(label: String?, language: String?): String? {
        val labelKey = normalizedSubtitleLabelKey(label) ?: return null
        val languageKey = normalizedSubtitleLanguageKey(language) ?: "und"
        return "$labelKey|$languageKey"
    }
}

private class SubtitleDelayRenderersFactory(
    context: Context,
    private val subtitleDelayUsProvider: () -> Long
) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(
        context: Context,
        output: androidx.media3.exoplayer.text.TextOutput,
        outputLooper: android.os.Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>
    ) {
        val startIndex = out.size
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (index in startIndex until out.size) {
            out[index] = SubtitleDelayRenderer(out[index], subtitleDelayUsProvider)
        }
    }
}

private class SubtitleDelayRenderer(
    renderer: Renderer,
    private val subtitleDelayUsProvider: () -> Long
) : ForwardingRenderer(renderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val adjustedPositionUs = (positionUs - subtitleDelayUsProvider()).coerceAtLeast(0L)
        super.render(adjustedPositionUs, elapsedRealtimeUs)
    }
}
