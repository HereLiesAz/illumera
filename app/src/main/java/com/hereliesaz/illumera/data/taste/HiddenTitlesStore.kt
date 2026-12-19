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
 * Per-profile titles the viewer removed from browse rows, search and suggestions with the card
 * menu's "Remove". Filtered wherever "Don't like" is (see [withoutHidden]). Local only.
 */
@Singleton
class HiddenTitlesStore @Inject constructor(
    @ApplicationContext context: Context,
    private val profileConfigurationManager: ProfileConfigurationManager
) {
    private val prefs = context.getSharedPreferences("illumera_hidden_titles", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    /** Active profile's hidden title ids. */
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    init {
        scope.launch {
            profileConfigurationManager.activeProfileId.collect { profileId ->
                _ids.value = profileId?.let(::read).orEmpty()
            }
        }
    }

    /** Hides every id the title is known by. */
    fun hide(ids: Collection<String>) {
        val profileId = profileConfigurationManager.activeProfileId.value ?: return
        val updated = _ids.value + ids.filter { it.isNotBlank() }
        _ids.value = updated
        prefs.edit().putStringSet(key(profileId), updated).apply()
    }

    private fun read(profileId: Int): Set<String> =
        prefs.getStringSet(key(profileId), null)?.toSet().orEmpty()

    private fun key(profileId: Int) = "p$profileId"
}

/** Items whose id is not in [hidden]. */
fun <T> List<T>.withoutHidden(hidden: Set<String>, idOf: (T) -> String): List<T> =
    if (hidden.isEmpty()) this else filterNot { idOf(it) in hidden }
