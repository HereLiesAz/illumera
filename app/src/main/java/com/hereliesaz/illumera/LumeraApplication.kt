package com.hereliesaz.illumera

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.hereliesaz.illumera.crash.CrashReporting
import com.hereliesaz.illumera.crash.installRedactingExceptionHandler
import com.hereliesaz.illumera.data.trakt.TraktSyncWorker
import dagger.hilt.android.HiltAndroidApp
import org.acra.ReportField
import org.acra.config.httpSender
import org.acra.config.toast
import org.acra.data.StringFormat
import org.acra.ktx.initAcra
import org.acra.sender.HttpSender
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltAndroidApp
class LumeraApplication : Application(), ImageLoaderFactory {

    @Inject
    lateinit var imageLoader: ImageLoader

    @Inject
    lateinit var startupOptimizer: StartupOptimizer

    @Inject
    lateinit var memoryMonitor: com.hereliesaz.illumera.data.memory.MemoryMonitor

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)

        if (!CrashReporting.isAvailable()) return
        if (BuildConfig.ACRA_URL.isBlank() || BuildConfig.ACRA_TOKEN.isBlank()) return

        initAcra {
            buildConfigClass = BuildConfig::class.java
            sendReportsInDevMode = false
            reportFormat = StringFormat.JSON
            reportContent = listOf(
                ReportField.REPORT_ID,
                ReportField.APP_VERSION_CODE,
                ReportField.APP_VERSION_NAME,
                ReportField.PACKAGE_NAME,
                ReportField.ANDROID_VERSION,
                ReportField.BRAND,
                ReportField.PHONE_MODEL,
                ReportField.PRODUCT,
                ReportField.STACK_TRACE,
                ReportField.STACK_TRACE_HASH,
                ReportField.THREAD_DETAILS,
                ReportField.USER_APP_START_DATE,
                ReportField.USER_CRASH_DATE,
                ReportField.TOTAL_MEM_SIZE,
                ReportField.AVAILABLE_MEM_SIZE,
                ReportField.CUSTOM_DATA
            )

            httpSender {
                uri = BuildConfig.ACRA_URL
                httpMethod = HttpSender.Method.POST
                basicAuthLogin = "acra"
                basicAuthPassword = BuildConfig.ACRA_TOKEN
            }

            toast {
                text = getString(R.string.acra_toast_text)
            }
        }
        // Fatal crashes bypass AppErrors.report(); keep their messages redacted too.
        installRedactingExceptionHandler()
    }

    override fun onCreate() {
        super.onCreate()
        CrashReporting.startAnrReporting(this)
        com.hereliesaz.illumera.data.stream.SourceView.restore(getSharedPreferences("source_view", MODE_PRIVATE))
        startupOptimizer.warmup()
        memoryMonitor.start()
        try {
            TraktSyncWorker.schedule(this)
        } catch (e: IllegalStateException) {
            // WorkManager isn't initialized (e.g. under test runners without app startup).
            android.util.Log.w("LumeraApplication", "Couldn't schedule background Trakt sync", e)
        }
    }

    override fun newImageLoader(): ImageLoader = imageLoader

    /** The system asking for memory back: handed to the monitor, which drops the least useful first. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::memoryMonitor.isInitialized) {
            kotlinx.coroutines.MainScope().launch { memoryMonitor.onSystemTrim(level) }
        }
    }

    /** The whole device is low on memory (`lowMemory`): treated as the most urgent trim level. */
    override fun onLowMemory() {
        super.onLowMemory()
        if (::memoryMonitor.isInitialized) {
            kotlinx.coroutines.MainScope().launch {
                memoryMonitor.onSystemTrim(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            }
        }
    }
}
