package com.hereliesaz.illumera.data.recommend

import com.hereliesaz.illumera.data.taste.Taste
import com.hereliesaz.illumera.data.taste.TasteEntry
import kotlin.math.pow

/**
 * Pure scoring of what the viewer likes, from everything the accounts and the app know.
 *
 * affinity(title) = rating centered on 5.5
 *                 + TasteStore verdict (Love/Like/Don't like)
 *                 + rewatch bonus (watched again)
 *                 + recency decay (half-life [RECENCY_HALF_LIFE_DAYS] days since last watched)
 *                 + Stremio completion (finished > abandoned)
 *                 - a penalty when the Stremio account dropped the title.
 *
 * A rating moves affinity by up to +-4.5, the recency term at most 2, so a title rated 10 last
 * year still outranks an unrated one watched yesterday, while with no signals at all the order
 * is plain recency (the engine's previous behaviour).
 *
 * Hard excludes, never suggested: Trakt hidden from recommendations, Trakt dropped shows,
 * titles the Stremio account removed, titles rated <= [LOW_RATING], and "Don't like" verdicts.
 */
class TasteProfile(
    private val signals: ProfileSignals,
    private val tastes: Map<String, TasteEntry>,
    private val nowMs: Long
) {
    /** Changes whenever any input to scoring changes; fold it into caches keyed on rankings. */
    val fingerprint: Long = signals.version * 31 + tastes.values.sumOf { it.id.hashCode() * 3L + it.taste.ordinal }

    /**
     * Hash of exactly what decides exclusion (not plays, dates or ratings above [LOW_RATING]),
     * so a cache of candidate lists is rebuilt only when a title enters or leaves the excluded set.
     */
    val exclusionKey: Int by lazy {
        val keys = signals.titles.values.filter { isExcluded(*it.ids.toTypedArray()) }.map { it.key }
        val disliked = tastes.values.filter { it.taste == Taste.DISLIKE }.map { it.id }
        (keys.sorted() + "|" + disliked.sorted()).hashCode()
    }

    private fun signalOf(ids: Array<out String?>) = signals.find(*ids)

    private fun verdictOf(ids: Array<out String?>): Taste? =
        ids.firstNotNullOfOrNull { id -> id?.let { tastes[it]?.taste ?: tastes[ProfileSignals.rootId(it)]?.taste } }

    private fun verdictOf(type: String, ids: Array<out String?>): Taste? =
        ids.firstNotNullOfOrNull { id ->
            id?.let { raw ->
                tastes[raw]?.takeIf { it.type == type }?.taste
                    ?: tastes[ProfileSignals.rootId(raw)]?.takeIf { it.type == type }?.taste
            }
        }

    /** The rating the viewer gave on Trakt (1-10), if any. */
    fun ratingOf(vararg ids: String?): Int? = signalOf(ids)?.rating

    /** Never suggest this title: it is hidden, dropped, removed, rated badly or disliked. */
    fun isExcluded(vararg ids: String?): Boolean {
        val s = signalOf(ids)
        if (s != null) {
            if ("recommendations" in s.hidden || "dropped" in s.hidden) return true
            if (s.stremioRemoved) return true
            if ((s.rating ?: 11) <= LOW_RATING) return true
        }
        return verdictOf(ids) == Taste.DISLIKE
    }

    /** Like [isExcluded], but TMDB aliases are resolved in the candidate's media-type namespace. */
    fun isExcludedForType(type: String, vararg ids: String?): Boolean {
        val s = signals.findTyped(type, *ids)
        if (s != null) {
            if ("recommendations" in s.hidden || "dropped" in s.hidden) return true
            if (s.stremioRemoved) return true
            if ((s.rating ?: 11) <= LOW_RATING) return true
        }
        return verdictOf(type, ids) == Taste.DISLIKE
    }

    /**
     * Never seed "More like" rows from this title. Narrower than [isExcluded]: a title dropped
     * from the Stremio library but watched is still a (low-affinity) seed.
     */
    fun isBlockedSeed(vararg ids: String?): Boolean {
        val s = signalOf(ids)
        if (s != null && ("dropped" in s.hidden || (s.rating ?: 11) <= LOW_RATING)) return true
        return verdictOf(ids) == Taste.DISLIKE
    }

    /** How much the viewer likes this title; 0 with no information beyond [fallbackLastWatchedMs]. */
    fun affinity(ids: List<String?>, fallbackLastWatchedMs: Long? = null): Double {
        val arr = ids.toTypedArray()
        val s = signalOf(arr)
        var score = 0.0
        s?.rating?.let { score += it - RATING_CENTER }
        verdictOf(arr)?.let { score += it.weight * 0.5 }
        if (s != null) {
            score += rewatches(s).coerceAtMost(MAX_REWATCHES) * REWATCH_BONUS
            if (s.stremioSeen && (s.stremioTimes > 0 || s.stremioCompletion > 0f)) {
                score += s.stremioCompletion - 0.4
            }
            if (s.stremioRemoved) score -= REMOVED_PENALTY
        }
        val last = listOfNotNull(fallbackLastWatchedMs, s?.lastWatched, s?.stremioLast).maxOrNull()
        if (last != null && last > 0) {
            val days = ((nowMs - last).coerceAtLeast(0L)) / DAY_MS.toDouble()
            score += RECENCY_MAX * 0.5.pow(days / RECENCY_HALF_LIFE_DAYS)
        }
        return score
    }

    private fun rewatches(s: TitleSignal): Int {
        val trakt = if (s.distinct > 0) (s.plays / s.distinct) - 1 else s.plays - 1
        return maxOf(trakt, s.stremioTimes - 1, 0)
    }

    /**
     * Genre (normalized name) -> summed weight over rated or voted titles. A title with a
     * rating counts rating - 5.5; one with only a verdict counts its Taste weight.
     */
    fun genreWeights(): Map<String, Double> {
        val out = HashMap<String, Double>()
        fun add(genres: Collection<String>, weight: Double) {
            genres.map(GenreIds::normalize).filter { it.isNotBlank() }.distinct()
                .forEach { out[it] = (out[it] ?: 0.0) + weight }
        }
        val counted = HashSet<String>()
        signals.titles.values.forEach { t ->
            val r = t.rating ?: return@forEach
            if (t.genres.isEmpty()) return@forEach
            counted += "${t.title}|${t.type}".lowercase()
            counted += t.ids
            add(t.genres, r - RATING_CENTER)
        }
        tastes.values.forEach { e ->
            val titleKey = "${e.title}|${e.type}".lowercase()
            if (e.id in counted || titleKey in counted || e.genres.isEmpty()) return@forEach
            counted += titleKey
            add(e.genres, e.taste.weight.toDouble())
        }
        return out
    }

    companion object {
        const val RATING_CENTER = 5.5
        const val LOW_RATING = 4
        const val RECENCY_MAX = 2.0
        const val RECENCY_HALF_LIFE_DAYS = 90.0
        const val REWATCH_BONUS = 0.75
        const val MAX_REWATCHES = 3
        const val REMOVED_PENALTY = 2.0
        private const val DAY_MS = 86_400_000L

        /** Trakt rating written for a verdict. */
        fun ratingFor(taste: Taste): Int = when (taste) {
            Taste.LOVE -> 10
            Taste.LIKE -> 8
            Taste.DISLIKE -> 2
        }

        /** The verdict a Trakt rating stands for; 4-6 is neutral (null). */
        fun tasteFor(rating: Int): Taste? = when {
            rating >= 9 -> Taste.LOVE
            rating in 7..8 -> Taste.LIKE
            rating <= 3 -> Taste.DISLIKE
            else -> null
        }
    }
}

/** Maps genre names (Trakt slugs, Stremio/TMDB names) to TMDB genre ids. */
object GenreIds {
    fun normalize(name: String): String = name.trim().lowercase().replace('-', ' ').replace("&", "and")
        .replace(Regex("\\s+"), " ")

    private val table: Map<String, List<Int>> = mapOf(
        "action" to listOf(28, 10759), "adventure" to listOf(12, 10759),
        "action and adventure" to listOf(10759),
        "animation" to listOf(16), "anime" to listOf(16), "comedy" to listOf(35),
        "crime" to listOf(80), "documentary" to listOf(99), "drama" to listOf(18),
        "family" to listOf(10751), "children" to listOf(10762, 10751), "kids" to listOf(10762),
        "fantasy" to listOf(14, 10765), "history" to listOf(36), "horror" to listOf(27),
        "music" to listOf(10402), "musical" to listOf(10402), "mystery" to listOf(9648),
        "romance" to listOf(10749), "science fiction" to listOf(878, 10765),
        "sci fi" to listOf(878, 10765), "sci fi and fantasy" to listOf(10765),
        "thriller" to listOf(53), "suspense" to listOf(53), "war" to listOf(10752, 10768),
        "war and politics" to listOf(10768), "western" to listOf(37),
        "reality" to listOf(10764), "news" to listOf(10763), "soap" to listOf(10766),
        "talk" to listOf(10767), "tv movie" to listOf(10770)
    )

    fun idsFor(name: String): List<Int> = table[normalize(name)].orEmpty()

    /** Normalized-name weights re-keyed by TMDB genre id (a name may stand for several ids). */
    fun toIdWeights(byName: Map<String, Double>): Map<Int, Double> {
        val out = HashMap<Int, Double>()
        byName.forEach { (name, w) -> idsFor(name).forEach { out[it] = (out[it] ?: 0.0) + w } }
        return out
    }
}
