package com.hereliesaz.illumera.ui.home

import android.content.SharedPreferences
import com.hereliesaz.illumera.domain.ScreenGenreRows.TitleOrder

/**
 * The sort last chosen on each streaming-service row's header, per profile and row id, so it
 * survives restarts. Catalog order is the absence of an entry.
 */
internal class RowSortStore(private val prefs: SharedPreferences) {

    private fun key(profileId: Int, rowId: String) = "${profileId}|$rowId"

    /** Every stored order for [profileId], by row id. */
    fun load(profileId: Int): Map<String, TitleOrder> {
        val prefix = "$profileId|"
        return prefs.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix)) return@mapNotNull null
            val order = TitleOrder.entries.firstOrNull { it.name == value } ?: return@mapNotNull null
            key.removePrefix(prefix) to order
        }.toMap()
    }

    fun save(profileId: Int, rowId: String, order: TitleOrder) {
        prefs.edit().apply {
            if (order == TitleOrder.CATALOG) remove(key(profileId, rowId))
            else putString(key(profileId, rowId), order.name)
        }.apply()
    }
}
