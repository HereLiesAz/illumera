package com.hereliesaz.illumera.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What a card's "Remove" menu item does, which depends on the row the card sits in.
 *
 * Provided with [LocalCardRemoveContext] around a row or grid, so no card carries its own state.
 */
sealed interface RemoveContext {
    /** Continue Watching: drop the title from the row only. Watched marks are never undone. */
    data object ContinueWatching : RemoveContext

    /** Watchlist / library: forget the title (watchlist, progress, remembered sources, Trakt). */
    data object Library : RemoveContext

    /** Any other title row, search result or suggestion: hide the title from this profile's rows. */
    data object HideTitle : RemoveContext

    /** A screen with its own removal; [label] names the item and [action] performs it. */
    data class Custom(val label: String, val action: (MediaActionTarget) -> Unit) : RemoveContext
}

/**
 * The removal a card's long-press menu offers; null shows no "Remove" item.
 * Defaults to [RemoveContext.HideTitle] so every title card has a Remove option.
 */
val LocalCardRemoveContext = staticCompositionLocalOf<RemoveContext?> { RemoveContext.HideTitle }

/** The menu label for [context]. */
internal fun removeLabel(context: RemoveContext): String = when (context) {
    is RemoveContext.Custom -> context.label
    else -> "Remove"
}

/** Whether [context] needs a confirmation before it runs (it forgets progress and library state). */
internal fun removeNeedsConfirmation(context: RemoveContext): Boolean = context is RemoveContext.Library

internal fun removeConfirmationText(title: String): String =
    "Remove \"$title\" from your library? Its watchlist entry, progress and remembered sources " +
        "are deleted here and on Trakt."

/** The menu target for a TMDB-sourced card (More like this, studio rails, Details recommendations). */
internal fun com.hereliesaz.illumera.data.tmdb.TmdbMetaPreview.toActionTarget(): MediaActionTarget =
    MediaActionTarget(
        id = "tmdb:$tmdbId",
        type = if (type == "series" || type == "tv") "series" else "movie",
        title = name,
        poster = poster
    )
