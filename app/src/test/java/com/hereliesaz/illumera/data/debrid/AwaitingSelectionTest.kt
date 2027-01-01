package com.hereliesaz.illumera.data.debrid

import com.hereliesaz.illumera.data.model.debrid.DebridItem
import com.hereliesaz.illumera.data.model.debrid.DebridProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class AwaitingSelectionTest {
    private fun item(id: String, hash: String?, status: String? = "waiting_files_selection") =
        DebridItem(id = id, name = id, provider = DebridProvider.REAL_DEBRID, infoHash = hash, status = status)

    // The set the app really uses: unlike a Kotlin set, it throws on a null lookup.
    private val started = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { add("abc") }

    @Test
    fun `an item without a hash is skipped, not a crash`() {
        val library = listOf(item("none", null), item("mine", "ABC"), item("done", "abc", "downloaded"))
        assertEquals(listOf("mine"), awaitingSelection(library, started).map { it.id })
    }
}
