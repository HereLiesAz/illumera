package com.hereliesaz.illumera.data.trakt

import android.util.Log
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.SeriesNextUpEntity
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.WatchlistEntity
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.model.trakt.TraktPlaybackItem
import com.hereliesaz.illumera.data.model.trakt.TraktSyncEpisode
import com.hereliesaz.illumera.data.model.trakt.TraktSyncItem
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.model.trakt.TraktSyncSeason
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedMovie
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedShow
import com.hereliesaz.illumera.data.model.trakt.TraktWatchlistItem
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TraktSyncManager @Inject constructor(
    private val traktSyncApi: TraktSyncApiService,
    private val traktAuthManager: TraktAuthManager,
    private val dao: AddonDao,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val pendingStore: TraktWatchlistPendingStore,
    // Durable queue of watched-state changes Trakt hasn't confirmed (see TraktHistoryOutbox).
    private val historyOutbox: TraktHistoryOutbox,
    // Addon `library` event resource (Stremio protocol) for watchlist adds/removes.
    private val addonEvents: com.hereliesaz.illumera.data.repository.AddonEventDispatcher,
    // Ratings, hidden items and history dates for recommendations (see TraktSignalSyncer).
    private val signalSyncer: TraktSignalSyncer,
    private val signalStore: com.hereliesaz.illumera.data.recommend.TraktSignalStore,
    // Durable retry queue for playback deletions Trakt has not confirmed.
    private val pendingChanges: TraktPendingChangeStore
) {
    companion object {
        private const val TAG = "TraktSyncManager"
    }

    // No fallback: writing into a default profile when none is active would leak one
    // profile's Trakt data into another. Operations capture this once and use the capture.
    private val profileId: Int?
        get() = profileConfigurationManager.getLastActiveProfileId()

    /**
     * Runs a Trakt request, honoring Retry-After on 429 for a couple of attempts.
     * Returns the last response (possibly still 429) so callers can stop early.
     */
    private suspend fun <T> withRateLimitRetry(
        block: suspend () -> retrofit2.Response<T>
    ): retrofit2.Response<T> = TraktRateLimiter.withRetry(block = block)

    private val syncMutex = Mutex()

    // Guards checkAndSync so the foreground trigger, the 30 s poll and the background
    // worker never run overlapping activity checks.
    private val checkMutex = Mutex()

    // Last known activity timestamps from Trakt (Fix #4/#10: volatile for thread safety)
    @Volatile private var lastWatchlistActivity: String? = null
    @Volatile private var lastPlaybackActivity: String? = null
    @Volatile private var lastWatchedActivity: String? = null
    @Volatile private var lastCollectionActivity: String? = null

    // Trakt collection membership (local ids, IMDb and "tmdb:N"), cached per profile.
    @Volatile private var collectionIds: Set<String>? = null
    @Volatile private var collectionProfileId: Int? = null

    // IDs currently being deleted from Trakt — sync skips these to prevent race conditions (Fix 5)
    // Fix #2: Thread-safe set for concurrent access from sync poll and delete operations
    private val pendingDeletes = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Lightweight check: queries /sync/last_activities and only runs
     * syncs for categories whose timestamps have changed.
     */
    suspend fun checkAndSync(): Boolean {
        if (traktAuthManager.getAccessToken() == null) return false
        // Another check is already running — it covers this one.
        if (!checkMutex.tryLock()) return false
        try {
            return checkAndSyncLocked()
        } finally {
            checkMutex.unlock()
        }
    }

    private suspend fun checkAndSyncLocked(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                // Re-send watched changes Trakt hasn't confirmed before reading anything back.
                profileId?.let { drainHistoryOutbox(it) }
                profileId?.let { signalSyncer.drainOutbox(it) }
                val response = traktSyncApi.getLastActivities()
                if (!response.isSuccessful) {
                    Log.w(TAG, "last_activities failed: ${response.code()}")
                    return@withContext false
                }

                val activities = response.body() ?: return@withContext false
                var synced = false

                // Ratings, hidden items and history dates feed recommendations; each is gated
                // by its own last_activities timestamp.
                profileId?.let { pid ->
                    if (signalSyncer.syncChanged(pid, activities)) synced = true
                }

                // Check watchlist changes
                val watchlistTimestamp = activities.watchlist?.updatedAt
                if (watchlistTimestamp != null && watchlistTimestamp != lastWatchlistActivity) {
                    Log.d(TAG, "Watchlist activity changed: $lastWatchlistActivity → $watchlistTimestamp")
                    // Advance the timestamp only once the sync succeeded, so a failure is retried.
                    if (syncWatchlist().isSuccess) lastWatchlistActivity = watchlistTimestamp
                    synced = true
                }

                // Check playback progress changes (continue watching)
                val moviesPaused = activities.movies?.pausedAt
                val episodesPaused = activities.episodes?.pausedAt
                val playbackTimestamp = listOfNotNull(moviesPaused, episodesPaused).maxOrNull()
                if (playbackTimestamp != null && playbackTimestamp != lastPlaybackActivity) {
                    Log.d(TAG, "Playback activity changed: $lastPlaybackActivity → $playbackTimestamp")
                    if (syncPlaybackProgress()) lastPlaybackActivity = playbackTimestamp
                    synced = true
                }

                // Check watched history changes (movies or episodes)
                val moviesWatched = activities.movies?.watchedAt
                val episodesWatched = activities.episodes?.watchedAt
                val watchedTimestamp = listOfNotNull(moviesWatched, episodesWatched).maxOrNull()
                if (watchedTimestamp != null && watchedTimestamp != lastWatchedActivity) {
                    Log.d(TAG, "Watched activity changed: $lastWatchedActivity → $watchedTimestamp")
                    if (syncSeriesNextUp()) lastWatchedActivity = watchedTimestamp
                    synced = true
                }

                // Check collection changes (only refetch if membership was ever loaded)
                val collectionTimestamp = listOfNotNull(
                    activities.movies?.collectedAt,
                    activities.episodes?.collectedAt
                ).maxOrNull()
                if (collectionTimestamp != null && collectionTimestamp != lastCollectionActivity) {
                    val firstSeen = lastCollectionActivity == null
                    if (!firstSeen || collectionIds == null) {
                        if (refreshCollection() != null) lastCollectionActivity = collectionTimestamp
                        synced = true
                    } else {
                        lastCollectionActivity = collectionTimestamp
                    }
                }

                synced
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Activity check failed", e)
                false
            }
        }
    }

    /**
     * Initial sync after first connecting Trakt.
     * Pushes all local items to Trakt, then does a normal sync.
     * Fix #11: 30-second timeout prevents blocking the mutex indefinitely.
     */
    suspend fun initialSync() {
        withTimeoutOrNull(30_000L) {
            syncMutex.withLock {
                withContext(Dispatchers.IO) {
                    try {
                        val activeProfile = profileId ?: return@withContext
                        val localItems = dao.getWatchlistOnce(activeProfile)
                        if (localItems.isNotEmpty()) {
                            pushToTrakt(localItems)
                            Log.d(TAG, "Initial push: ${localItems.size} items")
                        }
                    } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                        com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Initial push failed", e)
                    }
                }
            }
        } ?: Log.w(TAG, "Initial sync timed out")
        syncWatchlist()
        // Push local watched history Trakt doesn't have yet (first connect), then pull.
        withContext(Dispatchers.IO) {
            try {
                val activeProfile = profileId
                val onTrakt = fetchWatchedData()
                if (activeProfile != null && onTrakt != null) {
                    requeueLocalWatchedMissingOnTrakt(
                        activeProfile,
                        onTrakt.movieIds,
                        onTrakt.episodeMap.flatMap { (show, eps) -> eps.map { "$show:${it.first}:${it.second}" } }.toSet()
                    )
                    drainHistoryOutbox(activeProfile)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Initial watched push failed", e)
            }
        }
        // Bring Trakt's watched history in so watched badges are right on a fresh install.
        withContext(Dispatchers.IO) {
            try {
                importWatchedHistory()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Initial watched import failed", e)
            }
        }
    }

    /**
     * Periodic watchlist sync with diff.
     * Pulls new items and removes items deleted on Trakt.
     * Does NOT push — local adds are pushed instantly via pushAdd().
     */
    suspend fun syncWatchlist(): Result<Unit> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (traktAuthManager.getAccessToken() == null) {
                    return@withContext Result.failure(Exception("Not connected to Trakt"))
                }

                // 0. Retry local changes Trakt hasn't confirmed, then keep the ones that
                //    still failed out of the diff below so it doesn't undo them.
                val activeProfile = profileId
                    ?: return@withContext Result.failure(Exception("No active profile"))
                retryPendingPushes(activeProfile)
                drainHistoryOutbox(activeProfile)

                // 1. Fetch Trakt watchlist
                val traktItems = fetchAllTraktWatchlist()
                    ?: return@withContext Result.failure(Exception("Failed to fetch Trakt watchlist"))
                if (profileConfigurationManager.getLastActiveProfileId() != activeProfile) {
                    throw CancellationException("Active profile changed during Trakt watchlist sync")
                }

                // 2. Get local watchlist, then the pending changes. Both are read after the
                //    network fetch, so a local add/remove made while it was in flight (pushAdd /
                //    pushRemove mark pending before pushing) is excluded from the diff below.
                val localItems = dao.getWatchlistOnce(activeProfile)
                val pending = pendingStore.pending(activeProfile)
                val pendingAdds = pending.filter { it.op == TraktWatchlistPendingStore.Op.ADD }.map { it.id }.toSet()
                val pendingRemoves = pending.filter { it.op == TraktWatchlistPendingStore.Op.REMOVE }.map { it.id }.toSet()

                // 3. Build lookup sets. A Trakt item matches a local one saved
                //    under either its IMDb id or "tmdb:N".
                fun idsOf(item: TraktWatchlistItem) = when (item.type) {
                    "movie" -> localIdsFor(item.movie?.ids)
                    "show" -> localIdsFor(item.show?.ids)
                    else -> emptyList()
                }
                val traktLocalIds = traktItems.flatMap { idsOf(it) }.toSet()

                val localIds = localItems.map { it.id }.toSet()

                // 4. Pull Trakt → local (items on Trakt but not local)
                val toPull = traktItems.filter { item ->
                    val ids = idsOf(item)
                    ids.isNotEmpty() && ids.none { it in localIds || it in pendingRemoves }
                }
                if (toPull.isNotEmpty()) {
                    pullFromTrakt(toPull, activeProfile)
                    Log.d(TAG, "Pulled ${toPull.size} items from Trakt")
                }

                // 5. Remove local items no longer on Trakt (deleted externally).
                // Local adds are pushed via pushAdd(); anything local, missing from
                // Trakt and not still pending was removed on Trakt's side.
                // Only consider items with Trakt-mappable IDs (IMDb or TMDB) — others
                // can't be matched against Trakt's response. (Fix: audit #7)
                val toRemove = localItems.filter {
                    traktIdsFor(it.id) != null && it.id !in traktLocalIds && it.id !in pendingAdds
                }
                for (item in toRemove) {
                    dao.removeFromWatchlist(activeProfile, item.id)
                    Log.d(TAG, "Removed ${item.title} (deleted on Trakt)")
                }

                Log.i(TAG, "Sync complete: pulled=${toPull.size}, removed=${toRemove.size}")
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Watchlist sync failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Adds [item] to the local watchlist and, when [syncToTrakt] and Trakt is connected,
     * pushes it to Trakt. The pending mark and the DAO write happen together under
     * [syncMutex], so a concurrent [syncWatchlist] never sees the local row without its
     * pending entry (and deletes it). The network push runs after the lock is released.
     */
    suspend fun addToWatchlist(item: WatchlistEntity, syncToTrakt: Boolean = true) {
        addToWatchlistLocal(item, syncToTrakt)?.invoke()
    }

    /**
     * The local half of [addToWatchlist] (pending mark, DAO write, addon event). Returns the
     * Trakt push to run once the caller has dropped any profile-runtime lock, or null when
     * nothing needs sending.
     */
    suspend fun addToWatchlistLocal(item: WatchlistEntity, syncToTrakt: Boolean = true): (suspend () -> Unit)? {
        val push = withContext(Dispatchers.IO) {
            syncMutex.withLock {
                val connected = syncToTrakt && traktAuthManager.getAccessToken() != null
                if (connected) {
                    pendingStore.mark(item.profileId, item.id, item.type, TraktWatchlistPendingStore.Op.ADD)
                }
                dao.addToWatchlist(item)
                connected
            }
        }
        addonEvents.library(item.type, item.id, com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.ADD)
        if (!push) return null
        return {
            withContext(Dispatchers.IO) {
                try {
                    if (pushToTrakt(listOf(item))) pendingStore.clear(item.profileId, item.id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to push watchlist add to Trakt", e)
                }
            }
        }
    }

    /**
     * Removes [itemId] from [ownerProfileId]'s local watchlist and, when [syncToTrakt] and
     * Trakt is connected, from Trakt. Same locking as [addToWatchlist], so a sync can't
     * re-pull the item between the local delete and the pending mark.
     */
    suspend fun removeFromWatchlist(
        ownerProfileId: Int,
        itemId: String,
        type: String,
        syncToTrakt: Boolean = true
    ) {
        removeFromWatchlistLocal(ownerProfileId, itemId, type, syncToTrakt)?.invoke()
    }

    /** The local half of [removeFromWatchlist]; see [addToWatchlistLocal]. */
    suspend fun removeFromWatchlistLocal(
        ownerProfileId: Int,
        itemId: String,
        type: String,
        syncToTrakt: Boolean = true
    ): (suspend () -> Unit)? {
        val push = withContext(Dispatchers.IO) {
            syncMutex.withLock {
                val connected = syncToTrakt && traktAuthManager.getAccessToken() != null
                if (connected) {
                    pendingStore.mark(ownerProfileId, itemId, type, TraktWatchlistPendingStore.Op.REMOVE)
                }
                dao.removeFromWatchlist(ownerProfileId, itemId)
                connected
            }
        }
        addonEvents.library(type, itemId, com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.REMOVE)
        if (!push) return null
        return {
            withContext(Dispatchers.IO) {
                try {
                    if (removeFromTrakt(itemId, type)) pendingStore.clear(ownerProfileId, itemId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to push watchlist remove to Trakt", e)
                }
            }
        }
    }

    /**
     * Push a single item to Trakt watchlist (called when user adds locally).
     */
    suspend fun pushAdd(item: WatchlistEntity) {
        if (traktAuthManager.getAccessToken() == null) return
        val activeProfile = profileId ?: return
        withContext(Dispatchers.IO) {
            pendingStore.mark(activeProfile, item.id, item.type, TraktWatchlistPendingStore.Op.ADD)
            try {
                if (pushToTrakt(listOf(item))) pendingStore.clear(activeProfile, item.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to push watchlist add to Trakt", e)
            }
        }
    }

    /**
     * Push a removal to Trakt watchlist (called when user removes locally).
     */
    suspend fun pushRemove(itemId: String, type: String) {
        if (traktAuthManager.getAccessToken() == null) return
        val activeProfile = profileId ?: return
        withContext(Dispatchers.IO) {
            pendingStore.mark(activeProfile, itemId, type, TraktWatchlistPendingStore.Op.REMOVE)
            try {
                if (removeFromTrakt(itemId, type)) pendingStore.clear(activeProfile, itemId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to push watchlist remove to Trakt", e)
            }
        }
    }

    /** Add a movie/show to the user's Trakt collection (Library). */
    suspend fun pushAddToCollection(id: String, type: String): Boolean = pushCollectionChange(id, type, add = true)

    /** Remove a movie/show from the user's Trakt collection (Library). */
    suspend fun pushRemoveFromCollection(id: String, type: String): Boolean = pushCollectionChange(id, type, add = false)

    /** True only when Trakt accepted the change (callers keep it queued otherwise). */
    private suspend fun pushCollectionChange(id: String, type: String, add: Boolean): Boolean {
        if (traktAuthManager.getAccessToken() == null) return false
        val ids = traktIdsFor(id) ?: return false
        val activeProfile = profileId ?: return false
        return withContext(Dispatchers.IO) {
            try {
                val item = listOf(TraktSyncItem(ids = ids))
                val body = if (type == "movie") TraktSyncRequest(movies = item)
                    else TraktSyncRequest(shows = item)
                val response = withRateLimitRetry {
                    if (add) traktSyncApi.addToCollection(body) else traktSyncApi.removeFromCollection(body)
                }
                if (!response.isSuccessful) {
                    Log.w(TAG, "Trakt collection ${if (add) "add" else "remove"} failed: ${response.code()}")
                    false
                } else {
                    if (collectionProfileId == activeProfile) {
                        collectionIds = collectionIds?.let { if (add) it + id else it - id }
                    }
                    true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to update Trakt collection", e)
                false
            }
        }
    }

    /**
     * Whether [id] is in the active profile's Trakt collection. Loads membership once per
     * profile; checkAndSync refreshes it when Trakt reports collection activity.
     * Returns false when not connected or Trakt can't be reached.
     */
    /** True when a Trakt account is signed in (an access token exists). */
    fun isTraktConnected(): Boolean = traktAuthManager.getAccessToken() != null

    /** The viewer's Trakt rating (1-10) for the title any of [ids] names, from the synced signal store. */
    fun traktRatingFor(vararg ids: String?): Int? = signalStore.signals.value.find(*ids)?.rating

    suspend fun isInTraktCollection(id: String): Boolean {
        if (traktAuthManager.getAccessToken() == null) return false
        val activeProfile = profileId ?: return false
        val cached = collectionIds.takeIf { collectionProfileId == activeProfile }
            ?: withContext(Dispatchers.IO) { refreshCollection() }
            ?: return false
        return id in cached
    }

    /** Re-fetches collection membership; null (cache untouched) on failure. */
    private suspend fun refreshCollection(): Set<String>? {
        val activeProfile = profileId ?: return null
        return try {
            val movies = traktSyncApi.getCollectionMovies()
            val shows = traktSyncApi.getCollectionShows()
            if (!movies.isSuccessful || !shows.isSuccessful) {
                Log.w(TAG, "Trakt collection fetch failed: ${movies.code()}/${shows.code()}")
                return null
            }
            val ids = buildSet {
                movies.body()?.forEach { addAll(localIdsFor(it.movie?.ids)) }
                shows.body()?.forEach { addAll(localIdsFor(it.show?.ids)) }
            }
            if (profileId == activeProfile) {
                collectionIds = ids
                collectionProfileId = activeProfile
            }
            ids
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to fetch Trakt collection", e)
            null
        }
    }

    // ── Watch History (mark as watched) ──
    //
    // Every push records the change in [historyOutbox] first and clears it only when Trakt
    // confirms. The return value is "Trakt confirmed", which callers use for `scrobbled`.

    /** Push a whole set of show episodes in one Trakt history request. */
    suspend fun pushSeriesEpisodesWatched(
        showImdbId: String,
        episodes: List<Pair<Int, Int>>,
        watched: Boolean,
        watchedAtMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (episodes.isEmpty()) return false
        val ids = episodes.distinct().map { (s, e) -> "$showImdbId:$s:$e" to watchedAtMs }
        return pushHistory(ids, watched)
    }

    /** Mark a movie as watched on Trakt. */
    suspend fun pushMovieWatched(imdbId: String, watchedAtMs: Long = System.currentTimeMillis()): Boolean =
        pushHistory(listOf(imdbId to watchedAtMs), add = true)

    /** Remove a movie from watched history on Trakt (explicit "Mark unwatched" only). */
    suspend fun pushMovieUnwatched(imdbId: String): Boolean =
        pushHistory(listOf(imdbId to System.currentTimeMillis()), add = false)

    /** Mark an episode as watched on Trakt. */
    suspend fun pushEpisodeWatched(
        showImdbId: String,
        season: Int,
        episode: Int,
        watchedAtMs: Long = System.currentTimeMillis()
    ): Boolean = pushHistory(listOf("$showImdbId:$season:$episode" to watchedAtMs), add = true)

    /** Remove an episode from watched history on Trakt (explicit "Mark unwatched" only). */
    suspend fun pushEpisodeUnwatched(showImdbId: String, season: Int, episode: Int): Boolean =
        pushHistory(listOf("$showImdbId:$season:$episode" to System.currentTimeMillis()), add = false)

    private suspend fun pushHistory(targets: List<Pair<String, Long>>, add: Boolean): Boolean {
        val activeProfile = profileId ?: return false
        if (traktAuthManager.getAccessToken() == null) {
            // Not connected: an explicit unwatch must still cancel any queued watch.
            if (!add) targets.forEach { historyOutbox.clear(activeProfile, it.first) }
            return false
        }
        return withContext(Dispatchers.IO) { sendHistory(activeProfile, targets, add) }
    }

    /** Re-sends every queued watched change for [activeProfile]. Safe to call often. */
    suspend fun drainHistoryOutbox(activeProfile: Int) {
        if (traktAuthManager.getAccessToken() == null) return
        val entries = historyOutbox.pending(activeProfile)
        if (entries.isEmpty()) return
        for (op in TraktHistoryOutbox.Op.values()) {
            entries.filter { it.op == op }.chunked(100).forEach { chunk ->
                sendHistory(activeProfile, chunk.map { it.id to it.atMs }, op == TraktHistoryOutbox.Op.ADD)
            }
        }
    }

    /**
     * Sends one /sync/history add or remove. Queues the targets first and clears them on
     * success. Ids Trakt can't identify, and titles Trakt reports as `not_found`, are
     * dropped from the queue (retrying can never help). Returns true only when Trakt
     * accepted every target.
     */
    private suspend fun sendHistory(
        activeProfile: Int,
        targets: List<Pair<String, Long>>,
        add: Boolean
    ): Boolean {
        val op = if (add) TraktHistoryOutbox.Op.ADD else TraktHistoryOutbox.Op.REMOVE
        val movies = ArrayList<TraktSyncItem>()
        val shows = LinkedHashMap<String, MutableMap<Int, MutableMap<Int, TraktSyncEpisode>>>()
        val sendable = ArrayList<Pair<String, Long>>()
        for ((id, at) in targets) {
            val parsed = parseHistoryId(id)
            val ids = traktIdsFor(parsed.titleId)
            if (ids == null) {
                historyOutbox.clear(activeProfile, id)
                continue
            }
            sendable += id to at
            historyOutbox.markUnlessNewer(activeProfile, id, op, at)
            val watchedAt = if (add) java.time.Instant.ofEpochMilli(at).toString() else null
            if (parsed.season == null || parsed.episode == null) {
                movies += TraktSyncItem(ids = ids, watchedAt = watchedAt)
            } else {
                shows.getOrPut(parsed.titleId) { linkedMapOf() }
                    .getOrPut(parsed.season) { linkedMapOf() }[parsed.episode] =
                    TraktSyncEpisode(parsed.episode, watchedAt)
            }
        }
        if (sendable.isEmpty()) return false
        val body = TraktSyncRequest(
            movies = movies.ifEmpty { null },
            shows = shows.map { (titleId, seasons) ->
                TraktSyncItem(
                    ids = traktIdsFor(titleId)!!,
                    seasons = seasons.toSortedMap().map { (n, eps) -> TraktSyncSeason(n, eps.values.toList()) }
                )
            }.ifEmpty { null }
        )
        return try {
            val response = withRateLimitRetry {
                if (add) traktSyncApi.addToHistory(body) else traktSyncApi.removeFromHistory(body)
            }
            if (!response.isSuccessful) {
                Log.w(TAG, "Trakt history ${if (add) "add" else "remove"} failed: ${response.code()}; queued")
                false
            } else {
                val notFound = response.body()?.notFound
                val unmatched = !notFound?.movies.isNullOrEmpty() || !notFound?.shows.isNullOrEmpty()
                // Compare-and-delete: a newer change queued while this was in flight must survive.
                sendable.forEach { (id, at) -> historyOutbox.clearIfUnchanged(activeProfile, id, op, at) }
                if (unmatched) Log.w(TAG, "Trakt history: some titles not_found; dropped from queue")
                !unmatched
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Trakt history push failed; queued", e)
            false
        }
    }

    /**
     * Queues every local watched row Trakt doesn't list, with watched_at = its lastWatched.
     * Trakt's absence never implies "unwatched" here; only an explicit Mark unwatched clears
     * watched state (and that is pushed immediately).
     */
    private suspend fun requeueLocalWatchedMissingOnTrakt(
        activeProfile: Int,
        traktMovieIds: Set<String>,
        traktEpisodeIds: Set<String>
    ) {
        var queued = 0
        for (item in dao.getAllWatchHistoryOnce()) {
            if (!item.watched) continue
            val id = normalizePlaybackId(item.id)
            if (id in pendingDeletes || traktIdsFor(id) == null) continue
            val onTrakt = if (parseHistoryId(id).season == null) id in traktMovieIds else id in traktEpisodeIds
            if (onTrakt) continue
            historyOutbox.mark(activeProfile, id, TraktHistoryOutbox.Op.ADD, item.lastWatched)
            queued++
        }
        if (queued > 0) Log.i(TAG, "Queued $queued local watched items missing on Trakt")
    }

    /**
     * Full playback progress sync with diff logic.
     *
     * For each LOCAL in-progress item where scrobbled == true:
     *   - On Trakt playback?        → keep local (more accurate position)
     *   - Not on playback, on watched? → mark as watched locally (finished on other app)
     *   - Not on either?            → keep local (remote absence never deletes local history)
     *
     * For each LOCAL in-progress item where scrobbled == false:
     *   → Never touched Trakt. Leave it alone.
     *
     * For each item on Trakt playback NOT in local:
     *   → Pull to Lumera (watched on other app)
     */
    /** Returns true when the sync completed. */
    suspend fun syncPlaybackProgress(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                // 1. Fetch Trakt playback progress
                val playbackResponse = withRateLimitRetry { traktSyncApi.getPlaybackProgress() }
                if (!playbackResponse.isSuccessful) {
                    Log.w(TAG, "Playback progress fetch failed: ${playbackResponse.code()}")
                    return@withContext false
                }
                val traktPlayback = playbackResponse.body() ?: emptyList()

                // 2. Build lookup: IMDb ID → TraktPlaybackItem
                val traktPlaybackIds = mutableMapOf<String, TraktPlaybackItem>()
                for (item in traktPlayback) {
                    val id = when (item.type) {
                        "movie" -> localIdFor(item.movie?.ids)
                        "episode" -> {
                            val showImdb = localIdFor(item.show?.ids) ?: continue
                            val ep = item.episode ?: continue
                            "$showImdb:${ep.season}:${ep.number}"
                        }
                        else -> null
                    }
                    if (id != null) traktPlaybackIds[id] = item
                }

                // 3. Fetch Trakt watched history with episode-level detail (Fix 2)
                // Fix #7: If this fails, we get null — skip removals entirely to prevent data loss
                val watchedData = fetchWatchedData()

                // 4. Process local scrobbled in-progress items
                val scrobbledItems = dao.getScrobbledInProgressItems()
                var markedWatched = 0

                for (local in scrobbledItems) {
                    // Fix 5: skip items currently being deleted to prevent race
                    if (local.id in pendingDeletes) continue

                    // Fix 1: strip stream index suffix for lookup
                    val normalizedId = normalizePlaybackId(local.id)

                    val onTraktPlayback = normalizedId in traktPlaybackIds

                    if (onTraktPlayback) {
                        // Still in progress on Trakt — keep local version (more accurate)
                        continue
                    }

                    // Fix #7: If watched data fetch failed, we can't determine if
                    // the item was cleared vs finished. Skip to avoid data loss.
                    if (watchedData == null) continue

                    // Not on Trakt playback. Check if the specific item was watched (Fix 2)
                    val onTraktWatched = if (local.type == "series") {
                        val parts = normalizedId.split(":")
                        if (parts.size >= 3) {
                            val showImdb = parts.dropLast(2).joinToString(":")
                            val season = parts[parts.size - 2].toIntOrNull()
                            val episode = parts[parts.size - 1].toIntOrNull()
                            season != null && episode != null && watchedData.isEpisodeWatched(showImdb, season, episode)
                        } else false
                    } else {
                        watchedData.isMovieWatched(local.id)
                    }

                    if (onTraktWatched) {
                        // Finished on another app → mark as watched locally
                        dao.upsertHistory(local.copy(watched = true))
                        markedWatched++
                        Log.d(TAG, "Marked watched (finished elsewhere): ${local.title}")
                    }
                    // Not on playback and not on watched: the local row stays. Trakt
                    // clearing or paging out a paused item must never delete local history.
                }

                // 5. Playback started on another device. Trakt reports a percentage; with the
                // runtime (extended=full) it becomes a measured position. Entries without a runtime
                // are skipped, so no 0/0 placeholder ever reaches Continue Watching, and the merge
                // never overwrites newer local progress, watched rows, dismissals or unwatch marks.
                val activeProfile = profileId
                var imported = 0
                if (activeProfile != null) {
                    val incoming = traktPlayback.mapNotNull { item ->
                        // No pause time = no way to tell whether it is newer than local progress.
                        val pausedAt = item.pausedAt?.let { parseIsoTimestamp(it) } ?: return@mapNotNull null
                        traktPlaybackEntry(item, pausedAt)
                    }
                    val blocked = pendingDeletes.toSet() + pendingChanges
                        .pending(activeProfile, TraktPendingChangeStore.Kind.PLAYBACK_DELETE).map { it.id }
                    val tombstones = dao.getHistoryTombstones(activeProfile).associate { it.itemId to it.deletedAt }
                    val writes = mergeTraktPlayback(dao.getAllWatchHistoryOnce(), incoming, blocked, tombstones)
                        .filter { it.id !in pendingDeletes }
                    if (writes.isNotEmpty()) dao.upsertHistoryItems(writes)
                    imported = writes.size
                }
                Log.i(TAG, "Playback sync: markedWatched=$markedWatched, imported=$imported")
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Playback progress sync failed", e)
                false
            }
        }
    }

    /**
     * Sync series next-up entries from Trakt.
     * For each watched show on Trakt, fetches the show's watched progress
     * to get the next episode, and updates the local series_next_up table.
     */
    /** Returns true when the sync completed. */
    suspend fun syncSeriesNextUp(): Boolean {
        val activeProfile = profileId ?: return false
        return withContext(Dispatchers.IO) {
            try {
                // Pull Trakt's watched movies and shows into local history (batched)
                val moviesResponse = withRateLimitRetry { traktSyncApi.getWatchedMovies() }
                val watchedMovies = if (moviesResponse.isSuccessful) moviesResponse.body().orEmpty() else emptyList()
                val traktWatchedMovieIds = watchedMovies.flatMap { localIdsFor(it.movie.ids) }.toSet()

                // Get all watched shows from Trakt
                val showsResponse = withRateLimitRetry { traktSyncApi.getWatchedShows() }
                if (!showsResponse.isSuccessful) {
                    importWatchedHistory(watchedMovies, emptyList())
                    Log.w(TAG, "Failed to fetch watched shows for next-up: ${showsResponse.code()}")
                    return@withContext false
                }
                val watchedShows = showsResponse.body() ?: return@withContext false
                importWatchedHistory(watchedMovies, watchedShows)
                profileId?.let { signalStore.recordWatched(it, watchedMovies, watchedShows) }

                val traktWatchedEpisodeIds = mutableSetOf<String>()
                for (show in watchedShows) {
                    val showIds = localIdsFor(show.show.ids)
                    show.seasons?.forEach { season ->
                        season.episodes?.forEach { ep ->
                            showIds.forEach { traktWatchedEpisodeIds.add("$it:${season.number}:${ep.number}") }
                        }
                    }
                }

                var updated = 0
                var rateLimited = false
                for (show in watchedShows) {
                    val imdbId = localIdFor(show.show.ids) ?: continue
                    val traktSlug = show.show.ids.slug ?: show.show.ids.trakt?.toString() ?: continue

                    try {
                        val progressResponse = withRateLimitRetry { traktSyncApi.getShowProgress(traktSlug) }
                        if (progressResponse.code() == 429) {
                            // Still throttled after honoring Retry-After: stop instead of
                            // silently skipping every remaining show.
                            Log.w(TAG, "Trakt rate limit hit during next-up sync; stopping early")
                            rateLimited = true
                            break
                        }
                        if (!progressResponse.isSuccessful) continue
                        val progress = progressResponse.body() ?: continue

                        val nextEp = progress.nextEpisode
                        val existing = dao.getSeriesNextUp(activeProfile, imdbId)
                        if (nextEp != null) {
                            val airDate = nextEp.firstAired?.take(10)
                            val unchanged = existing != null &&
                                !existing.isComplete &&
                                existing.nextSeason == nextEp.season &&
                                existing.nextEpisode == nextEp.number
                            val revived = existing?.isComplete == true
                            val badgeState = when {
                                revived -> true
                                unchanged -> existing.isNewEpisode
                                else -> false
                            }

                            dao.upsertSeriesNextUp(
                                SeriesNextUpEntity(
                                    profileId = activeProfile,
                                    seriesId = imdbId,
                                    title = show.show.title ?: "Unknown",
                                    poster = existing?.poster,
                                    nextSeason = nextEp.season,
                                    nextEpisode = nextEp.number,
                                    nextEpisodeTitle = nextEp.title,
                                    nextReleased = airDate,
                                    isComplete = false,
                                    isNewEpisode = badgeState,
                                    updatedAt = if (unchanged) existing.updatedAt else parseIsoTimestamp(show.lastWatchedAt)
                                )
                            )
                            if (!unchanged) updated++
                        } else {
                            if (existing != null && !existing.isComplete) {
                                dao.upsertSeriesNextUp(existing.copy(isComplete = true, updatedAt = System.currentTimeMillis()))
                                updated++
                            }
                        }
                    } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                        com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to fetch progress for $traktSlug", e)
                    }
                }

                // Reverse sync: local watched rows Trakt doesn't list are re-queued for push
                // (watched_at = local lastWatched), never deleted. Skipped unless BOTH watched
                // fetches fully succeeded, so a 429/failed fetch can't misread "missing".
                if (moviesResponse.isSuccessful && showsResponse.isSuccessful) {
                    requeueLocalWatchedMissingOnTrakt(activeProfile, traktWatchedMovieIds, traktWatchedEpisodeIds)
                    drainHistoryOutbox(activeProfile)
                }

                Log.i(TAG, "Series next-up sync: updated $updated shows")
                !rateLimited
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Series next-up sync failed", e)
                false
            }
        }
    }

    /**
     * Fetches Trakt's watched movies and shows and imports them into local history.
     * Returns the number of rows written, or null if Trakt couldn't be read.
     */
    private suspend fun importWatchedHistory(): Int? {
        val movies = withRateLimitRetry { traktSyncApi.getWatchedMovies() }
        val shows = withRateLimitRetry { traktSyncApi.getWatchedShows() }
        if (!movies.isSuccessful || !shows.isSuccessful) {
            Log.w(TAG, "Watched history fetch failed: ${movies.code()}/${shows.code()}")
            return null
        }
        profileId?.let { signalStore.recordWatched(it, movies.body().orEmpty(), shows.body().orEmpty()) }
        return importWatchedHistory(movies.body().orEmpty(), shows.body().orEmpty())
    }

    /**
     * Upserts watched rows for Trakt titles/episodes not already watched locally, in one
     * batch. Local in-progress rows newer than Trakt's watch are left alone; see
     * [mergeTraktWatchedHistory]. History lives in the active profile's runtime tables.
     */
    private suspend fun importWatchedHistory(
        movies: List<TraktWatchedMovie>,
        shows: List<TraktWatchedShow>
    ): Int {
        val incoming = ArrayList<TraktWatchedEntry>()
        for (watched in movies) {
            val ids = localIdsFor(watched.movie.ids)
            val id = ids.firstOrNull() ?: continue
            incoming += TraktWatchedEntry(
                localIds = ids,
                entity = WatchHistoryEntity(
                    id = id,
                    title = watched.movie.title ?: "Unknown",
                    poster = null,
                    position = 0L,
                    duration = 0L,
                    lastWatched = parseIsoTimestamp(watched.lastWatchedAt),
                    type = "movie",
                    watched = true,
                    scrobbled = true
                )
            )
        }
        for (show in shows) {
            val showIds = localIdsFor(show.show.ids)
            val showId = showIds.firstOrNull() ?: continue
            val showTitle = show.show.title ?: "Unknown"
            show.seasons?.forEach { season ->
                season.episodes?.forEach { ep ->
                    incoming += TraktWatchedEntry(
                        localIds = showIds.map { "$it:${season.number}:${ep.number}" },
                        entity = WatchHistoryEntity(
                            id = "$showId:${season.number}:${ep.number}",
                            title = "S${season.number}:E${ep.number} - $showTitle",
                            poster = null,
                            position = 0L,
                            duration = 0L,
                            lastWatched = parseIsoTimestamp(ep.lastWatchedAt ?: show.lastWatchedAt),
                            type = "series",
                            watched = true,
                            scrobbled = true
                        )
                    )
                }
            }
        }
        // A local "Mark unwatched" Trakt hasn't confirmed yet beats what Trakt still reports.
        val pendingRemoves = profileId?.let { p ->
            historyOutbox.pending(p).filter { it.op == TraktHistoryOutbox.Op.REMOVE }.map { it.id }.toSet()
        }.orEmpty()
        if (pendingRemoves.isNotEmpty()) incoming.removeAll { e -> e.localIds.any { it in pendingRemoves } }
        if (incoming.isEmpty()) return 0
        val writes = mergeTraktWatchedHistory(dao.getAllWatchHistoryOnce(), incoming)
            .filter { it.id !in pendingDeletes }
        if (writes.isNotEmpty()) dao.upsertHistoryItems(writes)
        Log.i(TAG, "Watched import: ${writes.size} of ${incoming.size} rows written")
        return writes.size
    }

    /** Mark IDs as pending deletion so the sync poll doesn't re-add them. */
    fun markPendingDelete(ids: List<String>) {
        for (id in ids) {
            pendingDeletes.add(id)
            pendingDeletes.add(normalizePlaybackId(id))
        }
    }

    /** Remove IDs from pending deletion (e.g., user hit undo). */
    fun unmarkPendingDelete(ids: List<String>) {
        for (id in ids) {
            pendingDeletes.remove(id)
            pendingDeletes.remove(normalizePlaybackId(id))
        }
    }

    /** Reset stored activity timestamps (e.g., on profile switch). */
    fun resetActivityState() {
        lastWatchlistActivity = null
        lastPlaybackActivity = null
        lastWatchedActivity = null
        lastCollectionActivity = null
        collectionIds = null
        collectionProfileId = null
    }

    // ── Internal ──

    /**
     * Fetch the complete Trakt watchlist. Returns null if ANY page fails,
     * so callers never act on incomplete data. (Fix #3)
     */
    private suspend fun fetchAllTraktWatchlist(): List<TraktWatchlistItem>? {
        val allItems = mutableListOf<TraktWatchlistItem>()
        var page = 1

        while (true) {
            val response = withRateLimitRetry { traktSyncApi.getWatchlist(page = page, limit = 100) }
            if (!response.isSuccessful) {
                Log.w(TAG, "Trakt watchlist fetch failed on page $page: ${response.code()}")
                return null // Fail entirely — never return partial data
            }
            val items = response.body() ?: run {
                // A 2xx with no parseable body is a failure too: breaking here would
                // hand back a truncated list as if it were complete.
                Log.w(TAG, "Trakt watchlist page $page had no body")
                return null
            }
            if (items.isEmpty()) break
            allItems.addAll(items)
            if (items.size < 100) break
            page++
        }

        return allItems
    }

    /** Re-sends watchlist changes Trakt hasn't confirmed; clears each one it accepts. */
    private suspend fun retryPendingPushes(activeProfile: Int) {
        for (change in pendingStore.pending(activeProfile)) {
            val accepted = try {
                when (change.op) {
                    TraktWatchlistPendingStore.Op.ADD ->
                        pushToTrakt(listOf(WatchlistEntity(activeProfile, change.id, change.type, title = "", poster = null, addedAt = 0L)))
                    TraktWatchlistPendingStore.Op.REMOVE -> removeFromTrakt(change.id, change.type)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Retrying watchlist change failed", e)
                false
            }
            if (accepted) pendingStore.clear(activeProfile, change.id)
        }
    }

    /** Returns whether Trakt accepted the removal. */
    private suspend fun removeFromTrakt(itemId: String, type: String): Boolean {
        // Nothing Trakt can identify — treat as accepted so it doesn't stay pending forever.
        val ids = traktIdsFor(itemId) ?: return true
        val item = listOf(TraktSyncItem(ids = ids))
        val body = if (type == "movie") TraktSyncRequest(movies = item)
                   else TraktSyncRequest(shows = item)
        val response = traktSyncApi.removeFromWatchlist(body)
        if (!response.isSuccessful) Log.w(TAG, "Trakt watchlist remove failed: ${response.code()}")
        return response.isSuccessful
    }

    /** Returns whether Trakt accepted the items (true when there was nothing to send). */
    private suspend fun pushToTrakt(items: List<WatchlistEntity>): Boolean {
        val movies = items.filter { it.type == "movie" }
            .mapNotNull { item -> traktIdsFor(item.id)?.let { TraktSyncItem(ids = it) } }
        val shows = items.filter { it.type == "series" }
            .mapNotNull { item -> traktIdsFor(item.id)?.let { TraktSyncItem(ids = it) } }

        val body = TraktSyncRequest(
            movies = movies.ifEmpty { null },
            shows = shows.ifEmpty { null }
        )

        Log.d(TAG, "pushToTrakt: movies=${movies.size}, shows=${shows.size}")
        if (movies.isNotEmpty() || shows.isNotEmpty()) {
            val response = traktSyncApi.addToWatchlist(body)
            Log.d(TAG, "pushToTrakt response: ${response.code()}")
            if (!response.isSuccessful) {
                Log.w(TAG, "Trakt watchlist push failed: ${response.code()} - ${response.errorBody()?.string()}")
            }
            return response.isSuccessful
        }
        return true
    }

    /**
     * Watched data from Trakt with episode-level granularity. (Fix 2)
     */
    private class WatchedData(
        val movieIds: Set<String>,
        val episodeMap: Map<String, Set<Pair<Int, Int>>> // showImdbId → set of (season, episode)
    ) {
        fun isMovieWatched(imdbId: String) = imdbId in movieIds
        fun isEpisodeWatched(showImdbId: String, season: Int, episode: Int): Boolean {
            return episodeMap[showImdbId]?.contains(Pair(season, episode)) ?: false
        }
    }

    /**
     * Fetch watched history with episode-level detail.
     * Returns null on failure so callers can skip removal logic. (Fix #7)
     */
    private suspend fun fetchWatchedData(): WatchedData? {
        val movieIds = mutableSetOf<String>()
        val episodeMap = mutableMapOf<String, MutableSet<Pair<Int, Int>>>()
        try {
            val moviesResponse = withRateLimitRetry { traktSyncApi.getWatchedMovies() }
            if (!moviesResponse.isSuccessful) return null
            moviesResponse.body()?.forEach { movieIds.addAll(localIdsFor(it.movie.ids)) }

            val showsResponse = withRateLimitRetry { traktSyncApi.getWatchedShows() }
            if (!showsResponse.isSuccessful) return null
            showsResponse.body()?.forEach { show ->
                val showIds = localIdsFor(show.show.ids)
                if (showIds.isEmpty()) return@forEach
                val episodes = mutableSetOf<Pair<Int, Int>>()
                show.seasons?.forEach { season ->
                    season.episodes?.forEach { ep ->
                        episodes.add(Pair(season.number, ep.number))
                    }
                }
                showIds.forEach { episodeMap.getOrPut(it) { mutableSetOf() }.addAll(episodes) }
            }
        } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to fetch watched history", e)
            return null
        }
        return WatchedData(movieIds, episodeMap)
    }

    /**
     * Deletes the Trakt playback entry for [localId]. Returns true when Trakt no longer holds it
     * (deleted, or nothing to delete) and false when the attempt failed; a failure stays queued
     * ([TraktPendingChangeStore.Kind.PLAYBACK_DELETE]) and [TraktIntegration.drainPending] retries it.
     */
    suspend fun deletePlaybackFromTrakt(localId: String): Boolean {
        if (traktAuthManager.getAccessToken() == null) return true
        val normalizedId = normalizePlaybackId(localId)
        val profile = profileId
        if (profile != null) {
            pendingChanges.mark(
                profile, TraktPendingChangeStore.Kind.PLAYBACK_DELETE, normalizedId, "playback",
                TraktPendingChangeStore.Op.REMOVE
            )
        }
        val ok = deletePlaybackOnce(localId, normalizedId)
        if (ok && profile != null) {
            pendingChanges.clear(profile, TraktPendingChangeStore.Kind.PLAYBACK_DELETE, normalizedId)
        }
        return ok
    }

    /** Retry entry point for the drain: re-runs a queued playback deletion. */
    suspend fun retryPlaybackDelete(localId: String): Boolean =
        deletePlaybackOnce(localId, normalizePlaybackId(localId))

    private suspend fun deletePlaybackOnce(localId: String, normalizedId: String): Boolean {
        pendingDeletes.add(normalizedId)
        pendingDeletes.add(localId)
        return withContext(Dispatchers.IO) {
            try {
                val response = traktSyncApi.getPlaybackProgress()
                if (!response.isSuccessful) return@withContext false
                val items = response.body() ?: return@withContext false
                var allOk = true
                for (item in items) {
                    val traktId = when (item.type) {
                        "movie" -> localIdFor(item.movie?.ids)
                        "episode" -> {
                            val showImdb = localIdFor(item.show?.ids) ?: continue
                            val ep = item.episode ?: continue
                            "$showImdb:${ep.season}:${ep.number}"
                        }
                        else -> null
                    } ?: continue

                    if (traktId == normalizedId) {
                        val playbackId = item.id ?: continue
                        val deleteResponse = traktSyncApi.deletePlaybackItem(playbackId)
                        Log.d(TAG, "Deleted playback $playbackId from Trakt: ${deleteResponse.code()}")
                        // 404 = already gone.
                        if (!deleteResponse.isSuccessful && deleteResponse.code() != 404) allOk = false
                    }
                }
                allOk
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Failed to delete playback from Trakt", e)
                false
            } finally {
                pendingDeletes.remove(normalizedId)
                pendingDeletes.remove(localId)
            }
        }
    }

    private suspend fun pullFromTrakt(items: List<TraktWatchlistItem>, activeProfile: Int) {
        for (item in items) {
            val (id, title, type) = when (item.type) {
                "movie" -> Triple(
                    localIdFor(item.movie?.ids) ?: continue,
                    item.movie?.title ?: "Unknown",
                    "movie"
                )
                "show" -> Triple(
                    localIdFor(item.show?.ids) ?: continue,
                    item.show?.title ?: "Unknown",
                    "series"
                )
                else -> continue
            }

            dao.addToWatchlist(
                WatchlistEntity(
                    profileId = activeProfile,
                    id = id,
                    type = type,
                    title = title,
                    poster = null,
                    // Trakt's own listed_at, so "Recently added" is right on a fresh device too.
                    addedAt = item.listedAt?.let { parseIsoTimestamp(it) } ?: System.currentTimeMillis()
                )
            )
        }
    }

    private fun parseIsoTimestamp(iso: String?): Long {
        if (iso == null) return System.currentTimeMillis()
        return try {
            java.time.Instant.parse(iso).toEpochMilli()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }
}
