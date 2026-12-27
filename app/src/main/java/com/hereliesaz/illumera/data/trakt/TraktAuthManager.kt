// androidx.security-crypto (EncryptedSharedPreferences, MasterKey) is deprecated without a
// replacement; migrating would make stored credentials unreadable, so its use stays.
@file:Suppress("DEPRECATION")

package com.hereliesaz.illumera.data.trakt

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.hereliesaz.illumera.BuildConfig
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.trakt.TraktDeviceCodeResponse
import com.hereliesaz.illumera.data.model.trakt.TraktTokenResponse
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.profile.ProfileMutationCoordinator
import com.hereliesaz.illumera.data.remote.TraktApiService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed class DeviceAuthState {
    data object Idle : DeviceAuthState()
    data class WaitingForUser(val userCode: String, val verificationUrl: String) : DeviceAuthState()
    data object Success : DeviceAuthState()
    data class Error(val message: String) : DeviceAuthState()
    data object Expired : DeviceAuthState()
    /** This build has no Trakt Client ID baked in (see ci/README.md — Trakt now
     *  gates even registering a developer app behind Trakt VIP). Distinct from
     *  [Error] so the UI can point users at the free alternative (syncing the
     *  official Trakt catalogs via a connected Stremio account) instead of
     *  just offering a pointless "Retry". */
    data object NotConfigured : DeviceAuthState()
}

@Singleton
class TraktAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val traktApi: TraktApiService,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val profileMutationCoordinator: ProfileMutationCoordinator,
    private val dao: AddonDao,
    private val watchlistPendingStore: TraktWatchlistPendingStore,
    // Trakt-derived recommendation signals and queued ratings go with the connection.
    private val signalStore: com.hereliesaz.illumera.data.recommend.TraktSignalStore,
    private val ratingOutbox: TraktRatingOutbox
) {
    companion object {
        private const val TAG = "TraktAuthManager"
        private const val PREFS_NAME = "trakt_auth"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"

        /** Bounds on how long a rate-limited refresh waits, and the wait when Trakt names none. */
        private const val MIN_REFRESH_BACKOFF_SEC = 60L
        private const val DEFAULT_REFRESH_BACKOFF_SEC = 300L
        private const val MAX_REFRESH_BACKOFF_SEC = 3_600L

        /**
         * Refreshes in flight, keyed by the refresh-token VALUE and shared by every profile and
         * manager in the process. Forked profiles hold the same token, and Trakt rotates it on
         * use, so two parallel refreshes with it would burn it and strand one profile.
         */
        private val inFlightRefreshes = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<String?>>()
    }

    /** Test hook: plain prefs standing in for the encrypted file. */
    @Volatile internal var prefsOverride: SharedPreferences? = null

    /** Test hook: the clock behind the refresh backoff. */
    internal var nowMs: () -> Long = System::currentTimeMillis

    /**
     * Refresh token → when it may be spent again after a 429. An expired token makes every
     * request try a refresh, so without this the refusals keep the rate limit from ever lifting.
     */
    private val refreshBlockedUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val prefs: SharedPreferences? get() = prefsOverride ?: encryptedPrefs

    private val encryptedPrefs: SharedPreferences? by lazy {
        try {
            createEncryptedPrefs()
        } catch (e: Exception) {
            // Corrupted file or key mismatch: drop only Trakt's own prefs file (never the
            // shared master key, which other integrations also use) and try again.
            com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Trakt secure prefs corrupted, resetting", e)
            clearCorruptedPrefs()
            try {
                createEncryptedPrefs()
            } catch (e2: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Trakt secure storage unavailable", e2)
                null
            }
        }
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun clearCorruptedPrefs() {
        val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        File(prefsDir, "$PREFS_NAME.xml").delete()
        File(prefsDir, "$PREFS_NAME.xml.bak").delete()
    }

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private val _reauthRequired = MutableStateFlow(false)
    /**
     * True when Trakt rejected the refresh token (revoked or expired): tokens were cleared and the
     * user must connect again. Cleared by a successful connect, a refresh or an explicit disconnect.
     */
    val reauthRequired: StateFlow<Boolean> = _reauthRequired

    private val _authState = MutableStateFlow<DeviceAuthState>(DeviceAuthState.Idle)
    val authState: StateFlow<DeviceAuthState> = _authState

    // Owns the device-auth polling loop so it can be cancelled on retry/dismiss
    // instead of racing a new attempt against an abandoned one.
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var deviceAuthJob: Job? = null

    private fun activeProfileId(): Int? = profileConfigurationManager.getLastActiveProfileId()

    private fun profileKey(key: String, profileId: Int) = "${key}_$profileId"

    // The tokens are decrypted through the Android Keystore, which can stall for seconds, and
    // this is built on the caller's thread (often main, during composition). The first read
    // therefore runs on IO (ANR report #379); isConnected turns true once it finishes.
    init {
        managerScope.launch {
            try {
                migrateGlobalTokensToProfile()
                _isConnected.value = getAccessToken() != null
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Couldn't read Trakt tokens", e)
                _isConnected.value = false
            }
        }
    }

    /**
     * One-time migration: move tokens saved without a profile suffix to the active profile.
     * If no profile is active yet, leave the legacy keys untouched and retry on login.
     */
    private fun migrateGlobalTokensToProfile() {
        val profileId = activeProfileId() ?: return
        val prefs = this.prefs ?: return
        val globalToken = prefs.getString(KEY_ACCESS_TOKEN, null) ?: return
        val globalRefresh = prefs.getString(KEY_REFRESH_TOKEN, null)
        val globalExpiry = prefs.getLong(KEY_EXPIRES_AT, 0L)

        prefs.edit()
            .putString(profileKey(KEY_ACCESS_TOKEN, profileId), globalToken)
            .apply {
                if (globalRefresh != null) {
                    putString(profileKey(KEY_REFRESH_TOKEN, profileId), globalRefresh)
                }
                putLong(profileKey(KEY_EXPIRES_AT, profileId), globalExpiry)
            }
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .apply()

        Log.i(TAG, "Migrated Trakt tokens to profile $profileId")
    }

    /** Refresh connection state for the current profile (call after profile switch). */
    fun refreshConnectionState() {
        migrateGlobalTokensToProfile()
        needsRefresh = false
        _reauthRequired.value = false // belongs to the profile that hit it; a switch starts clean
        _isConnected.value = getAccessToken() != null
    }

    /**
     * Signing in merges the local watchlist into Trakt's. Saving the tokens starts a sync at
     * once, and that sync deletes local items Trakt lacks, so every local item is queued as a
     * pending add first: the sync pushes them instead of deleting them.
     */
    private suspend fun markLocalWatchlistForMerge(profileId: Int) {
        try {
            dao.getWatchlistOnce(profileId)
                .filter { traktIdsFor(it.id) != null }
                .forEach { watchlistPendingStore.mark(profileId, it.id, it.type, TraktWatchlistPendingStore.Op.ADD) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.w(TAG, "Couldn't queue the local watchlist for Trakt", e)
        }
    }

    // ── Token Storage (per-profile) ──

    private suspend fun saveTokens(response: TraktTokenResponse, profileId: Int): Boolean {
        val prefs = this.prefs ?: return false
        return profileMutationCoordinator.withExistingProfile(profileId) {
            prefs.edit()
                .putString(profileKey(KEY_ACCESS_TOKEN, profileId), response.accessToken)
                .putString(profileKey(KEY_REFRESH_TOKEN, profileId), response.refreshToken)
                .putLong(profileKey(KEY_EXPIRES_AT, profileId), response.createdAt + response.expiresIn)
                .apply()
            if (activeProfileId() == profileId) {
                _isConnected.value = true
                _reauthRequired.value = false
            }
            true
        } == true
    }

    fun getAccessToken(): String? {
        val profileId = activeProfileId()
        if (profileId == null) {
            needsRefresh = false
            return null
        }
        return getAccessToken(profileId)
    }

    private fun getAccessToken(profileId: Int): String? {
        val prefs = this.prefs ?: return null
        val token = prefs.getString(profileKey(KEY_ACCESS_TOKEN, profileId), null)
        if (token == null) {
            if (activeProfileId() == profileId) needsRefresh = false
            return null
        }
        // Proactive expiry check: flag as needing refresh if within 60 seconds of expiry
        val expiresAt = prefs.getLong(profileKey(KEY_EXPIRES_AT, profileId), 0L)
        if (activeProfileId() == profileId) {
            needsRefresh = expiresAt > 0 && System.currentTimeMillis() / 1000 >= expiresAt - 60
            if (needsRefresh) {
                Log.d(TAG, "Token expired or expiring soon, needs refresh")
            }
        }
        return token
    }

    /** True if the token is expired or about to expire. Checked by the interceptor. */
    @Volatile var needsRefresh = false
        private set

    private fun getRefreshToken(profileId: Int): String? =
        prefs?.getString(profileKey(KEY_REFRESH_TOKEN, profileId), null)

    private fun clearTokens(profileId: Int?) {
        if (profileId != null) {
            prefs?.edit()
                ?.remove(profileKey(KEY_ACCESS_TOKEN, profileId))
                ?.remove(profileKey(KEY_REFRESH_TOKEN, profileId))
                ?.remove(profileKey(KEY_EXPIRES_AT, profileId))
                ?.apply()
        }
        if (profileId == null || activeProfileId() == profileId) {
            _isConnected.value = false
            needsRefresh = false
        }
    }

    /** Erases what Trakt contributed to recommendations (ratings, hidden, history dates) and queued rating writes. */
    private fun wipeTraktSignals(profileId: Int) {
        runCatching { signalStore.clearTrakt(profileId) }
        runCatching { ratingOutbox.clearProfile(profileId) }
    }

    /** Clear tokens for a specific profile (e.g., when deleting the profile). */
    fun clearTokensForProfile(profileId: Int) {
        wipeTraktSignals(profileId)
        prefs?.edit()
            ?.remove(profileKey(KEY_ACCESS_TOKEN, profileId))
            ?.remove(profileKey(KEY_REFRESH_TOKEN, profileId))
            ?.remove(profileKey(KEY_EXPIRES_AT, profileId))
            ?.apply()
        if (activeProfileId() == profileId) {
            _isConnected.value = false
            needsRefresh = false
        }
    }

    /**
     * Copies one profile's Trakt tokens to another (profile fork). Both profiles then hold the
     * same refresh token; [refreshAccessToken] and [disconnect] account for that. Returns false
     * if secure storage is unavailable. A source with no tokens clears the target's entry.
     */
    fun copyTokensBetweenProfiles(sourceProfileId: Int, targetProfileId: Int): Boolean {
        val prefs = this.prefs ?: return false
        val access = prefs.getString(profileKey(KEY_ACCESS_TOKEN, sourceProfileId), null)
        val refresh = prefs.getString(profileKey(KEY_REFRESH_TOKEN, sourceProfileId), null)
        val expiresAt = prefs.getLong(profileKey(KEY_EXPIRES_AT, sourceProfileId), 0L)
        val editor = prefs.edit()
        if (access == null) {
            editor.remove(profileKey(KEY_ACCESS_TOKEN, targetProfileId))
                .remove(profileKey(KEY_REFRESH_TOKEN, targetProfileId))
                .remove(profileKey(KEY_EXPIRES_AT, targetProfileId))
        } else {
            editor.putString(profileKey(KEY_ACCESS_TOKEN, targetProfileId), access)
                .putLong(profileKey(KEY_EXPIRES_AT, targetProfileId), expiresAt)
            if (refresh != null) editor.putString(profileKey(KEY_REFRESH_TOKEN, targetProfileId), refresh)
            else editor.remove(profileKey(KEY_REFRESH_TOKEN, targetProfileId))
        }
        editor.apply()
        return true
    }

    /** True when [profileId] has Trakt tokens stored. */
    fun hasTokensForProfile(profileId: Int): Boolean =
        prefs?.getString(profileKey(KEY_ACCESS_TOKEN, profileId), null) != null

    /**
     * Profile ids other than [exceptProfileId] whose entry for [key] equals [value]. Forked
     * profiles share a token pair, so a rotation or revocation must account for them.
     */
    private fun otherProfilesHolding(key: String, value: String, exceptProfileId: Int): List<Int> {
        val prefix = "${key}_"
        return prefs?.all.orEmpty().mapNotNull { (k, v) ->
            if (v == value && k.startsWith(prefix)) k.removePrefix(prefix).toIntOrNull() else null
        }.filter { it != exceptProfileId }
    }

    /**
     * Trakt rotates the refresh token on every refresh, which invalidates the consumed one for
     * every profile that copied it. Hand the new pair to all of them.
     */
    private fun propagateRotatedTokens(consumedRefreshToken: String, response: TraktTokenResponse, exceptProfileId: Int) {
        val prefs = this.prefs ?: return
        val holders = otherProfilesHolding(KEY_REFRESH_TOKEN, consumedRefreshToken, exceptProfileId)
        if (holders.isEmpty()) return
        val editor = prefs.edit()
        holders.forEach { id ->
            editor.putString(profileKey(KEY_ACCESS_TOKEN, id), response.accessToken)
                .putString(profileKey(KEY_REFRESH_TOKEN, id), response.refreshToken)
                .putLong(profileKey(KEY_EXPIRES_AT, id), response.createdAt + response.expiresIn)
        }
        editor.apply()
    }

    // ── Device Code Auth Flow ──

    fun startDeviceAuth() {
        // Capture the profile before any network work begins. A device-code attempt must
        // never finish into whichever profile happens to be active minutes later.
        val profileId = activeProfileId()
        if (profileId == null) {
            _authState.value = DeviceAuthState.Error("No active profile")
            return
        }

        // Cancel any still-running poll from a previous attempt (e.g. the user
        // dismissed the dialog and tapped Connect again) so it can't complete
        // later and silently overwrite this attempt's result.
        deviceAuthJob?.cancel()
        deviceAuthJob = managerScope.launch {
            _authState.value = DeviceAuthState.Idle
            if (BuildConfig.TRAKT_CLIENT_ID.isBlank()) {
                _authState.value = DeviceAuthState.NotConfigured
                return@launch
            }
            try {
                val response = traktApi.getDeviceCode(
                    mapOf("client_id" to BuildConfig.TRAKT_CLIENT_ID)
                )
                val body = response.body()
                if (!response.isSuccessful || body == null) {
                    _authState.value = DeviceAuthState.Error(
                        "Failed to get device code (HTTP ${response.code()})"
                    )
                    return@launch
                }

                _authState.value = DeviceAuthState.WaitingForUser(
                    userCode = body.userCode,
                    verificationUrl = body.verificationUrl
                )

                pollForToken(body, profileId)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // Superseded by a newer attempt; it owns the auth state now.
                throw cancelled
            } catch (e: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Device auth failed", e)
                _authState.value = DeviceAuthState.Error(e.message ?: "Unknown error")
            }
        }
    }

    private suspend fun pollForToken(deviceCode: TraktDeviceCodeResponse, profileId: Int) {
        val deadline = System.currentTimeMillis() + (deviceCode.expiresIn * 1000L)
        var interval = deviceCode.interval * 1000L

        while (System.currentTimeMillis() < deadline) {
            if (activeProfileId() != profileId) {
                _authState.value = DeviceAuthState.Idle
                return
            }
            delay(interval)

            try {
                val response = traktApi.pollToken(
                    mapOf(
                        "code" to deviceCode.deviceCode,
                        "client_id" to BuildConfig.TRAKT_CLIENT_ID,
                        "client_secret" to BuildConfig.TRAKT_CLIENT_SECRET
                    )
                )

                when (response.code()) {
                    200 -> {
                        val tokenBody = response.body()
                        if (tokenBody != null) {
                            markLocalWatchlistForMerge(profileId)
                            if (!saveTokens(tokenBody, profileId)) {
                                _authState.value = DeviceAuthState.Idle
                                return
                            }
                            if (activeProfileId() != profileId) {
                                _authState.value = DeviceAuthState.Idle
                                return
                            }
                            _authState.value = DeviceAuthState.Success
                            return
                        }
                    }
                    400 -> { /* Pending — keep polling */ }
                    404 -> { _authState.value = DeviceAuthState.Error("Invalid device code"); return }
                    409 -> { _authState.value = DeviceAuthState.Error("Code already used"); return }
                    410 -> { _authState.value = DeviceAuthState.Expired; return }
                    418 -> { _authState.value = DeviceAuthState.Error("Authorization denied"); return }
                    429 -> { interval += 1000L }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w(TAG, "Poll attempt failed: ${e.message}")
            }
        }

        _authState.value = DeviceAuthState.Expired
    }

    // ── Token Refresh ──

    /**
     * Refresh the access token using the stored refresh token.
     * Returns the new access token, or null if refresh failed.
     * Called by TraktAuthInterceptor on 401 responses.
     */
    suspend fun refreshAccessToken(): String? {
        val profileId = activeProfileId() ?: return null
        val refreshToken = getRefreshToken(profileId) ?: return null
        if (nowMs() < (refreshBlockedUntilMs[refreshToken] ?: 0L)) return null
        val mine = CompletableDeferred<String?>()
        val running = inFlightRefreshes.putIfAbsent(refreshToken, mine)
        // Another profile (or request) is already spending this refresh token: wait for its
        // result; rotation hands the new pair to every holder (see propagateRotatedTokens).
        if (running != null) {
            val shared = running.await()
            if (shared != null) return shared
            // The leader may have returned null only because the UI moved to another profile
            // while it ran. If rotation then handed this profile a new pair, use it.
            val stored = getRefreshToken(profileId)
            return if (stored != null && stored != refreshToken) getAccessToken(profileId) else null
        }
        return try {
            val result = refreshWith(profileId, refreshToken)
            mine.complete(result)
            result
        } catch (t: Throwable) {
            mine.complete(null)
            throw t
        } finally {
            inFlightRefreshes.remove(refreshToken, mine)
        }
    }

    private suspend fun refreshWith(profileId: Int, refreshToken: String): String? {
        // A sibling profile may have spent this token between the caller's read and now.
        val current = getRefreshToken(profileId)
        if (current != null && current != refreshToken) return getAccessToken(profileId)
        return try {
            val response = traktApi.refreshToken(
                mapOf(
                    "refresh_token" to refreshToken,
                    "client_id" to BuildConfig.TRAKT_CLIENT_ID,
                    "client_secret" to BuildConfig.TRAKT_CLIENT_SECRET,
                    "redirect_uri" to "urn:ietf:wg:oauth:2.0:oob",
                    "grant_type" to "refresh_token"
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null) {
                // A successful OAuth refresh may rotate the refresh token. Persist the
                // replacement pair to the initiating profile even if the UI switched
                // profiles while the request was in flight, otherwise that profile can
                // be permanently stranded with a consumed refresh token.
                if (!saveTokens(body, profileId)) return null
                propagateRotatedTokens(refreshToken, body, profileId)
                if (activeProfileId() != profileId) return null
                needsRefresh = false
                _reauthRequired.value = false
                Log.i(TAG, "Token refreshed successfully")
                body.accessToken
            } else {
                Log.w(TAG, "Token refresh failed: ${response.code()}")
                if (response.code() == 429) {
                    val waitSec = response.headers()["Retry-After"]?.trim()?.toLongOrNull()
                        ?.coerceIn(MIN_REFRESH_BACKOFF_SEC, MAX_REFRESH_BACKOFF_SEC)
                        ?: DEFAULT_REFRESH_BACKOFF_SEC
                    refreshBlockedUntilMs[refreshToken] = nowMs() + waitSec * 1000L
                }
                // Trakt answers an invalid/revoked refresh token with 400 invalid_grant.
                val invalidGrant = response.code() == 400 &&
                    runCatching { response.errorBody()?.string() }.getOrNull()
                        ?.contains("invalid_grant") == true
                val stored = getRefreshToken(profileId)
                if (stored != null && stored != refreshToken) {
                    // A forked sibling already rotated the shared token and handed us the new
                    // pair: the one we sent is merely consumed, not revoked. Keep the session.
                    return getAccessToken(profileId)
                }
                if (response.code() == 401 || response.code() == 403 || invalidGrant) {
                    // Refresh token is also invalid — user needs to re-authenticate
                    clearTokens(profileId)
                    if (activeProfileId() == profileId) _reauthRequired.value = true
                }
                null
            }
        } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Token refresh error", e)
            null
        }
    }

    // ── Disconnect ──

    suspend fun disconnect() {
        val profileId = activeProfileId()
        val token = profileId?.let(::getAccessToken)
        // A forked profile holds the same tokens; revoking them would sign it out too.
        val sharedWithOtherProfile = profileId != null && token != null &&
            otherProfilesHolding(KEY_ACCESS_TOKEN, token, profileId).isNotEmpty()
        if (token != null && !sharedWithOtherProfile) {
            try {
                traktApi.revokeToken(
                    mapOf(
                        "token" to token,
                        "client_id" to BuildConfig.TRAKT_CLIENT_ID,
                        "client_secret" to BuildConfig.TRAKT_CLIENT_SECRET
                    )
                )
            } catch (e: Exception) {
                Log.w(TAG, "Token revocation failed: ${e.message}")
            }
        }
        clearTokens(profileId)
        profileId?.let(::wipeTraktSignals)
        _reauthRequired.value = false
        deviceAuthJob?.cancel()
        _authState.value = DeviceAuthState.Idle
    }

    fun resetAuthState() {
        deviceAuthJob?.cancel()
        _authState.value = DeviceAuthState.Idle
    }
}
