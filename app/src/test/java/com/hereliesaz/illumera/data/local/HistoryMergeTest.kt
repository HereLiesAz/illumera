package com.hereliesaz.illumera.data.local

import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryMergeTest {
    private fun row(at: Long, watched: Boolean, position: Long = 0L) = WatchHistoryEntity(
        id = "tt1", title = "T", poster = null, position = position, duration = 100L,
        lastWatched = at, type = "movie", watched = watched
    )

    @Test
    fun anExplicitUnwatchNewerThanTheSnapshotIsNotResurrected() {
        val merged = mergeHistoryRows(db = row(at = 200, watched = false), snap = row(at = 100, watched = true))
        assertFalse(merged.watched)
        assertEquals(200L, merged.lastWatched)
    }

    @Test
    fun aNewerSnapshotWinsIncludingItsWatchedFlag() {
        assertTrue(mergeHistoryRows(db = row(100, false), snap = row(200, true)).watched)
        assertFalse(mergeHistoryRows(db = row(100, true), snap = row(200, false)).watched)
    }

    @Test
    fun equalTimestampsKeepAWatchedFlagFromEitherSide() {
        assertTrue(mergeHistoryRows(db = row(100, true), snap = row(100, false)).watched)
        assertTrue(mergeHistoryRows(db = row(100, false), snap = row(100, true)).watched)
        assertFalse(mergeHistoryRows(db = row(100, false), snap = row(100, false)).watched)
    }
}
