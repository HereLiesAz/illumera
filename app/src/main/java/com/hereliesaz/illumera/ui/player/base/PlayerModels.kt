package com.hereliesaz.illumera.ui.player.base

import androidx.compose.runtime.Immutable
import com.hereliesaz.illumera.data.model.stremio.Stream

/** Track id for "subtitles off", shared by the backend and the player UI. */
internal const val SUBTITLE_OFF_TRACK_ID = "#none"

@Immutable
data class PlayerSourceOption(
    val id: String,
    val url: String,
    val label: String,
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val fileIdx: Int = -1,
    val fileName: String = "",
    val addonTransportUrl: String? = null,
    val addonDisplayName: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    // Preserve the exact addon payload. Player/UI projections must not become a lossy
    // replacement for protocol fields such as infoHash, sources, subtitles or behaviorHints.
    val addonStream: Stream? = null,
    // Position in the shown source list (the viewer's "Sort By"), apart from fallback order.
    val displayRank: Int = 0
)

@Immutable
data class PlayerSubtitleSource(
    val id: String,
    val url: String,
    val label: String,
    val language: String? = null
)

data class PlayerTrackOption(
    val id: String,
    val label: String,
    val language: String? = null,
    val selected: Boolean = false,
    val supported: Boolean = true,
    val isExternal: Boolean = false,
    val roleFlags: Int = 0,
    val selectionFlags: Int = 0,
    val subtitleFormat: String? = null,
    val audioFormat: String? = null
)

data class PlayerLoadRequest(
    val mediaUrl: String,
    val title: String,
    val startPositionMs: Long = 0L,
    val autoPlay: Boolean = true,
    val sources: List<PlayerSourceOption> = emptyList(),
    val subtitles: List<PlayerSubtitleSource> = emptyList(),
    val preferredAudioTrackId: String? = null,
    val preferredSubtitleTrackId: String? = null,
    val separateAudioUrl: String? = null,
    val sourceAutoFallbackEnabled: Boolean = true
)

@Immutable
data class PlaybackSettings(
    val tunnelingEnabled: Boolean = false,
    val mapDV7ToHevc: Boolean = false,
    val decoderPriority: Int = 1,
    val frameRateMatching: Boolean = false,
    val autoplayNextEpisode: Boolean = false,
    val autoSelectSource: Boolean = false,
    val autoplayThresholdMode: String = "percentage",
    val autoplayThresholdPercent: Int = 95,
    val autoplayThresholdSeconds: Int = 30,
    val preferredAudioLanguage: String = "",
    val preferredAudioLanguageSecondary: String = "",
    val preferredSubtitleLanguage: String = "",
    val preferredSubtitleLanguageSecondary: String = "",
    /** Profile Force modes ("off", "primary", "primary_or_secondary"). */
    val sourceAudioLanguageRequirement: String = "off",
    val sourceSubtitleLanguageRequirement: String = "off",
    val subtitleSize: Int = 100,
    val subtitleOffset: Int = 0,
    val subtitleTextColor: Int = 0xFFFFFFFF.toInt(),
    val subtitleBackgroundColor: Int = 0x00000000,
    val assRendererEnabled: Boolean = false
)

@Immutable
data class NextEpisodeInfo(
    val title: String,
    val thumbnail: String?,
    val seasonNumber: Int,
    val episodeNumber: Int
)

/**
 * What the player's info panel says about the playing movie or show (the episode's own details
 * come from the episode list). [releaseDate] is the full date when known, [year] the fallback.
 */
@Immutable
data class PlayerInfo(
    val title: String,
    val releaseDate: String? = null,
    val year: String? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
    val imdbRating: String? = null,
    val ageRating: String? = null,
    val cast: List<String> = emptyList(),
    val directors: List<String> = emptyList()
)

@Immutable
data class SkipSegmentInfo(
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroStartMs: Long? = null,
    val outroEndMs: Long? = null
)

data class PlayerUiState(
    val isReady: Boolean = false,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val hasRenderedFirstFrame: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val currentSourceId: String? = null,
    val selectedAudioTrackId: String? = null,
    val selectedSubtitleTrackId: String? = null,
    /** User's subtitle pick to remember when the shown one is an automatic "None". */
    val subtitleChoiceToRemember: String? = null,
    val resizeMode: Int = 0,
    /** Frame-packed 3D being shown as one eye ("Play in 2D"); OFF shows the frame as-is. */
    val stereoLayout: StereoLayout = StereoLayout.OFF,
    val subtitleVerticalOffsetPercent: Int = 0,
    val subtitleSizePercent: Int = 100,
    val subtitleDelayMs: Long = 0L,
    val subtitleTextColor: Int = 0xFFFFFFFF.toInt(),
    val subtitleBackgroundColor: Int = 0x00000000,
    val isEnded: Boolean = false,
    val errorMessage: String? = null
)

/**
 * The state a new load starts from. The previous media's playhead must not survive: at its end it
 * reads as "near completion", starts the autoplay countdown and skips the episode being loaded.
 */
internal fun PlayerUiState.resetForNewLoad(): PlayerUiState = copy(
    // Not ready until the new media is: a stale READY with the previous source's duration
    // would be judged as this source's.
    isReady = false,
    isBuffering = true,
    hasRenderedFirstFrame = false,
    isEnded = false,
    positionMs = 0L,
    durationMs = 0L,
    isPlaying = false,
    errorMessage = null
)
