package com.hereliesaz.illumera.ui.player.base

import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PlayerInfoPagesTest {

    private val info = PlayerInfo(
        title = "The Show",
        releaseDate = "2021-03-05T00:00:00.000Z",
        year = "2021",
        overview = "A short overview.",
        genres = listOf("Drama", "Mystery", "Thriller", "Extra"),
        runtime = "45 min",
        imdbRating = "8.1",
        ageRating = "TV-MA",
        cast = listOf("Ann", "Bob"),
        directors = listOf("Cy")
    )

    @Test
    fun `a full date is spelled out`() {
        assertEquals("March 5, 2021", formatReleaseDate("2021-03-05T00:00:00.000Z", Locale.US))
        assertEquals("March 5, 2021", formatReleaseDate("2021-03-05", Locale.US))
    }

    @Test
    fun `an unparseable date falls back to the year or the text`() {
        assertEquals("2021", formatReleaseDate("2021", Locale.US))
        assertEquals("2021", formatReleaseDate("2021-13-45", Locale.US))
        assertEquals("2019\u20132022", formatReleaseDate("2019\u20132022", Locale.US))
        assertNull(formatReleaseDate("  ", Locale.US))
        assertNull(formatReleaseDate(null, Locale.US))
    }

    @Test
    fun `a movie has an info page with its release date under the title`() {
        val pages = buildInfoPages(info.copy(cast = emptyList(), directors = emptyList()), null)
        assertEquals(1, pages.size)
        assertEquals("The Show", pages[0].title)
        assertEquals(formatReleaseDate(info.releaseDate), pages[0].subtitle)
        assertEquals("TV-MA  \u2022  45 min  \u2022  Drama / Mystery / Thriller  \u2022  IMDb 8.1", pages[0].meta)
        assertEquals("A short overview.", pages[0].body)
    }

    @Test
    fun `the year stands in when there is no full date`() {
        val pages = buildInfoPages(info.copy(releaseDate = null, cast = emptyList(), directors = emptyList()))
        assertEquals("2021", pages[0].subtitle)
    }

    @Test
    fun `a series adds an episode page and a cast page`() {
        val episode = MetaVideo(id = "e", title = "Pilot", released = "2021-03-05", overview = "Pilot plot.", season = 1, episode = 1)
        val pages = buildInfoPages(info, episode)
        assertEquals(listOf("The Show", "S1:E1 - Pilot", "Cast & crew"), pages.map { it.title })
        assertEquals(formatReleaseDate("2021-03-05"), pages[1].subtitle)
        assertEquals("Directed by Cy. Starring Ann, Bob", pages[2].body)
    }

    @Test
    fun `a long overview is split at word boundaries across pages`() {
        val words = List(120) { "word$it" }
        val pages = buildInfoPages(info.copy(overview = words.joinToString(" "), cast = emptyList(), directors = emptyList()), null, charBudget = 100)
        assertTrue(pages.size > 1)
        assertTrue(pages.all { it.body.length <= 100 })
        assertTrue(pages.all { it.title == "The Show" && it.subtitle == pages[0].subtitle })
        // No word is cut and none is lost.
        assertEquals(words, pages.flatMap { it.body.split(" ") })
    }

    @Test
    fun `a word longer than a page is cut instead of overflowing`() {
        val chunks = splitInfoText("x".repeat(250), budget = 100)
        assertEquals(listOf(100, 100, 50), chunks.map { it.length })
    }

    @Test
    fun `blank text yields no chunks but the info page still exists`() {
        assertTrue(splitInfoText("   ").isEmpty())
        val pages = buildInfoPages(PlayerInfo(title = "Bare"), null)
        assertEquals(1, pages.size)
        assertEquals("", pages[0].body)
    }
}
