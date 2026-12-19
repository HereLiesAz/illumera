package com.hereliesaz.illumera.data.model.trakt

import com.google.gson.annotations.SerializedName

/**
 * A single item in the Trakt watchlist response.
 * GET /sync/watchlist returns an array of these.
 */
data class TraktWatchlistItem(
    val rank: Int?,
    val id: Long?,
    @SerializedName("listed_at") val listedAt: String?,
    val type: String,         // "movie" or "show"
    val movie: TraktMovie?,
    val show: TraktShow?
)

data class TraktMovie(
    val title: String?,
    val year: Int?,
    val ids: TraktIds,
    // Present only on `extended=full` responses.
    val genres: List<String>? = null,
    val rating: Double? = null,
    val votes: Int? = null,
    // Minutes; `extended=full` only (playback import converts progress % to a position with it).
    val runtime: Int? = null
)

data class TraktShow(
    val title: String?,
    val year: Int?,
    val ids: TraktIds,
    // Present only on `extended=full` responses.
    val genres: List<String>? = null,
    val rating: Double? = null,
    val votes: Int? = null
)

data class TraktIds(
    val trakt: Int? = null,
    val slug: String? = null,
    val imdb: String? = null,
    val tmdb: Int? = null
)

/**
 * Request body for POST /sync/watchlist and /sync/watchlist/remove.
 */
data class TraktSyncRequest(
    val movies: List<TraktSyncItem>? = null,
    val shows: List<TraktSyncItem>? = null
)

data class TraktSyncItem(
    val ids: TraktIds,
    val seasons: List<TraktSyncSeason>? = null,
    /** ISO-8601; sent to /sync/history so Trakt records when it was really watched. */
    @SerializedName("watched_at") val watchedAt: String? = null,
    /** 1-10; only sent to /sync/ratings. */
    val rating: Int? = null,
    @SerializedName("rated_at") val ratedAt: String? = null
)

data class TraktSyncSeason(
    val number: Int,
    val episodes: List<TraktSyncEpisode>
)

data class TraktSyncEpisode(
    val number: Int,
    @SerializedName("watched_at") val watchedAt: String? = null
)

/**
 * Response from POST /sync/watchlist and /sync/watchlist/remove.
 */
data class TraktSyncResponse(
    val added: TraktSyncCounts?,
    val deleted: TraktSyncCounts?,
    val existing: TraktSyncCounts?,
    @SerializedName("not_found") val notFound: TraktSyncNotFound?
)

data class TraktSyncCounts(
    val movies: Int?,
    val shows: Int?,
    val episodes: Int?
)

data class TraktSyncNotFound(
    val movies: List<Any>?,
    val shows: List<Any>?
)

/**
 * Response from GET /sync/last_activities.
 * We only parse the fields we care about — Trakt returns many more.
 */
data class TraktLastActivities(
    val watchlist: TraktActivityTimestamp?,
    val episodes: TraktActivityTimestamps?,
    val movies: TraktActivityTimestamps?,
    val shows: TraktActivityTimestamps? = null,
    val seasons: TraktActivityTimestamps? = null,
    val lists: TraktActivityTimestamp? = null,
    val recommendations: TraktActivityTimestamp? = null
)

data class TraktActivityTimestamp(
    @SerializedName("updated_at") val updatedAt: String?
)

data class TraktActivityTimestamps(
    @SerializedName("watched_at") val watchedAt: String? = null,
    @SerializedName("paused_at") val pausedAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
    @SerializedName("collected_at") val collectedAt: String? = null,
    @SerializedName("rated_at") val ratedAt: String? = null,
    @SerializedName("hidden_at") val hiddenAt: String? = null
)

/**
 * Response from GET /shows/{id}/progress/watched
 */
data class TraktShowProgress(
    val aired: Int?,
    val completed: Int?,
    @SerializedName("next_episode") val nextEpisode: TraktProgressEpisode?
)

data class TraktProgressEpisode(
    val season: Int,
    val number: Int,
    val title: String?,
    val ids: TraktIds? = null,
    @SerializedName("first_aired") val firstAired: String? = null
)

/**
 * Response from GET /sync/playback — items the user is currently watching.
 */
data class TraktPlaybackItem(
    val id: Long?,
    val progress: Float,          // 0.0–100.0
    val type: String,             // "movie" or "episode"
    @SerializedName("paused_at") val pausedAt: String?,
    val movie: TraktMovie?,
    val show: TraktShow?,
    val episode: TraktPlaybackEpisode?
)

data class TraktPlaybackEpisode(
    val season: Int,
    val number: Int,
    val title: String?,
    val ids: TraktIds? = null,
    // Minutes; `extended=full` only.
    val runtime: Int? = null
)

/**
 * Response from GET /sync/watched/movies
 */
data class TraktWatchedMovie(
    val movie: TraktMovie,
    val plays: Int? = null,
    @SerializedName("last_watched_at") val lastWatchedAt: String?,
    @SerializedName("last_updated_at") val lastUpdatedAt: String? = null,
    @SerializedName("reset_at") val resetAt: String? = null
)

/**
 * Response from GET /sync/watched/shows
 */
data class TraktWatchedShow(
    val show: TraktShow,
    val plays: Int? = null,
    @SerializedName("last_watched_at") val lastWatchedAt: String?,
    @SerializedName("last_updated_at") val lastUpdatedAt: String? = null,
    @SerializedName("reset_at") val resetAt: String? = null,
    val seasons: List<TraktWatchedSeason>?
)

data class TraktWatchedSeason(
    val number: Int,
    val episodes: List<TraktWatchedEpisode>?
)

data class TraktWatchedEpisode(
    val number: Int,
    val plays: Int? = null,
    @SerializedName("last_watched_at") val lastWatchedAt: String?
)

/** One entry of GET /sync/ratings/movies|shows (rating is 1-10). */
data class TraktRatingItem(
    @SerializedName("rated_at") val ratedAt: String?,
    val rating: Int?,
    val type: String?,
    val movie: TraktMovie? = null,
    val show: TraktShow? = null
)

/** One entry of GET /users/hidden/{section}. */
data class TraktHiddenItem(
    @SerializedName("hidden_at") val hiddenAt: String?,
    val type: String?,
    val movie: TraktMovie? = null,
    val show: TraktShow? = null
)

/** One entry of GET /sync/history/{type}. */
data class TraktHistoryItem(
    val id: Long? = null,
    @SerializedName("watched_at") val watchedAt: String?,
    val action: String? = null,
    val type: String? = null,
    val movie: TraktMovie? = null,
    val show: TraktShow? = null
)

/**
 * Response items from GET /sync/collection/movies and /sync/collection/shows.
 * Only the ids matter to us (collection membership).
 */
data class TraktCollectedMovie(
    val movie: TraktMovie?
)

data class TraktCollectedShow(
    val show: TraktShow?
)

/**
 * Request body for POST /scrobble/start, /scrobble/pause, /scrobble/stop.
 */
data class TraktScrobbleRequest(
    val movie: TraktScrobbleMovie? = null,
    val show: TraktScrobbleShow? = null,
    val episode: TraktScrobbleEpisode? = null,
    val progress: Float
)

data class TraktScrobbleMovie(
    val ids: TraktIds
)

data class TraktScrobbleShow(
    val ids: TraktIds
)

data class TraktScrobbleEpisode(
    val season: Int,
    val number: Int
)
