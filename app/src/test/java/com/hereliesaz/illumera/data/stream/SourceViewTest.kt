package com.hereliesaz.illumera.data.stream

import com.hereliesaz.illumera.data.model.stremio.Stream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceViewTest {
    private val small = Stream(title = "Movie 720p\n👤 9 💾 1 GB", url = "small")
    private val big = Stream(title = "Movie 2160p\n👤 2 💾 30 GB", url = "big")
    private val unknown = Stream(title = "Movie", url = "unknown")
    private val all = listOf(small, unknown, big)

    @After fun reset() {
        SourceView.sortBy(null)
        SourceView.moreThan = true
    }

    @Test fun `sorts highest first and leaves unknowns last`() {
        SourceView.sortBy(SourceView.Field.SIZE)
        assertEquals(listOf(big, small, unknown), SourceView.apply(all))
    }

    @Test fun `a limit removes what fails it, unknowns included`() {
        SourceView.sortBy(SourceView.Field.SEEDS)
        SourceView.limit = SourceView.Limit("5", 5)
        assertEquals(listOf(small), SourceView.apply(all))
        SourceView.moreThan = false
        assertEquals(listOf(big), SourceView.apply(all))
    }

    @Test fun `changing the field drops the limit`() {
        SourceView.sortBy(SourceView.Field.SEEDS)
        SourceView.limit = SourceView.Limit("5", 5)
        SourceView.sortBy(SourceView.Field.QUALITY)
        assertEquals(3, SourceView.apply(all).size)
    }
}
