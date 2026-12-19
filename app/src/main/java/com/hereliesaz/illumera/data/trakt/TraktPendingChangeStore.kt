package com.hereliesaz.illumera.data.trakt

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Durable queue of Trakt list changes (collection, hidden recommendations) that Trakt has not
 * confirmed yet. Same contract as [TraktHistoryOutbox] and [TraktWatchlistPendingStore]: the
 * change is recorded before the push, cleared when Trakt accepts it, retried by
 * [TraktIntegration.drainPending], and the latest entry per (kind, id) wins. Readers that diff
 * local against remote state must treat a pending id as authoritative.
 */
@Singleton
class TraktPendingChangeStore(private val prefs: SharedPreferences) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences("trakt_pending_changes", Context.MODE_PRIVATE))

    /**
     * HIDDEN is the card menu's "Hide title" / Library Unhide; HIDDEN_DISLIKE is the Don't-like
     * verdict's own hidden-from-recommendations write. They never share a key, so one cannot
     * overwrite the other's queued change for the same title.
     */
    enum class Kind { COLLECTION, HIDDEN, HIDDEN_DISLIKE, PLAYBACK_DELETE }
    enum class Op { ADD, REMOVE }

    data class Pending(val kind: Kind, val id: String, val type: String, val op: Op)

    fun mark(profileId: Int, kind: Kind, id: String, type: String, op: Op) {
        prefs.edit { putString(key(profileId, kind, id), "${op.name}|$type") }
    }

    fun clear(profileId: Int, kind: Kind, id: String) {
        prefs.edit { remove(key(profileId, kind, id)) }
    }

    /** Ids with a queued hidden change of either kind (what a Trakt-hidden import must not undo). */
    fun pendingHiddenIds(profileId: Int): Set<String> =
        (pending(profileId, Kind.HIDDEN) + pending(profileId, Kind.HIDDEN_DISLIKE)).map { it.id }.toSet()

    fun pending(profileId: Int, kind: Kind? = null): List<Pending> {
        val prefix = "$profileId|"
        return prefs.all.mapNotNull { (k, v) ->
            if (!k.startsWith(prefix) || v !is String) return@mapNotNull null
            val rest = k.removePrefix(prefix)
            val parsedKind = runCatching { Kind.valueOf(rest.substringBefore('|')) }.getOrNull()
                ?: return@mapNotNull null
            if (kind != null && parsedKind != kind) return@mapNotNull null
            val op = runCatching { Op.valueOf(v.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
            Pending(parsedKind, rest.substringAfter('|'), v.substringAfter('|'), op)
        }
    }

    /** Drops everything queued for [profileId] (Trakt disconnect, profile deletion). */
    fun clearProfile(profileId: Int) {
        val prefix = "$profileId|"
        prefs.edit { prefs.all.keys.filter { it.startsWith(prefix) }.forEach { remove(it) } }
    }

    private fun key(profileId: Int, kind: Kind, id: String) = "$profileId|${kind.name}|$id"
}
