package com.hereliesaz.illumera.data.model

import com.google.gson.Gson
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.model.stremio.withCleanVideos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MetaVideosTest {
    private val json = """
        {"id":"tt1","type":"series","name":"S","videos":[
          {"id":"tt1:1:1","title":"Pilot","season":1,"episode":1},
          {"id":null,"title":"No id","season":1,"episode":2},
          {"id":"tt1:1:3","title":null,"season":1,"episode":3},
          null
        ]}
    """.trimIndent()

    @Test
    fun `a null id or title from json no longer breaks hashCode`() {
        val raw = Gson().fromJson(json, MetaItem::class.java)
        val clean = raw.withCleanVideos()
        // The old crash: hashing the list threw on the null field.
        assertNotNull(clean.videos.hashCode())
        assertEquals(listOf("tt1:1:1", "tt1:1:3"), clean.videos!!.map { it.id })
        assertEquals("Episode", clean.videos!![1].title)
    }

    @Test
    fun `items without videos are untouched`() {
        val item = MetaItem(id = "tt2", type = "movie", name = "M")
        assertNull(item.withCleanVideos().videos)
    }
}
