package com.hereliesaz.illumera.data.trakt

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Durable outbox of rating changes (Love/Like/Don't like) Trakt hasn't confirmed, like
 * [TraktHistoryOutbox]. The latest entry per title wins, so clearing a verdict overrides an
 * earlier queued rating. Pending entries beat pulled ratings: a pull never undoes them.
 * Ids are local ids ("tt1" or "tmdb:5").
 */
@Singleton
class TraktRatingOutbox(private val prefs: SharedPreferences) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    /** [rating] null means "remove the rating". [type] is "movie" or "series". */
    data class Entry(val id: String, val type: String, val rating: Int?, val atMs: Long)

    fun mark(profileId: Int, id: String, type: String, rating: Int?, atMs: Long = System.currentTimeMillis()) {
        synchronized(this) {
            prefs.edit { putString(key(profileId, id), "${rating ?: 0}|$type|$atMs") }
        }
    }

    fun clear(profileId: Int, id: String) {
        synchronized(this) {
            prefs.edit { remove(key(profileId, id)) }
        }
    }

    /** Removes only the exact outbox value that the remote request acknowledged. */
    fun clearIfMatches(profileId: Int, entry: Entry): Boolean = synchronized(this) {
        val stored = prefs.getString(key(profileId, entry.id), null) ?: return@synchronized false
        val parts = stored.split('|')
        val rating = parts.firstOrNull()?.toIntOrNull()?.takeIf { it in 1..10 }
        val type = parts.getOrNull(1)
        val atMs = parts.getOrNull(2)?.toLongOrNull()
        if (rating != entry.rating || type != entry.type || atMs != entry.atMs) {
            return@synchronized false
        }
        prefs.edit { remove(key(profileId, entry.id)) }
        true
    }

    fun clearProfile(profileId: Int) {
        val prefix = "$profileId|"
        prefs.edit { prefs.all.keys.filter { it.startsWith(prefix) }.forEach(::remove) }
    }

    fun pending(profileId: Int): List<Entry> {
        val prefix = "$profileId|"
        return prefs.all.mapNotNull { (k, v) ->
            if (!k.startsWith(prefix) || v !is String) return@mapNotNull null
            val parts = v.split('|')
            if (parts.size < 3) return@mapNotNull null
            val rating = parts[0].toIntOrNull()?.takeIf { it in 1..10 }
            Entry(k.removePrefix(prefix), parts[1], rating, parts[2].toLongOrNull() ?: 0L)
        }
    }

    private fun key(profileId: Int, id: String) = "$profileId|$id"

    companion object {
        const val PREFS = "trakt_rating_outbox"
    }
}
