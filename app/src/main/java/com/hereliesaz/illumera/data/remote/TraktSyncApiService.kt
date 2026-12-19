package com.hereliesaz.illumera.data.remote

import com.hereliesaz.illumera.data.model.trakt.TraktCollectedMovie
import com.hereliesaz.illumera.data.model.trakt.TraktCollectedShow
import com.hereliesaz.illumera.data.model.trakt.TraktHiddenItem
import com.hereliesaz.illumera.data.model.trakt.TraktHistoryItem
import com.hereliesaz.illumera.data.model.trakt.TraktLastActivities
import com.hereliesaz.illumera.data.model.trakt.TraktRatingItem
import com.hereliesaz.illumera.data.model.trakt.TraktMovie
import com.hereliesaz.illumera.data.model.trakt.TraktPlaybackItem
import com.hereliesaz.illumera.data.model.trakt.TraktShow
import com.hereliesaz.illumera.data.model.trakt.TraktShowProgress
import com.hereliesaz.illumera.data.model.trakt.TraktScrobbleRequest
import com.hereliesaz.illumera.data.model.trakt.TraktSyncRequest
import com.hereliesaz.illumera.data.model.trakt.TraktSyncResponse
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedMovie
import com.hereliesaz.illumera.data.model.trakt.TraktWatchedShow
import com.hereliesaz.illumera.data.model.trakt.TraktWatchlistItem
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface TraktSyncApiService {

    // ── Activity ──

    @GET("sync/last_activities")
    suspend fun getLastActivities(): Response<TraktLastActivities>

    // ── Personalized recommendations ──

    @GET("recommendations/movies")
    suspend fun getMovieRecommendations(
        @Query("limit") limit: Int = 30,
        @Query("ignore_collected") ignoreCollected: Boolean = true,
        @Query("ignore_watchlisted") ignoreWatchlisted: Boolean = true,
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktMovie>>

    @GET("recommendations/shows")
    suspend fun getShowRecommendations(
        @Query("limit") limit: Int = 30,
        @Query("ignore_collected") ignoreCollected: Boolean = true,
        @Query("ignore_watchlisted") ignoreWatchlisted: Boolean = true,
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktShow>>

    // ── Hidden items (Trakt "hide from recommendations / calendar / progress", dropped shows) ──

    /** [section]: recommendations | dropped | calendar | progress_watched. [type]: movie | show. */
    @GET("users/hidden/{section}")
    suspend fun getHidden(
        @Path("section") section: String,
        @Query("type") type: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100
    ): Response<List<TraktHiddenItem>>

    // ── Ratings ──

    @GET("sync/ratings/movies")
    suspend fun getMovieRatings(
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktRatingItem>>

    @GET("sync/ratings/shows")
    suspend fun getShowRatings(
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktRatingItem>>

    @POST("sync/ratings")
    suspend fun addRatings(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    @POST("sync/ratings/remove")
    suspend fun removeRatings(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    // ── Paged watch history (when each title was watched) ──

    /** [type]: movies | episodes (episode items carry their show). Newest first. */
    @GET("sync/history/{type}")
    suspend fun getHistory(
        @Path("type") type: String,
        @Query("start_at") startAt: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100
    ): Response<List<TraktHistoryItem>>

    // ── Related titles (public; no user context needed) ──

    @GET("movies/{id}/related")
    suspend fun getRelatedMovies(
        @Path("id") id: String,
        @Query("limit") limit: Int = 20
    ): Response<List<TraktMovie>>

    @GET("shows/{id}/related")
    suspend fun getRelatedShows(
        @Path("id") id: String,
        @Query("limit") limit: Int = 20
    ): Response<List<TraktShow>>

    // ── Calendar (the account's shows; signed-out callers use TraktPublicRepository.calendarShows) ──

    /** [start] is yyyy-MM-dd; [days] at most 33. */
    @GET("calendars/my/shows/{start}/{days}")
    suspend fun getMyCalendarShows(
        @Path("start") start: String,
        @Path("days") days: Int
    ): Response<List<com.hereliesaz.illumera.data.model.trakt.TraktCalendarEntry>>

    // ── Watchlist ──

    @GET("sync/watchlist")
    suspend fun getWatchlist(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100
    ): Response<List<TraktWatchlistItem>>

    @POST("sync/watchlist")
    suspend fun addToWatchlist(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    @POST("sync/watchlist/remove")
    suspend fun removeFromWatchlist(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    // ── Collection / Trakt Library ──

    @GET("sync/collection/movies")
    suspend fun getCollectionMovies(): Response<List<TraktCollectedMovie>>

    @GET("sync/collection/shows")
    suspend fun getCollectionShows(): Response<List<TraktCollectedShow>>

    @POST("sync/collection")
    suspend fun addToCollection(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    @POST("sync/collection/remove")
    suspend fun removeFromCollection(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    // ── Hidden items (write side). Section "recommendations" only: hides a title from Trakt's
    // personalised recommendations and nothing else (see TraktIntegration.setHiddenFromRecommendations).

    @POST("users/hidden/{section}")
    suspend fun addHiddenItems(
        @Path("section") section: String,
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    @POST("users/hidden/{section}/remove")
    suspend fun removeHiddenItems(
        @Path("section") section: String,
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    // ── Playback Progress (Continue Watching) ──

    @GET("sync/playback")
    suspend fun getPlaybackProgress(
        // `full` adds the runtime that turns Trakt's percentage into a resume position.
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktPlaybackItem>>

    @DELETE("sync/playback/{id}")
    suspend fun deletePlaybackItem(
        @Path("id") playbackId: Long
    ): Response<Unit>

    // ── Watched History ──

    @GET("sync/watched/movies")
    suspend fun getWatchedMovies(): Response<List<TraktWatchedMovie>>

    @GET("sync/watched/shows")
    suspend fun getWatchedShows(): Response<List<TraktWatchedShow>>

    @GET("shows/{id}/progress/watched")
    suspend fun getShowProgress(
        @Path("id") showId: String
    ): Response<TraktShowProgress>

    @POST("sync/history")
    suspend fun addToHistory(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    @POST("sync/history/remove")
    suspend fun removeFromHistory(
        @Body body: TraktSyncRequest
    ): Response<TraktSyncResponse>

    // ── Scrobble ──

    @POST("scrobble/start")
    suspend fun scrobbleStart(
        @Body body: TraktScrobbleRequest
    ): Response<okhttp3.ResponseBody>

    @POST("scrobble/pause")
    suspend fun scrobblePause(
        @Body body: TraktScrobbleRequest
    ): Response<okhttp3.ResponseBody>

    @POST("scrobble/stop")
    suspend fun scrobbleStop(
        @Body body: TraktScrobbleRequest
    ): Response<okhttp3.ResponseBody>
}
