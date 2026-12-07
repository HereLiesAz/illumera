package com.hereliesaz.illumera.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLinksTest {
    @Test
    fun `stremio links become https manifest installs`() {
        assertEquals(
            LinkAction.InstallAddon("https://a.example/cfg/manifest.json"),
            classifyLink("stremio://a.example/cfg/manifest.json")
        )
        assertEquals(
            LinkAction.InstallAddon("https://a.example/manifest.json"),
            classifyLink("stremio://a.example")
        )
    }

    @Test
    fun `a manifest over https is caught, a normal page loads`() {
        assertEquals(
            LinkAction.InstallAddon("https://a.example/x/manifest.json?k=1"),
            classifyLink("https://a.example/x/manifest.json?k=1")
        )
        assertEquals(LinkAction.Load, classifyLink("https://a.example/configure"))
    }

    @Test
    fun `other schemes are blocked`() {
        assertEquals(LinkAction.Block, classifyLink("intent://scan/#Intent;end"))
        assertEquals(LinkAction.Block, classifyLink("market://details?id=x"))
        assertEquals(LinkAction.Block, classifyLink("file:///sdcard/x"))
        assertEquals(LinkAction.Load, classifyLink("about:blank"))
    }

    @Test
    fun `only http and https open in the browser`() {
        assertTrue(canOpenInBrowser("https://x.example"))
        assertTrue(canOpenInBrowser("http://x.example"))
        assertFalse(canOpenInBrowser("stremio://x.example"))
        assertFalse(canOpenInBrowser("javascript:alert(1)"))
    }

    @Test
    fun `host and cursor step helpers`() {
        assertEquals("real-debrid.com", displayHost("https://www.real-debrid.com/apitoken?x=1"))
        assertTrue(cursorStep(0) < cursorStep(5))
        assertTrue(cursorStep(5) < cursorStep(20))
    }

    // --- centre key: tap vs long press, and the mode it swaps ----------------------------------

    @Test
    fun `a quick press of the centre key is a tap`() {
        val hold = CenterHold(longPressMs = 600)
        assertEquals(CenterPress.NONE, hold.down(pressStart = 1_000, eventTime = 1_000))
        assertEquals(CenterPress.TAP, hold.up(pressStart = 1_000, eventTime = 1_120))
    }

    @Test
    fun `a held centre key is a long press once, and its release is not a tap`() {
        val hold = CenterHold(longPressMs = 600)
        assertEquals(CenterPress.NONE, hold.down(1_000, 1_000))
        assertEquals(CenterPress.NONE, hold.down(1_000, 1_300))
        assertEquals(CenterPress.LONG, hold.down(1_000, 1_650))
        assertEquals(CenterPress.NONE, hold.down(1_000, 1_700))
        assertEquals(CenterPress.NONE, hold.up(1_000, 1_800))
    }

    @Test
    fun `a remote that sends no repeats still gets a long press on release`() {
        val hold = CenterHold(longPressMs = 600)
        assertEquals(CenterPress.NONE, hold.down(1_000, 1_000))
        assertEquals(CenterPress.LONG, hold.up(1_000, 1_900))
    }

    @Test
    fun `the next press starts fresh after a long one`() {
        val hold = CenterHold(longPressMs = 600)
        hold.down(1_000, 1_000)
        hold.down(1_000, 1_700)
        hold.up(1_000, 1_800)
        assertEquals(CenterPress.NONE, hold.down(5_000, 5_000))
        assertEquals(CenterPress.TAP, hold.up(5_000, 5_100))
    }

    @Test
    fun `an up with no down seen is judged by how long the key was held`() {
        val hold = CenterHold(longPressMs = 600)
        assertEquals(CenterPress.TAP, hold.up(2_000, 2_100))
        assertEquals(CenterPress.LONG, hold.up(3_000, 3_700))
    }

    @Test
    fun `browse mode toggles between pointer and elements`() {
        assertEquals(BrowseMode.ELEMENTS, BrowseMode.POINTER.toggled())
        assertEquals(BrowseMode.POINTER, BrowseMode.ELEMENTS.toggled())
    }

    @Test
    fun `element script verdicts parse from the quoted javascript result`() {
        assertEquals(ElementResult.MOVED, ElementResult.parse("\"ok\""))
        assertEquals(ElementResult.EDGE, ElementResult.parse("\"edge\""))
        assertEquals(ElementResult.EDIT, ElementResult.parse("\"edit\""))
        assertEquals(ElementResult.CLICKED, ElementResult.parse("\"click\""))
        assertEquals(ElementResult.NONE, ElementResult.parse("null"))
        assertEquals(ElementResult.NONE, ElementResult.parse(null))
    }

    @Test
    fun `element script exposes the calls the browser makes and no stray template marker`() {
        listOf("move:", "activate:", "clear:").forEach { assertTrue(it, ELEMENT_NAV_SCRIPT.contains(it)) }
        assertFalse(ELEMENT_NAV_SCRIPT.contains("\${'$'}{"))
    }
}
