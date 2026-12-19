package com.hereliesaz.illumera.data.taste

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenTitlesMergeTest {
    private fun remote(vararg ids: String) = RemoteHidden(ids.toList(), "movie", "T")
    private fun merge(
        s: HiddenState, vararg r: RemoteHidden,
        pending: Set<String> = emptySet(), disliked: Set<String> = emptySet(), complete: Boolean = true
    ) = s.mergeRemote(r.toList(), pending, disliked, complete)

    @Test
    fun remoteHideBecomesLocalWithProvenance() {
        val s = merge(HiddenState(), remote("tt1", "tmdb:5"))
        assertTrue(s.ids.hidesId("tt1") && s.ids.hidesId("tmdb:5"))
        assertTrue(s.entries.single().synced)
    }

    @Test
    fun remoteUnhideRemovesOnlyEntriesWithProvenance() {
        val base = HiddenState().withHidden(listOf("tt1"), "movie", "A", null, synced = true)
            .withHidden(listOf("tt2"), "movie", "B", null, synced = false)
        val s = merge(base)
        assertFalse(s.ids.hidesId("tt1"))
        assertTrue(s.ids.hidesId("tt2"))
    }

    @Test
    fun localHideGainsProvenanceWhenRemoteListsIt() {
        val s = merge(HiddenState().withHidden(listOf("tt1"), "movie", "A", null, false), remote("tt1"))
        assertTrue(s.entries.single().synced)
        assertEquals("A", s.entries.single().title)
        assertFalse(merge(s).ids.hidesId("tt1"))
    }

    @Test
    fun pendingIdsAreRespectedBothWays() {
        val sent = HiddenState().withHidden(listOf("tt1"), "movie", "A", null, true)
        assertTrue(merge(sent, pending = setOf("tt1")).ids.hidesId("tt1"))
        // queued un-hide: Trakt still lists it, the app must not re-hide
        assertFalse(merge(HiddenState(), remote("tt9"), pending = setOf("tt9")).ids.hidesId("tt9"))
    }

    @Test
    fun aliasesCoverEveryIdForm() {
        val s = HiddenState().withHidden(listOf("tt1:1:2", "5"), "series", "S", null, true)
        assertEquals(listOf("tt1", "tmdb:5"), s.entries.single().ids)
        // Trakt lists the show under tmdb only: still the same title, so it stays hidden.
        assertTrue(merge(s, remote("tmdb:5")).ids.hidesId("tt1"))
        // Gone from Trakt: every alias leaves, not just the first.
        val gone = merge(s)
        assertFalse(gone.ids.hidesId("tt1") || gone.ids.hidesId("tmdb:5") || gone.ids.hidesId("5"))
    }

    @Test
    fun dislikedTitlesListedOnTraktAreNotImportedAsHides() {
        assertFalse(merge(HiddenState(), remote("tt3"), disliked = setOf("tt3")).ids.hidesId("tt3"))
    }

    @Test
    fun incompleteReadSkipsRemovals() {
        val base = HiddenState().withHidden(listOf("tt1"), "movie", "A", null, true)
        assertTrue(merge(base, complete = false).ids.hidesId("tt1"))
    }

    @Test
    fun forgettingProvenanceKeepsHidesButStopsRemoteUnhide() {
        val base = HiddenState().withHidden(listOf("tt1"), "movie", "A", null, true).forgetProvenance()
        assertTrue(merge(base).ids.hidesId("tt1"))
    }

    @Test
    fun withoutIdsRemovesEntryUnderAnyAliasAndKeepsOthers() {
        val s = HiddenState().withHidden(listOf("tt1", "tmdb:5"), "movie", "A", "p", false)
            .withHidden(listOf("tt2"), "movie", "B", null, false)
            .withoutIds(listOf("tmdb:5"))
        assertFalse(s.ids.hidesId("tt1") || s.ids.hidesId("tmdb:5"))
        assertTrue(s.ids.hidesId("tt2"))
        assertEquals(1, s.entries.size)
    }

    @Test
    fun withArtOnlyFillsMissingFields() {
        val s = HiddenState().withHidden(listOf("tt1"), "movie", "A", null, false).withArt("tt1", "X", "pp")
        assertEquals("A", s.entries.single().title)
        assertEquals("pp", s.entries.single().poster)
    }
}
