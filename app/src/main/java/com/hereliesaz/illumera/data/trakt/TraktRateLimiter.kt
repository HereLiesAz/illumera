package com.hereliesaz.illumera.data.trakt

import kotlinx.coroutines.delay
import retrofit2.Response

/**
 * The one place Trakt requests wait out a rate limit. TraktSyncManager, the signal sync,
 * QueueManager and SimilarTitlesEngine all call through it so a 429 is handled the same way
 * everywhere: honor `Retry-After` (clamped to 1-30 s) for a couple of attempts, then hand the
 * last response back so the caller can stop early.
 */
object TraktRateLimiter {
    private const val MAX_RETRIES = 2

    /**
     * [pause] is injectable so JVM tests don't really wait. It is nullable rather than defaulted
     * to `{ delay(it) }`: that default crashes the Kotlin release backend (AddContinuationLowering).
     */
    suspend fun <T> withRetry(
        pause: (suspend (Long) -> Unit)? = null,
        block: suspend () -> Response<T>
    ): Response<T> {
        var attempt = 0
        while (true) {
            val response = block()
            if (response.code() != 429 || attempt >= MAX_RETRIES) return response
            val retryAfterSec = response.headers()["Retry-After"]?.trim()?.toLongOrNull() ?: 1L
            val waitMs = retryAfterSec.coerceIn(1L, 30L) * 1000L
            if (pause != null) pause(waitMs) else delay(waitMs)
            attempt++
        }
    }

    /** Total pages from Trakt's `X-Pagination-Page-Count` header, or null when absent. */
    fun pageCount(response: Response<*>): Int? =
        response.headers()["X-Pagination-Page-Count"]?.trim()?.toIntOrNull()
}
