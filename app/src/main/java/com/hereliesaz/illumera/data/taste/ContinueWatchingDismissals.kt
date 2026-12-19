package com.hereliesaz.illumera.data.taste

import android.content.Context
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
 * Per-profile titles removed from Continue Watching, with when. A title returns to the row only
 * when it was watched (or its next-up entry changed) after the dismissal, so removing a card never
 * touches watched marks and a Trakt import of old progress cannot bring it back.
 */
@Singleton
class ContinueWatchingDismissals @Inject constructor(
    @ApplicationContext context: Context,
    private val profileConfigurationManager: ProfileConfigurationManager
) {
    private val prefs = context.getSharedPreferences("illumera_cw_dismissals", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _dismissed = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Active profile's dismissals: title id -> dismissedAt (ms). */
    val dismissed: StateFlow<Map<String, Long>> = _dismissed.asStateFlow()

    init {
        scope.launch {
            profileConfigurationManager.activeProfileId.collect { profileId ->
                _dismissed.value = profileId?.let(::read).orEmpty()
            }
        }
    }

    fun dismiss(ids: Collection<String>, at: Long = System.currentTimeMillis()) {
        val profileId = profileConfigurationManager.activeProfileId.value ?: return
        val updated = _dismissed.value.toMutableMap()
        ids.filter { it.isNotBlank() }.flatMap(::titleAliases).forEach { updated[it] = at }
        _dismissed.value = updated
        prefs.edit().putStringSet(key(profileId), updated.map { "${it.value}|${it.key}" }.toSet()).apply()
    }

    private fun read(profileId: Int): Map<String, Long> =
        prefs.getStringSet(key(profileId), null).orEmpty().mapNotNull { entry ->
            val at = entry.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
            entry.substringAfter('|', "").takeIf { it.isNotEmpty() }?.let { it to at }
        }.toMap()

    private fun key(profileId: Int) = "p$profileId"
}

/** When [id] was dismissed, under any of its spellings (IMDb, "tmdb:N", episode-suffixed); null if never. */
fun Map<String, Long>.dismissedAt(id: String): Long? =
    if (isEmpty()) null else titleAliases(id).mapNotNull { this[it] }.maxOrNull()
