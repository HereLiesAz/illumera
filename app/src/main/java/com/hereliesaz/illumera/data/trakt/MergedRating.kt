package com.hereliesaz.illumera.data.trakt

import java.util.Locale

/**
 * One displayed rating from several sources (TMDB average and Trakt's public rating), so cards,
 * Details and the hero show a single number rather than a badge per service. Trakt counts only once it
 * has [MIN_TRAKT_VOTES] votes; with both present they are averaged, weighted toward the source that
 * has more votes (capped so neither dominates).
 */
object MergedRating {
    const val MIN_TRAKT_VOTES = 100
    private const val DEFAULT_TMDB_WEIGHT = 1.0

    fun merge(tmdb: Double?, trakt: Double?, traktVotes: Int?): Double? {
        val t = tmdb?.takeIf { it > 0 }
        val k = trakt?.takeIf { it > 0 && (traktVotes ?: 0) >= MIN_TRAKT_VOTES }
        return when {
            t != null && k != null -> {
                val wk = (traktVotes!!.coerceAtMost(5_000) / 5_000.0).coerceIn(0.2, 1.0)
                Math.round((t * DEFAULT_TMDB_WEIGHT + k * wk) / (DEFAULT_TMDB_WEIGHT + wk) * 10) / 10.0
            }
            t != null -> t
            else -> k
        }
    }

    fun format(value: Double?): String? = value?.let { String.format(Locale.US, "%.1f", it) }
}

/**
 * Trakt's public rating by IMDb id for every title the public lists have returned this process
 * (trending, popular, related, search...), so rating sorts can use [MergedRating] without a request
 * per title. A title Trakt has not listed simply has no entry and sorts on its catalog rating.
 */
object TraktRatingIndex {
    private val ratings = java.util.concurrent.ConcurrentHashMap<String, Pair<Double, Int>>()

    fun put(imdbId: String?, rating: Double?, votes: Int?) {
        if (imdbId == null || rating == null || rating <= 0.0) return
        ratings[imdbId] = rating to (votes ?: 0)
    }

    fun get(imdbId: String): Pair<Double, Int>? = ratings[imdbId]

    /** The merged rating for a catalog item: its own rating folded with Trakt's when known. */
    fun mergedFor(imdbId: String, catalogRating: Double?): Double? {
        val trakt = get(imdbId)
        return MergedRating.merge(catalogRating, trakt?.first, trakt?.second) ?: catalogRating
    }
}
