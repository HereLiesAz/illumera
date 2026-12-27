package com.hereliesaz.illumera.ui.home

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PreviewSourceTest {

    @Test
    fun `a preview with separate audio plays both streams`() {
        val player = mockk<ExoPlayer>(relaxed = true)
        PreviewAudioTracks.remember("https://x.googlevideo.com/v", "https://x.googlevideo.com/a")

        player.setPreviewSource("https://x.googlevideo.com/v")

        val source = slot<MediaSource>()
        verify { player.setMediaSource(capture(source)) }
        assertTrue(source.captured is MergingMediaSource)
    }

    @Test
    fun `filling the cache drops only the oldest pairing`() {
        for (i in 0..300) PreviewAudioTracks.remember("v$i", "a$i")

        assertNull(PreviewAudioTracks.audioFor("v0"))
        assertEquals("a200", PreviewAudioTracks.audioFor("v200"))
        assertEquals("a300", PreviewAudioTracks.audioFor("v300"))
    }

    @Test
    fun `a single stream preview plays as it is`() {
        val player = mockk<ExoPlayer>(relaxed = true)
        PreviewAudioTracks.remember("https://x/muxed.mp4", null)

        player.setPreviewSource("https://x/muxed.mp4")

        verify { player.setMediaItem(any<MediaItem>()) }
        verify(exactly = 0) { player.setMediaSource(any<MediaSource>()) }
    }
}
