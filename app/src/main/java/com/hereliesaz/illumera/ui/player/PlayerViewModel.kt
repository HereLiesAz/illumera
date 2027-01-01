package com.hereliesaz.illumera.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hereliesaz.illumera.data.auth.StremioLibrarySyncManager
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.MIN_CONFIRMED_PLAYBACK_MS
import com.hereliesaz.illumera.data.wutch.WutchManager
import com.hereliesaz.illumera.data.player.PlayerInfoPreference
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.repository.AddonEventDispatcher
import com.hereliesaz.illumera.data.trakt.TraktScrobbleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import javax.inject.Inject

private const val DEFAULT_WATCHED_THRESHOLD = 0.85
private const val NEAR_END_MS = 30_000L
private const val DEBRID_DOWNLOADING_MS = 30_000L
private const val DEBRID_REMOVED_MS = 120_000L
private const val PLACEHOLDER_TOLERANCE_MS = 8_000L

enum class PlaybackDurationStatus {
    NORMAL,
    DEBRID_DOWNLOADING,
    DEBRID_REMOVED,
    IMPLAUSIBLY_SHORT,
    SOURCE_ERROR
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val dao: AddonDao,
    private val traktScrobbleManager: TraktScrobbleManager,
    private val wutchManager: WutchManager,
    private val stremioLibrarySyncManager: StremioLibrarySyncManager,
    private val profileConfigurationManager: ProfileConfigurationManager,
    // Addon `player` event resource (Stremio protocol), sent alongside Trakt scrobbles.
    private val addonEvents: AddonEventDispatcher,
    // Whether the info panel shows with the controls; one setting for every video.
    private val playerInfoPreference: PlayerInfoPreference
) : ViewModel() {

    val infoPanelEnabled: StateFlow<Boolean> get() = playerInfoPreference.enabled

    fun setInfoPanelEnabled(enabled: Boolean) = playerInfoPreference.setEnabled(enabled)

    // Where saves and scrobbles run; tests swap in a virtual-time dispatcher.
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    /**
     * Runs [block] off the main thread, detached from [viewModelScope]'s cancellation. This
     * ViewModel belongs to the player entry and is cleared the moment the player leaves the
     * back stack, which is exactly when the final progress save and scrobble are sent.
     */
    private fun launchDetached(block: suspend () -> Unit) {
        viewModelScope.launch(ioDispatcher + NonCancellable) { block() }
    }

    // Scrobbles run one at a time in the order they were sent, so an episode switch's
    // stop(old) always reaches Trakt before start(new) (parallel requests could land in
    // either order and leave Trakt showing the wrong item as playing). The worker is
    // detached like launchDetached, so scrobbles sent while or after the entry is cleared
    // still go out; it is started lazily so it picks up the current ioDispatcher.
    private val scrobbleQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var scrobbleWorker: Job? = null

    private fun enqueueScrobble(block: suspend () -> Unit) {
        scrobbleQueue.trySend(block)
        if (scrobbleWorker == null) {
            scrobbleWorker = viewModelScope.launch(ioDispatcher + NonCancellable) {
                for (task in scrobbleQueue) {
                    try {
                        task()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        com.hereliesaz.illumera.crash.AppErrors.w("PlayerViewModel", "Scrobble failed", e)
                    }
                }
            }
        }
    }

    val watchedThreshold: StateFlow<Double> = profileConfigurationManager.activeProfileId
        .flatMapLatest { profileId ->
            if (profileId == null) {
                flowOf(DEFAULT_WATCHED_THRESHOLD)
            } else {
                dao.getProfileFlow(profileId).map { profile ->
                    (profile?.watchedThreshold ?: 85).coerceIn(50, 99) / 100.0
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DEFAULT_WATCHED_THRESHOLD
        )

    fun classifyDuration(mediaType: String, durationMs: Long): PlaybackDurationStatus {
        if (durationMs <= 0L) return PlaybackDurationStatus.NORMAL
        val type = mediaType.lowercase()
        if (type != "movie" && type != "series" && type != "tv" && type != "episode") {
            return PlaybackDurationStatus.NORMAL
        }
        if (abs(durationMs - DEBRID_DOWNLOADING_MS) <= PLACEHOLDER_TOLERANCE_MS) {
            return PlaybackDurationStatus.DEBRID_DOWNLOADING
        }
        if (abs(durationMs - DEBRID_REMOVED_MS) <= PLACEHOLDER_TOLERANCE_MS) {
            return PlaybackDurationStatus.DEBRID_REMOVED
        }

        // Baselines mirror the user's source-size preferences: about 30 minutes for an
        // episode and about 90 minutes for a full-length movie. Only absurdly short media
        // (<5% of that expected runtime) is rejected, so legitimate short-form material
        // is not casually murdered by a heuristic with a clipboard.
        val expectedMs = if (type == "movie") 90L * 60_000L else 30L * 60_000L
        return if (durationMs < expectedMs / 20L) {
            PlaybackDurationStatus.IMPLAUSIBLY_SHORT
        } else {
            PlaybackDurationStatus.NORMAL
        }
    }

    /**
     * Whether playback may move to the next episode by itself. A clip that is not the episode
     * (a debrid service's "still downloading" video, a dead link's notice) ends like any other
     * video, and that end must not count as having watched the episode.
     */
    fun mayAutoplayNext(enabled: Boolean, mediaType: String, durationMs: Long): Boolean =
        enabled && classifyDuration(mediaType, durationMs) == PlaybackDurationStatus.NORMAL

    fun isCompleted(positionMs: Long, durationMs: Long, mediaType: String = ""): Boolean {
        if (durationMs <= 0L) return false
        if (mediaType.isNotBlank() && classifyDuration(mediaType, durationMs) != PlaybackDurationStatus.NORMAL) return false
        val remaining = durationMs - positionMs
        val completionRatio = positionMs.toDouble() / durationMs.toDouble()
        return completionRatio >= watchedThreshold.value || remaining <= NEAR_END_MS
    }

    fun saveProgress(
        id: String,
        type: String,
        title: String,
        poster: String?,
        position: Long,
        duration: Long?,
        seriesId: String? = null
    ) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        launchDetached {
            val saved = persistProgressForProfile(
                ownerProfileId = ownerProfileId,
                id = id,
                type = type,
                title = title,
                poster = poster,
                position = position,
                duration = duration,
                seriesId = seriesId
            )

            if (
                saved &&
                profileConfigurationManager.activeProfileId.value == ownerProfileId
            ) {
                // A completed play is pushed to the Stremio account at once, past the 60 s throttle.
                val completed = duration != null && isCompleted(position, duration, type)
                stremioLibrarySyncManager.syncLibrary(force = completed)
            }
        }
    }

    internal suspend fun persistProgressForProfile(
        ownerProfileId: Int,
        id: String,
        type: String,
        title: String,
        poster: String?,
        position: Long,
        duration: Long?,
        seriesId: String? = null
    ): Boolean {
        if (id.startsWith("trailer_") || id.startsWith("debrid_")) return false
        if (duration != null && classifyDuration(type, duration) != PlaybackDurationStatus.NORMAL) return false
        val safePosition = position.coerceAtLeast(0L)
        if (safePosition < MIN_CONFIRMED_PLAYBACK_MS) return false

        return try {
            profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
                val existing = dao.getHistoryItem(id)
                val safeDuration = (duration ?: existing?.duration ?: safePosition).coerceAtLeast(safePosition)
                if (classifyDuration(type, safeDuration) != PlaybackDurationStatus.NORMAL) {
                    return@withActiveProfileRuntime false
                }

                val completed = isCompleted(safePosition, safeDuration, type)
                if (completed) com.hereliesaz.illumera.data.torrent.DeviceDownloads.onWatched?.invoke()
                // Watched is monotonic: a rewatch (or a partial replay) never clears it. Only an
                // explicit "Mark unwatched" does.
                val watchedNow = completed || existing?.watched == true
                val finalPosition = when {
                    completed -> safeDuration
                    // Replaying a watched title: keep the replay position for resume, it
                    // doesn't change the watched flag.
                    else -> safePosition
                }

                val entry = WatchHistoryEntity(
                    id = id,
                    title = title,
                    poster = poster ?: existing?.poster,
                    background = existing?.background,
                    logo = existing?.logo,
                    seriesId = seriesId ?: existing?.seriesId,
                    position = finalPosition,
                    duration = safeDuration,
                    lastWatched = System.currentTimeMillis(),
                    type = type.ifBlank { "movie" },
                    watched = watchedNow,
                    scrobbled = existing?.scrobbled ?: traktScrobbleManager.isScrobbled(id)
                )
                dao.upsertHistory(entry)
                true
            }
        } catch (_: CancellationException) {
            false
        }
    }

    fun scrobbleStart(id: String, type: String, positionMs: Long, durationMs: Long) {
        if (classifyDuration(type, durationMs) != PlaybackDurationStatus.NORMAL) return
        addonEvents.player(type, id, AddonEventDispatcher.PlayerAction.START, positionMs, durationMs)
        enqueueScrobble {
            traktScrobbleManager.scrobbleStart(id, type, positionMs, durationMs)
        }
    }

    fun scrobblePause(id: String, type: String, positionMs: Long, durationMs: Long, force: Boolean = false) {
        if (classifyDuration(type, durationMs) != PlaybackDurationStatus.NORMAL) return
        addonEvents.player(type, id, AddonEventDispatcher.PlayerAction.PAUSE, positionMs, durationMs)
        enqueueScrobble {
            traktScrobbleManager.scrobblePause(id, type, positionMs, durationMs, force = force)
            wutchManager.onPlayback(id, positionMs, finished = false)
        }
    }

    fun scrobbleStop(id: String, type: String, positionMs: Long, durationMs: Long) {
        if (classifyDuration(type, durationMs) != PlaybackDurationStatus.NORMAL) return
        addonEvents.player(type, id, AddonEventDispatcher.PlayerAction.STOP, positionMs, durationMs)
        enqueueScrobble {
            val finished = isCompleted(positionMs, durationMs, type)
            traktScrobbleManager.scrobbleStop(id, type, positionMs, durationMs, completed = finished)
            wutchManager.onPlayback(id, positionMs, finished = finished)
        }
    }

    /** Saves subtitle style changed in the player as the active profile's setting. */
    fun saveSubtitleStyle(size: Int, offset: Int, textColor: Int, backgroundColor: Int) {
        val profileId = profileConfigurationManager.activeProfileId.value ?: return
        viewModelScope.launch(ioDispatcher) {
            val profile = dao.getProfileById(profileId) ?: return@launch
            val updated = profile.copy(
                subtitleSize = size,
                subtitleOffset = offset,
                subtitleTextColor = textColor.toLong() and 0xFFFFFFFFL, // ARGB as stored by Settings, not sign-extended
                subtitleBackgroundColor = backgroundColor.toLong() and 0xFFFFFFFFL
            )
            if (updated != profile) dao.updateProfile(updated)
        }
    }

    suspend fun getResumePosition(id: String): Long {
        return withContext(Dispatchers.IO) {
            val item = dao.getHistoryItem(id)
            if (item == null || item.watched) 0L
            else resumePositionFor(item.position, item.duration)
        }
    }
}

/**
 * Where to resume a title saved at [positionMs] of [durationMs]. A position at or near the end
 * (the last ~5 minutes, at most a tenth of a short title) starts over instead: resuming there
 * played a few seconds, ended at once and made autoplay skip a title the viewer was rewatching.
 */
internal fun resumePositionFor(positionMs: Long, durationMs: Long?): Long {
    if (positionMs <= 0L) return 0L
    val duration = durationMs?.takeIf { it > 0L } ?: return positionMs
    val endWindowMs = minOf(5 * 60_000L, duration / 10)
    return if (positionMs >= duration - endWindowMs) 0L else positionMs
}
