package com.hereliesaz.illumera.data.stream

import com.hereliesaz.illumera.data.model.ParsedStreamInfo
import com.hereliesaz.illumera.data.model.stremio.Stream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

/**
 * Bounded device-local startup history. A recency-weighted kernel learns from similar
 * combinations of features rather than assigning permanent weights to seeds or addons.
 * Only feature digests, elapsed times, outcomes and timestamps are persisted, never raw
 * playback URLs, authorization headers, release titles or torrent identifiers.
 */
internal class StartupRanking(
    encoded: String = "",
    private val persist: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis
) {
    private data class Sample(
        val features: Set<String>,
        val elapsedMs: Long,
        val success: Boolean,
        val observedAt: Long
    )

    private val samples = encoded.lineSequence().take(MAX_SAMPLES).mapNotNull { line ->
        val parts = line.split('|', limit = 4)
        if (parts.size != 4) return@mapNotNull null
        val time = parts[0].toLongOrNull() ?: return@mapNotNull null
        val elapsed = parts[1].toLongOrNull()?.takeIf { it in 1..MAX_WAIT_MS } ?: return@mapNotNull null
        val success = when (parts[2]) {
            "1" -> true
            "0" -> false
            else -> return@mapNotNull null
        }
        val features = parts[3].split(',').filter { it.matches(DIGEST) }.toSet()
        if (features.isEmpty()) null else Sample(features, elapsed, success, time)
    }.toMutableList()

    /** Discards every observation, in memory and on disk. */
    @Synchronized
    fun clear() {
        samples.clear()
        persist("")
    }

    /** Freeze observations so every candidate in a ranking sees the same evidence. */
    @Synchronized
    fun predictor(): ((Set<String>) -> Double)? {
        val time = now()
        val recent = samples.filter { it.observedAt in (time - MAX_AGE_MS)..time }
        if (recent.isEmpty()) return null
        val weighted = recent.map { sample ->
            sample to 0.5.pow((time - sample.observedAt).toDouble() / HALF_LIFE_MS)
        }
        val total = weighted.sumOf { it.second }
        val globalWait = (weighted.sumOf { (sample, weight) -> sample.elapsedMs * weight } + 5_000.0) / (total + 1)
        val globalSuccess = (weighted.sumOf { (sample, weight) -> if (sample.success) weight else 0.0 } + 1) / (total + 2)
        return { features ->
            var localWeight = 0.0
            var wait = 0.0
            var successes = 0.0
            for ((sample, ageWeight) in weighted) {
                val shared = features.count { it in sample.features }
                val union = features.size + sample.features.size - shared
                val similarity = if (union == 0) 0.0 else shared.toDouble() / union
                val weight = similarity.pow(4) * ageWeight
                localWeight += weight
                wait += sample.elapsedMs * weight
                if (sample.success) successes += weight
            }
            // Expected cumulative wait per successful attempt; failures waste time but
            // contribute no successes. Shrink scarce evidence towards the global baseline.
            val expected = (wait + PRIOR * globalWait) / (successes + PRIOR * globalSuccess)
            // Modest optimism allows unfamiliar combinations to earn observations.
            expected * (1.0 - 0.10 / (1.0 + localWeight))
        }
    }

    /** One terminal startup observation. User cancellations must not call this. */
    @Synchronized
    fun observe(features: Set<String>, elapsedMs: Long, success: Boolean) {
        if (features.isEmpty() || elapsedMs < 0) return
        val time = now()
        samples.removeAll { it.observedAt !in (time - MAX_AGE_MS)..time }
        samples.add(0, Sample(features, elapsedMs.coerceIn(1, MAX_WAIT_MS), success, time))
        while (samples.size > MAX_SAMPLES) samples.removeAt(samples.lastIndex)
        persist(samples.joinToString("\n") { sample ->
            listOf(sample.observedAt, sample.elapsedMs, if (sample.success) 1 else 0, sample.features.joinToString(",")).joinToString("|")
        })
    }

    companion object {
        private const val MAX_SAMPLES = 256
        private const val MAX_WAIT_MS = 600_000L
        private const val HALF_LIFE_MS = 14.0 * 24 * 60 * 60 * 1000
        private const val MAX_AGE_MS = 90L * 24 * 60 * 60 * 1000
        private const val PRIOR = 2.0
        private val DIGEST = Regex("[0-9a-f]{24}")
        private val RELEASE_HINT = Regex("(?i)(?<![a-z0-9])(web[- .]?dl|web[- .]?rip|bluray|bdrip|remux|hdtv|x264|h[ .]?264|x265|hevc|av1|hdr10|hdr|dovi|dolby[ .]?vision|mkv|mp4|repack|proper|multi|dual|direct|debrid|cached|uncached|p2p|torrent|http|hls|dash|real[- .]?debrid|alldebrid|premiumize|torbox|torrin|easydebrid)(?![a-z0-9])")
        private val SOURCE_TAG = Regex("(?i)\\[([a-z][a-z0-9+_-]{1,24})\\]")
        private val PEERS = Regex("(?i)\\bpeers?[:\\s]+(\\d[\\d,.]*)")
        private val RELEASE_GROUP = Regex("(?i)-([a-z0-9]{2,32})(?:\\.(?:mkv|mp4|avi|webm))?$")
        private val UNCACHED = Regex("(?i)\\b(?:uncached|not\\s+cached|cache\\s+miss)\\b")
        private val CACHED = Regex("(?i)\\b(?:cached|cache\\s+hit)\\b")

        /** Bounded categorical and logarithmic features, including feature interactions. */
        fun features(stream: Stream, info: ParsedStreamInfo, environment: Set<String>): Set<String> {
            val text = StreamParser.combinedText(stream).take(4096).lowercase(Locale.ROOT)
            val torrent = !stream.infoHash.isNullOrBlank() || stream.url?.startsWith("magnet:", true) == true
            val delivery = if (torrent) "torrent" else if (stream.behaviorHints?.notWebReady == true) "web" else "direct"
            val addon = stream.addonTransportUrl ?: stream.addonDisplayName ?: "unknown"
            val seeds = info.seeds?.let { if (it == 0) "zero" else bucket(it.toLong()) } ?: "unknown"
            val size = info.sizeBytes?.takeIf { it > 0 }?.let { bucket(it) } ?: "unknown"
            val peers = PEERS.find(text)?.groupValues?.getOrNull(1)
                ?.replace(",", "")?.replace(".", "")?.toLongOrNull()?.let { bucket(it) } ?: "unknown"
            val cache = when {
                UNCACHED.containsMatchIn(text) -> "uncached"
                CACHED.containsMatchIn(text) -> "cached"
                else -> "unknown"
            }
            val host = host(stream.url)
            val provider = stream.addonDisplayName?.lowercase(Locale.ROOT) ?: "unknown"
            val values = buildSet {
                add("delivery:$delivery")
                add("addon:$addon")
                add("provider:$provider")
                add("host:$host")
                add("seeds:$seeds")
                add("size:$size")
                add("peers:$peers")
                add("source-count:" + bucket(stream.sources.orEmpty().size.toLong() + 1))
                if (info.seeds != null && info.seeds > 0 && info.sizeBytes != null && info.sizeBytes > 0) {
                    add("bytes-per-seed:" + bucket(info.sizeBytes / info.seeds))
                }
                stream.name?.lineSequence()?.firstOrNull()?.trim()?.take(120)
                    ?.takeIf { it.isNotBlank() }?.let { add("source-label:" + it.lowercase(Locale.ROOT)) }
                SOURCE_TAG.findAll(text).map { it.groupValues[1] }.distinct().take(16)
                    .forEach { add("tag:$it") }
                add("quality:" + info.quality)
                add("cache:$cache")
                add("web-ready:" + stream.behaviorHints?.notWebReady)
                add("headers:" + !stream.behaviorHints?.proxyHeaders?.request.isNullOrEmpty())
                add("delivery-seeds:$delivery:$seeds")
                add("delivery-size:$delivery:$size")
                add("seeds-size:$seeds:$size")
                add("addon-cache:$addon:$cache")
                add("addon-delivery:$addon:$delivery")
                info.formats.sorted().forEach { add("format:$it") }
                RELEASE_HINT.findAll(text).map { it.value.lowercase(Locale.ROOT) }.distinct().take(24)
                    .forEach { add("hint:$it") }
                val filename = stream.behaviorHints?.filename ?: stream.title.orEmpty().lineSequence().firstOrNull().orEmpty()
                RELEASE_GROUP.find(filename.trim())?.groupValues?.getOrNull(1)?.let { add("group:" + it.lowercase(Locale.ROOT)) }
                stream.sources.orEmpty().take(32).mapNotNull { source ->
                    host(source.removePrefix("tracker:")).takeUnless { it == "unknown" }
                }.distinct().sorted().forEach { add("tracker:$it") }
                environment.sorted().forEach {
                    add("environment:$it")
                    add("environment-delivery:$it:$delivery")
                    add("environment-addon:$it:$addon")
                }
            }
            val digest = MessageDigest.getInstance("SHA-256")
            return values.mapTo(linkedSetOf()) { value ->
                digest.digest(value.toByteArray(Charsets.UTF_8)).take(12).joinToString("") {
                    (it.toInt() and 255).toString(16).padStart(2, '0')
                }
            }
        }

        private fun bucket(value: Long): String =
            (ln(value.coerceAtLeast(1).toDouble()) / ln(2.0)).toInt().toString()

        private fun host(raw: String?): String =
            raw?.let { runCatching { URI(it).host?.lowercase(Locale.ROOT) }.getOrNull() } ?: "unknown"
    }
}
