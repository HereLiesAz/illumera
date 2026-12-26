package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Test

class TraktSyncWorkerTest {

    /** The calendar refresh locks the profile runtime itself; the worker must not already hold it. */
    @Test
    fun `background sync does not deadlock the profile runtime`() = runTest {
        val runtime = Mutex()
        val profiles = mockk<ProfileConfigurationManager>()
        coEvery { profiles.withActiveProfileRuntime<Any?>(1, any()) } coAnswers {
            val block = secondArg<suspend () -> Any?>()
            runtime.withLock { block() }
        }
        val calendar = mockk<TraktCalendarSync>()
        coEvery { calendar.refresh(any(), any()) } coAnswers {
            profiles.withActiveProfileRuntime<Any?>(1) { 0 } as Int
        }

        withTimeout(1_000L) {
            runTraktBackgroundSync(profiles, 1, mockk(relaxed = true), mockk(relaxed = true), calendar)
        }

        coVerify { calendar.refresh(any(), any()) }
        assertFalse(runtime.isLocked)
    }
}
