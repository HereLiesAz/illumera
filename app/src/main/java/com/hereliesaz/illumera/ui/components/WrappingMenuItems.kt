package com.hereliesaz.illumera.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val WRAP_PAUSE_MS = 500L
private const val MAX_MENU_ITEMS = 100

/** Pauses at the end of a menu, then walks [step] until the opposite end stops it. */
internal suspend fun focusOppositeEnd(step: () -> Boolean) {
    delay(WRAP_PAUSE_MS)
    var moved = 0
    while (moved < MAX_MENU_ITEMS && step()) moved++
}

/**
 * Items of a long-press menu that wrap: Up on the first or Down on the last waits half a
 * second, then continues from the other end. Goes inside the menu, whose window owns the focus.
 */
@Composable
fun WrappingMenuItems(content: @Composable ColumnScope.() -> Unit) {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val wrapping = remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.onPreviewKeyEvent { event ->
            val (direction, opposite) = when (event.key) {
                Key.DirectionUp -> FocusDirection.Up to FocusDirection.Down
                Key.DirectionDown -> FocusDirection.Down to FocusDirection.Up
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown && !wrapping.value && !focus.moveFocus(direction)) {
                wrapping.value = true
                scope.launch {
                    try {
                        focusOppositeEnd { focus.moveFocus(opposite) }
                    } finally {
                        wrapping.value = false
                    }
                }
            }
            true
        },
        content = content
    )
}
