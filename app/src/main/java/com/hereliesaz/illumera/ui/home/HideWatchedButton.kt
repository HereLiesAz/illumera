package com.hereliesaz.illumera.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

/**
 * Remembers which row's Hide Watched button the viewer just pressed. Pressing it can swap the
 * row between its real and its placeholder form, which disposes the focused button; the new
 * button for the same row reclaims focus from here. Main thread only.
 */
internal object HideWatchedFocus {
    internal const val VALID_MS = 2_000L
    private var pendingRowId: String? = null
    private var pressedAt = 0L

    fun press(rowId: String, now: Long = android.os.SystemClock.uptimeMillis()) {
        pendingRowId = rowId
        pressedAt = now
    }

    /**
     * True once for the row that was pressed, within [VALID_MS] of the press. A different row's
     * button composing in the meantime (another row, the grid header's eye) neither claims nor
     * clears the pending press; an expired press is dropped by whoever asks next.
     */
    fun consume(rowId: String, now: Long = android.os.SystemClock.uptimeMillis()): Boolean {
        val pending = pendingRowId ?: return false
        if (now - pressedAt > VALID_MS) {
            pendingRowId = null
            return false
        }
        if (pending != rowId) return false
        pendingRowId = null
        return true
    }

    /** Test hook: forgets any pending press. */
    internal fun reset() { pendingRowId = null; pressedAt = 0L }
}

val LocalRowWatchedFilter = compositionLocalOf<RowWatchedFilter?> { null }

/** The Hide Watched icon for [rowId], or null where no filter is provided. */
@Composable
fun hideWatchedActions(rowId: String): (@Composable () -> Unit)? {
    val filter = LocalRowWatchedFilter.current ?: return null
    val hidden = filter.hides(rowId)
    return {
        val requester = remember { FocusRequester() }
        LaunchedEffect(rowId) {
            if (HideWatchedFocus.consume(rowId)) {
                runCatching { requester.requestFocus() }
            }
        }
        Spacer(Modifier.width(12.dp))
        VoteButton(
            icon = if (hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            description = if (hidden) "Watched titles hidden. Show them" else "Hide watched titles",
            onClick = {
                HideWatchedFocus.press(rowId)
                filter.onSet(rowId, !hidden)
            },
            modifier = Modifier.focusRequester(requester)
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
    val rest = seedVoteActions(row) ?: rowSortActions(row)
    if (hideWatched == null) return rest
    if (rest == null) return hideWatched
    return {
        hideWatched()
        rest()
    }
}
