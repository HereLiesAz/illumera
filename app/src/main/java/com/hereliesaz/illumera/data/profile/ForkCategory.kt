package com.hereliesaz.illumera.data.profile

/**
 * What a forked profile can carry over from its source. A selected category is copied
 * completely; an unselected one starts as it would on a brand-new profile.
 */
enum class ForkCategory(val label: String, val description: String) {
    STREMIO_ACCOUNT("Stremio account", "Stays signed in to the same Stremio account"),
    ADDONS_AND_LAYOUT("Addons, catalogs and home layout", "Installed addons, catalog rows, hub rows and the home screen layout"),
    SETTINGS("Settings and preferences", "Player, source, subtitle and display settings, row sorts, genre and audio preferences, remembered picks"),
    LIBRARY("Library and watchlist", "Watchlist, Next Up shows and the queue"),
    HISTORY("Watch history and progress", "Everything watched and where you stopped"),
    TRAKT("Trakt connection", "Stays signed in to the same Trakt account"),
    SERVICES("Debrid, TorrentClaw and wutch.tv", "Connected debrid services and their keys, TorrentClaw and wutch.tv"),
    TASTE("Taste and recommendations", "Likes and dislikes, personal rows and recent searches"),
    AVATAR_AND_THEME("Avatar and theme", "The profile picture (custom pictures are duplicated) and theme");

    companion object {
        val ALL: Set<ForkCategory> = entries.toSet()
    }
}
