package com.hereliesaz.illumera.data.debrid

import com.hereliesaz.illumera.data.model.debrid.DebridAccountInfo
import com.hereliesaz.illumera.data.model.debrid.DebridConnection
import com.hereliesaz.illumera.data.model.debrid.DebridProvider
import com.hereliesaz.illumera.data.model.debrid.DebridResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridAccountStatusTest {
    private val now = 1_800_000_000_000L

    private fun status(until: String?) =
        accountStatus(DebridResult.Success(DebridAccountInfo("u", until)), now)

    @Test
    fun readsIsoAndEpochExpiry() {
        assertTrue(status("2030-01-01T00:00:00.000Z") is DebridAccountStatus.Active)
        assertTrue(status("1900000000") is DebridAccountStatus.Active)
        assertEquals(DebridAccountStatus.Expired, status("2020-01-01T00:00:00Z"))
        assertEquals(DebridAccountStatus.Expired, status("0"))
    }

    @Test
    fun onlyDefiniteBadNewsStopsAService() {
        assertEquals(DebridAccountStatus.Unknown, status(null))
        assertEquals(DebridAccountStatus.Unknown, accountStatus(DebridResult.Failure("offline"), now))
        assertEquals(DebridAccountStatus.Unknown, accountStatus(DebridResult.Failure("busy", 503), now))
        assertEquals(DebridAccountStatus.Rejected, accountStatus(DebridResult.Failure("bad key", 401), now))
    }

    @Test
    fun switchedOffOrDeadConnectionsAreNotUsed() {
        val connection = DebridConnection(DebridProvider.REAL_DEBRID, "u")
        assertTrue(connection.inUse)
        assertFalse(connection.copy(enabled = false).inUse)
        assertFalse(connection.copy(status = DebridAccountStatus.Expired).inUse)
    }
}
