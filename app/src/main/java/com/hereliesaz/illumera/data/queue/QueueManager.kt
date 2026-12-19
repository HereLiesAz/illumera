package com.hereliesaz.illumera.data.queue

import android.content.Context
import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.trakt.TraktRateLimiter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Keep
data class QueueItem(
    val id: String,
    val type: String,
    val title: String,
    val poster: String? = null,
    val seriesId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val wholeShow: Boolean = false,
    val origin: QueueOrigin = QueueOrigin.MANUAL,
    val rating: Int = 0
) {
    val stableKey: String
        get() = listOf(type, id, season ?: "", episode ?: "", wholeShow).joinToString(":")

    fun toMetaItem(): MetaItem {
        val canonicalId = seriesId ?: if (type == "episode" || type == "series") {
            val parts = id.split(':')
            if (parts.size >= 3 && parts.takeLast(2).all { it.toIntOrNull() != null }) {
                parts.dropLast(2).joinToString(":")
            } else {
                id
            }
        } else {
            id
        }
        return MetaItem(
            id = canonicalId,
            type = if (type == "episode" || type == "series") "series" else type,
            name = title,
            poster = poster
        )
    }
}

enum class QueueOrigin { MANUAL, SUGGESTED }

enum class QueueSuggestionSource { PLAY_HISTORY, TRAKT }

@Keep
data class QueuePreferences(
    val enabled: Boolean = false,
    val includeMovies: Boolean = true,
    val includeEpisodes: Boolean = true,
    val includeWholeShows: Boolean = false,
    val onlyUnseenSuggestions: Boolean = false,
    val suggestionSources: Set<QueueSuggestionSource> = setOf(
        QueueSuggestionSource.PLAY_HISTORY,
        QueueSuggestionSource.TRAKT
    )
)

@Keep
data class QueueState(
    val preferences: QueuePreferences = QueuePreferences(),
    val manualItems: List<QueueItem> = emptyList(),
    val suggestions: List<QueueItem> = emptyList(),
    val isRefreshingSuggestions: Boolean = false
) {
    val playbackLineup: List<QueueItem> get() = manualItems + suggestions
}

@Singleton
class QueueManager @Inject constructor(
    @ApplicationContext context: Context,
    private val addonDao: AddonDao,
    private val traktApi: TraktSyncApiService,
    private val traktAuthManager: com.hereliesaz.illumera.data.trakt.TraktAuthManager,
    private val traktPublic: com.hereliesaz.illumera.data.trakt.TraktPublicRepository,
    private val repository: AddonRepository,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val tasteStore: com.hereliesaz.illumera.data.taste.TasteStore,
    // Cached Trakt watched snapshot + ratings/hidden/rewatch signals (replaces per-refresh fetches).
    private val signalStore: com.hereliesaz.illumera.data.recommend.TraktSignalStore,
    private val tasteProfiles: com.hereliesaz.illumera.data.recommend.TasteProfileProvider
) {
    private data class QueueScope(
        val profileId: Int,
        val generation: Long
    )

    private val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
    private val gson = Gson()

    private suspend fun <T> requestOrNull(block: suspend () -> T): T? =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    @Volatile
    private var loadedProfileId: Int? = activeProfileId()

    @Volatile
    private var scopeGeneration: Long = 0L

    private val _state = MutableStateFlow(
        loadedProfileId?.let(::load) ?: QueueState()
    )
    val state: StateFlow<QueueState> = _state.asStateFlow()

    private fun activeProfileId(): Int? = profileConfigurationManager.getLastActiveProfileId()

    private fun profilePrefix(profileId: Int): String = "profile_${profileId}_"

    private fun profileKey(profileId: Int, key: String): String =
        "${profilePrefix(profileId)}$key"

    private fun ratingKey(profileId: Int, itemKey: String): String =
        profileKey(profileId, "rating_$itemKey")

    private fun ensureScopeLocked(): QueueScope? {
        val active = activeProfileId()
        if (active != loadedProfileId) {
            loadedProfileId = active
            scopeGeneration += 1L
            _state.value = active?.let(::load) ?: QueueState()
        }
        return active?.let { QueueScope(it, scopeGeneration) }
    }

    private fun captureScope(): QueueScope? = synchronized(this) {
        ensureScopeLocked()
    }

    private fun isCurrentScopeLocked(scope: QueueScope): Boolean =
        loadedProfileId == scope.profileId &&
            scopeGeneration == scope.generation &&
            activeProfileId() == scope.profileId

    private fun isCurrentScope(scope: QueueScope): Boolean = synchronized(this) {
        isCurrentScopeLocked(scope)
    }

    private fun stateForScope(scope: QueueScope): QueueState? = synchronized(this) {
        if (isCurrentScopeLocked(scope)) _state.value else null
    }

    private fun setRefreshing(scope: QueueScope, refreshing: Boolean): Boolean = synchronized(this) {
        if (!isCurrentScopeLocked(scope)) return@synchronized false
        _state.value = _state.value.copy(isRefreshingSuggestions = refreshing)
        true
    }

    /**
     * Reload queue state after login, logout, or an explicit profile switch.
     * Incrementing the generation invalidates any async refresh started by the
     * previously active profile, even if the user later switches back to it.
     */
    @Synchronized
    fun reloadForActiveProfile() {
        loadedProfileId = activeProfileId()
        scopeGeneration += 1L
        _state.value = loadedProfileId?.let(::load) ?: QueueState()
    }

    /**
     * Copies a profile's whole persisted queue (queue, dismissed items, ratings; every
     * `profile_<id>_` key) to another profile, replacing whatever the target held.
     */
    @Synchronized
    fun copyForProfile(sourceProfileId: Int, targetProfileId: Int): Boolean {
        val sourcePrefix = profilePrefix(sourceProfileId)
        val targetPrefix = profilePrefix(targetProfileId)
        val all = prefs.all
        val editor = prefs.edit()
        all.keys.filter { it.startsWith(targetPrefix) }.forEach(editor::remove)
        all.forEach { (key, value) ->
            if (!key.startsWith(sourcePrefix)) return@forEach
            val newKey = targetPrefix + key.removePrefix(sourcePrefix)
            when (value) {
                is String -> editor.putString(newKey, value)
                is Boolean -> editor.putBoolean(newKey, value)
                is Int -> editor.putInt(newKey, value)
                is Long -> editor.putLong(newKey, value)
                is Float -> editor.putFloat(newKey, value)
                is Set<*> -> editor.putStringSet(newKey, value.filterIsInstance<String>().toSet())
            }
        }
        val ok = editor.commit()
        if (loadedProfileId == targetProfileId) {
            loadedProfileId = null
            scopeGeneration += 1L
            _state.value = QueueState()
        }
        return ok
    }

    /** Remove every persisted queue key owned by a deleted profile. */
    @Synchronized
    fun clearForProfile(profileId: Int) {
        val prefix = profilePrefix(profileId)
        val editor = prefs.edit()
        prefs.all.keys
            .filter { it.startsWith(prefix) }
            .forEach(editor::remove)
        editor.apply()

        if (loadedProfileId == profileId) {
            loadedProfileId = null
            scopeGeneration += 1L
            _state.value = QueueState()
        }
    }

    // A settings panel may be disposed before its coroutine refreshes.
    // Persistently invalidate the prior suggestions so ensureSuggestions()
    // rebuilds for the NEW preference on the next Watchlist visit.
    private fun invalidateSuggestions(scope: QueueScope) {
        commit(scope, _state.value.copy(suggestions = emptyList()))
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        val scope = ensureScopeLocked() ?: return
        if (_state.value.preferences.enabled == enabled) return
        updatePreferences(scope) { copy(enabled = enabled) }
        invalidateSuggestions(scope)
    }

    @Synchronized
    fun setIncludeMovies(enabled: Boolean) {
        val scope = ensureScopeLocked() ?: return
        if (_state.value.preferences.includeMovies == enabled) return
        updatePreferences(scope) { copy(includeMovies = enabled) }
        invalidateSuggestions(scope)
    }

    @Synchronized
    fun setIncludeEpisodes(enabled: Boolean) {
        val scope = ensureScopeLocked() ?: return
        if (_state.value.preferences.includeEpisodes == enabled) return
        updatePreferences(scope) { copy(includeEpisodes = enabled) }
        invalidateSuggestions(scope)
    }

    @Synchronized
    fun setIncludeWholeShows(enabled: Boolean) {
        val scope = ensureScopeLocked() ?: return
        if (_state.value.preferences.includeWholeShows == enabled) return
        updatePreferences(scope) { copy(includeWholeShows = enabled) }
        invalidateSuggestions(scope)
    }

    @Synchronized
    fun setOnlyUnseenSuggestions(enabled: Boolean) {
        val scope = ensureScopeLocked() ?: return
        if (_state.value.preferences.onlyUnseenSuggestions == enabled) return
        updatePreferences(scope) { copy(onlyUnseenSuggestions = enabled) }
        invalidateSuggestions(scope)
    }

    @Synchronized
    fun setSuggestionSource(source: QueueSuggestionSource, enabled: Boolean) {
        val scope = ensureScopeLocked() ?: return
        if ((source in _state.value.preferences.suggestionSources) == enabled) return
        updatePreferences(scope) {
            val next = suggestionSources.toMutableSet().apply {
                if (enabled) add(source) else remove(source)
            }
            copy(suggestionSources = next)
        }
        // Drop results from a now-disabled source before the Settings
        // composition is destroyed. QueueSection will rebuild an empty row
        // with the current sources even when its old count was already full.
        commit(scope, _state.value.copy(suggestions = emptyList()))
    }

    @Synchronized
    fun add(item: QueueItem) {
        val scope = ensureScopeLocked() ?: return
        val current = _state.value
        if (current.manualItems.any { it.stableKey == item.stableKey }) return
        commit(scope, current.copy(manualItems = current.manualItems + item.copy(origin = QueueOrigin.MANUAL)))
    }

    @Synchronized
    fun remove(key: String) {
        val scope = ensureScopeLocked() ?: return
        // Removed means gone: a refresh must not bring it back as a suggestion either.
        val dismissed = dismissedSuggestionKeys(scope.profileId).toMutableSet().apply { add(key) }
        prefs.edit()
            .putStringSet(profileKey(scope.profileId, KEY_DISMISSED_SUGGESTIONS), dismissed)
            .apply()
        commit(scope, _state.value.copy(manualItems = _state.value.manualItems.filterNot { it.stableKey == key }))
    }

    @Synchronized
    fun move(key: String, delta: Int) {
        val scope = ensureScopeLocked() ?: return
        val items = _state.value.manualItems.toMutableList()
        val from = items.indexOfFirst { it.stableKey == key }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, items.lastIndex)
        if (from == to) return
        val item = items.removeAt(from)
        items.add(to, item)
        commit(scope, _state.value.copy(manualItems = items))
    }

    @Synchronized
    fun moveSuggestion(key: String, targetIndex: Int) {
        val scope = ensureScopeLocked() ?: return
        val suggestions = _state.value.suggestions.toMutableList()
        val from = suggestions.indexOfFirst { it.stableKey == key }
        if (from < 0 || suggestions.isEmpty()) return
        val to = targetIndex.coerceIn(0, suggestions.lastIndex)
        if (from == to) return
        val item = suggestions.removeAt(from)
        suggestions.add(to, item)
        commit(scope, _state.value.copy(suggestions = suggestions))
    }

    @Synchronized
    /** "Don't like" (long-press menu / Details) keeps a title out of suggestions. */
    private fun isDisliked(item: QueueItem): Boolean =
        tasteStore.tasteOf(item.seriesId, item.id.substringBefore(':'), item.id) ==
            com.hereliesaz.illumera.data.taste.Taste.DISLIKE

    fun removeSuggestion(key: String) {
        val scope = ensureScopeLocked() ?: return
        val current = _state.value
        if (current.suggestions.none { it.stableKey == key }) return
        val dismissed = dismissedSuggestionKeys(scope.profileId).toMutableSet().apply { add(key) }
        prefs.edit()
            .putStringSet(profileKey(scope.profileId, KEY_DISMISSED_SUGGESTIONS), dismissed)
            .apply()
        commit(scope, current.copy(suggestions = current.suggestions.filterNot { it.stableKey == key }))
    }

    @Synchronized
    fun rateSuggestion(key: String, rating: Int) {
        val scope = ensureScopeLocked() ?: return
        val normalized = rating.coerceIn(-1, 1)
        val suggestions = _state.value.suggestions.map {
            if (it.stableKey == key) it.copy(rating = normalized) else it
        }
        prefs.edit().putInt(ratingKey(scope.profileId, key), normalized).apply()
        commit(scope, _state.value.copy(suggestions = suggestions))
    }

    @Synchronized
    fun advanceAfterPlayback(playbackId: String): QueueItem? {
        val scope = ensureScopeLocked() ?: return null
        val current = _state.value
        if (!current.preferences.enabled) return null

        // A show item is used up once an episode of it finishes and playback returns
        // here; otherwise the same show would be picked again.
        fun matches(item: QueueItem): Boolean =
            item.id == playbackId ||
                (item.type == "episode" && item.season != null && item.episode != null &&
                    playbackId.endsWith(":${item.season}:${item.episode}") &&
                    // Same S/E numbers in a different show must not consume this item.
                    normalizeId(playbackId) == normalizeId(item.seriesId ?: item.id)) ||
                (item.type == "series" && playbackId.startsWith("${item.seriesId ?: item.id}:"))

        val manual = current.manualItems.toMutableList()
        val manualIndex = manual.indexOfFirst(::matches)
        if (manualIndex >= 0) manual.removeAt(manualIndex)

        val suggestions = current.suggestions.toMutableList()
        val suggestionIndex = suggestions.indexOfFirst(::matches)
        if (suggestionIndex >= 0) suggestions.removeAt(suggestionIndex)

        if (manualIndex >= 0 || suggestionIndex >= 0) {
            commit(scope, current.copy(manualItems = manual, suggestions = suggestions))
        }
        return manual.firstOrNull() ?: suggestions.firstOrNull()
    }

    suspend fun ensureSuggestions() {
        val scope = captureScope() ?: return
        val current = stateForScope(scope) ?: return
        if (current.suggestions.size < SUGGESTION_COUNT) {
            refreshSuggestions(preserveExisting = true)
        }
    }

    /**
     * Queue items can originate from Trakt recommendations, which only provide IDs
     * and titles here. Resolve missing posters through the same addon metadata path
     * used by Watchlist/Home so queue cards visually match the rest of the app.
     */
    suspend fun resolveMissingArtwork() {
        val scope = captureScope() ?: return
        val snapshot = stateForScope(scope) ?: return
        val missing = (snapshot.manualItems + snapshot.suggestions)
            .filter { it.poster.isNullOrBlank() }
            .distinctBy { it.stableKey }
        if (missing.isEmpty()) return

        val resolved = mutableMapOf<String, String>()
        for (item in missing) {
            if (!isCurrentScope(scope)) return
            val meta = requestOrNull {
                val display = item.toMetaItem()
                repository.resolveMetaDetails(display.type, display.id)
            }
            if (!isCurrentScope(scope)) return
            val poster = meta?.poster
            if (!poster.isNullOrBlank()) resolved[item.stableKey] = poster
        }
        if (resolved.isEmpty()) return

        val current = stateForScope(scope) ?: return
        val manual = current.manualItems.map { item ->
            resolved[item.stableKey]?.let { item.copy(poster = it) } ?: item
        }
        val suggestions = current.suggestions.map { item ->
            resolved[item.stableKey]?.let { item.copy(poster = it) } ?: item
        }
        if (manual != current.manualItems || suggestions != current.suggestions) {
            commit(scope, current.copy(manualItems = manual, suggestions = suggestions))
        }
    }

    @Volatile
    private var refreshRun: Deferred<Unit>? = null

    /**
     * Rebuilds the suggestions. Refreshes never overlap: starting one cancels any still
     * running, so the newest request always decides the row. A superseded call returns
     * normally; only real cancellation of the caller propagates.
     */
    suspend fun refreshSuggestions(
        resetDismissed: Boolean = false,
        preserveExisting: Boolean = false,
        rotate: Boolean = false
    ): Unit = coroutineScope {
        val run = async(start = CoroutineStart.LAZY) {
            runSuggestionRefresh(resetDismissed, preserveExisting, rotate)
        }
        val previous = synchronized(this@QueueManager) { refreshRun.also { refreshRun = run } }
        try {
            previous?.cancelAndJoin()
            run.await()
        } catch (cancelled: CancellationException) {
            val superseded = synchronized(this@QueueManager) { refreshRun !== run }
            if (!superseded || !isActive) throw cancelled
        } finally {
            synchronized(this@QueueManager) { if (refreshRun === run) refreshRun = null }
        }
    }

    /**
     * [rotate] is the viewer pressing Refresh: the sources barely change between presses, so a
     * deterministic ranking returned the same row every time. It shuffles within each rating
     * tier and puts titles not currently shown first, falling back to shown ones only when
     * there are not enough others. Automatic refreshes stay deterministic so the row never
     * reshuffles on its own.
     */
    private suspend fun runSuggestionRefresh(
        resetDismissed: Boolean,
        preserveExisting: Boolean,
        rotate: Boolean = false
    ) {
        val scope = captureScope() ?: return
        val current = stateForScope(scope) ?: return
        if (!current.preferences.enabled) return

        if (resetDismissed) {
            synchronized(this) {
                if (!isCurrentScopeLocked(scope)) return
                prefs.edit()
                    .remove(profileKey(scope.profileId, KEY_DISMISSED_SUGGESTIONS))
                    .apply()
            }
        }
        val dismissedKeys = if (resetDismissed) {
            emptySet()
        } else {
            dismissedSuggestionKeys(scope.profileId)
        }
        if (!setRefreshing(scope, true)) return

        try {
            val history = addonDao.getAllWatchHistoryOnce()
            if (!isCurrentScope(scope)) return

            val excludedIds = mutableSetOf<String>()

            // Seen means finished. Started-but-unfinished titles stay eligible in both modes;
            // excluding them too emptied the row whenever Trakt had nothing to add.
            // "Only unseen" is stricter through the Trakt watched lookup below.
            // A finished episode only marks that episode seen, not the show, so episode rows
            // never exclude their series; and a show with any unfinished episode stays eligible.
            val seriesInProgress = history
                .filter { !it.watched && it.type == "series" }
                .map { normalizeId(it.seriesId ?: it.id) }
                .toSet()
            excludedIds += history
                .filter { it.watched && normalizeId(it.id) == it.id.lowercase() }
                .map { normalizeId(it.id) }
                .filterNot { it in seriesInProgress }
            excludedIds += current.manualItems.map { normalizeId(it.seriesId ?: it.id) }

            val useRecommendations = QueueSuggestionSource.TRAKT in current.preferences.suggestionSources
            // Signed in: the account's own recommendations and history. Signed out: the same source
            // still works from public data (titles related to what was watched, then what is trending).
            val signedIn = traktAuthManager.getAccessToken() != null
            val useTrakt = useRecommendations && signedIn

            // Keep the unseen filter honest even when the local Trakt sync has not run yet.
            // The authenticated Trakt history is authoritative for items watched elsewhere.
            if (useTrakt && current.preferences.onlyUnseenSuggestions) {
                // The watched snapshot is kept by the Trakt sync; only an account that has never
                // synced (snapshot absent) pays for the full fetch, once, and records it.
                var snapshot = signalStore.snapshotFor(scope.profileId)
                if (!snapshot.hasWatchedSnapshot) {
                    val watchedMovies = requestOrNull { TraktRateLimiter.withRetry { traktApi.getWatchedMovies() } }
                    if (!isCurrentScope(scope)) return
                    val watchedShows = requestOrNull { TraktRateLimiter.withRetry { traktApi.getWatchedShows() } }
                    if (!isCurrentScope(scope)) return
                    if (watchedMovies?.isSuccessful == true && watchedShows?.isSuccessful == true) {
                        signalStore.recordWatched(
                            scope.profileId, watchedMovies.body().orEmpty(), watchedShows.body().orEmpty()
                        )
                        snapshot = signalStore.snapshotFor(scope.profileId)
                    }
                }
                snapshot.watchedAliases().forEach { excludedIds += normalizeId(it) }
            }

            // Hidden / dropped / rated-low / removed / disliked titles are never suggested.
            val taste = tasteProfiles.current()

            fun isEligible(item: QueueItem): Boolean {
                val allowedType = when (item.type) {
                    "movie" -> current.preferences.includeMovies
                    "episode", "series" -> current.preferences.includeEpisodes || current.preferences.includeWholeShows
                    else -> false
                }
                if (!allowedType) return false
                if (taste.isExcluded(item.seriesId, item.id.substringBefore(':'), item.id)) return false
                return normalizeId(item.seriesId ?: item.id) !in excludedIds
            }

            val candidates = mutableListOf<QueueItem>()

            // Enabling "only unseen" used to throw away the suggestions already on screen.
            // Re-seed from any still-valid existing suggestions so a refresh cannot collapse
            // to an empty row just because a remote source is temporarily unavailable.
            if (!rotate && current.preferences.onlyUnseenSuggestions && current.preferences.suggestionSources.isNotEmpty()) {
                current.suggestions.asSequence()
                    .filter { it.stableKey !in dismissedKeys }
                    .filter(::isEligible)
                    .forEach(candidates::add)
            }

            if (useTrakt) {
                val countBeforeRecommendations = candidates.size

                if (current.preferences.includeMovies) {
                    val movieRecommendations = requestOrNull {
                        TraktRateLimiter.withRetry { traktApi.getMovieRecommendations(50) }
                    }
                    if (!isCurrentScope(scope)) return
                    movieRecommendations
                        ?.takeIf { it.isSuccessful }
                        ?.body().orEmpty()
                        .forEach { movie ->
                            val id = movie.ids.imdb ?: movie.ids.tmdb?.let { "tmdb:$it" } ?: return@forEach
                            val item = QueueItem(
                                id = id,
                                type = "movie",
                                title = movie.title ?: "Movie",
                                origin = QueueOrigin.SUGGESTED
                            )
                            if (isEligible(item)) candidates += item
                        }
                }

                if (current.preferences.includeEpisodes || current.preferences.includeWholeShows) {
                    val showRecommendations = requestOrNull {
                        TraktRateLimiter.withRetry { traktApi.getShowRecommendations(50) }
                    }
                    if (!isCurrentScope(scope)) return
                    showRecommendations
                        ?.takeIf { it.isSuccessful }
                        ?.body().orEmpty()
                        .forEach { show ->
                            val id = show.ids.imdb ?: show.ids.tmdb?.let { "tmdb:$it" } ?: return@forEach
                            val item = QueueItem(
                                id = id,
                                type = "series",
                                title = show.title ?: "Series",
                                wholeShow = current.preferences.includeWholeShows,
                                origin = QueueOrigin.SUGGESTED
                            )
                            if (isEligible(item)) candidates += item
                        }
                }

                // Watchlist is a fallback pool — only used when recommendations alone
                // yield fewer than 10 candidates, to avoid overwhelming personalized results.
                if (candidates.size - countBeforeRecommendations < 10) {
                    val watchlist = requestOrNull { TraktRateLimiter.withRetry { traktApi.getWatchlist(limit = 100) } }
                    if (!isCurrentScope(scope)) return
                    watchlist
                        ?.takeIf { it.isSuccessful }
                        ?.body().orEmpty()
                        .forEach { watchlistItem ->
                            when (watchlistItem.type) {
                                "movie" -> {
                                    if (!current.preferences.includeMovies) return@forEach
                                    val movie = watchlistItem.movie ?: return@forEach
                                    val id = movie.ids.imdb ?: movie.ids.tmdb?.let { "tmdb:$it" } ?: return@forEach
                                    val item = QueueItem(
                                        id = id,
                                        type = "movie",
                                        title = movie.title ?: "Movie",
                                        origin = QueueOrigin.SUGGESTED
                                    )
                                    if (isEligible(item)) candidates += item
                                }

                                "show" -> {
                                    if (!current.preferences.includeEpisodes && !current.preferences.includeWholeShows) return@forEach
                                    val show = watchlistItem.show ?: return@forEach
                                    val id = show.ids.imdb ?: show.ids.tmdb?.let { "tmdb:$it" } ?: return@forEach
                                    val item = QueueItem(
                                        id = id,
                                        type = "series",
                                        title = show.title ?: "Series",
                                        wholeShow = current.preferences.includeWholeShows,
                                        origin = QueueOrigin.SUGGESTED
                                    )
                                    if (isEligible(item)) candidates += item
                                }

                                "season", "episode" -> {
                                    if (!current.preferences.includeEpisodes && !current.preferences.includeWholeShows) return@forEach
                                    val show = watchlistItem.show ?: return@forEach
                                    val id = show.ids.imdb ?: show.ids.tmdb?.let { "tmdb:$it" } ?: return@forEach
                                    val item = QueueItem(
                                        id = id,
                                        type = "series",
                                        title = show.title ?: "Series",
                                        wholeShow = current.preferences.includeWholeShows,
                                        origin = QueueOrigin.SUGGESTED
                                    )
                                    if (isEligible(item)) candidates += item
                                }
                            }
                        }
                }
            }

            if (useRecommendations && !signedIn) {
                val wantsMovies = current.preferences.includeMovies
                val wantsShows = current.preferences.includeEpisodes || current.preferences.includeWholeShows
                val seeds = history.asSequence()
                    .filter { it.hasPlaybackEvidence() }
                    .sortedByDescending { it.lastWatched }
                    .map { (if (it.type == "series") it.seriesId ?: it.id else it.id).substringBefore(':') to it.type }
                    .filter { (id, _) -> id.startsWith("tt") }
                    .distinct().take(PUBLIC_SEED_COUNT).toList()
                val titles = mutableListOf<com.hereliesaz.illumera.data.trakt.TraktTitle>()
                seeds.forEach { (id, type) ->
                    if (!isCurrentScope(scope)) return
                    titles += traktPublic.related(if (type == "series") "series" else "movie", id)
                }
                if (wantsMovies) titles += traktPublic.trending("movie")
                if (wantsShows) titles += traktPublic.trending("series")
                if (!isCurrentScope(scope)) return
                titles.forEach { t ->
                    val id = t.localId ?: return@forEach
                    val item = if (t.type == "movie") {
                        if (!wantsMovies) return@forEach
                        QueueItem(id = id, type = "movie", title = t.title ?: "Movie", origin = QueueOrigin.SUGGESTED)
                    } else {
                        if (!wantsShows) return@forEach
                        QueueItem(
                            id = id, type = "series", title = t.title ?: "Series",
                            wholeShow = current.preferences.includeWholeShows, origin = QueueOrigin.SUGGESTED
                        )
                    }
                    if (isEligible(item) && candidates.none { it.stableKey == item.stableKey }) candidates += item
                }
            }

            if (QueueSuggestionSource.PLAY_HISTORY in current.preferences.suggestionSources) {
                history.asSequence()
                    .filter { !it.watched && it.hasPlaybackEvidence() }
                    .filter {
                        (it.type == "movie" && current.preferences.includeMovies) ||
                            (it.type == "series" && (current.preferences.includeEpisodes || current.preferences.includeWholeShows))
                    }
                    .sortedByDescending { it.lastWatched }
                    // One suggestion per series: episode rows of the same show collapse to the
                    // most recently watched one (the list is newest-first).
                    .distinctBy { if (it.type == "series") "series:" + normalizeId(it.seriesId ?: it.id) else "id:" + it.id }
                    .forEach { historyItem ->
                        candidates += QueueItem(
                            id = historyItem.id,
                            type = historyItem.type,
                            title = historyItem.title,
                            poster = historyItem.poster,
                            origin = QueueOrigin.SUGGESTED
                        )
                    }
            }

            if (!isCurrentScope(scope)) return
            val latestDismissedKeys = dismissedSuggestionKeys(scope.profileId)
            val lastWatchedById = history
                .groupBy { normalizeId(it.seriesId ?: it.id) }
                .mapValues { (_, rows) -> rows.maxOf { it.lastWatched } }
            val pool = candidates
                .asSequence()
                .filter(::isEligible)
                .distinctBy { it.stableKey }
                .filter { it.stableKey !in latestDismissedKeys }
                .filter { prefs.getInt(ratingKey(scope.profileId, it.stableKey), 0) >= 0 }
                .filterNot(::isDisliked)
                .toList()
            val byRatingTier = pool
                .groupBy { prefs.getInt(ratingKey(scope.profileId, it.stableKey), 0) }
                .toSortedMap(compareByDescending { it })
                .values
                .flatMap { tier ->
                    if (rotate) tier.shuffled()
                    else tier.sortedWith(
                        // Highest affinity first (ratings, rewatches, recency, Stremio completion);
                        // titles with no signal keep the old alphabetical order.
                        compareByDescending<QueueItem> { affinityOf(taste, it, lastWatchedById) }
                            .thenBy { it.title }
                    )
                }
            val shownKeys = current.suggestions.mapTo(mutableSetOf()) { it.stableKey }
            val ordered = if (rotate) {
                val (fresh, shown) = byRatingTier.partition { it.stableKey !in shownKeys }
                fresh + shown
            } else {
                byRatingTier
            }
            val ranked = ordered
                .asSequence()
                .take(SUGGESTION_COUNT * 4)
                .map {
                    it.copy(rating = prefs.getInt(ratingKey(scope.profileId, it.stableKey), 0))
                }
                .toList()

            val latestState = stateForScope(scope) ?: return
            // Settings can change sources/types while an old refresh is
            // awaiting an addon. Its results must not resurrect stale
            // suggestions after synchronous preference invalidation.
            if (latestState.preferences != current.preferences) {
                setRefreshing(scope, false)
                return
            }
            val existing = if (preserveExisting) {
                latestState.suggestions
                    .filter(::isEligible)
                    .filter { it.stableKey !in latestDismissedKeys }
                    .filter { prefs.getInt(ratingKey(scope.profileId, it.stableKey), 0) >= 0 }
                    .filterNot(::isDisliked)
            } else {
                emptyList()
            }
            val existingKeys = existing.mapTo(mutableSetOf()) { it.stableKey }
            val nextSuggestions = (existing + ranked.filter { existingKeys.add(it.stableKey) })
                .distinctBy { it.stableKey }
                .take(SUGGESTION_COUNT)

            commit(scope, latestState.copy(suggestions = nextSuggestions, isRefreshingSuggestions = false))
        } catch (cancelled: CancellationException) {
            setRefreshing(scope, false)
            throw cancelled
        } catch (_: Exception) {
            setRefreshing(scope, false)
        }
    }

    private fun affinityOf(
        taste: com.hereliesaz.illumera.data.recommend.TasteProfile,
        item: QueueItem,
        lastWatchedById: Map<String, Long>
    ): Double = taste.affinity(
        listOf(item.seriesId, item.id.substringBefore(':'), item.id),
        lastWatchedById[normalizeId(item.seriesId ?: item.id)]
    )

    private fun dismissedSuggestionKeys(profileId: Int): Set<String> =
        prefs.getStringSet(
            profileKey(profileId, KEY_DISMISSED_SUGGESTIONS),
            emptySet()
        )?.toSet().orEmpty()

    private fun updatePreferences(
        scope: QueueScope,
        block: QueuePreferences.() -> QueuePreferences
    ) {
        commit(scope, _state.value.copy(preferences = _state.value.preferences.block()))
    }

    @Synchronized
    private fun commit(scope: QueueScope, next: QueueState) {
        // Scope validation and persistence share this monitor. A profile switch or
        // deletion therefore cannot land between the generation check and the write.
        if (!isCurrentScopeLocked(scope)) return
        prefs.edit()
            .putString(profileKey(scope.profileId, KEY_PREFERENCES), gson.toJson(next.preferences))
            .putString(profileKey(scope.profileId, KEY_MANUAL), gson.toJson(next.manualItems))
            .putString(profileKey(scope.profileId, KEY_SUGGESTIONS), gson.toJson(next.suggestions))
            .apply()
        _state.value = next
    }

    private fun load(profileId: Int): QueueState {
        val preferences = runCatching {
            gson.fromJson(
                prefs.getString(profileKey(profileId, KEY_PREFERENCES), null),
                QueuePreferences::class.java
            )
        }.getOrNull() ?: QueuePreferences()
        val listType = object : TypeToken<List<QueueItem>>() {}.type
        val manual: List<QueueItem> = runCatching {
            gson.fromJson<List<QueueItem>>(
                prefs.getString(profileKey(profileId, KEY_MANUAL), "[]"),
                listType
            )
        }.getOrNull().orEmpty()
        val suggestions: List<QueueItem> = runCatching {
            gson.fromJson<List<QueueItem>>(
                prefs.getString(profileKey(profileId, KEY_SUGGESTIONS), "[]"),
                listType
            )
        }.getOrNull().orEmpty()
        return QueueState(preferences, manual, suggestions)
    }

    private fun normalizeId(id: String): String {
        val value = id.lowercase()
        val parts = value.split(':')
        return if (parts.size >= 3 && parts.takeLast(2).all { it.toIntOrNull() != null }) {
            parts.dropLast(2).joinToString(":")
        } else {
            value
        }
    }

    companion object {
        private const val PREFS_FILE = "illumera_queue"
        private const val KEY_PREFERENCES = "preferences"
        private const val KEY_MANUAL = "manual"
        private const val KEY_SUGGESTIONS = "suggestions"
        private const val KEY_DISMISSED_SUGGESTIONS = "dismissed_suggestions"
        const val SUGGESTION_COUNT = 10
        private const val PUBLIC_SEED_COUNT = 4
    }
}
