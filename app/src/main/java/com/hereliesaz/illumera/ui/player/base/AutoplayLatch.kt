package com.hereliesaz.illumera.ui.player.base

/** How long a hand-off may show no sign of life (loading or a source list) before it counts as failed. */
internal const val AUTOPLAY_HAND_OFF_TIMEOUT_MS = 8_000L

/** Hand-offs retried for one episode before the latch stays set (the viewer has the Next button). */
internal const val AUTOPLAY_MAX_HAND_OFF_ATTEMPTS = 3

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

/** A stall or buffering state is not completion; automatic hand-off requires ENDED. */
internal fun autoplayMayFireOnEnded(
    isEnded: Boolean,
    autoplayEnabled: Boolean,
    hasNextEpisode: Boolean,
    cancelled: Boolean,
    fired: Boolean,
    hasError: Boolean
): Boolean = isEnded && autoplayMayFire(autoplayEnabled, hasNextEpisode, cancelled, fired, hasError)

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
