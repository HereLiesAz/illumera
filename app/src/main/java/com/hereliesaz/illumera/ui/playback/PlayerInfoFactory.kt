package com.hereliesaz.illumera.ui.playback

import com.hereliesaz.illumera.ui.details.DetailsViewModel
import com.hereliesaz.illumera.ui.player.base.PlayerInfo
import java.util.Locale

/**
 * What the player's info panel shows for the title a Details page is on: the addon's metadata,
 * with TMDB's richer values (full release date, localized overview, credits) preferred when the
 * page has them. Null while the page has no metadata to show.
 */
internal fun playerInfoFor(state: DetailsViewModel.DetailsState, title: String): PlayerInfo? {
    val meta = state.meta
    val tmdb = state.tmdbEnrichment
    if (meta == null && tmdb == null) return null
    // TMDB's releaseInfo is the full date; the addon's is usually just a year or a range.
    val fullDate = tmdb?.releaseInfo?.takeIf { it.length >= 10 }
    val runtime = meta?.runtime?.takeIf { it.isNotBlank() }
        ?: tmdb?.runtimeMinutes?.takeIf { it > 0 }?.let { "$it min" }
    val rating = meta?.imdbRating?.takeIf { it.isNotBlank() }
        ?: tmdb?.rating?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
    return PlayerInfo(
        title = title.ifBlank { meta?.name ?: tmdb?.localizedTitle.orEmpty() },
        releaseDate = fullDate,
        year = meta?.releaseInfo?.takeIf { it.isNotBlank() } ?: tmdb?.releaseInfo?.take(4),
        overview = tmdb?.description?.takeIf { it.isNotBlank() } ?: meta?.description,
        genres = meta?.genres?.takeIf { it.isNotEmpty() } ?: tmdb?.genres.orEmpty(),
        runtime = runtime,
        imdbRating = rating,
        ageRating = tmdb?.ageRating?.takeIf { it.isNotBlank() },
        cast = tmdb?.castMembers.orEmpty().take(8).map { it.name },
        directors = tmdb?.directorMembers.orEmpty().take(3).map { it.name }
    )
}
