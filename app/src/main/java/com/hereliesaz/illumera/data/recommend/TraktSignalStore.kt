package com.hereliesaz.illumera.data.recommend

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedMovie
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedShow
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.trakt.localIdsFor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the Trakt and Stremio accounts say about one title, beyond "watched". Trakt fields
 * (ratings, hidden, plays, history dates, genres) are cleared when Trakt disconnects; the
 * `stremio*` fields when the Stremio account does. [ids] holds every local id the title is
 * known by ("tt123", "tmdb:456", ...); the first is its key.
 */
data class TitleSignal(
    val ids: List<String> = emptyList(),
    val type: String = "movie",
    val title: String? = null,
    val genres: List<String> = emptyList(),
    // Trakt
    val rating: Int? = null,
    val ratedAt: Long? = null,
    /**
     * True once the rating was seen on Trakt (pulled, or confirmed by a successful push). Only
     * such a rating can be "removed on Trakt"; one set locally and never sent must survive a pull.
     */
    val ratedFromTrakt: Boolean = false,
    /** Trakt hidden sections that list this title: recommendations, dropped, calendar, progress_watched. */
    val hidden: Set<String> = emptySet(),
    val plays: Int = 0,
    /** Distinct episodes watched (shows); 0 for movies. */
    val distinct: Int = 0,
    val firstWatched: Long? = null,
    val lastWatched: Long? = null,
    // Stremio
    val stremioSeen: Boolean = false,
    val stremioTimes: Int = 0,
    val stremioTimeMs: Long = 0,
    /** 0..1 share of the title watched (1 once timesWatched > 0). */
    val stremioCompletion: Float = 0f,
    val stremioLast: Long? = null,
    /** The account dropped the title from its library. A negative signal. */
    val stremioRemoved: Boolean = false
) {
    /**
     * The first id; a "tmdb:N" id is shared by a movie and a show, so it is prefixed with the type
     * bucket and the two never collide.
     */
    val key: String get() = aliasKey(ids.firstOrNull().orEmpty(), type)

    private fun hasTrakt() = rating != null || hidden.isNotEmpty() || plays > 0 ||
        firstWatched != null || lastWatched != null

    private fun hasStremio() = stremioSeen

    internal fun withoutTrakt() = copy(
        rating = null, ratedAt = null, ratedFromTrakt = false, hidden = emptySet(), plays = 0, distinct = 0,
        firstWatched = null, lastWatched = null,
        genres = if (hasStremio()) genres else emptyList()
    )

    internal fun withoutStremio() = copy(
        stremioSeen = false, stremioTimes = 0, stremioTimeMs = 0, stremioCompletion = 0f,
        stremioLast = null, stremioRemoved = false
    )

    internal fun isBlank() = !hasTrakt() && !hasStremio()
}

private fun typeBucket(type: String) = if (type == "movie") "movie" else "series"

/** The index key of [alias] for a [type]: tmdb ids are per type (a movie and a show may share N). */
internal fun aliasKey(alias: String, type: String): String =
    if (alias.startsWith("tmdb:")) "${typeBucket(type)}|$alias" else alias

/** An immutable per-profile snapshot. [version] increases with every change. */
class ProfileSignals(
    val titles: Map<String, TitleSignal> = emptyMap(),
    val cursors: Map<String, String> = emptyMap(),
    val version: Long = 0L
) {
    private val byAlias: Map<String, TitleSignal> by lazy {
        buildMap { titles.values.forEach { t -> t.ids.forEach { if (!containsKey(it)) put(it, t) } } }
    }
    private val byTypedAlias: Map<String, TitleSignal> by lazy {
        buildMap { titles.values.forEach { t -> t.ids.forEach { put(aliasKey(it, t.type), t) } } }
    }

    /** Like [find], but a "tmdb:N" id only matches a title of [type] (a movie and a show may share N). */
    fun findTyped(type: String, vararg ids: String?): TitleSignal? {
        for (raw in ids) {
            raw ?: continue
            byTypedAlias[aliasKey(raw, type)]?.let { return it }
            byTypedAlias[aliasKey(rootId(raw), type)]?.let { return it }
        }
        return null
    }

    /** The title any of [ids] names; ids are matched whole, with an episode suffix stripped. */
    fun find(vararg ids: String?): TitleSignal? {
        for (raw in ids) {
            raw ?: continue
            byAlias[raw]?.let { return it }
            byAlias[rootId(raw)]?.let { return it }
        }
        return null
    }

    val hasWatchedSnapshot: Boolean get() = cursors.containsKey(TraktSignalStore.CURSOR_WATCHED_SNAPSHOT)

    /** Every alias of every title Trakt says was watched (plays > 0). */
    fun watchedAliases(): Set<String> =
        titles.values.filter { it.plays > 0 }.flatMapTo(mutableSetOf()) { it.ids }

    companion object {
        val EMPTY = ProfileSignals()

        /** "tt1:2:3" -> "tt1"; "tmdb:5:2:3" -> "tmdb:5"; "kitsu:9" stays. */
        fun rootId(id: String): String {
            val parts = id.split(':')
            return when {
                parts.size >= 3 && parts.takeLast(2).all { it.toIntOrNull() != null } ->
                    parts.dropLast(2).joinToString(":")
                else -> id
            }
        }
    }
}

/** Mutable view handed to [TraktSignalStore.update]; kept consistent with its alias index. */
class SignalEditor internal constructor(
    titles: Collection<TitleSignal>,
    val cursors: MutableMap<String, String>
) {
    private val byKey = LinkedHashMap<String, TitleSignal>().apply { titles.forEach { put(it.key, it) } }
    private val keyOfAlias = HashMap<String, String>().apply {
        titles.forEach { t -> t.ids.forEach { put(aliasKey(it, t.type), t.key) } }
    }

    val all: Collection<TitleSignal> get() = byKey.values

    /** The title [ids] name for [type]; a "tmdb:N" id matches only a title of that type. */
    fun find(ids: Collection<String>, type: String): TitleSignal? =
        ids.firstNotNullOfOrNull { keyOfAlias[aliasKey(it, type)]?.let(byKey::get) }

    /** Applies [change] to the title [ids] names, creating it when new. */
    fun edit(ids: Collection<String>, type: String, title: String?, change: (TitleSignal) -> TitleSignal) {
        val clean = ids.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        val existing = find(clean, type)
        val base = existing ?: TitleSignal(ids = clean, type = type, title = title)
        val merged = change(base).let {
            it.copy(
                ids = (it.ids + clean).distinct(),
                title = it.title ?: title,
                genres = it.genres
            )
        }
        replace(existing, merged)
    }

    /** Replaces every title with [transform]'s result, dropping any that comes back blank. */
    fun mapAll(transform: (TitleSignal) -> TitleSignal) {
        byKey.values.toList().forEach { replace(it, transform(it)) }
    }

    private fun replace(old: TitleSignal?, new: TitleSignal) {
        old?.let {
            byKey.remove(it.key)
            it.ids.forEach { id -> keyOfAlias.remove(aliasKey(id, it.type)) }
        }
        if (new.isBlank()) return
        byKey[new.key] = new
        new.ids.forEach { keyOfAlias[aliasKey(it, new.type)] = new.key }
    }

    internal fun snapshotTitles(): List<TitleSignal> = byKey.values.toList()
}

/**
 * Per-profile store of the signals the Trakt and Stremio accounts carry beyond watched flags:
 * ratings, hidden/dropped items, play counts and watch dates, Stremio completion and removals.
 * Feeds [TasteProfile]. Stored locally per profile ("p<id>_signals"); a fork copies it with the
 * TASTE category, and each account's part is erased when that account disconnects.
 */
@Singleton
class TraktSignalStore internal constructor(
    private val prefs: SharedPreferences,
    private val activeProfileIds: StateFlow<Int?>,
    scope: CoroutineScope
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        profileConfigurationManager: ProfileConfigurationManager
    ) : this(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
        profileConfigurationManager.activeProfileId,
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )

    private val gson = Gson()
    private val lock = Any()

    private data class Blob(
        val version: Long = 0L,
        val titles: List<TitleSignal> = emptyList(),
        val cursors: Map<String, String> = emptyMap()
    )

    private val _signals = MutableStateFlow(ProfileSignals.EMPTY)
    /** The active profile's signals; emits on every change and on a profile switch. */
    val signals: StateFlow<ProfileSignals> = _signals.asStateFlow()

    init {
        scope.launch {
            activeProfileIds.collect { id -> _signals.value = id?.let(::read) ?: ProfileSignals.EMPTY }
        }
    }

    fun snapshot(): ProfileSignals = _signals.value

    /** Reads [profileId]'s signals (also for a non-active profile). */
    fun snapshotFor(profileId: Int): ProfileSignals =
        if (activeProfileIds.value == profileId) _signals.value else read(profileId)

    /** Edits [profileId]'s signals atomically; returns whether anything changed. */
    fun update(profileId: Int, block: (SignalEditor) -> Unit): Boolean = synchronized(lock) {
        val current = read(profileId)
        val editor = SignalEditor(current.titles.values, current.cursors.toMutableMap())
        block(editor)
        val titles = editor.snapshotTitles()
        if (titles == current.titles.values.toList() && editor.cursors == current.cursors) return@synchronized false
        val next = ProfileSignals(titles.associateBy { it.key }, editor.cursors.toMap(), current.version + 1)
        write(profileId, next)
        if (activeProfileIds.value == profileId) _signals.value = next
        true
    }

    fun clearTrakt(profileId: Int) {
        update(profileId) { e ->
            e.mapAll { it.withoutTrakt() }
            e.cursors.keys.filter { it.startsWith(TRAKT_CURSOR_PREFIX) }.forEach(e.cursors::remove)
        }
    }

    fun clearStremio(profileId: Int) {
        update(profileId) { e -> e.mapAll { it.withoutStremio() } }
    }

    /** Erases everything held for [profileId] (profile delete). */
    fun clearAll(profileId: Int) = synchronized(lock) {
        prefs.edit().remove(key(profileId)).commit()
        if (activeProfileIds.value == profileId) _signals.value = ProfileSignals.EMPTY
    }

    /**
     * Records Trakt's /sync/watched lists: per-title plays (show: total episode plays and the
     * distinct episodes), last watched and genres. A title no longer listed has its plays
     * reset (Trakt's history was cleared). Marks the snapshot as loaded.
     */
    fun recordWatched(profileId: Int, movies: List<TraktWatchedMovie>, shows: List<TraktWatchedShow>) {
        update(profileId) { e ->
            val seen = mutableSetOf<String>()
            fun mark(ids: List<String>, type: String) { e.find(ids, type)?.let { seen += it.key } }
            movies.forEach { w ->
                val ids = localIdsFor(w.movie.ids)
                if (ids.isEmpty()) return@forEach
                e.edit(ids, "movie", w.movie.title) { t ->
                    t.copy(
                        plays = (w.plays ?: 1).coerceAtLeast(1),
                        lastWatched = maxOfNullable(t.lastWatched, parse(w.lastWatchedAt)),
                        genres = w.movie.genres?.takeIf { it.isNotEmpty() } ?: t.genres
                    )
                }
                mark(ids, "movie")
            }
            shows.forEach { w ->
                val ids = localIdsFor(w.show.ids)
                if (ids.isEmpty()) return@forEach
                val episodes = w.seasons.orEmpty().flatMap { it.episodes.orEmpty() }
                val total = episodes.sumOf { (it.plays ?: 1).coerceAtLeast(1) }
                e.edit(ids, "series", w.show.title) { t ->
                    t.copy(
                        plays = maxOf(w.plays ?: 0, total).coerceAtLeast(1),
                        distinct = episodes.size,
                        lastWatched = maxOfNullable(t.lastWatched, parse(w.lastWatchedAt)),
                        genres = w.show.genres?.takeIf { it.isNotEmpty() } ?: t.genres
                    )
                }
                mark(ids, "series")
            }
            e.mapAll { t -> if (t.key in seen || t.plays == 0) t else t.copy(plays = 0, distinct = 0) }
            e.cursors[CURSOR_WATCHED_SNAPSHOT] = System.currentTimeMillis().toString()
        }
    }

    /**
     * Records one Stremio library item's state. [removed] marks a title the account dropped.
     * Counts and times only grow; [lastWatchedMs] only moves forward.
     */
    fun recordStremio(
        profileId: Int,
        id: String,
        type: String,
        title: String?,
        timesWatched: Int,
        overallTimeWatchedMs: Long,
        completion: Float,
        lastWatchedMs: Long?,
        removed: Boolean
    ) {
        val root = ProfileSignals.rootId(id)
        update(profileId) { e ->
            e.edit(listOf(root), type, title) { t ->
                t.copy(
                    stremioSeen = true,
                    stremioTimes = maxOf(t.stremioTimes, timesWatched),
                    stremioTimeMs = maxOf(t.stremioTimeMs, overallTimeWatchedMs),
                    stremioCompletion = maxOf(t.stremioCompletion, completion.coerceIn(0f, 1f)),
                    stremioLast = maxOfNullable(t.stremioLast, lastWatchedMs),
                    stremioRemoved = removed
                )
            }
        }
    }

    private fun read(profileId: Int): ProfileSignals = runCatching {
        val json = prefs.getString(key(profileId), null) ?: return ProfileSignals.EMPTY
        val blob = gson.fromJson(json, Blob::class.java) ?: return ProfileSignals.EMPTY
        ProfileSignals(
            blob.titles.filter { it.ids.isNotEmpty() }.associateBy { it.key },
            blob.cursors,
            blob.version
        )
    }.getOrDefault(ProfileSignals.EMPTY)

    private fun write(profileId: Int, signals: ProfileSignals) {
        prefs.edit()
            .putString(key(profileId), gson.toJson(Blob(signals.version, signals.titles.values.toList(), signals.cursors)))
            .apply()
    }

    private fun key(profileId: Int) = "p${profileId}_signals"

    companion object {
        const val PREFS = "illumera_trakt_signals"
        const val TRAKT_CURSOR_PREFIX = "trakt_"
        const val CURSOR_WATCHED_SNAPSHOT = "trakt_watched_snapshot"

        internal fun parse(iso: String?): Long? =
            iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

        internal fun maxOfNullable(a: Long?, b: Long?): Long? =
            if (a == null) b else if (b == null) a else maxOf(a, b)
    }
}
