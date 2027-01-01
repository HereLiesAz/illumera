package com.hereliesaz.illumera.data.debrid

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** "Downloader mode": the sources list can start downloads without playing them. Off by default. */
@Singleton
class DownloaderModePreference internal constructor(private val prefs: SharedPreferences) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context.getSharedPreferences("illumera_downloader", Context.MODE_PRIVATE)
    )

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    private val _keep = MutableStateFlow(prefs.getBoolean(KEY_KEEP, true))
    val keepAfterWatching: StateFlow<Boolean> = _keep.asStateFlow()

    fun setKeepAfterWatching(value: Boolean) {
        _keep.value = value
        prefs.edit().putBoolean(KEY_KEEP, value).apply()
    }

    private val _pauseOthers = MutableStateFlow(prefs.getBoolean(KEY_PAUSE_OTHERS, true))
    val pauseOthers: StateFlow<Boolean> = _pauseOthers.asStateFlow()

    fun setPauseOthers(value: Boolean) {
        _pauseOthers.value = value
        prefs.edit().putBoolean(KEY_PAUSE_OTHERS, value).apply()
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_KEEP = "keep_after_watching"
        const val KEY_PAUSE_OTHERS = "pause_others"
    }
}
