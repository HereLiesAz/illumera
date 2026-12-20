package com.hereliesaz.illumera.data.taste

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleAliasTest {
    @Test
    fun aliasesCoverEpisodeSuffixesAndBareTmdbNumbers() {
        assertEquals(setOf("tt1:1:2", "tt1"), titleAliases("tt1:1:2"))
        assertEquals(setOf("tmdb:5:1:2:0", "tmdb:5"), titleAliases("tmdb:5:1:2:0"))
        assertEquals(setOf("123", "tmdb:123"), titleAliases("123"))
        assertTrue(titleAliases("").isEmpty())
    }

    @Test
    fun hiddenSetMatchesAnyAliasInBothDirections() {
        val hiddenByImdb = setOf("tt1")
        assertTrue(hiddenByImdb.hidesId("tt1"))
        assertTrue(hiddenByImdb.hidesId("tt1:3:4"))
        val hiddenByTmdb = setOf("tmdb:5")
        assertTrue(hiddenByTmdb.hidesId("tmdb:5"))
        assertTrue(hiddenByTmdb.hidesId("5"))
        assertFalse(hiddenByTmdb.hidesId("tmdb:6"))
        assertFalse(emptySet<String>().hidesId("tt1"))
    }

    @Test
    fun withoutHiddenFiltersByAlias() {
        val items = listOf("tt1", "tmdb:5", "tt2")
        assertEquals(listOf("tt2"), items.withoutHidden(setOf("tt1", "tmdb:5")) { it })
        assertEquals(items, items.withoutHidden(emptySet()) { it })
    }

    @Test
    fun dismissalLookupUsesAnyAliasAndTakesTheLatest() {
        val dismissed = mapOf("tt1" to 100L, "tmdb:5" to 300L)
        assertEquals(100L, dismissed.dismissedAt("tt1:2:3"))
        assertEquals(300L, dismissed.dismissedAt("tmdb:5:1:1"))
        assertNull(dismissed.dismissedAt("tt9"))
    }
}
