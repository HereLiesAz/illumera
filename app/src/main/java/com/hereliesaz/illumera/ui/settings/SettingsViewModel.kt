package com.hereliesaz.illumera.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hereliesaz.illumera.data.profile.ProfileMutationCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val profileMutationCoordinator: ProfileMutationCoordinator,
    private val personalRowPrefs: com.hereliesaz.illumera.data.recommend.PersonalRowPrefs,
    private val torrentVpnGuard: com.hereliesaz.illumera.data.torrent.TorrentVpnGuard,
    private val playerInfoPreference: com.hereliesaz.illumera.data.player.PlayerInfoPreference,
    private val streamSortingService: com.hereliesaz.illumera.data.stream.StreamSortingService,
    private val downloaderModePreference: com.hereliesaz.illumera.data.debrid.DownloaderModePreference
) : ViewModel() {

    val downloaderModeEnabled = downloaderModePreference.enabled
    val keepDownloads = downloaderModePreference.keepAfterWatching
    fun setKeepDownloads(value: Boolean) = downloaderModePreference.setKeepAfterWatching(value)
    val pauseOtherDownloads = downloaderModePreference.pauseOthers
    fun setPauseOtherDownloads(value: Boolean) = downloaderModePreference.setPauseOthers(value)
    fun setDownloaderModeEnabled(value: Boolean) = downloaderModePreference.setEnabled(value)

    private val _sourceHistoryReset = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** True once the learned source history has been cleared on this visit. */
    val sourceHistoryReset: kotlinx.coroutines.flow.StateFlow<Boolean> = _sourceHistoryReset
    fun resetSourceHistory() {
        streamSortingService.resetStartupHistory()
        _sourceHistoryReset.value = true
    }

    /** The player's info panel toggle (also on the player's last button): one setting for every video. */
    val playerInfoEnabled = playerInfoPreference.enabled
    fun setPlayerInfoEnabled(value: Boolean) = playerInfoPreference.setEnabled(value)

    /** "Require VPN for torrents": off by default, persists until the viewer turns it off. */
    val torrentVpnRequired = torrentVpnGuard.required
    fun setTorrentVpnRequired(value: Boolean) = torrentVpnGuard.setRequired(value)

    /** "Prefer debrid while on a VPN": off by default; only matters while a VPN is active. */
    val torrentPreferDebrid = torrentVpnGuard.preferDebrid
    fun setTorrentPreferDebrid(value: Boolean) = torrentVpnGuard.setPreferDebrid(value)

    /** "Test VPN" result line; null until run, "Testing…" while running. */
    private val _vpnTestResult = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val vpnTestResult: kotlinx.coroutines.flow.StateFlow<String?> = _vpnTestResult
    fun testVpn() {
        if (_vpnTestResult.value == VPN_TESTING) return
        _vpnTestResult.value = VPN_TESTING
        viewModelScope.launch { _vpnTestResult.value = torrentVpnGuard.test() }
    }

    /** How many "More like" / "Because you watched" rows Home shows (active profile). */
    val personalRowSettings = personalRowPrefs.settings
    fun setMoreLikeCount(count: Int) = personalRowPrefs.setMoreLikeCount(count)
    fun setBecauseCount(count: Int) = personalRowPrefs.setBecauseCount(count)

    private fun updateProfile(
        profileId: Int,
        transform: (com.hereliesaz.illumera.data.model.ProfileEntity) -> com.hereliesaz.illumera.data.model.ProfileEntity
    ) {
        viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            profileMutationCoordinator.update(profileId, transform)
        }
    }

    fun updateNavPosition(profileId: Int, position: String) {
        updateProfile(profileId) { it.copy(navPosition = position) }
    }

    fun updateRoundCorners(profileId: Int, roundCorners: Boolean) {
        updateProfile(profileId) { it.copy(roundCorners = roundCorners) }
    }

    fun updateHubRoundCorners(profileId: Int, hubRoundCorners: Boolean) {
        updateProfile(profileId) { it.copy(hubRoundCorners = hubRoundCorners) }
    }

    fun updateSplashEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(splashEnabled = enabled) }
    }

    fun updateContinueWatchingShape(profileId: Int, shape: String) {
        updateProfile(profileId) { it.copy(continueWatchingShape = shape) }
    }

    fun updateTunnelingEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(tunnelingEnabled = enabled) }
    }

    fun updateMapDV7ToHevc(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(mapDV7ToHevc = enabled) }
    }

    fun updateDecoderPriority(profileId: Int, priority: Int) {
        updateProfile(profileId) { it.copy(decoderPriority = priority) }
    }

    fun updateFrameRateMatching(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(frameRateMatching = enabled) }
    }

    fun updatePlayerPreference(profileId: Int, preference: String) {
        updateProfile(profileId) { it.copy(playerPreference = preference) }
    }

    fun updateAutoplayNextEpisode(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(autoplayNextEpisode = enabled) }
    }

    fun updateAutoSelectSource(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(autoSelectSource = enabled) }
    }

    fun updateRememberSourceSelection(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(rememberSourceSelection = enabled) }
    }

    fun updateSkipIntro(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(skipIntro = enabled) }
    }

    fun updateAutoplayThresholdMode(profileId: Int, mode: String) {
        updateProfile(profileId) { it.copy(autoplayThresholdMode = mode) }
    }

    fun updateAutoplayThresholdPercent(profileId: Int, percent: Int) {
        updateProfile(profileId) { it.copy(autoplayThresholdPercent = percent) }
    }

    fun updateAutoplayThresholdSeconds(profileId: Int, seconds: Int) {
        updateProfile(profileId) { it.copy(autoplayThresholdSeconds = seconds) }
    }

    fun updateWatchedThreshold(profileId: Int, percent: Int) {
        updateProfile(profileId) { it.copy(watchedThreshold = percent.coerceIn(50, 99)) }
    }

    fun updatePreferredAudioLanguage(profileId: Int, language: String) {
        updateProfile(profileId) { it.copy(preferredAudioLanguage = language) }
    }

    fun updatePreferredAudioLanguageSecondary(profileId: Int, language: String) {
        updateProfile(profileId) { it.copy(preferredAudioLanguageSecondary = language) }
    }

    fun updatePreferredSubtitleLanguage(profileId: Int, language: String) {
        updateProfile(profileId) { it.copy(preferredSubtitleLanguage = language) }
    }

    fun updatePreferredSubtitleLanguageSecondary(profileId: Int, language: String) {
        updateProfile(profileId) { it.copy(preferredSubtitleLanguageSecondary = language) }
    }

    fun updateSubtitleSize(profileId: Int, size: Int) {
        updateProfile(profileId) { it.copy(subtitleSize = size) }
    }

    fun updateSubtitleOffset(profileId: Int, offset: Int) {
        updateProfile(profileId) { it.copy(subtitleOffset = offset) }
    }

    fun updateSubtitleTextColor(profileId: Int, color: Long) {
        updateProfile(profileId) { it.copy(subtitleTextColor = color) }
    }

    fun updateSubtitleBackgroundColor(profileId: Int, color: Long) {
        updateProfile(profileId) { it.copy(subtitleBackgroundColor = color) }
    }

    fun updateAssRendererEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(assRendererEnabled = enabled) }
    }

    fun updateSourceSortingEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(sourceSortingEnabled = enabled) }
    }

    fun updateSourceEnabledQualities(profileId: Int, qualities: String) {
        updateProfile(profileId) { it.copy(sourceEnabledQualities = qualities) }
    }

    fun updateSourceExcludePhrases(profileId: Int, phrases: String) {
        updateProfile(profileId) { it.copy(sourceExcludePhrases = phrases) }
    }

    fun updateSourceSortPrimary(profileId: Int, sort: String) {
        updateProfile(profileId) { it.copy(sourceSortPrimary = sort) }
    }

    fun updateSourceSortSecondary(profileId: Int, sort: String) {
        updateProfile(profileId) { it.copy(sourceSortSecondary = sort) }
    }

    fun updateSourceMaxSizeGb(profileId: Int, sizeGb: Int) {
        updateProfile(profileId) { it.copy(sourceMaxSizeGb = sizeGb) }
    }

    fun updateSourceExcludedFormats(profileId: Int, formats: String) {
        updateProfile(profileId) { it.copy(sourceExcludedFormats = formats) }
    }

    /**
     * Toggles one quality key against the profile's CURRENT value inside the mutation
     * coordinator, so rapid taps don't each overwrite the other with a stale snapshot.
     */
    fun toggleSourceEnabledQuality(profileId: Int, key: String) {
        updateProfile(profileId) { it.copy(sourceEnabledQualities = toggleCsvKey(it.sourceEnabledQualities, key)) }
    }

    /** Like [toggleSourceEnabledQuality], for the excluded-format keys. */
    fun toggleSourceExcludedFormat(profileId: Int, key: String) {
        updateProfile(profileId) { it.copy(sourceExcludedFormats = toggleCsvKey(it.sourceExcludedFormats, key)) }
    }

    fun updateSourceEpisodeTargetSizeMb(profileId: Int, sizeMb: Int) {
        updateProfile(profileId) { it.copy(sourceEpisodeTargetSizeMb = sizeMb) }
    }

    fun updateSourceMovieTargetSizeMb(profileId: Int, sizeMb: Int) {
        updateProfile(profileId) { it.copy(sourceMovieTargetSizeMb = sizeMb) }
    }

    fun updateSourceMinimumSeeds(profileId: Int, seeds: Int) {
        updateProfile(profileId) { it.copy(sourceMinimumSeeds = seeds) }
    }

    fun updateSourceSkipSeedless(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(sourceSkipSeedless = enabled) }
    }

    fun updateSourceAudioLanguageRequirement(profileId: Int, mode: String) {
        updateProfile(profileId) { it.copy(sourceAudioLanguageRequirement = mode) }
    }

    fun updateSourceSubtitleLanguageRequirement(profileId: Int, mode: String) {
        updateProfile(profileId) { it.copy(sourceSubtitleLanguageRequirement = mode) }
    }

    fun updateSourceAutoFallback(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(sourceAutoFallback = enabled) }
    }

    fun updateSourceDebridMaxWaitSeconds(profileId: Int, seconds: Int) {
        updateProfile(profileId) { it.copy(sourceDebridMaxWaitSeconds = seconds) }
    }

    fun updateMenuMoviesEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(menuMoviesEnabled = enabled) }
    }

    fun updateMenuSeriesEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(menuSeriesEnabled = enabled) }
    }

    fun updateMenuWatchlistEnabled(profileId: Int, enabled: Boolean) {
        updateProfile(profileId) { it.copy(menuWatchlistEnabled = enabled) }
    }

    private companion object {
        const val VPN_TESTING = "Testing…"
    }
}

/** Adds or removes [key] in a comma-separated key set, preserving the order of the rest. */
internal fun toggleCsvKey(csv: String, key: String): String {
    val keys = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return (if (key in keys) keys - key else keys + key).joinToString(",")
}
