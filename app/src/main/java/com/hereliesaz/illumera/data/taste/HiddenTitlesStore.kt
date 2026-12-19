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

    /** Hides every id the title is known by, plus each id's canonical forms (see [titleAliases]). */
    fun hide(ids: Collection<String>) {
        val profileId = profileConfigurationManager.activeProfileId.value ?: return
        val updated = _ids.value + ids.filter { it.isNotBlank() }.flatMap(::titleAliases)
        _ids.value = updated
        prefs.edit().putStringSet(key(profileId), updated).apply()
    }

    private fun read(profileId: Int): Set<String> =
        prefs.getStringSet(key(profileId), null)?.toSet().orEmpty()

    private fun key(profileId: Int) = "p$profileId"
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
