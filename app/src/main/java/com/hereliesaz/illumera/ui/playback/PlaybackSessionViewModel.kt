package com.hereliesaz.illumera.ui.playback

import com.hereliesaz.illumera.data.debrid.readyFirst
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hereliesaz.illumera.crash.AppErrors
import com.hereliesaz.illumera.crash.DEBRID_PENDING_MESSAGE
import com.hereliesaz.illumera.data.debrid.DebridManager
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import com.hereliesaz.illumera.data.model.stremio.Stream
import com.hereliesaz.illumera.data.player.PlaybackTrackSelectionStore
import com.hereliesaz.illumera.data.player.SourceSelectionStore
import com.hereliesaz.illumera.data.queue.QueueManager
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.repository.SubtitleRepository
import com.hereliesaz.illumera.data.stream.StreamSortingService
import com.hereliesaz.illumera.data.debrid.WantedFile
import com.hereliesaz.illumera.data.debrid.magnetInfoHash
import com.hereliesaz.illumera.data.model.debrid.DebridSourceEntry
import com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus
import com.hereliesaz.illumera.data.torrent.TorrentProgress
import com.hereliesaz.illumera.data.trailer.YouTubeExtractor
import com.hereliesaz.illumera.domain.AddonSubtitle
import com.hereliesaz.illumera.domain.episodeDisplayTitle
import com.hereliesaz.illumera.domain.episodePlaybackId
import com.hereliesaz.illumera.domain.episodeStreamId
import com.hereliesaz.illumera.domain.canonicalEpisodeStreamId
import com.hereliesaz.illumera.domain.findNextEpisode
import com.hereliesaz.illumera.ui.player.PlaybackDurationStatus
import com.hereliesaz.illumera.ui.player.PlayerSessionResult
import com.hereliesaz.illumera.ui.player.base.PlayerInfo
import com.hereliesaz.illumera.ui.player.base.PlayerSourceOption
import com.hereliesaz.illumera.ui.player.base.PlayerSubtitleSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Provider
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

// Addons type shows as "series", "tv" or "anime"; any of them with an episode list has a next episode.
internal val SERIES_PLAYBACK_TYPES = setOf("series", "tv", "anime", "episode")
/** How long an episode that ended with no episode list waits for a recovery before giving up. */
internal const val EPISODE_RECOVERY_WAIT_MS = 8_000L
// A next-episode hand-off that hasn't started playback by then is reported and falls back to the source list.
internal const val AUTOPLAY_STALL_MS = 45_000L
/** Pause before the one retry of an empty stream search during a hand-off. */
internal const val AUTOPLAY_EMPTY_RETRY_MS = 1_500L
// Once the next episode is opened: time allowed for its first frame (torrents start slowly).
internal const val AUTOPLAY_FIRST_FRAME_MS = 60_000L
// A direct link that draws nothing in this long is dead; the next source gets its turn.
internal const val AUTOPLAY_FIRST_FRAME_DIRECT_MS = 20_000L

/** First-frame timeout for a hand-off opening [url]: magnets start slowly, direct links don't. */
internal fun autoplayFirstFrameTimeoutMs(url: String?): Long =
    if (url?.startsWith("magnet:", ignoreCase = true) == true) AUTOPLAY_FIRST_FRAME_MS
    else AUTOPLAY_FIRST_FRAME_DIRECT_MS

/** How long a magnet sent to the debrid service may take to become playable before the local torrent takes over. */
internal const val DEBRID_RESOLVE_WAIT_SECONDS = 120

/** Debrid-first on a VPN: long enough for a cached or already-added title, then switch to the torrent. */
internal const val DEBRID_PREFERRED_WAIT_SECONDS = 15

/** How often a source waiting on its debrid download checks whether an earlier one reached 100% first. */
internal const val DEBRID_RACE_POLL_MS = 3_000L

/** True for a saved stream URL that can't outlive the process (local torrent server, YouTube CDN). */
internal fun isUnresumableAfterRestore(url: String): Boolean {
    if (url.isBlank()) return false
    val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return false
    return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]" ||
        host.endsWith(".googlevideo.com")
}

/**
 * What the session asks the screen host to do. MainActivity collects these and moves the
 * root back stack (see BackStackOps).
 */
sealed interface PlaybackNav {
    /** Show the internal player. */
    data object OpenPlayer : PlaybackNav

    /** Leave the player for the page under it; [trailerEnded] when it was a trailer. */
    data class ReturnFromPlayer(val trailerEnded: Boolean = false) : PlaybackNav

    /** The queue moved on: open the next item's Details, which starts it by [queueAutoPlayId]. */
    data class OpenDetails(
        val movieId: String,
        val movieType: String,
        val title: String,
        val poster: String,
        val queueAutoPlayId: String,
        val wholeShow: Boolean
    ) : PlaybackNav

    /** Hand [url] to an external player app. */
    data class LaunchExternal(val url: String) : PlaybackNav

    /** Ask which player to use for the selected video. */
    data object ShowPlayerChoice : PlaybackNav
}

/**
 * The Details page a playback starts from: the show whose episodes play (next-episode and
 * saved-progress ids are built from [showId]), its title and art for the player, and
 * [ownerTag], the page that gets the resume hint back when the session ends.
 */
data class PlaybackOrigin(
    val ownerTag: String,
    val showId: String,
    val title: String,
    val poster: String,
    val logo: String,
    /** What the player's info panel shows about the title; null when the page has nothing yet. */
    val info: PlayerInfo? = null
)

/**
 * Playback state and actions for the activity: what is playing, its sources and subtitles,
 * the torrent behind it, the autoplay/queue flags, and the jobs that switch episodes and fall
 * back between sources. Scoped to the activity, so it survives configuration changes; the
 * plain ids, titles and flags also survive process death through [SavedStateHandle]. Its jobs
 * run in [viewModelScope]; navigation goes out through [navEvents].
 */
@HiltViewModel
class PlaybackSessionViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val torrent: TorrentStreamController,
    private val addonRepository: AddonRepository,
    private val subtitleRepository: SubtitleRepository,
    private val streamSortingService: StreamSortingService,
    private val sourceSelectionStore: SourceSelectionStore,
    private val playbackTrackSelectionStore: PlaybackTrackSelectionStore,
    private val queueManager: QueueManager,
    private val debridManager: DebridManager,
    private val vpnGuard: com.hereliesaz.illumera.data.torrent.TorrentVpnGuard,
    private val youTubeExtractor: Provider<YouTubeExtractor>,
    private val autoPlayedStore: com.hereliesaz.illumera.data.recommend.AutoPlayedStore
) : ViewModel() {

    private val navChannel = Channel<PlaybackNav>(Channel.BUFFERED)
    val navEvents: Flow<PlaybackNav> = navChannel.receiveAsFlow()

    // Saved across process death (primitives and strings only).
    var selectedVideoUrl by saved("selectedVideoUrl", "")
    var selectedTrailerAudioUrl by saved("selectedTrailerAudioUrl", "")
    var selectedPlaybackId by saved("selectedPlaybackId", "")
    var replayFromBeginningId by saved("replayFromBeginningId", "")
    var selectedPlaybackType by saved("selectedPlaybackType", "movie")
    var selectedPlaybackTitle by saved("selectedPlaybackTitle", "")
    var selectedPlaybackPoster by saved("selectedPlaybackPoster", "")

    init {
        // A ViewModel is only (re)created with a non-blank saved URL after process death.
        // A loopback torrent stream died with the process and a googlevideo trailer URL is
        // short-lived and IP-bound, so neither can be resumed: drop it and let the player
        // entry return to the page that opened it to re-resolve.
        if (isUnresumableAfterRestore(selectedVideoUrl)) {
            selectedVideoUrl = ""
            selectedTrailerAudioUrl = ""
        }
    }
    // The playback Details should offer to resume, set when a session ends part-way. It
    // belongs to the page that started the playback (resumeHintOwner); see resumeHintFor.
    var detailsResumePlaybackHint by saved<String?>("detailsResumePlaybackHint", null)
    private var resumeHintOwner by saved<String?>("resumeHintOwner", null)

    // The Details page the current playback came from (PlaybackOrigin), not whatever page
    // was opened last: the show's id, title and logo for the player and its episode ids.
    var playbackSeriesId by saved("playbackSeriesId", "")
    var playbackSeriesTitle by saved("playbackSeriesTitle", "")
    var playbackLogo by saved("playbackLogo", "")
    private var playbackOwnerTag by saved<String?>("playbackOwnerTag", null)

    // Autoplay has two owners. Playback the queue started on its own follows the
    // queue's mode: a whole-show item plays straight through, an episode item plays
    // once and hands back to the queue. Anything the viewer starts themselves
    // follows Settings → Autoplay Next Episode, whatever the queue is set to.
    // queueStartPending marks the next play as the queue's; queuePlaybackActive
    // says the current one is.
    var queueWholeShowActive by saved("queueWholeShowActive", false)
    var queueStartPending by saved("queueStartPending", false)
    var queuePlaybackActive by saved("queuePlaybackActive", false)

    // Kept across configuration changes only.
    var torrentProgress: TorrentProgress?
        get() = torrent.progress
        set(value) { torrent.progress = value }
    // What the app is doing around playback (fallback, debrid wait); cleared on the next first frame.
    var playbackStatus by mutableStateOf<String?>(null)
    // The episode an autoplay hand-off opened, until its first frame draws.
    var awaitingFirstFrameId by mutableStateOf<String?>(null)
    var isTrailerLoading by mutableStateOf(false)
    var showTrailerError by mutableStateOf(false)

    internal var selectedPlayerSubtitles by mutableStateOf<List<PlayerSubtitlePayload>>(emptyList())
    var selectedPlayerSources by mutableStateOf<List<PlayerSourceOption>>(emptyList())
    internal var pendingSourceSelection by mutableStateOf<PendingSourceSelection?>(null)
    var showPlayerChoiceDialog by mutableStateOf(false)
    var currentEpisodeList by mutableStateOf<List<MetaVideo>>(emptyList())

    /** What the player's info panel shows about the playing title (not saved; rebuilt per play). */
    var playbackInfo by mutableStateOf<PlayerInfo?>(null)
        private set
    private var episodeListRecoveryJob: Job? = null
    private var recoveredEpisodeAddonBaseUrl: String? = null

    /**
     * Series playback can outlive its Details composable. A missing/partial episode list
     * must not silently remove the Episodes and Next Episode player controls.
     * Recover the full list from installed metadata addons, with Cinemeta fallback,
     * while retaining the exact playback session identity.
     */
    private fun recoverEpisodeListIfMissing() {
        if (!isSeriesPlayback || currentEpisodeList.isNotEmpty()) return
        val seriesId = playbackSeriesId.takeIf { it.isNotBlank() } ?: return
        val playbackId = selectedPlaybackId.takeIf { it.isNotBlank() } ?: return
        if (playbackId.startsWith("trailer_")) return
        episodeListRecoveryJob?.cancel()
        episodeListRecoveryJob = viewModelScope.launch {
            try {
                val sourceType = selectedPlaybackType.takeUnless { it == "episode" } ?: "series"
                val meta = addonRepository.resolveMetaDetails(sourceType, seriesId)
                    ?: if (sourceType != "series")
                        addonRepository.resolveMetaDetails("series", seriesId)
                    else null
                val recovered = meta?.videos.orEmpty()
                    .filter { it.season > 0 && it.episode > 0 }
                    .ifEmpty {
                        addonRepository.recoverSeriesEpisodes(
                            seriesId, meta?.name ?: playbackSeriesTitle, meta?.releaseInfo
                        )
                    }
                if (playbackSeriesId == seriesId && selectedPlaybackId == playbackId &&
                    currentEpisodeList.isEmpty() && recovered.isNotEmpty()
                ) {
                    recoveredEpisodeAddonBaseUrl = if (meta?.videos.orEmpty().any {
                        it.season > 0 && it.episode > 0
                    }) meta?.addonBaseUrl else null
                    currentEpisodeList = recovered
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("PlaybackSession", "Episode list recovery unavailable", error)
            }
        }
    }

    /** Retries a missing episode list (a failed recovery leaves it empty); no-op while one runs. */
    fun retryEpisodeListRecovery() {
        if (episodeListRecoveryJob?.isActive == true) return
        recoverEpisodeListIfMissing()
    }

    /**
     * An episode ended with no episode list (recovery failed or still running): retry it once
     * and, when a next episode turns up, continue into it rather than ending the session.
     */
    fun completeWithEpisodeRecovery(result: PlayerSessionResult, profile: ProfileEntity?) {
        viewModelScope.launch {
            if (isSeriesPlayback && !isQueueSingleEpisode && currentEpisodeList.isEmpty()) {
                if (episodeListRecoveryJob?.isActive != true) recoverEpisodeListIfMissing()
                episodeListRecoveryJob?.let { withTimeoutOrNull(EPISODE_RECOVERY_WAIT_MS) { it.join() } }
            }
            val next = nextEpisode()
            if (next != null && autoplayNextEnabled(profile?.autoplayNextEpisode == true)) {
                autoplayNextEpisode(next, null, profile)
            } else {
                end(result, profile, advanceQueue = true)
            }
        }
    }

    var currentStream by mutableStateOf<Stream?>(null)

    // Keep the original identity and feature snapshot through URL resolution, same-source
    // retries and debrid waits. A new choice replaces (cancels) an unfinished observation.
    private data class StartupAttempt(
        val sourceId: String,
        val features: Set<String>,
        val startedNanos: Long,
        var finished: Boolean = false
    )

    private var startupAttempt: StartupAttempt? = null
    // Invalidates delayed entry-point work when a newer playback request takes ownership.
    private var playbackStartGeneration = 0L

    private fun beginStartupAttempt(stream: Stream, force: Boolean = false) {
        val id = playerSourceId(stream) ?: return
        if (!force && startupAttempt?.sourceId == id) return
        startupAttempt = StartupAttempt(id, streamSortingService.startupFeatures(stream), System.nanoTime())
    }

    /** The backend selected a new logical source, before resolving or preparing it. */
    fun onStartupSourceSelected(sourceId: String) {
        val stream = pendingSourceSelection?.candidateStreams?.firstOrNull { playerSourceId(it) == sourceId } ?: return
        beginStartupAttempt(stream)
    }

    /** A matching terminal startup result trains exactly once; stale results are ignored. */
    fun onStartupOutcome(sourceId: String, success: Boolean) {
        val attempt = startupAttempt ?: return
        if (attempt.sourceId != sourceId || attempt.finished) return
        attempt.finished = true
        val elapsed = (System.nanoTime() - attempt.startedNanos) / 1_000_000L
        streamSortingService.recordStartup(attempt.features, elapsed, success)
    }

    /** Torrent failure before any video was loaded; the controller owns the active attempt. */
    fun onStartupTorrentFailed() {
        startupAttempt?.let { onStartupOutcome(it.sourceId, false) }
    }

    internal var pendingEpisodeSwitch by mutableStateOf<PendingEpisodeSwitch?>(null)
    var isEpisodeSwitchLoading by mutableStateOf(false)
    var episodeSwitchJob: Job? = null
    var episodeSwitchGeneration: Long = 0L

    // The autoplay hand-off's watchdogs, and the source-fallback job; all die with end().
    private var stallWatchdog: Job? = null
    private var firstFrameWatchdog: Job? = null
    private var fallbackJob: Job? = null
    // Where the viewer left the playing episode when picking another from the player.
    private var leavingPositionMs = 0L
    private var leavingDurationMs: Long? = null

    // ---- Derived state ----

    val isSeriesPlayback: Boolean
        get() = selectedPlaybackType.lowercase() in SERIES_PLAYBACK_TYPES

    /** Whether the current playback rolls into the next episode on its own. */
    fun autoplayNextEnabled(profileAutoplayNext: Boolean): Boolean =
        if (queuePlaybackActive) queueWholeShowActive else profileAutoplayNext

    /** A queued single episode plays once: no next episode, so its end hands back to the queue. */
    val isQueueSingleEpisode: Boolean
        get() = queuePlaybackActive && !queueWholeShowActive

    /** The episode after the current one of the playing show, when this playback has one. */
    fun nextEpisode(): MetaVideo? =
        if (isSeriesPlayback && !isQueueSingleEpisode && currentEpisodeList.isNotEmpty()) {
            findNextEpisode(playbackSeriesId, selectedPlaybackId, currentEpisodeList)
        } else null

    /**
     * The resume hint for the Details page [ownerTag]: set when a playback that page started
     * ended part-way, null for every other page.
     */
    fun resumeHintFor(ownerTag: String): String? =
        detailsResumePlaybackHint?.takeIf { resumeHintOwner == ownerTag }

    /** A title was opened fresh from a menu screen: no older hint applies to it. */
    fun clearResumeHint() {
        detailsResumePlaybackHint = null
        resumeHintOwner = null
    }

    /**
     * Details loads its TMDB enrichment (release date, cast, overview) in the background, so a
     * playback started before it arrived has a thinner info panel. The page that owns the playing
     * title ([ownerTag]) hands over its richer info here; any other page's is ignored.
     */
    fun refreshPlaybackInfo(ownerTag: String, info: PlayerInfo?) {
        if (info == null || playbackOwnerTag != ownerTag) return
        val merged = info.copy(title = playbackInfo?.title?.takeIf { it.isNotBlank() } ?: info.title)
        if (playbackInfo != merged) playbackInfo = merged
    }

    private fun adoptOrigin(origin: PlaybackOrigin?) {
        playbackInfo = origin?.info
        playbackOwnerTag = origin?.ownerTag
        playbackSeriesId = origin?.showId.orEmpty()
        playbackSeriesTitle = origin?.title.orEmpty()
        playbackLogo = origin?.logo.orEmpty()
    }

    // ---- Torrent ----

    /**
     * Streams [magnet] through TorrentService. The service's callbacks write into this
     * session; by default a ready stream becomes [selectedVideoUrl].
     */
    fun startTorrent(
        magnet: String,
        fileIdx: Int,
        fileName: String,
        errorContext: String = "Stream error",
        clearProgressOnError: Boolean = true,
        onError: (String) -> Unit = {},
        onReady: (String) -> Unit = { localUrl -> selectedVideoUrl = localUrl }
    ) {
        debridJob?.cancel()
        debridJob = null
        fun local() = torrent.start(
            magnet = magnet,
            fileIdx = fileIdx,
            fileName = fileName,
            errorContext = errorContext,
            clearProgressOnError = clearProgressOnError,
            onError = onError,
            onReady = onReady
        )
        if (!debridManager.canRouteTorrents()) return local()

        // Debrid routing depends on the VPN:
        //  - No VPN: debrid is the only way a torrent plays (no peers, no local download), so it
        //    gets the full wait and a failure ends the source (ranked fallback moves on); the local
        //    engine is never used behind its back.
        //  - VPN up: the viewer's "prefer debrid" choice decides. Off, the torrent runs locally.
        //    On, debrid gets a short wait and the local torrent takes over if it can't deliver.
        val vpnUp = vpnGuard.isVpnActive()
        if (vpnUp && !vpnGuard.preferDebrid.value) return local()
        val debridOnly = !vpnUp
        val waitSeconds = if (debridOnly) DEBRID_RESOLVE_WAIT_SECONDS else DEBRID_PREFERRED_WAIT_SECONDS

        torrent.stop()
        torrent.progress = TorrentProgress("Checking your debrid service", debrid = true)
        val wanted = wantedFileFor(fileName)
        val attempt = newDebridAttempt(currentStream, magnetInfoHash(magnet), wanted)
        debridAttempts.removeAll { it.sameSourceAs(attempt) }
        debridAttempts += attempt
        attempt.infoHash?.let { hash ->
            if (debridSources.none { it.infoHash == hash }) {
                debridSources = debridSources + DebridSourceEntry(hash, debridSourceLabel(attempt.stream))
            }
        }
        val waiting = viewModelScope.launch {
            var why: String? = null
            var pending = false
            val url = try {
                debridManager.resolveMagnet(
                    magnet, wanted, waitSeconds,
                    onStatus = { status, percent ->
                        torrent.progress = TorrentProgress(status, progress = percent?.div(100f), debrid = true)
                    },
                    onFailure = { reason, stillDownloading ->
                        why = reason
                        pending = stillDownloading
                    }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppErrors.e("LumeraTorrent", "$errorContext: debrid routing failed", e)
                null
            }
            // Switched away while waiting: this source no longer gets to say anything.
            ensureActive()
            when {
                url != null -> {
                    // 100% at the service is the measurement, not the first frame after it.
                    observeDebridReady(attempt)
                    debridAttempts.remove(attempt)
                    if (heldReady?.first === attempt) heldReady = null
                    torrent.progress = null
                    onReady(url)
                }
                !debridOnly -> {
                    // Debrid had its short turn; the VPN is up, so the local torrent takes over.
                    torrent.progress = TorrentProgress("Debrid didn't deliver in time, starting the torrent")
                    local()
                }
                else -> {
                    // Debrid is the only way torrents play, so a source it can't deliver always
                    // moves on to the next source, even with auto-fallback off.
                    // Unfinished is not failed: nothing is learned against it, and it stays
                    // in [debridAttempts] to play if it finishes.
                    if (pending) startupAttempt = null
                    torrent.fail(
                        if (pending) "$DEBRID_PENDING_MESSAGE ($why)"
                        else "Your debrid service couldn't deliver this torrent" + why?.let { " ($it)" }.orEmpty(),
                        errorContext, onError,
                        forceFallback = true
                    )
                }
            }
        }
        debridJob = waiting
        raceEarlierDebridSources(attempt, waiting, onReady)
    }

    private var debridJob: Job? = null
    private var debridRaceJob: Job? = null

    /**
     * A source sent to a debrid service that hasn't delivered yet: it may still finish while
     * the viewer moves on, so every move to another source looks at these first.
     */
    private class DebridAttempt(
        val stream: Stream?,
        val infoHash: String?,
        val wanted: WantedFile,
        /** The source's startup features and send time: its own clock, whichever source is playing. */
        val features: Set<String> = emptySet(),
        val sentNanos: Long = System.nanoTime()
    ) {
        var observed = false

        fun sameSourceAs(other: DebridAttempt) =
            infoHash != null && infoHash == other.infoHash && wanted == other.wanted
    }

    private fun newDebridAttempt(stream: Stream?, infoHash: String?, wanted: WantedFile) =
        DebridAttempt(stream, infoHash, wanted, stream?.let(streamSortingService::startupFeatures).orEmpty())

    /**
     * Trains the startup model with how long [attempt] took to reach 100% at the debrid service,
     * once. A debrid source is never timed to its first frame: that favours whichever source the
     * app happened to open, and says nothing about the service's download.
     */
    private fun observeDebridReady(attempt: DebridAttempt) {
        if (attempt.observed) return
        attempt.observed = true
        if (attempt.features.isNotEmpty()) {
            val elapsed = (System.nanoTime() - attempt.sentNanos) / 1_000_000L
            streamSortingService.recordStartup(attempt.features, elapsed, true)
        }
        val id = attempt.stream?.let(::playerSourceId)
        startupAttempt?.takeIf { id != null && it.sourceId == id }?.finished = true
    }

    private val debridAttempts = mutableListOf<DebridAttempt>()

    /** Sources the viewer switched away from: never loaded again without being picked. */
    private val viewerLeft = mutableListOf<Stream>()

    /**
     * Every torrent source this playback has sent to debrid, in order, for the loading overlay.
     * Unlike [debridAttempts] it keeps the ones the viewer moved on from: it is a record, not a
     * queue of sources that may be loaded.
     */
    var debridSources by mutableStateOf<List<DebridSourceEntry>>(emptyList())
        private set

    /** Where each torrent source stands in the viewer's debrid services, by lowercase info hash. */
    val debridStatuses: StateFlow<Map<String, DebridSourceStatus>>
        get() = debridManager.sourceStatuses

    val removedTorrents: StateFlow<Set<String>> get() = debridManager.removed
    fun canDownloadTorrents(): Boolean = debridManager.canRouteTorrents()

    fun startDownload(stream: Stream) {
        val url = resolvePlayableSourceUrl(stream)?.takeIf { it.startsWith("magnet:") } ?: return
        viewModelScope.launch {
            if (!debridManager.startDownload(url)) playbackStatus = "Your debrid service refused that download"
        }
    }

    fun removeDownload(stream: Stream) {
        val hash = stream.infoHash ?: return
        debridAttempts.removeAll { it.infoHash.equals(hash, ignoreCase = true) }
        viewModelScope.launch { debridManager.removeTorrent(hash) }
    }

    /** Reads the debrid accounts again so [debridStatuses] stays current. */
    suspend fun refreshDebridStatuses() = debridManager.refreshSourceStatuses()

    private fun debridSourceLabel(stream: Stream?): String =
        listOfNotNull(stream?.title, stream?.name, stream?.description)
            .firstNotNullOfOrNull { text -> text.lineSequence().map(String::trim).firstOrNull(String::isNotEmpty) }
            ?: "Source"

    /** An earlier debrid source found ready; it plays once the source tried after it has failed. */
    private var heldReady: Pair<DebridAttempt, String>? = null

    private fun forgetDebridAttempts() {
        debridAttempts.clear()
        debridSources = emptyList()
        heldReady = null
        viewerLeft.clear()
    }

    /**
     * Checks every earlier debrid source and holds the first one that is ready. Holding is all
     * it does: the ready source loads only after the next source has had its turn.
     */
    private suspend fun holdReadyDebridSource() {
        if (heldReady != null || debridAttempts.isEmpty()) return
        firstReadyDebridAttempt(excluding = null)?.let { (attempt, url) ->
            observeDebridReady(attempt)
            heldReady = attempt to url
        }
    }

    /** The first of the sources sent to debrid (other than [excluding]) that is at 100%, with its link. */
    private suspend fun firstReadyDebridAttempt(excluding: DebridAttempt?): Pair<DebridAttempt, String>? {
        for (attempt in debridAttempts.toList()) {
            if (attempt === excluding) continue
            val url = try {
                debridManager.readyUrlFor(attempt.infoHash, attempt.wanted.fileName, attempt.wanted)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppErrors.e("LumeraTorrent", "Checking an earlier debrid source failed", e)
                null
            }
            if (url != null) return attempt to url
        }
        return null
    }

    /**
     * While [waiting] (the current source's debrid download) runs, watches the earlier sources
     * sent to debrid. The first to reach 100% takes over at once: the wait is cancelled and
     * [deliver] gets the winner's link, as if the current source had finished. Sources the viewer
     * left are not in [debridAttempts], so they never win; the losers stay in it and may still
     * be picked up later.
     */
    private fun raceEarlierDebridSources(current: DebridAttempt, waiting: Job, deliver: (String) -> Unit) {
        debridRaceJob?.cancel()
        debridRaceJob = viewModelScope.launch {
            while (waiting.isActive) {
                delay(DEBRID_RACE_POLL_MS)
                if (!waiting.isActive) return@launch
                val (winner, url) = firstReadyDebridAttempt(excluding = current) ?: continue
                // The look suspended: the wait may have delivered its own link meanwhile.
                if (!waiting.isActive) return@launch
                waiting.cancel()
                if (debridJob === waiting) debridJob = null
                observeDebridReady(winner)
                debridAttempts.remove(winner)
                if (heldReady?.first === winner) heldReady = null
                adoptDebridSource(winner, url)
                playbackStatus = "Another source reached 100% in your debrid service first · opening it"
                torrent.progress = null
                deliver(url)
                return@launch
            }
        }
    }

    /** Makes [attempt]'s source, now playable at [url], the current one. */
    private fun adoptDebridSource(attempt: DebridAttempt, url: String) {
        val stream = attempt.stream ?: return
        val candidates = pendingSourceSelection?.candidateStreams.orEmpty()
        // The source it replaces never reached a first frame: its observation is void, and
        // the winner's was already taken at 100%.
        startupAttempt = null
        currentStream = stream.copy(url = url)
        if (candidates.isNotEmpty()) {
            pendingSourceSelection = PendingSourceSelection(selectedPlaybackId, stream, candidates)
            selectedPlayerSources = buildSourcePayload(candidates, stream, streamSortingService.displayOrder(candidates))
        }
    }

    /**
     * The viewer chose to leave [stream] themselves: there is a reason, so it is never brought
     * back on its own, even if its debrid download finishes. Only sources the app gave up on
     * (a debrid wait that ran out) stay eligible.
     */
    private fun abandonDebridSource(stream: Stream?) {
        stream ?: return
        viewerLeft += stream
        debridAttempts.removeAll { it.stream === stream || (it.infoHash != null && it.infoHash == stream.infoHash) }
        if (heldReady?.first?.let { it in debridAttempts } == false) heldReady = null
    }

    /**
     * The viewer picked another source. Leaving a video that was on screen means nothing sent
     * to debrid earlier may take over from their pick.
     */
    private fun leaveForViewerPick() {
        abandonDebridSource(currentStream)
        if (selectedVideoUrl.isNotBlank()) {
            debridAttempts.clear()
            heldReady = null
        }
    }

    /** Plays the held debrid source. Returns false when none is held. */
    private fun playHeldDebridSource(): Boolean {
        val (attempt, url) = heldReady ?: return false
        heldReady = null
        debridAttempts.remove(attempt)
        playbackStatus = "A source sent to your debrid service earlier is ready · opening it"
        torrent.progress = null
        debridJob?.cancel()
        debridJob = null
        // A held source already had its startup measured at 100%; the hand-off is not another.
        adoptDebridSource(attempt, url)
        selectedVideoUrl = url
        return true
    }

    /**
     * The file this playback wants from a torrent: the addon's file name, and the season and
     * episode when the playing id is an episode ("tt1:1:6"). A pack must yield that episode.
     */
    private fun wantedFileFor(fileName: String): WantedFile {
        val parts = selectedPlaybackId.split(":")
        val season = parts.getOrNull(parts.lastIndex - 1)?.toIntOrNull()?.takeIf { parts.size >= 3 && it > 0 }
        val episode = parts.lastOrNull()?.toIntOrNull()?.takeIf { parts.size >= 3 && it > 0 }
        return WantedFile(fileName.takeIf { it.isNotBlank() }, season, episode)
    }

    fun stopTorrent() {
        debridJob?.cancel()
        debridJob = null
        debridRaceJob?.cancel()
        debridRaceJob = null
        torrent.stop()
    }

    // ---- Starting playback ----

    /**
     * Plays [stream] picked on the Details page [origin]. [playbackTitle] is already resolved
     * against the title on screen; [persistProfileState] runs before the player opens.
     */
    fun startFromDetails(
        origin: PlaybackOrigin,
        url: String,
        playbackId: String,
        playbackType: String,
        playbackTitle: String,
        stream: Stream,
        addonSubtitles: List<AddonSubtitle>,
        availableStreams: List<Stream>,
        episodes: List<MetaVideo>,
        replayFromBeginning: Boolean = false,
        playerPreference: String?,
        persistProfileState: suspend () -> Unit,
        queueAutoPlayId: String? = null
    ) {
        val startGeneration = ++playbackStartGeneration
        isTrailerLoading = false
        forgetDebridAttempts()
        // The pending flag survives Details pages the queue opened; a manual play of some other
        // title or episode from one of them is not the queue's, so it must not inherit it.
        // null: the caller doesn't say (unrestricted); blank: its page wasn't opened by the queue.
        queuePlaybackActive = queueStartPending && (queueAutoPlayId == null ||
            (queueAutoPlayId.isNotBlank() &&
                (playbackId == queueAutoPlayId || playbackId.startsWith("$queueAutoPlayId:"))))
        if (!queuePlaybackActive) queueWholeShowActive = false
        queueStartPending = false
        // Queue advances keep the title out of the personal rows' seeds; a manual play restores it.
        autoPlayedStore.record(playbackId, automatic = queuePlaybackActive)
        episodeListRecoveryJob?.cancel()
        recoveredEpisodeAddonBaseUrl = null
        currentEpisodeList = episodes
        startupAttempt = null
        if (playerPreference != "external") beginStartupAttempt(stream, force = true)
        currentStream = stream
        val subtitlePayload = buildSubtitlePayload(stream, addonSubtitles)
        val sourcePayloadInput = if (availableStreams.isNotEmpty()) availableStreams else listOf(stream)
        val sourcePayload = buildSourcePayload(sourcePayloadInput, stream, streamSortingService.displayOrder(sourcePayloadInput))
        pendingSourceSelection = PendingSourceSelection(
            playbackId = playbackId,
            launchedStream = stream,
            candidateStreams = sourcePayloadInput
        )
        fun select(videoUrl: String) {
            adoptOrigin(origin)
            selectedPlaybackId = playbackId
            replayFromBeginningId = if (replayFromBeginning) playbackId else ""
            selectedPlaybackType = playbackType
            selectedPlaybackTitle = playbackTitle
            selectedPlaybackPoster = origin.poster
            selectedTrailerAudioUrl = ""
            selectedPlayerSubtitles = subtitlePayload
            selectedPlayerSources = sourcePayload
            selectedVideoUrl = videoUrl
            recoverEpisodeListIfMissing()
        }
        if (url.startsWith("magnet:")) {
            viewModelScope.launch {
                persistProfileState()
                if (startGeneration != playbackStartGeneration) return@launch
                select("")
                refineSubtitlesInBackground(playbackType, playbackId, stream, addonSubtitles.ifEmpty { null })
                navChannel.trySend(PlaybackNav.OpenPlayer)
                startTorrent(url, stream.fileIdx ?: -1, stream.behaviorHints?.filename ?: "")
            }
        } else {
            stopTorrent()
            viewModelScope.launch {
                persistProfileState()
                if (startGeneration != playbackStartGeneration) return@launch
                select(url)
                refineSubtitlesInBackground(playbackType, playbackId, stream, addonSubtitles.ifEmpty { null })
                openFor(playerPreference, url)
            }
        }
    }

    /**
     * Plays a debrid library item: a pre-resolved file URL with no addon Stream or catalog
     * metadata behind it, through the same player preference as every other playback.
     */
    fun startResolved(id: String, url: String, title: String, playerPreference: String?) {
        playbackStartGeneration++
        isTrailerLoading = false
        stopTorrent()
        forgetDebridAttempts()
        queueStartPending = false
        queuePlaybackActive = false
        queueWholeShowActive = false
        episodeListRecoveryJob?.cancel()
        currentEpisodeList = emptyList()
        startupAttempt = null
        currentStream = Stream(url = url, title = title)
        selectedPlayerSubtitles = emptyList()
        selectedPlayerSources = emptyList()
        pendingSourceSelection = null
        adoptOrigin(null)
        // A debrid library file has no catalog id to look metadata up by; its name still gets the panel.
        playbackInfo = PlayerInfo(title = title)
        selectedPlaybackId = "debrid_$id"
        selectedPlaybackType = "movie"
        selectedPlaybackTitle = title
        selectedPlaybackPoster = ""
        selectedTrailerAudioUrl = ""
        selectedVideoUrl = url
        openFor(playerPreference, url)
    }

    /** Resolves the YouTube trailer [youtubeKey] of the Details page [origin] and plays it. */
    fun startTrailer(origin: PlaybackOrigin, youtubeKey: String, trailerName: String, movieType: String) {
        val startGeneration = ++playbackStartGeneration
        startupAttempt = null
        isTrailerLoading = true
        viewModelScope.launch {
            val source = youTubeExtractor.get().extractPlaybackSource(youtubeKey)
            if (startGeneration != playbackStartGeneration) return@launch
            isTrailerLoading = false
            if (source != null) {
                adoptOrigin(origin)
                // A trailer has no episodes; a list left from the last playback would offer one.
                currentEpisodeList = emptyList()
                selectedVideoUrl = source.videoUrl
                selectedTrailerAudioUrl = source.audioUrl ?: ""
                selectedPlaybackId = "trailer_$youtubeKey"
                selectedPlaybackType = movieType
                selectedPlaybackTitle = trailerName
                selectedPlaybackPoster = origin.poster
                selectedPlayerSubtitles = emptyList()
                selectedPlayerSources = emptyList()
                navChannel.trySend(PlaybackNav.OpenPlayer)
            } else {
                showTrailerError = true
            }
        }
    }

    private fun openFor(playerPreference: String?, url: String) {
        navChannel.trySend(
            when (playerPreference) {
                "external" -> PlaybackNav.LaunchExternal(url)
                "ask" -> PlaybackNav.ShowPlayerChoice
                else -> PlaybackNav.OpenPlayer
            }
        )
    }

    // ---- Episode switching ----

    /**
     * The current episode reached its end and [nextEpisode] of the playing show follows: marks
     * this one completed and opens the next, by bingeGroup, remembered source or first playable
     * source, or shows its source list. Two watchdogs report a hand-off that stalls.
     */
    fun autoplayNextEpisode(
        nextEpisode: MetaVideo,
        playerCurrentSourceUrl: String?,
        profile: ProfileEntity?
    ) {
        // Read before the session end below consumes it.
        val watchedCandidates = pendingSourceSelection?.candidateStreams
        // Mark current episode as completed
        settle(
            PlayerSessionResult(
                positionMs = 0L,
                durationMs = null,
                isCompleted = true,
                selectedSourceUrl = playerCurrentSourceUrl ?: selectedVideoUrl,
                selectedAudioTrackId = null,
                selectedSubtitleTrackId = null
            ),
            profile
        )

        val nextPlaybackId = episodePlaybackId(playbackSeriesId, nextEpisode, currentEpisodeList)
        replayFromBeginningId = ""
        val nextStreamId = canonicalEpisodeRequestId(nextEpisode)
        val nextPlaybackTitle = episodeDisplayTitle(nextEpisode)

        val autoplay = autoplayNextEnabled(profile?.autoplayNextEpisode == true)
        val autoSelect = profile?.autoSelectSource == true
        val willAutoResolve = autoplay || autoSelect
        beginSwitch()
        isEpisodeSwitchLoading = true
        pendingEpisodeSwitch = if (!willAutoResolve) {
            PendingEpisodeSwitch(
                playbackId = nextPlaybackId,
                playbackTitle = nextPlaybackTitle,
                streamRequestId = nextStreamId,
                streams = null,
                addonSubs = emptyList(),
                playerCurrentSourceUrl = playerCurrentSourceUrl
            )
        } else {
            null
        }

        // Each step names itself on screen (the loading feed) and in the
        // stall report, so a hand-off that stops says where it stopped.
        val switchGeneration = episodeSwitchGeneration
        var switchStep = "finding sources"
        var fetchedStreams: List<Stream>? = null
        // Set once the addons have answered: past it the job is local work, so a stall report
        // shows what was fetched and leaves the job running rather than discarding it.
        var networkDone = false
        if (willAutoResolve) playbackStatus = "Next episode · finding sources for $nextPlaybackTitle"
        fun showSourceList() {
            playbackStatus = null
            isEpisodeSwitchLoading = false
            pendingEpisodeSwitch = PendingEpisodeSwitch(
                playbackId = nextPlaybackId,
                playbackTitle = nextPlaybackTitle,
                streamRequestId = nextStreamId,
                streams = fetchedStreams.orEmpty(),
                addonSubs = emptyList(),
                playerCurrentSourceUrl = playerCurrentSourceUrl
            )
        }
        if (willAutoResolve) stallWatchdog = viewModelScope.launch {
            delay(AUTOPLAY_STALL_MS)
            val stillSwitching = episodeSwitchGeneration == switchGeneration &&
                selectedPlaybackId != nextPlaybackId && pendingEpisodeSwitch == null
            if (stillSwitching) {
                AppErrors.e(
                    "Autoplay",
                    "Next episode didn't start within ${AUTOPLAY_STALL_MS / 1000}s; stopped at: $switchStep"
                )
                if (!networkDone) episodeSwitchJob?.cancel()
                showSourceList()
            }
        }

        episodeSwitchJob = viewModelScope.launch {
            try {
                suspend fun fetchStreams() = requestOrFallback(emptyList()) { addonRepository.getStreams(
                    "series", nextStreamId,
                    preferredAddonBaseUrl = recoveredEpisodeAddonBaseUrl,
                    preferredAddonRequestId = nextEpisode.id
                ) }
                // One retry on an empty answer: addons often time out right after the previous
                // episode's request, and an empty list would strand the hand-off on a picker.
                var rawStreams = fetchStreams()
                if (rawStreams.isEmpty()) {
                    switchStep = "retrying the source search"
                    delay(AUTOPLAY_EMPTY_RETRY_MS)
                    rawStreams = fetchStreams()
                }
                networkDone = true
                fetchedStreams = rawStreams
                // Subtitles are fetched once the episode is playing (refineSubtitlesInBackground).
                val addonSubs = emptyList<AddonSubtitle>()
                switchStep = "ranking ${rawStreams.size} sources"

                // Off the main thread: ranking a long list froze the UI on TV boxes.
                val ranked = rankStreams(rawStreams, profile)
                // The next episode never plays from the file just watched: a stream that
                // resolves to it (same link, or same torrent file) would only replay it.
                val watchedUrl = playerCurrentSourceUrl ?: selectedVideoUrl
                val watched = currentStream
                val streams = ranked.filterNot { isSameFile(it, watched, watchedUrl) }
                // Never offer the just-watched file again, even after an autoplay timeout.
                // Autoplay never reopens the watched file, but the picker must not be empty when
                // the addons did answer: fall back to the ranked list, then the raw one.
                fetchedStreams = streams.ifEmpty { ranked.ifEmpty { rawStreams } }
                if (streams.size < ranked.size) {
                    // Expected behavior, not a fault: logged, never filed.
                    android.util.Log.i("Autoplay", "Skipped ${ranked.size - streams.size} source(s) for $nextPlaybackTitle that point at the episode just watched")
                }
                switchStep = "choosing from ${streams.size} sources"

                if (streams.isEmpty()) {
                    playbackStatus = null
                    isEpisodeSwitchLoading = false
                    pendingEpisodeSwitch = PendingEpisodeSwitch(
                        playbackId = nextPlaybackId,
                        playbackTitle = nextPlaybackTitle,
                        streamRequestId = nextStreamId,
                        streams = fetchedStreams.orEmpty(),
                        addonSubs = emptyList(),
                        playerCurrentSourceUrl = playerCurrentSourceUrl
                    )
                    return@launch
                }

                val bingeMatch = bingeGroupMatch(
                    streams, watchedCandidates, playerCurrentSourceUrl, enabled = autoplay || autoSelect
                )
                // Priority 2: Remembered source
                val rememberSource = profile?.rememberSourceSelection ?: true
                val preferred = if (rememberSource) sourceSelectionStore.findPreferredStream(nextPlaybackId, streams, exactOnly = true) else null
                // Priority 3: First playable (autoplay or autoSelectSource)
                val adaptive = profile?.sourceSortingEnabled == true && (autoplay || autoSelect) &&
                    streamSortingService.hasStartupHistory()
                val ready = if (autoplay || autoSelect) debridManager.readyHashes() else emptySet()
                // The sources list's sort and limit bind automatic picks too.
                val shown = com.hereliesaz.illumera.data.stream.SourceView.apply(streams)
                val held = shown.firstOrNull { it.infoHash?.lowercase() in ready && isPlayable(it) }
                val streamToPlay = held
                    ?: (if (adaptive || com.hereliesaz.illumera.data.stream.SourceView.field != null) shown.firstOrNull(::isPlayable) else null)
                    ?: bingeMatch?.takeIf { it in shown && resolvePlayableSourceUrl(it) != null }
                    ?: preferred?.takeIf { it in shown && resolvePlayableSourceUrl(it) != null }
                    ?: if (autoplay || autoSelect) {
                        shown.firstOrNull { resolvePlayableSourceUrl(it) != null }
                    } else null
                val nextUrl = streamToPlay?.let(::resolvePlayableSourceUrl)

                if (streamToPlay == null || nextUrl == null) {
                    playbackStatus = null
                    isEpisodeSwitchLoading = false
                    pendingEpisodeSwitch = PendingEpisodeSwitch(
                        playbackId = nextPlaybackId,
                        playbackTitle = nextPlaybackTitle,
                        streamRequestId = nextStreamId,
                        streams = streams,
                        addonSubs = addonSubs,
                        playerCurrentSourceUrl = playerCurrentSourceUrl
                    )
                    return@launch
                }

                // Auto-resolved: keep the guard active through subtitle refinement.
                pendingEpisodeSwitch = null
                switchStep = "opening the source"
                playbackStatus = "Next episode · opening $nextPlaybackTitle"
                // A slow or dead stream must not hand an autoplay viewer a source picker
                // while alternatives remain. Try the preferred source first, then each
                // distinct playable URL in ranked order, waiting for a frame after each.
                awaitingFirstFrameId = nextPlaybackId
                val sourceAttempts = listOf(streamToPlay) + streams.filterNot { it === streamToPlay }
                // Identity includes the URL, file index, addon and request headers.
                // Different files or credentials can share one URL.
                val attemptedSourceIds = mutableSetOf(playerSourceId(streamToPlay) ?: nextUrl)
                firstFrameWatchdog = viewModelScope.launch {
                    var watchedUrl = nextUrl
                    var watchedSourceId = playerSourceId(streamToPlay) ?: nextUrl
                    while (true) {
                        delay(autoplayFirstFrameTimeoutMs(watchedUrl))
                        if (episodeSwitchGeneration != switchGeneration ||
                            awaitingFirstFrameId != nextPlaybackId ||
                            selectedPlaybackId != nextPlaybackId
                        ) break

                        // The player's own source fallback may have started another stream.
                        // Give that stream a full timeout rather than immediately skipping it.
                        val currentSourceId = currentStream?.let(::playerSourceId)
                        if (currentSourceId != null && currentSourceId != watchedSourceId) {
                            watchedSourceId = currentSourceId
                            watchedUrl = currentStream?.let(::resolvePlayableSourceUrl) ?: watchedUrl
                            attemptedSourceIds += currentSourceId
                            continue
                        }
                        onStartupOutcome(watchedSourceId, false)
                        val openedKind = if (watchedUrl?.startsWith("magnet:") == true) "torrent" else "direct link"
                        val openedFrom = currentStream?.addonDisplayName ?: "unknown addon"
                        AppErrors.e(
                            "Autoplay",
                            "Next episode opened ($openedKind from $openedFrom) but drew no frame in " +
                                "${autoplayFirstFrameTimeoutMs(watchedUrl) / 1000}s; url set: ${selectedVideoUrl.isNotBlank()}, " +
                                "torrent: ${torrentProgress?.status ?: "none"}"
                        )
                        val nextAttempt = sourceAttempts.firstNotNullOfOrNull { candidate ->
                            val url = resolvePlayableSourceUrl(candidate) ?: return@firstNotNullOfOrNull null
                            val sourceId = playerSourceId(candidate) ?: return@firstNotNullOfOrNull null
                            if (sourceId in attemptedSourceIds) null else candidate to url
                        }
                        if (nextAttempt == null) {
                            awaitingFirstFrameId = null
                            showSourceList()
                            break
                        }

                        val (retryStream, retryUrl) = nextAttempt
                        watchedUrl = retryUrl
                        watchedSourceId = playerSourceId(retryStream) ?: retryUrl
                        attemptedSourceIds += watchedSourceId
                        playbackStatus = "Next episode · trying another source for $nextPlaybackTitle"
                        openEpisode(
                            playbackId = nextPlaybackId,
                            title = nextPlaybackTitle,
                            url = retryUrl,
                            stream = retryStream,
                            candidates = streams,
                            subtitles = addonSubs,
                            subtitleRequestId = nextStreamId
                        )
                    }
                }
                openEpisode(
                    playbackId = nextPlaybackId,
                    title = nextPlaybackTitle,
                    url = nextUrl,
                    stream = streamToPlay,
                    candidates = streams,
                    subtitles = addonSubs,
                    subtitleRequestId = nextStreamId
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppErrors.e("Autoplay", "Next-episode hand-off failed while $switchStep", e)
                showSourceList()
            }
        }
    }

    /**
     * Normalized cross-provider stream ID, preserving the metadata addon's private
     * episode ID exclusively for that addon when it also offers streams.
     */
    private fun canonicalEpisodeRequestId(episode: MetaVideo): String {
        val imdbEpisode = episode.id.takeIf { Regex("^tt[0-9]+:[0-9]+:[0-9]+$").matches(it) }
        return imdbEpisode ?: canonicalEpisodeStreamId(playbackSeriesId, episode)
    }

    /** The viewer picked [episode] of the playing show from the player's episode list. */
    fun selectEpisode(
        episode: MetaVideo,
        playerCurrentSourceUrl: String?,
        profile: ProfileEntity?,
        positionMs: Long = 0L,
        durationMs: Long? = null
    ) {
        // Guard against a double-tap/rapid re-selection firing a second
        // independent switch while one is already resolving — whichever
        // network call happened to finish last would otherwise win,
        // regardless of which episode the user actually intended last.
        if (isEpisodeSwitchLoading) return
        val epPlaybackId = episodePlaybackId(playbackSeriesId, episode, currentEpisodeList)
        // An explicit selection is a replay even when source selection happens later.
        replayFromBeginningId = epPlaybackId
        val epStreamId = canonicalEpisodeRequestId(episode)
        val epTitle = episodeDisplayTitle(episode)

        // Picking an episode by hand is the viewer's choice, not the queue's.
        queuePlaybackActive = false
        queueWholeShowActive = false
        val autoplay = profile?.autoplayNextEpisode == true
        val autoSelect = profile?.autoSelectSource == true
        val willAutoResolve = autoplay || autoSelect
        beginSwitch()
        leavingPositionMs = positionMs
        leavingDurationMs = durationMs
        isEpisodeSwitchLoading = true
        pendingEpisodeSwitch = if (!willAutoResolve) {
            PendingEpisodeSwitch(
                playbackId = epPlaybackId,
                playbackTitle = epTitle,
                streamRequestId = epStreamId,
                streams = null,
                addonSubs = emptyList(),
                playerCurrentSourceUrl = playerCurrentSourceUrl
            )
        } else {
            null
        }

        val switchGeneration = episodeSwitchGeneration
        episodeSwitchJob = viewModelScope.launch {
            var fetchedStreams: List<Stream>? = null
            try {
                val streamsDeferred = async { requestOrFallback(emptyList()) { addonRepository.getStreams(
                        "series", epStreamId,
                        preferredAddonBaseUrl = recoveredEpisodeAddonBaseUrl,
                        preferredAddonRequestId = episode.id
                    ) } }
                val subtitlesDeferred = async { requestOrFallback(emptyList()) { subtitleRepository.getSubtitles("series", epStreamId) } }

                val rawStreams = streamsDeferred.await()
                val addonSubs = subtitlesDeferred.await()

                val streams = rankStreams(rawStreams, profile)
                fetchedStreams = streams

                if (streams.isEmpty()) {
                    isEpisodeSwitchLoading = false
                    pendingEpisodeSwitch = PendingEpisodeSwitch(
                        playbackId = epPlaybackId,
                        playbackTitle = epTitle,
                        streamRequestId = epStreamId,
                        streams = emptyList(),
                        addonSubs = emptyList(),
                        playerCurrentSourceUrl = playerCurrentSourceUrl
                    )
                    return@launch
                }

                val bingeMatch = bingeGroupMatch(
                    streams, pendingSourceSelection?.candidateStreams, playerCurrentSourceUrl, enabled = autoplay || autoSelect
                )
                // Priority 2: Auto-select first available (only when autoSelectSource is on)
                val adaptive = profile?.sourceSortingEnabled == true && (autoplay || autoSelect) &&
                    streamSortingService.hasStartupHistory()
                val ready = if (autoplay || autoSelect) debridManager.readyHashes() else emptySet()
                // The sources list's sort and limit bind automatic picks too.
                val shown = com.hereliesaz.illumera.data.stream.SourceView.apply(streams)
                val held = shown.firstOrNull { it.infoHash?.lowercase() in ready && isPlayable(it) }
                val streamToPlay = held
                    ?: (if (adaptive || com.hereliesaz.illumera.data.stream.SourceView.field != null) shown.firstOrNull(::isPlayable) else null)
                    ?: bingeMatch?.takeIf { it in shown }
                    ?: if (autoSelect) shown.firstOrNull(::isPlayable) else null
                val epUrl = streamToPlay?.let(::resolvePlayableSourceUrl)

                if (streamToPlay == null || epUrl == null) {
                    isEpisodeSwitchLoading = false
                    pendingEpisodeSwitch = PendingEpisodeSwitch(
                        playbackId = epPlaybackId,
                        playbackTitle = epTitle,
                        streamRequestId = epStreamId,
                        streams = streams,
                        addonSubs = addonSubs,
                        playerCurrentSourceUrl = playerCurrentSourceUrl
                    )
                    return@launch
                }

                // Auto-resolved: keep the guard active through subtitle refinement.
                pendingEpisodeSwitch = null
                settle(
                    PlayerSessionResult(
                        positionMs = leavingPositionMs,
                        durationMs = leavingDurationMs,
                        isCompleted = false,
                        selectedSourceUrl = playerCurrentSourceUrl ?: selectedVideoUrl,
                        selectedAudioTrackId = null,
                        selectedSubtitleTrackId = null
                    ),
                    profile
                )

                replayFromBeginningId = epPlaybackId
                openEpisode(
                    playbackId = epPlaybackId,
                    title = epTitle,
                    url = epUrl,
                    stream = streamToPlay,
                    candidates = streams,
                    subtitles = addonSubs,
                    subtitleRequestId = epStreamId
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                // Same fallback as the autoplay hand-off: offer whatever sources were found.
                AppErrors.e("Episodes", "Episode switch to $epPlaybackId failed", e)
                if (episodeSwitchGeneration == switchGeneration) {
                    pendingEpisodeSwitch = PendingEpisodeSwitch(
                        playbackId = epPlaybackId,
                        playbackTitle = epTitle,
                        streamRequestId = epStreamId,
                        streams = fetchedStreams.orEmpty(),
                        addonSubs = emptyList(),
                        playerCurrentSourceUrl = playerCurrentSourceUrl
                    )
                }
            } finally {
                // Never leave the guard stuck (it blocks every later selectEpisode); a newer
                // switch owns the flag once the generation has moved on.
                if (episodeSwitchGeneration == switchGeneration) isEpisodeSwitchLoading = false
            }
        }
    }

    /** The viewer picked [sourceUrl] from the pending episode switch's source list. */
    fun pickEpisodeSwitchSource(sourceUrl: String, profile: ProfileEntity?) {
        val pending = pendingEpisodeSwitch ?: return
        val streamToPlay = pending.streams?.firstOrNull { resolvePlayableSourceUrl(it) == sourceUrl }
        if (streamToPlay == null) {
            pendingEpisodeSwitch = null
            return
        }

        beginSwitch()
        pendingEpisodeSwitch = null
        isEpisodeSwitchLoading = true
        episodeSwitchJob = viewModelScope.launch {
            // Settle the episode being left at the position it was left at.
            settle(
                PlayerSessionResult(
                    positionMs = leavingPositionMs,
                    durationMs = leavingDurationMs,
                    isCompleted = false,
                    selectedSourceUrl = pending.playerCurrentSourceUrl ?: selectedVideoUrl,
                    selectedAudioTrackId = null,
                    selectedSubtitleTrackId = null
                ),
                profile
            )
            pendingEpisodeSwitch = null
            openEpisode(
                playbackId = pending.playbackId,
                title = pending.playbackTitle,
                url = sourceUrl,
                stream = streamToPlay,
                candidates = pending.streams,
                subtitles = pending.addonSubs,
                subtitleRequestId = pending.streamRequestId
            )
        }
    }

    /** The viewer closed the pending episode switch; a result still on its way is dropped. */
    fun dismissEpisodeSwitch() {
        episodeSwitchGeneration += 1L
        episodeSwitchJob?.cancel()
        episodeSwitchJob = null
        cancelWatchdogs()
        pendingEpisodeSwitch = null
        isEpisodeSwitchLoading = false
    }

    // ---- In the player ----

    /** Subtitles for [source] when the viewer switches to it. */
    suspend fun resolveSourceSubtitles(source: PlayerSourceOption): List<PlayerSubtitleSource> {
        val stream = source.addonStream
        val requestType = stream?.addonRequestType
        val requestId = stream?.addonRequestId
        return if (stream == null || requestType.isNullOrBlank() || requestId.isNullOrBlank()) {
            selectedPlayerSubtitles.toPlayerSubtitleSources()
        } else {
            val addonSubs = subtitleRepository.getSubtitlesForStream(
                type = requestType,
                playbackId = requestId,
                stream = stream
            )
            buildSubtitlePayload(stream, addonSubs).toPlayerSubtitleSources()
        }
    }

    /** The viewer switched to a torrent source; [onReady]/[onError] come from the player. */
    fun selectMagnetSource(
        magnetUrl: String,
        fileIdx: Int,
        fileName: String,
        onReady: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val target = pendingSourceSelection?.candidateStreams
            ?.firstOrNull { resolvePlayableSourceUrl(it) == magnetUrl }
        // The viewer's pick outranks an auto-advance still pending for the source they left.
        fallbackJob?.cancel()
        fallbackJob = null
        if (target != null && target !== currentStream) leaveForViewerPick()
        target?.let { currentStream = it }
        startTorrent(
            magnetUrl, fileIdx, fileName,
            errorContext = "Source switch error",
            onError = onError,
            onReady = onReady
        )
        // The viewer moved on: look at the earlier debrid sources; a ready one waits its turn.
        viewModelScope.launch { holdReadyDebridSource() }
    }

    /**
     * The player switched to [sourceId] on its own (its fallback or the viewer's pick).
     * Match the complete source identity: a URL alone cannot distinguish headers
     * or file indices. A torrent left for a direct source must also stop.
     */
    fun onPlayerSourceChanged(sourceId: String) {
        val stream = pendingSourceSelection?.candidateStreams
            ?.firstOrNull { playerSourceId(it) == sourceId }
            ?: return
        if (stream === currentStream) return
        leaveForViewerPick()
        currentStream = stream
        val sourceUrl = resolvePlayableSourceUrl(stream) ?: return
        // Unconditional: a streaming torrent has already cleared its progress.
        if (!sourceUrl.startsWith("magnet:")) {
            stopTorrent()
            viewModelScope.launch { holdReadyDebridSource() }
        }
    }

    fun onFirstFrame() {
        playbackStatus = null
        awaitingFirstFrameId = null
    }

    /**
     * The player suspects the current source (bogus duration, or a debrid service still
     * downloading it): waits for the debrid download when that is the reason, otherwise
     * falls back to the next ranked source.
     */
    fun onSuspectSource(status: PlaybackDurationStatus, profile: ProfileEntity?) {
        // One fallback at a time; a second signal must not skip a source mid-start.
        fallbackJob?.cancel()
        fallbackJob = viewModelScope.launch {
            val stream = currentStream
            if (status == PlaybackDurationStatus.DEBRID_DOWNLOADING && stream != null) {
                val maxWait = profile?.sourceDebridMaxWaitSeconds ?: 120
                playbackStatus = "Your debrid service is still downloading this · waiting up to ${maxWait}s"
                val wanted = wantedFileFor(stream.behaviorHints?.filename.orEmpty())
                // Tracked like a torrent sent by the app: it can win a race, be raced, and is timed to 100%.
                val attempt = stream.infoHash?.let { newDebridAttempt(stream, it, wanted) }
                if (attempt != null) {
                    debridAttempts.removeAll { it.sameSourceAs(attempt) }
                    debridAttempts += attempt
                    raceEarlierDebridSources(attempt, checkNotNull(currentCoroutineContext()[Job])) { url ->
                        selectedVideoUrl = url
                    }
                }
                val readyUrl = debridManager.awaitPlayableSource(
                    infoHash = stream.infoHash,
                    fileName = stream.behaviorHints?.filename,
                    maxWaitSeconds = maxWait,
                    wanted = wanted
                ) { percent ->
                    torrent.progress = TorrentProgress(
                        "Your debrid service is downloading this", progress = percent / 100f, debrid = true
                    )
                }
                debridRaceJob?.cancel()
                torrent.progress = null
                if (!readyUrl.isNullOrBlank()) {
                    playbackStatus = "Download finished · opening the video"
                    // 100% is the measurement; the placeholder's frames and the file's are not.
                    if (attempt != null) {
                        observeDebridReady(attempt)
                        debridAttempts.remove(attempt)
                    } else {
                        startupAttempt?.let { onStartupOutcome(it.sourceId, true) }
                    }
                    selectedVideoUrl = readyUrl
                    currentStream = stream.copy(url = readyUrl)
                    return@launch
                }
            }
            onStartupTorrentFailed()
            tryNextRankedSource()
        }
    }

    /** Opens the source ranked after the current one, or leaves the player when none is left. */
    internal suspend fun tryNextRankedSource() {
        // An earlier debrid source found ready on the last step has now waited out the source
        // tried after it: it plays before anything further down the list.
        if (playHeldDebridSource()) return
        // Look at every earlier debrid source before the next one is tried; a ready one is only
        // held here and plays once that next source has failed.
        holdReadyDebridSource()
        val pending = pendingSourceSelection
        val candidates = pending?.candidateStreams.orEmpty()
        val current = currentStream
        val currentIndex = candidates.indexOfFirst { candidate ->
            candidate === current || resolvePlayableSourceUrl(candidate) == selectedVideoUrl ||
                (current != null && candidate.infoHash != null && candidate.infoHash == current.infoHash && candidate.addonTransportUrl == current.addonTransportUrl)
        }
        // If currentIndex is -1 (stream not found), drop(0) would wrap back
        // to the first candidate and loop forever. Guard: no stream found = no fallback.
        val nextStream = if (currentIndex < 0) null
        else com.hereliesaz.illumera.data.stream.SourceView.order(candidates)
            .let { shown -> shown.drop(shown.indexOfFirst { it === candidates[currentIndex] } + 1) }
            .filter(com.hereliesaz.illumera.data.stream.SourceView::passes)
            .filterNot { next ->
                viewerLeft.any { it === next } || next.infoHash?.lowercase() in debridManager.removed.value
            }
            .readyFirst(debridManager.readyHashes())
            .firstOrNull(::isPlayable)
        if (nextStream == null) {
            // Nothing left to try first, so a ready earlier debrid source goes now.
            if (playHeldDebridSource()) return
            torrent.announceLastMiss()
            playbackStatus = null
            pendingSourceSelection = null
            navChannel.trySend(PlaybackNav.ReturnFromPlayer())
            return
        }
        val nextPosition = candidates.indexOf(nextStream) + 1
        playbackStatus = "Trying source $nextPosition of ${candidates.size}"

        val nextUrl = resolvePlayableSourceUrl(nextStream)
        if (nextUrl == null) {
            if (playHeldDebridSource()) return
            playbackStatus = null
            navChannel.trySend(PlaybackNav.ReturnFromPlayer())
            return
        }
        openRankedSource(nextStream, nextUrl, candidates)
    }

    /** Opens [stream] (playable at [url]) as the current source of the ranked [candidates]. */
    private fun openRankedSource(stream: Stream, url: String, candidates: List<Stream>) {
        beginStartupAttempt(stream, force = true)
        currentStream = stream
        pendingSourceSelection = PendingSourceSelection(
            playbackId = selectedPlaybackId,
            launchedStream = stream,
            candidateStreams = candidates
        )
        selectedPlayerSources = buildSourcePayload(candidates, stream, streamSortingService.displayOrder(candidates))
        val position = candidates.indexOf(stream) + 1

        val requestType = stream.addonRequestType
        val requestId = stream.addonRequestId
        if (!requestType.isNullOrBlank() && !requestId.isNullOrBlank()) {
            // Opens with the stream's own subtitles; addon matches follow in the background.
            selectedPlayerSubtitles = buildSubtitlePayload(stream, emptyList())
            refineSubtitlesInBackground(requestType, requestId, stream, null)
        }
        playbackStatus = "Opening source $position of ${candidates.size}"

        if (url.startsWith("magnet:")) {
            selectedVideoUrl = ""
            // TorrentProgress(sourceError=true) is the one signal that advances
            // the ranked list, so an error here only logs (and keeps the progress).
            startTorrent(
                url, stream.fileIdx ?: -1, stream.behaviorHints?.filename ?: "",
                errorContext = "Ranked fallback source error",
                clearProgressOnError = false
            )
        } else {
            stopTorrent()
            selectedVideoUrl = url
        }
    }

    /**
     * The viewer pressed Next source while the current one is still being sent to a service or
     * resolved, before the player has a video to switch from. Leaving it is their choice, so it
     * is not brought back on its own.
     */
    fun skipSourceBeforeLoad() {
        startupAttempt = null
        abandonDebridSource(currentStream)
        fallbackJob?.cancel()
        fallbackJob = viewModelScope.launch { tryNextRankedSource() }
    }

    /** The viewer picked [sourceId] from the sources list before the player has a video. */
    fun selectSourceBeforeLoad(sourceId: String) {
        val candidates = pendingSourceSelection?.candidateStreams.orEmpty()
        val stream = candidates.firstOrNull { playerSourceId(it) == sourceId } ?: return
        if (stream === currentStream) return
        val url = resolvePlayableSourceUrl(stream) ?: return
        fallbackJob?.cancel()
        fallbackJob = null
        abandonDebridSource(currentStream)
        openRankedSource(stream, url, candidates)
    }

    /**
     * The viewer left the player. Settles the session's remembered tracks and source, stops
     * the torrent and the session's jobs, then returns to Details. Only an automatic
     * completion can advance the queue; an explicit exit must not silently start the next
     * title merely because the previous one reached the watched threshold.
     */
    fun end(sessionResult: PlayerSessionResult, profile: ProfileEntity?, advanceQueue: Boolean = false) {
        playbackStartGeneration++
        isTrailerLoading = false
        cancelBackgroundWork()
        torrentProgress = null
        playbackStatus = null
        settle(sessionResult, profile)
        stopTorrent()
        if (selectedPlaybackId.startsWith("trailer_")) {
            navChannel.trySend(PlaybackNav.ReturnFromPlayer(trailerEnded = true))
        } else if (advanceQueue && sessionResult.isCompleted && queueManager.state.value.preferences.enabled) {
            val next = queueManager.advanceAfterPlayback(selectedPlaybackId)
            if (next != null) {
                val movieType = if (next.type == "movie") "movie" else "series"
                selectedPlaybackId = next.id
                selectedPlaybackType = movieType
                selectedPlaybackTitle = next.title
                selectedPlaybackPoster = next.poster ?: ""
                queueWholeShowActive = next.wholeShow
                queueStartPending = true
                navChannel.trySend(
                    PlaybackNav.OpenDetails(
                        movieId = next.seriesId ?: next.id,
                        movieType = movieType,
                        title = next.title,
                        poster = next.poster ?: "",
                        queueAutoPlayId = next.id,
                        wholeShow = next.wholeShow
                    )
                )
                viewModelScope.launch(Dispatchers.Main) { queueManager.ensureSuggestions() }
            } else {
                queueWholeShowActive = false
                queuePlaybackActive = false
                navChannel.trySend(PlaybackNav.ReturnFromPlayer())
            }
        } else {
            // Exiting explicitly also retires this queue playback session. A later manual
            // Play is a new session and must not inherit a stale queue autoplay flag.
            queueStartPending = false
            queuePlaybackActive = false
            queueWholeShowActive = false
            navChannel.trySend(PlaybackNav.ReturnFromPlayer())
        }
    }

    // ---- Helpers ----

    private fun settle(result: PlayerSessionResult, profile: ProfileEntity?) {
        // A trailer is not a resumable playback: don't record a resume hint, tracks or a
        // remembered source under its synthetic trailer_ id.
        if (selectedPlaybackId.startsWith("trailer_")) return
        handlePlayerSessionEnd(
            sessionResult = result,
            selectedPlaybackId = selectedPlaybackId,
            playbackTrackSelectionStore = playbackTrackSelectionStore,
            sourceSelectionStore = sourceSelectionStore,
            pendingSourceSelection = pendingSourceSelection,
            onConsumePendingSelection = { pendingSourceSelection = null },
            onResumeHintResolved = {
                detailsResumePlaybackHint = it
                resumeHintOwner = playbackOwnerTag
            },
            rememberSourceSelection = profile?.rememberSourceSelection ?: true
        )
    }

    /** The order the episode-switch picker shows [streams] in; playback keeps the ranked order. */
    fun displayOrder(streams: List<Stream>): List<Stream> = streamSortingService.displayOrder(streams)

    private suspend fun rankStreams(
        rawStreams: List<Stream>,
        profile: ProfileEntity?
    ): List<Stream> {
        if (profile?.sourceSortingEnabled != true) return rawStreams.also { streamSortingService.clearDisplayOrder() }
        // Both autoplay and manually selected episodes can return hundreds of streams.
        // Parse and rank on Default; never compile language regexes on the UI thread.
        return withContext(Dispatchers.Default) {
            val enabledQ = StreamSortingService.parseEnabledQualities(profile.sourceEnabledQualities)
            val excludeP = StreamSortingService.parseExcludePhrases(profile.sourceExcludePhrases)
            val addonOrders = addonRepository.getAddonSortOrders()
            val excludedF = StreamSortingService.parseExcludedFormats(profile.sourceExcludedFormats)
            streamSortingService.sortAndFilter(
                rawStreams, enabledQ, excludeP, addonOrders, profile.sourceSortPrimary,
                profile.sourceMaxSizeGb, excludedF, profile.sourceEpisodeTargetSizeMb,
                profile.sourceMinimumSeeds, profile
            )
        }
    }

    /**
     * Priority 1 of an episode switch: the source of [streams] in the same bingeGroup and
     * addon as the one being watched (the player's current source when it switched).
     */
    private fun bingeGroupMatch(
        streams: List<Stream>,
        watchedCandidates: List<Stream>?,
        playerCurrentSourceUrl: String?,
        enabled: Boolean
    ): Stream? {
        // Resolve the actual stream the user was watching (may differ from initial if they switched sources)
        val actualStream = if (playerCurrentSourceUrl != null) {
            watchedCandidates?.firstOrNull { candidate ->
                resolvePlayableSourceUrl(candidate) == playerCurrentSourceUrl
            } ?: currentStream
        } else currentStream
        val currentBingeGroup = actualStream?.behaviorHints?.bingeGroup
        val currentAddonUrl = actualStream?.addonTransportUrl
        return if (enabled && !currentBingeGroup.isNullOrBlank()) {
            streams.firstOrNull {
                it.behaviorHints?.bingeGroup == currentBingeGroup &&
                    it.addonTransportUrl == currentAddonUrl &&
                    isPlayable(it)
            }
        } else null
    }

    private fun isPlayable(stream: Stream): Boolean =
        !stream.url.isNullOrBlank() || !stream.infoHash.isNullOrBlank()

    private var subtitleRefineJob: Job? = null

    /**
     * Playback never waits for subtitles. It opens with the generic results already in hand,
     * and this asks the addons for matches to the exact file (videoHash/size/filename) in the
     * background; the player adds whatever arrives while the stream keeps playing.
     */
    private fun refineSubtitlesInBackground(
        type: String,
        requestId: String,
        stream: Stream,
        generic: List<AddonSubtitle>?
    ) {
        subtitleRefineJob?.cancel()
        val playbackId = selectedPlaybackId
        subtitleRefineJob = viewModelScope.launch {
            val refined = subtitleRepository.getSubtitlesForStream(
                type = type,
                playbackId = requestId,
                stream = stream,
                fallback = generic
            )
            if (selectedPlaybackId != playbackId || currentStream != stream) return@launch
            selectedPlayerSubtitles = buildSubtitlePayload(stream, refined)
        }
    }

    /** Puts a resolved episode on screen; the player recomposes on the new id and url. */
    private fun openEpisode(
        playbackId: String,
        title: String,
        url: String,
        stream: Stream,
        candidates: List<Stream>,
        subtitles: List<AddonSubtitle>,
        subtitleRequestId: String
    ) {
        // A debrid wait or ranked fallback for the episode being left must not land on this one.
        fallbackJob?.cancel()
        fallbackJob = null
        forgetDebridAttempts()
        val subtitlePayload = buildSubtitlePayload(stream, subtitles)
        val sourcePayload = buildSourcePayload(candidates, stream, streamSortingService.displayOrder(candidates))
        pendingSourceSelection = PendingSourceSelection(
            playbackId = playbackId,
            launchedStream = stream,
            candidateStreams = candidates
        )
        beginStartupAttempt(stream, force = true)
        currentStream = stream
        isEpisodeSwitchLoading = false

        if (url.startsWith("magnet:")) {
            // Drop the previous episode's URL so it doesn't replay under the new title.
            selectedVideoUrl = ""
            selectedPlaybackId = playbackId
            selectedPlaybackType = "series"
            selectedPlaybackTitle = title
            selectedPlayerSubtitles = subtitlePayload
            selectedPlayerSources = sourcePayload
            startTorrent(url, stream.fileIdx ?: -1, stream.behaviorHints?.filename ?: "")
        } else {
            stopTorrent()
            selectedPlaybackId = playbackId
            selectedPlaybackType = "series"
            selectedPlaybackTitle = title
            selectedPlayerSubtitles = subtitlePayload
            selectedPlayerSources = sourcePayload
            selectedVideoUrl = url
        }
        // Empty means none were fetched yet: let the refinement fetch the generic list too.
        refineSubtitlesInBackground("series", subtitleRequestId, stream, subtitles.ifEmpty { null })
    }

    /** A new hand-off supersedes the running one: its job and watchdogs stop, its late results are dropped. */
    private fun beginSwitch() {
        episodeSwitchJob?.cancel()
        episodeSwitchGeneration += 1L
        cancelWatchdogs()
    }

    private fun cancelWatchdogs() {
        stallWatchdog?.cancel()
        stallWatchdog = null
        firstFrameWatchdog?.cancel()
        firstFrameWatchdog = null
    }

    /**
     * Stops the episode switch, its watchdogs and the source fallback when the player
     * closes, and drops what they would have settled, so the next playback doesn't wait on
     * them or get switched by a result that arrives after the viewer left.
     */
    private fun cancelBackgroundWork() {
        startupAttempt = null
        episodeSwitchGeneration += 1L
        episodeSwitchJob?.cancel()
        episodeSwitchJob = null
        cancelWatchdogs()
        fallbackJob?.cancel()
        fallbackJob = null
        forgetDebridAttempts()
        if (pendingEpisodeSwitch?.streams == null) pendingEpisodeSwitch = null
        isEpisodeSwitchLoading = false
        awaitingFirstFrameId = null
    }

    override fun onCleared() {
        startupAttempt = null
        torrent.release()
    }

    // SavedStateHandle.get returns T?; a key that is present holds a T (possibly null for a nullable T).
    @Suppress("UNCHECKED_CAST")
    private fun <T> saved(key: String, default: T): ReadWriteProperty<Any?, T> =
        object : ReadWriteProperty<Any?, T> {
            private val state = mutableStateOf(
                if (savedStateHandle.contains(key)) savedStateHandle.get<T>(key) as T else default
            )

            override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
                state.value = value
                savedStateHandle[key] = value
            }
        }
}
