// androidx.security-crypto (EncryptedSharedPreferences, MasterKey) is deprecated without a
// replacement; migrating would make stored credentials unreadable, so its use stays.
@file:Suppress("DEPRECATION")

package com.hereliesaz.illumera.data.debrid

import kotlinx.coroutines.withTimeoutOrNull
import com.hereliesaz.illumera.crash.AppErrors
import com.hereliesaz.illumera.data.model.stremio.Stream
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.hereliesaz.illumera.data.debrid.providers.AllDebridService
import com.hereliesaz.illumera.data.debrid.providers.DebridLinkService
import com.hereliesaz.illumera.data.debrid.providers.EasyDebridService
import com.hereliesaz.illumera.data.debrid.providers.OffcloudService
import com.hereliesaz.illumera.data.debrid.providers.PremiumizeService
import com.hereliesaz.illumera.data.debrid.providers.RealDebridService
import com.hereliesaz.illumera.data.debrid.providers.TorBoxService
import com.hereliesaz.illumera.data.debrid.providers.TorrinService
import com.hereliesaz.illumera.data.model.debrid.DebridAccountInfo
import com.hereliesaz.illumera.data.model.debrid.DebridConnection
import com.hereliesaz.illumera.data.model.debrid.DebridItem
import com.hereliesaz.illumera.data.model.debrid.DebridProvider
import com.hereliesaz.illumera.data.model.debrid.DebridResult
import com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.profile.ProfileMutationCoordinator
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DebridManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profileConfigurationManager: ProfileConfigurationManager,
    private val profileMutationCoordinator: ProfileMutationCoordinator,
    private val realDebrid: RealDebridService,
    private val allDebrid: AllDebridService,
    private val premiumize: PremiumizeService,
    private val torBox: TorBoxService,
    private val debridLink: DebridLinkService,
    private val offcloud: OffcloudService,
    private val easyDebrid: EasyDebridService,
    private val torrin: TorrinService
) {
    companion object {
        private const val TAG = "DebridManager"
        private const val PREFS_NAME = "debrid_auth"
        /** Legacy single-service keys (one provider per profile); migrated on first read. */
        private const val KEY_PROVIDER = "provider"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_USERNAME = "username"
        /** Comma-separated provider ids, primary first. */
        private const val KEY_PROVIDERS = "providers"
        /** Comma-separated provider ids the viewer switched off. */
        private const val KEY_DISABLED = "disabled"
        // Progress sampling stays wider than the faster UI/network refresh cadence.
        private const val RATE_SAMPLE_MS = 5_000L
        private const val READY_CHECK_TIMEOUT_MS = 3_000L
        private const val STALL_BAIL_MS = 60_000L
        private val ADD_RETRY_BACKOFF_MS = longArrayOf(2_000L, 5_000L)
        private val READY_STATUSES = setOf(
            "downloaded", "ready", "finished", "completed", "cached", "seeding", "available"
        )
    }

    private val prefs: SharedPreferences? by lazy {
        try {
            createEncryptedPrefs()
        } catch (e: Exception) {
            // Corrupted file or key mismatch: drop only the debrid prefs file (never the
            // shared master key, which other integrations also use) and try again.
            com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Debrid secure prefs corrupted, resetting", e)
            clearCorruptedPrefs()
            try {
                createEncryptedPrefs()
            } catch (e2: Exception) {
                com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Debrid secure storage unavailable", e2)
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

    private fun activeProfileId(): Int? = profileConfigurationManager.getLastActiveProfileId()
    private fun profileKey(key: String, profileId: Int) = "${key}_$profileId"
    private fun providerKey(key: String, provider: DebridProvider, profileId: Int) =
        "${key}_${provider.id}_$profileId"

    /** Every service connected to the active profile, primary first. */
    private val _connections = MutableStateFlow<List<DebridConnection>>(emptyList())
    val connections: StateFlow<List<DebridConnection>> = _connections

    /** The primary service in use: the one Torrentio and other single-key consumers use. */
    private val _connectedProvider = MutableStateFlow<DebridProvider?>(null)
    val connectedProvider: StateFlow<DebridProvider?> = _connectedProvider

    private val _connectedUsername = MutableStateFlow<String?>(null)
    val connectedUsername: StateFlow<String?> = _connectedUsername

    // Per "profileId:provider"; in memory only, so a renewed account recovers on the next check.
    private val accountStatuses = java.util.concurrent.ConcurrentHashMap<String, DebridAccountStatus>()

    // Reading the keys decrypts them through the Android Keystore, which can stall for seconds.
    // This object is built on whatever thread first asks for it (often main, inside
    // composition), so the first read happens on IO instead (ANR report #379).
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    init { initScope.launch { refreshConnectionState() } }

    // Where each torrent source (by lowercase info hash) stands: what the accounts' libraries
    // hold, overlaid with what this app is sending right now. Lists show it next to each source.
    private var libraryStatuses: Map<String, DebridSourceStatus> = emptyMap()
    private val inFlightStatuses = mutableMapOf<String, DebridSourceStatus>()
    private val _sourceStatuses = MutableStateFlow<Map<String, DebridSourceStatus>>(emptyMap())
    val sourceStatuses: StateFlow<Map<String, DebridSourceStatus>> = _sourceStatuses

    private fun publishSourceStatuses() = synchronized(inFlightStatuses) {
        _sourceStatuses.value = libraryStatuses + inFlightStatuses
    }

    private fun setInFlight(infoHash: String?, status: DebridSourceStatus) {
        infoHash ?: return
        synchronized(inFlightStatuses) { inFlightStatuses[infoHash] = status }
        publishSourceStatuses()
    }

    /**
     * The send to [infoHash] is over. What the service holds is kept as its library status
     * ([ready] or still downloading) until the next library read replaces it, so the list
     * doesn't flicker; a send that never got accepted leaves nothing behind.
     */
    private fun settleInFlight(infoHash: String?, ready: Boolean) {
        infoHash ?: return
        synchronized(inFlightStatuses) {
            val last = inFlightStatuses.remove(infoHash)
            libraryStatuses = when {
                ready -> libraryStatuses + (infoHash to DebridSourceStatus(DebridSourceStatus.Kind.READY))
                last != null && last.kind != DebridSourceStatus.Kind.ADDING -> libraryStatuses + (infoHash to last)
                else -> libraryStatuses
            }
        }
        publishSourceStatuses()
    }

    /** Lowercase info hashes a debrid account already holds complete; these are tried first. */
    suspend fun readyHashes(): Set<String> {
        try {
            withTimeoutOrNull(READY_CHECK_TIMEOUT_MS) { refreshSourceStatuses() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            // The last known statuses still stand.
            AppErrors.e("DebridManager", "Reading the debrid library failed", e)
        }
        return sourceStatuses.value.filterValues { it.kind == DebridSourceStatus.Kind.READY }.keys
    }

    // Torrents the viewer removed: out of every lineup until the app is restarted.
    private val _removed = MutableStateFlow<Set<String>>(emptySet())
    val removed: StateFlow<Set<String>> = _removed

    // Downloads started from the list; a slow magnet still needs its files chosen.
    private val started = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Sends [magnet] to the first service that takes it, without waiting or playing. */
    suspend fun startDownload(magnet: String): Boolean {
        val hash = magnetInfoHash(magnet) ?: return false
        setInFlight(hash, DebridSourceStatus(DebridSourceStatus.Kind.ADDING))
        try {
            for ((provider, key) in connectedKeys()) {
                if (!serviceFor(provider).supportsAddMagnet) continue
                if (addWithRetry(provider, key, magnet) is DebridResult.Success) {
                    started += hash
                    return true
                }
            }
            return false
        } finally {
            synchronized(inFlightStatuses) { inFlightStatuses.remove(hash) }
            publishSourceStatuses()
            refreshSourceStatuses()
        }
    }

    /** Cancels [infoHash]: deletes it from every connected account, however it got there. */
    suspend fun removeTorrent(infoHash: String) {
        val hash = infoHash.trim().lowercase().takeIf { it.isNotEmpty() } ?: return
        _removed.value = _removed.value + hash
        started -= hash
        (progressLibrary() as? DebridResult.Success)?.value
            ?.filter { it.infoHash?.trim()?.lowercase() == hash }
            ?.forEach { item ->
                val key = getApiKey(item.provider) ?: return@forEach
                val result = guarded { serviceFor(item.provider).deleteItem(key, item) }
                if (result is DebridResult.Failure) AppErrors.w("DebridManager", "Removing a torrent failed", Exception(result.message))
            }
        synchronized(inFlightStatuses) {
            inFlightStatuses.remove(hash)
            libraryStatuses = libraryStatuses - hash
        }
        publishSourceStatuses()
    }

    private val progressPoller = DebridProgressPoller()

    /** Shared, fresh progress snapshot for visible source lists and active playback waits. */
    suspend fun refreshSourceStatuses() {
        if (connectedKeys().isEmpty()) {
            synchronized(inFlightStatuses) { libraryStatuses = emptyMap() }
            publishSourceStatuses()
        } else {
            val library = (progressLibrary() as? DebridResult.Success)?.value ?: return
            selectStartedFiles(library)
            applyLibrary(library)
        }
    }

    /** Every library read, wherever it happens, brings every source's status up to date. */
    private suspend fun selectStartedFiles(library: List<DebridItem>) {
        awaitingSelection(library, started)
            .forEach { item ->
                val key = getApiKey(item.provider) ?: return@forEach
                guarded { DebridResult.Success(serviceFor(item.provider).selectFiles(key, item)) }
            }
    }

    private fun applyLibrary(library: List<DebridItem>) {
        synchronized(inFlightStatuses) {
            libraryStatuses = library.mapNotNull { item ->
                val hash = item.infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                hash to if (isReady(item)) DebridSourceStatus(DebridSourceStatus.Kind.READY)
                else DebridSourceStatus(DebridSourceStatus.Kind.DOWNLOADING, item.progress?.coerceIn(0, 100))
            }.toMap()
        }
        publishSourceStatuses()
    }

    fun refreshConnectionState() {
        val profileId = activeProfileId()
        publish(if (profileId == null) emptyList() else readConnections(profileId))
        initScope.launch { refreshAccountStatuses() }
    }

    /** Asks every connected service whether its account is still good, and republishes. */
    suspend fun refreshAccountStatuses() {
        val profileId = activeProfileId() ?: return
        coroutineScope {
            _connections.value.map { connection ->
                async {
                    val provider = connection.provider
                    val key = getApiKey(provider)?.takeIf { it.isNotBlank() } ?: return@async
                    val status = accountStatus(guarded { serviceFor(provider).validateApiKey(key) })
                    val slot = "$profileId:${provider.id}"
                    // A check that could not tell does not overturn what an earlier one established.
                    if (status != DebridAccountStatus.Unknown) accountStatuses[slot] = status
                }
            }.awaitAll()
        }
        if (activeProfileId() == profileId) publish(readConnections(profileId))
    }

    /** Switches [provider] on or off for the active profile without forgetting its key. */
    fun setEnabled(provider: DebridProvider, enabled: Boolean) {
        val profileId = activeProfileId() ?: return
        val p = prefs ?: return
        val disabled = readDisabled(profileId).let { if (enabled) it - provider else it + provider }
        p.edit().putString(profileKey(KEY_DISABLED, profileId), disabled.joinToString(",") { it.id }).apply()
        publish(readConnections(profileId))
    }

    private fun readDisabled(profileId: Int): Set<DebridProvider> =
        prefs?.getString(profileKey(KEY_DISABLED, profileId), null).orEmpty()
            .split(',').mapNotNull { DebridProvider.fromId(it.trim()) }.toSet()

    private fun publish(list: List<DebridConnection>) {
        _connections.value = list
        val primary = list.firstOrNull { it.inUse }
        _connectedProvider.value = primary?.provider
        _connectedUsername.value = primary?.username
    }

    private fun readProviders(profileId: Int): List<DebridProvider> {
        val p = prefs ?: return emptyList()
        migrateLegacy(p, profileId)
        return p.getString(profileKey(KEY_PROVIDERS, profileId), null).orEmpty()
            .split(',').mapNotNull { DebridProvider.fromId(it.trim()) }.distinct()
    }

    private fun readConnections(profileId: Int): List<DebridConnection> {
        val disabled = readDisabled(profileId)
        return readProviders(profileId).map { provider ->
            DebridConnection(
                provider,
                prefs?.getString(providerKey(KEY_USERNAME, provider, profileId), null),
                enabled = provider !in disabled,
                status = accountStatuses["$profileId:${provider.id}"] ?: DebridAccountStatus.Unknown
            )
        }
    }

    /** Moves a pre-multi-service single connection into the per-provider layout. */
    private fun migrateLegacy(p: SharedPreferences, profileId: Int) {
        val legacy = DebridProvider.fromId(p.getString(profileKey(KEY_PROVIDER, profileId), null)) ?: return
        val editor = p.edit()
        if (!p.contains(profileKey(KEY_PROVIDERS, profileId))) {
            editor.putString(profileKey(KEY_PROVIDERS, profileId), legacy.id)
            p.getString(profileKey(KEY_API_KEY, profileId), null)
                ?.let { editor.putString(providerKey(KEY_API_KEY, legacy, profileId), it) }
            p.getString(profileKey(KEY_USERNAME, profileId), null)
                ?.let { editor.putString(providerKey(KEY_USERNAME, legacy, profileId), it) }
        }
        editor.remove(profileKey(KEY_PROVIDER, profileId))
            .remove(profileKey(KEY_API_KEY, profileId))
            .remove(profileKey(KEY_USERNAME, profileId))
            .apply()
    }

    private fun serviceFor(provider: DebridProvider): DebridService = when (provider) {
        DebridProvider.REAL_DEBRID -> realDebrid
        DebridProvider.ALL_DEBRID -> allDebrid
        DebridProvider.PREMIUMIZE -> premiumize
        DebridProvider.TORBOX -> torBox
        DebridProvider.DEBRID_LINK -> debridLink
        DebridProvider.OFFCLOUD -> offcloud
        DebridProvider.EASY_DEBRID -> easyDebrid
        DebridProvider.TORRIN -> torrin
    }

    /**
     * Runs a provider call, turning an unexpected parse/runtime exception into a Failure so
     * one malformed response cannot crash the caller. Cancellation is always rethrown.
     */
    private suspend fun <T> guarded(block: suspend () -> DebridResult<T>): DebridResult<T> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Debrid provider call failed", e)
            DebridResult.Failure(e.message ?: "Unexpected debrid response")
        }

    /** The key for [provider], or for the primary service when omitted. */
    fun getApiKey(provider: DebridProvider? = _connectedProvider.value): String? {
        val profileId = activeProfileId() ?: return null
        provider ?: return null
        return prefs?.getString(providerKey(KEY_API_KEY, provider, profileId), null)
    }

    /** Every service in use (on, and its account not known bad) with its key, primary first. */
    fun connectedKeys(): List<Pair<DebridProvider, String>> =
        _connections.value.filter { it.inUse }.mapNotNull { c -> getApiKey(c.provider)?.takeIf { it.isNotBlank() }?.let { c.provider to it } }

    suspend fun connect(provider: DebridProvider, apiKey: String): DebridResult<DebridAccountInfo> {
        val profileId = activeProfileId()
            ?: return DebridResult.Failure("No active profile")
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) return DebridResult.Failure("API key cannot be empty")

        return when (val result = guarded { serviceFor(provider).validateApiKey(trimmedKey) }) {
            is DebridResult.Success -> {
                // Credential persistence and profile deletion share one process-wide
                // coordinator. If deletion won the race, do not recreate keys for an ID
                // that SQLite may later reuse for a different profile.
                val securePrefs = prefs
                    ?: return DebridResult.Failure("Secure storage unavailable")
                // Adds the service, or refreshes its key in place; the primary is kept.
                val saved = profileMutationCoordinator.withExistingProfile(profileId) {
                    val providers = (readProviders(profileId) + provider).distinct()
                    securePrefs.edit()
                        .putString(profileKey(KEY_PROVIDERS, profileId), providers.joinToString(",") { it.id })
                        .putString(providerKey(KEY_API_KEY, provider, profileId), trimmedKey)
                        .putString(providerKey(KEY_USERNAME, provider, profileId), result.value.username)
                        .apply()
                    true
                } == true
                if (!saved) return DebridResult.Failure("Profile no longer exists")
                accountStatuses["$profileId:${provider.id}"] = accountStatus(result)
                if (activeProfileId() == profileId) publish(readConnections(profileId))
                result
            }
            is DebridResult.Failure -> {
                Log.w(TAG, "Failed to connect to ${provider.displayName}: ${result.message}")
                result
            }
        }
    }

    /** Disconnects [provider] from the active profile; the next service becomes primary. */
    fun disconnect(provider: DebridProvider) {
        val profileId = activeProfileId() ?: return
        val p = prefs ?: return
        val remaining = readProviders(profileId) - provider
        p.edit()
            .putString(profileKey(KEY_PROVIDERS, profileId), remaining.joinToString(",") { it.id })
            .remove(providerKey(KEY_API_KEY, provider, profileId))
            .remove(providerKey(KEY_USERNAME, provider, profileId))
            .putString(profileKey(KEY_DISABLED, profileId), (readDisabled(profileId) - provider).joinToString(",") { it.id })
            .apply()
        accountStatuses.remove("$profileId:${provider.id}")
        publish(readConnections(profileId))
    }

    /** Makes [provider] the primary service (first in order). */
    fun setPrimary(provider: DebridProvider) {
        val profileId = activeProfileId() ?: return
        val p = prefs ?: return
        val providers = readProviders(profileId)
        if (provider !in providers) return
        p.edit()
            .putString(profileKey(KEY_PROVIDERS, profileId), (listOf(provider) + (providers - provider)).joinToString(",") { it.id })
            .apply()
        publish(readConnections(profileId))
    }

    /**
     * Copies every debrid connection (provider list, per-provider key and username, plus any
     * not-yet-migrated legacy single-service keys) from one profile to another. Returns false
     * when secure storage is unavailable.
     */
    fun copyForProfile(sourceProfileId: Int, targetProfileId: Int): Boolean {
        val p = prefs ?: return false
        val editor = p.edit()
        fun copyString(from: String, to: String) {
            val value = p.getString(from, null)
            if (value != null) editor.putString(to, value) else editor.remove(to)
        }
        DebridProvider.entries.forEach {
            copyString(providerKey(KEY_API_KEY, it, sourceProfileId), providerKey(KEY_API_KEY, it, targetProfileId))
            copyString(providerKey(KEY_USERNAME, it, sourceProfileId), providerKey(KEY_USERNAME, it, targetProfileId))
        }
        copyString(profileKey(KEY_PROVIDERS, sourceProfileId), profileKey(KEY_PROVIDERS, targetProfileId))
        copyString(profileKey(KEY_DISABLED, sourceProfileId), profileKey(KEY_DISABLED, targetProfileId))
        copyString(profileKey(KEY_PROVIDER, sourceProfileId), profileKey(KEY_PROVIDER, targetProfileId))
        copyString(profileKey(KEY_API_KEY, sourceProfileId), profileKey(KEY_API_KEY, targetProfileId))
        copyString(profileKey(KEY_USERNAME, sourceProfileId), profileKey(KEY_USERNAME, targetProfileId))
        editor.apply()
        return true
    }

    fun clearForProfile(profileId: Int) {
        val p = prefs ?: return
        val editor = p.edit()
        DebridProvider.entries.forEach {
            editor.remove(providerKey(KEY_API_KEY, it, profileId))
            editor.remove(providerKey(KEY_USERNAME, it, profileId))
        }
        accountStatuses.keys.removeAll { it.startsWith("$profileId:") }
        editor.remove(profileKey(KEY_PROVIDERS, profileId))
            .remove(profileKey(KEY_DISABLED, profileId))
            .remove(profileKey(KEY_PROVIDER, profileId))
            .remove(profileKey(KEY_API_KEY, profileId))
            .remove(profileKey(KEY_USERNAME, profileId))
            .apply()
    }

    /**
     * Every connected service's library, merged in connection order. One failing service
     * doesn't hide the others; only when all fail is the first failure returned.
     */
    suspend fun listLibrary(): DebridResult<List<DebridItem>> {
        val keys = connectedKeys()
        if (keys.isEmpty()) return DebridResult.Failure("No debrid service connected")
        val results = coroutineScope {
            keys.map { (provider, key) -> async { guarded { serviceFor(provider).listLibrary(key) } } }.awaitAll()
        }
        val items = results.filterIsInstance<DebridResult.Success<List<DebridItem>>>()
        return if (items.isEmpty()) results.first() else DebridResult.Success(items.flatMap { it.value })
    }

    /**
     * Coalesce simultaneous progress reads. Credential/profile changes invalidate the
     * poller's results, and an obsolete response must never reach a new profile.
     */
    private suspend fun progressLibrary(): DebridResult<List<DebridItem>> {
        val profile = activeProfileId() ?: return DebridResult.Failure("No active profile")
        val keys = connectedKeys()
        val result = progressPoller.read(profile, keys) { provider, key ->
            guarded { serviceFor(provider).listProgress(key) }
        }
        if (activeProfileId() != profile || connectedKeys() != keys) {
            throw CancellationException("Debrid connection changed during progress refresh")
        }
        return result
    }

    suspend fun getStreamUrl(item: DebridItem): DebridResult<String> {
        val apiKey = getApiKey(item.provider)
            ?: return DebridResult.Failure("${item.provider.displayName} is not connected")
        return guarded { serviceFor(item.provider).getStreamUrl(apiKey, item) }
    }

    suspend fun deleteItem(item: DebridItem): DebridResult<Unit> {
        val apiKey = getApiKey(item.provider)
            ?: return DebridResult.Failure("${item.provider.displayName} is not connected")
        return guarded { serviceFor(item.provider).deleteItem(apiKey, item) }
    }

    /** [getStreamUrl] for the [wanted] file of a pack (never just the first or largest video). */
    private suspend fun streamUrlFor(item: DebridItem, wanted: WantedFile?): DebridResult<String> {
        val apiKey = getApiKey(item.provider)
            ?: return DebridResult.Failure("${item.provider.displayName} is not connected")
        val narrowed = when (val r = item.withWantedFile(wanted)) {
            is DebridResult.Success -> r.value
            is DebridResult.Failure -> return r
        }
        return guarded { serviceFor(item.provider).getStreamUrl(apiKey, narrowed, wanted) }
    }

    /**
     * Routes a torrent through the connected debrid service, the way a debrid-aware addon does:
     * a title already in the account (or cached by the service) plays at once, any other is added
     * and waited for up to [maxWaitSeconds]. Returns a direct link, or null when no connected
     * service could deliver it, so the caller can fall back to a local torrent.
     *
     * The first service that accepts the magnet is the one used; services that can't add
     * magnets are skipped.
     *
     * A null return is explained through [onFailure]: why each service refused, or, with
     * `pending`, that one has the torrent and is still downloading it.
     */
    suspend fun resolveMagnet(
        magnet: String,
        wanted: WantedFile,
        maxWaitSeconds: Int,
        onStatus: (status: String, percent: Int?) -> Unit = { _, _ -> },
        onFailure: (reason: String, pending: Boolean) -> Unit = { _, _ -> }
    ): String? {
        val keys = connectedKeys()
        if (keys.isEmpty()) return null
        val infoHash = magnetInfoHash(magnet)
        if (infoHash != null && infoHash in _removed.value) {
            onFailure("removed", false)
            return null
        }

        onStatus("Checking ${keys.first().first.displayName}", null)
        // Already in the account (a repeat watch, or a transfer finished earlier): no re-add.
        val held = (progressLibrary() as? DebridResult.Success)?.value
            ?.also(::applyLibrary)
            ?.filter { infoHash != null && it.infoHash?.lowercase()?.contains(infoHash) == true }
            .orEmpty()
        held.firstOrNull(::isReady)
            ?.let { item -> (streamUrlFor(item, wanted) as? DebridResult.Success)?.let { return it.value } }
        // Still downloading from an earlier try: wait on that one instead of sending it again.
        val underway = held.firstOrNull { !isReady(it) && !isDeadStatus(it.status) }?.provider

        var delivered = false
        val refusals = mutableListOf<String>()
        try {
            for ((provider, key) in keys.filter { serviceFor(it.first).supportsAddMagnet }) {
                if (underway != null && underway != provider) continue
                onStatus("Sending the torrent to ${provider.displayName}", null)
                setInFlight(infoHash, DebridSourceStatus(DebridSourceStatus.Kind.ADDING))
                val added = if (underway == provider) DebridResult.Success(Unit)
                else addWithRetry(provider, key, magnet)
                if (added is DebridResult.Failure) {
                    Log.w(TAG, "${provider.displayName} did not take the magnet: ${added.message}")
                    refusals += debridRefusal(provider.displayName, added.message)
                    continue
                }
                // Accepted by the service: it is at 0% until the library reports otherwise.
                onStatus("${provider.displayName} is downloading this", 0)
                setInFlight(infoHash, DebridSourceStatus(DebridSourceStatus.Kind.DOWNLOADING, 0))
                val url = awaitPlayableSource(infoHash, wanted.fileName, maxWaitSeconds, wanted) { percent ->
                    setInFlight(infoHash, DebridSourceStatus(DebridSourceStatus.Kind.DOWNLOADING, percent))
                    onStatus("${provider.displayName} is downloading this", percent)
                }
                delivered = url != null
                if (url == null) {
                    val item = (progressLibrary() as? DebridResult.Success)?.value
                        ?.firstOrNull { infoHash != null && it.infoHash?.lowercase()?.contains(infoHash) == true }
                    val pending = item != null && !isReady(item) && !isDeadStatus(item.status)
                    onFailure(
                        if (pending) "${provider.displayName} is still downloading it"
                        else "${provider.displayName} could not produce a playable file",
                        pending
                    )
                }
                return url
            }
            onFailure(refusals.joinToString("; ").ifEmpty { "No connected service accepts torrents" }, false)
            return null
        } finally {
            settleInFlight(infoHash, delivered)
        }
    }

    /** A rate limit or server error is the service's bad moment: ask again before giving up. */
    private suspend fun addWithRetry(provider: DebridProvider, key: String, magnet: String): DebridResult<Unit> {
        var result = guarded { serviceFor(provider).addMagnet(key, magnet) }
        for (backoffMs in ADD_RETRY_BACKOFF_MS) {
            val status = (result as? DebridResult.Failure)?.httpStatus ?: break
            if (status != 429 && status < 500) break
            delay(backoffMs)
            result = guarded { serviceFor(provider).addMagnet(key, magnet) }
        }
        return result
    }

    /**
     * Routes a direct [link] through the first connected service that can unrestrict it.
     * Null when none is connected or none would take it.
     */
    suspend fun unrestrictLink(link: String): String? {
        for ((provider, key) in connectedKeys().filter { serviceFor(it.first).supportsUnrestrict }) {
            when (val result = guarded { serviceFor(provider).unrestrictLink(key, link) }) {
                is DebridResult.Success -> return result.value
                is DebridResult.Failure -> Log.w(TAG, "${provider.displayName} did not unrestrict the link: ${result.message}")
            }
        }
        return null
    }

    /**
     * A single look (no waiting) at whether a source sent to a connected service earlier is
     * ready: its direct link when it is, null while it is still downloading, gone, or its pack
     * lacks the [wanted] file.
     */
    suspend fun readyUrlFor(infoHash: String?, fileName: String?, wanted: WantedFile): String? {
        if (connectedKeys().isEmpty()) return null
        val wantedHash = infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (wantedHash == null && normalizeFileName(fileName) == null) return null
        val library = (progressLibrary() as? DebridResult.Success)?.value ?: return null
        val item = library.firstOrNull { candidate ->
            (wantedHash != null && candidate.infoHash?.lowercase()?.contains(wantedHash) == true) ||
                fileNamesMatch(fileName, candidate.name)
        } ?: return null
        if (!isReady(item)) return null
        return (streamUrlFor(item, wanted) as? DebridResult.Success)?.value
    }

    /** True when a connected service can take a magnet: torrents then go through debrid only. */
    fun canRouteTorrents(): Boolean = connectedKeys().any { (provider, _) -> serviceFor(provider).supportsAddMagnet }

    private fun isReady(item: DebridItem): Boolean =
        item.progress?.coerceIn(0, 100) == 100 || item.status?.lowercase() in READY_STATUSES

    /**
     * Polls the connected debrid service for the torrent/file represented by a placeholder
     * clip. We wait only while the observed progress rate says completion is plausible
     * inside [maxWaitSeconds]; otherwise the caller can immediately try the next source.
     */
    suspend fun awaitPlayableSource(
        infoHash: String?,
        fileName: String?,
        maxWaitSeconds: Int,
        wanted: WantedFile? = null,
        onProgress: (percent: Int) -> Unit = {}
    ): String? {
        val want = wanted ?: WantedFile(fileName?.takeIf { it.isNotBlank() })
        if (maxWaitSeconds <= 0) return null
        if (connectedKeys().isEmpty()) return null
        val wantedHash = infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (wantedHash == null && normalizeFileName(fileName) == null) return null

        val started = System.currentTimeMillis()
        val deadline = started + maxWaitSeconds * 1_000L
        var previousProgress: Int? = null
        var previousSampleAt = started
        var lastProgress: Int? = null
        var lastAdvanceAt = started

        while (System.currentTimeMillis() < deadline) {
            // Polls every connected service: the placeholder may live in any of them.
            val library = when (val result = progressLibrary()) {
                is DebridResult.Success -> result.value
                is DebridResult.Failure -> {
                    // A rate limit, outage or dropped connection says nothing about this
                    // torrent: stay within the existing deadline. Only a refused key ends it.
                    if (isFatalPollFailure(result.httpStatus)) return null
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) break
                    delay(minOf(DEBRID_PROGRESS_POLL_MS, remaining))
                    continue
                }
            }
            applyLibrary(library)
            val item = library.firstOrNull { candidate ->
                val hashMatches = wantedHash != null && candidate.infoHash?.lowercase()?.contains(wantedHash) == true
                hashMatches || fileNamesMatch(fileName, candidate.name)
            }

            if (infoHash != null && infoHash.lowercase() in _removed.value) return null
            if (item != null) {
                if (isDeadStatus(item.status)) return null
                if (item.status?.lowercase() == "waiting_files_selection") {
                    getApiKey(item.provider)?.let { key ->
                        guarded { DebridResult.Success(serviceFor(item.provider).selectFiles(key, item)) }
                    }
                }
                val progress = item.progress?.coerceIn(0, 100)
                val status = item.status?.lowercase().orEmpty()
                val ready = progress == 100 || status in READY_STATUSES
                if (ready) {
                    when (val stream = streamUrlFor(item, want)) {
                        is DebridResult.Success -> return stream.value
                        // A pack without the wanted file won't gain it by waiting.
                        is DebridResult.Failure -> if (stream.message == NO_WANTED_FILE) return null
                    }
                }

                if (progress != null) {
                    onProgress(progress)
                    val now = System.currentTimeMillis()
                    if (lastProgress == null || progress > (lastProgress ?: 0)) lastAdvanceAt = now
                    lastProgress = progress
                    // Integer percent reports and cached snapshots can be unchanged over
                    // several UI ticks. Keep the previous five-second rate window.
                    val old = previousProgress
                    if (old == null || now - previousSampleAt >= RATE_SAMPLE_MS) {
                        if (old != null && progress > old) {
                            val rate = (progress - old) / ((now - previousSampleAt).coerceAtLeast(1L) / 1000.0)
                            val secondsRemaining = ((deadline - now).coerceAtLeast(0L)) / 1000.0
                            if ((100 - progress) / rate > secondsRemaining * 1.15) return null
                        }
                        previousProgress = progress
                        previousSampleAt = now
                    }
                    if (!ready && progress in 1 until 90 && now - lastAdvanceAt >= STALL_BAIL_MS) return null
                }
            }

            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) break
            delay(minOf(DEBRID_PROGRESS_POLL_MS, remaining))
        }
        return null
    }
}

private val DEAD_STATUSES = setOf("magnet_error", "error", "virus", "dead")

/** [this] with the torrents in [ready] moved to the front, each group keeping its order. */
internal fun List<Stream>.readyFirst(ready: Set<String>): List<Stream> =
    if (ready.isEmpty()) this else sortedBy { it.infoHash?.trim()?.lowercase() !in ready }

/** Torrents still on their way into debrid first, each group keeping its order. */
internal fun List<Stream>.downloadingFirst(statuses: Map<String, DebridSourceStatus>): List<Stream> =
    sortedBy {
        val kind = it.infoHash?.trim()?.lowercase()?.let(statuses::get)?.kind
        kind == null || kind == DebridSourceStatus.Kind.READY
    }

/** True when the service has given up on a torrent, as opposed to not being done with it. */
internal fun isDeadStatus(status: String?): Boolean = status?.lowercase() in DEAD_STATUSES

/** True when polling again cannot succeed: the service rejected the credentials. */
internal fun isFatalPollFailure(httpStatus: Int?): Boolean = httpStatus == 401 || httpStatus == 403

/** "Service: why", on one short line, from a provider's failure [message]. */
internal fun debridRefusal(service: String, message: String): String =
    "$service: ${message.replace(Regex("\\s+"), " ").trim().take(120)}"

/** The lowercase info hash of [magnet], or null when it carries none. */
internal fun magnetInfoHash(magnet: String): String? =
    HASH_IN_MAGNET.find(magnet)?.groupValues?.get(1)?.lowercase()

private val HASH_IN_MAGNET = Regex("btih:([0-9a-fA-F]{40})")

/**
 * True when [wanted] and [candidate] name the same release: equal after normalization, or
 * one contains the other and both carry the same SxxEyy episode token. Containment alone
 * is too loose: a season pack or a neighbouring episode would otherwise match.
 */
internal fun fileNamesMatch(wanted: String?, candidate: String?): Boolean {
    val wantedName = normalizeFileName(wanted) ?: return false
    val candidateName = normalizeFileName(candidate) ?: return false
    if (wantedName == candidateName) return true
    if (!candidateName.contains(wantedName) && !wantedName.contains(candidateName)) return false
    val wantedEpisode = episodeToken(wanted) ?: return false
    return wantedEpisode == episodeToken(candidate)
}

private val EPISODE_TOKEN = Regex("""s(\d{1,2})[ ._-]?e(\d{1,3})""")
private val EPISODE_TOKEN_X = Regex("""(?<![a-z0-9])(\d{1,2})x(\d{2,3})(?![a-z0-9])""")

internal fun episodeToken(name: String?): Pair<Int, Int>? {
    val lower = name?.lowercase() ?: return null
    val match = EPISODE_TOKEN.find(lower) ?: EPISODE_TOKEN_X.find(lower) ?: return null
    return match.groupValues[1].toInt() to match.groupValues[2].toInt()
}

internal fun normalizeFileName(name: String?): String? {
    val value = name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return value.substringAfterLast('/').substringBeforeLast('.', value.substringAfterLast('/'))
        .replace(Regex("[^a-z0-9]+"), "")
        .takeIf { it.length >= 6 }
}

/**
 * Items of [library] still waiting for their files to be chosen, among the [started] hashes.
 * Not every library item has a hash, and a concurrent set throws on a null lookup.
 */
internal fun awaitingSelection(library: List<DebridItem>, started: Set<String>): List<DebridItem> =
    library.filter { item ->
        val hash = item.infoHash?.trim()?.lowercase()
        hash != null && hash in started && item.status?.lowercase() == "waiting_files_selection"
    }
