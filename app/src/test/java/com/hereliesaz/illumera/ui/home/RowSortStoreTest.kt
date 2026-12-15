package com.hereliesaz.illumera.ui.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hereliesaz.illumera.domain.ScreenGenreRows.TitleOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RowSortStoreTest {
    private lateinit var store: RowSortStore

    @Before
    fun setUp() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("row_sort_store_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        store = RowSortStore(prefs)
    }

    @Test
    fun `the last chosen order is read back for that profile only`() {
        store.save(1, "catalog-home:netflix", TitleOrder.RATING)
        store.save(1, "catalog-home:netflix", TitleOrder.NEWEST)
        store.save(2, "catalog-home:netflix", TitleOrder.TITLE_ASC)

        assertEquals(mapOf("catalog-home:netflix" to TitleOrder.NEWEST), store.load(1))
        assertEquals(mapOf("catalog-home:netflix" to TitleOrder.TITLE_ASC), store.load(2))
    }

    @Test
    fun `choosing catalog order forgets the stored one`() {
        store.save(1, "catalog-home:hbo", TitleOrder.OLDEST)
        store.save(1, "catalog-home:hbo", TitleOrder.CATALOG)

        assertTrue(store.load(1).isEmpty())
    }

    @Test
    fun `a profile id that prefixes another does not read its rows`() {
        store.save(12, "catalog-home:hulu", TitleOrder.RATING)

        assertTrue(store.load(1).isEmpty())
    }
}
