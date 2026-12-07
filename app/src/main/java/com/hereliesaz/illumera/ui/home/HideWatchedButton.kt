package com.hereliesaz.illumera.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hereliesaz.illumera.domain.CategoryRow

/**
 * Which rows hide the titles the viewer has watched, and how to change that. [overrides] is the
 * viewer's choice by row id; a row with no entry follows [defaultHidden] (see [hideWatchedFor]).
 * Provided by HomeScreen.
 */
class RowWatchedFilter(
    val overrides: Map<String, Boolean>,
    val defaultHidden: Boolean,
    val onSet: (rowId: String, hide: Boolean) -> Unit
) {
    fun hides(rowId: String): Boolean = overrides[rowId] ?: defaultHidden
}

val LocalRowWatchedFilter = compositionLocalOf<RowWatchedFilter?> { null }

/** The Hide Watched icon for [rowId], or null where no filter is provided. */
@Composable
fun hideWatchedActions(rowId: String): (@Composable () -> Unit)? {
    val filter = LocalRowWatchedFilter.current ?: return null
    val hidden = filter.hides(rowId)
    return {
        Spacer(Modifier.width(12.dp))
        VoteButton(
            icon = if (hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            description = if (hidden) "Watched titles hidden. Show them" else "Hide watched titles",
            onClick = { filter.onSet(rowId, !hidden) }
        )
    }
}

/**
 * Every control on [row]'s title line, in order: Hide Watched, then the thumbs on a personal row
 * or the sort chips on a streaming-service row.
 */
@Composable
fun rowTitleActions(row: CategoryRow): (@Composable () -> Unit)? {
    val hideWatched = hideWatchedActions(row.id)
    val rest = seedVoteActions(row.id) ?: rowSortActions(row)
    if (hideWatched == null) return rest
    if (rest == null) return hideWatched
    return {
        hideWatched()
        rest()
    }
}
