package com.hereliesaz.illumera.data.taste

import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.player.PlaybackTrackSelectionStore
import com.hereliesaz.illumera.data.player.SourceSelectionStore
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.trakt.TraktSyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The card menu's "Remove", per context (see RemoveContext). */
@Singleton
class TitleRemovalService @Inject constructor(
    private val dao: AddonDao,
    private val traktSyncManager: TraktSyncManager,
    private val sourceSelectionStore: SourceSelectionStore,
    private val playbackTrackSelectionStore: PlaybackTrackSelectionStore,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val dismissals: ContinueWatchingDismissals,
    private val hiddenTitles: HiddenTitlesStore,
    private val tasteStore: TasteStore
) {
    /**
     * Continue Watching only: deletes the title's unfinished history rows and next-up entry and
     * records a dismissal. Watched marks stay. [ids] are every id the card is known by.
     */
    suspend fun removeFromContinueWatching(
        profileId: Int,
        canonicalId: String,
        type: String,
        ids: Collection<String>,
        traktAvailable: Boolean
    ) {
        dismissals.dismiss(ids + canonicalId)
        withContext(Dispatchers.IO) {
            // DAO work only under the runtime lock; the Trakt calls follow once it is released
            // (the playback deletes are queued, so their order against the DAO work is safe).
            val rows = profileConfigurationManager.withActiveProfileRuntime(profileId) {
                val rows = historyRows(canonicalId, type).filter { !it.watched }
                rows.forEach { dao.deleteHistoryItem(it.id) }
                if (type != "movie") dao.deleteSeriesNextUp(profileId, canonicalId)
                rows
            }
            if (traktAvailable) {
                bestEffort { rows.filter { it.scrobbled }.forEach { traktSyncManager.deletePlaybackFromTrakt(it.id) } }
            }
            saveRuntimeState()
        }
    }

    /**
     * Forgets the title: watchlist, every history row, next-up, remembered sources and tracks, and
     * its Trakt progress and watched marks so a later import does not bring it back.
     */
    suspend fun forget(
        profileId: Int,
        canonicalId: String,
        type: String,
        traktAvailable: Boolean
    ) {
        withContext(Dispatchers.IO) {
            // Local (DAO and store) work under the runtime lock; Trakt / wutch calls after it.
            var watchlistPush: (suspend () -> Unit)? = null
            val rows = profileConfigurationManager.withActiveProfileRuntime(profileId) {
                val rows = historyRows(canonicalId, type)
                watchlistPush = traktSyncManager.removeFromWatchlistLocal(
                    profileId, canonicalId, type, syncToTrakt = traktAvailable
                )
                if (type == "movie") {
                    dao.deleteHistoryItem(canonicalId)
                    sourceSelectionStore.clearSelection(canonicalId)
                    playbackTrackSelectionStore.clearSelection(canonicalId)
                } else {
                    dao.deleteSeriesHistory("$canonicalId:%")
                    dao.deleteSeriesNextUp(profileId, canonicalId)
                    sourceSelectionStore.clearSelectionsForPrefix(canonicalId)
                    playbackTrackSelectionStore.clearSelectionsForPrefix(canonicalId)
                }
                rows
            }
            bestEffort { watchlistPush?.invoke() }
            if (traktAvailable) {
                bestEffort {
                    rows.filter { it.scrobbled }.forEach { traktSyncManager.deletePlaybackFromTrakt(it.id) }
                    if (type == "movie") {
                        if (rows.any { it.watched }) traktSyncManager.pushMovieUnwatched(canonicalId)
                    } else {
                        val watched = rows.filter { it.watched }
                            .mapNotNull { seasonEpisodeOf(canonicalId, it.id) }
                        if (watched.isNotEmpty()) {
                            traktSyncManager.pushSeriesEpisodesWatched(canonicalId, watched, watched = false)
                        }
                    }
                }
            }
            dismissals.dismiss(listOf(canonicalId))
            saveRuntimeState()
        }
    }

    /** The active profile's hidden title ids, for screens that filter their own lists. */
    val hiddenIds get() = hiddenTitles.ids

    /** Hides the title from this profile's rows, search and suggestions. */
    fun hide(ids: Collection<String>, type: String = "movie", title: String? = null, poster: String? = null) =
        hiddenTitles.hide(ids, type, title, poster)

    /** The active profile's hidden entries, for the Library's Hidden filter. */
    val hiddenEntries get() = hiddenTitles.entries

    /** Whether the viewer's verdict on any of [ids] is Don't like (which Trakt also lists as hidden). */
    fun isDisliked(ids: Collection<String>): Boolean =
        tasteStore.tasteOf(*ids.toTypedArray()) == Taste.DISLIKE

    /** Un-hides the title under every alias of [ids]. */
    fun unhide(ids: Collection<String>) = hiddenTitles.unhide(ids)

    /** Caches art resolved for an older hide that had no name or poster. */
    fun rememberHiddenArt(key: String, title: String?, poster: String?) =
        hiddenTitles.rememberArt(key, title, poster)

    private suspend fun historyRows(canonicalId: String, type: String) =
        if (type == "movie") listOfNotNull(dao.getHistoryItem(canonicalId))
        else dao.getSeriesEpisodeHistory("$canonicalId:%") + listOfNotNull(dao.getHistoryItem(canonicalId))

    // Runs outside the runtime lock: saveActiveRuntimeState takes the same non-reentrant mutex.
    private suspend fun saveRuntimeState() = bestEffort { profileConfigurationManager.saveActiveRuntimeState() }

    private suspend fun bestEffort(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.w("TitleRemovalService", "Removal cleanup failed", e)
        }
    }

    companion object {
        /** (season, episode) of an episode history id "seriesId:season:episode", else null. */
        internal fun seasonEpisodeOf(seriesId: String, playbackId: String): Pair<Int, Int>? {
            if (!playbackId.startsWith("$seriesId:")) return null
            val parts = playbackId.removePrefix("$seriesId:").split(":")
            if (parts.size < 2) return null
            val season = parts[0].toIntOrNull() ?: return null
            val episode = parts[1].toIntOrNull() ?: return null
            return season to episode
        }
    }
}
