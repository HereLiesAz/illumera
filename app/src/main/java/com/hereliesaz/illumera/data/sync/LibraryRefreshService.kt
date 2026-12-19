package com.hereliesaz.illumera.data.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hereliesaz.illumera.data.auth.StremioAuthManager
import com.hereliesaz.illumera.data.auth.StremioLibrarySyncManager
import com.hereliesaz.illumera.data.local.AddonDao
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import com.hereliesaz.illumera.data.repository.AddonRepository
import com.hereliesaz.illumera.data.trakt.TraktAuthManager
import com.hereliesaz.illumera.data.trakt.TraktSyncManager
import com.hereliesaz.illumera.data.wutch.WutchManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * User-visible, user-triggered foreground refresh for Illumera's connected
 * library data. This is intentionally a dataSync foreground service: it can
 * continue the requested network refresh while the user navigates away from
 * Settings, and it always presents an ongoing notification with a cancel
 * action while work is active.
 */
@AndroidEntryPoint
class LibraryRefreshService : Service() {

    @Inject lateinit var stremioAuthManager: StremioAuthManager
    @Inject lateinit var stremioLibrarySyncManager: StremioLibrarySyncManager
    @Inject lateinit var addonRepository: AddonRepository
    @Inject lateinit var dao: AddonDao
    @Inject lateinit var profileConfigurationManager: ProfileConfigurationManager
    @Inject lateinit var traktAuthManager: TraktAuthManager
    @Inject lateinit var traktSyncManager: TraktSyncManager
    @Inject lateinit var traktIntegration: com.hereliesaz.illumera.data.trakt.TraktIntegration
    @Inject lateinit var wutchManager: WutchManager

    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var refreshJob: Job? = null

    private suspend fun <T> refreshResult(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }

    companion object {
        private const val TAG = "LibraryRefreshService"
        private const val CHANNEL_ID = "library_refresh"
        private const val NOTIFICATION_ID = 42
        private const val SUMMARY_NOTIFICATION_ID = 43
        private const val ACTION_REFRESH = "com.hereliesaz.illumera.action.REFRESH_LIBRARY"
        private const val ACTION_CANCEL = "com.hereliesaz.illumera.action.CANCEL_LIBRARY_REFRESH"

        fun start(context: Context) {
            // The refresh is intentionally user-visible. If notifications are disabled,
            // do not start a foreground sync whose progress/cancel affordance would be
            // hidden; take the user directly to this app's notification settings instead.
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                Toast.makeText(
                    context,
                    "Enable Illumera notifications to run a background library refresh.",
                    Toast.LENGTH_LONG
                ).show()
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                return
            }

            val intent = Intent(context, LibraryRefreshService::class.java)
                .setAction(ACTION_REFRESH)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            refreshJob?.cancel()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat("Preparing library refresh…")

        if (refreshJob?.isActive != true) {
            val initiatingProfileId = profileConfigurationManager.getLastActiveProfileId()
            if (initiatingProfileId == null) {
                postSummaryNotification("No active profile to refresh")
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            refreshJob = scope.launch {
                try {
                    profileConfigurationManager.withActiveProfileRuntime(initiatingProfileId) {
                        refreshConnectedData(initiatingProfileId)
                    }
                    postSummaryNotification("Library refresh complete")
                } catch (e: CancellationException) {
                    Log.i(TAG, "Library refresh cancelled")
                    throw e
                } catch (e: Exception) {
                    com.hereliesaz.illumera.crash.AppErrors.e(TAG, "Library refresh failed", e)
                    postSummaryNotification("Library refresh finished with errors")
                } finally {
                    stopForegroundCompat()
                    stopSelf()
                }
            }
        }

        return START_NOT_STICKY
    }

    private suspend fun refreshConnectedData(profileId: Int) {
        val failures = mutableListOf<String>()

        // Stremio Continue Watching is a true two-way network sync.
        if (stremioAuthManager.getStoredAuthKey() != null) {
            updateNotification("Syncing Stremio library…")
            // This runs inside withActiveProfileRuntime; use the variant that does not
            // re-acquire the non-reentrant runtime mutex.
            stremioLibrarySyncManager.syncLibraryWithinActiveRuntime(profileId, force = true)
                .onFailure {
                    failures += "Stremio library: ${it.message ?: "sync failed"}"
                    Log.w(TAG, "Stremio library sync failed", it)
                }
        }

        // Refresh manifests for addons already installed on this profile. Reconcile
        // catalog rows against the new manifest so catalogs removed upstream do not
        // linger in dashboards or custom hub rows.
        updateNotification("Refreshing installed addons…")
        val installedAddons = addonRepository.getAddons().firstOrNull().orEmpty()
        for (addon in installedAddons) {
            val manifestUrl = "${addon.transportUrl.trimEnd('/')}/manifest.json"
            refreshResult {
                val manifest = addonRepository.fetchManifest(manifestUrl)
                val validConfigIds = manifest.catalogs.orEmpty()
                    .map { "${addon.transportUrl}/${it.type}/${it.id}" }
                    .toSet()

                addonRepository.installAddonWithConfig(
                    url = manifestUrl,
                    home = false,
                    movies = false,
                    series = false
                )

                val addonConfigs = dao.getAllCatalogConfigs().firstOrNull().orEmpty()
                    .filter { it.transportUrl == addon.transportUrl && it.uniqueId in validConfigIds }
                val staleConfigIds = dao.getAllCatalogConfigs().firstOrNull().orEmpty()
                    .filter { it.transportUrl == addon.transportUrl && it.uniqueId !in validConfigIds }
                    .map { it.uniqueId }
                    .toSet()

                // Replace this addon's config set and drop hub items for removed catalogs
                // in one transaction: retained configs keep their customizations, new ones
                // remain hidden, and removed ones disappear.
                dao.replaceCatalogConfigsForAddon(addon.transportUrl, addonConfigs, staleConfigIds)
            }.onFailure { error ->
                failures += "${addon.name}: ${error.message ?: "manifest refresh failed"}"
                Log.w(TAG, "Could not refresh addon ${addon.name}: ${error.message}")
            }
        }

        // Trakt refreshes are only attempted when the user connected Trakt.
        if (traktAuthManager.getAccessToken() != null) {
            val failuresBeforeTrakt = failures.size
            updateNotification("Sending pending Trakt changes…")
            refreshResult { traktIntegration.drainPending() }
                .onFailure { failures += "Trakt pending changes: ${it.message ?: "sync failed"}" }
            updateNotification("Syncing Trakt watchlist…")
            traktSyncManager.syncWatchlist()
                .onFailure {
                    failures += "Trakt watchlist: ${it.message ?: "sync failed"}"
                    Log.w(TAG, "Trakt watchlist sync failed", it)
                }

            updateNotification("Syncing playback progress…")
            refreshResult { check(traktSyncManager.syncPlaybackProgress()) { "sync failed" } }
                .onFailure {
                    failures += "Trakt playback: ${it.message ?: "sync failed"}"
                    Log.w(TAG, "Trakt playback sync failed", it)
                }

            updateNotification("Syncing watched history…")
            refreshResult { check(traktSyncManager.syncSeriesNextUp()) { "sync failed" } }
                .onFailure {
                    failures += "Trakt history: ${it.message ?: "sync failed"}"
                    Log.w(TAG, "Trakt history sync failed", it)
                }
            // What Settings > Trakt shows as the last sync / last error.
            traktIntegration.recordSync(failures.drop(failuresBeforeTrakt).firstOrNull())
        }

        if (wutchManager.isConnected()) {
            updateNotification("Syncing wutch.tv…")
            wutchManager.importAll()
                .onFailure {
                    failures += "wutch.tv: ${it.message ?: "sync failed"}"
                    Log.w(TAG, "wutch.tv import failed", it)
                }
        }

        // Persist only after every remote service has had a chance to modify addon,
        // watch-history, and next-up state. The profile runtime lock guarantees this
        // snapshot belongs to the profile that initiated the refresh.
        profileConfigurationManager.saveRuntimeStateWithinActiveRuntime(profileId)
        profileConfigurationManager.resetStartupCapture()

        if (failures.isNotEmpty()) {
            throw IllegalStateException(failures.joinToString("; "))
        }
    }

    private fun startForegroundCompat(text: String) {
        ensureNotificationChannel()
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, buildNotification(text))
    }

    /**
     * Posts the final result on its own id: the foreground notification is removed by
     * stopForeground(STOP_FOREGROUND_REMOVE), which would otherwise hide the summary.
     */
    private fun postSummaryNotification(text: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Illumera library refresh")
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify(SUMMARY_NOTIFICATION_ID, notification)
    }

    private fun buildNotification(text: String): Notification {
        val cancelIntent = Intent(this, LibraryRefreshService::class.java)
            .setAction(ACTION_CANCEL)
        val cancelPendingIntent = PendingIntent.getService(
            this,
            0,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Illumera library refresh")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .addAction(0, "Cancel", cancelPendingIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Library refresh",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while Illumera refreshes connected library data"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    // Android 15+ caps dataSync foreground services; stop promptly when the budget
    // runs out instead of letting the system crash the app.
    override fun onTimeout(startId: Int) {
        handleForegroundTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleForegroundTimeout()
    }

    private fun handleForegroundTimeout() {
        Log.w(TAG, "Foreground service time limit reached; stopping refresh")
        refreshJob?.cancel()
        postSummaryNotification("Library refresh stopped: time limit reached")
        stopForegroundCompat()
        stopSelf()
    }

    override fun onDestroy() {
        refreshJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
