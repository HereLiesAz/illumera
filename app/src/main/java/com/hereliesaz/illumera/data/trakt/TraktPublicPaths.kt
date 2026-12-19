package com.hereliesaz.illumera.data.trakt

import com.hereliesaz.illumera.BuildConfig
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Which Trakt requests are public (client id only, no user). Used by [TraktAuthInterceptor] so a
 * public call made through the authenticated client never carries a token, never triggers a
 * refresh on 401 and so can never raise the "sign-in expired" state.
 */
object TraktPublicPaths {
    private val ROOT_LISTS = setOf("trending", "popular", "anticipated", "boxoffice", "updates")
    private val PERIOD_LISTS = setOf("recommended", "played", "watched", "collected")
    private val ITEM_PUBLIC = setOf(
        "related", "ratings", "people", "stats", "translations", "aliases", "releases", "watching", "comments"
    )

    fun isPublic(request: Request): Boolean {
        if (request.method != "GET") return false
        val s = request.url.pathSegments.filter { it.isNotEmpty() }
        if (s.isEmpty()) return false
        return when (s[0]) {
            "genres", "search", "languages", "countries", "certifications" -> true
            "people" -> true
            "calendars" -> s.getOrNull(1) == "all"
            "movies", "shows" -> when {
                s.size == 2 && s[1] in ROOT_LISTS -> true
                s.size in 2..3 && s[1] in PERIOD_LISTS -> true
                s.size >= 3 && s[2] in ITEM_PUBLIC -> true
                s.size == 2 -> true // title summary
                else -> false // progress, collection_progress, anything user-bound
            }
            else -> false
        }
    }
}

/** Adds only the client id headers; used by the signed-out-capable public Trakt client. */
object TraktPublicInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(withPublicHeaders(chain.request()))
}

internal fun withPublicHeaders(original: Request): Request = original.newBuilder()
    .header("Content-Type", "application/json")
    .header("trakt-api-version", "2")
    .header("trakt-api-key", BuildConfig.TRAKT_CLIENT_ID)
    .header("User-Agent", "Lumera/${BuildConfig.VERSION_NAME}")
    .removeHeader("Authorization")
    .build()
