package com.hereliesaz.illumera.data.model.stremio

import androidx.compose.runtime.Immutable
import com.google.gson.annotations.SerializedName

@Immutable
data class MetaResponse(
    val meta: MetaItem
)

@Immutable
data class MetaItem(
    val id: String = "",
    val type: String = "", // "movie", "series"
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val genres: List<String>? = null,
    val videos: List<MetaVideo>? = null,
    @Transient val progress: Float = 0f, // Watch progress (0.0–1.0), used by Continue Watching
    @Transient val addonBaseUrl: String? = null, // Origin addon URL, used for preferred meta resolution
    @Transient val hasNewEpisode: Boolean = false // True when a next-up episode recently aired
)

@Immutable
data class MetaVideo(
    val id: String = "",

    @SerializedName(value = "title", alternate = ["name"])
    val title: String = "Episode",

    val released: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
    val season: Int = 0,
    val episode: Int = 0
)


@Immutable
data class CatalogResponse(
    val metas: List<MetaItem>? = null,
    val hasMore: Boolean? = null
)

/**
 * Gson writes a JSON `null` straight into a non-null Kotlin field, so an addon's video with
 * `"id": null` or `"title": null` becomes a [MetaVideo] that throws on `hashCode()` (the crash
 * behind #422 when Details keyed `remember` on the list). Drops videos with no id or no
 * object at all, and gives a nameless one the default title.
 */
fun MetaItem.withCleanVideos(): MetaItem {
    val raw: List<MetaVideo?> = videos ?: return this
    val clean = raw.mapNotNull { v ->
        if (v == null || (v.id as String?) == null) null
        else if ((v.title as String?) == null) v.copy(title = "Episode") else v
    }
    return copy(videos = clean)
}
