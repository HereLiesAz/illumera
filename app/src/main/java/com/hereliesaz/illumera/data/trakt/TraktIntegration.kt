package com.hereliesaz.illumera.data.trakt

import android.util.Log
import com.hereliesaz.illumera.data.model.trakt.TraktSyncItem
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What the Settings > Trakt dialog shows about the last sync. */
data class TraktSyncStatus(val lastSuccessAtMs: Long? = null, val lastError: String? = null)

/**
 * Trakt writes that have a durable retry queue but no home in [TraktSyncManager]: collection
 * changes and "hidden from recommendations" (Dislike), plus the lifecycle hooks that must clear
 * every piece of Trakt-derived state (disconnect, profile deletion) and the sync status the
 * Settings dialog shows.
 */
@Singleton
class TraktIntegration @Inject constructor(
    private val traktSyncManager: TraktSyncManager,
    private val traktAuthManager: TraktAuthManager,
    private val traktSyncApi: TraktSyncApiService,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val historyOutbox: TraktHistoryOutbox,
    private val watchlistPending: TraktWatchlistPendingStore,
    private val pendingChanges: TraktPendingChangeStore
) {
    private val _status = MutableStateFlow(TraktSyncStatus())
    val status: StateFlow<TraktSyncStatus> = _status.asStateFlow()

    /** Records the outcome of a full sync (Settings shows it; null error = success). */
    fun recordSync(error: String?) {
        _status.value = if (error == null) TraktSyncStatus(System.currentTimeMillis(), null)
        else _status.value.copy(lastError = error)
    }

    /** Adds/removes [id] in the Trakt collection; queued for retry until Trakt accepts it. */
    suspend fun setInCollection(id: String, type: String, inCollection: Boolean): Boolean {
        if (traktAuthManager.getAccessToken() == null) return false
        val profile = profileConfigurationManager.getLastActiveProfileId() ?: return false
        if (traktIdsFor(id) == null) return false
        pendingChanges.mark(
            profile, TraktPendingChangeStore.Kind.COLLECTION, id, type,
            if (inCollection) TraktPendingChangeStore.Op.ADD else TraktPendingChangeStore.Op.REMOVE
        )
        val ok = if (inCollection) traktSyncManager.pushAddToCollection(id, type)
        else traktSyncManager.pushRemoveFromCollection(id, type)
        if (ok) pendingChanges.clear(profile, TraktPendingChangeStore.Kind.COLLECTION, id)
        return ok
    }

    /**
     * Hides/unhides a title in Trakt's personalised recommendations (`users/hidden/recommendations`).
     * Only that section: it does not touch history, watchlist, calendar or progress, so a Dislike
     * stays a pure "stop suggesting this" signal and is reversible by clearing the verdict.
     */
    suspend fun setHiddenFromRecommendations(id: String, type: String, hidden: Boolean): Boolean {
        if (traktAuthManager.getAccessToken() == null) return false
        val profile = profileConfigurationManager.getLastActiveProfileId() ?: return false
        if (traktIdsFor(id) == null) return false
        pendingChanges.mark(
            profile, TraktPendingChangeStore.Kind.HIDDEN, id, type,
            if (hidden) TraktPendingChangeStore.Op.ADD else TraktPendingChangeStore.Op.REMOVE
        )
        val ok = sendHidden(id, type, hidden)
        if (ok) pendingChanges.clear(profile, TraktPendingChangeStore.Kind.HIDDEN, id)
        return ok
    }

    /** Ids with an unconfirmed hidden change, so a Trakt-hidden import never undoes them. */
    fun pendingHiddenIds(profileId: Int): Set<String> =
        pendingChanges.pending(profileId, TraktPendingChangeStore.Kind.HIDDEN).map { it.id }.toSet()

    /** Re-sends every unconfirmed collection / hidden change. Safe to call often. */
    suspend fun drainPending() {
        if (traktAuthManager.getAccessToken() == null) return
        val profile = profileConfigurationManager.getLastActiveProfileId() ?: return
        for (change in pendingChanges.pending(profile)) {
            val add = change.op == TraktPendingChangeStore.Op.ADD
            val ok = when (change.kind) {
                TraktPendingChangeStore.Kind.COLLECTION ->
                    if (add) traktSyncManager.pushAddToCollection(change.id, change.type)
                    else traktSyncManager.pushRemoveFromCollection(change.id, change.type)
                TraktPendingChangeStore.Kind.HIDDEN -> sendHidden(change.id, change.type, add)
                TraktPendingChangeStore.Kind.PLAYBACK_DELETE -> traktSyncManager.retryPlaybackDelete(change.id)
            }
            if (ok) pendingChanges.clear(profile, change.kind, change.id)
        }
        traktSyncManager.drainHistoryOutbox(profile)
    }

    /**
     * Forgets everything derived from the Trakt account of [profileId]: queued pushes, activity
     * timestamps, the collection cache and the sync status. Call after a disconnect and when the
     * profile is deleted, so a later connection (possibly another Trakt account, possibly a new
     * profile that reuses the numeric id) never replays or diffs against the old account's state.
     */
    fun clearDerivedState(profileId: Int) {
        historyOutbox.clearProfile(profileId)
        watchlistPending.clearProfile(profileId)
        pendingChanges.clearProfile(profileId)
        traktSyncManager.resetActivityState()
        _status.value = TraktSyncStatus()
    }

    private suspend fun sendHidden(id: String, type: String, hidden: Boolean): Boolean {
        val ids = traktIdsFor(id) ?: return false
        return withContext(Dispatchers.IO) {
            try {
                val item = listOf(TraktSyncItem(ids = ids))
                val body = if (type == "movie") TraktSyncRequest(movies = item) else TraktSyncRequest(shows = item)
                val response = if (hidden) traktSyncApi.addHiddenItems(HIDDEN_RECOMMENDATIONS, body)
                else traktSyncApi.removeHiddenItems(HIDDEN_RECOMMENDATIONS, body)
                if (!response.isSuccessful) Log.w(TAG, "Trakt hidden ${if (hidden) "add" else "remove"} failed: ${response.code()}")
                response.isSuccessful
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Trakt hidden push failed; queued", e)
                false
            }
        }
    }

    companion object {
        private const val TAG = "TraktIntegration"
        internal const val HIDDEN_RECOMMENDATIONS = "recommendations"
    }
}
