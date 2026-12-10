package com.hereliesaz.illumera.data.debrid

import com.hereliesaz.illumera.data.model.debrid.DebridItem
import com.hereliesaz.illumera.data.model.debrid.DebridProvider
import com.hereliesaz.illumera.data.model.debrid.DebridResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DebridProgressPollerTest {
    @Test
    fun concurrentReadsShareSamplesAndTorBoxRefreshesIndependently() = runTest {
        var clock = 0L
        val poller = DebridProgressPoller { clock }
        val rd = DebridProvider.REAL_DEBRID
        val tor = DebridProvider.TORBOX
        val keys = listOf(rd to "rd", tor to "tor")
        val calls = mutableMapOf<DebridProvider, Int>()
        suspend fun read() = poller.read(1, keys) { provider, _ ->
            calls[provider] = (calls[provider] ?: 0) + 1
            DebridResult.Success(listOf(DebridItem("t", "Film", provider, progress = calls[provider])))
        }
        listOf(async { read() }, async { read() }).awaitAll()
        assertEquals(mapOf(rd to 1, tor to 1), calls)
        clock = 2_000
        read()
        assertEquals(mapOf(rd to 2, tor to 1), calls)
        clock = 3_000
        read()
        assertEquals(mapOf(rd to 2, tor to 2), calls)
    }

    @Test
    fun retryAfterDoesNotBlockHealthyServiceAndCredentialsInvalidateCache() = runTest {
        var clock = 0L
        val poller = DebridProgressPoller { clock }
        val rd = DebridProvider.REAL_DEBRID
        val tor = DebridProvider.TORBOX
        var throttledCalls = 0
        var healthyCalls = 0
        suspend fun read(profile: Int = 1, key: String = "rd") = poller.read(profile, listOf(rd to key, tor to "tor")) { provider, _ ->
            if (provider == rd) {
                throttledCalls++
                DebridResult.Failure("HTTP 429", httpStatus = 429, retryAfterMs = 12_000)
            } else {
                healthyCalls++
                DebridResult.Success(listOf(DebridItem("t", "Film", tor, progress = 50)))
            }
        }
        read()
        clock = 6_000
        val partial = read() as DebridResult.Success
        assertEquals(50, partial.value.single().progress)
        assertEquals(1, throttledCalls)
        assertEquals(2, healthyCalls)
        clock = 12_000
        read()
        assertEquals(2, throttledCalls)
        read(profile = 2)
        assertEquals(3, throttledCalls)
        read(profile = 2, key = "replacement")
        assertEquals(4, throttledCalls)
    }

    @Test
    fun retryAfterParsesSecondsAndDates() {
        assertEquals(7_000L, retryAfterMillis("7", 0L))
        assertEquals(10_000L, retryAfterMillis("Thu, 1 Jan 1970 00:00:10 GMT", 0L))
        assertNull(retryAfterMillis("not a date", 0L))
    }
}
