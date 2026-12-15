package com.hereliesaz.illumera.data.recommend

import android.content.Context
import android.content.SharedPreferences
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile record of how each title was started: by the viewer, or by the queue or its
 * suggested list. SimilarTitlesEngine skips auto-started titles as seeds for "More like" /
 * "Because you watched", so those rows follow only what the viewer chose to watch.
 *
 * A manual play marks the title as chosen and clears any auto mark. A title the viewer chose
 * stays chosen: the queue playing its next episode, or playing it again, must not turn a
 * deliberate pick back into an automatic one. Ids are root ids (series id, not episode).
 */
@Singleton
class AutoPlayedStore internal constructor(
    private val prefs: SharedPreferences,
    private val activeProfileId: () -> Int?
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        profileConfigurationManager: ProfileConfigurationManager
    ) : this(
        context.getSharedPreferences("illumera_auto_played", Context.MODE_PRIVATE),
        { profileConfigurationManager.activeProfileId.value }
    )

    /** Whether [id]'s title was started only by the queue, never chosen by the viewer. */
    fun contains(id: String): Boolean = read(AUTO).contains(rootId(id))

    /** Records how [playbackId]'s title was started: by the queue ([automatic]) or by hand. */
    fun record(playbackId: String, automatic: Boolean) {
        val profileId = activeProfileId() ?: return
        val id = rootId(playbackId).takeIf { it.isNotBlank() } ?: return
        val auto = read(AUTO, profileId)
        val chosen = read(CHOSEN, profileId)
        if (automatic) {
            // The viewer already picked this title: an automatic play of it doesn't undo that.
            if (id in chosen || id in auto) return
            prefs.edit().putStringSet(key(AUTO, profileId), auto + id).apply()
        } else {
            if (id in chosen && id !in auto) return
            prefs.edit()
                .putStringSet(key(CHOSEN, profileId), chosen + id)
                .putStringSet(key(AUTO, profileId), auto - id)
                .apply()
        }
    }

    private fun key(kind: String, profileId: Int) = "$kind$profileId"

    private fun read(kind: String, profileId: Int? = activeProfileId()): Set<String> {
        profileId ?: return emptySet()
        return prefs.getStringSet(key(kind, profileId), null)?.toSet().orEmpty()
    }

    private fun rootId(id: String) = id.substringBefore(':')

    private companion object {
        // "p<id>" is the auto set's original key, so marks saved before this change still apply.
        const val AUTO = "p"
        const val CHOSEN = "c"
    }
}
