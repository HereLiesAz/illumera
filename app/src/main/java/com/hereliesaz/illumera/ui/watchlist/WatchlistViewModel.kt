package com.hereliesaz.illumera.ui.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.WatchlistEntity
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.taste.HiddenTitle
import com.hereliesaz.illumera.data.taste.TitleRemovalService
import com.hereliesaz.illumera.data.taste.baseTitleId
import com.hereliesaz.illumera.data.taste.titleAliases
import com.hereliesaz.illumera.data.taste.withoutHidden
import com.hereliesaz.illumera.data.trakt.TraktIntegration
import com.hereliesaz.illumera.ui.components.MediaActionTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

/**
 * A visible item's resolution is only useful when it is not hydrated, already in flight,
 * cooling down from failure, or just attempted. Keeping that decision outside UI composition
 * lets each completed batch advance to subsequent posters instead of starving them.
 */
internal fun shouldAttemptWatchlistMetadata(
    item: MetaItem,
    inFlight: Boolean,
    lastFailureAt: Long?,
    lastAttemptAt: Long?,
    now: Long
): Boolean {
    if (!item.poster.isNullOrBlank() && !item.releaseInfo.isNullOrBlank()) return false
    if (inFlight) return false
    if (lastFailureAt != null && now - lastFailureAt in 0 until 5 * 60_000L) return false
    if (lastAttemptAt != null && now - lastAttemptAt in 0 until 30_000L) return false
    return true
}

/** The Library's Hidden filter: one card per hidden entry; ids/names/art fall back gracefully. */
internal fun hiddenEntriesToItems(entries: List<HiddenTitle>, art: Map<String, MetaItem>): List<MetaItem> =
    entries.map { e ->
        val extra = art[e.key]
        MetaItem(
            id = e.key,
            type = if (e.type == "movie") "movie" else "series",
            name = e.title?.takeIf { it.isNotBlank() } ?: extra?.name?.takeIf { it.isNotBlank() } ?: e.key,
            poster = e.poster?.takeIf { it.isNotBlank() } ?: extra?.poster?.takeIf { it.isNotBlank() },
            background = extra?.background,
            releaseInfo = extra?.releaseInfo
        )
    }.sortedBy { it.name.lowercase() }

/** Library entries whose id, under any alias, is not hidden. */
internal fun withoutHiddenLibraryEntries(
    entries: List<WatchlistViewModel.LibraryEntry>,
    hidden: Set<String>
): List<WatchlistViewModel.LibraryEntry> = entries.withoutHidden(hidden) { it.item.id }

/** Every id of the hidden entry that [id] names (any alias); [id] itself when it has no entry. */
internal fun hiddenIdsFor(entries: List<HiddenTitle>, id: String): List<String> {
    val aliases = titleAliases(baseTitleId(id))
    val match = entries.firstOrNull { e -> e.ids.flatMap(::titleAliases).any { it in aliases } }
    return match?.ids ?: listOf(id)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class WatchlistViewModel @Inject constructor(
    private val dao: AddonDao,
    private val repository: AddonRepository,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val titleRemovalService: TitleRemovalService,
    private val traktIntegration: TraktIntegration
) : ViewModel() {

    private val hiddenArt = MutableStateFlow<Map<String, MetaItem>>(emptyMap())
    private val hiddenResolveInFlight: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The active profile's hidden titles as cards (the Library's "Hidden" filter). */
    val hiddenItems: StateFlow<List<MetaItem>> = combine(titleRemovalService.hiddenEntries, hiddenArt) { entries, art ->
        hiddenEntriesToItems(entries, art)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), emptyList())

    /**
     * Older hides stored no name or poster: resolve them once from TMDB/addon meta by id and cache
     * the result on the entry, so later opens need no lookup.
     */
    fun resolveHiddenArtIfNeeded(item: MetaItem) {
        if (!item.poster.isNullOrBlank() && item.name != item.id) return
        if (!hiddenResolveInFlight.add(item.id)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                metadataResolveSlots.withPermit {
                    val meta = repository.resolveMetaDetails(item.type, item.id)
                    if (meta != null) {
                        hiddenArt.update { it + (item.id to meta) }
                        titleRemovalService.rememberHiddenArt(
                            item.id, meta.name.takeIf { it.isNotBlank() }, meta.poster?.takeIf { it.isNotBlank() }
                        )
                    } else {
                        // Keep it in flight: a title that cannot resolve is not retried this session.
                        return@withPermit
                    }
                }
                hiddenResolveInFlight.remove(item.id)
            } catch (error: CancellationException) {
                hiddenResolveInFlight.remove(item.id)
                throw error
            } catch (_: Exception) {
            }
        }
    }

    /** The Hidden filter's "Unhide": drops the local hide (all aliases) and queues the account side. */
    fun unhide(target: MediaActionTarget) {
        val entries = titleRemovalService.hiddenEntries.value
        val ids = hiddenIdsFor(entries, target.id)
        val type = if (target.type == "movie") "movie" else "series"
        titleRemovalService.unhide(ids)
        val disliked = titleRemovalService.isDisliked(ids + target.id)
        viewModelScope.launch(Dispatchers.IO) { traktIntegration.unhideTitle(ids, type, disliked) }
    }

    // Touched from Main (resolvePosterIfNeeded) and IO (the launch's finally) — must be concurrent.
    private val resolveInFlight: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    // At most two remote lookups across all visible Library cells.
    private val metadataResolveSlots = Semaphore(2)
    // Cools down retries for items that just failed to resolve, instead of retrying
    // every one of them on every watchlist mutation (the movieItems/seriesItems
    // flows re-emit the whole list on any add/remove, which otherwise re-triggers
    // resolvePosterIfNeeded for every previously-failed item every time).
    private val lastResolveFailureAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastResolveAttemptAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val _metadataResolutionSignal = MutableStateFlow(0L)
    /** Advances when a metadata job finishes; drives the next bounded viewport batch. */
    val metadataResolutionSignal: StateFlow<Long> = _metadataResolutionSignal
    private val enrichedLibraryMetas = MutableStateFlow<Map<String, MetaItem>>(emptyMap())

    var lastFocusedKey: String? = null
    var lastFocusedMediaType: String? = null
    var lastQueueFocusedKey: String? = null

    val movieRowState = androidx.compose.foundation.lazy.LazyListState()
    val seriesRowState = androidx.compose.foundation.lazy.LazyListState()
    // One LazyVerticalGrid holds Queue/Cloud/Sort full-span items plus virtualized posters.
    // Each Library poster is its own stable lazy item, even across grid rows.
    val watchlistGridState = androidx.compose.foundation.lazy.grid.LazyGridState()

    data class LibraryEntry(
        val item: MetaItem,
        val addedAt: Long,
        val lastWatched: Long,
        val watched: Boolean,
        val timesWatched: Int
    )

    /**
     * Combines manually saved Watchlist entries with Stremio-synced history.
     * Entries are keyed by media type and canonical title ID so synced series
     * episodes resolve to a single series card rather than individual episodes.
     */
    val libraryEntries: StateFlow<List<LibraryEntry>> = profileConfigurationManager.activeProfileId
        .flatMapLatest { profileId ->
            if (profileId == null) flowOf(emptyList())
            else combine(
                dao.getWatchlist(profileId), dao.getWatchHistory(), enrichedLibraryMetas,
                titleRemovalService.hiddenIds
            ) { saved, history, enrichment, hidden ->
                fun enriched(item: MetaItem): MetaItem {
                    val extra = enrichment["$profileId:${item.type}:${item.id}"] ?: return item
                    return item.copy(
                        releaseInfo = item.releaseInfo ?: extra.releaseInfo,
                        poster = item.poster?.takeIf { it.isNotBlank() }
                            ?: extra.poster?.takeIf { it.isNotBlank() },
                        background = item.background?.takeIf { it.isNotBlank() }
                            ?: extra.background?.takeIf { it.isNotBlank() },
                        logo = item.logo?.takeIf { it.isNotBlank() }
                            ?: extra.logo?.takeIf { it.isNotBlank() }
                    )
                }
                val historyEntries = history.mapNotNull { entry ->
                    if (!entry.hasPlaybackEvidence()) return@mapNotNull null
                    if (entry.type !in setOf("movie", "series", "tv", "episode")) return@mapNotNull null
                    val parts = entry.id.split(':')
                    if (entry.type == "episode" && entry.seriesId.isNullOrBlank() &&
                        (parts.size < 3 ||
                            parts.takeLast(2).any { it.toIntOrNull() == null })
                    ) return@mapNotNull null
                    val episodeParent = if (
                        entry.type in setOf("series", "tv", "episode") && parts.size >= 3 &&
                        parts.takeLast(2).all { it.toIntOrNull() != null }
                    ) parts.dropLast(2).joinToString(":") else entry.id
                    val canonicalId = entry.seriesId?.takeIf { it.isNotBlank() } ?: episodeParent
                    val mediaType = if (entry.seriesId != null ||
                        entry.type in setOf("series", "tv", "episode")
                    ) "series" else entry.type
                    val item = MetaItem(
                        id = canonicalId, type = mediaType, name = entry.title,
                        poster = entry.poster, background = entry.background, logo = entry.logo
                    )
                    LibraryEntry(enriched(item), 0L, entry.lastWatched, entry.watched, if (entry.watched) 1 else 0)
                }
                val savedEntries = saved.map { item ->
                    LibraryEntry(enriched(item.toMetaItem()), item.addedAt, 0L, false, 0)
                }
                // Hidden titles live behind the Library's Hidden filter, never in the normal list.
                withoutHiddenLibraryEntries(aggregateLibraryEntries(savedEntries + historyEntries), hidden)
            }
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L),
            emptyList()
        )

    val movieItems: StateFlow<List<MetaItem>> = profileConfigurationManager.activeProfileId
        .flatMapLatest { profileId ->
            if (profileId == null) flowOf(emptyList<MetaItem>())
            else dao.getWatchlistByType(profileId, "movie")
                .map { list -> list.map { it.toMetaItem() } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), emptyList())

    val seriesItems: StateFlow<List<MetaItem>> = profileConfigurationManager.activeProfileId
        .flatMapLatest { profileId ->
            if (profileId == null) flowOf(emptyList<MetaItem>())
            else dao.getWatchlistByType(profileId, "series")
                .map { list -> list.map { it.toMetaItem() } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), emptyList())

    /**
     * Resolve poster from addons for items missing one (e.g., pulled from Trakt).
     * Updates the DB so the poster persists — the Flow will re-emit automatically.
     */
    fun canScheduleMetadataEnrichment(item: MetaItem): Boolean {
        val profileId = profileConfigurationManager.activeProfileId.value ?: return false
        val key = "$profileId:${item.type}:${item.id}"
        return shouldAttemptWatchlistMetadata(
            item,
            inFlight = key in resolveInFlight,
            lastFailureAt = lastResolveFailureAt[key],
            lastAttemptAt = lastResolveAttemptAt[key],
            now = System.currentTimeMillis()
        )
    }

    fun resolvePosterIfNeeded(item: MetaItem) {
        val ownerProfileId = profileConfigurationManager.activeProfileId.value ?: return
        if (!canScheduleMetadataEnrichment(item)) return
        val requestKey = "$ownerProfileId:${item.type}:${item.id}"
        if (!resolveInFlight.add(requestKey)) return
        lastResolveAttemptAt[requestKey] = System.currentTimeMillis()

        viewModelScope.launch(Dispatchers.IO) {
            var succeeded = false
            var cancelled = false
            try {
                // Only two metadata lookups run at once even when a large Library
                // contains several ambiguous cross-provider identities.
                metadataResolveSlots.withPermit {
                // Network resolution must not hold the profile runtime lock. A slow addon
                // should never block loadRuntimeState() during a profile switch.
                val meta = repository.resolveMetaDetails(item.type, item.id)
                if (meta != null &&
                    profileConfigurationManager.activeProfileId.value == ownerProfileId
                ) {
                    enrichedLibraryMetas.update { current ->
                        // Release year and alternate-provider images become visible
                        // immediately; no schema migration or local bookmark is needed.
                        if (current.size > 400) emptyMap<String, MetaItem>() + (requestKey to meta)
                        else current + (requestKey to meta)
                    }
                    succeeded = true
                }
                val poster = meta?.poster?.takeIf { it.isNotBlank() }
                if (poster != null) {
                    profileConfigurationManager.withActiveProfileRuntime(ownerProfileId) {
                        val existing = dao.getWatchlistItem(ownerProfileId, item.id)
                        if (existing != null) {
                            dao.addToWatchlist(existing.copy(poster = poster))
                            succeeded = true
                        } else {
                            // History-only Library items have no bookmark row.
                            // Persist artwork against their underlying episode/title
                            // history IDs so the Flow re-emits the resolved card.
                            val history = dao.getAllWatchHistoryOnce().filter { entry ->
                                entry.id == item.id || entry.seriesId == item.id ||
                                    (entry.type in setOf("series", "tv", "episode") &&
                                        entry.id.substringBeforeLast(':').substringBeforeLast(':') == item.id)
                            }
                            history.forEach { entry ->
                                dao.updateHistoryImages(
                                    entry.id, poster,
                                    meta.background?.takeIf { it.isNotBlank() } ?: entry.background,
                                    meta.logo?.takeIf { it.isNotBlank() } ?: entry.logo
                                )
                            }
                            succeeded = history.isNotEmpty()
                        }
                    }
                }
                } // Metadata semaphore slot.
            } catch (error: CancellationException) {
                cancelled = true
                throw error
            } catch (_: Exception) {
            } finally {
                resolveInFlight.remove(requestKey)
                if (!succeeded && !cancelled) {
                    lastResolveFailureAt[requestKey] = System.currentTimeMillis()
                }
                // A failed/cooling job still frees a visible-window slot. Trigger a
                // fresh viewport planner pass so requests past the first four advance.
                _metadataResolutionSignal.update { it + 1L }
            }
        }
    }
}

/**
 * Deduplicate saved, synchronized and locally watched entries in one Library.
 * Never merge movies with TV series or distinct canonical IMDb IDs, even if
 * two titles happen to share a name. Alternative provider IDs can match by
 * normalized title and compatible release year when one has a canonical ID.
 */
internal fun aggregateLibraryEntries(
    entries: List<WatchlistViewModel.LibraryEntry>
): List<WatchlistViewModel.LibraryEntry> {
    val result = mutableListOf<WatchlistViewModel.LibraryEntry>()
    val imdbPattern = Regex("tt[0-9]+")
    val yearPattern = Regex("(?:19|20)[0-9]{2}")
    fun norm(item: MetaItem) = item.name.lowercase().filter { it.isLetterOrDigit() }
    fun year(item: MetaItem) =
        yearPattern.find(item.releaseInfo ?: item.name)?.value

    entries.forEach { incoming ->
        val item = incoming.item
        if (item.type !in setOf("movie", "series")) return@forEach
        // The card already holding this id wins over any look-alike listed before it: merging
        // elsewhere would leave two cards with one grid key, which crashes the grid.
        val sameId = result.indexOfFirst { it.item.type == item.type && it.item.id == item.id }
        val matchingIndex = if (sameId >= 0) sameId else result.indexOfFirst { existing ->
            val old = existing.item
            if (old.type != item.type) return@indexOfFirst false
            val oldImdb = imdbPattern.find(old.id)?.value
            val newImdb = imdbPattern.find(item.id)?.value
            // Equivalent Stremio/third-party IMDb prefixes must merge even if
            // their display names or release-year metadata differ.
            if (oldImdb != null && newImdb != null) return@indexOfFirst oldImdb == newImdb
            val oldYear = year(old)
            val newYear = year(item)
            // Matching only a name when release years are unknown collapses
            // different adaptations/remakes. Never perform that unsafe merge.
            norm(old).isNotEmpty() && norm(old) == norm(item) &&
                oldYear != null && oldYear == newYear
        }
        if (matchingIndex < 0) {
            result.add(incoming)
        } else {
            val old = result[matchingIndex]
            // Preserve an actionable saved-bookmark ID when available; otherwise
            // prefer an IMDb identity for cross-addon metadata and playback.
            val preferred = when {
                old.addedAt > 0L && incoming.addedAt == 0L -> old
                incoming.addedAt > 0L && old.addedAt == 0L -> incoming
                imdbPattern.matches(incoming.item.id) && !imdbPattern.matches(old.item.id) -> incoming
                else -> old
            }
            val alternate = if (preferred === old) incoming else old
            result[matchingIndex] = preferred.copy(
                item = preferred.item.copy(
                    poster = preferred.item.poster?.takeIf { it.isNotBlank() }
                        ?: alternate.item.poster?.takeIf { it.isNotBlank() },
                    background = preferred.item.background?.takeIf { it.isNotBlank() }
                        ?: alternate.item.background?.takeIf { it.isNotBlank() },
                    logo = preferred.item.logo?.takeIf { it.isNotBlank() }
                        ?: alternate.item.logo?.takeIf { it.isNotBlank() },
                    releaseInfo = preferred.item.releaseInfo ?: alternate.item.releaseInfo
                ),
                addedAt = maxOf(old.addedAt, incoming.addedAt),
                lastWatched = maxOf(old.lastWatched, incoming.lastWatched),
                watched = old.watched || incoming.watched,
                timesWatched = old.timesWatched + incoming.timesWatched
            )
        }
    }
    return result
}

private fun WatchlistEntity.toMetaItem() = MetaItem(
    id = id,
    type = type,
    name = title,
    poster = poster
)
