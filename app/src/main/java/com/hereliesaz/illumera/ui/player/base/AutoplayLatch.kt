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

/**
 * Whether playback is stuck at the very end without reporting ENDED: the playhead is within
 * [END_WINDOW_STALL_POSITION_MS] of the duration, or it has buffered [END_WINDOW_BUFFERING_STALL_MS]
 * inside the final stretch (a stream whose last bytes never arrive).
 */
internal fun isEndWindowStalled(
    positionMs: Long,
    durationMs: Long,
    isBuffering: Boolean,
    bufferingForMs: Long
): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    if (positionMs >= durationMs - END_WINDOW_STALL_POSITION_MS) return true
    return isBuffering && bufferingForMs >= END_WINDOW_BUFFERING_STALL_MS &&
        isWithinEndWindow(positionMs, durationMs)
}
