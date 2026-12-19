package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.model.SeriesNextUpEntity
import com.hereliesaz.illumera.data.model.trakt.TraktCalendarEntry
import com.hereliesaz.illumera.data.model.trakt.TraktEpisodeRef
import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.model.trakt.TraktShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class TraktCalendarSyncTest {
    private val now = Instant.parse("2026-12-19T12:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 12, 19)

    private fun cal(show: String, s: Int, n: Int, at: String) = TraktCalendarEntry(
        firstAired = at, episode = TraktEpisodeRef(s, n, "T$n"),
        show = TraktShow("S", 2020, TraktIds(imdb = show))
    )

    private fun row(id: String, complete: Boolean, s: Int = 1, n: Int = 1, released: String? = null) =
        SeriesNextUpEntity(1, id, "S", null, s, n, null, released, complete, false, 5L)

    private fun run(rows: List<SeriesNextUpEntity>, c: List<TraktCalendarEntry>, watched: Set<String> = emptySet()) =
        calendarNextUpUpdates(rows, c, watched, now, today, ZoneOffset.UTC)

    @Test
    fun caughtUpShowWithAnAiredUnwatchedEpisodeIsRevivedWithTheBadge() {
        val out = run(listOf(row("tt1", true)), listOf(cal("tt1", 2, 1, "2026-12-18T02:00:00.000Z")))
        val r = out.single()
        assertEquals(false, r.isComplete); assertEquals(true, r.isNewEpisode)
        assertEquals(2, r.nextSeason); assertEquals(1, r.nextEpisode); assertEquals("2026-12-18", r.nextReleased)
        assertEquals(Instant.parse("2026-12-18T02:00:00Z").toEpochMilli(), r.updatedAt)
    }

    @Test
    fun futureOrWatchedEpisodesDoNotRevive() {
        assertTrue(run(listOf(row("tt1", true)), listOf(cal("tt1", 2, 1, "2026-12-25T02:00:00.000Z"))).isEmpty())
        assertTrue(run(listOf(row("tt1", true)), listOf(cal("tt1", 2, 1, "2026-12-18T02:00:00.000Z")), setOf("tt1:2:1")).isEmpty())
        assertTrue(run(listOf(row("tt9", true)), listOf(cal("tt1", 2, 1, "2026-12-18T02:00:00.000Z"))).isEmpty())
    }

    @Test
    fun pendingRowLearnsItsRealAirDate() {
        val out = run(listOf(row("tt1", false, 3, 4)), listOf(cal("tt1", 3, 4, "2026-12-30T02:00:00.000Z")))
        assertEquals("2026-12-30", out.single().nextReleased)
        assertEquals(false, out.single().isNewEpisode)
        assertTrue(run(listOf(row("tt1", false, 3, 4, "2026-12-30")), listOf(cal("tt1", 3, 4, "2026-12-30T02:00:00.000Z"))).isEmpty())
    }
}
