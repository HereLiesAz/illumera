package com.hereliesaz.illumera.data.stream

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hereliesaz.illumera.data.model.StreamQuality
import com.hereliesaz.illumera.data.model.stremio.Stream

/**
 * The sort and hard limit chosen at the top of a sources list, remembered across launches.
 * Unlike the preferences in Settings, which only rank, the limit removes what fails it,
 * including sources whose value is unknown.
 */
object SourceView {

    enum class Field(val label: String) { QUALITY("Quality"), SIZE("Size"), SEEDS("Seeds") }

    /** [value] is a [StreamQuality.sortOrder], a size in bytes, or a seed count, as [field] says. */
    data class Limit(val label: String, val value: Long)

    var field by mutableStateOf<Field?>(null)
        private set
    private var moreThanState by mutableStateOf(true)
    private var limitState by mutableStateOf<Limit?>(null)
    private var saved: SharedPreferences? = null

    var moreThan: Boolean
        get() = moreThanState
        set(value) {
            moreThanState = value
            save()
        }
    var limit: Limit?
        get() = limitState
        set(value) {
            limitState = value
            save()
        }

    /** Restores the last choices from [prefs] and keeps later ones there. */
    fun restore(prefs: SharedPreferences) {
        saved = prefs
        field = Field.entries.firstOrNull { it.name == prefs.getString(KEY_FIELD, null) }
        moreThanState = prefs.getBoolean(KEY_MORE_THAN, true)
        val bound = prefs.getLong(KEY_LIMIT, NO_LIMIT)
        limitState = field?.let { by -> limits(by).firstOrNull { it.value == bound } }
    }

    private fun save() {
        saved?.edit()
            ?.putString(KEY_FIELD, field?.name)
            ?.putBoolean(KEY_MORE_THAN, moreThan)
            ?.putLong(KEY_LIMIT, limit?.value ?: NO_LIMIT)
            ?.apply()
    }

    /** A limit belongs to its field, so changing the field drops it. */
    fun sortBy(newField: Field?) {
        if (newField != field) limitState = null
        field = newField
        save()
    }

    fun limits(field: Field): List<Limit> = when (field) {
        Field.QUALITY -> listOf(
            StreamQuality.SD_480P to "480p", StreamQuality.HD_720P to "720p",
            StreamQuality.FHD_1080P to "1080p", StreamQuality.UHD_4K to "4K"
        ).map { Limit(it.second, it.first.sortOrder.toLong()) }
        Field.SIZE -> listOf(1, 2, 3, 5, 10, 20, 40, 80).map { Limit("$it GB", it * GB) }
        Field.SEEDS -> listOf(0, 5, 10, 25, 50, 100, 500).map { Limit("$it", it.toLong()) }
    }

    private fun valueOf(stream: Stream, field: Field): Long? {
        val info = StreamParser.parse(stream)
        return when (field) {
            Field.QUALITY -> info.quality.takeIf { it != StreamQuality.UNKNOWN }?.sortOrder?.toLong()
            Field.SIZE -> info.sizeBytes
            Field.SEEDS -> info.seeds?.toLong()
        }
    }

    /** Whether [stream] is inside the limit. "<" and ">" are strict. */
    fun passes(stream: Stream): Boolean {
        val by = field ?: return true
        val bound = limit ?: return true
        val value = valueOf(stream, by) ?: return false
        return if (moreThan) value > bound.value else value < bound.value
    }

    /** [streams] highest first by the chosen field, unknowns last; unchanged when none is chosen. */
    fun order(streams: List<Stream>): List<Stream> {
        val by = field ?: return streams
        return streams.map { it to (valueOf(it, by) ?: -1L) }.sortedByDescending { it.second }.map { it.first }
    }

    fun apply(streams: List<Stream>): List<Stream> = order(streams.filter(::passes))

    private const val GB = 1024L * 1024 * 1024
    private const val KEY_FIELD = "field"
    private const val KEY_MORE_THAN = "more_than"
    private const val KEY_LIMIT = "limit"
    private const val NO_LIMIT = -1L
}
