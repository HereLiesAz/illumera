package com.hereliesaz.illumera.data.model.trakt

import com.google.gson.annotations.SerializedName

/**
 * One entry of Trakt's wrapped public lists (trending, anticipated, box office, and the
 * recommended / played / watched / collected period lists). Exactly one of [movie] / [show] is set.
 */
data class TraktListEntry(
    val watchers: Int? = null,
    @SerializedName("list_count") val listCount: Int? = null,
    val movie: TraktMovie? = null,
    val show: TraktShow? = null
)

data class TraktEpisodeRef(
    val season: Int? = null,
    val number: Int? = null,
    val title: String? = null
)

/** `/calendars/{my|all}/shows` entry. */
data class TraktCalendarEntry(
    @SerializedName("first_aired") val firstAired: String? = null,
    val episode: TraktEpisodeRef? = null,
    val show: TraktShow? = null
)

/** `/movies|shows/{id}/ratings`. */
data class TraktRatingSummary(
    val rating: Double? = null,
    val votes: Int? = null
)

/** `/search/{id_type}/{id}` entry. */
data class TraktSearchResult(
    val type: String? = null,
    val movie: TraktMovie? = null,
    val show: TraktShow? = null
)

data class TraktGenre(val name: String? = null, val slug: String? = null)
