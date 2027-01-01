package com.hereliesaz.illumera.data.debrid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridFailureTest {
    @Test
    fun `only a rejected key ends the wait`() {
        assertTrue(isFatalPollFailure(401))
        assertTrue(isFatalPollFailure(403))
        listOf(null, 429, 500, 502, 503).forEach { assertFalse("$it", isFatalPollFailure(it)) }
    }

    @Test
    fun `a refusal names the service on one short line`() {
        assertEquals(
            "Real-Debrid: HTTP 451: { \"error\": \"infringing_file\" }",
            debridRefusal("Real-Debrid", "HTTP 451: {\n  \"error\": \"infringing_file\"\n}")
        )
        assertEquals(123, debridRefusal("X", "a".repeat(500)).length)
    }

    @Test
    fun `slow is not dead`() {
        assertTrue(isDeadStatus("magnet_error"))
        listOf(null, "downloading", "queued", "magnet_conversion").forEach { assertFalse("$it", isDeadStatus(it)) }
    }

    @Test
    fun `ready torrents are tried first, otherwise in order`() {
        val streams = listOf("a", "B", "c").map { com.hereliesaz.illumera.data.model.stremio.Stream(infoHash = it) }
        assertEquals(listOf("B", "a", "c"), streams.readyFirst(setOf("b")).map { it.infoHash })
        assertEquals(streams, streams.readyFirst(emptySet()))
    }

    @Test
    fun `downloads are listed first`() {
        val streams = listOf("a", "b", "c").map { com.hereliesaz.illumera.data.model.stremio.Stream(infoHash = it) }
        val statuses = mapOf(
            "a" to com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus(com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY),
            "c" to com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus(com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.DOWNLOADING, 40)
        )
        assertEquals(listOf("c", "a", "b"), streams.downloadingFirst(statuses).map { it.infoHash })
    }
}
