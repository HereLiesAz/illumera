package com.hereliesaz.illumera.ui.components

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.hereliesaz.illumera.data.model.stremio.Stream

/** What the sources list can do with torrents, provided once for every place that shows it. */
class DownloadActions(
    val downloaderMode: Boolean = false,
    val canDownload: Boolean = false,
    val removed: Set<String> = emptySet(),
    val onStart: (Stream) -> Unit = {},
    val onRemove: (Stream) -> Unit = {},
    val onPause: (Stream) -> Unit = {},
    /** Whether torrents go to a debrid account; false means they download to this device. */
    val usesDebrid: Boolean = false,
    /** Downloads on this device, by lowercase info hash. */
    val onDevice: Map<String, com.hereliesaz.illumera.data.torrent.DeviceDownload> = emptyMap(),
    /** Info hashes picked to download; the first that can stream plays. */
    val picked: MutableList<String> = mutableStateListOf()
)

val LocalDownloadActions = staticCompositionLocalOf { DownloadActions() }
