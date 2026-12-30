package com.hereliesaz.illumera.data.stream

import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.StreamQuality
import com.hereliesaz.illumera.data.model.stremio.Stream
import com.hereliesaz.illumera.data.model.stremio.StreamBehaviorHints
import com.hereliesaz.illumera.data.model.stremio.StreamSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSortingServiceTest {
    private val service = StreamSortingService()

    private fun filter(
        streams: List<Stream>,
        profile: ProfileEntity
    ): List<Stream> = service.sortAndFilter(
        streams = streams,
        enabledQualities = StreamQuality.entries.toSet(),
        excludePhrases = emptyList(),
        addonSortOrders = emptyMap(),
        profile = profile
    )

    @Test
    fun skipSeedless_ranksOnlyExplicitZeroSeedSourcesLast() {
        val streams = listOf(
            Stream(title = "1080p seeds: 0", url = "zero"),
            Stream(title = "1080p seeds: 8", url = "seeded"),
            Stream(title = "1080p", url = "unknown"),
            Stream(title = "1080p peers: 0", url = "peer-only")
        )

        val result = filter(
            streams,
            ProfileEntity(name = "Test", sourceSkipSeedless = true)
        )

        assertEquals(setOf("seeded", "unknown", "peer-only"), result.take(3).mapNotNull { it.url }.toSet())
        assertEquals("zero", result.last().url)
    }

    @Test
    fun skipSeedless_isOptInByDefault() {
        val streams = listOf(
            Stream(title = "1080p seeds: 0", url = "zero"),
            Stream(title = "1080p seeds: 8", url = "seeded"),
            Stream(title = "1080p", url = "unknown")
        )

        val result = filter(
            streams,
            ProfileEntity(name = "Test")
        )

        assertEquals(setOf("zero", "seeded", "unknown"), result.mapNotNull { it.url }.toSet())
    }

    @Test
    fun forcedPrimaryAudio_acceptsAuthoritativeLanguageAndRanksMismatchLast() {
        val streams = listOf(
            Stream(
                title = "1080p release",
                url = "english",
                behaviorHints = StreamBehaviorHints(filename = "Movie.English.Audio.1080p.mkv")
            ),
            Stream(
                title = "1080p release",
                url = "spanish",
                behaviorHints = StreamBehaviorHints(filename = "Movie.Spanish.Audio.1080p.mkv")
            )
        )

        val result = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredAudioLanguage = "en",
                sourceAudioLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("english", "spanish"), result.mapNotNull { it.url })
    }

    @Test
    fun forcedAudio_doesNotTreatContentTitleAsAudioMetadataWithoutCue() {
        val streams = listOf(
            Stream(title = "English Drama 1080p", url = "title-only"),
            Stream(title = "1080p English Audio", url = "audio-tagged")
        )

        val result = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredAudioLanguage = "en",
                sourceAudioLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("audio-tagged", "title-only"), result.mapNotNull { it.url })
    }

    @Test
    fun forcedAudio_doesNotTreatLanguageInMovieTitleAsAudioTag() {
        val streams = listOf(
            Stream(
                name = "The English Patient 1996 German Dubbed 1080p",
                url = "german"
            ),
            Stream(
                name = "The English Patient 1996 English Audio 1080p",
                url = "english"
            )
        )

        val result = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredAudioLanguage = "en",
                sourceAudioLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("english", "german"), result.mapNotNull { it.url })
    }

    @Test
    fun forcedPrimaryOrSecondaryAudio_acceptsEitherConfiguredLanguage() {
        val streams = listOf(
            Stream(name = "English 1080p", url = "english"),
            Stream(name = "Spanish 1080p", url = "spanish"),
            Stream(name = "French 1080p", url = "french")
        )

        val result = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredAudioLanguage = "en",
                preferredAudioLanguageSecondary = "es",
                sourceAudioLanguageRequirement = "primary_or_secondary"
            )
        )

        assertEquals(setOf("english", "spanish"), result.take(2).mapNotNull { it.url }.toSet())
        assertEquals("french", result.last().url)
    }

    @Test
    fun forcedSubtitle_acceptsAdvertisedSubtitleLanguage() {
        val streams = listOf(
            Stream(
                title = "1080p release",
                url = "spanish-subs",
                subtitles = listOf(StreamSubtitle(lang = "es", url = "https://example.invalid/es.srt"))
            ),
            Stream(
                title = "1080p release",
                url = "english-subs",
                subtitles = listOf(StreamSubtitle(lang = "en", url = "https://example.invalid/en.srt"))
            )
        )

        val result = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredSubtitleLanguage = "es",
                sourceSubtitleLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("spanish-subs", "english-subs"), result.mapNotNull { it.url })
    }

    @Test
    fun forcedSubtitle_acceptsCaptionLanguageCueInSourceText() {
        val result = filter(
            listOf(Stream(title = "1080p Spanish Subs", url = "caption-tagged")),
            ProfileEntity(
                name = "Test",
                preferredSubtitleLanguage = "es",
                sourceSubtitleLanguageRequirement = "primary"
            )
        )

        assertTrue(result.any { it.url == "caption-tagged" })
    }

    @Test
    fun forcedAudio_doesNotTreatBareTwoLetterWordsAsLanguageMetadata() {
        val result = filter(
            listOf(
                Stream(name = "No Way Home 1080p", url = "title-word"),
                Stream(name = "Norwegian 1080p", url = "norwegian")
            ),
            ProfileEntity(
                name = "Test",
                preferredAudioLanguage = "no",
                sourceAudioLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("norwegian", "title-word"), result.mapNotNull { it.url })
    }

    @Test
    fun forcedSubtitle_acceptsSubbedCue() {
        val result = filter(
            listOf(Stream(title = "1080p English subbed", url = "subbed")),
            ProfileEntity(
                name = "Test",
                preferredSubtitleLanguage = "en",
                sourceSubtitleLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("subbed"), result.mapNotNull { it.url })
    }

    @Test
    fun forcedSubtitle_normalizesIso3AndAddonLanguageCodes() {
        val streams = listOf(
            Stream(
                title = "1080p release",
                url = "english",
                subtitles = listOf(StreamSubtitle(lang = "eng", url = "https://example.invalid/en.srt"))
            ),
            Stream(
                title = "1080p release",
                url = "brazilian",
                subtitles = listOf(StreamSubtitle(lang = "pob", url = "https://example.invalid/ptbr.srt"))
            )
        )

        val english = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredSubtitleLanguage = "en",
                sourceSubtitleLanguageRequirement = "primary"
            )
        )
        val brazilian = filter(
            streams,
            ProfileEntity(
                name = "Test",
                preferredSubtitleLanguage = "pt-BR",
                sourceSubtitleLanguageRequirement = "primary"
            )
        )

        assertEquals(listOf("english", "brazilian"), english.mapNotNull { it.url })
        assertEquals(listOf("brazilian", "english"), brazilian.mapNotNull { it.url })
    }
    @Test
    fun secondarySeedSortBreaksPrimaryQualityTies() {
        val streams = listOf(
            Stream(title = "1080p 8 GB seeds: 3", url = "large-low-seeds"),
            Stream(title = "1080p 2 GB seeds: 20", url = "small-high-seeds")
        )

        val result = service.sortAndFilter(
            streams = streams,
            enabledQualities = StreamQuality.entries.toSet(),
            excludePhrases = emptyList(),
            addonSortOrders = emptyMap(),
            sortBy = "quality",
            profile = ProfileEntity(
                name = "Test",
                sourceSortSecondary = "seeds",
                sourceSkipSeedless = false
            )
        )

        assertEquals(listOf("small-high-seeds", "large-low-seeds"), result.mapNotNull { it.url })
    }

    @Test
    fun duplicateSecondarySortFallsBackToLegacyTieBreak() {
        val streams = listOf(
            Stream(title = "1080p 2 GB seeds: 5", url = "small"),
            Stream(title = "1080p 8 GB seeds: 5", url = "large")
        )

        val result = service.sortAndFilter(
            streams = streams,
            enabledQualities = StreamQuality.entries.toSet(),
            excludePhrases = emptyList(),
            addonSortOrders = emptyMap(),
            sortBy = "size",
            profile = ProfileEntity(
                name = "Test",
                sourceSortSecondary = "size",
                sourceSkipSeedless = false
            )
        )

        assertEquals(listOf("large", "small"), result.mapNotNull { it.url })
    }

    @Test
    fun seedSortingRanksUnknownAboveExplicitZeroWithoutInventingASeedCount() {
        val streams = listOf(
            Stream(title = "1080p seeds: 12", url = "seeded"),
            Stream(title = "1080p", url = "unknown"),
            Stream(title = "1080p seeds: 0", url = "zero")
        )

        val result = service.sortAndFilter(
            streams = streams,
            enabledQualities = StreamQuality.entries.toSet(),
            excludePhrases = emptyList(),
            addonSortOrders = emptyMap(),
            sortBy = "seeds",
            profile = ProfileEntity(name = "Test", sourceSkipSeedless = false)
        )

        assertEquals(listOf("seeded", "unknown", "zero"), result.mapNotNull { it.url })
    }


    @Test
    fun preferredAudioLanguage_ranksDeclaringSourcesFirstWithoutRemovingOthers() {
        val streams = listOf(
            Stream(name = "2160p", title = "Show.S01E01.2160p.WEB", url = "undeclared-4k"),
            Stream(name = "1080p", title = "Show.S01E01.1080p.WEB\n🇮🇹 / 🇬🇧", url = "flag-italian"),
            Stream(name = "720p", title = "Show.S01E01.720p.ITALIAN.WEB", url = "italian-720"),
            Stream(name = "1080p", title = "Show.S01E01.1080p.FRENCH.WEB", url = "french"),
        )

        val result = filter(
            streams,
            ProfileEntity(name = "Test", preferredAudioLanguage = "it", preferredAudioLanguageSecondary = "fr")
        )

        assertEquals(listOf("flag-italian", "italian-720", "french", "undeclared-4k"), result.mapNotNull { it.url })
    }

    @Test
    fun preferredSubtitleLanguage_breaksTiesWithinTheSameAudioRank() {
        val streams = listOf(
            Stream(title = "1080p", url = "plain"),
            Stream(title = "1080p", url = "spanish-subs", subtitles = listOf(StreamSubtitle(url = "s", lang = "spa"))),
        )

        val result = filter(streams, ProfileEntity(name = "Test", preferredSubtitleLanguage = "es"))

        assertEquals(listOf("spanish-subs", "plain"), result.mapNotNull { it.url })
    }

    @Test
    fun noPreferredLanguage_leavesTheRankingAlone() {
        val streams = listOf(
            Stream(title = "720p ITALIAN", url = "italian-720"),
            Stream(title = "2160p", url = "4k"),
        )

        val result = filter(streams, ProfileEntity(name = "Test"))

        assertEquals(listOf("4k", "italian-720"), result.mapNotNull { it.url })
    }

    @Test
    fun filters_rankFailingSourcesLastWithoutRemovingThem() {
        val streams = listOf(
            Stream(title = "1080p badword release", url = "excluded-phrase"),
            Stream(title = "720p clean", url = "disabled-quality"),
            Stream(title = "1080p 50 GB", url = "oversized"),
            Stream(title = "720p badword 50 GB", url = "fails-everything"),
            Stream(title = "1080p 2 GB", url = "passes")
        )

        val result = service.sortAndFilter(
            streams = streams,
            enabledQualities = setOf(StreamQuality.FHD_1080P),
            excludePhrases = listOf("badword"),
            addonSortOrders = emptyMap(),
            maxSizeGb = 10,
            profile = ProfileEntity(name = "Test")
        )

        assertEquals(streams.size, result.size)
        assertEquals("passes", result.first().url)
        assertEquals("fails-everything", result.last().url)
    }

    @Test
    fun preferredSize_doesNotOutrankSeedsWithDefaultTargets() {
        val streams = listOf(
            Stream(title = "Movie 2160p\n👤 0 💾 2.93 GB", url = "dead-near-target"),
            Stream(title = "Movie 1080p\n👤 1 💾 2.98 GB", url = "one-seed-near-target"),
            Stream(title = "Movie 1080p\n👤 2400 💾 2.1 GB", url = "healthy"),
            Stream(title = "Movie 2160p\n👤 412 💾 58.2 GB", url = "huge")
        )

        val result = service.sortAndFilter(
            streams = streams,
            enabledQualities = StreamQuality.entries.toSet(),
            excludePhrases = emptyList(),
            addonSortOrders = emptyMap(),
            preferredSizeMb = 3000,
            minimumSeeds = 5,
            profile = ProfileEntity(name = "Test")
        ).mapNotNull { it.url }

        assertEquals("healthy", result.first())
        assertTrue(result.indexOf("huge") < result.indexOf("dead-near-target"))
        assertTrue(result.indexOf("huge") < result.indexOf("one-seed-near-target"))
    }

    @Test
    fun preferredAudio_ranksUndeclaredSourcesAheadOfKnownOtherLanguage() {
        val streams = listOf(
            Stream(name = "Movie German Dubbed 1080p", url = "german"),
            Stream(name = "Movie 1080p", url = "unknown"),
            Stream(name = "Movie English Audio 1080p", url = "english")
        )

        val result = filter(
            streams,
            ProfileEntity(name = "Test", preferredAudioLanguage = "en")
        )

        assertEquals(listOf("english", "unknown", "german"), result.mapNotNull { it.url })
    }

    @Test
    fun startupLearning_neitherRanksNorRecordsSourcesThatDoNotFit() {
        val sorter = StreamSortingService()
        val fit = Stream(title = "Movie 1080p\n👤 50 💾 2 GB", url = "https://a/fit")
        val unfit = Stream(title = "Movie 1080p\n👤 1 💾 2 GB", url = "https://b/unfit")
        fun sort() = sorter.sortAndFilter(
            streams = listOf(unfit, fit),
            enabledQualities = StreamQuality.entries.toSet(),
            excludePhrases = emptyList(),
            addonSortOrders = emptyMap(),
            minimumSeeds = 5,
            profile = ProfileEntity(name = "Test")
        )
        sorter.recordStartup(sorter.startupFeatures(unfit), 500, true)

        assertEquals(listOf(fit, unfit), sort())
        assertTrue(sorter.startupFeatures(unfit).isEmpty())
        assertTrue(sorter.startupFeatures(fit).isNotEmpty())
    }

    @Test
    fun displayOrder_followsSortByWhileSelectionKeepsItsOwnOrder() {
        val streams = listOf(
            Stream(title = "Movie 1080p\n👤 2400 💾 2.9 GB", url = "near-target"),
            Stream(title = "Movie 2160p\n👤 1 💾 58 GB", url = "huge")
        )

        val selection = service.sortAndFilter(
            streams = streams,
            enabledQualities = StreamQuality.entries.toSet(),
            excludePhrases = emptyList(),
            addonSortOrders = emptyMap(),
            preferredSizeMb = 3000,
            minimumSeeds = 5,
            profile = ProfileEntity(name = "Test")
        )

        assertEquals(listOf("near-target", "huge"), selection.mapNotNull { it.url })
        assertEquals(listOf("huge", "near-target"), service.displayOrder(selection).mapNotNull { it.url })
        service.clearDisplayOrder()
        assertEquals(selection, service.displayOrder(selection))
    }
}
