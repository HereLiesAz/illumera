package com.hereliesaz.illumera.data.taste

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One title the viewer hid. [ids] are its base ids (IMDb "tt1", "tmdb:5"; never episode ids).
 * [synced] is provenance: the account's hidden list is known to carry (or was sent) this entry,
 * so the account removing it removes it here too. A local-only hide is never wiped by a sync.
 */
data class HiddenTitle(
    val key: String,
    val ids: List<String>,
    val type: String = "movie",
    val title: String? = null,
    val poster: String? = null,
    val synced: Boolean = false
)

/** A title the account lists as hidden (ids already mapped to local ids). */
data class RemoteHidden(val ids: List<String>, val type: String, val title: String?)

/** Immutable hidden state: [ids] is what filters read; [entries] adds names and provenance. */
internal data class HiddenState(val ids: Set<String> = emptySet(), val entries: List<HiddenTitle> = emptyList()) {

    /** Hides [newIds] (merging into an entry that already covers one of them). */
    fun withHidden(
        newIds: Collection<String>, type: String, title: String?, poster: String?, synced: Boolean
    ): HiddenState {
        val bases = newIds.map(::baseTitleId).filter { it.isNotBlank() }.distinct()
        if (bases.isEmpty()) return this
        val aliases = bases.flatMap(::titleAliases).toSet()
        val existing = entries.firstOrNull { e -> e.ids.any { it in aliases } || e.ids.flatMap(::titleAliases).any { it in aliases } }
        val merged = if (existing == null) {
            HiddenTitle(entryKey(bases), bases, type, title?.takeIf { it.isNotBlank() }, poster?.takeIf { it.isNotBlank() }, synced)
        } else existing.copy(
            ids = (existing.ids + bases).distinct(),
            title = existing.title ?: title?.takeIf { it.isNotBlank() },
            poster = existing.poster ?: poster?.takeIf { it.isNotBlank() },
            synced = existing.synced || synced
        )
        val list = if (existing == null) entries + merged else entries.map { if (it === existing) merged else it }
        return HiddenState(ids + aliases, list)
    }

    /** Un-hides the entry [key] (or a legacy id with no entry); used when the account un-hides it. */
    fun withoutKey(key: String): HiddenState {
        val entry = entries.firstOrNull { it.key == key }
        val removedAliases = (entry?.ids ?: listOf(key)).flatMap(::titleAliases).toSet()
        val rest = entries.filterNot { it === entry }
        val keep = rest.flatMap { e -> e.ids.flatMap(::titleAliases) }.toSet()
        return HiddenState(ids - (removedAliases - keep), rest)
    }

    /** Un-hides every entry that shares an alias with [ids] (and legacy bare ids with no entry). */
    fun withoutIds(ids: Collection<String>): HiddenState {
        val aliases = ids.flatMap { titleAliases(baseTitleId(it)) }.toSet()
        if (aliases.isEmpty()) return this
        var s = this
        for (e in entries) {
            if (e.ids.flatMap(::titleAliases).any { it in aliases }) s = s.withoutKey(e.key)
        }
        val entryAliases = s.entries.flatMap { e -> e.ids.flatMap(::titleAliases) }.toSet()
        return HiddenState(s.ids - (aliases - entryAliases), s.entries)
    }

    /** Fills a missing name / poster on entry [key] (resolved later for older hides). */
    fun withArt(key: String, title: String?, poster: String?): HiddenState = copy(entries = entries.map { e ->
        if (e.key != key) e else e.copy(
            title = e.title?.takeIf { it.isNotBlank() } ?: title,
            poster = e.poster?.takeIf { it.isNotBlank() } ?: poster
        )
    })

    fun forgetProvenance() = copy(entries = entries.map { it.copy(synced = false) })

    /**
     * Folds the account's hidden list in. A listed title becomes hidden here (and gains
     * provenance when already hidden locally). An entry that has provenance but is no longer
     * listed is un-hidden. Entries without provenance, ids with a queued change ([pending]) and
     * titles with a Don't-like verdict ([disliked], which the account also lists) are left alone.
     * [complete] false (truncated or failed read) skips removals.
     */
    fun mergeRemote(remote: List<RemoteHidden>, pending: Set<String>, disliked: Set<String>, complete: Boolean): HiddenState {
        val pendingAl = pending.flatMap(::titleAliases).toSet()
        val dislikedAl = disliked.flatMap(::titleAliases).toSet()
        val listed = mutableSetOf<String>()
        var s = this
        for (r in remote) {
            val bases = r.ids.map(::baseTitleId).filter { it.isNotBlank() }.distinct()
            val al = bases.flatMap(::titleAliases).toSet()
            listed += al
            if (al.any { it in pendingAl } || al.any { it in dislikedAl }) continue
            s = s.withHidden(bases, r.type, r.title, null, synced = true)
        }
        if (complete) {
            for (e in s.entries.toList()) {
                val al = e.ids.flatMap(::titleAliases).toSet()
                if (e.synced && al.none { it in pendingAl } && al.none { it in listed }) s = s.withoutKey(e.key)
            }
        }
        return s
    }
}

/** "tt1:1:2" -> "tt1"; "tmdb:5:1:2" -> "tmdb:5"; "5" -> "tmdb:5". */
internal fun baseTitleId(id: String): String {
    val parts = id.trim().split(":")
    val head = parts[0]
    return when {
        head.isEmpty() -> ""
        head == "tmdb" -> if (parts.size >= 2 && parts[1].isNotEmpty()) "tmdb:${parts[1]}" else ""
        head.all { it.isDigit() } -> "tmdb:$head"
        head.startsWith("tt") || parts.size < 2 -> head
        else -> "$head:${parts[1]}"
    }
}

private fun entryKey(bases: List<String>) = bases.firstOrNull { it.startsWith("tt") } ?: bases.first()

/**
 * Per-profile titles the viewer removed from browse rows, search and suggestions with the card
 * menu's "Remove". Filtered wherever "Don't like" is (see [withoutHidden]). Names and sync
 * provenance live beside the id set ("p<id>_entries"); the account's hidden list is merged in
 * by [applyRemote], and [com.hereliesaz.illumera.data.trakt.TraktIntegration.hideTitle] sends hides out.
 */
@Singleton
class HiddenTitlesStore internal constructor(
    private val prefs: SharedPreferences,
    private val activeProfileIds: StateFlow<Int?>,
    scope: CoroutineScope
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        profileConfigurationManager: ProfileConfigurationManager
    ) : this(
        context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE),
        profileConfigurationManager.activeProfileId,
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )

    private val gson = Gson()
    private val lock = Any()
    private val listType = object : TypeToken<List<HiddenTitle>>() {}.type

    private val _state = MutableStateFlow(HiddenState())
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    private val _entries = MutableStateFlow<List<HiddenTitle>>(emptyList())
    /** Active profile's hidden title ids. */
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    init {
        scope.launch {
            activeProfileIds.collect { profileId ->
                publish(profileId?.let(::read) ?: HiddenState())
            }
        }
    }

    // Every local hide / un-hide / provenance change takes the next number, so a sync that began
    // before it can tell the entry changed under it (see [beginSync], [applyRemote]).
    private val changeSeq = java.util.concurrent.atomic.AtomicLong()
    private val touched = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun touch(profileId: Int, ids: Collection<String>) {
        val n = changeSeq.incrementAndGet()
        ids.flatMap { titleAliases(baseTitleId(it)) }.forEach { touched["$profileId|$it"] = n }
    }

    /** Marks the start of an account sync: pass the result to [applyRemote] once the fetch is done. */
    fun beginSync(): Long = changeSeq.get()

    /** Hides every id the title is known by, plus each id's canonical forms (see [titleAliases]). */
    fun hide(
        ids: Collection<String>,
        type: String = "movie",
        title: String? = null,
        poster: String? = null,
        synced: Boolean = false
    ) {
        val profileId = activeProfileIds.value ?: return
        touch(profileId, ids)
        edit(profileId) { it.withHidden(ids.filter { id -> id.isNotBlank() }, type, title, poster, synced) }
    }

    /** Active profile's hidden entries (name, type, poster where known), for the Library's Hidden filter. */
    val entries: StateFlow<List<HiddenTitle>> = _entries.asStateFlow()

    /** Un-hides the title under every alias of [ids]. The caller queues the account side. */
    fun unhide(ids: Collection<String>) {
        val profileId = activeProfileIds.value ?: return
        touch(profileId, ids)
        edit(profileId) { it.withoutIds(ids) }
    }

    /** Remembers art resolved later for an older entry that had no name or poster. */
    fun rememberArt(key: String, title: String?, poster: String?) {
        val profileId = activeProfileIds.value ?: return
        edit(profileId) { it.withArt(key, title, poster) }
    }

    /** Records that the account now carries the hide of [ids] (it was sent or queued). */
    fun markSynced(ids: Collection<String>) {
        val profileId = activeProfileIds.value ?: return
        val aliases = ids.flatMap { titleAliases(baseTitleId(it)) }.toSet()
        touch(profileId, ids)
        edit(profileId) { s ->
            s.copy(entries = s.entries.map { e ->
                if (e.ids.flatMap(::titleAliases).any { it in aliases }) e.copy(synced = true) else e
            })
        }
    }

    /**
     * Folds the account's hidden list into [profileId]'s hides (see [HiddenState.mergeRemote]).
     * [since] is [beginSync]'s value from before the list was fetched: titles hidden, un-hidden or
     * marked synced after it count as pending, since the fetched list predates them.
     */
    fun applyRemote(
        profileId: Int,
        remote: List<RemoteHidden>,
        pending: Set<String>,
        disliked: Set<String>,
        complete: Boolean,
        since: Long = Long.MAX_VALUE
    ) {
        val prefix = "$profileId|"
        val changedDuring = touched.filter { (k, n) -> n > since && k.startsWith(prefix) }.keys.map { it.removePrefix(prefix) }
        edit(profileId) { it.mergeRemote(remote, pending + changedDuring, disliked, complete) }
    }

    /** The account disconnected: keep every hide, forget which ones the account knew about. */
    fun forgetSyncProvenance(profileId: Int) = edit(profileId) { it.forgetProvenance() }

    private fun edit(profileId: Int, change: (HiddenState) -> HiddenState) = synchronized(lock) {
        val current = if (activeProfileIds.value == profileId) _state.value else read(profileId)
        val next = change(current)
        if (next == current) return@synchronized
        prefs.edit()
            .putStringSet(key(profileId), next.ids)
            .putString(entriesKey(profileId), gson.toJson(next.entries))
            .apply()
        if (activeProfileIds.value == profileId) publish(next)
    }

    private fun publish(state: HiddenState) {
        _state.value = state
        _ids.value = state.ids
        _entries.value = state.entries
    }

    private fun read(profileId: Int): HiddenState {
        val ids = prefs.getStringSet(key(profileId), null)?.toSet().orEmpty()
        val entries = runCatching {
            prefs.getString(entriesKey(profileId), null)?.let { gson.fromJson<List<HiddenTitle>>(it, listType) }
        }.getOrNull().orEmpty()
        return HiddenState(ids, entries)
    }

    private fun key(profileId: Int) = "p$profileId"
    private fun entriesKey(profileId: Int) = "p${profileId}_entries"
}

/**
 * Every spelling a title id can take across screens: Home rows use IMDb ("tt1"), TMDB-sourced
 * rails use "tmdb:N" (sometimes a bare number), and episodes carry season/episode suffixes
 * ("tt1:1:2", "tmdb:5:1:2:0"). Always includes [id] itself.
 */
internal fun titleAliases(id: String): Set<String> {
    if (id.isBlank()) return emptySet()
    val out = linkedSetOf(id)
    val parts = id.split(":")
    val base = when {
        parts.size >= 2 && parts[0] == "tmdb" -> "tmdb:${parts[1]}"
        else -> parts[0]
    }
    if (base.isNotEmpty()) out += base
    if (base.isNotEmpty() && base.all { it.isDigit() }) out += "tmdb:$base"
    return out
}

/** True when any alias of [id] is in this hidden set (matches in both directions). */
fun Set<String>.hidesId(id: String): Boolean =
    isNotEmpty() && titleAliases(id).any { it in this }

/** Items whose id (under any alias) is not in [hidden]. */
fun <T> List<T>.withoutHidden(hidden: Set<String>, idOf: (T) -> String): List<T> =
    if (hidden.isEmpty()) this else filterNot { hidden.hidesId(idOf(it)) }
