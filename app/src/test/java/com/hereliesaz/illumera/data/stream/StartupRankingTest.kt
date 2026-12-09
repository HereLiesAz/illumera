package com.hereliesaz.illumera.data.stream

import com.hereliesaz.illumera.data.model.StreamQuality
import com.hereliesaz.illumera.data.model.stremio.Stream
import org.junit.Assert.*
import org.junit.Test

class StartupRankingTest {
    private val fast = Stream(title = "1080p 3 GB seeds: 5 WEB-DL", url = "https://fast.example/video", addonDisplayName = "Fast")
    private val slow = Stream(title = "1080p 1 GB seeds: 900 REMUX", url = "https://slow.example/video", addonDisplayName = "Slow")
    private fun features(stream: Stream, network: Set<String> = emptySet()) =
        StartupRanking.features(stream, StreamParser.parse(stream), network)

    @Test fun measuredWaitOutranksSeedsAndFileSize() {
        val sorter = StreamSortingService()
        repeat(12) {
            sorter.recordStartup(sorter.startupFeatures(fast), 800, true)
            sorter.recordStartup(sorter.startupFeatures(slow), 25_000, true)
        }
        val ranked = sorter.sortAndFilter(listOf(slow, fast), StreamQuality.values().toSet(), emptyList(), emptyMap(), sortBy = "seeds")
        assertEquals(listOf(fast, slow), ranked)
    }

    @Test fun failuresAreCostlyEvenWhenTheyFailQuickly() {
        val model = StartupRanking()
        repeat(20) {
            model.observe(features(fast), 3_000, true)
            model.observe(features(slow), 500, false)
        }
        val predict = requireNotNull(model.predictor())
        assertTrue(predict(features(fast)) < predict(features(slow)))
    }

    @Test fun persistedEvidenceSurvivesRestartWithoutRawSourceMetadata() {
        var encoded = ""
        val model = StartupRanking(persist = { encoded = it })
        repeat(8) {
            model.observe(features(fast), 1_000, true)
            model.observe(features(slow), 40_000, false)
        }
        assertFalse(encoded.contains("fast.example"))
        assertFalse(encoded.contains("WEB-DL"))
        val restored = requireNotNull(StartupRanking(encoded).predictor())
        assertTrue(restored(features(fast)) < restored(features(slow)))
    }

    @Test fun unknownSeedsAreNotZeroAndContextChangesFeatures() {
        val unknown = Stream(title = "1080p", url = "https://host.example/video")
        assertNotEquals(features(unknown), features(unknown.copy(title = "1080p seeds: 0")))
        assertNotEquals(features(unknown, setOf("vpn:true")), features(unknown, setOf("vpn:false")))
    }

    @Test fun expiredEvidenceRestoresColdStart() {
        var now = 0L
        val model = StartupRanking(now = { now })
        assertNull(model.predictor())
        model.observe(features(fast), 1000, true)
        assertNotNull(model.predictor())
        now = 91L * 24 * 60 * 60 * 1000
        assertNull(model.predictor())
    }
}
