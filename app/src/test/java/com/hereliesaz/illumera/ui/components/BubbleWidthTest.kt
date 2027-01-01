package com.hereliesaz.illumera.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class BubbleWidthTest {
    @Test fun `grows with the label between its bounds`() {
        assertEquals(110, bubbleWidthDp(44, "Exit"))
        assertEquals(148, bubbleWidthDp(44, "Aspect ratio"))
        assertEquals(220, bubbleWidthDp(42, "Add next episode to queue"))
    }
}
