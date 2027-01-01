package com.hereliesaz.illumera.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserClipboardTest {
    @Test fun `reads a script's string and point`() {
        assertEquals("a\"b", scriptString("\"a\\\"b\""))
        assertEquals("", scriptString("null"))
        assertEquals(0.5f to 1f, scriptPoint("\"0.5,1.2\""))
        assertNull(scriptPoint("\"\""))
    }

    @Test fun `pasted text is quoted, never run`() {
        val script = pasteScript("\");alert(1);//\n")
        assertTrue(script.contains("(\"\\\");alert(1);//\\n\")"))
    }
}
