package com.hereliesaz.illumera.data.profile

import com.hereliesaz.illumera.data.debrid.DebridManager
import com.hereliesaz.illumera.data.queue.QueueManager
import com.hereliesaz.illumera.data.torrentclaw.TorrentClawIntegration
import com.hereliesaz.illumera.data.trakt.TraktAuthManager
import com.hereliesaz.illumera.data.wutch.WutchManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies the profile-scoped data owned by classes that themselves depend on
 * [ProfileConfigurationManager], so the manager can't hold them. Each owner keeps its prefs
 * private; this only calls their copy/clear methods and reports a failed copy by throwing,
 * which makes the fork roll back instead of producing a silently signed-out profile.
 */
@Singleton
class ProfileForkCopier @Inject constructor(
    private val traktAuthManager: TraktAuthManager,
    private val debridManager: DebridManager,
    private val torrentClaw: TorrentClawIntegration,
    private val wutchManager: WutchManager,
    private val queueManager: QueueManager
) : ProfileForkConnections {

    override suspend fun copy(sourceProfileId: Int, targetProfileId: Int, categories: Set<ForkCategory>) {
        if (ForkCategory.LIBRARY in categories) {
            check(queueManager.copyForProfile(sourceProfileId, targetProfileId)) { "Couldn't copy the queue." }
        }
        if (ForkCategory.TRAKT in categories) {
            check(traktAuthManager.copyTokensBetweenProfiles(sourceProfileId, targetProfileId)) {
                "Secure storage is unavailable, so the Trakt connection couldn't be copied."
            }
        }
        if (ForkCategory.SERVICES in categories) {
            check(debridManager.copyForProfile(sourceProfileId, targetProfileId)) {
                "Secure storage is unavailable, so the debrid connections couldn't be copied."
            }
            check(torrentClaw.copyForProfile(sourceProfileId, targetProfileId)) {
                "Couldn't copy the TorrentClaw key."
            }
            check(wutchManager.copyForProfile(sourceProfileId, targetProfileId)) {
                "Couldn't copy the wutch.tv connection."
            }
        }
    }

    override fun cleanup(targetProfileId: Int) {
        runCatching { queueManager.clearForProfile(targetProfileId) }
        runCatching { traktAuthManager.clearTokensForProfile(targetProfileId) }
        runCatching { debridManager.clearForProfile(targetProfileId) }
        runCatching { torrentClaw.clearForProfile(targetProfileId) }
        runCatching { wutchManager.clearForProfile(targetProfileId) }
    }
}
