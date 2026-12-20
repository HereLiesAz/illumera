package com.hereliesaz.illumera.data.profile

import android.content.Context
import android.content.SharedPreferences

/**
 * Every plain SharedPreferences store that keys entries by profile id, with how each one
 * spells that key. One list drives profile fork (copy) and profile delete (clear), so the two
 * can never drift apart.
 *
 * Credential stores (Stremio, Trakt, debrid, TorrentClaw, wutch) and the queue are private to
 * their owning classes, each of which has its own copy/clear method.
 */
object ProfileScopedPrefs {

    /**
     * One prefs file. [pattern] matches a key owned by a profile id and captures the text
     * before the id (group 1) and after it (group 2), so rewriting a key to another profile
     * is `group1 + newId + group2`. [category] is the fork category that carries the store;
     * null means the store is never copied but is still cleared on delete.
     */
    class Scope internal constructor(
        val prefsName: String,
        val category: ForkCategory?,
        private val pattern: (Int) -> Regex
    ) {
        fun owns(key: String, profileId: Int): Boolean = pattern(profileId).matches(key)

        /** [key] rewritten from [from] to [to], or null if [from] doesn't own it. */
        fun rewrite(key: String, from: Int, to: Int): String? {
            val match = pattern(from).matchEntire(key) ?: return null
            return match.groupValues[1] + to + match.groupValues[2]
        }
    }

    private fun scope(name: String, category: ForkCategory?, head: String, tail: String) =
        Scope(name, category) { id ->
            Regex("^(${head})${id}(${tail})$", RegexOption.DOT_MATCHES_ALL)
        }

    val scopes: List<Scope> = listOf(
        // Settings & preferences
        scope("illumera_row_sorts", ForkCategory.SETTINGS, "", "\\|.*"),
        // "<id>_movies", "<id>_series_disabled", "<id>_<screen>_<genre>_title_order", ...
        scope("illumera_screen_genres", ForkCategory.SETTINGS, "", "_.*"),
        scope("illumera_cinematic_audio", ForkCategory.SETTINGS, "", "\\..*"),
        scope("illumera_watchlist_ui", ForkCategory.SETTINGS, "sort_", ""),
        // "<kind>_p<id>:<playbackId>" (stream_, addon_, src_list_disabled_, excluded_sources_)
        scope("source_selection_prefs", ForkCategory.SETTINGS, "[A-Za-z_]+_p", ":.*"),
        // "<kind>_p<id>:<playbackId>" (audio_, subtitle_, subtitleDelay_)
        scope("playback_track_selection_prefs", ForkCategory.SETTINGS, "[A-Za-z_]+_p", ":.*"),
        scope("episode_browse_prefs", ForkCategory.SETTINGS, "p", ":.*"),
        // Taste & recommendations
        scope("illumera_taste", ForkCategory.TASTE, "p", ""),
        scope("illumera_personal_rows", ForkCategory.TASTE, "p", "_.*"),
        // Ratings, hidden items, play counts/dates from Trakt and Stremio ("p<id>_signals").
        scope("illumera_trakt_signals", ForkCategory.TASTE, "p", "_.*"),
        // Whether Love/Like/Don't like are sent to Trakt as ratings ("p<id>").
        scope("illumera_trakt_rating_sync", ForkCategory.SETTINGS, "p", ""),
        scope("illumera_auto_played", ForkCategory.TASTE, "[pc]", ""),
        // Hidden titles ("p<id>" ids, "p<id>_entries" names and sync provenance) and Continue
        // Watching dismissals ("p<id>").
        scope("illumera_hidden_titles", ForkCategory.TASTE, "p", "(?:_.*)?"),
        scope("illumera_cw_dismissals", ForkCategory.TASTE, "p", ""),
        // Local sync bookkeeping: never copied (a fork must re-merge against the account
        // itself), but erased with the profile.
        scope("trakt_watchlist_pending", null, "", "\\|.*"),
        // Rating writes Trakt hasn't confirmed: a fork re-merges against the account instead.
        scope("trakt_rating_outbox", null, "", "\\|.*"),
        // Unconfirmed Trakt watched/unwatched pushes, keyed "<profileId>|<playbackId>". Never
        // copied (the fork would push the source's pending history under its own account link
        // twice), but a deleted profile's queue must not leak into a profile reusing the id.
        scope("trakt_history_outbox", null, "", "\\|.*"),
        // Unconfirmed Trakt collection / hidden-recommendation pushes ("<profileId>|<KIND>|<id>"):
        // same rule as the outbox, never copied, cleared with the profile.
        scope("trakt_pending_changes", null, "", "\\|.*")
    )

    /** Copies [scope]'s entries from [from] to [to], replacing whatever [to] held. */
    fun copy(prefs: SharedPreferences, scope: Scope, from: Int, to: Int): Boolean {
        val all = prefs.all
        val editor = prefs.edit()
        all.keys.filter { scope.owns(it, to) }.forEach(editor::remove)
        all.forEach { (key, value) ->
            val newKey = scope.rewrite(key, from, to) ?: return@forEach
            when (value) {
                is String -> editor.putString(newKey, value)
                is Boolean -> editor.putBoolean(newKey, value)
                is Int -> editor.putInt(newKey, value)
                is Long -> editor.putLong(newKey, value)
                is Float -> editor.putFloat(newKey, value)
                is Set<*> -> editor.putStringSet(newKey, value.filterIsInstance<String>().toSet())
            }
        }
        return editor.commit()
    }

    /** Removes every entry [scope] holds for [profileId]. */
    fun clear(prefs: SharedPreferences, scope: Scope, profileId: Int): Boolean {
        val editor = prefs.edit()
        prefs.all.keys.filter { scope.owns(it, profileId) }.forEach(editor::remove)
        return editor.commit()
    }

    /** Copies every store belonging to [categories]; false if any write failed. */
    fun copyCategories(context: Context, categories: Set<ForkCategory>, from: Int, to: Int): Boolean {
        val copied = scopes.filter { it.category != null && it.category in categories }.all { scope ->
            copy(context.getSharedPreferences(scope.prefsName, Context.MODE_PRIVATE), scope, from, to)
        }
        // A fork that takes the taste data but not the Trakt connection must not claim the
        // source account's provenance: it would otherwise treat "not on the new account" as
        // "removed there" and skip the pulls the new account needs.
        if (copied && ForkCategory.TASTE in categories && ForkCategory.TRAKT !in categories) {
            return stripTraktProvenance(context, to)
        }
        return copied
    }

    /**
     * Clears what ties [profileId]'s copied hidden entries and signals to a Trakt account:
     * hidden "synced" flags, the Trakt pull cursors and each rating's "seen on Trakt" flag.
     */
    internal fun stripTraktProvenance(context: Context, profileId: Int): Boolean {
        val hiddenPrefs = context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE)
        val signalPrefs = context.getSharedPreferences("illumera_trakt_signals", Context.MODE_PRIVATE)
        return try {
            val editor1 = hiddenPrefs.edit()
            hiddenPrefs.getString("p${profileId}_entries", null)?.let { json ->
                val array = com.google.gson.JsonParser.parseString(json).asJsonArray
                array.forEach { if (it.isJsonObject) it.asJsonObject.addProperty("synced", false) }
                editor1.putString("p${profileId}_entries", array.toString())
            }
            val editor2 = signalPrefs.edit()
            signalPrefs.getString("p${profileId}_signals", null)?.let { json ->
                val blob = com.google.gson.JsonParser.parseString(json).asJsonObject
                blob.getAsJsonArray("titles")?.forEach {
                    if (it.isJsonObject) it.asJsonObject.addProperty("ratedFromTrakt", false)
                }
                blob.getAsJsonObject("cursors")?.let { cursors ->
                    cursors.keySet().filter { k -> k.startsWith("trakt_") }.forEach(cursors::remove)
                }
                editor2.putString("p${profileId}_signals", blob.toString())
            }
            editor1.commit() && editor2.commit()
        } catch (_: Exception) {
            false
        }
    }

    /** Erases [profileId]'s entries from every scoped store (profile delete / fork cleanup). */
    fun clearAll(context: Context, profileId: Int) {
        scopes.forEach { scope ->
            clear(context.getSharedPreferences(scope.prefsName, Context.MODE_PRIVATE), scope, profileId)
        }
    }
}
