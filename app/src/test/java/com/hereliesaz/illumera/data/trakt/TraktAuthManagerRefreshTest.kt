package com.hereliesaz.illumera.data.trakt

import android.content.Context
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.trakt.TraktTokenResponse
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.profile.ProfileMutationCoordinator
import com.hereliesaz.illumera.data.remote.TraktApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.Response

/** Two forked profiles hold the same refresh token R0; Trakt rotates it on every use. */
@RunWith(RobolectricTestRunner::class)
class TraktAuthManagerRefreshTest {
    private lateinit var api: TraktApiService
    private lateinit var manager: TraktAuthManager
    private lateinit var prefs: android.content.SharedPreferences
    private var activeProfile = 1

    private fun token(access: String, refresh: String) =
        TraktTokenResponse(access, "bearer", 7_776_000L, refresh, "public", 1_700_000_000L)

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences("trakt_auth_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        api = mockk()
        val profiles = mockk<ProfileConfigurationManager>()
        every { profiles.getLastActiveProfileId() } answers { activeProfile }
        val dao = mockk<AddonDao>(relaxed = true)
        coEvery { dao.getProfileById(any()) } returns ProfileEntity(id = 1, name = "p")
        manager = TraktAuthManager(
            context, api, profiles, ProfileMutationCoordinator(dao), dao,
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
        )
        manager.prefsOverride = prefs
        listOf(1, 2).forEach {
            prefs.edit().putString("access_token_$it", "A0").putString("refresh_token_$it", "R0")
                .putLong("expires_at_$it", 1L).commit()
        }
    }

    @Test
    fun parallelRefreshesOfASharedTokenSpendItOnceAndBothProfilesGetTheNewPair() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { api.refreshToken(any()) } coAnswers {
            gate.await()
            Response.success(token("A1", "R1"))
        }

        val first = async { manager.refreshAccessToken() }
        runCurrent()
        activeProfile = 2
        val second = async { manager.refreshAccessToken() } // the sibling profile joins the same refresh
        runCurrent()
        gate.complete(Unit)

        assertEquals("A1", second.await())
        first.await()
        coVerify(exactly = 1) { api.refreshToken(any()) }
        listOf(1, 2).forEach {
            assertEquals("A1", prefs.getString("access_token_$it", null))
            assertEquals("R1", prefs.getString("refresh_token_$it", null))
        }
    }

    @Test
    fun invalidGrantAfterASiblingRotatedTheTokenKeepsTheSession() = runTest {
        coEvery { api.refreshToken(any()) } coAnswers {
            // The sibling's refresh landed meanwhile and handed this profile the new pair.
            prefs.edit().putString("access_token_1", "A1").putString("refresh_token_1", "R1").commit()
            Response.error(400, """{"error":"invalid_grant"}""".toResponseBody("application/json".toMediaType()))
        }

        activeProfile = 1
        val result = manager.refreshAccessToken()

        assertEquals("A1", result)
        assertEquals("R1", prefs.getString("refresh_token_1", null))
        assertNotNull(prefs.getString("access_token_1", null))
        assertFalse(manager.reauthRequired.value)
    }

    @Test
    fun invalidGrantOnTheCurrentTokenStillSignsTheProfileOut() = runTest {
        coEvery { api.refreshToken(any()) } returns
            Response.error(400, """{"error":"invalid_grant"}""".toResponseBody("application/json".toMediaType()))

        assertNull(manager.refreshAccessToken())

        assertNull(prefs.getString("refresh_token_1", null))
        assertEquals(true, manager.reauthRequired.value)
    }

    @Test
    fun refreshSendsTheTokenStoredNowNotAnOlderOne() = runTest {
        // The profile's stored token already moved on to R1 (rotated by a sibling).
        prefs.edit().putString("access_token_1", "A1").putString("refresh_token_1", "R1").commit()
        coEvery { api.refreshToken(any()) } returns Response.success(token("A2", "R2"))

        assertEquals("A2", manager.refreshAccessToken()) // normal refresh with R1
        coVerify(exactly = 1) { api.refreshToken(match { it["refresh_token"] == "R1" }) }
    }

    @Test
    fun aRateLimitedRefreshIsNotRetriedUntilTraktsWaitHasPassed() = runTest {
        var now = 0L
        manager.nowMs = { now }
        val limited = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("http://localhost/").build())
            .protocol(okhttp3.Protocol.HTTP_1_1).code(429).message("Too Many Requests")
            .header("Retry-After", "120").build()
        coEvery { api.refreshToken(any()) } returns
            Response.error("".toResponseBody("application/json".toMediaType()), limited)

        assertNull(manager.refreshAccessToken())
        now = 119_000L
        assertNull(manager.refreshAccessToken())
        coVerify(exactly = 1) { api.refreshToken(any()) }

        now = 120_000L
        coEvery { api.refreshToken(any()) } returns Response.success(token("A1", "R1"))
        assertEquals("A1", manager.refreshAccessToken())
    }
}
