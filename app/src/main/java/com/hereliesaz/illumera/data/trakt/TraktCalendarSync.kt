package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.SeriesNextUpEntity
import com.hereliesaz.illumera.data.model.isReleasedBy
import com.hereliesaz.illumera.data.model.trakt.TraktCalendarEntry
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps Continue Watching's next-up rows (and their "new episode" badge) in step with Trakt's
 * calendars: signed in, the account's own `calendars/my/shows`; signed out, the public
 * `calendars/all/shows` ([TraktPublicRepository], client id only) matched against the shows this
 * profile has next-up rows for. A caught-up show whose calendar lists an aired, unwatched episode is
 * revived with the badge; a pending row learns the real air date of its next episode so it is not
 * offered before it airs. Throttled, and every failure leaves the rows untouched.
 */
@Singleton
class TraktCalendarSync @Inject constructor(
    private val dao: AddonDao,
    private val api: TraktSyncApiService,
    private val publicRepository: TraktPublicRepository,
    private val authManager: TraktAuthManager,
    private val profileConfigurationManager: ProfileConfigurationManager
) {
    @Volatile private var lastRunMs = 0L
    @Volatile private var lastRunProfile: Int? = null

    /** Refreshes next-up rows from the calendar. Returns how many rows changed. */
    suspend fun refresh(force: Boolean = false, nowMs: Long = System.currentTimeMillis()): Int {
        val profile = profileConfigurationManager.getLastActiveProfileId() ?: return 0
        if (!force && lastRunProfile == profile && nowMs - lastRunMs < MIN_INTERVAL_MS) return 0
        return withContext(Dispatchers.IO) {
            try {
                // Shared watch-history/next-up tables belong to the active profile runtime.
                // Check for work under the lock, then release it for the network request.
                val hasRows = profileConfigurationManager.withActiveProfileRuntime(profile) {
                    dao.getAllSeriesNextUp(profile).isNotEmpty()
                }
                if (!hasRows) return@withContext 0
                val today = LocalDate.now()
                val start = today.minusDays(LOOKBACK_DAYS).toString()
                val calendar = fetch(start) ?: return@withContext 0
                // Re-read both rows and history under the initiating profile's runtime lock.
                // A profile switch during fetch cancels this refresh before it can mix profiles.
                val changed = profileConfigurationManager.withActiveProfileRuntime(profile) {
                    val rows = dao.getAllSeriesNextUp(profile)
                    val watched = dao.getAllWatchHistoryOnce().filter { it.watched }
                        .mapTo(HashSet()) { normalizePlaybackId(it.id) }
                    val updates = calendarNextUpUpdates(rows, calendar, watched, nowMs, today, ZoneId.systemDefault())
                    updates.forEach { dao.upsertSeriesNextUp(it) }
                    updates.size
                }
                lastRunProfile = profile
                lastRunMs = nowMs
                changed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Calendar refresh failed", e)
                0
            }
        }
    }

    private suspend fun fetch(start: String): List<TraktCalendarEntry>? {
        if (authManager.getAccessToken() != null) {
            val mine = try {
                api.getMyCalendarShows(start, DAYS).takeIf { it.isSuccessful }?.body()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (mine != null) return mine
        }
        // Signed out (or the account call failed): the public calendar, matched locally.
        return publicRepository.calendarShows(start, DAYS).takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val TAG = "TraktCalendarSync"
        private const val DAYS = 33
        private const val LOOKBACK_DAYS = 14L
        private const val MIN_INTERVAL_MS = 60 * 60 * 1000L
    }
}

/**
 * Pure rule behind [TraktCalendarSync]. For each existing row, the calendar episodes of that show
 * (matched by IMDb / `tmdb:N`) that are not watched ([watchedIds], normalized "show:s:e"):
 * - a caught-up row (`isComplete`) with an aired unwatched episode becomes pending on the earliest
 *   such episode, flagged `isNewEpisode`, `updatedAt` = its air time (so an earlier dismissal does
 *   not hide it);
 * - a pending row whose next episode is on the calendar takes its air date when it differs.
 * Returns only the rows to write.
 */
internal fun calendarNextUpUpdates(
    rows: List<SeriesNextUpEntity>,
    calendar: List<TraktCalendarEntry>,
    watchedIds: Set<String>,
    nowMs: Long,
    today: LocalDate,
    zone: ZoneId
): List<SeriesNextUpEntity> {
    val byShow = HashMap<String, MutableList<Triple<Int, Int, TraktCalendarEntry>>>()
    for (entry in calendar) {
        val ep = entry.episode ?: continue
        val season = ep.season ?: continue
        val number = ep.number ?: continue
        for (id in localIdsFor(entry.show?.ids)) {
            byShow.getOrPut(id) { ArrayList() }.add(Triple(season, number, entry))
        }
    }
    val out = ArrayList<SeriesNextUpEntity>()
    for (row in rows) {
        val episodes = byShow[row.seriesId]
            ?.sortedWith(compareBy({ it.first }, { it.second })) ?: continue
        if (row.isComplete) {
            val aired = episodes.firstOrNull { (s, n, entry) ->
                "${row.seriesId}:$s:$n" !in watchedIds && airedAt(entry, nowMs) != null
            } ?: continue
            val (s, n, entry) = aired
            val airMs = airedAt(entry, nowMs)!!
            val date = Instant.ofEpochMilli(airMs).atZone(zone).toLocalDate()
            if (!isReleasedBy(date.toString(), today)) continue
            out += row.copy(
                nextSeason = s, nextEpisode = n, nextEpisodeTitle = entry.episode?.title,
                nextReleased = date.toString(), isComplete = false, isNewEpisode = true, updatedAt = airMs
            )
        } else {
            val match = episodes.firstOrNull { it.first == row.nextSeason && it.second == row.nextEpisode } ?: continue
            val first = match.third.firstAired?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: continue
            val date = first.atZone(zone).toLocalDate().toString()
            if (date != row.nextReleased) out += row.copy(nextReleased = date)
        }
    }
    return out
}

/** The air time in ms when [entry] has aired by [nowMs], else null. */
private fun airedAt(entry: TraktCalendarEntry, nowMs: Long): Long? {
    val ms = entry.firstAired?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
    return ms.takeIf { it <= nowMs }
}
