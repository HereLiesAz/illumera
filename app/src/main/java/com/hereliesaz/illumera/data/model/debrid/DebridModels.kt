package com.hereliesaz.illumera.data.model.debrid

import com.hereliesaz.illumera.data.debrid.DebridAccountStatus

/**
 * Every debrid service illumera knows how to talk to. Each has its own REST API
 * and auth scheme — see the matching class under data/debrid/providers/.
 */
enum class DebridProvider(
    val id: String,
    val displayName: String,
    val apiKeyUrl: String
) {
    REAL_DEBRID("real_debrid", "Real-Debrid", "https://real-debrid.com/apitoken"),
    ALL_DEBRID("all_debrid", "AllDebrid", "https://alldebrid.com/apikeys/"),
    PREMIUMIZE("premiumize", "Premiumize", "https://www.premiumize.me/account"),
    TORBOX("torbox", "TorBox", "https://torbox.app/settings"),
    DEBRID_LINK("debrid_link", "Debrid-Link", "https://debrid-link.com/webapp/apikey"),
    OFFCLOUD("offcloud", "Offcloud", "https://offcloud.com/#/account"),
    EASY_DEBRID("easy_debrid", "EasyDebrid", "https://easydebrid.com/"),
    TORRIN("torrin", "Torrin", "https://torrin.app/");

    companion object {
        fun fromId(id: String?): DebridProvider? = entries.firstOrNull { it.id == id }
    }
}

/** A single cloud-stored item (torrent, magnet, or direct download) in a debrid account's library. */
data class DebridItem(
    val id: String,
    val name: String,
    val provider: DebridProvider,
    val sizeBytes: Long? = null,
    val status: String? = null,
    val progress: Int? = null,
    val addedAt: String? = null,
    val infoHash: String? = null,
    /** Direct file links already known for this item, if the provider returns them up front. */
    val directLinks: List<String> = emptyList(),
    /** File name for each of [directLinks] (same order) when the provider lists them; else empty. */
    val linkNames: List<String> = emptyList(),
    /** Which provider collection the item came from; decides how it is resolved and deleted. */
    val origin: DebridItemOrigin = DebridItemOrigin.TORRENT
)

/** Where a [DebridItem] lives in the provider's account. */
enum class DebridItemOrigin {
    /** A torrent/magnet/transfer; its links may still need unrestricting. */
    TORRENT,
    /** An already-unrestricted download (e.g. Real-Debrid's /downloads); links play as-is. */
    DOWNLOAD
}

/** Where a torrent source stands in the viewer's debrid services. */
data class DebridSourceStatus(val kind: Kind, val percent: Int? = null) {
    enum class Kind {
        /** Being sent to a service; nothing reported back yet. */
        ADDING,
        /** In an account and still downloading ([percent] when the service reports it). */
        DOWNLOADING,
        /** In an account and ready to play. */
        READY
    }
}

/** A torrent source this playback sent to a debrid service, for the loading overlay's list. */
data class DebridSourceEntry(val infoHash: String, val label: String)

/** A service connected to the active profile, with the account name it reported. */
data class DebridConnection(
    val provider: DebridProvider,
    val username: String?,
    /** Switched off by the viewer: the key is kept but nothing is routed through it. */
    val enabled: Boolean = true,
    val status: DebridAccountStatus = DebridAccountStatus.Unknown
) {
    /** Whether anything is sent to this service. */
    val inUse: Boolean get() = enabled && status.usable
}

/** Minimal account info used to confirm a key is valid and show who's connected. */
data class DebridAccountInfo(
    val username: String,
    val premiumUntil: String? = null
)

sealed class DebridResult<out T> {
    data class Success<T>(val value: T) : DebridResult<T>()
    /** Transport metadata is optional; provider-specific logical errors still carry only a message. */
    data class Failure(val message: String, val httpStatus: Int? = null, val retryAfterMs: Long? = null) : DebridResult<Nothing>()
}
