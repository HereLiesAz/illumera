package com.hereliesaz.illumera.data.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDownloadTest {
    private fun file(id: Int, path: String, length: Long) = TorrServerFile(id, path, length)
    private val season = listOf(file(1, "S/e1.mkv", 10), file(2, "S/e2.mkv", 30), file(3, "S/notes.txt", 99))
    private val item = DeviceDownload("abc", "magnet", 0, "e1.mkv", total = 100)

    @Test fun `picks by name, then index, then the largest video`() {
        assertEquals(1, pickTorrentFile(season, 1, "e1.mkv")?.id)
        assertEquals(1, pickTorrentFile(season, 0, "")?.id)
        assertEquals(2, pickTorrentFile(season, -1, "")?.id)
    }

    @Test fun `progress and labels`() {
        assertEquals("Downloading · 40%", item.copy(bytes = 40).label())
        assertEquals("Paused · 40%", item.copy(bytes = 40, paused = true).label())
        assertTrue(item.copy(bytes = 100).done)
        assertFalse(item.copy(bytes = 40).streamable)
    }

    @Test fun `another episode of the same torrent is not this download`() {
        assertTrue(item.matches(5, "E1.mkv"))
        assertFalse(item.matches(0, "e2.mkv"))
        assertFalse(item.matches(1, ""))
    }
}
