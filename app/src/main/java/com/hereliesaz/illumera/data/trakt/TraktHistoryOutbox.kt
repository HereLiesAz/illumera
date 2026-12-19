package com.hereliesaz.illumera.data.trakt

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Durable outbox of watched-state changes Trakt has not confirmed yet.
 *
 * Watched history is permanent locally; Trakt must learn about every watch. A push that
 * fails (offline, 429, 5xx, app killed) is recorded here before/after the attempt and
 * re-sent at the start of every Trakt sync / worker run. The latest entry per title or
 * episode wins, so an explicit unwatch overrides an earlier queued watch. Pending
 * entries beat pulled remote state: sync never undoes a change that is still queued.
 *
 * Ids are local history ids with the stream index stripped: "tt1", "tt1:2:3", "tmdb:5:2:3".
 */
@Singleton
class TraktHistoryOutbox(private val prefs: SharedPreferences) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences("trakt_history_outbox", Context.MODE_PRIVATE))

    enum class Op { ADD, REMOVE }

    data class Entry(val id: String, val op: Op, val atMs: Long)

    fun mark(profileId: Int, id: String, op: Op, atMs: Long = System.currentTimeMillis()) {
        prefs.edit { putString(key(profileId, normalizePlaybackId(id)), "${op.name}|$atMs") }
    }

    fun clear(profileId: Int, id: String) {
        prefs.edit { remove(key(profileId, normalizePlaybackId(id))) }
    }

    /** Drops every queued change for [profileId] (Trakt disconnect, profile deletion). */
    fun clearProfile(profileId: Int) {
        val prefix = "$profileId|"
        prefs.edit { prefs.all.keys.filter { it.startsWith(prefix) }.forEach { remove(it) } }
    }

    fun pending(profileId: Int): List<Entry> {
        val prefix = "$profileId|"
        return prefs.all.mapNotNull { (k, v) ->
            if (!k.startsWith(prefix) || v !is String) return@mapNotNull null
            val op = runCatching { Op.valueOf(v.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
            val at = v.substringAfter('|').toLongOrNull() ?: 0L
            Entry(k.removePrefix(prefix), op, at)
        }
    }

    private fun key(profileId: Int, id: String) = "$profileId|$id"
}
