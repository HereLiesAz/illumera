package com.hereliesaz.illumera.ui.components

import androidx.compose.ui.window.PopupProperties

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.LibraryAddCheck
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Recommend
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ThumbUpOffAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.SeriesNextUpEntity
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.WatchlistEntity
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteStore
import com.hereliesaz.illumera.data.taste.hidesId
import com.hereliesaz.illumera.data.taste.TitleRemovalService
import com.hereliesaz.illumera.data.trakt.TraktSyncManager
import com.hereliesaz.illumera.data.trakt.traktIdsFor
import com.hereliesaz.illumera.data.wutch.WutchManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

/**
 * Opens "More Like This" for a title: (type, id, title). Provided once by MainActivity so every
 * card's menu and the Details page can open it without threading a callback through each card.
 */
val LocalOpenMoreLikeThis = staticCompositionLocalOf<((type: String, id: String, title: String) -> Unit)?> { null }

/** A small, screen-agnostic target for card context actions. */
data class MediaActionTarget(
    val id: String,
    val type: String,
    val title: String,
    val poster: String? = null,
    val videos: List<MetaVideo> = emptyList(),
    val addonBaseUrl: String? = null,
    val parentSeriesId: String? = null,
    val parentSeriesTitle: String? = null,
    val parentSeriesPoster: String? = null,
    val season: Int? = null,
    val episode: Int? = null
) {
    val key: String
        get() = if (type == "episode") {
            "episode:${parentSeriesId ?: id}:${season ?: 0}:${episode ?: 0}"
        } else {
            "$type:$id"
        }

    fun forEpisode(video: MetaVideo): MediaActionTarget = MediaActionTarget(
        id = video.id,
        type = "episode",
        title = video.title,
        poster = video.thumbnail ?: poster,
        addonBaseUrl = addonBaseUrl,
        parentSeriesId = id,
        parentSeriesTitle = title,
        parentSeriesPoster = poster,
        season = video.season,
        episode = video.episode
    )

    companion object {
        fun fromMeta(item: MetaItem): MediaActionTarget = MediaActionTarget(
            id = item.id,
            type = item.type,
            title = item.name,
            poster = item.poster,
            videos = item.videos.orEmpty(),
            addonBaseUrl = item.addonBaseUrl
        )
    }
}

/** What Trakt holds about one title, for the Details page: collection membership and the viewer's rating. */
data class TraktTitleState(
    val connected: Boolean = false,
    val inCollection: Boolean = false,
    val rating: Int? = null
)

data class MediaActionState(
    val inWatchlist: Boolean = false,
    val watched: Boolean = false,
    val traktAvailable: Boolean = false,
    val inTraktCollection: Boolean = false,
    val taste: Taste? = null
)

private data class ResolvedMediaTarget(
    val canonicalId: String,
    val type: String,
    val title: String,
    val poster: String?,
    val videos: List<MetaVideo>,
    val traktAvailable: Boolean,
    val genres: List<String> = emptyList()
)

@HiltViewModel
class MediaActionsViewModel @Inject constructor(
    private val dao: AddonDao,
    private val repository: AddonRepository,
    private val traktSyncManager: TraktSyncManager,
    private val wutchManager: WutchManager,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val tasteStore: TasteStore,
    private val tmdbService: com.hereliesaz.illumera.data.tmdb.TmdbService,
    // Addon `library` event resource (Stremio protocol) for watched/unwatched marks.
    private val addonEvents: com.hereliesaz.illumera.data.repository.AddonEventDispatcher,
    private val titleRemovalService: TitleRemovalService,
    // Retry-queued Trakt collection / hidden-recommendation writes (see TraktIntegration).
    private val traktIntegration: com.hereliesaz.illumera.data.trakt.TraktIntegration,
    // Pushes local library changes to the Stremio account after the action.
    private val stremioLibrarySyncManager: com.hereliesaz.illumera.data.auth.StremioLibrarySyncManager,
    // Love / Like / Don't like are Trakt ratings (10 / 8 / 2); see TraktSignalSyncer.
    private val traktSignalSyncer: com.hereliesaz.illumera.data.trakt.TraktSignalSyncer
) : ViewModel() {

    suspend fun loadState(target: MediaActionTarget): MediaActionState = withContext(Dispatchers.IO) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value
            ?: return@withContext MediaActionState()
        // Only DAO / local reads under the runtime lock; the collection check may fetch from Trakt.
        val (resolved, local) = profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
            val resolved = resolveTarget(target)
            val inWatchlist = dao.isInWatchlist(ownerProfileId, resolved.canonicalId)
            val watched = when (target.type) {
                "episode" -> episodeWatched(resolved.canonicalId, target.season, target.episode)
                "series", "tv" -> seriesWatched(resolved.canonicalId, resolved.videos)
                else -> dao.getHistoryItem(resolved.canonicalId)?.watched == true
            }
            resolved to MediaActionState(
                inWatchlist = inWatchlist,
                watched = watched,
                traktAvailable = resolved.traktAvailable,
                taste = tasteStore.tasteOf(resolved.canonicalId, target.parentSeriesId, target.id)
            )
        }
        local.copy(
            inTraktCollection = resolved.traktAvailable &&
                traktSyncManager.isInTraktCollection(resolved.canonicalId)
        )
    }

    /** Trakt-backed state of [target] (not connected or no Trakt identity: [TraktTitleState] defaults). */
    suspend fun traktTitleState(target: MediaActionTarget): TraktTitleState = withContext(Dispatchers.IO) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value
            ?: return@withContext TraktTitleState()
        val resolved = profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) { resolveTarget(target) }
        if (!resolved.traktAvailable || !traktSyncManager.isTraktConnected()) {
            TraktTitleState()
        } else {
            TraktTitleState(
                connected = true,
                inCollection = traktSyncManager.isInTraktCollection(resolved.canonicalId),
                rating = traktSyncManager.traktRatingFor(resolved.canonicalId, target.id, target.parentSeriesId)
            )
        }
    }

    /** Adds/removes the title in the Trakt collection (queued for retry); true once Trakt accepted it. */
    suspend fun setTraktCollection(target: MediaActionTarget, inCollection: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return@withContext false
            val resolved = profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) { resolveTarget(target) }
            resolved.traktAvailable &&
                traktIntegration.setInCollection(resolved.canonicalId, resolved.type, inCollection)
        }

    /**
     * Runs [post] (the Trakt / wutch / Stremio half of an action) after the profile-runtime lock
     * was released, so a slow or rate-limited network call never blocks every other runtime user.
     * Skipped when the viewer switched profile meanwhile: the local change is already stored and
     * the queues / next sync reconcile it, whereas the network layer would use the new profile's account.
     */
    private suspend fun runAfterRelease(ownerProfileId: Int, post: (suspend () -> Unit)?) {
        if (post == null) return
        if (profileConfigurationManager.getLastActiveProfileId() != ownerProfileId) return
        post()
    }

    /** Marks [ids] scrobbled once Trakt confirmed their push (a brief re-entry of the runtime lock). */
    private suspend fun markScrobbled(ownerProfileId: Int, ids: List<String>) {
        profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
            ids.forEach { dao.markHistoryScrobbled(it) }
        }
    }

    fun toggleWatchlist(target: MediaActionTarget) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val post: suspend () -> Unit = profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
                val resolved = resolveTarget(target)
                if (dao.isInWatchlist(ownerProfileId, resolved.canonicalId)) {
                    val push = traktSyncManager.removeFromWatchlistLocal(
                        ownerProfileId, resolved.canonicalId, resolved.type,
                        syncToTrakt = resolved.traktAvailable
                    )
                    val afterRelease: suspend () -> Unit = {
                        push?.invoke()
                        if (resolved.traktAvailable) {
                            wutchManager.onWatchlistChanged(resolved.canonicalId, added = false)
                        }
                    }
                    afterRelease
                } else {
                    val entity = WatchlistEntity(
                        profileId = ownerProfileId,
                        id = resolved.canonicalId,
                        type = resolved.type,
                        title = resolved.title,
                        poster = resolved.poster,
                        addedAt = System.currentTimeMillis()
                    )
                    val push = traktSyncManager.addToWatchlistLocal(entity, syncToTrakt = resolved.traktAvailable)
                    val afterRelease: suspend () -> Unit = {
                        push?.invoke()
                        if (resolved.traktAvailable) {
                            wutchManager.onWatchlistChanged(resolved.canonicalId, added = true)
                        }
                    }
                    afterRelease
                }
            }
            runAfterRelease(ownerProfileId, post)
            stremioLibrarySyncManager.requestSync()
        }
    }

    fun toggleWatched(target: MediaActionTarget, currentlyWatched: Boolean) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val post = profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
                val resolved = resolveTarget(target)
                when (target.type) {
                    "episode" -> toggleEpisodeWatched(target, resolved, currentlyWatched, ownerProfileId)
                    "series", "tv" -> toggleSeriesWatched(
                        target = target,
                        resolved = resolved,
                        currentlyWatched = currentlyWatched,
                        ownerProfileId = ownerProfileId
                    )
                    else -> toggleMovieWatched(resolved, currentlyWatched, ownerProfileId)
                }
            }
            runAfterRelease(ownerProfileId, post)
            stremioLibrarySyncManager.requestSync()
        }
    }

    fun toggleTraktLibrary(target: MediaActionTarget, currentlyInLibrary: Boolean) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) { resolveTarget(target) }
            if (!resolved.traktAvailable) return@launch
            runAfterRelease(ownerProfileId) {
                traktIntegration.setInCollection(resolved.canonicalId, resolved.type, !currentlyInLibrary)
            }
        }
    }

    /** The menu's "Remove" (see [RemoveContext]). Episodes have none. */
    fun remove(target: MediaActionTarget, context: RemoveContext) {
        if (target.type == "episode") return
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (context is RemoveContext.Custom) {
                context.action(target)
                return@launch
            }
            val resolved = resolveTarget(target)
            val ids = setOf(target.id, resolved.canonicalId)
            val type = if (resolved.type == "movie") "movie" else "series"
            when (context) {
                RemoveContext.ContinueWatching -> titleRemovalService.removeFromContinueWatching(
                    ownerProfileId, resolved.canonicalId, type, ids, resolved.traktAvailable
                )
                RemoveContext.Library -> {
                    titleRemovalService.forget(
                        ownerProfileId, resolved.canonicalId, type, resolved.traktAvailable
                    )
                    // "Removed here and on Trakt" includes the Trakt Library (collection) entry.
                    if (resolved.traktAvailable && traktSyncManager.isInTraktCollection(resolved.canonicalId)) {
                        traktIntegration.setInCollection(resolved.canonicalId, resolved.type, false)
                    }
                }
                RemoveContext.HideTitle -> {
                    // TMDB-sourced screens know titles only by TMDB id.
                    val tmdbId = try {
                        tmdbService.ensureTmdbId(resolved.canonicalId, tmdbService.normalizeMediaType(resolved.type))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    // The IMDb alias too, so a title hidden from a TMDB rail (known as "tmdb:N")
                    // also leaves the Home rows, which carry IMDb ids.
                    val imdbAlias = tmdbId?.removePrefix("tmdb:")?.toIntOrNull()?.let { n ->
                        try {
                            tmdbService.tmdbToImdb(n, tmdbService.normalizeMediaType(resolved.type))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }
                    val hideIds = ids + listOfNotNull(
                        resolved.canonicalId, tmdbId?.removePrefix("tmdb:")?.let { "tmdb:$it" }, imdbAlias
                    )
                    titleRemovalService.hide(hideIds, type, resolved.title, resolved.poster)
                    // Also hidden on the account when one is connected (queued, retried), so the
                    // account can undo it; episodes map to their show and never get here.
                    if (target.type != "episode") traktIntegration.hideTitle(hideIds, type)
                }
                is RemoveContext.Custom -> Unit
            }
            // Library / Continue Watching removals change history and bookmarks the account holds.
            stremioLibrarySyncManager.requestSync()
        }
    }

    /** Active profile's verdicts, for screens that show them live (Details). */
    val tastes = tasteStore.entries

    /** Titles removed with the card menu's "Remove", for screens that filter their own lists. */
    val hiddenIds = titleRemovalService.hiddenIds

    /**
     * Records Like / Love / Don't like (null clears). An episode's verdict is its show's.
     * Love also adds the title to the Trakt library; Don't like hides it from every row.
     */
    fun setTaste(target: MediaActionTarget, taste: Taste?) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
                val resolved = resolveTarget(target)
                // TMDB-sourced screens (More like this) know titles only by TMDB id.
                val tmdbId = try {
                    tmdbService.ensureTmdbId(resolved.canonicalId, tmdbService.normalizeMediaType(resolved.type))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                val ids = listOfNotNull(
                    resolved.canonicalId,
                    target.parentSeriesId,
                    target.id.takeIf { target.type != "episode" },
                    tmdbId?.removePrefix("tmdb:")?.let { "tmdb:$it" }
                )
                val previousTaste = tasteStore.tasteOf(resolved.canonicalId, target.parentSeriesId, target.id)
                tasteStore.set(ids, resolved.type, resolved.title, taste, resolved.genres)
                // Mirrors the verdict to Trakt (rating 10 / 8 / 2, or remove) when connected and
                // enabled in Trakt settings; a failed send is retried from the outbox.
                traktSignalSyncer.pushVerdict(ownerProfileId, ids, resolved.type, resolved.title, taste)
                if (taste == Taste.LOVE && resolved.traktAvailable &&
                    !traktSyncManager.isInTraktCollection(resolved.canonicalId)
                ) {
                    traktIntegration.setInCollection(resolved.canonicalId, resolved.type, true)
                }
                // Don't like also hides the title from Trakt's recommendations; clearing it undoes that.
                if (resolved.traktAvailable) {
                    if (taste == Taste.DISLIKE) {
                        traktIntegration.setHiddenFromRecommendations(resolved.canonicalId, resolved.type, true)
                    } else if (previousTaste == Taste.DISLIKE &&
                        // A title also hidden with "Remove" stays hidden on the account.
                        !titleRemovalService.hiddenIds.value.hidesId(resolved.canonicalId)
                    ) {
                        traktIntegration.setHiddenFromRecommendations(resolved.canonicalId, resolved.type, false)
                    }
                }
            }
        }
    }

    private suspend fun resolveTarget(target: MediaActionTarget): ResolvedMediaTarget {
        val baseType = if (target.type == "episode") "series" else target.type
        val baseId = target.parentSeriesId ?: target.id
        val resolvedMeta = try {
            repository.resolveMetaDetails(baseType, baseId, target.addonBaseUrl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val canonicalId = resolvedMeta?.id
            ?.takeIf { it.startsWith("tt") }
            ?: baseId
        val resolvedType = if (baseType == "tv") "series" else baseType
        return ResolvedMediaTarget(
            canonicalId = canonicalId,
            type = resolvedType,
            title = resolvedMeta?.name
                ?: target.parentSeriesTitle
                ?: target.title,
            poster = resolvedMeta?.poster
                ?: target.parentSeriesPoster
                ?: target.poster,
            videos = target.videos.ifEmpty { resolvedMeta?.videos.orEmpty() },
            traktAvailable = traktIdsFor(canonicalId) != null,
            genres = resolvedMeta?.genres.orEmpty()
        )
    }

    /** Local (DAO) half under the runtime lock; the returned action is the network half. */
    private suspend fun toggleMovieWatched(
        resolved: ResolvedMediaTarget,
        currentlyWatched: Boolean,
        ownerProfileId: Int
    ): (suspend () -> Unit)? {
        addonEvents.library(
            "movie", resolved.canonicalId,
            if (currentlyWatched) com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.UNWATCHED else com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.WATCHED
        )
        if (currentlyWatched) {
            dao.deleteHistoryItem(resolved.canonicalId)
            if (!resolved.traktAvailable) return null
            return { traktSyncManager.pushMovieUnwatched(resolved.canonicalId); Unit }
        }

        val existing = dao.getHistoryItem(resolved.canonicalId)
        dao.upsertHistory(
            WatchHistoryEntity(
                id = resolved.canonicalId,
                title = resolved.title,
                poster = resolved.poster ?: existing?.poster,
                position = existing?.position ?: 0L,
                duration = existing?.duration ?: 0L,
                lastWatched = System.currentTimeMillis(),
                type = "movie",
                watched = true,
                scrobbled = existing?.scrobbled ?: false
            )
        )
        if (!resolved.traktAvailable) return null
        return {
            // `scrobbled` only on a confirmed push; a failed one stays queued in the history outbox.
            if (traktSyncManager.pushMovieWatched(resolved.canonicalId)) {
                markScrobbled(ownerProfileId, listOf(resolved.canonicalId))
            }
            wutchManager.onMarkedWatched(resolved.canonicalId)
        }
    }

    private suspend fun toggleEpisodeWatched(
        target: MediaActionTarget,
        resolved: ResolvedMediaTarget,
        currentlyWatched: Boolean,
        ownerProfileId: Int
    ): (suspend () -> Unit)? {
        val season = target.season ?: return null
        val episode = target.episode ?: return null
        val playbackId = "${resolved.canonicalId}:$season:$episode"
        addonEvents.library(
            "series", resolved.canonicalId,
            if (currentlyWatched) com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.UNWATCHED else com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.WATCHED,
            videoIds = listOf(playbackId)
        )
        if (currentlyWatched) {
            dao.deleteHistoryItem(playbackId)
            dao.getSeriesEpisodeHistory("$playbackId:%").forEach { dao.deleteHistoryItem(it.id) }
            if (!resolved.traktAvailable) return null
            return { traktSyncManager.pushEpisodeUnwatched(resolved.canonicalId, season, episode); Unit }
        }

        val existing = dao.getHistoryItem(playbackId)
        dao.upsertHistory(
            WatchHistoryEntity(
                id = playbackId,
                title = target.title.ifBlank { "S$season:E$episode - ${resolved.title}" },
                poster = resolved.poster ?: existing?.poster,
                position = existing?.position ?: 0L,
                duration = existing?.duration ?: 0L,
                lastWatched = System.currentTimeMillis(),
                type = "series",
                watched = true,
                scrobbled = existing?.scrobbled ?: false
            )
        )
        if (!resolved.traktAvailable) return null
        return {
            if (traktSyncManager.pushEpisodeWatched(resolved.canonicalId, season, episode)) {
                markScrobbled(ownerProfileId, listOf(playbackId))
            }
            wutchManager.onMarkedWatched(resolved.canonicalId, season, episode)
        }
    }

    private suspend fun toggleSeriesWatched(
        target: MediaActionTarget,
        resolved: ResolvedMediaTarget,
        currentlyWatched: Boolean,
        ownerProfileId: Int
    ): (suspend () -> Unit)? {
        val episodes = airedEpisodes(resolved.videos)
        if (episodes.isNotEmpty()) {
            addonEvents.library(
                "series", resolved.canonicalId,
                if (currentlyWatched) com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.UNWATCHED else com.hereliesaz.illumera.data.repository.AddonEventDispatcher.LibraryAction.WATCHED,
                videoIds = episodes.map { "${resolved.canonicalId}:${it.season}:${it.episode}" }
            )
        }
        if (currentlyWatched) {
            dao.deleteSeriesHistory("${resolved.canonicalId}:%")
            dao.deleteSeriesNextUp(ownerProfileId, resolved.canonicalId)
            if (!resolved.traktAvailable || episodes.isEmpty()) return null
            return {
                traktSyncManager.pushSeriesEpisodesWatched(
                    resolved.canonicalId,
                    episodes.map { it.season to it.episode },
                    watched = false
                )
                Unit
            }
        }
        if (episodes.isEmpty()) return null

        val now = System.currentTimeMillis()
        val existing = dao.getSeriesEpisodeHistory("${resolved.canonicalId}:%")
            .mapNotNull { history ->
                parseSeasonEpisode(resolved.canonicalId, history.id)?.let { it to history }
            }
            .toMap()

        dao.upsertHistoryItems(
            episodes.map { video ->
                val prior = existing[video.season to video.episode]
                WatchHistoryEntity(
                    id = "${resolved.canonicalId}:${video.season}:${video.episode}",
                    title = video.title.takeIf { it.isNotBlank() && it != "Episode" }
                        ?: "S${video.season}:E${video.episode} - ${resolved.title}",
                    poster = resolved.poster ?: prior?.poster,
                    position = prior?.position ?: 0L,
                    duration = prior?.duration ?: 0L,
                    lastWatched = now,
                    type = "series",
                    watched = true,
                    scrobbled = prior?.scrobbled ?: false
                )
            }
        )
        dao.upsertSeriesNextUp(
            SeriesNextUpEntity(
                profileId = ownerProfileId,
                seriesId = resolved.canonicalId,
                title = resolved.title,
                poster = resolved.poster,
                nextSeason = 0,
                nextEpisode = 0,
                nextEpisodeTitle = null,
                nextReleased = null,
                isComplete = true,
                isNewEpisode = false,
                updatedAt = now
            )
        )
        if (!resolved.traktAvailable) return null
        return {
            val confirmed = traktSyncManager.pushSeriesEpisodesWatched(
                resolved.canonicalId,
                episodes.map { it.season to it.episode },
                watched = true
            )
            // `scrobbled` only on a confirmed push; otherwise the history outbox retries it.
            if (confirmed) {
                markScrobbled(ownerProfileId, episodes.map { "${resolved.canonicalId}:${it.season}:${it.episode}" })
            }
        }
    }

    private suspend fun episodeWatched(seriesId: String, season: Int?, episode: Int?): Boolean {
        if (season == null || episode == null) return false
        val playbackId = "$seriesId:$season:$episode"
        if (dao.getHistoryItem(playbackId)?.watched == true) return true
        return dao.getSeriesEpisodeHistory("$playbackId:%").any { it.watched }
    }

    private suspend fun seriesWatched(seriesId: String, videos: List<MetaVideo>): Boolean {
        val history = dao.getSeriesEpisodeHistory("$seriesId:%")
        if (history.isEmpty()) return false
        val aired = airedEpisodes(videos)
        if (aired.isEmpty()) return history.all { it.watched }
        val watched = history.asSequence()
            .filter { it.watched }
            .mapNotNull { parseSeasonEpisode(seriesId, it.id) }
            .toSet()
        return aired.all { (it.season to it.episode) in watched }
    }

    private fun airedEpisodes(videos: List<MetaVideo>): List<MetaVideo> {
        val today = LocalDate.now().toString()
        return videos
            .filter { it.season > 0 && it.episode > 0 }
            .filter { video ->
                val date = video.released?.take(10)
                date == null || date <= today
            }
            .sortedWith(compareBy<MetaVideo> { it.season }.thenBy { it.episode })
    }

    private fun parseSeasonEpisode(seriesId: String, playbackId: String): Pair<Int, Int>? {
        val prefix = "$seriesId:"
        if (!playbackId.startsWith(prefix)) return null
        val remainder = playbackId.removePrefix(prefix).split(":")
        if (remainder.size < 2) return null
        val season = remainder[0].toIntOrNull() ?: return null
        val episode = remainder[1].toIntOrNull() ?: return null
        return season to episode
    }
}

private val IMDB_ID_REGEX = Regex("tt\\d+")

/** The IMDb id a title's soundtrack is looked up by, or null when it has none (an episode uses its series id). */
internal fun soundtrackImdbIdOf(target: MediaActionTarget): String? =
    (if (target.type == "episode") target.parentSeriesId else target.id)
        ?.substringBefore(':')?.takeIf { IMDB_ID_REGEX.matches(it) }

/**
 * Composes [content] only once [opened] has been true, then keeps it composed while [key] is unchanged.
 *
 * A browse row has hundreds of cards and almost none ever open their menu, so the menu (its
 * ViewModel lookup, state and effects) must not be set up per card. Once opened it stays composed so a
 * dialog it owns (the soundtrack dialog) and the popup's exit animation survive the menu closing.
 */
@Composable
internal fun ComposeOnceOpened(opened: Boolean, key: Any?, content: @Composable () -> Unit) {
    val latch = remember(key) { BooleanArray(1) }
    if (opened) latch[0] = true
    if (latch[0]) content()
}

/** [MediaCardActionMenu] for a card: nothing is composed until the menu is first opened. */
@Composable
fun LazyMediaCardActionMenu(
    target: MediaActionTarget,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    focusable: Boolean = true
) {
    ComposeOnceOpened(opened = expanded, key = target.key) {
        MediaCardActionMenu(
            target = target,
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            focusable = focusable
        )
    }
}

@Composable
fun MediaCardActionMenu(
    target: MediaActionTarget,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    focusable: Boolean = true,
    viewModel: MediaActionsViewModel = hiltViewModel()
) {
    var state by remember(target.key) { mutableStateOf<MediaActionState?>(null) }

    LaunchedEffect(expanded, target.key) {
        if (expanded) state = viewModel.loadState(target)
    }

    val watchlistLabel = when {
        state?.inWatchlist == true -> "Remove from watchlist"
        target.type == "episode" -> "Add show to watchlist"
        else -> "Add to watchlist"
    }
    val watchedLabel = if (state?.watched == true) "Mark unwatched" else "Mark watched"
    // Soundtracks are keyed by IMDb id; an episode uses its series id plus season/episode.
    val soundtrackImdbId = remember(target.key) { soundtrackImdbIdOf(target) }
    var showSoundtrack by remember(target.key) { mutableStateOf(false) }
    val removeContext = LocalCardRemoveContext.current.takeIf { target.type != "episode" }
    var confirmRemove by remember(target.key) { mutableStateOf(false) }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = focusable)
    ) {
        com.hereliesaz.illumera.ui.audio.FollowNavigationSounds() // Menus are their own window.
        com.hereliesaz.illumera.ui.components.WrappingMenuItems {
            DropdownMenuItem(
                text = { Text(watchlistLabel) },
                leadingIcon = {
                    Icon(
                        imageVector = if (state?.inWatchlist == true) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = null
                    )
                },
                onClick = {
                    viewModel.toggleWatchlist(target)
                    state = state?.copy(inWatchlist = state?.inWatchlist != true)
                    onDismissRequest()
                }
            )
            DropdownMenuItem(
                text = { Text(watchedLabel) },
                leadingIcon = {
                    Icon(
                        imageVector = if (state?.watched == true) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null
                    )
                },
                // The toggle direction comes from the loaded state; until it's loaded a tap
                // would always "mark watched", even on an already-watched title.
                enabled = state != null,
                onClick = {
                    val wasWatched = state?.watched == true
                    viewModel.toggleWatched(target, wasWatched)
                    state = state?.copy(watched = !wasWatched)
                    onDismissRequest()
                }
            )
            if (soundtrackImdbId != null) {
                DropdownMenuItem(
                    text = { Text("Soundtrack") },
                    leadingIcon = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                    onClick = {
                        showSoundtrack = true
                        onDismissRequest()
                    }
                )
            }
            val openMoreLikeThis = LocalOpenMoreLikeThis.current
            if (openMoreLikeThis != null) {
                // An episode's "like this" is its show's.
                val isEpisode = target.type == "episode"
                val likeId = if (isEpisode) target.parentSeriesId else target.id
                val likeTitle = if (isEpisode) target.parentSeriesTitle ?: target.title else target.title
                if (likeId != null) {
                    DropdownMenuItem(
                        text = { Text("More like this") },
                        leadingIcon = { Icon(Icons.Default.Recommend, contentDescription = null) },
                        onClick = {
                            onDismissRequest()
                            openMoreLikeThis(if (isEpisode) "series" else target.type, likeId, likeTitle)
                        }
                    )
                }
            }
            val taste = state?.taste
            // Choosing the current verdict again clears it.
            fun chooseTaste(choice: Taste) {
                val next = choice.takeIf { it != taste }
                viewModel.setTaste(target, next)
                state = state?.copy(
                    taste = next,
                    inTraktCollection = state?.inTraktCollection == true ||
                        (next == Taste.LOVE && state?.traktAvailable == true)
                )
                onDismissRequest()
            }
            DropdownMenuItem(
                text = { Text(if (taste == Taste.LOVE) "Loved" else "Love") },
                leadingIcon = {
                    Icon(
                        imageVector = if (taste == Taste.LOVE) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = null
                    )
                },
                enabled = state != null,
                onClick = { chooseTaste(Taste.LOVE) }
            )
            DropdownMenuItem(
                text = { Text(if (taste == Taste.LIKE) "Liked" else "Like") },
                leadingIcon = {
                    Icon(
                        imageVector = if (taste == Taste.LIKE) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt,
                        contentDescription = null
                    )
                },
                enabled = state != null,
                onClick = { chooseTaste(Taste.LIKE) }
            )
            DropdownMenuItem(
                text = { Text("Don't like") },
                leadingIcon = {
                    Icon(
                        imageVector = if (taste == Taste.DISLIKE) Icons.Default.ThumbDown else Icons.Default.ThumbDownOffAlt,
                        contentDescription = null
                    )
                },
                enabled = state != null,
                onClick = { chooseTaste(Taste.DISLIKE) }
            )
            val inTraktLibrary = state?.inTraktCollection == true
            DropdownMenuItem(
                text = { Text(if (inTraktLibrary) "Remove from Trakt library" else "Add to Trakt library") },
                leadingIcon = {
                    Icon(
                        imageVector = if (inTraktLibrary) Icons.Default.LibraryAddCheck else Icons.Default.LibraryAdd,
                        contentDescription = null
                    )
                },
                enabled = state?.traktAvailable == true, // also false until state has loaded
                onClick = {
                    viewModel.toggleTraktLibrary(target, inTraktLibrary)
                    state = state?.copy(inTraktCollection = !inTraktLibrary)
                    onDismissRequest()
                }
            )
            if (removeContext != null) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(removeLabel(removeContext)) },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                    onClick = {
                        onDismissRequest()
                        if (removeNeedsConfirmation(removeContext)) confirmRemove = true
                        else viewModel.remove(target, removeContext)
                    }
                )
            }
        }
    }

    if (confirmRemove && removeContext != null) {
        com.hereliesaz.illumera.ui.settings.DisconnectConfirmDialog(
            title = "Remove title?",
            message = removeConfirmationText(target.title),
            confirmText = "Remove",
            onDismiss = { confirmRemove = false },
            onConfirm = {
                confirmRemove = false
                viewModel.remove(target, removeContext)
            }
        )
    }

    if (showSoundtrack && soundtrackImdbId != null) {
        val isEpisode = target.type == "episode"
        com.hereliesaz.illumera.ui.soundtrack.SoundtrackDialog(
            type = if (isEpisode) "series" else target.type,
            imdbId = soundtrackImdbId,
            season = if (isEpisode) target.season else null,
            episode = if (isEpisode) target.episode else null,
            onDismiss = { showSoundtrack = false }
        )
    }
}
