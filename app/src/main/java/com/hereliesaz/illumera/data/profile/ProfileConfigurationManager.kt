package com.hereliesaz.illumera.data.profile

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.hereliesaz.illumera.crash.AppErrors
import com.hereliesaz.illumera.data.auth.StremioAuthManager
import com.hereliesaz.illumera.data.debrid.TorrentioConfig
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.model.AddonEntity
import com.hereliesaz.illumera.data.model.CatalogConfigEntity
import com.hereliesaz.illumera.data.model.HubRowEntity
import com.hereliesaz.illumera.data.model.HubRowItemEntity
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.stremio.CatalogManifest
import com.hereliesaz.illumera.data.remote.StremioAddonEntry
import com.hereliesaz.illumera.data.repository.AddonRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class ProfileRuntimeSnapshot(
    val addons: List<AddonEntity> = emptyList(),
    val catalogConfigs: List<CatalogConfigEntity> = emptyList(),
    val hubRows: List<HubRowEntity> = emptyList(),
    val hubRowItems: List<HubRowItemEntity> = emptyList(),
    val watchHistory: List<WatchHistoryEntity> = emptyList()
)

/** Result of reading a profile's snapshot file: absent, unreadable, or parsed. */
private sealed class SnapshotRead {
    object Missing : SnapshotRead()
    object Corrupt : SnapshotRead()
    data class Loaded(val snapshot: ProfileRuntimeSnapshot) : SnapshotRead()
}

@Singleton
class ProfileConfigurationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: AddonDao,
    private val stremioAuthManager: StremioAuthManager,
    private val addonRepository: AddonRepository,
    private val profileMutationCoordinator: ProfileMutationCoordinator
) {
    companion object {
        private const val TAG = "ProfileConfigManager"
        private const val PREFS_FILE = "profile_configuration_prefs"
        private const val KEY_PENDING_SETUP_PROFILES = "pending_setup_profiles"
        private const val KEY_LAST_ACTIVE_PROFILE_ID = "last_active_profile_id"
        private const val KEY_DEFAULT_SET_SEEDED = "default_addons_v2_"
        private const val KEY_TORRENTIO_SEEDED = "baked_torrentio_v1_"
        private const val KEY_ORIGINALS_SEEDED = "baked_originals_v1_"
        private const val SNAPSHOT_DIR = "profile_snapshots"
        /** The profile picker's cap; ADD PROFILE (new or fork) is hidden at this count. */
        const val MAX_PROFILES = 6
        private const val DEFAULT_CINEMETA_MANIFEST_URL = "https://v3-cinemeta.strem.io/manifest.json"
        private const val DEFAULT_CINEMETA_TRANSPORT_URL = "https://v3-cinemeta.strem.io"
    }

    private val gson = Gson()
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
    }

    private val _activeProfileId = MutableStateFlow(readLastActiveProfileId())
    val activeProfileId: StateFlow<Int?> = _activeProfileId.asStateFlow()

    private val runtimeMutex = Mutex()
    private val startupRuntimeCaptured = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Runs profile-scoped background work while preventing a profile switch from
     * replacing the shared runtime tables underneath it. If the requested profile
     * is no longer active when the lock is acquired, the work is cancelled rather
     * than writing into another profile's runtime state.
     */
    suspend fun <T> withActiveProfileRuntime(profileId: Int, block: suspend () -> T): T =
        runtimeMutex.withLock {
            if (getLastActiveProfileId() != profileId) {
                throw CancellationException("Active profile changed before refresh started")
            }
            block()
        }

    /**
     * Allows captureStartupRuntimeIfNeeded() to run again. Call after runtime
     * state changes (e.g. an addon sync) that happen before the one-time
     * startup capture would otherwise permanently skip re-snapshotting.
     */
    fun resetStartupCapture() { startupRuntimeCaptured.set(false) }

    fun markPendingSetup(profileId: Int) {
        val updated = getPendingSetupIds().toMutableSet().apply { add(profileId.toString()) }
        prefs.edit().putStringSet(KEY_PENDING_SETUP_PROFILES, updated).apply()
    }

    fun needsInitialSetup(profileId: Int): Boolean {
        return getPendingSetupIds().contains(profileId.toString())
    }

    fun clearPendingSetup(profileId: Int) {
        val updated = getPendingSetupIds().toMutableSet().apply { remove(profileId.toString()) }
        prefs.edit().putStringSet(KEY_PENDING_SETUP_PROFILES, updated).apply()
    }

    suspend fun captureStartupRuntimeIfNeeded() {
        if (!startupRuntimeCaptured.compareAndSet(false, true)) return

        val lastActive = getLastActiveProfileId() ?: return
        if (needsInitialSetup(lastActive)) return
        saveRuntimeState(lastActive)
    }

    suspend fun saveRuntimeState(profileId: Int) = runtimeMutex.withLock {
        if (getLastActiveProfileId() != profileId) {
            throw CancellationException("Active profile changed before runtime save")
        }
        saveRuntimeStateLocked(profileId)
    }

    /**
     * Persists runtime state from code that already owns [runtimeMutex] through
     * [withActiveProfileRuntime]. This avoids trying to re-enter the non-reentrant mutex.
     */
    internal suspend fun saveRuntimeStateWithinActiveRuntime(profileId: Int) {
        if (getLastActiveProfileId() != profileId) {
            throw CancellationException("Active profile changed before runtime save")
        }
        saveRuntimeStateLocked(profileId)
    }

    private suspend fun saveRuntimeStateLocked(profileId: Int) {
        val snapshot = captureRuntimeSnapshot()
        writeSnapshot(profileId, snapshot)
        stremioAuthManager.saveCredentialsForProfile(profileId)
        setLastActiveProfileId(profileId)
    }

    suspend fun saveActiveRuntimeState() {
        val activeId = getLastActiveProfileId() ?: return
        saveRuntimeState(activeId)
    }

    suspend fun loadRuntimeState(profileId: Int) = runtimeMutex.withLock {
        // The DB's runtime_owner marker is committed atomically with the runtime tables, so
        // it is authoritative about whose watch history is in the DB. The prefs id is written
        // after that transaction and can be stale after a crash in between; it is only a
        // fallback for databases that predate the marker.
        val sameProfile = (dao.getRuntimeOwnerProfileId() ?: getLastActiveProfileId()) == profileId
        val snapshot = when (val read = readSnapshot(profileId)) {
            is SnapshotRead.Loaded -> read.snapshot
            // No snapshot yet (legacy profile from before snapshots existed): adopt the
            // live tables, which is how such profiles were stored.
            SnapshotRead.Missing -> if (!needsInitialSetup(profileId)) {
                captureRuntimeSnapshot().also {
                    writeSnapshot(profileId, it)
                    stremioAuthManager.saveCredentialsForProfile(profileId)
                }
            } else {
                ProfileRuntimeSnapshot()
            }
            // An unreadable snapshot must never be "repaired" from the live tables on a
            // switch: those hold the OUTGOING profile's data and Stremio session, which
            // would leak into this one. Only the same, already-active profile may
            // re-adopt the live DB (it is its own data); otherwise fall back to setup.
            SnapshotRead.Corrupt -> if (sameProfile) {
                captureRuntimeSnapshot().also { writeSnapshot(profileId, it) }
            } else {
                AppErrors.e(TAG, "Profile snapshot unreadable; profile reset to initial setup")
                markPendingSetup(profileId)
                // Watch history is permanent: salvage whatever of it is still readable.
                ProfileRuntimeSnapshot(watchHistory = recoverHistoryFromCorruptSnapshot(profileId))
            }
        }
        // One-time additive upgrade for existing profiles: never rewrite an addon
        // the user already installed, configured, or disabled, and never re-install
        // something they subsequently remove.
        val finalSnapshot = if (!needsInitialSetup(profileId) &&
            !prefs.getBoolean("$KEY_DEFAULT_SET_SEEDED$profileId", false)
        ) {
            // Never hold the runtime-switch lock indefinitely on external manifests.
            // An interrupted upgrade remains unseeded and can retry on next load.
            val defaults = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                createDefaultRuntimeSnapshot()
            }
            if (defaults == null) snapshot else {
            val installed = snapshot.addons.mapTo(mutableSetOf()) { it.transportUrl.trimEnd('/') }
            val configured = snapshot.catalogConfigs.mapTo(mutableSetOf()) { it.uniqueId }
            snapshot.copy(
                addons = snapshot.addons + defaults.addons.filter {
                    it.id != BakedAddons.ORIGINALS_ID && it.transportUrl.trimEnd('/') !in installed &&
                        // Originals has its own migration; a configured Torrentio already counts as installed.
                        !(TorrentioConfig.isTorrentio(it.transportUrl) &&
                            installed.any(TorrentioConfig::isTorrentio))
                },
                catalogConfigs = snapshot.catalogConfigs + defaults.catalogConfigs.filter {
                    it.transportUrl != BakedAddons.ORIGINALS_URL && it.uniqueId !in configured
                }
            ).also {
                writeSnapshot(profileId, it)
                prefs.edit().putBoolean("$KEY_DEFAULT_SET_SEEDED$profileId", true).apply()
            }
            }
        } else snapshot
        val originalsKey = "$KEY_ORIGINALS_SEEDED$profileId"
        val seedOriginals = !needsInitialSetup(profileId) && !prefs.getBoolean(originalsKey, false)
        val seededSnapshot = if (seedOriginals) withOriginals(finalSnapshot) else finalSnapshot
        val repairedSnapshot = withBakedTorrentio(profileId, withBakedCatalogs(seededSnapshot)).also {
            if (it !== finalSnapshot) writeSnapshot(profileId, it)
        }
        // Persist the snapshot before marking the one-time upgrade complete.
        if (seedOriginals && repairedSnapshot.addons.any { it.id == BakedAddons.ORIGINALS_ID }) {
            prefs.edit().putBoolean(originalsKey, true).apply()
        }
        // Merging (keep-newest) watch history only makes sense when reloading the
        // SAME profile that's already active in the DB (e.g. recovering from a
        // crash before the last onStop snapshot was written). On a genuine switch
        // to a different profile, the DB's watch history belongs to the outgoing
        // profile and must be fully replaced, not merged in — merging it would leak
        // that profile's progress/watched-state into the incoming one.
        dao.replaceRuntimeState(
            addons = repairedSnapshot.addons.map { addon ->
                if (addon.transportUrl.trimEnd('/') == "https://stremio-trailer-addon.vercel.app")
                    addon.copy(supportsStream = false)
                else addon
            },
            catalogConfigs = repairedSnapshot.catalogConfigs,
            hubRows = repairedSnapshot.hubRows,
            hubRowItems = repairedSnapshot.hubRowItems,
            watchHistory = repairedSnapshot.watchHistory,
            mergeWatchHistory = sameProfile,
            ownerProfileId = profileId
        )
        stremioAuthManager.loadCredentialsForProfile(profileId)
        setLastActiveProfileId(profileId)
    }

    suspend fun initializeFromScratch(profileId: Int) {
        writeSnapshot(profileId, createDefaultRuntimeSnapshot())
        prefs.edit().putBoolean("$KEY_DEFAULT_SET_SEEDED$profileId", true)
            .putBoolean("$KEY_ORIGINALS_SEEDED$profileId", true).apply()
        stremioAuthManager.clearCredentialsForProfile(profileId)
        clearPendingSetup(profileId)
    }

    suspend fun initializeByCopying(targetProfileId: Int, sourceProfileId: Int) {
        // The live tables only ever belong to the active profile. If the source is
        // active, persist its live state first so the copy isn't of a stale snapshot;
        // otherwise copy only its own snapshot — never the active profile's tables.
        if (sourceProfileId == getLastActiveProfileId()) {
            saveRuntimeState(sourceProfileId)
        }
        val sourceSnapshot = when (val read = readSnapshot(sourceProfileId)) {
            is SnapshotRead.Loaded -> read.snapshot
            else -> {
                AppErrors.e(TAG, "Copy source profile has no readable snapshot; using defaults")
                createDefaultRuntimeSnapshot()
            }
        }
        writeSnapshot(targetProfileId, sourceSnapshot.copy(watchHistory = emptyList()))
        // A copied profile inherits any deliberate addon removal/disable choices.
        prefs.edit().putBoolean(
            "$KEY_DEFAULT_SET_SEEDED$targetProfileId",
            prefs.getBoolean("$KEY_DEFAULT_SET_SEEDED$sourceProfileId", false)
        ).putBoolean("$KEY_ORIGINALS_SEEDED$targetProfileId",
            prefs.getBoolean("$KEY_ORIGINALS_SEEDED$sourceProfileId", false)
        ).apply()
        val sourceGenres = context.getSharedPreferences("illumera_screen_genres", Context.MODE_PRIVATE)
        val genreEditor = sourceGenres.edit()
        listOf("movies", "series").forEach { screen ->
            // v2 stores disabled genres, not a selected-only subset.
            // Copy the new setting while leaving legacy keys for compatibility.
            listOf("_$screen", "_${screen}_disabled").forEach { suffix ->
                val genres = sourceGenres.getStringSet("$sourceProfileId$suffix", null)
                val key = "$targetProfileId$suffix"
                if (genres == null) genreEditor.remove(key)
                else genreEditor.putStringSet(key, genres.toSet())
            }
        }
        genreEditor.apply()
        stremioAuthManager.copyCredentialsBetweenProfiles(sourceProfileId, targetProfileId)
        copyProfileDisplayAndDashboardConfig(targetProfileId, sourceProfileId)
        clearPendingSetup(targetProfileId)
    }

    /**
     * Initializes a fresh profile from scratch (default Cinemeta and trailer addons, same as
     * [initializeFromScratch]), then logs in to Stremio with the given credentials and
     * folds the account's addon collection into the profile's snapshot so it's ready
     * as soon as the profile is selected. On login/fetch failure the profile still ends
     * up initialized with just the default addons — [Result.failure] only signals that
     * the Stremio side didn't complete, not that setup as a whole failed.
     */
    suspend fun initializeFromScratchWithStremio(profileId: Int, email: String, password: String): Result<Int> {
        val loginResult = stremioAuthManager.login(email, password)

        return loginResult.fold(
            onSuccess = { initializeFromScratchWithConnectedStremio(profileId) },
            onFailure = { error ->
                val defaultSnapshot = createDefaultRuntimeSnapshot()
                stremioAuthManager.clearCredentialsForProfile(profileId)
                writeSnapshot(profileId, defaultSnapshot)
                prefs.edit().putBoolean("$KEY_DEFAULT_SET_SEEDED$profileId", true)
                    .putBoolean("$KEY_ORIGINALS_SEEDED$profileId", true).apply()
                clearPendingSetup(profileId)
                Result.failure(error)
            }
        )
    }

    /**
     * Completes fresh-profile initialization when Stremio authentication was already
     * completed through a hosted flow such as Facebook or Apple.
     */
    suspend fun initializeFromScratchWithConnectedStremio(profileId: Int): Result<Int> {
        val defaultSnapshot = createDefaultRuntimeSnapshot()
        prefs.edit().putBoolean("$KEY_DEFAULT_SET_SEEDED$profileId", true)
            .putBoolean("$KEY_ORIGINALS_SEEDED$profileId", true).apply()
        stremioAuthManager.saveCredentialsForProfile(profileId)
        val addonsResult = stremioAuthManager.fetchAddons()

        return addonsResult.fold(
            onSuccess = { entries ->
                val fetched = buildSnapshotFromStremioAddons(entries)
                writeSnapshot(
                    profileId,
                    defaultSnapshot.copy(
                        // An account's own (configured) Torrentio replaces the stock one.
                        addons = defaultSnapshot.addons.filterNot { stock ->
                            (TorrentioConfig.isTorrentio(stock.transportUrl) &&
                                fetched.addons.any { TorrentioConfig.isTorrentio(it.transportUrl) }) ||
                                (stock.id == BakedAddons.ORIGINALS_ID && fetched.addons.any { it.id == stock.id })
                        } + fetched.addons,
                        catalogConfigs = defaultSnapshot.catalogConfigs.filterNot { config ->
                            config.transportUrl == BakedAddons.ORIGINALS_URL &&
                                fetched.addons.any { it.id == BakedAddons.ORIGINALS_ID }
                        } + fetched.catalogConfigs
                    )
                )
                clearPendingSetup(profileId)
                Result.success(fetched.addons.size)
            },
            onFailure = { error ->
                stremioAuthManager.clearCredentialsForProfile(profileId)
                writeSnapshot(profileId, defaultSnapshot)
                clearPendingSetup(profileId)
                Result.failure(error)
            }
        )
    }

    /** Fetches the full manifest for each Stremio addon entry and builds installable snapshot rows. */
    private suspend fun buildSnapshotFromStremioAddons(entries: List<StremioAddonEntry>): ProfileRuntimeSnapshot {
        val addons = mutableListOf<AddonEntity>()
        val configs = mutableListOf<CatalogConfigEntity>()
        val predefined = setOf(
            DEFAULT_CINEMETA_TRANSPORT_URL,
            "https://stremio-trailer-addon.vercel.app",
            "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club",
            "https://94c8cb9f702d-tmdb-addon.baby-beamup.club",
            "https://seedsphere.fly.dev",
            "https://stremiostats.stream",
            BakedAddons.ORIGINALS_URL
        )
        var failed = 0

        entries.forEach { entry ->
            val transportUrl = entry.transportUrl.removeSuffix("/manifest.json").trimEnd('/')
            // Each fresh profile already receives the stock addon set — skip duplicates.
            if (transportUrl in predefined) return@forEach

            val manifest = try {
                addonRepository.fetchManifest("$transportUrl/manifest.json")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                // A transient failure must not silently remove an addon from the
                // newly created profile. Keep the descriptor so the user can
                // retry it in Addons; leave disabled until capabilities are known.
                val descriptor = entry.manifest
                addons += AddonEntity(
                    transportUrl = transportUrl,
                    id = descriptor?.id?.takeIf { it.isNotBlank() } ?: transportUrl,
                    name = descriptor?.name?.takeIf { it.isNotBlank() } ?: "Unavailable addon",
                    version = descriptor?.version.orEmpty(),
                    description = descriptor?.description ?: "Manifest unavailable; retry installation to enable",
                    iconUrl = descriptor?.logo,
                    isTrusted = false,
                    isEnabled = false,
                    nickname = null,
                    catalogsJson = "[]",
                    supportsStream = false
                )
                android.util.Log.w(TAG, "Manifest unavailable for an imported Stremio addon", e)
                return@forEach
            }
            val catalogs = manifest.catalogs.orEmpty()
            val addonName = manifest.name.ifBlank { entry.manifest?.name ?: "Unknown Addon" }

            addons += AddonEntity(
                transportUrl = transportUrl,
                id = manifest.id,
                name = addonName,
                version = manifest.version,
                description = manifest.description,
                iconUrl = manifest.logo,
                isTrusted = false,
                isEnabled = true,
                nickname = null,
                catalogsJson = gson.toJson(catalogs),
                supportsStream = manifest.supportsResource("stream")
            )

            configs += catalogs.mapIndexed { index, catalog ->
                val isMovie = catalog.type == "movie"
                val isSeries = catalog.type == "series"
                CatalogConfigEntity(
                    uniqueId = "$transportUrl/${catalog.type}/${catalog.id}",
                    transportUrl = transportUrl,
                    addonName = addonName,
                    catalogType = catalog.type,
                    catalogId = catalog.id,
                    catalogName = catalog.name,
                    customTitle = null,
                    showInHome = true,
                    showInMovies = isMovie,
                    showInSeries = isSeries,
                    homeOrder = 999,
                    moviesOrder = if (isMovie) index else 999,
                    seriesOrder = if (isSeries) index else 999
                )
            }
        }

        if (failed > 0) {
            // Import remains successful: unresolved manifests are retained as
            // disabled entries instead of being discarded or reported as crashes.
            android.util.Log.w(TAG, "$failed of ${entries.size} Stremio addon manifests unavailable; entries retained disabled")
        }
        return ProfileRuntimeSnapshot(addons = addons, catalogConfigs = configs)
    }

    fun deleteProfileState(profileId: Int) {
        clearPendingSetup(profileId)
        snapshotFile(profileId).delete()
        prefs.edit().remove("$KEY_DEFAULT_SET_SEEDED$profileId")
            .remove("$KEY_ORIGINALS_SEEDED$profileId")
            .remove("$KEY_TORRENTIO_SEEDED$profileId").apply()
        // Genre prefs (incl. title orders), library sort, row sorts, cinematic audio, taste,
        // personal rows, auto-played marks, source/track/episode-browse picks and the Trakt
        // pending store: a later profile reusing the id must not inherit any of it.
        ProfileScopedPrefs.clearAll(context, profileId)
        stremioAuthManager.clearCredentialsForProfile(profileId)

        if (getLastActiveProfileId() == profileId) {
            clearLastActiveProfileId()
        }
    }

    /**
     * Forks [sourceProfileId] into a new profile named [newName], carrying over exactly the
     * [categories] chosen, each copied completely. The new profile is fully set up (not
     * pending), is not signed in or activated, and shares nothing mutable with its source
     * (a custom avatar file is duplicated). On any failure the half-created profile is
     * removed and the failure returned.
     *
     * [connections] copies the data owned by classes that depend on this one (Trakt, debrid,
     * TorrentClaw, wutch.tv, the queue).
     */
    suspend fun forkProfile(
        sourceProfileId: Int,
        newName: String,
        categories: Set<ForkCategory>,
        connections: ProfileForkConnections? = null
    ): Result<Int> = withContext(Dispatchers.IO + NonCancellable) {
        val name = newName.trim()
        if (name.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a name for the new profile."))
        }
        if (needsInitialSetup(sourceProfileId)) {
            return@withContext Result.failure(IllegalStateException("Finish setting up that profile before forking it."))
        }
        // The live tables only belong to the active profile: persist them first so the fork
        // doesn't copy a stale snapshot.
        if (sourceProfileId == getLastActiveProfileId()) {
            try {
                saveRuntimeState(sourceProfileId)
            } catch (_: CancellationException) {
                // The active profile changed meanwhile; the source's own snapshot is on disk.
            } catch (e: Exception) {
                AppErrors.e(TAG, "Couldn't save the source profile before forking", e)
                return@withContext Result.failure(e)
            }
        }
        // Network-backed defaults are built before any lock is taken or row inserted.
        val defaults = if (ForkCategory.ADDONS_AND_LAYOUT !in categories) {
            try { createDefaultRuntimeSnapshot() } catch (e: Exception) {
                return@withContext Result.failure(e)
            }
        } else null
        // Same lock order as the rest of the app: runtime, then profile mutations.
        runtimeMutex.withLock {
            profileMutationCoordinator.serialized {
                forkProfileLocked(sourceProfileId, name, categories, defaults, connections)
            }
        }
    }

    private suspend fun forkProfileLocked(
        sourceProfileId: Int,
        name: String,
        categories: Set<ForkCategory>,
        defaults: ProfileRuntimeSnapshot?,
        connections: ProfileForkConnections?
    ): Result<Int> {
        val source = dao.getProfileById(sourceProfileId)
            ?: return Result.failure(IllegalStateException("That profile no longer exists."))
        if ((dao.getProfiles().firstOrNull() ?: emptyList()).size >= MAX_PROFILES) {
            return Result.failure(IllegalStateException("There are already $MAX_PROFILES profiles."))
        }
        val sourceSnapshot = when (val read = readSnapshot(sourceProfileId)) {
            is SnapshotRead.Loaded -> read.snapshot
            // A legacy profile never snapshotted: only the runtime owner's live tables are its own.
            SnapshotRead.Missing -> if (dao.getRuntimeOwnerProfileId() == sourceProfileId) {
                captureRuntimeSnapshot()
            } else {
                return Result.failure(IllegalStateException("That profile has no saved data to copy."))
            }
            SnapshotRead.Corrupt -> return Result.failure(IllegalStateException("That profile's saved data is unreadable."))
        }

        var avatarRef = source.avatarRef
        var duplicatedAvatar: File? = null
        if (ForkCategory.AVATAR_AND_THEME in categories) {
            avatarRef = try {
                ProfileFork.duplicateAvatar(source.avatarRef, File(context.filesDir, "avatars"))
                    ?: ProfileEntity(name = name).avatarRef
            } catch (e: Exception) {
                return Result.failure(e)
            }
            if (avatarRef != source.avatarRef) {
                duplicatedAvatar = File(avatarRef.removePrefix("custom:")).takeIf { avatarRef.startsWith("custom:") }
            }
        }

        val newId = try {
            dao.insertProfile(ProfileFork.buildProfile(source, name, categories, avatarRef)).toInt()
        } catch (e: Exception) {
            duplicatedAvatar?.delete()
            return Result.failure(e)
        }
        if (newId <= 0) {
            duplicatedAvatar?.delete()
            return Result.failure(IllegalStateException("Couldn't create the profile."))
        }

        return try {
            // A reused id must not inherit stale entries from an earlier owner.
            ProfileScopedPrefs.clearAll(context, newId)
            writeSnapshot(newId, ProfileFork.buildSnapshot(sourceSnapshot, defaults, categories))
            val flags = prefs.edit()
            if (ForkCategory.ADDONS_AND_LAYOUT in categories) {
                // Inherit deliberate addon removals so the additive upgrades don't undo them.
                listOf(KEY_DEFAULT_SET_SEEDED, KEY_ORIGINALS_SEEDED, KEY_TORRENTIO_SEEDED).forEach { key ->
                    flags.putBoolean("$key$newId", prefs.getBoolean("$key$sourceProfileId", false))
                }
            } else {
                flags.putBoolean("$KEY_DEFAULT_SET_SEEDED$newId", true)
                    .putBoolean("$KEY_ORIGINALS_SEEDED$newId", true)
            }
            check(flags.commit()) { "Couldn't save the new profile's settings." }
            check(ProfileScopedPrefs.copyCategories(context, categories, sourceProfileId, newId)) {
                "Couldn't copy preferences."
            }
            if (ForkCategory.LIBRARY in categories) dao.copyLibraryForProfile(sourceProfileId, newId)
            if (ForkCategory.TASTE in categories) dao.copyRecentSearchesForProfile(sourceProfileId, newId)
            if (ForkCategory.STREMIO_ACCOUNT in categories) {
                check(stremioAuthManager.copyCredentialsBetweenProfiles(sourceProfileId, newId)) {
                    "Secure storage is unavailable, so the Stremio account couldn't be copied."
                }
            } else {
                stremioAuthManager.clearCredentialsForProfile(newId)
            }
            connections?.copy(sourceProfileId, newId, categories)
            clearPendingSetup(newId)
            Result.success(newId)
        } catch (e: Exception) {
            AppErrors.e(TAG, "Profile fork failed; removing the half-created profile", e)
            runCatching { connections?.cleanup(newId) }
            runCatching { deleteProfileState(newId) }
            runCatching { dao.deleteProfileCascading(newId) }
            duplicatedAvatar?.delete()
            Result.failure(e)
        }
    }

    private suspend fun copyProfileDisplayAndDashboardConfig(targetProfileId: Int, sourceProfileId: Int) {
        val sourceProfile = dao.getProfileById(sourceProfileId) ?: return

        // Routed through the coordinator so a concurrent settings write to the target
        // row can't be lost to (or clobber) this read-modify-write.
        profileMutationCoordinator.update(targetProfileId) { targetProfile ->
            targetProfile.copy(
                roundCorners = sourceProfile.roundCorners,
                hubRoundCorners = sourceProfile.hubRoundCorners,
                navPosition = sourceProfile.navPosition,
                menuMoviesEnabled = sourceProfile.menuMoviesEnabled,
                menuSeriesEnabled = sourceProfile.menuSeriesEnabled,
                menuWatchlistEnabled = sourceProfile.menuWatchlistEnabled,
                homeTabLayout = sourceProfile.homeTabLayout,
                moviesTabLayout = sourceProfile.moviesTabLayout,
                seriesTabLayout = sourceProfile.seriesTabLayout,
                homeHeroCategory = sourceProfile.homeHeroCategory,
                homeHeroPosterCount = sourceProfile.homeHeroPosterCount,
                homeHeroAutoScrollSeconds = sourceProfile.homeHeroAutoScrollSeconds,
                moviesHeroCategory = sourceProfile.moviesHeroCategory,
                moviesHeroPosterCount = sourceProfile.moviesHeroPosterCount,
                moviesHeroAutoScrollSeconds = sourceProfile.moviesHeroAutoScrollSeconds,
                seriesHeroCategory = sourceProfile.seriesHeroCategory,
                seriesHeroPosterCount = sourceProfile.seriesHeroPosterCount,
                seriesHeroAutoScrollSeconds = sourceProfile.seriesHeroAutoScrollSeconds
            )
        }
    }

    private suspend fun captureRuntimeSnapshot(): ProfileRuntimeSnapshot {
        return ProfileRuntimeSnapshot(
            addons = dao.getAllAddons().firstOrNull() ?: emptyList(),
            catalogConfigs = dao.getAllCatalogConfigs().firstOrNull() ?: emptyList(),
            hubRows = dao.getAllHubRows().firstOrNull() ?: emptyList(),
            hubRowItems = dao.getAllHubRowItems().firstOrNull() ?: emptyList(),
            watchHistory = (dao.getWatchHistory().firstOrNull() ?: emptyList())
                .filter(WatchHistoryEntity::hasPlaybackEvidence)
        )
    }

    /**
     * Torrentio joined the baked set after profiles existed; give each existing profile
     * the stock install once (from the bundled manifest, no network). Never re-added after
     * the user removes it.
     */
    /** Bundled manifest for a baked addon, for installs that must not depend on the network. */
    fun bakedManifest(transportUrl: String) = BakedAddons.manifest(context, transportUrl)

    private fun withBakedTorrentio(profileId: Int, snapshot: ProfileRuntimeSnapshot): ProfileRuntimeSnapshot {
        val key = "$KEY_TORRENTIO_SEEDED$profileId"
        if (needsInitialSetup(profileId) || prefs.getBoolean(key, false)) return snapshot
        prefs.edit().putBoolean(key, true).apply()
        if (snapshot.addons.any { TorrentioConfig.isTorrentio(it.transportUrl) }) return snapshot
        val manifest = BakedAddons.manifest(context, BakedAddons.TORRENTIO_URL) ?: return snapshot
        return snapshot.copy(
            addons = snapshot.addons + AddonEntity(
                transportUrl = BakedAddons.TORRENTIO_URL,
                id = manifest.id,
                name = manifest.name,
                version = manifest.version,
                description = manifest.description,
                iconUrl = manifest.logo,
                isEnabled = true,
                catalogsJson = "[]",
                supportsMeta = false,
                supportsStream = true,
                typesJson = gson.toJson(manifest.types.orEmpty()),
                sortOrder = snapshot.addons.size
            )
        )
    }

    /**
     * Add the bundled Originals catalog once, without changing an existing configured
     * or disabled install. Use the same baked-catalog repair path for row settings.
     */
    private fun withOriginals(snapshot: ProfileRuntimeSnapshot): ProfileRuntimeSnapshot {
        if (snapshot.addons.any { it.id == BakedAddons.ORIGINALS_ID ||
                it.transportUrl.trimEnd('/') == BakedAddons.ORIGINALS_URL }) return snapshot
        val manifest = BakedAddons.manifest(context, BakedAddons.ORIGINALS_URL) ?: return snapshot
        return withBakedCatalogs(snapshot.copy(addons = snapshot.addons + AddonEntity(
            transportUrl = BakedAddons.ORIGINALS_URL,
            id = manifest.id,
            name = manifest.name,
            version = manifest.version,
            description = manifest.description,
            iconUrl = manifest.logo,
            isEnabled = true,
            supportsMeta = false,
            supportsStream = false,
            sortOrder = (snapshot.addons.maxOfOrNull { it.sortOrder } ?: 0) + 1
        )))
    }

    /**
     * A baked addon installed while its provider was unreachable was stored with no
     * catalogs, so its rows never appeared. Fill those from the bundled manifest.
     * Returns [snapshot] itself when nothing needed repair.
     */
    private fun withBakedCatalogs(snapshot: ProfileRuntimeSnapshot): ProfileRuntimeSnapshot {
        var changed = false
        val configured = snapshot.catalogConfigs.mapTo(mutableSetOf()) { it.uniqueId }
        val extraConfigs = mutableListOf<CatalogConfigEntity>()
        val addons = snapshot.addons.map { addon ->
            val url = addon.transportUrl.trimEnd('/')
            if (!BakedAddons.isBaked(url)) return@map addon
            val current = runCatching {
                gson.fromJson(addon.catalogsJson, Array<CatalogManifest>::class.java)?.toList()
            }.getOrNull().orEmpty()
            if (current.isNotEmpty()) return@map addon
            val manifest = BakedAddons.manifest(context, url) ?: return@map addon
            val catalogs = manifest.catalogs.orEmpty()
            if (catalogs.isEmpty()) return@map addon
            changed = true
            catalogs.forEachIndexed { index, catalog ->
                val uniqueId = "$url/${catalog.type}/${catalog.id}"
                if (uniqueId in configured) return@forEachIndexed
                val isMovie = catalog.type == "movie"
                val isSeries = catalog.type == "series"
                extraConfigs += CatalogConfigEntity(
                    uniqueId = uniqueId,
                    transportUrl = url,
                    addonName = addon.name,
                    catalogType = catalog.type,
                    catalogId = catalog.id,
                    catalogName = catalog.name,
                    customTitle = null,
                    showInHome = isMovie || isSeries,
                    showInMovies = isMovie,
                    showInSeries = isSeries,
                    homeOrder = 20 + index,
                    moviesOrder = if (isMovie) 20 + index else 999,
                    seriesOrder = if (isSeries) 20 + index else 999
                )
            }
            addon.copy(
                catalogsJson = gson.toJson(catalogs),
                supportsMeta = addon.supportsMeta || manifest.supportsResource("meta"),
                typesJson = gson.toJson(manifest.types.orEmpty())
            )
        }
        if (!changed) return snapshot
        return snapshot.copy(addons = addons, catalogConfigs = snapshot.catalogConfigs + extraConfigs)
    }

    private suspend fun createDefaultRuntimeSnapshot(): ProfileRuntimeSnapshot {
        val fallbackCatalogs = listOf(
            CatalogManifest(type = "movie", id = "top", name = "Top"),
            CatalogManifest(type = "series", id = "top", name = "Top")
        )

        val manifest = try {
            // OrNull: a timeout is a CancellationException and would cancel the whole setup.
            kotlinx.coroutines.withTimeoutOrNull(5_000L) { addonRepository.fetchManifest(DEFAULT_CINEMETA_MANIFEST_URL) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: BakedAddons.manifest(context, DEFAULT_CINEMETA_TRANSPORT_URL)
        val catalogs = manifest?.catalogs
            ?.filter { it.type == "movie" || it.type == "series" }
            ?.ifEmpty { fallbackCatalogs }
            ?: fallbackCatalogs

        val addonName = manifest?.name ?: "Cinemeta"
        val addonEntity = AddonEntity(
            transportUrl = DEFAULT_CINEMETA_TRANSPORT_URL,
            id = manifest?.id ?: "org.stremio.cinemeta",
            name = addonName,
            version = manifest?.version ?: "1.0.0",
            description = manifest?.description ?: "Official Stremio metadata addon",
            iconUrl = manifest?.logo,
            isTrusted = false,
            isEnabled = true,
            nickname = null,
            catalogsJson = gson.toJson(catalogs),
            // Cinemeta is metadata only; asking it for streams always 404s.
            supportsStream = manifest?.supportsResource("stream") ?: false
        )

        val configs = catalogs.mapIndexed { index, catalog ->
            val isMovie = catalog.type == "movie"
            val isSeries = catalog.type == "series"
            CatalogConfigEntity(
                uniqueId = "${DEFAULT_CINEMETA_TRANSPORT_URL}/${catalog.type}/${catalog.id}",
                transportUrl = DEFAULT_CINEMETA_TRANSPORT_URL,
                addonName = addonName,
                catalogType = catalog.type,
                catalogId = catalog.id,
                catalogName = catalog.name,
                customTitle = null,
                showInHome = true,
                showInMovies = isMovie,
                showInSeries = isSeries,
                homeOrder = index,
                moviesOrder = if (isMovie) index else 999,
                seriesOrder = if (isSeries) index else 999
            )
        }

        // Preinstall the trailer provider for new local profiles, keeping the metadata
        // baseline available even when the trailer service cannot be reached.
        val trailerManifestUrl = "https://stremio-trailer-addon.vercel.app/manifest.json"
        val trailerTransportUrl = trailerManifestUrl.removeSuffix("/manifest.json")
        val trailerManifest = runCatching {
            kotlinx.coroutines.withTimeout(5_000L) {
                addonRepository.fetchManifest(trailerManifestUrl)
            }
        }.getOrNull()
        val trailerAddon = AddonEntity(
            transportUrl = trailerTransportUrl,
            id = trailerManifest?.id ?: "stremio-trailer-addon",
            name = trailerManifest?.name ?: "YouTube Trailers",
            version = trailerManifest?.version ?: "1.0.1",
            description = trailerManifest?.description ?: "Trailers supplied by MechanicWB",
            iconUrl = trailerManifest?.logo,
            isEnabled = true,
            catalogsJson = gson.toJson(trailerManifest?.catalogs.orEmpty()),
            supportsMeta = trailerManifest?.supportsResource("meta") ?: false,
            supportsStream = false, // Trailers are for previews, never full-title playback sources
            typesJson = gson.toJson(trailerManifest?.types.orEmpty()),
            sortOrder = 1
        )

        // Default addons requested for fresh Illumera profiles. Fetch manifests
        // concurrently; unreachable providers retain an install entry but expose no
        // imaginary metadata or streaming capabilities until they respond.
        data class DefaultAddon(val url: String, val name: String, val stream: Boolean)
        val defaults = listOf(
            DefaultAddon(BakedAddons.STREAMING_CATALOGS_URL, "Streaming Catalogs", false),
            DefaultAddon("https://94c8cb9f702d-tmdb-addon.baby-beamup.club",
                "The Movie Database Addon", false),
            DefaultAddon("https://seedsphere.fly.dev", "SeedSphere", true),
            DefaultAddon(BakedAddons.TORRENTIO_URL, "Torrentio", true),
            // Stremio Stats requires a personally configured manifest for
            // account-backed statistics; an unconfigured install has no user data.
            DefaultAddon("https://stremiostats.stream", "Stremio Stats", false)
        )
        val additional = coroutineScope {
            defaults.mapIndexed { index, entry ->
                async {
                    val manifest = try {
                        kotlinx.coroutines.withTimeoutOrNull(5_000L) { addonRepository.fetchManifest("${entry.url}/manifest.json") }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    } ?: BakedAddons.manifest(context, entry.url)
                    val addonCatalogs = manifest?.catalogs.orEmpty()
                    val entity = AddonEntity(
                        transportUrl = entry.url,
                        id = manifest?.id ?: entry.name.lowercase().replace(' ', '-'),
                        name = manifest?.name ?: entry.name,
                        version = manifest?.version ?: "0",
                        description = manifest?.description ?: if (entry.name == "Stremio Stats") {
                            "Configure with your Stremio account to enable personal statistics"
                        } else "Manifest unavailable; capabilities load when the provider is reachable",
                        iconUrl = manifest?.logo,
                        isEnabled = true,
                        catalogsJson = gson.toJson(addonCatalogs),
                        supportsMeta = manifest?.supportsResource("meta") ?: false,
                        supportsStream = manifest?.supportsResource("stream") ?: false,
                        typesJson = gson.toJson(manifest?.types.orEmpty()),
                        sortOrder = index + 2
                    )
                    val addonConfigs = addonCatalogs.mapIndexed { catalogIndex, catalog ->
                        val isMovie = catalog.type == "movie"
                        val isSeries = catalog.type == "series"
                        CatalogConfigEntity(
                            uniqueId = "${entry.url}/${catalog.type}/${catalog.id}",
                            transportUrl = entry.url,
                            addonName = entity.name,
                            catalogType = catalog.type,
                            catalogId = catalog.id,
                            catalogName = catalog.name,
                            customTitle = null,
                            showInHome = isMovie || isSeries,
                            showInMovies = isMovie,
                            showInSeries = isSeries,
                            homeOrder = 20 + index * 100 + catalogIndex,
                            moviesOrder = if (isMovie) 20 + catalogIndex else 999,
                            seriesOrder = if (isSeries) 20 + catalogIndex else 999
                        )
                    }
                    entity to addonConfigs
                }
            }.map { it.await() }
        }

        return withOriginals(ProfileRuntimeSnapshot(
            addons = (listOf(addonEntity, trailerAddon) + additional.map { it.first })
                .distinctBy { it.transportUrl },
            catalogConfigs = (configs + additional.flatMap { it.second })
                .distinctBy { it.uniqueId },
            hubRows = emptyList(),
            hubRowItems = emptyList(),
            watchHistory = emptyList()
        ))
    }

    // Writers share one .tmp path per profile, and a read deletes a leftover .tmp. Without
    // this lock, a second write (or a read) could take that file away mid-write, failing the
    // rename and then the copy fallback: "The source file doesn't exist."
    private val snapshotFileLock = Any()

    private fun writeSnapshot(profileId: Int, snapshot: ProfileRuntimeSnapshot) = synchronized(snapshotFileLock) {
        val file = snapshotFile(profileId)
        file.parentFile?.mkdirs()
        val tmpFile = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmpFile).use { out ->
            out.write(gson.toJson(snapshot).toByteArray(Charsets.UTF_8))
            out.flush()
            // Durable before the rename publishes it, so a power loss can't leave an
            // empty/partial file under the real name.
            out.fd.sync()
        }
        if (!tmpFile.renameTo(file)) {
            // rename can fail (e.g. target briefly locked); fall back to copy + delete.
            try {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            } catch (e: Exception) {
                AppErrors.e(TAG, "Failed to persist profile snapshot", e)
                throw e
            }
        }
    }

    private fun readSnapshot(profileId: Int): SnapshotRead {
        val file = snapshotFile(profileId)
        // Clean up any leftover temp file from a previous interrupted write
        synchronized(snapshotFileLock) { File(file.parentFile, "${file.name}.tmp").takeIf { it.exists() }?.delete() }
        if (!file.exists()) return SnapshotRead.Missing
        val parsed = try {
            gson.fromJson(file.readText(), ProfileRuntimeSnapshot::class.java)
        } catch (e: Exception) {
            AppErrors.w(TAG, "Profile snapshot could not be parsed", e)
            null
        }
        if (parsed == null) {
            // Keep the bad file aside for diagnosis instead of overwriting it silently.
            file.renameTo(File(file.parentFile, "${file.name}.corrupt"))
            return SnapshotRead.Corrupt
        }
        return SnapshotRead.Loaded(parsed)
    }

    /**
     * Best-effort: reads only the `watchHistory` array from the `.corrupt` snapshot kept by
     * [readSnapshot], row by row, so one bad field elsewhere doesn't cost the whole history.
     */
    private fun recoverHistoryFromCorruptSnapshot(profileId: Int): List<WatchHistoryEntity> = try {
        val corrupt = snapshotFile(profileId).let { File(it.parentFile, "${it.name}.corrupt") }
        if (!corrupt.exists()) emptyList() else {
            val root = com.google.gson.JsonParser.parseString(corrupt.readText()).asJsonObject
            (root.getAsJsonArray("watchHistory")?.toList() ?: emptyList()).mapNotNull {
                runCatching { gson.fromJson(it, WatchHistoryEntity::class.java) }.getOrNull()
            }.filter { it.hasPlaybackEvidence() }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun snapshotFile(profileId: Int): File {
        return File(File(context.filesDir, SNAPSHOT_DIR), "profile_$profileId.json")
    }

    private fun getPendingSetupIds(): Set<String> {
        return prefs.getStringSet(KEY_PENDING_SETUP_PROFILES, emptySet()) ?: emptySet()
    }

    fun getLastActiveProfileId(): Int? = _activeProfileId.value

    fun clearLastActiveProfileId() {
        prefs.edit().remove(KEY_LAST_ACTIVE_PROFILE_ID).apply()
        _activeProfileId.value = null
    }

    private fun setLastActiveProfileId(profileId: Int) {
        prefs.edit().putInt(KEY_LAST_ACTIVE_PROFILE_ID, profileId).apply()
        _activeProfileId.value = profileId
    }

    private fun readLastActiveProfileId(): Int? {
        val value = prefs.getInt(KEY_LAST_ACTIVE_PROFILE_ID, -1)
        return if (value == -1) null else value
    }
}
