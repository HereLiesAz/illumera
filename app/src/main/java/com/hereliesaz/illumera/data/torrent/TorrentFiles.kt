package com.hereliesaz.illumera.data.torrent

private val videoExtensions = setOf("mkv", "mp4", "avi", "webm", "ts", "m4v", "mov", "wmv", "flv")

/**
 * The file of a torrent that a source means. The addon's file name wins (TorrServer reorders
 * files), then its 0-based index (TorrServer ids are 1-based), then the largest video.
 */
fun pickTorrentFile(files: List<TorrServerFile>, hintIdx: Int, hintName: String): TorrServerFile? {
    val videos = files.filter { it.path.substringAfterLast('.', "").lowercase() in videoExtensions }
    if (hintName.isNotEmpty()) {
        videos.firstOrNull {
            it.path.endsWith(hintName, ignoreCase = true) ||
                it.path.substringAfterLast('/').equals(hintName, ignoreCase = true)
        }?.let { return it }
    }
    if (hintIdx >= 0) {
        videos.firstOrNull { it.id == hintIdx + 1 }?.let { return it }
        files.getOrNull(hintIdx)?.takeIf { it in videos }?.let { return it }
    }
    return videos.maxByOrNull { it.length } ?: files.maxByOrNull { it.length }
}
