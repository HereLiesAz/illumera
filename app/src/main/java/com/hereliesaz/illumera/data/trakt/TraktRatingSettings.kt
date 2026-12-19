package com.hereliesaz.illumera.data.trakt

import android.content.Context
import android.content.SharedPreferences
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
 * Per-profile switch for sending Love / Like / Don't like to Trakt as ratings (10 / 8 / 2).
 * ON by default: those verdicts are meant to live on Trakt whenever it is connected.
 */
@Singleton
class TraktRatingSettings internal constructor(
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

    private val _enabled = MutableStateFlow(true)
    /** The active profile's setting. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    init {
        scope.launch { activeProfileIds.collect { id -> _enabled.value = id?.let(::isEnabled) ?: true } }
    }

    fun isEnabled(profileId: Int): Boolean = prefs.getBoolean("p$profileId", true)

    fun setEnabled(enabled: Boolean) {
        val id = activeProfileIds.value ?: return
        prefs.edit().putBoolean("p$id", enabled).apply()
        _enabled.value = enabled
    }

    companion object {
        const val PREFS = "illumera_trakt_rating_sync"
    }
}
