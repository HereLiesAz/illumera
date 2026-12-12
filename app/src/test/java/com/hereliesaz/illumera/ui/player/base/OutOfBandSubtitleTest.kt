package com.hereliesaz.illumera.ui.player.base

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OutOfBandSubtitleTest {

    @Test
    fun mimeTypeComesFromExtensionIgnoringQueryAndFragment() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, inferSubtitleMimeType("https://x.test/a.SRT?lang=en#t"))
        assertEquals(MimeTypes.TEXT_VTT, inferSubtitleMimeType("https://x.test/a.vtt"))
        assertEquals(MimeTypes.TEXT_SSA, inferSubtitleMimeType("https://x.test/a.ass"))
        assertEquals(MimeTypes.APPLICATION_TTML, inferSubtitleMimeType("https://x.test/a.dfxp"))
    }

    /** Regression: OpenSubtitles-style URLs have no extension and must not reach Media3 as a sidecar. */
    @Test
    fun extensionlessUrlHasNoMimeType() {
        assertNull(inferSubtitleMimeType("https://subs5.strem.io/en/download/src-api/file/1953"))
    }

    @Test
    fun extensionlessSrtIsSniffedAndParsed() {
        val srt = "1\n00:00:01,000 --> 00:00:03,000\nHello\n\n".toByteArray()
        val parsed = OutOfBandSubtitle.parse(srt, inferSubtitleMimeType("https://x.test/file/1953"))
        assertNotNull(parsed)
        assertEquals("Hello", parsed!!.cuesAt(2_000_000L).single().text.toString())
    }
}
