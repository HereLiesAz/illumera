package com.hereliesaz.illumera.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Round-trip only: the wire format itself is UNVERIFIED against stremio-core. */
class StremioWatchedBitFieldTest {
    private val videos = (1..20).map { "tt1:1:$it" } + (1..5).map { "tt1:2:$it" }

    @Test
    fun roundTripsWatchedSet() {
        val watched = setOf("tt1:1:1", "tt1:1:2", "tt1:1:9", "tt1:2:3")
        val encoded = StremioWatchedBitField.encode(videos, watched)!!
        assertTrue(encoded.startsWith("tt1:2:3:23:"))
        assertEquals(watched, StremioWatchedBitField.decode(encoded, videos))
    }

    @Test
    fun realignsWhenVideoListGrowsBeforeAnchor() {
        val watched = setOf("tt1:1:2", "tt1:1:3")
        val encoded = StremioWatchedBitField.encode(videos, watched)!!
        // A new episode 0 is inserted at the front of the list: the anchor realigns the bits.
        val shifted = listOf("tt1:1:0") + videos
        assertEquals(watched, StremioWatchedBitField.decode(encoded, shifted))
    }

    @Test
    fun nothingWatchedHasNoEncoding() {
        assertNull(StremioWatchedBitField.encode(videos, emptySet()))
    }

    @Test
    fun malformedOrUnanchoredInputIsRejected() {
        assertNull(StremioWatchedBitField.decode("garbage", videos))
        val encoded = StremioWatchedBitField.encode(videos, setOf("tt1:1:1"))!!
        assertNull(StremioWatchedBitField.decode(encoded, listOf("other:1:1")))
    }
}
