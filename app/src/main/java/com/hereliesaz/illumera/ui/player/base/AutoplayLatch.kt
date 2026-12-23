package com.hereliesaz.illumera.ui.player.base

/** How long a hand-off may show no sign of life (loading or a source list) before it counts as failed. */
internal const val AUTOPLAY_HAND_OFF_TIMEOUT_MS = 8_000L

/** Hand-offs retried for one episode before the latch stays set (the viewer has the Next button). */
internal const val AUTOPLAY_MAX_HAND_OFF_ATTEMPTS = 3

/** Within this far of the end the playhead counts as the end, even if the player never says ENDED. */
internal const val END_WINDOW_STALL_POSITION_MS = 2_000L

/** Buffering this long inside the end window means the last bytes will not arrive. */
internal const val END_WINDOW_BUFFERING_STALL_MS = 15_000L

/**
 * Whether the autoplay latch set by a hand-off should be released: the hand-off was fired but
 * nothing took it up (no loading, no source list), so the next episode would never start.
 */
internal fun autoplayLatchShouldReset(
    fired: Boolean,
    handOffInProgress: Boolean,
    attempts: Int
): Boolean = fired && !handOffInProgress && attempts < AUTOPLAY_MAX_HAND_OFF_ATTEMPTS

/** The playhead must hold still this long, while wanting to play, before the end counts as a stall. */
internal const val END_WINDOW_NO_PROGRESS_MS = 3_000L

/**
 * Whether playback is stuck at the very end without reporting ENDED. Healthy playback, a pause and
 * a seek inside the last [END_WINDOW_STALL_POSITION_MS] are not stalls: the viewer wants to play
 * ([playWhenReady]), the player is not playing, and the playhead has not moved for
 * [END_WINDOW_NO_PROGRESS_MS]. Or it has buffered [END_WINDOW_BUFFERING_STALL_MS] inside the final
 * stretch (a stream whose last bytes never arrive).
 */
internal fun isEndWindowStalled(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playWhenReady: Boolean,
    isBuffering: Boolean,
    bufferingForMs: Long,
    noProgressForMs: Long
): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    if (isBuffering && bufferingForMs >= END_WINDOW_BUFFERING_STALL_MS &&
        isWithinEndWindow(positionMs, durationMs)
    ) return true
    return positionMs >= durationMs - END_WINDOW_STALL_POSITION_MS &&
        playWhenReady && !isPlaying && noProgressForMs >= END_WINDOW_NO_PROGRESS_MS
}

/**
 * Whether the end of an episode may fire the next-episode hand-off. A viewer who backed out of or
 * dismissed the hand-off ([cancelled]) must not have it fired again by the ENDED / stall effects
 * until the episode changes.
 */
internal fun autoplayMayFire(
    autoplayEnabled: Boolean,
    hasNextEpisode: Boolean,
    cancelled: Boolean,
    fired: Boolean,
    hasError: Boolean
): Boolean = autoplayEnabled && hasNextEpisode && !cancelled && !fired && !hasError

/** Tracks how long the playhead has held still across polls. */
internal class PositionProgressTracker {
    private var lastPosition = -1L
    private var stillSinceMs = 0L

    /** Feeds one poll; returns how long (ms) the position has been unchanged as of [nowMs]. */
    fun poll(positionMs: Long, nowMs: Long): Long {
        if (positionMs != lastPosition) {
            lastPosition = positionMs
            stillSinceMs = nowMs
        }
        return nowMs - stillSinceMs
    }
}

/**
 * Whether the "end already handed off" mark may clear: the player has left the end of the media
 * (a new load resets duration to 0 and the playhead to 0), so the next end is a new one.
 */
internal fun endConsumedShouldReset(isEnded: Boolean, positionMs: Long, durationMs: Long): Boolean =
    !isEnded && !isWithinEndWindow(positionMs, durationMs)


/** A near-end countdown may only use progress from media that is actually ready and rendered. */
internal fun mayStartAutoplayCountdown(isReady: Boolean, hasRenderedFirstFrame: Boolean): Boolean =
    isReady && hasRenderedFirstFrame


/** True only while callbacks belong to the currently requested media load. */
internal fun isCurrentPlaybackLoad(startupPreparedToken: Long?, loadToken: Long): Boolean =
    startupPreparedToken == loadToken
