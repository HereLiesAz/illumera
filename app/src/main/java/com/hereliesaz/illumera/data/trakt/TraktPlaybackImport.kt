package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.model.MIN_CONFIRMED_PLAYBACK_MS
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.trakt.TraktPlaybackItem

/** A Trakt `sync/playback` entry converted to a local history row, with every id it may live under. */
internal data class TraktPlaybackEntry(val localIds: List<String>, val entity: WatchHistoryEntity)

/** Past this Trakt percentage an unfinished entry is effectively finished; it is not offered to resume. */
internal const val PLAYBACK_IMPORT_MAX_PERCENT = 95f

/**
 * Converts Trakt's `progress` (percent, 0-100) and `runtime` (minutes) to milliseconds, or null when
 * either is missing/implausible or the result would not count as a play (under the 5 s floor) or is
 * already finished. Trakt reports no duration of its own; without a runtime nothing is invented.
 */
internal fun traktPlaybackPosition(progressPercent: Float, runtimeMinutes: Int?): Pair<Long, Long>? {
    val runtime = runtimeMinutes?.takeIf { it > 0 } ?: return null
    if (progressPercent.isNaN() || progressPercent <= 0f || progressPercent >= PLAYBACK_IMPORT_MAX_PERCENT) return null
    val duration = runtime * 60_000L
    val position = (duration * (progressPercent / 100.0)).toLong()
    if (position < MIN_CONFIRMED_PLAYBACK_MS) return null
    return position to duration
}

/** Builds the local row for [item], or null when it carries no usable id, runtime or position. */
internal fun traktPlaybackEntry(item: TraktPlaybackItem, pausedAtMs: Long): TraktPlaybackEntry? {
    when (item.type) {
        "movie" -> {
            val movie = item.movie ?: return null
            val ids = localIdsFor(movie.ids)
            val id = ids.firstOrNull() ?: return null
            val (position, duration) = traktPlaybackPosition(item.progress, movie.runtime) ?: return null
            return TraktPlaybackEntry(
                ids,
                WatchHistoryEntity(
                    id = id, title = movie.title ?: "Unknown", poster = null,
                    position = position, duration = duration, lastWatched = pausedAtMs,
                    type = "movie", watched = false, scrobbled = true
                )
            )
        }
        "episode" -> {
            val show = item.show ?: return null
            val ep = item.episode ?: return null
            val showIds = localIdsFor(show.ids)
            val showId = showIds.firstOrNull() ?: return null
            val (position, duration) = traktPlaybackPosition(item.progress, ep.runtime) ?: return null
            return TraktPlaybackEntry(
                showIds.map { "$it:${ep.season}:${ep.number}" },
                WatchHistoryEntity(
                    id = "$showId:${ep.season}:${ep.number}",
                    title = "S${ep.season}:E${ep.number} - ${show.title ?: "Unknown"}",
                    poster = null, seriesId = showId,
                    position = position, duration = duration, lastWatched = pausedAtMs,
                    type = "series", watched = false, scrobbled = true
                )
            )
        }
        else -> return null
    }
}

/**
 * Rows to write for playback started on another device. Never destructive:
 * - an id being deleted/dismissed here ([blocked]), or unwatched here after the remote pause
 *   ([tombstones], id to deletedAt), is skipped;
 * - an existing watched row is left alone (watched is monotonic);
 * - an existing row touched here at or after the remote pause keeps its own position;
 * - otherwise the remote position replaces the older local one.
 */
internal fun mergeTraktPlayback(
    local: List<WatchHistoryEntity>,
    incoming: List<TraktPlaybackEntry>,
    blocked: Set<String>,
    tombstones: Map<String, Long>
): List<WatchHistoryEntity> {
    val byId = HashMap<String, WatchHistoryEntity>(local.size)
    for (row in local) {
        val key = normalizePlaybackId(row.id)
        if (row.id == key || key !in byId) byId[key] = row
    }
    val writes = LinkedHashMap<String, WatchHistoryEntity>()
    for (entry in incoming) {
        if (entry.localIds.any { it in blocked }) continue
        if (entry.localIds.any { (tombstones[it] ?: Long.MIN_VALUE) >= entry.entity.lastWatched }) continue
        val existing = entry.localIds.firstNotNullOfOrNull { byId[it] }
        when {
            existing == null -> writes.putIfAbsent(entry.entity.id, entry.entity)
            existing.watched -> Unit
            existing.lastWatched >= entry.entity.lastWatched -> Unit
            else -> writes[existing.id] = existing.copy(
                position = entry.entity.position,
                duration = entry.entity.duration,
                lastWatched = entry.entity.lastWatched,
                scrobbled = true
            )
        }
    }
    return writes.values.toList()
}
