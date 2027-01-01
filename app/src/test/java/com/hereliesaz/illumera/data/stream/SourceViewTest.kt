package com.hereliesaz.illumera.data.stream

import com.hereliesaz.illumera.data.model.stremio.Stream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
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

    @Test fun `choices are restored`() {
        val prefs = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("source_view_test", android.content.Context.MODE_PRIVATE)
        SourceView.restore(prefs)
        SourceView.sortBy(SourceView.Field.SEEDS)
        SourceView.moreThan = false
        SourceView.limit = SourceView.limits(SourceView.Field.SEEDS)[1]
        val saved = prefs.all.toMap()

        SourceView.sortBy(null)
        SourceView.moreThan = true
        prefs.edit().clear()
            .putString("field", saved["field"] as String)
            .putBoolean("more_than", saved["more_than"] as Boolean)
            .putLong("limit", saved["limit"] as Long)
            .commit()
        SourceView.restore(prefs)

        assertEquals(SourceView.Field.SEEDS, SourceView.field)
        assertEquals(false, SourceView.moreThan)
        assertEquals("5", SourceView.limit?.label)
    }
}
