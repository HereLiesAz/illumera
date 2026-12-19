package com.hereliesaz.illumera.data.trakt

import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response

class TraktRateLimiterTest {
    private fun limited(retryAfter: String?) = Response.error<List<String>>(
        429, "".toResponseBody("text/plain".toMediaType())
    ).let { base ->
        // Response.error has no headers; rebuild with Retry-After through raw response.
        val raw = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("https://api.trakt.tv/").build())
            .protocol(okhttp3.Protocol.HTTP_1_1).code(429).message("Too Many Requests")
            .apply { retryAfter?.let { header("Retry-After", it) } }
            .build()
        Response.error<List<String>>("".toResponseBody("text/plain".toMediaType()), raw)
    }

    @Test
    fun retriesA429HonoringRetryAfterThenReturnsTheSuccess() = runBlocking {
        var calls = 0
        val pauses = mutableListOf<Long>()
        val result = TraktRateLimiter.withRetry(pause = { pauses += it }) {
            if (++calls < 3) limited("2") else Response.success(listOf("ok"))
        }
        assertEquals(3, calls)
        assertEquals(listOf(2_000L, 2_000L), pauses)
        assertEquals(listOf("ok"), result.body())
    }

    @Test
    fun givesTheLast429BackAfterTwoRetriesAndClampsTheWait() = runBlocking {
        var calls = 0
        val pauses = mutableListOf<Long>()
        val result = TraktRateLimiter.withRetry(pause = { pauses += it }) { calls++; limited("999") }
        assertEquals(3, calls)
        assertEquals(429, result.code())
        assertEquals(listOf(30_000L, 30_000L), pauses)
    }

    @Test
    fun pageCountReadsTheHeader() {
        val r = Response.success(listOf(1), Headers.headersOf("X-Pagination-Page-Count", "4"))
        assertEquals(4, TraktRateLimiter.pageCount(r))
    }
}
