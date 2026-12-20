package com.hereliesaz.illumera.domain

import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import java.net.URLEncoder

/**
 * Stable tracking ID for watch history.
 *
 * Normal episodes retain the legacy seriesId:season:episode shape. If an addon
 * exposes multiple distinct video variants for the same season/episode, append
 * an encoded variant segment before the numeric suffix so each cut keeps its own
 * progress while prefix queries and season/episode parsers remain compatible.
 */
fun episodePlaybackId(
    seriesId: String,
    episode: MetaVideo,
    siblings: List<MetaVideo>? = null
): String {
    val duplicateCount = siblings.orEmpty().count {
        it.season == episode.season && it.episode == episode.episode
    }
    return episodePlaybackId(seriesId, episode, duplicateCount)
}

/** [episodePlaybackId] when the number of episodes sharing its season/episode is known. */
private fun episodePlaybackId(seriesId: String, episode: MetaVideo, duplicateCount: Int): String {
    val base = "$seriesId:${episode.season}:${episode.episode}"
    if (duplicateCount <= 1) return base

    val variantSource = episode.id.trim().takeIf { it.isNotEmpty() }
        ?: episode.title.trim().takeIf { it.isNotEmpty() }
        ?: return base
    val encodedVariant = URLEncoder.encode(variantSource, Charsets.UTF_8.name())
        .replace("+", "%20")
    return "$seriesId:variant=$encodedVariant:${episode.season}:${episode.episode}"
}

/**
 * Canonical cross-addon stream ID. This is deliberately independent of the
 * origin addon's private episode.id.
 */
fun canonicalEpisodeStreamId(seriesId: String, episode: MetaVideo): String {
    return "$seriesId:${episode.season}:${episode.episode}"
}

/**
 * Origin-addon stream fetch ID. Uses the addon's original episode.id for that
 * addon's endpoint, falling back to the canonical constructed format.
 */
fun episodeStreamId(seriesId: String, episode: MetaVideo): String {
    return episode.id.ifBlank { canonicalEpisodeStreamId(seriesId, episode) }
}

fun episodeDisplayTitle(episode: MetaVideo): String {
    val season = episode.season.takeIf { it > 0 } ?: 1
    val number = episode.episode.takeIf { it > 0 } ?: 1
    return "S${season}:E${number} - ${episode.title}"
}

/**
 * Whether an episode's release date has passed (or is unknown, which is
 * treated as aired — matches the existing next-up/continue-watching gates
 * elsewhere in the app). Compares plain YYYY-MM-DD date strings lexically,
 * against the device's local date.
 */
fun MetaVideo.hasAired(): Boolean =
    hasAired(java.time.LocalDate.now(java.time.ZoneOffset.UTC))

/**
 * [hasAired] against an explicit UTC [todayUtc]. Addons publish release dates in UTC (often
 * midnight), so a viewer west of Greenwich would otherwise see tonight's episode as unaired;
 * a one-day grace covers every time zone.
 */
fun MetaVideo.hasAired(todayUtc: java.time.LocalDate): Boolean {
    val releaseDate = released?.take(10)?.takeIf { it.isNotBlank() } ?: return true
    val parsed = try {
        java.time.LocalDate.parse(releaseDate)
    } catch (_: java.time.format.DateTimeParseException) {
        // An unparseable date must not strand autoplay: treat it as aired.
        return true
    }
    return !parsed.isAfter(todayUtc.plusDays(1))
}

fun findNextEpisode(
    seriesId: String,
    currentPlaybackId: String,
    episodes: List<MetaVideo>
): MetaVideo? {
    if (episodes.isEmpty()) return null
    // Only consider regular episodes (season > 0 and episode > 0)
    val regular = episodes.filter { it.season > 0 && it.episode > 0 }
    if (regular.isEmpty()) return null
    val sorted = regular.sortedWith(
        compareBy<MetaVideo> { it.season }
            .thenBy { it.episode }
    )
    // Count each season/episode's variants once: recounting them per episode made this
    // quadratic, and on a long show it held the main thread past the ANR limit.
    val duplicates = episodes.groupingBy { it.season to it.episode }.eachCount()
    var currentIndex = sorted.indexOfFirst {
        episodePlaybackId(seriesId, it, duplicates[it.season to it.episode] ?: 0) == currentPlaybackId
    }
    // Fallback: match by season/episode numbers for old-format playback IDs
    if (currentIndex < 0) {
        val parts = currentPlaybackId.split(":")
        if (parts.size >= 3) {
            val s = parts[parts.lastIndex - 1].toIntOrNull()
            val e = parts.last().toIntOrNull()
            if (s != null && e != null) {
                currentIndex = sorted.indexOfFirst { it.season == s && it.episode == e }
            }
        }
    }
    if (currentIndex < 0) return null
    val current = sorted[currentIndex]
    // The next episode number, not another version of this one: a show listing two cuts of
    // an episode sorted them side by side, and autoplay replayed the episode as its "next".
    val nextIndex = (currentIndex + 1..sorted.lastIndex).firstOrNull {
        sorted[it].season != current.season || sorted[it].episode != current.episode
    } ?: return null
    val next = sorted[nextIndex]
    // Never autoplay into an episode that hasn't been released yet.
    if (!next.hasAired()) return null
    // An undated episode counts as aired only when the dates around it say so: the show has
    // no dates at all, or a later episode has already aired. An announced episode past the
    // newest aired one often has no date yet; treating it as aired autoplayed into it and
    // picked up whatever sources matched its number.
    if (next.released.isNullOrBlank()) {
        val showHasDates = regular.any { !it.released.isNullOrBlank() }
        val laterEpisodeAired = sorted.drop(nextIndex + 1).any { !it.released.isNullOrBlank() && it.hasAired() }
        if (showHasDates && !laterEpisodeAired) return null
    }
    return next
}
