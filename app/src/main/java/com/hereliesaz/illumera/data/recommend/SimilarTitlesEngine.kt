package com.hereliesaz.illumera.data.recommend

import com.hereliesaz.illumera.BuildConfig
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.model.tmdb.TmdbDetailsResponse
import com.hereliesaz.illumera.data.model.tmdb.TmdbRecommendationResult
import com.hereliesaz.illumera.data.remote.TmdbApiService
import com.hereliesaz.illumera.data.remote.TraktSyncApiService
import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteStore
import com.hereliesaz.illumera.data.tmdb.TmdbService
import com.hereliesaz.illumera.data.trakt.TraktRateLimiter
import com.hereliesaz.illumera.domain.CategoryRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Builds the Home screen's personal rows — "More like <title>" and
 * "Because you watched <title>", as many of each as PersonalRowPrefs asks — from TMDB recommendations, TMDB similar
 * titles and Trakt related titles.
 *
 * Candidates are ranked by how many sources agree on them, genre overlap with the
 * seed, closeness of rating to the seed, and overlap with the genres of titles the
 * viewer Loved (strong) or Liked (mild). Disliked, watched and seed titles never appear.
 * Titles the queue started on its own (AutoPlayedStore) and thumbs-down seeds
 * (PersonalRowPrefs) are never seeds.
 */
@Singleton
class SimilarTitlesEngine @Inject constructor(
    private val tmdbApi: TmdbApiService,
    private val traktApi: TraktSyncApiService,
    private val tmdbService: TmdbService,
    private val tasteStore: TasteStore,
    private val autoPlayedStore: AutoPlayedStore,
    private val tasteProfiles: TasteProfileProvider
) {
    /** Changes whenever ratings, hidden items, verdicts or watch signals change; Home rebuilds rows on it. */
    val signalVersion: Flow<Long> get() = tasteProfiles.version

    private val apiKey get() = BuildConfig.TMDB_API_KEY
    private val detailsCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, TmdbDetailsResponse>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, TmdbDetailsResponse>) = size > 300
        }
    )

    /** Fixed per app session so random seed picks don't reshuffle on every rebuild. */
    private val sessionSeed = System.nanoTime()

    /** Seed → ranked candidates, so a settings or thumbs change rebuilds rows without refetching. */
    private val rowCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<String, List<MetaItem>>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, Pair<String, List<MetaItem>>>) = size > 40
        }
    )

    private data class Seed(val id: String, val type: String, val lastWatched: Long = 0L)

    private class Candidate(
        val tmdbId: Int,
        val type: String,
        var result: TmdbRecommendationResult?,
        var imdbId: String? = null,
        var votes: Int = 0
    )

    /**
     * Seeds are distinct played titles, newest first, minus disliked, queue auto-plays and
     * thumbs-down seeds. No seed is used twice across rows.
     *
     * - "More like" #1: the last title watched; further ones: random from the last ten.
     * - "Because you watched" #1: random from the 3rd–10th most recent (any of the last ten
     *   when there are fewer); further ones: random from the whole history.
     *
     * Random picks are stable for the app session (so a thumbs-down replaces only the rows
     * from that one on), and thumbs-up seeds are picked before others in the same pool.
     * A row with too few good titles is left out.
     */
    suspend fun personalRows(
        history: List<WatchHistoryEntity>,
        hiddenIds: Set<String>,
        language: String,
        settings: PersonalRowSettings
    ): List<CategoryRow> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        val profile = tasteProfiles.current()
        val played = history
            .filter(WatchHistoryEntity::hasPlaybackEvidence)
            .sortedByDescending { it.lastWatched }
            .mapNotNull { entry -> seedOf(entry)?.copy(lastWatched = entry.lastWatched) }
            .distinctBy { it.id }
        val seeds = played
            .filter { tasteStore.tasteOf(it.id) != Taste.DISLIKE }
            // Dropped shows and titles rated 4 or lower never seed a row.
            .filterNot { profile.isBlockedSeed(it.id) }
            // Queue / suggested-list auto-plays say nothing about the viewer's taste.
            .filterNot { autoPlayedStore.contains(it.id) }
            .filterNot { it.id in settings.rejected }
            // Best-loved first: rating, rewatches, Stremio completion and recency decay. With no
            // signals this is plain newest-first, as before.
            .sortedByDescending { profile.affinity(listOf(it.id), it.lastWatched) }
        if (seeds.isEmpty()) return@withContext emptyList()
        val tastes = tasteStore.entries.value.values
        val lovedGenres = loadLovedGenres(profile, tastes, language)
        val disliked = tastes.filter { it.taste == Taste.DISLIKE }.mapTo(mutableSetOf()) { it.id }
        val exclude = hiddenIds + disliked + played.map { it.id }

        val random = kotlin.random.Random(sessionSeed)
        val recent = seeds.take(10)
        val usedSeeds = mutableSetOf<String>()
        fun pick(pool: List<Seed>): Seed? {
            val open = pool.filter { it.id !in usedSeeds }
            val chosen = open.filter { it.id in settings.approved }.shuffled(random).firstOrNull()
                ?: open.shuffled(random).firstOrNull()
            return chosen?.also { usedSeeds += it.id }
        }
        val plan = buildList {
            repeat(settings.moreLikeCount) { i ->
                val seed = if (i == 0) seeds.first().also { usedSeeds += it.id } else pick(recent)
                seed?.let { add(Triple(PersonalRowPrefs.MORE_LIKE_PREFIX, "More like", it)) }
            }
            repeat(settings.becauseCount) { i ->
                // The first one reaches past the last two titles watched when it can.
                (if (i == 0) pick(recent.drop(2)) ?: pick(recent) else pick(seeds))
                    ?.let { add(Triple(PersonalRowPrefs.BECAUSE_PREFIX, "Because you watched", it)) }
            }
        }

        val built = coroutineScope {
            plan.map { (prefix, label, seed) ->
                async { Triple(prefix, label, seed) to similarTo(seed, language, lovedGenres, profile) }
            }.awaitAll()
        }
        val usedItems = mutableSetOf<String>()
        built.mapNotNull { (spec, result) ->
            val (prefix, label, seed) = spec
            val (name, ranked) = result ?: return@mapNotNull null
            val items = ranked
                .filter {
                    it.id !in exclude && it.id !in usedItems && tasteStore.tasteOf(it.id) != Taste.DISLIKE &&
                        !profile.isExcluded(it.id)
                }
                .take(MAX_ROW)
            if (items.size < MIN_ROW) return@mapNotNull null
            usedItems += items.map(MetaItem::id)
            row(prefix + seed.id, "$label $name", items)
        }
    }

    private fun row(id: String, title: String, items: List<MetaItem>) =
        CategoryRow(id = id, title = title, order = -1, items = items)

    private fun seedOf(entry: WatchHistoryEntity): Seed? {
        val isSeries = entry.type.lowercase() in setOf("series", "tv", "episode")
        val id = (if (isSeries) entry.seriesId ?: entry.id else entry.id).substringBefore(':')
        if (!id.startsWith("tt")) return null
        return Seed(id, if (isSeries) "series" else "movie")
    }

    private suspend fun details(tmdbId: Int, mediaType: String, language: String): TmdbDetailsResponse? {
        val key = "$mediaType:$tmdbId:$language"
        detailsCache[key]?.let { return it }
        return safely {
            val response = if (mediaType == "tv") tmdbApi.getTvDetails(tmdbId, apiKey, language)
            else tmdbApi.getMovieDetails(tmdbId, apiKey, language)
            response.body()?.takeIf { response.isSuccessful }
        }?.also { detailsCache[key] = it }
    }

    /**
     * TMDB genre id → weight. Ratings and verdicts that already know their genres (Trakt extended
     * info, or saved with the verdict) count directly; at most [GENRE_LOOKUPS] older verdicts
     * without genres still cost a TMDB lookup each.
     */
    private suspend fun loadLovedGenres(
        profile: TasteProfile,
        tastes: Collection<com.hereliesaz.illumera.data.taste.TasteEntry>,
        language: String
    ): Map<Int, Double> {
        val known = GenreIds.toIdWeights(profile.genreWeights())
        val unknown = tastes.filter { it.taste != Taste.DISLIKE && it.genres.isEmpty() && profile.ratingOf(it.id) == null }
        val looked = genreWeights(unknown.take(GENRE_LOOKUPS).map { Seed(it.id, it.type) to it.taste.weight }, language)
        val out = HashMap(known)
        looked.forEach { (id, w) -> out[id] = (out[id] ?: 0.0) + w }
        return out
    }

    /** Genre id → summed taste weight over the given titles. */
    private suspend fun genreWeights(titles: List<Pair<Seed, Int>>, language: String): Map<Int, Int> = coroutineScope {
        titles.take(30).map { (seed, weight) ->
            async {
                val mediaType = tmdbService.normalizeMediaType(seed.type)
                val tmdbId = tmdbService.ensureTmdbId(seed.id, mediaType)?.toIntOrNull()
                    ?: return@async emptyList()
                details(tmdbId, mediaType, language)?.genres.orEmpty().map { it.id to weight }
            }
        }.awaitAll().flatten().groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
    }

    private suspend fun similarTo(
        seed: Seed,
        language: String,
        lovedGenres: Map<Int, Double>,
        profile: TasteProfile
    ): Pair<String, List<MetaItem>>? {
        // Rankings depend on the genre weights and on who is excluded; plays and dates don't matter.
        val key = "${seed.id}|$language|${lovedGenres.hashCode()}|${profile.exclusionKey}"
        rowCache[key]?.let { return it }
        return buildSimilar(seed, language, lovedGenres, profile)?.also { rowCache[key] = it }
    }

    /** Ranked candidates for [seed], unfiltered: callers drop watched, hidden and disliked ones. */
    private suspend fun buildSimilar(
        seed: Seed,
        language: String,
        lovedGenres: Map<Int, Double>,
        profile: TasteProfile
    ): Pair<String, List<MetaItem>>? = coroutineScope {
        val mediaType = tmdbService.normalizeMediaType(seed.type)
        val tmdbId = tmdbService.ensureTmdbId(seed.id, mediaType)?.toIntOrNull() ?: return@coroutineScope null
        val source = details(tmdbId, mediaType, language) ?: return@coroutineScope null
        val name = source.title ?: source.name ?: return@coroutineScope null
        val sourceGenres = source.genres.orEmpty().map { it.id }.toSet()
        val sourceRating = source.voteAverage

        val recs = async { safely { page(mediaType, tmdbId, language, similar = false) }.orEmpty() }
        val similar = async { safely { page(mediaType, tmdbId, language, similar = true) }.orEmpty() }
        val related = async {
            safely {
                if (mediaType == "tv") TraktRateLimiter.withRetry { traktApi.getRelatedShows(seed.id) }.body()?.map { it.ids }
                else TraktRateLimiter.withRetry { traktApi.getRelatedMovies(seed.id) }.body()?.map { it.ids }
            }.orEmpty()
        }

        val candidates = linkedMapOf<Int, Candidate>()
        (recs.await() + similar.await()).forEach { result ->
            candidates.getOrPut(result.id) { Candidate(result.id, mediaType, result) }.votes++
        }
        related.await().forEach { ids ->
            val id = ids.tmdb ?: return@forEach
            val candidate = candidates.getOrPut(id) { Candidate(id, mediaType, null) }
            candidate.votes++
            candidate.imdbId = candidate.imdbId ?: ids.imdb
        }
        candidates.remove(tmdbId)

        // Trakt-only titles carry no art or genres; fill a handful from TMDB.
        candidates.values.filter { it.result == null }.take(8).map { candidate ->
            async {
                details(candidate.tmdbId, mediaType, language)?.let { d ->
                    candidate.result = TmdbRecommendationResult(
                        id = d.id, title = d.title, name = d.name,
                        posterPath = d.posterPath, backdropPath = d.backdropPath,
                        overview = d.overview, releaseDate = d.releaseDate,
                        firstAirDate = d.firstAirDate, voteAverage = d.voteAverage,
                        voteCount = MIN_VOTES, genreIds = d.genres.orEmpty().map { it.id }
                    )
                }
            }
        }.awaitAll()

        val ranked = candidates.values
            .filter { it.result?.posterPath != null }
            .filter { (it.result?.voteCount ?: 0) >= MIN_VOTES || it.votes > 1 }
            .sortedByDescending { score(it, sourceGenres, sourceRating, lovedGenres) }
            .take(MAX_ROW * 2 + 10)

        // Stremio addons and Details resolve IMDb ids best; map before hiding watched titles.
        val gate = Semaphore(6)
        ranked.filter { it.imdbId == null }.map { candidate ->
            async { gate.withPermit { candidate.imdbId = tmdbService.tmdbToImdb(candidate.tmdbId, mediaType) } }
        }.awaitAll()

        val stremioType = if (mediaType == "tv") "series" else "movie"
        val items = ranked.mapNotNull { candidate ->
            val result = candidate.result ?: return@mapNotNull null
            val id = candidate.imdbId ?: "tmdb:${candidate.tmdbId}"
            if (tasteStore.tasteOf("tmdb:${candidate.tmdbId}") == Taste.DISLIKE) return@mapNotNull null
            if (profile.isExcluded("tmdb:${candidate.tmdbId}", candidate.imdbId)) return@mapNotNull null
            MetaItem(
                id = id,
                type = stremioType,
                name = result.title ?: result.name ?: return@mapNotNull null,
                poster = image(result.posterPath, "w500"),
                background = image(result.backdropPath, "w1280"),
                description = result.overview,
                releaseInfo = (result.releaseDate ?: result.firstAirDate)?.take(4),
                imdbRating = result.voteAverage?.takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }
            )
        }.distinctBy { it.id }
        name to items
    }

    private suspend fun page(
        mediaType: String,
        tmdbId: Int,
        language: String,
        similar: Boolean
    ): List<TmdbRecommendationResult>? {
        val response = when {
            mediaType == "tv" && similar -> tmdbApi.getTvSimilar(tmdbId, apiKey, language)
            mediaType == "tv" -> tmdbApi.getTvRecommendations(tmdbId, apiKey, language)
            similar -> tmdbApi.getMovieSimilar(tmdbId, apiKey, language)
            else -> tmdbApi.getMovieRecommendations(tmdbId, apiKey, language)
        }
        return response.body()?.results?.filter { it.id > 0 }?.takeIf { response.isSuccessful }
    }

    private fun score(
        candidate: Candidate,
        sourceGenres: Set<Int>,
        sourceRating: Double?,
        lovedGenres: Map<Int, Double>
    ): Double {
        val result = candidate.result ?: return 0.0
        val genres = result.genreIds.orEmpty().toSet()
        val overlap = if (sourceGenres.isEmpty() || genres.isEmpty()) 0.0
        else genres.intersect(sourceGenres).size.toDouble() / genres.union(sourceGenres).size
        val ratingFit = if (sourceRating == null || result.voteAverage == null) 0.5
        else (1.0 - abs(result.voteAverage - sourceRating) / 4.0).coerceIn(0.0, 1.0)
        val taste = genres.sumOf { lovedGenres[it] ?: 0.0 }.coerceIn(-6.0, 9.0)
        val quality = ((result.voteAverage ?: 5.0) - 5.0) / 5.0
        return candidate.votes * 1.5 + overlap * 3.0 + ratingFit * 2.0 + taste * 0.4 + quality
    }

    private fun image(path: String?, size: String): String? =
        path?.trim()?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/$size$it" }

    private suspend fun <T> safely(block: suspend () -> T?): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val MIN_ROW = 6
        const val MAX_ROW = 20
        const val MIN_VOTES = 25
        const val GENRE_LOOKUPS = 10
    }
}
