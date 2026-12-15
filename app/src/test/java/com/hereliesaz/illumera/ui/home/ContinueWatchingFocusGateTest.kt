package com.hereliesaz.illumera.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression: Home focused its first catalog row ("New") because the rows were ready before
 * Continue Watching's data. Focus now waits for that data, but never longer than the cap.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContinueWatchingFocusGateTest {
    @Suppress("DEPRECATION")
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `focus waits until continue watching has reported`() {
        var ready by mutableStateOf(false)
        var open = true
        compose.mainClock.autoAdvance = false
        compose.setContent { open = rememberContinueWatchingFocusGate(ready, "home") }
        compose.mainClock.advanceTimeByFrame()
        assertFalse("rows alone must not take focus", open)

        // Publish the external data change on the UI thread. The first frame can
        // schedule recomposition, with the next frame applying it. Stay well below the cap.
        compose.runOnIdle {
            ready = true
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertTrue("reported data must open the gate before the timeout", open)
        }
    }

    @Test
    fun `focus is not held forever by a source that never reports`() {
        var open = true
        compose.mainClock.autoAdvance = false
        compose.setContent { open = rememberContinueWatchingFocusGate(false, "home") }
        compose.mainClock.advanceTimeByFrame()
        assertFalse(open)

        compose.mainClock.advanceTimeBy(CONTINUE_WATCHING_FOCUS_WAIT_MS + 100)
        assertTrue(open)
    }
}
