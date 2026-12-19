package com.hereliesaz.illumera.data.remote

import com.hereliesaz.illumera.data.model.trakt.TraktCalendarEntry
import com.hereliesaz.illumera.data.model.trakt.TraktGenre
import com.hereliesaz.illumera.data.model.trakt.TraktListEntry
import com.hereliesaz.illumera.data.model.trakt.TraktMovie
import com.hereliesaz.illumera.data.model.trakt.TraktRatingSummary
import com.hereliesaz.illumera.data.model.trakt.TraktSearchResult
import com.hereliesaz.illumera.data.model.trakt.TraktShow
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Trakt's public endpoints. They need only the client id header (see `TraktPublicInterceptor`),
 * never a token, so everything here works signed out and can never trigger a sign-in refresh.
 * `genres`, `languages` and `countries` are Trakt's standard list filters (comma separated).
 */
interface TraktPublicApiService {

    /** [type]: movies | shows. [list]: trending | anticipated | boxoffice (movies). */
    @GET("{type}/{list}")
    suspend fun entries(
        @Path("type") type: String,
        @Path("list") list: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 40,
        @Query("extended") extended: String? = "full",
        @Query("genres") genres: String? = null,
        @Query("languages") languages: String? = null,
        @Query("countries") countries: String? = null
    ): Response<List<TraktListEntry>>

    /** [list]: recommended | played | watched | collected; [period]: daily | weekly | monthly | yearly | all. */
    @GET("{type}/{list}/{period}")
    suspend fun periodEntries(
        @Path("type") type: String,
        @Path("list") list: String,
        @Path("period") period: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 40,
        @Query("extended") extended: String? = "full",
        @Query("genres") genres: String? = null,
        @Query("languages") languages: String? = null,
        @Query("countries") countries: String? = null
    ): Response<List<TraktListEntry>>

    @GET("movies/popular")
    suspend fun popularMovies(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 40,
        @Query("extended") extended: String? = "full",
        @Query("genres") genres: String? = null,
        @Query("languages") languages: String? = null,
        @Query("countries") countries: String? = null
    ): Response<List<TraktMovie>>

    @GET("shows/popular")
    suspend fun popularShows(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 40,
        @Query("extended") extended: String? = "full",
        @Query("genres") genres: String? = null,
        @Query("languages") languages: String? = null,
        @Query("countries") countries: String? = null
    ): Response<List<TraktShow>>

    @GET("movies/{id}/related")
    suspend fun relatedMovies(
        @Path("id") id: String,
        @Query("limit") limit: Int = 20,
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktMovie>>

    @GET("shows/{id}/related")
    suspend fun relatedShows(
        @Path("id") id: String,
        @Query("limit") limit: Int = 20,
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktShow>>

    /** [type]: movies | shows. [id]: IMDb id, Trakt id or slug. */
    @GET("{type}/{id}/ratings")
    suspend fun ratings(
        @Path("type") type: String,
        @Path("id") id: String
    ): Response<TraktRatingSummary>

    /** [idType]: tmdb | imdb | trakt; [type]: movie | show. Resolves a TMDB id to Trakt ids. */
    @GET("search/{idType}/{id}")
    suspend fun searchById(
        @Path("idType") idType: String,
        @Path("id") id: String,
        @Query("type") type: String
    ): Response<List<TraktSearchResult>>

    /** [types]: `movie,show`. Trakt text search ranked by its own relevance and popularity. */
    @GET("search/{types}")
    suspend fun search(
        @Path("types") types: String,
        @Query("query") query: String,
        @Query("limit") limit: Int = 10,
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktSearchResult>>

    /** [start] is yyyy-MM-dd; [days] at most 33. */
    @GET("calendars/all/shows/{start}/{days}")
    suspend fun calendarShows(
        @Path("start") start: String,
        @Path("days") days: Int,
        @Query("extended") extended: String? = "full"
    ): Response<List<TraktCalendarEntry>>

    @GET("genres/{type}")
    suspend fun genres(@Path("type") type: String): Response<List<TraktGenre>>
}
