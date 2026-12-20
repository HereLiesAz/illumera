package com.hereliesaz.illumera.data.trakt

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.hereliesaz.illumera.data.model.trakt.TraktCalendarEntry
import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.model.trakt.TraktListEntry
import com.hereliesaz.illumera.data.model.trakt.TraktMovie
import com.hereliesaz.illumera.data.model.trakt.TraktRatingSummary
import com.hereliesaz.illumera.data.model.trakt.TraktShow
import com.hereliesaz.illumera.data.remote.TraktPublicApiService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import retrofit2.Response
import java.lang.reflect.Type
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/** A movie or show from a public Trakt list; [type] is the app's own: "movie" | "series". */
data class TraktTitle(
    val type: String,
    val title: String?,
    val year: Int?,
    val ids: TraktIds,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    val votes: Int? = null
) {
    /** The id the app stores the title under: IMDb when known, else `tmdb:N`. */
    val localId: String? get() = localIdFor(ids)
}

/** Standard Trakt list filters. [language] / [region] are ISO codes; null leaves the list unfiltered. */
data class TraktFilter(
    val genre: String? = null,
    val language: String? = null,
    val region: String? = null,
    val page: Int = 1,
    val limit: Int = 40
) {
    internal val key get() = "${genre.orEmpty()}|${language.orEmpty()}|${region.orEmpty()}|$page|$limit"
}

/** Where fetched lists are kept between runs. [TraktPrefsCacheStore] in the app, a map in tests. */
interface TraktCacheStore {
    fun get(key: String): Pair<Long, String>?
    fun put(key: String, savedAtMs: Long, json: String)
}

/** A small SharedPreferences cache (value `savedAt|json`), pruned to [MAX_ENTRIES] oldest-first. */
class TraktPrefsCacheStore(context: Context) : TraktCacheStore {
    private val prefs = context.getSharedPreferences("illumera_trakt_public_cache", Context.MODE_PRIVATE)

    override fun get(key: String): Pair<Long, String>? {
        val raw = prefs.getString(key, null) ?: return null
        val at = raw.substringBefore('|').toLongOrNull() ?: return null
        return at to raw.substringAfter('|')
    }

    override fun put(key: String, savedAtMs: Long, json: String) {
        val editor = prefs.edit().putString(key, "$savedAtMs|$json")
        val all = prefs.all
        if (all.size >= MAX_ENTRIES) {
            all.entries.mapNotNull { (k, v) ->
                (v as? String)?.substringBefore('|')?.toLongOrNull()?.let { k to it }
            }.sortedBy { it.second }.take(all.size - MAX_ENTRIES + 1).forEach { editor.remove(it.first) }
        }
        editor.apply()
    }

    private companion object { const val MAX_ENTRIES = 40 }
}

/**
 * Trakt's public data (no account needed): trending, popular, anticipated, box office, related titles,
 * the public rating, genres and the all-shows calendar. Consumers are the app's existing features
 * (similar titles, queue suggestions, merged ratings), which call it the same way signed in or out.
 *
 * Every call goes through [TraktRateLimiter] and a bounded number run at once. Results are cached in
 * memory and in [TraktCacheStore] with a TTL per list kind; when Trakt cannot be reached the last
 * saved copy (up to [STALE_MS] old) is served instead of nothing. Failures yield empty results.
 */
@Singleton
class TraktPublicRepository internal constructor(
    private val api: TraktPublicApiService,
    private val store: TraktCacheStore,
    private val clock: () -> Long,
    private val pause: suspend (Long) -> Unit
) {
    @Inject constructor(
        api: TraktPublicApiService,
        @ApplicationContext context: Context
    ) : this(api, TraktPrefsCacheStore(context), System::currentTimeMillis, { kotlinx.coroutines.delay(it) })

    private val gson = Gson()
    private val gate = Semaphore(3)
    private val memory = Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<Long, Any>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, Pair<Long, Any>>) = size > 80
        }
    )

    suspend fun trending(type: String, f: TraktFilter = TraktFilter()) =
        entries("trending", type, f, TTL_TRENDING_MS)

    suspend fun anticipated(type: String, f: TraktFilter = TraktFilter()) =
        entries("anticipated", type, f, TTL_STABLE_MS)

    suspend fun boxOffice(f: TraktFilter = TraktFilter()) =
        entries("boxoffice", "movie", f, TTL_STABLE_MS)

    /** [list]: recommended | played | watched | collected; [period]: weekly | monthly | yearly | all. */
    suspend fun periodList(list: String, period: String, type: String, f: TraktFilter = TraktFilter()): List<TraktTitle> =
        cached("$list:$period:${path(type)}:${f.key}", TTL_STABLE_MS, TITLES) {
            call { api.periodEntries(path(type), list, period, f.page, f.limit, "full", genre(f), f.language, f.region) }
                ?.mapNotNull { it.toTitle() }
        }.orEmpty()

    suspend fun popular(type: String, f: TraktFilter = TraktFilter()): List<TraktTitle> =
        cached("popular:${path(type)}:${f.key}", TTL_STABLE_MS, TITLES) {
            if (path(type) == "movies") {
                call { api.popularMovies(f.page, f.limit, "full", genre(f), f.language, f.region) }
                    ?.map { it.toTitle("movie") }
            } else {
                call { api.popularShows(f.page, f.limit, "full", genre(f), f.language, f.region) }
                    ?.map { it.toTitle("series") }
            }
        }.orEmpty()

    /** Titles Trakt relates to [id] (IMDb id, Trakt id or slug). */
    suspend fun related(type: String, id: String, limit: Int = 20): List<TraktTitle> =
        cached("related:${path(type)}:$id:$limit", TTL_RELATED_MS, TITLES) {
            if (path(type) == "movies") call { api.relatedMovies(id, limit) }?.map { it.toTitle("movie") }
            else call { api.relatedShows(id, limit) }?.map { it.toTitle("series") }
        }.orEmpty()

    /** Public rating (0-10) and vote count; null when Trakt has none or cannot be reached. */
    suspend fun rating(type: String, id: String): TraktRatingSummary? =
        cached("rating:${path(type)}:$id", TTL_RATING_MS, RATING) {
            call { api.ratings(path(type), id) }?.takeIf { it.rating != null }
        }

    /** Public rating for a TMDB id: resolves the Trakt id once (cached), then reads the rating. */
    suspend fun ratingForTmdb(type: String, tmdbId: Int): TraktRatingSummary? {
        val traktId = traktIdForTmdb(type, tmdbId) ?: return null
        return rating(type, traktId.toString())
    }

    /** Titles Trakt relates to the title with TMDB id [tmdbId] (id mapping is cached 30 days). */
    suspend fun relatedForTmdb(type: String, tmdbId: Int, limit: Int = 20): List<TraktTitle> {
        val traktId = traktIdForTmdb(type, tmdbId) ?: return emptyList()
        return related(type, traktId.toString(), limit)
    }

    private suspend fun traktIdForTmdb(type: String, tmdbId: Int): Int? =
        cached("tmdbmap:${path(type)}:$tmdbId", TTL_MAPPING_MS, INT) {
            val kind = if (path(type) == "movies") "movie" else "show"
            call { api.searchById("tmdb", tmdbId.toString(), kind) }
                ?.firstNotNullOfOrNull { if (kind == "movie") it.movie?.ids?.trakt else it.show?.ids?.trakt }
        }

    /** Movies and shows matching [query] (Trakt's own ranking, no account needed). Empty on failure. */
    suspend fun search(query: String, limit: Int = 10): List<TraktTitle> =
        cached("search:${query.trim().lowercase()}:$limit", TTL_SEARCH_MS, TITLES) {
            call { api.search("movie,show", query.trim(), limit) }?.mapNotNull {
                it.movie?.toTitle("movie") ?: it.show?.toTitle("series")
            }
        }.orEmpty()

    /** Shows airing in the [days] days from [startIso] (yyyy-MM-dd), all of Trakt, newest-first dedup per show. */
    suspend fun calendarShows(startIso: String, days: Int): List<TraktCalendarEntry> =
        cached("calendar:$startIso:$days", TTL_CALENDAR_MS, CALENDAR) {
            call { api.calendarShows(startIso, days.coerceIn(1, 33)) }
        }.orEmpty()

    private suspend fun entries(list: String, type: String, f: TraktFilter, ttl: Long): List<TraktTitle> =
        cached("$list:${path(type)}:${f.key}", ttl, TITLES) {
            call { api.entries(path(type), list, f.page, f.limit, "full", genre(f), f.language, f.region) }
                ?.mapNotNull { it.toTitle() }
        }.orEmpty()

    /** Rate-limited, gated call; null on any failure. */
    private suspend fun <T> call(block: suspend () -> Response<T>): T? = try {
        gate.withPermit { TraktRateLimiter.withRetry(pause, block) }.let { r ->
            if (r.isSuccessful) r.body() else null
        }
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

    private suspend fun <T : Any> cached(key: String, ttlMs: Long, type: Type, fetch: suspend () -> T?): T? {
        val now = clock()
        @Suppress("UNCHECKED_CAST")
        (memory[key] as? Pair<Long, T>)?.let { (at, v) -> if (now - at < ttlMs) return v }
        val saved = store.get(key)?.let { (at, json) ->
            runCatching { gson.fromJson<T>(json, type) }.getOrNull()?.let { at to it }
        }
        if (saved != null && now - saved.first < ttlMs) {
            memory[key] = saved.first to saved.second
            index(saved.second)
            return saved.second
        }
        val fresh = fetch()
        if (fresh != null) {
            memory[key] = now to fresh
            store.put(key, now, gson.toJson(fresh))
            index(fresh)
            return fresh
        }
        // Trakt unreachable or rate-limited: an old copy beats an empty row.
        return saved?.takeIf { now - it.first < STALE_MS }?.second?.also { index(it) }
    }

    /** Feeds [TraktRatingIndex] from any list of titles (rating sorts read it). */
    private fun index(value: Any) {
        (value as? List<*>)?.forEach { t ->
            if (t is TraktTitle) TraktRatingIndex.put(t.ids.imdb, t.rating, t.votes)
        }
    }

    private fun path(type: String) = if (type.lowercase() in setOf("movie", "movies", "film")) "movies" else "shows"
    private fun genre(f: TraktFilter) = f.genre?.let(TraktGenres::slugOf)

    private fun TraktListEntry.toTitle(): TraktTitle? =
        movie?.toTitle("movie") ?: show?.toTitle("series")

    private fun TraktMovie.toTitle(kind: String) =
        TraktTitle(kind, title, year, ids, genres.orEmpty(), rating, votes)

    private fun TraktShow.toTitle(kind: String) =
        TraktTitle(kind, title, year, ids, genres.orEmpty(), rating, votes)

    companion object {
        const val TTL_TRENDING_MS = 30 * 60_000L
        const val TTL_STABLE_MS = 6 * 3_600_000L
        const val TTL_RELATED_MS = 12 * 3_600_000L
        const val TTL_RATING_MS = 6 * 3_600_000L
        const val TTL_SEARCH_MS = 30 * 60_000L
        const val TTL_CALENDAR_MS = 3 * 3_600_000L
        const val TTL_MAPPING_MS = 30 * 24 * 3_600_000L
        const val STALE_MS = 7 * 24 * 3_600_000L

        private val TITLES: Type = object : TypeToken<List<TraktTitle>>() {}.type
        private val RATING: Type = TraktRatingSummary::class.java
        private val INT: Type = Int::class.javaObjectType
        private val CALENDAR: Type = object : TypeToken<List<TraktCalendarEntry>>() {}.type
    }
}

/** Trakt genre slugs for the genre names the app uses (TMDB / Stremio style). */
object TraktGenres {
    private val slugs = mapOf(
        "sci-fi" to "science-fiction", "science fiction" to "science-fiction", "science-fiction" to "science-fiction",
        "sci-fi & fantasy" to "science-fiction", "action & adventure" to "action", "tv movie" to "tv-movie",
        "war & politics" to "war", "kids" to "family", "reality" to "reality", "talk" to "talk-show"
    )

    fun slugOf(name: String): String {
        val n = name.trim().lowercase()
        return slugs[n] ?: n.replace(" ", "-")
    }
}
