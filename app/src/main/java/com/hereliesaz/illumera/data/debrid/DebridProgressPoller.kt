package com.hereliesaz.illumera.data.debrid

import com.hereliesaz.illumera.data.model.debrid.DebridItem
import com.hereliesaz.illumera.data.model.debrid.DebridProvider
import com.hereliesaz.illumera.data.model.debrid.DebridResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Delay between active status reads, not a global/background polling schedule. */
internal const val DEBRID_PROGRESS_POLL_MS = 2_000L

/**
 * One active-profile snapshot of provider reads, shared by concurrent playback and UI consumers.
 * Requests to distinct providers run in parallel. A rate-limited provider does not delay or
 * suppress healthy providers. No network work is scheduled without a caller.
 */
internal class DebridProgressPoller(private val now: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private data class Sample(val result: DebridResult<List<DebridItem>>, val readAt: Long, val interval: Long)
    private val lock = Mutex()
    private var profile: Int? = null
    private var credentials: List<Pair<DebridProvider, String>> = emptyList()
    private val samples = mutableMapOf<DebridProvider, Sample>()

    /** Cached results expire independently per provider and never cross credential snapshots. */
    suspend fun read(
        profileId: Int,
        keys: List<Pair<DebridProvider, String>>,
        fetch: suspend (DebridProvider, String) -> DebridResult<List<DebridItem>>
    ): DebridResult<List<DebridItem>> = lock.withLock {
        if (profile != profileId || credentials != keys) {
            samples.clear()
            profile = profileId
            credentials = keys.toList()
        }
        if (keys.isEmpty()) return@withLock DebridResult.Failure("No debrid service connected")
        val refreshed = coroutineScope {
            keys.map { (provider, key) ->
                val cached = samples[provider]
                async {
                    if (cached != null && now() - cached.readAt < cached.interval) {
                        provider to cached
                    } else {
                        val result = fetch(provider, key)
                        val minimum = if (provider == DebridProvider.TORBOX) 3_000L else DEBRID_PROGRESS_POLL_MS
                        val interval = if (result is DebridResult.Failure && result.httpStatus == 429)
                            maxOf(minimum, result.retryAfterMs ?: 30_000L) else minimum
                        provider to Sample(result, now(), interval)
                    }
                }
            }.awaitAll()
        }
        for ((provider, sample) in refreshed) samples[provider] = sample
        val results = refreshed.map { it.second.result }
        val successes = results.filterIsInstance<DebridResult.Success<List<DebridItem>>>()
        if (successes.isNotEmpty()) DebridResult.Success(successes.flatMap { it.value })
        else results.filterIsInstance<DebridResult.Failure>().firstOrNull { it.httpStatus == 429 }
            ?: results.first()
    }
}
