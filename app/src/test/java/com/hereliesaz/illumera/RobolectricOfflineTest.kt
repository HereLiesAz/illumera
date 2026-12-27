package com.hereliesaz.illumera

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A test run must never download Android jars: see `robolectricJars` in app/build.gradle.kts. */
class RobolectricOfflineTest {
    @Test
    fun `android jars come from gradle`() {
        assertEquals("true", System.getProperty("robolectric.offline"))
        val jars = File(System.getProperty("robolectric.dependency.dir")!!).list().orEmpty()
        assertTrue(jars.any { it.startsWith("android-all-instrumented-14-") })
        assertTrue(jars.any { it.startsWith("android-all-instrumented-16-") })
    }
}
