package com.hereliesaz.illumera.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppErrorsTest {
    @Test
    fun urlsKeepOnlySchemeAndHost() {
        assertEquals(
            "Stream error: https://real-debrid.com/<redacted> failed",
            redact("Stream error: https://real-debrid.com/d/ABCDEF123TOKEN/movie.mkv?x=1 failed")
        )
        assertEquals(
            "http://host.example/<redacted>",
            redact("http://user:secret@host.example/path")
        )
    }

    @Test
    fun magnetLinksAreDropped() {
        assertEquals("open magnet:<redacted>", redact("open magnet:?xt=urn:btih:abc&dn=Movie"))
    }

    @Test
    fun causeChainMessagesAreRedactedAndStacksKept() {
        val inner = IllegalStateException("GET https://api.example/v1/key123/stream")
        val outer = RuntimeException("wrapped", inner)
        val copy = redacted(outer)
        assertEquals("java.lang.RuntimeException: wrapped", copy.toString())
        assertEquals("java.lang.IllegalStateException: GET https://api.example/<redacted>", copy.cause.toString())
        assertFalse(copy.cause.toString().contains("key123"))
        assertEquals(inner.stackTrace.toList(), copy.cause!!.stackTrace.toList())
    }

    @Test
    fun networkOutagesAreNotFiled() {
        assertTrue(isOffline(RuntimeException("sync failed", java.net.UnknownHostException("api.trakt.tv"))))
        assertTrue(isOffline(java.io.InterruptedIOException("timeout")))
        assertTrue(isOffline(java.net.SocketTimeoutException("failed to connect after 10000ms")))
        assertTrue(isOffline(RuntimeException("wrapped", RuntimeException("again", java.net.ConnectException()))))
        assertFalse(isOffline(IllegalStateException("bad state")))
        assertFalse(isOffline(null))
    }

    @Test
    fun peerMetadataTimeoutIsHandledAsASourceFailureNotAnAppCrash() {
        val timeout = "Timed out waiting for torrent metadata from peers"
        assertTrue(isExpectedTorrentMetadataTimeout("LumeraTorrent", "Error in download: $timeout"))
        assertTrue(isExpectedTorrentMetadataTimeout("LumeraTorrent", "Stream error: Torrent error: $timeout"))
        assertFalse(isExpectedTorrentMetadataTimeout("LumeraTorrent", "Error in download: null pointer"))
        assertFalse(isExpectedTorrentMetadataTimeout("AnotherSubsystem", "Error in download: $timeout"))
    }

    @Test
    fun debridMissIsHandledAsASourceFailureNotAnAppCrash() {
        val miss = "Your debrid service couldn't deliver this torrent"
        assertTrue(isExpectedDebridMiss("LumeraTorrent", "Stream error: $miss"))
        assertFalse(isExpectedDebridMiss("LumeraTorrent", "Stream error: null pointer"))
        assertFalse(isExpectedDebridMiss("AnotherSubsystem", "Stream error: $miss"))
    }

    @Test
    fun torrServerStartTimeoutIsASourceFailure() {
        assertTrue(isExpectedTorrentMetadataTimeout("LumeraTorrent", "Stream error: Torrent error: TorrServer failed to start within 10 seconds"))
        assertFalse(isExpectedTorrentMetadataTimeout("Other", "TorrServer failed to start within 10 seconds"))
    }

    @Test
    fun remoteProviderFailuresAreNotFiled() {
        assertTrue(isExpectedRemoteFailure(RuntimeException("HTTP 504 ")))
        assertTrue(isExpectedRemoteFailure(RuntimeException("import", RuntimeException("Use JsonReader.setStrictness(Strictness.LENIENT) to accept malformed JSON at line 1 column 1 path \$"))))
        // A library refresh joins one message per provider.
        assertTrue(isExpectedRemoteFailure(IllegalStateException(
            "YouTube Trailers: HTTP 402 ; SeedSphere: Unable to resolve host \"seedsphere.fly.dev\": No address associated with hostname; Stremio Stats: Unable to parse TLS packet header"
        )))
    }

    @Test
    fun aRealBugAmongProviderFailuresIsStillFiled() {
        assertFalse(isExpectedRemoteFailure(IllegalStateException("A: HTTP 402 ; B: NullPointerException in parser")))
        assertFalse(isExpectedRemoteFailure(IllegalStateException("HTTP 400 bad request")))
        assertFalse(isExpectedRemoteFailure(RuntimeException("plain")))
        assertFalse(isExpectedRemoteFailure(null))
    }

    @Test
    fun uncaughtHandlerReceivesRedactedError() {
        var seen: Throwable? = null
        val handler = redactingHandler { _, e -> seen = e }
        handler.uncaughtException(Thread.currentThread(), RuntimeException("GET https://api.example/v1/key123/stream"))
        assertEquals("java.lang.RuntimeException: GET https://api.example/<redacted>", seen.toString())
    }
}
