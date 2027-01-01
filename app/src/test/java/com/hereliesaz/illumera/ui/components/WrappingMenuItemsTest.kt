package com.hereliesaz.illumera.ui.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WrappingMenuItemsTest {
    @Test
    fun `waits half a second, then walks to the other end`() = runTest {
        var position = 3
        focusOppositeEnd { (position > 0).also { if (it) position-- } }
        assertEquals(0, position)
        assertEquals(500L, currentTime)
    }
}
