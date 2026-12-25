package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.model.trakt.TraktHiddenItem
import com.hereliesaz.illumera.data.model.trakt.TraktHistoryItem
import com.hereliesaz.illumera.data.model.trakt.TraktLastActivities
import com.hereliesaz.illumera.data.model.trakt.TraktRatingItem
import com.hereliesaz.illumera.data.model.trakt.TraktSyncItem
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.recommend.TasteProfile
import com.hereliesaz.illumera.data.recommend.TraktSignalStore
import com.hereliesaz.illumera.data.recommend.aliasKey
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import com.hereliesaz.illumera.data.taste.HiddenTitlesStore
import com.hereliesaz.illumera.data.taste.RemoteHidden
import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteStore
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pulls what Trakt knows beyond watched flags into [TraktSignalStore] and keeps Love / Like /
 * Don't like in step with Trakt ratings.
 *
 * Pull (gated by /sync/last_activities timestamps persisted per profile, so a restart doesn't
 * refetch): ratings, hidden items, paged history dates. Push: [pushVerdict] writes a verdict as
 * a rating (10 / 8 / 2) or removes it, through [TraktRatingOutbox] so a failed write is retried.
 * All requests go through [TraktRateLimiter].
 */
@Singleton
class TraktSignalSyncer @Inject constructor(
    private val api: TraktSyncApiService,
    private val store: TraktSignalStore,
    private val tasteStore: TasteStore,
    private val outbox: TraktRatingOutbox,
    private val settings: TraktRatingSettings,
    private val authManager: TraktAuthManager,
    private val hiddenTitles: HiddenTitlesStore,
    private val pendingChanges: TraktPendingChangeStore
) {
    /** Syncs every signal whose last_activities timestamp moved; true if any fetch ran. */
    suspend fun syncChanged(profileId: Int, activities: TraktLastActivities): Boolean {
        val cursors = store.snapshotFor(profileId).cursors
        var ran = false

        val ratedStamp = maxIso(activities.movies?.ratedAt, activities.shows?.ratedAt)
        if (ratedStamp != null && cursors[CUR_RATINGS] != ratedStamp) {
            ran = true
            if (syncRatings(profileId)) setCursor(profileId, CUR_RATINGS, ratedStamp)
        }
        val hiddenStamp = maxIso(
            activities.movies?.hiddenAt, activities.shows?.hiddenAt, activities.seasons?.hiddenAt
        )
        // No stamp at all means nothing was ever hidden; still load once so the cursor exists.
        if (cursors[CUR_HIDDEN] != (hiddenStamp ?: NONE)) {
            ran = true
            if (syncHidden(profileId)) setCursor(profileId, CUR_HIDDEN, hiddenStamp ?: NONE)
        }
        val watchedStamp = maxIso(activities.movies?.watchedAt, activities.episodes?.watchedAt)
        if (watchedStamp != null && cursors[CUR_HISTORY] != watchedStamp) {
            ran = true
            if (syncHistory(profileId)) setCursor(profileId, CUR_HISTORY, watchedStamp)
        }
        return ran
    }

    // ── Ratings (pull) ──

    suspend fun syncRatings(profileId: Int): Boolean {
        val movies = fetchList { api.getMovieRatings() } ?: return false
        val shows = fetchList { api.getShowRatings() } ?: return false
        val pending = outbox.pending(profileId).map { it.id }.toSet()
        val tasteChanges = mutableListOf<TasteStore.Change>()
        val knownTastes = tasteStore.entries.value
        // Verdicts held before this pull touches anything: the gone-loop below must not erase the
        // only record of a local-only verdict before it can be queued.
        val localBefore = knownTastes.values.toList()
        val firstSync = store.snapshotFor(profileId).cursors[CUR_RATINGS] == null
        val seen = mutableSetOf<String>()
        val seenTyped = mutableSetOf<String>()
        store.update(profileId) { e ->
            fun applyItem(item: TraktRatingItem, type: String) {
                val rating = item.rating?.takeIf { it in 1..10 } ?: return
                val trakt = item.movie?.ids ?: item.show?.ids ?: return
                val ids = localIdsFor(trakt)
                if (ids.isEmpty()) return
                val title = item.movie?.title ?: item.show?.title ?: return
                val genres = item.movie?.genres ?: item.show?.genres.orEmpty()
                val previous = e.find(ids, type)
                seen += ids
                seenTyped += ids.map { aliasKey(it, type) }
                if (ids.any { it in pending }) return // a queued local verdict stands
                e.edit(ids, type, title) {
                    it.copy(
                        rating = rating,
                        ratedFromTrakt = true,
                        ratedAt = parse(item.ratedAt) ?: it.ratedAt,
                        genres = genres.ifEmpty { it.genres }
                    )
                }
                // Only a rating that changed on Trakt moves the local verdict, so a verdict set
                // while write-back is off isn't undone by the next pull.
                if (previous?.rating != rating) {
                    val verdict = TasteProfile.tasteFor(rating)
                    if (verdict != null) {
                        if (ids.none { knownTastes[it]?.taste == verdict }) {
                            tasteChanges += TasteStore.Change(ids, type, title, verdict, genres)
                        }
                    } else {
                        // A Trakt rating becoming neutral removes the verdict that rating
                        // previously imported, but must not erase a newer local choice.
                        val importedVerdict = previous?.takeIf { it.ratedFromTrakt }
                            ?.rating?.let(TasteProfile::tasteFor)
                        if (importedVerdict != null && ids.any { knownTastes[it]?.taste == importedVerdict }) {
                            tasteChanges += TasteStore.Change(ids, type, title, null, genres)
                        }
                    }
                }
            }
            movies.forEach { applyItem(it, "movie") }
            shows.forEach { applyItem(it, "series") }
            // A rating removed on Trakt: drop it, and the verdict it had produced.
            // Only a rating that was once on Trakt can have been removed there; a local-only one
            // (write-back off, or set before connecting) is kept and queued below.
            e.all.filter {
                it.rating != null && it.ratedFromTrakt &&
                    it.ids.none { id -> aliasKey(id, it.type) in seenTyped } && it.ids.none { id -> id in pending }
            }
                .forEach { gone ->
                    val old = gone.rating?.let(TasteProfile::tasteFor)
                    e.edit(gone.ids, gone.type, gone.title) { it.copy(rating = null, ratedAt = null, ratedFromTrakt = false) }
                    if (old != null && gone.ids.any { knownTastes[it]?.taste == old }) {
                        tasteChanges += TasteStore.Change(gone.ids, gone.type, gone.title.orEmpty(), null)
                    }
                }
        }
        tasteStore.setAll(profileId, tasteChanges)
        if (firstSync) queueLocalVerdicts(profileId, localBefore, seen, pending)
        return true
    }

    /**
     * First connect: verdicts set here before Trakt was linked (and that Trakt has no rating for)
     * are queued as ratings, so Love/Like/Don't like end up on the account.
     */
    private suspend fun queueLocalVerdicts(
        profileId: Int,
        verdicts: Collection<com.hereliesaz.illumera.data.taste.TasteEntry>,
        ratedOnTrakt: Set<String>,
        pending: Set<String>
    ) {
        if (!settings.isEnabled(profileId)) return
        val queued = mutableSetOf<String>()
        verdicts.groupBy { "${it.title}|${it.type}".lowercase() }.values.forEach { group ->
            val ids = group.map { it.id }
            if (ids.any { it in ratedOnTrakt || it in pending }) return@forEach
            val id = ids.firstOrNull { traktIdsFor(it) != null } ?: return@forEach
            if (!queued.add(id)) return@forEach
            val first = group.first()
            outbox.mark(profileId, id, first.type, TasteProfile.ratingFor(first.taste))
        }
        drainOutbox(profileId)
    }

    // ── Hidden items ──

    suspend fun syncHidden(profileId: Int): Boolean {
        // Taken before the first request: a hide / un-hide that lands while the lists are in
        // flight is newer than what comes back and must not be reverted by it.
        val startedAt = hiddenTitles.beginSync()
        val pendingBefore = pendingChanges.pendingHiddenIds(profileId)
        val bySection = linkedMapOf<String, List<Pair<TraktHiddenItem, String>>>()
        // The recommendations list also drives the app's own hides, so an unreadable or
        // truncated read must not look like "everything was un-hidden".
        var recommendationsComplete = true
        for ((section, type) in HIDDEN_QUERIES) {
            val recommendations = section == "recommendations"
            val items = fetchPaged(MAX_HIDDEN_PAGES, lenient = !recommendations) { page -> api.getHidden(section, type, page) }
            if (items == null && recommendations) recommendationsComplete = false
            if (items == null && !recommendations) return false
            if (items != null && recommendations && items.size >= MAX_HIDDEN_PAGES * PAGE_SIZE) recommendationsComplete = false
            bySection[section] = (bySection[section].orEmpty()) + items.orEmpty().map { it to type }
        }
        store.update(profileId) { e ->
            e.mapAll { it.copy(hidden = emptySet()) }
            bySection.forEach { (section, items) ->
                items.forEach { (item, _) ->
                    val tIds = item.movie?.ids ?: item.show?.ids
                    val tTitle = item.movie?.title ?: item.show?.title
                    val ids = localIdsFor(tIds)
                    if (tIds == null || ids.isEmpty()) return@forEach
                    val type = if (item.movie != null) "movie" else "series"
                    e.edit(ids, type, tTitle) { it.copy(hidden = it.hidden + section) }
                }
            }
        }
        // Two-way: what the account hides (recommendations) is hidden in the app too, and a
        // title it un-hid is un-hidden here when the app had learned or sent that hide.
        val remote = bySection["recommendations"].orEmpty().mapNotNull { (item, _) ->
            val ids = localIdsFor(item.movie?.ids ?: item.show?.ids)
            if (ids.isEmpty()) null
            else RemoteHidden(ids, if (item.movie != null) "movie" else "series", item.movie?.title ?: item.show?.title)
        }
        hiddenTitles.applyRemote(
            profileId,
            remote,
            pending = pendingBefore + pendingChanges.pendingHiddenIds(profileId),
            disliked = tasteStore.entries.value.values.filter { it.taste == Taste.DISLIKE }.map { it.id }.toSet(),
            complete = recommendationsComplete,
            since = startedAt
        )
        return recommendationsComplete
    }

    // ── History dates ──

    suspend fun syncHistory(profileId: Int): Boolean {
        val cursors = store.snapshotFor(profileId).cursors
        val movieCursor = cursors[CUR_HIST_MOVIES]
        val episodeCursor = cursors[CUR_HIST_EPISODES]
        val movies = fetchPaged(MAX_HISTORY_PAGES) { page -> api.getHistory("movies", movieCursor, page) }
            ?: return false
        val episodes = fetchPaged(MAX_HISTORY_PAGES) { page -> api.getHistory("episodes", episodeCursor, page) }
            ?: return false

        class Span(val ids: List<String>, val type: String, val title: String?, var first: Long, var last: Long)
        val spans = LinkedHashMap<String, Span>()
        fun add(item: TraktHistoryItem) {
            val at = parse(item.watchedAt) ?: return
            val tIds = item.movie?.ids ?: item.show?.ids ?: return
            val tTitle = item.movie?.title ?: item.show?.title
            val ids = localIdsFor(tIds)
            if (ids.isEmpty()) return
            val span = spans.getOrPut(ids.first()) {
                Span(ids, if (item.movie != null) "movie" else "series", tTitle, at, at)
            }
            if (at < span.first) span.first = at
            if (at > span.last) span.last = at
        }
        movies.forEach(::add)
        episodes.forEach(::add)
        store.update(profileId) { e ->
            spans.values.forEach { s ->
                e.edit(s.ids, s.type, s.title) {
                    it.copy(
                        firstWatched = listOfNotNull(it.firstWatched, s.first).min(),
                        lastWatched = listOfNotNull(it.lastWatched, s.last).max()
                    )
                }
            }
            maxIso(*movies.mapNotNull { it.watchedAt }.toTypedArray(), movieCursor)
                ?.let { e.cursors[CUR_HIST_MOVIES] = it }
            maxIso(*episodes.mapNotNull { it.watchedAt }.toTypedArray(), episodeCursor)
                ?.let { e.cursors[CUR_HIST_EPISODES] = it }
        }
        return true
    }

    // ── Ratings (push) ──

    /**
     * Records [taste] for the title locally (so scoring reflects it at once) and, when Trakt is
     * connected and write-back is on, sends it as a rating (10 / 8 / 2) or removes the rating
     * (null). A failed send stays queued and is retried by [drainOutbox].
     */
    suspend fun pushVerdict(profileId: Int, ids: List<String>, type: String, title: String, taste: Taste?) {
        val rating = taste?.let(TasteProfile::ratingFor)
        store.update(profileId) { e ->
            e.edit(ids, type, title) {
                it.copy(
                    rating = rating,
                    ratedAt = if (rating == null) null else System.currentTimeMillis(),
                    // A removal is not a remote rating; a new rating is local until Trakt confirms it.
                    ratedFromTrakt = if (rating == null) false else it.ratedFromTrakt
                )
            }
        }
        if (!settings.isEnabled(profileId) || authManager.getAccessToken() == null) return
        val id = ids.firstOrNull { traktIdsFor(it) != null } ?: return
        val atMs = System.currentTimeMillis()
        val entry = TraktRatingOutbox.Entry(id, type, rating, atMs)
        outbox.mark(profileId, id, type, rating, atMs)
        send(profileId, entry)
    }

    /** Re-sends rating changes Trakt hasn't confirmed. */
    suspend fun drainOutbox(profileId: Int) {
        if (!settings.isEnabled(profileId)) return
        outbox.pending(profileId).sortedBy { it.atMs }.forEach { send(profileId, it) }
    }

    private suspend fun send(profileId: Int, entry: TraktRatingOutbox.Entry) {
        val ids = traktIdsFor(entry.id) ?: run {
            outbox.clearIfMatches(profileId, entry)
            return
        }
        val item = TraktSyncItem(
            ids = ids,
            rating = entry.rating,
            ratedAt = entry.rating?.let { Instant.ofEpochMilli(entry.atMs).toString() }
        )
        val body = if (entry.type == "movie") TraktSyncRequest(movies = listOf(item))
        else TraktSyncRequest(shows = listOf(item))
        try {
            val response = TraktRateLimiter.withRetry {
                if (entry.rating == null) api.removeRatings(body) else api.addRatings(body)
            }
            // Only a permanent client error drops the entry. 401/403 (token expired or revoked),
            // 408, 420/423 (account limits) and 429 can clear up, so the verdict stays queued.
            if (response.isSuccessful || response.code() in PERMANENT_CLIENT_ERRORS) {
                outbox.clearIfMatches(profileId, entry)
            }
            if (response.isSuccessful && entry.rating != null) {
                // Trakt now holds this rating, so a later disappearance from the list is a removal.
                store.update(profileId) { e ->
                    val ids = localIdsForEntry(entry.id)
                    e.find(ids, entry.type)?.let { t ->
                        if (t.rating == entry.rating) e.edit(t.ids, t.type, t.title) { it.copy(ratedFromTrakt = true) }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // stays queued
        }
    }

    // ── Helpers ──

    private fun localIdsForEntry(id: String): List<String> = listOf(id)

    private fun setCursor(profileId: Int, key: String, value: String) {
        store.update(profileId) { it.cursors[key] = value }
    }

    private suspend fun <T> fetchList(call: suspend () -> Response<List<T>>): List<T>? = try {
        val response = TraktRateLimiter.withRetry(block = call)
        if (response.isSuccessful) response.body().orEmpty() else null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /**
     * Reads pages until the last one (X-Pagination-Page-Count), a short page, or [maxPages].
     * A 4xx other than 429 on the first page reads as an empty section (the section or type
     * isn't offered); any other failure returns null so the cursor doesn't advance.
     */
    private suspend fun <T> fetchPaged(
        maxPages: Int,
        lenient: Boolean = true,
        call: suspend (Int) -> Response<List<T>>
    ): List<T>? = try {
        val out = mutableListOf<T>()
        var page = 1
        while (page <= maxPages) {
            val response = TraktRateLimiter.withRetry { call(page) }
            if (!response.isSuccessful) {
                if (lenient && page == 1 && response.code() in 400..499 && response.code() != 429) return emptyList()
                return null
            }
            val body = response.body().orEmpty()
            out += body
            val pages = TraktRateLimiter.pageCount(response)
            if (body.isEmpty() || (pages != null && page >= pages) || (pages == null && body.size < PAGE_SIZE)) break
            page++
        }
        out
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun parse(iso: String?): Long? =
        iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    private fun maxIso(vararg values: String?): String? =
        values.filterNotNull().maxByOrNull { parse(it) ?: Long.MIN_VALUE }

    companion object {
        const val CUR_RATINGS = "trakt_ratings_at"
        const val CUR_HIDDEN = "trakt_hidden_at"
        const val CUR_HISTORY = "trakt_history_at"
        const val CUR_HIST_MOVIES = "trakt_history_movies"
        const val CUR_HIST_EPISODES = "trakt_history_episodes"
        private const val NONE = "none"
        private const val PAGE_SIZE = 100
        private const val MAX_HIDDEN_PAGES = 20

        /** Client errors that retrying cannot fix; everything else (401, 403, 408, 420, 423, 429, 5xx) stays queued. */
        private val PERMANENT_CLIENT_ERRORS = setOf(400, 404, 405, 409, 410, 412, 422)
        // 5,000 events; older plays still count through /sync/watched's `plays`.
        private const val MAX_HISTORY_PAGES = 50

        /** (section, type) pairs fetched; dropped and progress_watched concern shows only. */
        val HIDDEN_QUERIES = listOf(
            "recommendations" to "movie", "recommendations" to "show",
            "dropped" to "show",
            "calendar" to "movie", "calendar" to "show",
            "progress_watched" to "show"
        )
    }
}
