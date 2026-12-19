package com.hereliesaz.illumera.data.player

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.hereliesaz.illumera.data.model.stremio.Stream
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SourceSelectionStore @Inject constructor(
    @ApplicationContext context: Context,
    private val profileConfigurationManager: ProfileConfigurationManager
) {
    private val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    fun rememberSelection(playbackId: String, stream: Stream) {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return
        val streamFingerprint = streamFingerprint(stream) ?: return
        val addonTag = preferredAddonTag(stream)

        prefs.edit().apply {
            putString(streamKey(scopedId), streamFingerprint)
            if (addonTag.isNullOrBlank()) {
                remove(addonPrefKey(scopedId))
            } else {
                putString(addonPrefKey(scopedId), addonTag)
            }
        }.apply()
    }

    fun clearSelection(playbackId: String) {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return
        prefs.edit()
            .remove(streamKey(scopedId))
            .remove(addonPrefKey(scopedId))
            .apply()
    }

    fun rememberSourceListDisabled(playbackId: String, disabled: Boolean) {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return
        prefs.edit().putBoolean(sourceListDisabledKey(scopedId), disabled).apply()
    }

    fun isSourceListDisabled(playbackId: String): Boolean {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return false
        return prefs.getBoolean(sourceListDisabledKey(scopedId), false)
    }

    fun rememberExcludedSources(playbackId: String, excludedIds: Set<String>) {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return
        // JSON array so ids containing commas survive the round trip.
        val json = JsonArray().apply { excludedIds.forEach(::add) }.toString()
        prefs.edit().putString(excludedSourcesKey(scopedId), json).apply()
    }

    fun getExcludedSources(playbackId: String): Set<String> {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return emptySet()
        val raw = prefs.getString(excludedSourcesKey(scopedId), null) ?: return emptySet()
        if (raw.trimStart().startsWith("[")) {
            runCatching {
                return JsonParser.parseString(raw).asJsonArray
                    .mapNotNull { el -> el.takeUnless { it.isJsonNull }?.asString }
                    .filter { it.isNotBlank() }
                    .toSet()
            }
        }
        // Legacy comma-joined format.
        return raw.split(",").filter { it.isNotBlank() }.toSet()
    }

    fun clearSelectionsForPrefix(prefix: String) {
        val scopedPrefix = canonicalSourceScopeId(prefix) ?: return
        val editor = prefs.edit()
        prefs.all.keys.forEach { key ->
            // Clears the remembered pick only. The viewer's exclusions and "source list
            // disabled" choice are deliberate settings and survive (see SourceSelectionStoreTest).
            if (key.startsWith("${KEY_STREAM_PREFIX}$scopedPrefix") ||
                key.startsWith("${KEY_ADDON_PREFIX}$scopedPrefix")
            ) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    fun hasRememberedSelection(playbackId: String): Boolean {
        val scopedId = canonicalSourceScopeId(playbackId) ?: return false
        return !prefs.getString(streamKey(scopedId), null).isNullOrBlank()
            || !prefs.getString(addonPrefKey(scopedId), null).isNullOrBlank()
    }

    fun findPreferredStream(
        playbackId: String,
        streams: List<Stream>,
        exactOnly: Boolean = false
    ): Stream? {
        if (streams.isEmpty()) return null

        val playableStreams = streams.filter(::isPlayableStream)
        if (playableStreams.isEmpty()) return null

        val scopedId = canonicalSourceScopeId(playbackId) ?: return null
        val savedFingerprint = prefs.getString(streamKey(scopedId), null)
        val savedAddon = prefs.getString(addonPrefKey(scopedId), null)

        if (!savedFingerprint.isNullOrBlank()) {
            val exactMatch = playableStreams.firstOrNull { streamFingerprint(it) == savedFingerprint }
            if (exactMatch != null) return exactMatch
        }

        // An addon-only match is a guess (its first source, not the one that played): callers that
        // would let it pre-empt the ranking pass exactOnly.
        if (!exactOnly && !savedAddon.isNullOrBlank()) {
            val addonMatch = playableStreams.firstOrNull { savedAddon in addonTags(it) }
            if (addonMatch != null) return addonMatch
        }

        return null
    }

    private fun streamKey(scopedId: String): String = "${KEY_STREAM_PREFIX}$scopedId"
    private fun addonPrefKey(scopedId: String): String = "${KEY_ADDON_PREFIX}$scopedId"
    private fun sourceListDisabledKey(scopedId: String): String = "${KEY_SOURCE_LIST_DISABLED_PREFIX}$scopedId"
    private fun excludedSourcesKey(scopedId: String): String = "${KEY_EXCLUDED_SOURCES_PREFIX}$scopedId"

    private fun streamFingerprint(stream: Stream): String? {
        val normalizedInfoHash = normalize(stream.infoHash)
        val normalizedUrl = normalize(stream.url)
        val normalizedFileIdx = stream.fileIdx?.toString()
        val normalizedName = normalize(stream.name)
        val normalizedTitle = normalize(stream.title)

        if (
            normalizedInfoHash == null &&
            normalizedUrl == null &&
            normalizedFileIdx == null &&
            normalizedName == null &&
            normalizedTitle == null
        ) {
            return null
        }

        return listOf(
            normalizedInfoHash ?: "",
            normalizedUrl ?: "",
            normalizedFileIdx ?: "",
            normalizedName ?: "",
            normalizedTitle ?: ""
        ).joinToString("|")
    }

    private fun preferredAddonTag(stream: Stream): String? =
        normalize(stream.addonTransportUrl)
            ?: normalize(stream.addonDisplayName)
            ?: legacyAddonTag(stream)

    private fun addonTags(stream: Stream): Set<String> = buildSet {
        normalize(stream.addonTransportUrl)?.let(::add)
        normalize(stream.addonDisplayName)?.let(::add)
        legacyAddonTag(stream)?.let(::add)
    }

    private fun legacyAddonTag(stream: Stream): String? {
        val sourceName = stream.name ?: return null
        if (!sourceName.contains("[") || !sourceName.contains("]")) return null
        return normalize(sourceName.substringAfter("[").substringBefore("]"))
    }

    private fun canonicalSourceScopeId(playbackId: String): String? {
        val normalizedPlaybackId = playbackId.trim().takeIf { it.isNotEmpty() } ?: return null
        val profileId = profileConfigurationManager.getLastActiveProfileId() ?: return null
        return "p$profileId:$normalizedPlaybackId"
    }

    private fun normalize(value: String?): String? {
        if (value == null) return null
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        return trimmed.lowercase(Locale.ROOT)
    }

    private fun isPlayableStream(stream: Stream): Boolean {
        return !stream.url.isNullOrBlank() || !stream.infoHash.isNullOrBlank()
    }

    companion object {
        private const val PREFS_FILE = "source_selection_prefs"
        private const val KEY_STREAM_PREFIX = "stream_"
        private const val KEY_ADDON_PREFIX = "addon_"
        private const val KEY_SOURCE_LIST_DISABLED_PREFIX = "src_list_disabled_"
        private const val KEY_EXCLUDED_SOURCES_PREFIX = "excluded_sources_"
    }
}
