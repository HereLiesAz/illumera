package com.hereliesaz.illumera.data.update

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayAnnouncedVersionTest {
    @Test
    fun anAnnouncedBuildNewerThanTheInstalledOneIsAnUpdate() {
        assertEquals(true, AppUpdateManager.isVersionNewer("0.43.4.1", "0.20.0.1"))
        assertEquals(false, AppUpdateManager.isVersionNewer("0.43.4.1", "0.43.4.1"))
        assertEquals(false, AppUpdateManager.isVersionNewer("0.20.2.1", "0.43.4"))
    }

    @Test
    fun theReleaseVersionIsTheFourPartAssetVersion() {
        assertEquals("0.43.4.1", AppUpdateManager.githubReleaseVersion("0.43.4", "illumera-0.43.4.1-release.apk"))
        assertEquals("0.43.4", AppUpdateManager.githubReleaseVersion("0.43.4", "other.apk"))
    }
}
