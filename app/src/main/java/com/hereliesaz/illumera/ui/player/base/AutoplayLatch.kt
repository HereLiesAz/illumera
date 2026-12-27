package com.hereliesaz.illumera.ui.player.base

import com.hereliesaz.illumera.ui.player.resumePositionFor

/** How long a hand-off may show no sign of life (loading or a source list) before it counts as failed. */
internal const val AUTOPLAY_HAND_OFF_TIMEOUT_MS = 8_000L

/** Hand-offs retried for one episode before the latch stays set (the viewer has the Next button). */
internal const val AUTOPLAY_MAX_HAND_OFF_ATTEMPTS = 3

/** The playhead must be this close to the reported duration before a terminal stall can recover. */
internal const val END_WINDOW_STALL_POSITION_MS = 2_000L

/** The playhead must hold still this long, while playback is requested, before recovery. */
internal const val END_WINDOW_NO_PROGRESS_MS = 3_000L

internal fun autoplayLatchShouldReset(
    fired: Boolean,
    handOffInProgress: Boolean,
    attempts: Int
): Boolean = fired && !handOffInProgress && attempts < AUTOPLAY_MAX_HAND_OFF_ATTEMPTS

/**
 * A missing ENDED callback may be recovered only when the playhead is at the actual terminal
 * boundary, playback is still requested, the player is not advancing, and that has persisted.
 * Buffering earlier in the final minute is not evidence of completion.
 */
internal fun isEndWindowStalled(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playWhenReady: Boolean,
    noProgressForMs: Long
): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    return positionMs >= durationMs - END_WINDOW_STALL_POSITION_MS &&
        playWhenReady && !isPlaying && noProgressForMs >= END_WINDOW_NO_PROGRESS_MS
}

internal fun autoplayMayFire(
    autoplayEnabled: Boolean,
    hasNextEpisode: Boolean,
    cancelled: Boolean,
    fired: Boolean,
    hasError: Boolean
): Boolean = autoplayEnabled && hasNextEpisode && !cancelled && !fired && !hasError

internal class PositionProgressTracker {
    private var lastPosition = -1L
    private var stillSinceMs = 0L

    fun poll(positionMs: Long, nowMs: Long): Long {
        if (positionMs != lastPosition) {
            lastPosition = positionMs
            stillSinceMs = nowMs
        }
        return nowMs - stillSinceMs
    }
}

/** A hand-off mark clears only after the player has left the end of the current media. */
internal fun endConsumedShouldReset(
    isEnded: Boolean,
    positionMs: Long,
    durationMs: Long,
    handOffPending: Boolean = false
): Boolean =
    // While the next episode is being found, the old one plays on, far from its end. Re-arming
    // then let its ENDED fire a second hand-off that skipped the episode just opened.
    !handOffPending && !isEnded && !isWithinEndWindow(positionMs, durationMs)

/**
 * The player still holds the previous video: the session has moved on but the new one is not
 * loaded yet. Nothing the player reports then may hand off again.
 */
internal fun holdsPreviousVideo(loadedUrl: String?, videoUrl: String): Boolean =
    loadedUrl != null && loadedUrl != videoUrl

internal fun mayStartAutoplayCountdown(isReady: Boolean, hasRenderedFirstFrame: Boolean): Boolean =
    isReady && hasRenderedFirstFrame

internal fun isCurrentPlaybackLoad(startupPreparedToken: Long?, loadToken: Long): Boolean =
    startupPreparedToken == loadToken

/**
 * Where to seek once the file is ready. A saved resume point is checked against the file's real
 * length: it may have been estimated from a percentage and a listed runtime (Trakt), or saved from
 * a longer cut, and seeking to the end plays seconds, ends, and autoplay skips the episode.
 * A position carried across a source switch is where the viewer is, and is kept.
 */
internal fun startPositionOnReady(pendingMs: Long, savedResumeMs: Long, durationMs: Long): Long =
    if (pendingMs == savedResumeMs) resumePositionFor(pendingMs, durationMs) else pendingMs
