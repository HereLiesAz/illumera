package com.hereliesaz.illumera.data.recommend

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoPlayedStoreTest {
    private var profile: Int? = 1
    private lateinit var store: AutoPlayedStore

    @Before
    fun setUp() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("auto_played_store_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        store = AutoPlayedStore(prefs) { profile }
    }

    @Test
    fun `a queue start marks the title and a manual play clears it`() {
        store.record("tt1", automatic = true)
        assertTrue(store.contains("tt1"))

        store.record("tt1", automatic = false)
        assertFalse(store.contains("tt1"))
    }

    @Test
    fun `episodes share their series' mark`() {
        store.record("tt2:1:3", automatic = true)

        assertTrue(store.contains("tt2"))
        assertTrue(store.contains("tt2:4:5"))
    }

    /** Regression: the queue playing the next episode of a show the viewer picked unseeded it. */
    @Test
    fun `an automatic play never undoes the viewer's own pick`() {
        store.record("tt3:1:1", automatic = false)
        store.record("tt3:1:2", automatic = true)

        assertFalse(store.contains("tt3"))
    }

    @Test
    fun `a title the viewer picks after the queue played it is theirs again`() {
        store.record("tt4", automatic = true)
        store.record("tt4", automatic = false)
        store.record("tt4", automatic = true)

        assertFalse(store.contains("tt4"))
    }

    @Test
    fun `marks are per profile and need an active profile`() {
        store.record("tt5", automatic = true)
        profile = 2
        assertFalse(store.contains("tt5"))

        profile = null
        store.record("tt6", automatic = true)
        profile = 1
        assertFalse(store.contains("tt6"))
    }
}
