package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.data.model.trakt.TraktIds
import com.hereliesaz.illumera.data.model.trakt.TraktListEntry
import com.hereliesaz.illumera.data.model.trakt.TraktMovie
import com.hereliesaz.illumera.data.remote.TraktPublicApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class TraktPublicRepositoryTest {
    private class MemoryStore : TraktCacheStore {
        val map = HashMap<String, Pair<Long, String>>()
        override fun get(key: String) = map[key]
        override fun put(key: String, savedAtMs: Long, json: String) { map[key] = savedAtMs to json }
    }

    private var now = 1_000_000L
    private val api = mockk<TraktPublicApiService>()
    private val store = MemoryStore()
    private val pauses = mutableListOf<Long>()

    private fun repo(s: TraktCacheStore = store) = TraktPublicRepository(api, s, { now }, { pauses += it })

    private fun entry(imdb: String) = TraktListEntry(
        watchers = 5, movie = TraktMovie("T$imdb", 2024, TraktIds(imdb = imdb, tmdb = 1), listOf("action"), 7.5, 900)
    )

    private fun stubTrending(vararg ids: String) = coEvery {
        api.entries("movies", "trending", any(), any(), any(), any(), any(), any())
    } returns Response.success(ids.map(::entry))

    private fun rateLimited(): Response<List<TraktListEntry>> {
        val raw = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("https://api.trakt.tv/").build())
            .protocol(okhttp3.Protocol.HTTP_1_1).code(429).message("x").header("Retry-After", "3").build()
        return Response.error("".toResponseBody("text/plain".toMediaType()), raw)
    }

    @Test
    fun mapsListEntriesAndCachesWithinTheTtl() = runBlocking {
        stubTrending("tt1", "tt2")
        val r = repo()
        val first = r.trending("movie")
        now += TraktPublicRepository.TTL_TRENDING_MS - 1
        val second = r.trending("movie")

        assertEquals(listOf("tt1", "tt2"), first.map { it.localId })
        assertEquals("movie", first[0].type)
        assertEquals(first, second)
        coVerify(exactly = 1) { api.entries("movies", "trending", any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun refetchesAfterTheTtlAndPersistsToTheStoreForANewInstance() = runBlocking {
        stubTrending("tt1")
        repo().trending("movie")
        // A new process: same store, empty memory, still fresh -> no network.
        val fresh = repo().trending("movie")
        assertEquals(listOf("tt1"), fresh.map { it.localId })
        coVerify(exactly = 1) { api.entries("movies", "trending", any(), any(), any(), any(), any(), any()) }

        now += TraktPublicRepository.TTL_TRENDING_MS + 1
        stubTrending("tt9")
        assertEquals(listOf("tt9"), repo().trending("movie").map { it.localId })
    }

    @Test
    fun serveStaleCopyWhenTraktFailsAndNothingWhenThereIsNone() = runBlocking {
        stubTrending("tt1")
        repo().trending("movie")
        now += TraktPublicRepository.TTL_TRENDING_MS + 1
        coEvery { api.entries("movies", "trending", any(), any(), any(), any(), any(), any()) } throws
            java.io.IOException("offline")
        assertEquals(listOf("tt1"), repo().trending("movie").map { it.localId })

        assertTrue(repo(MemoryStore()).trending("movie").isEmpty())
    }

    @Test
    fun rateLimitedCallsHonourRetryAfterThroughTheSharedLimiter() = runBlocking {
        var calls = 0
        coEvery { api.entries("movies", "trending", any(), any(), any(), any(), any(), any()) } answers {
            if (++calls < 3) rateLimited() else Response.success(listOf(entry("tt1")))
        }
        val result = repo().trending("movie")
        assertEquals(listOf("tt1"), result.map { it.localId })
        assertEquals(listOf(3_000L, 3_000L), pauses)
    }

    @Test
    fun filtersAreSentAndSplitTheCache() = runBlocking {
        coEvery { api.entries("movies", "trending", any(), any(), any(), "science-fiction", "en", "US") } returns
            Response.success(listOf(entry("tt5")))
        coEvery { api.entries("movies", "trending", any(), any(), any(), null, null, null) } returns
            Response.success(listOf(entry("tt6")))
        val r = repo()

        assertEquals("tt5", r.trending("movie", TraktFilter("Sci-Fi", "en", "US")).single().localId)
        assertEquals("tt6", r.trending("movie").single().localId)
    }

    @Test
    fun relatedAndRatingAreCached() = runBlocking {
        coEvery { api.relatedShows("tt1", any(), any()) } returns Response.success(
            listOf(com.hereliesaz.illumera.data.model.trakt.TraktShow("S", 2020, TraktIds(imdb = "tt2")))
        )
        val r = repo()
        assertEquals("series", r.related("series", "tt1").single().type)
        r.related("tv", "tt1")
        coVerify(exactly = 1) { api.relatedShows("tt1", any(), any()) }
    }
}
