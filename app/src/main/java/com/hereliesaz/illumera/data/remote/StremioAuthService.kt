package com.hereliesaz.illumera.data.remote

import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import okhttp3.MediaType.Companion.toMediaType
import com.hereliesaz.illumera.data.net.guardCleartext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class StremioLoginRequest(
    val type: String = "Login",
    val email: String,
    val password: String,
    val facebook: Boolean = false
)

data class StremioGdprConsent(
    val tos: Boolean = true,
    val privacy: Boolean = true,
    val marketing: Boolean = false,
    val from: String = "illumera"
)

data class StremioRegisterRequest(
    val type: String = "Register",
    val email: String,
    val password: String,
    @SerializedName("gdpr_consent") val gdprConsent: StremioGdprConsent
)

data class StremioAppleCredentials(
    val token: String,
    val sub: String,
    val email: String,
    val name: String = ""
)

data class StremioAppleAuthRequest(
    val type: String = "Apple",
    val token: String,
    val sub: String,
    val email: String,
    val name: String
)

/**
 * One entry in a Stremio "libraryItem" datastore collection — a Continue
 * Watching / library entry. For series, `id`/`name`/`poster` describe the
 * show and `state.videoId` names the current episode (matching this app's
 * own "seriesId:season:episode" scheme when the addon follows Cinemeta
 * conventions). Field names/casing match stremio-core's wire format exactly
 * — see StremioLibrarySyncManager for the mapping to/from local history.
 */
data class StremioLibraryItemState(
    val lastWatched: String? = null,
    val timeWatched: Long = 0,
    val timeOffset: Long = 0,
    val overallTimeWatched: Long = 0,
    val timesWatched: Int = 0,
    val flaggedWatched: Int = 0,
    val duration: Long = 0,
    @SerializedName("video_id") val videoId: String? = null,
    val watched: String? = null,
    val noNotif: Boolean = false
)

data class StremioLibraryItem(
    @SerializedName("_id") val id: String,
    val name: String,
    val type: String,
    val poster: String? = null,
    val posterShape: String? = null,
    val removed: Boolean = false,
    val temp: Boolean = false,
    @SerializedName("_ctime") val ctime: String? = null,
    @SerializedName("_mtime") val mtime: String,
    val state: StremioLibraryItemState = StremioLibraryItemState()
)

data class StremioAddonFlags(val official: Boolean = false, val protected: Boolean = false)

data class StremioAddonDescriptor(
    val manifest: JsonObject,
    val transportUrl: String,
    val flags: StremioAddonFlags = StremioAddonFlags()
)

data class StremioLoginResponse(
    val result: StremioAuthResult?
)

data class StremioAuthResult(
    @SerializedName("authKey") val authKey: String,
    val user: StremioUser? = null
)

/**
 * The `user` field on a login response — its `avatar` is the account's
 * profile picture (a Facebook photo URL, for accounts created via Facebook
 * login), mirroring what stremio-web reads as `profile.auth.user.avatar`.
 */
data class StremioUser(
    @SerializedName("_id") val id: String? = null,
    val email: String? = null,
    val avatar: String? = null
)

data class StremioDataExportResult(
    @SerializedName("exportId") val exportId: String
)

/** Result of a successful [StremioAuthService.login] call. */
data class StremioLoginResult(
    val authKey: String,
    val avatarUrl: String? = null
)

data class StremioAddonCollectionRequest(
    val type: String = "AddonCollectionGet",
    val authKey: String,
    val update: Boolean = true
)

data class StremioAddonCollectionResponse(
    val result: StremioAddonCollectionResult?
)

data class StremioAddonCollectionResult(
    val addons: List<StremioAddonEntry>?
)

data class StremioAddonEntry(
    val transportUrl: String,
    val manifest: StremioAddonManifest?
)

data class StremioAddonManifest(
    val id: String?,
    val name: String?,
    val version: String?,
    val description: String?,
    val logo: String?
)

sealed class StremioAuthError : Exception() {
    data class InvalidCredentials(override val message: String = "Invalid email or password") : StremioAuthError()
    data class NetworkError(
        override val message: String,
        override val cause: Throwable? = null
    ) : StremioAuthError()
    data class UnknownError(override val message: String) : StremioAuthError()
    /** A bounded social-login poll ended before the user finished OAuth; safe to poll again. */
    data class PollWindowExpired(override val message: String) : StremioAuthError()
}

@Singleton
class StremioAuthService @Inject constructor() {

    private val client = OkHttpClient.Builder().guardCleartext().build()
    private val gson = Gson()
    private val jsonMediaType = "application/json".toMediaType()
    
    companion object {
        private const val STREMIO_API_BASE = "https://api.strem.io/api"
        private const val LOGIN_ENDPOINT = "$STREMIO_API_BASE/login"
        private const val REGISTER_ENDPOINT = "$STREMIO_API_BASE/register"
        private const val APPLE_AUTH_ENDPOINT = "$STREMIO_API_BASE/authWithApple"
        private const val GET_USER_ENDPOINT = "$STREMIO_API_BASE/getUser"
        private const val DATA_EXPORT_ENDPOINT = "$STREMIO_API_BASE/dataExport"
        private const val LOGOUT_ENDPOINT = "$STREMIO_API_BASE/logout"
        private const val ADDON_COLLECTION_ENDPOINT = "$STREMIO_API_BASE/addonCollectionGet"
        private const val ADDON_COLLECTION_SET_ENDPOINT = "$STREMIO_API_BASE/addonCollectionSet"
        private const val DATASTORE_META_ENDPOINT = "$STREMIO_API_BASE/datastoreMeta"
        private const val DATASTORE_GET_ENDPOINT = "$STREMIO_API_BASE/datastoreGet"
        private const val DATASTORE_PUT_ENDPOINT = "$STREMIO_API_BASE/datastorePut"
        private const val LIBRARY_COLLECTION = "libraryItem"

        // Stremio-hosted Facebook OAuth handoff (stremio-web's useFacebookLogin flow) —
        // no Facebook App ID of our own is needed since Stremio's own web property
        // does the OAuth dance and hands back an email + one-time login token.
        private const val FB_LOGIN_BASE = "https://www.strem.io/login-fb"
        private const val FB_LOGIN_POLL_BASE = "https://www.strem.io/login-fb-get-acc"
        private const val APPLE_LOGIN_BASE = "https://www.strem.io/login-apple"
        private const val APPLE_LOGIN_POLL_BASE = "https://www.strem.io/login-apple-get-acc"
    }

    /**
     * Throws when a Stremio API body carries {"error": ...}. Stremio reports most
     * failures with HTTP 200, so the status code alone is not enough. An expired or
     * unknown session maps to [StremioAuthError.InvalidCredentials] so callers can
     * prompt for sign-in instead of treating it as a transient network error.
     */
    private fun throwIfApiError(json: JsonObject?, fallbackMessage: String) {
        val errorElement = json?.get("error") ?: return
        if (errorElement.isJsonNull) return
        val apiError = errorElement.takeIf { it.isJsonObject }?.asJsonObject
        val message = apiError?.get("message")?.takeIf { it.isJsonPrimitive }?.asString
            ?: errorElement.takeIf { it.isJsonPrimitive }?.asString
        val code = apiError?.get("code")?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull()
        val lower = message.orEmpty().lowercase()
        // Stremio uses code 1 for "Session does not exist" (expired/invalid authKey).
        if (code == 1 || "session" in lower || "authkey" in lower || "auth key" in lower) {
            throw StremioAuthError.InvalidCredentials(
                message?.takeIf { it.isNotBlank() } ?: "Stremio session expired — sign in again"
            )
        }
        throw StremioAuthError.UnknownError(message?.takeIf { it.isNotBlank() } ?: fallbackMessage)
    }

    private fun postJson(url: String, bodyJson: String): JsonObject {
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()

        return client.newCall(request).execute().use { response ->
            val responseBody = response.body.string()
            if (!response.isSuccessful || responseBody == null) {
                throw StremioAuthError.NetworkError("Server returned ${response.code}")
            }
            JsonParser.parseString(responseBody).asJsonObject
        }
    }

    /**
     * Authenticates with Stremio and returns the authKey plus the account's avatar
     * URL, when it has one (Facebook-created accounts carry their FB photo here).
     * When [facebook] is true, [password] carries the one-time Facebook login token
     * from [pollFacebookLogin] rather than an actual password — this is how
     * Stremio's own web client does it.
     */
    suspend fun login(email: String, password: String, facebook: Boolean = false): StremioLoginResult = withContext(Dispatchers.IO) {
        val requestBody = gson.toJson(StremioLoginRequest(email = email, password = password, facebook = facebook))

        val request = Request.Builder()
            .url(LOGIN_ENDPOINT)
            .post(requestBody.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()

        try {
            val (responseBody, isSuccessful, code) = client.newCall(request).execute().use { response ->
                Triple(response.body.string(), response.isSuccessful, response.code)
            }

            if (!isSuccessful || responseBody == null) {
                throw StremioAuthError.NetworkError("Server returned $code")
            }

            val loginResponse = gson.fromJson(responseBody, StremioLoginResponse::class.java)
            val result = loginResponse.result ?: throw StremioAuthError.InvalidCredentials()

            StremioLoginResult(
                authKey = result.authKey,
                avatarUrl = result.user?.avatar?.takeIf { it.isNotBlank() }
            )
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }
    
    /**
     * Creates a Stremio account using the same Register request and GDPR-consent
     * payload as stremio-core/stremio-web, returning the newly issued auth key.
     */
    suspend fun register(
        email: String,
        password: String,
        marketing: Boolean = false
    ): StremioLoginResult = withContext(Dispatchers.IO) {
        val requestBody = gson.toJson(
            StremioRegisterRequest(
                email = email,
                password = password,
                gdprConsent = StremioGdprConsent(marketing = marketing)
            )
        )
        val request = Request.Builder()
            .url(REGISTER_ENDPOINT)
            .post(requestBody.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val responseBody = response.body.string()
                if (responseBody == null) {
                    throw StremioAuthError.NetworkError("Server returned ${response.code}")
                }

                val json = runCatching { JsonParser.parseString(responseBody).asJsonObject }.getOrNull()
                val apiError = json?.getAsJsonObject("error")
                if (apiError != null) {
                    val message = apiError.get("message")?.asString?.takeIf { it.isNotBlank() }
                        ?: "Could not create Stremio account"
                    throw StremioAuthError.UnknownError(message)
                }
                if (!response.isSuccessful) {
                    throw StremioAuthError.NetworkError("Server returned ${response.code}")
                }

                val registerResponse = gson.fromJson(responseBody, StremioLoginResponse::class.java)
                val result = registerResponse.result
                    ?: throw StremioAuthError.UnknownError("Could not create Stremio account")
                StremioLoginResult(
                    authKey = result.authKey,
                    avatarUrl = result.user?.avatar?.takeIf { it.isNotBlank() }
                )
            }
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /** Fetches the connected Stremio account record. */
    suspend fun getUser(authKey: String): StremioUser = withContext(Dispatchers.IO) {
        try {
            val json = postJson(
                GET_USER_ENDPOINT,
                gson.toJson(mapOf("type" to "GetUser", "authKey" to authKey))
            )
            json.getAsJsonObject("error")?.let { apiError ->
                throw StremioAuthError.UnknownError(
                    apiError.get("message")?.asString?.takeIf { it.isNotBlank() }
                        ?: "Could not load Stremio account"
                )
            }
            val result = json.getAsJsonObject("result")
                ?: throw StremioAuthError.UnknownError("Could not load Stremio account")
            gson.fromJson(result, StremioUser::class.java)
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /**
     * Requests the same user-data export Stremio Web exposes and returns its
     * download URL. The generated export id is encoded as a single path segment.
     */
    suspend fun requestDataExport(authKey: String): String = withContext(Dispatchers.IO) {
        try {
            val json = postJson(
                DATA_EXPORT_ENDPOINT,
                gson.toJson(mapOf("type" to "DataExport", "authKey" to authKey))
            )
            json.getAsJsonObject("error")?.let { apiError ->
                throw StremioAuthError.UnknownError(
                    apiError.get("message")?.asString?.takeIf { it.isNotBlank() }
                        ?: "Could not export Stremio data"
                )
            }
            val result = json.getAsJsonObject("result")
                ?: throw StremioAuthError.UnknownError("Could not export Stremio data")
            val export = gson.fromJson(result, StremioDataExportResult::class.java)
            if (export.exportId.isBlank()) {
                throw StremioAuthError.UnknownError("Stremio returned an empty export id")
            }
            "https://api.strem.io/data-export/${android.net.Uri.encode(export.exportId)}/export.json"
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /**
     * Fetches the user's addon collection using their authKey.
     */
    suspend fun getAddonCollection(authKey: String): List<StremioAddonEntry> = withContext(Dispatchers.IO) {
        val requestBody = gson.toJson(StremioAddonCollectionRequest(authKey = authKey))
        
        val request = Request.Builder()
            .url(ADDON_COLLECTION_ENDPOINT)
            .post(requestBody.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()
        
        try {
            val (responseBody, isSuccessful, code) = client.newCall(request).execute().use { response ->
                Triple(response.body.string(), response.isSuccessful, response.code)
            }

            if (!isSuccessful || responseBody == null) {
                throw StremioAuthError.NetworkError("Failed to fetch addons: $code")
            }
            throwIfApiError(
                runCatching { JsonParser.parseString(responseBody).asJsonObject }.getOrNull(),
                "Could not load Stremio addons"
            )
            
            val collectionResponse = gson.fromJson(responseBody, StremioAddonCollectionResponse::class.java)
            val result = collectionResponse.result
                ?: throw StremioAuthError.UnknownError("Stremio returned a malformed addon collection")
            result.addons
                ?: throw StremioAuthError.UnknownError("Stremio returned a malformed addon collection")
            
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /**
     * Starts a Stremio-hosted Facebook login: returns the URL to show as a QR
     * code / link for the user to open (on their phone, since a TV usually has
     * no browser). Call [pollFacebookLogin] with the returned state afterward.
     */
    fun startFacebookLogin(): Pair<String, String> {
        val state = java.util.UUID.randomUUID().toString().replace("-", "") +
            java.util.UUID.randomUUID().toString().replace("-", "")
        return state to "$FB_LOGIN_BASE/$state"
    }

    /**
     * Polls Stremio's Facebook-login handoff endpoint once per second until the
     * user finishes the Facebook OAuth flow in their browser, or [maxAttempts]
     * is reached. Returns the account email + one-time login token to pass to
     * [login] with `facebook = true`, or null if the user never completed it.
     */
    suspend fun pollFacebookLogin(state: String, maxAttempts: Int = 25): Pair<String, String>? = withContext(Dispatchers.IO) {
        repeat(maxAttempts) {
            delay(1000)
            try {
                val request = Request.Builder().url("$FB_LOGIN_POLL_BASE/$state").get().build()
                val (body, isSuccessful) = client.newCall(request).execute().use { response ->
                    response.body.string() to response.isSuccessful
                }
                if (isSuccessful && body != null) {
                    val json = JsonParser.parseString(body).asJsonObject
                    val user = json.getAsJsonObject("user")
                    val email = user?.get("email")?.asString
                    val token = user?.get("fbLoginToken")?.asString
                    if (!email.isNullOrBlank() && !token.isNullOrBlank()) {
                        return@withContext email to token
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not ready yet / transient — keep polling until maxAttempts.
            }
        }
        null
    }

    /** Starts Stremio's Apple browser handoff and returns state + login URL. */
    fun startAppleLogin(): Pair<String, String> {
        val state = java.util.UUID.randomUUID().toString().replace("-", "") +
            java.util.UUID.randomUUID().toString().replace("-", "")
        return state to "$APPLE_LOGIN_BASE/$state"
    }

    /**
     * Polls Stremio's Apple handoff using the same 2-second/25-attempt cadence
     * as the current Stremio Web client.
     */
    suspend fun pollAppleLogin(
        state: String,
        maxAttempts: Int = 25
    ): StremioAppleCredentials? = withContext(Dispatchers.IO) {
        repeat(maxAttempts) {
            delay(2000)
            try {
                val request = Request.Builder().url("$APPLE_LOGIN_POLL_BASE/$state").get().build()
                client.newCall(request).execute().use { response ->
                    val body = response.body.string()
                    if (response.isSuccessful && body != null) {
                        val user = JsonParser.parseString(body).asJsonObject.getAsJsonObject("user")
                        val token = user?.get("token")?.takeIf { !it.isJsonNull }?.asString
                        val sub = user?.get("sub")?.takeIf { !it.isJsonNull }?.asString
                        val email = user?.get("email")?.takeIf { !it.isJsonNull }?.asString
                        val name = user?.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                        if (!token.isNullOrBlank() && !sub.isNullOrBlank() && !email.isNullOrBlank()) {
                            return@withContext StremioAppleCredentials(token, sub, email, name)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // OAuth is not finished yet / transient response.
            }
        }
        null
    }

    /** Exchanges Stremio's Apple handoff credentials for a normal auth key. */
    suspend fun loginWithApple(credentials: StremioAppleCredentials): StremioLoginResult = withContext(Dispatchers.IO) {
        val requestBody = gson.toJson(
            StremioAppleAuthRequest(
                token = credentials.token,
                sub = credentials.sub,
                email = credentials.email,
                name = credentials.name
            )
        )
        val request = Request.Builder()
            .url(APPLE_AUTH_ENDPOINT)
            .post(requestBody.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val responseBody = response.body.string()
                    ?: throw StremioAuthError.NetworkError("Server returned ${response.code}")
                val json = runCatching { JsonParser.parseString(responseBody).asJsonObject }.getOrNull()
                val apiError = json?.getAsJsonObject("error")
                if (apiError != null) {
                    throw StremioAuthError.UnknownError(
                        apiError.get("message")?.asString?.takeIf { it.isNotBlank() }
                            ?: "Apple login failed"
                    )
                }
                if (!response.isSuccessful) {
                    throw StremioAuthError.NetworkError("Server returned ${response.code}")
                }
                val authResponse = gson.fromJson(responseBody, StremioLoginResponse::class.java)
                val result = authResponse.result
                    ?: throw StremioAuthError.UnknownError("Apple login failed")
                StremioLoginResult(
                    authKey = result.authKey,
                    avatarUrl = result.user?.avatar?.takeIf { it.isNotBlank() }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /**
     * Invalidates the authKey server-side. Best-effort — local credentials
     * should be cleared regardless of whether this succeeds.
     */
    suspend fun logout(authKey: String) = withContext(Dispatchers.IO) {
        try {
            val json = postJson(LOGOUT_ENDPOINT, gson.toJson(mapOf("type" to "Logout", "authKey" to authKey)))
            throwIfApiError(json, "Stremio logout failed")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best-effort: local state is cleared by the caller either way.
        }
        Unit
    }

    /**
     * Cheap manifest of the account's library — id → last-modified (epoch ms)
     * — used to decide what needs pulling vs. pushing before the heavier
     * [datastoreGet]/[datastorePut] calls.
     */
    suspend fun datastoreMeta(authKey: String): Map<String, Long> = withContext(Dispatchers.IO) {
        try {
            val json = postJson(
                DATASTORE_META_ENDPOINT,
                gson.toJson(mapOf("authKey" to authKey, "collection" to LIBRARY_COLLECTION))
            )
            throwIfApiError(json, "Could not read Stremio library")
            val result = json.getAsJsonArray("result") ?: return@withContext emptyMap()
            buildMap {
                for (entry in result) {
                    val pair = entry.asJsonArray
                    if (pair.size() >= 2) put(pair[0].asString, pair[1].asLong)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /** Fetches full library items by id (or all of them when [ids] is empty). */
    suspend fun datastoreGet(authKey: String, ids: List<String>): List<StremioLibraryItem> = withContext(Dispatchers.IO) {
        try {
            val json = postJson(
                DATASTORE_GET_ENDPOINT,
                gson.toJson(
                    mapOf(
                        "authKey" to authKey,
                        "collection" to LIBRARY_COLLECTION,
                        "ids" to ids,
                        "all" to ids.isEmpty()
                    )
                )
            )
            throwIfApiError(json, "Could not read Stremio library items")
            val result = json.getAsJsonArray("result") ?: return@withContext emptyList()
            result.mapNotNull { runCatching { gson.fromJson(it, StremioLibraryItem::class.java) }.getOrNull() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /**
     * Raw JSON of library items by id, exactly as the account stores them, so a push can
     * merge into them and keep fields this app's model doesn't know about.
     */
    suspend fun datastoreGetRaw(authKey: String, ids: List<String>): List<JsonObject> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        try {
            val json = postJson(
                DATASTORE_GET_ENDPOINT,
                gson.toJson(mapOf("authKey" to authKey, "collection" to LIBRARY_COLLECTION, "ids" to ids, "all" to false))
            )
            throwIfApiError(json, "Could not read Stremio library items")
            json.getAsJsonArray("result")?.mapNotNull { it as? JsonObject }.orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }

    /**
     * Pushes local library item changes up to the account. Where [rawBase] holds the account's
     * current JSON for an id, the change is overlaid on it (read-modify-write) so unknown
     * fields survive; nested `state` is merged key by key.
     */
    suspend fun datastorePut(
        authKey: String,
        changes: List<StremioLibraryItem>,
        rawBase: Map<String, JsonObject> = emptyMap()
    ) = withContext(Dispatchers.IO) {
        if (changes.isEmpty()) return@withContext
        try {
            val payload = changes.map { change ->
                val base = rawBase[change.id] ?: return@map gson.toJsonTree(change)
                val merged = base.deepCopy()
                val overlay = gson.toJsonTree(change).asJsonObject
                for ((key, value) in overlay.entrySet()) {
                    val existing = merged.get(key)
                    if (key == "state" && value.isJsonObject && existing != null && existing.isJsonObject) {
                        for ((k, v) in value.asJsonObject.entrySet()) existing.asJsonObject.add(k, v)
                    } else {
                        merged.add(key, value)
                    }
                }
                merged
            }
            val json = postJson(
                DATASTORE_PUT_ENDPOINT,
                gson.toJson(mapOf("authKey" to authKey, "collection" to LIBRARY_COLLECTION, "changes" to payload))
            )
            throwIfApiError(json, "Could not update Stremio library")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
        Unit
    }

    /** Pushes the local addon collection up to the account, replacing it there. */
    suspend fun setAddonCollection(authKey: String, addons: List<StremioAddonDescriptor>) = withContext(Dispatchers.IO) {
        try {
            val json = postJson(
                ADDON_COLLECTION_SET_ENDPOINT,
                gson.toJson(mapOf("type" to "AddonCollectionSet", "authKey" to authKey, "addons" to addons))
            )
            throwIfApiError(json, "Could not update Stremio addons")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
        Unit
    }

    /**
     * Fetches an addon's manifest.json as raw JSON (not the app's trimmed-down
     * [StremioAddonManifest]/`Manifest` models) — [setAddonCollection] needs the
     * full, unmodified manifest so pushing doesn't silently drop fields the
     * account (or other Stremio clients) rely on.
     */
    suspend fun fetchRawManifest(transportUrl: String): JsonObject = withContext(Dispatchers.IO) {
        val url = if (transportUrl.endsWith("manifest.json")) transportUrl else "${transportUrl.trimEnd('/')}/manifest.json"
        val request = Request.Builder().url(url).get().build()
        try {
            val (body, isSuccessful, code) = client.newCall(request).execute().use { response ->
                Triple(response.body.string(), response.isSuccessful, response.code)
            }
            if (!isSuccessful || body == null) {
                throw StremioAuthError.NetworkError("Failed to fetch manifest: $code")
            }
            JsonParser.parseString(body).asJsonObject
        } catch (e: StremioAuthError) {
            throw e
        } catch (e: Exception) {
            throw StremioAuthError.NetworkError(e.message ?: "Network error", e)
        }
    }
}
