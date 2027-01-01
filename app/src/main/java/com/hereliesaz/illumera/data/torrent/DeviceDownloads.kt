package com.hereliesaz.illumera.data.torrent

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.hereliesaz.illumera.crash.AppErrors
import com.hereliesaz.illumera.data.debrid.DownloaderModePreference
import com.hereliesaz.illumera.data.model.stremio.Stream
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** One torrent video being saved to this device. */
data class DeviceDownload(
    val hash: String,
    val magnet: String,
    val fileIdx: Int,
    val fileName: String,
    val path: String = "",
    val bytes: Long = 0L,
    val total: Long = 0L,
    val paused: Boolean = false,
    val watched: Boolean = false
) {
    val done: Boolean get() = total > 0 && bytes >= total
    val percent: Int get() = if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 100) else 0
    /** Enough is here that playback would start. */
    val streamable: Boolean get() = done || !paused && bytes >= STREAMABLE_BYTES

    fun label(): String = when {
        done -> "On device · 100%"
        paused -> "Paused · $percent%"
        else -> "Downloading · $percent%"
    }

    /** Whether this is the file a source with these hints means. */
    fun matches(idx: Int, name: String): Boolean =
        if (name.isNotEmpty() && fileName.isNotEmpty()) name.equals(fileName, ignoreCase = true) else idx == fileIdx

    private companion object {
        const val STREAMABLE_BYTES = 20L * 1024 * 1024
    }
}

/**
 * Downloads torrent videos to app storage, by copying TorrServer's stream into a file. Pausing
 * stops the copy; starting again resumes from the bytes already on disk. The list survives
 * restarts, with unfinished ones paused.
 */
@Singleton
class DeviceDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: TorrServerEngine,
    private val gate: TorrentVpnGuard,
    private val preference: DownloaderModePreference
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val api = TorrServerApi()
    private val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("illumera_device_downloads", Context.MODE_PRIVATE)
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _items = MutableStateFlow(restore())
    val items: StateFlow<Map<String, DeviceDownload>> = _items

    init { onWatched = ::watched }

    private fun restore(): Map<String, DeviceDownload> = runCatching {
        Gson().fromJson(prefs.getString(KEY, "[]"), Array<DeviceDownload>::class.java)
            .map { if (it.done) it else it.copy(paused = true, bytes = File(it.path).length()) }
            .associateBy { it.hash }
    }.getOrDefault(emptyMap())

    private fun save() = prefs.edit().putString(KEY, Gson().toJson(_items.value.values)).apply()

    private fun change(hash: String, block: (DeviceDownload) -> DeviceDownload) =
        _items.update { all -> all[hash]?.let { all + (hash to block(it)) } ?: all }

    /** Starts [stream] downloading, or resumes it. */
    fun start(stream: Stream) {
        val hash = stream.infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        gate.blockReason()?.let { return say(it) }
        if (jobs[hash]?.isActive == true) return
        val existing = _items.value[hash]
        val item = existing?.copy(paused = false) ?: DeviceDownload(
            hash, "magnet:?xt=urn:btih:$hash", stream.fileIdx ?: -1, stream.behaviorHints?.filename.orEmpty()
        )
        _items.update { it + (hash to item) }
        save()
        jobs[hash] = scope.launch { run(hash) }
        ContextCompat.startForegroundService(context, Intent(context, DeviceDownloadService::class.java))
    }

    fun pause(stream: Stream) = stream.infoHash?.trim()?.lowercase()?.let(::pause) ?: Unit

    private fun pause(hash: String) {
        jobs.remove(hash)?.cancel()
        change(hash) { if (it.done) it else it.copy(paused = true) }
        save()
    }

    /** Cancels the download and deletes what it saved. */
    fun remove(stream: Stream) = stream.infoHash?.trim()?.lowercase()?.let(::remove) ?: Unit

    private fun remove(hash: String) {
        val item = _items.value[hash] ?: return
        val job = jobs.remove(hash)
        _items.update { it - hash }
        save()
        scope.launch {
            job?.cancelAndJoin()
            if (item.path.isNotEmpty()) File(item.path).delete()
            runCatching { api.dropTorrent(item.magnet) }
        }
    }

    /**
     * The finished file for [magnet], if this is the video that was downloaded. Playing a
     * download also pauses the others, unless the viewer turned that off.
     */
    fun finishedFile(magnet: String, fileIdx: Int, fileName: String): File? {
        val item = _items.value.values.firstOrNull { magnet.contains(it.hash, ignoreCase = true) } ?: return null
        if (preference.pauseOthers.value) {
            _items.value.values.filter { it.hash != item.hash && !it.done && !it.paused }.forEach { pause(it.hash) }
        }
        val matches = item.matches(fileIdx, fileName)
        playing = item.hash.takeIf { matches }
        ended = false
        return File(item.path).takeIf { matches && item.done && it.length() >= item.total }
    }

    @Volatile private var playing: String? = null
    @Volatile private var ended = false

    /** The video on screen counts as watched. Its last save can land after playback ended. */
    fun watched() {
        val hash = playing ?: return
        change(hash) { it.copy(watched = true) }
        save()
        discardIfDone()
    }

    fun playbackEnded() {
        ended = true
        discardIfDone()
    }

    /** Deletes a finished, watched, closed download when the viewer chose not to keep them. */
    private fun discardIfDone() {
        val hash = playing ?: return
        val item = _items.value[hash] ?: return
        if (ended && item.watched && item.done && !preference.keepAfterWatching.value) remove(hash)
    }

    private suspend fun run(hash: String) {
        engine.hold()
        var failures = 0
        try {
            while (_items.value[hash]?.done == false) {
                gate.blockReason()?.let { say(it); return pause(hash) }
                val before = _items.value[hash]?.bytes ?: return
                try {
                    copy(hash)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    AppErrors.w("DeviceDownloads", "Download interrupted", e)
                    // Progress since the last failure means the swarm is alive: keep going.
                    failures = if ((_items.value[hash]?.bytes ?: 0L) > before) 0 else failures + 1
                    if (failures >= MAX_FAILURES) {
                        say("Download paused: ${e.message}")
                        return pause(hash)
                    }
                    delay(RETRY_MS)
                }
            }
            save()
        } finally {
            engine.release()
        }
    }

    /** Appends to the file from where it stands until the stream ends. */
    private suspend fun copy(hash: String) {
        var item = _items.value[hash] ?: return
        engine.start()
        api.addTorrent(item.magnet)
        var files = api.getFileList(item.magnet)
        var waited = 0L
        while (files.isEmpty() && waited < METADATA_MS) {
            delay(1_000L)
            waited += 1_000L
            files = api.getFileList(item.magnet)
        }
        val file = pickTorrentFile(files, item.fileIdx, item.fileName) ?: error("no file list from peers")
        val folder = (context.getExternalFilesDir(null) ?: context.filesDir).resolve("downloads").apply { mkdirs() }
        val target = folder.resolve("$hash.${file.path.substringAfterLast('.', "mkv")}")
        val have = target.length()
        if (file.length - have > folder.usableSpace) {
            say("Not enough space for this download")
            return pause(hash)
        }
        change(hash) { it.copy(path = target.path, total = file.length, bytes = have) }
        save()
        item = _items.value[hash] ?: return
        if (item.done) return

        val request = Request.Builder().url(api.getStreamUrl(item.magnet, file.id))
            .header("Range", "bytes=$have-").build()
        client.newCall(request).execute().use { response ->
            // A server that ignores the range sends the whole file: start it over.
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val resume = response.code == 206
            FileOutputStream(target, resume).use { out ->
                val input = response.body.byteStream()
                val buffer = ByteArray(1 shl 16)
                var bytes = if (resume) have else 0L
                var reported = bytes
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    bytes += read
                    if (bytes - reported >= REPORT_BYTES || bytes >= item.total) {
                        reported = bytes
                        change(hash) { it.copy(bytes = bytes) }
                        gate.blockReason()?.let { error(it) }
                    }
                }
                change(hash) { it.copy(bytes = bytes) }
            }
        }
        check(_items.value[hash]?.done != false) { "the stream ended early" }
    }

    private fun say(message: String) {
        scope.launch(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    }

    companion object {
        /** Set while this exists, so progress saving can report a watched video without owning it. */
        @Volatile var onWatched: (() -> Unit)? = null
            private set

        private const val KEY = "items"
        private const val MAX_FAILURES = 5
        private const val RETRY_MS = 3_000L
        private const val METADATA_MS = 45_000L
        private const val REPORT_BYTES = 2L * 1024 * 1024
    }
}
