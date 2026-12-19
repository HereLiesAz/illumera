package com.hereliesaz.illumera.data.profile

import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import java.io.File
import java.util.UUID

/**
 * Copies data that lives outside [ProfileConfigurationManager]'s reach (Trakt, debrid,
 * TorrentClaw, wutch.tv, the queue). Those classes depend on the manager, so the manager
 * can't hold them; the caller supplies this instead.
 */
interface ProfileForkConnections {
    /** Copies whatever [categories] select. Throws if anything can't be copied completely. */
    suspend fun copy(sourceProfileId: Int, targetProfileId: Int, categories: Set<ForkCategory>)

    /** Erases everything [copy] may have written for [targetProfileId]. Must not throw. */
    fun cleanup(targetProfileId: Int)
}

/** Pure pieces of profile forking, kept apart so they can be unit tested without a database. */
internal object ProfileFork {

    /**
     * The new profile's row. Starts from defaults; each selected category then copies its
     * part of [source] completely. [avatarRef] is the already-duplicated avatar reference.
     * The id is always 0 so the database assigns one.
     */
    fun buildProfile(
        source: ProfileEntity,
        newName: String,
        categories: Set<ForkCategory>,
        avatarRef: String
    ): ProfileEntity {
        val defaults = ProfileEntity(name = newName)
        var result = if (ForkCategory.SETTINGS in categories) {
            // The full row, minus identity and look (those follow their own category).
            source.copy(id = 0, name = newName, avatarRef = defaults.avatarRef, themeId = defaults.themeId)
        } else defaults
        if (ForkCategory.ADDONS_AND_LAYOUT in categories) {
            result = result.copy(
                roundCorners = source.roundCorners,
                hubRoundCorners = source.hubRoundCorners,
                navPosition = source.navPosition,
                menuMoviesEnabled = source.menuMoviesEnabled,
                menuSeriesEnabled = source.menuSeriesEnabled,
                menuWatchlistEnabled = source.menuWatchlistEnabled,
                homeTabLayout = source.homeTabLayout,
                moviesTabLayout = source.moviesTabLayout,
                seriesTabLayout = source.seriesTabLayout,
                homeHeroCategory = source.homeHeroCategory,
                homeHeroPosterCount = source.homeHeroPosterCount,
                homeHeroAutoScrollSeconds = source.homeHeroAutoScrollSeconds,
                moviesHeroCategory = source.moviesHeroCategory,
                moviesHeroPosterCount = source.moviesHeroPosterCount,
                moviesHeroAutoScrollSeconds = source.moviesHeroAutoScrollSeconds,
                seriesHeroCategory = source.seriesHeroCategory,
                seriesHeroPosterCount = source.seriesHeroPosterCount,
                seriesHeroAutoScrollSeconds = source.seriesHeroAutoScrollSeconds
            )
        }
        if (ForkCategory.AVATAR_AND_THEME in categories) {
            result = result.copy(avatarRef = avatarRef, themeId = source.themeId)
        }
        return result.copy(id = 0, name = newName)
    }

    /**
     * The runtime snapshot for the fork: the source's addon/catalog/hub data when selected,
     * otherwise [defaults]; history only when selected, minus rows with no real playback.
     */
    fun buildSnapshot(
        source: ProfileRuntimeSnapshot,
        defaults: ProfileRuntimeSnapshot?,
        categories: Set<ForkCategory>
    ): ProfileRuntimeSnapshot {
        val base = if (ForkCategory.ADDONS_AND_LAYOUT in categories) source
        else defaults ?: ProfileRuntimeSnapshot()
        return base.copy(
            watchHistory = if (ForkCategory.HISTORY in categories) {
                source.watchHistory.filter(WatchHistoryEntity::hasPlaybackEvidence)
            } else emptyList()
        )
    }

    /**
     * Physically duplicates a `custom:<path>` avatar into [avatarsDir] under a new name, so
     * deleting or replacing either profile's picture can't remove the other's. Returns the
     * new reference, the same reference for a bundled/URL avatar, or null when the custom
     * file is gone.
     */
    fun duplicateAvatar(avatarRef: String, avatarsDir: File): String? {
        if (!avatarRef.startsWith(CUSTOM_PREFIX)) return avatarRef
        val original = File(avatarRef.removePrefix(CUSTOM_PREFIX))
        if (!original.isFile) return null
        avatarsDir.mkdirs()
        val copy = File(avatarsDir, "avatar_${UUID.randomUUID()}.${original.extension.ifBlank { "png" }}")
        original.copyTo(copy, overwrite = false)
        return CUSTOM_PREFIX + copy.absolutePath
    }

    /** "Name (copy)" — the dialog's default name for a fork. */
    fun defaultName(sourceName: String): String = "$sourceName (copy)"

    private const val CUSTOM_PREFIX = "custom:"
}
