package com.hereliesaz.illumera.ui.components

/**
 * Width in dp of a focused icon button that has bubbled out to show [label]: the [collapsedDp]
 * button, a gap, and about 8dp per capital. Shared by the details screen and the player.
 */
internal fun bubbleWidthDp(collapsedDp: Int, label: String): Int =
    (collapsedDp + 8 + label.uppercase().length * 8).coerceIn(110, 220)
