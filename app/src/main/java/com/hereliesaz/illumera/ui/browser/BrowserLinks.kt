package com.hereliesaz.illumera.ui.browser

/** What the in-app browser does with an address a page is about to load. */
internal sealed interface LinkAction {
    /** Load it in the page. */
    data object Load : LinkAction

    /** An addon install link: hand [manifestUrl] (an https address) to the addon installer. */
    data class InstallAddon(val manifestUrl: String) : LinkAction

    /** Not something a page here may open (intent://, file://, market://, and so on). */
    data object Block : LinkAction
}

/**
 * Addon configuration pages end in an Install button that points at `stremio://host/.../manifest.json`
 * (or at the manifest over https). Those are caught, not loaded, so the app can install the addon.
 */
internal fun classifyLink(url: String): LinkAction {
    val address = url.trim()
    val scheme = schemeOf(address)
    return when (scheme) {
        "stremio" -> installFor("https://" + address.substringAfter("://"))
        "stremios" -> installFor("https://" + address.substringAfter("://"))
        "http", "https" ->
            if (address.substringBefore('?').substringBefore('#').endsWith("/manifest.json", ignoreCase = true))
                LinkAction.InstallAddon(address)
            else LinkAction.Load
        "about", "blob", "data" -> LinkAction.Load
        else -> LinkAction.Block
    }
}

private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")

private fun schemeOf(address: String): String =
    SCHEME.find(address)?.groupValues?.get(1)?.lowercase().orEmpty()

private fun installFor(https: String): LinkAction =
    if (https.substringBefore('?').endsWith("/manifest.json", ignoreCase = true)) LinkAction.InstallAddon(https)
    else LinkAction.InstallAddon(https.substringBefore('?').trimEnd('/') + "/manifest.json" +
        https.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" })

/** True for an address the browser may be opened on at all. */
internal fun canOpenInBrowser(url: String): Boolean {
    val scheme = schemeOf(url.trim())
    return scheme == "http" || scheme == "https"
}

/** The part of an address worth showing in the toolbar: the host, without `www.`. */
internal fun displayHost(url: String): String =
    url.substringAfter("://", url).substringBefore('/').substringBefore('?').removePrefix("www.")

/** How far the cursor moves per key press: slow for a tap, faster the longer a key is held. */
internal fun cursorStep(repeatCount: Int): Float = when {
    repeatCount < 3 -> 14f
    repeatCount < 8 -> 28f
    else -> 56f
}

/** How the remote drives the page: a free pointer, or a hop from one link or button to the next. */
internal enum class BrowseMode {
    POINTER,
    ELEMENTS;

    fun toggled(): BrowseMode = if (this == POINTER) ELEMENTS else POINTER
}

/** What a press of the centre key amounts to once it is released (or held long enough). */
internal enum class CenterPress { NONE, LONG, TAP }

/** How long the centre key is held to swap [BrowseMode]. */
internal const val CENTER_LONG_PRESS_MS = 600L

/**
 * Tells a tap of the centre key from a long press, from the key events alone. A long press is
 * reported once, as soon as the hold is long enough (the repeats a held key sends), or on release
 * for a remote that sends none. Its release is then not a tap.
 */
internal class CenterHold(private val longPressMs: Long = CENTER_LONG_PRESS_MS) {
    private var downTime = NO_PRESS
    private var fired = false

    /** A key-down (or repeat) of the press that began at [pressStart]. */
    fun down(pressStart: Long, eventTime: Long): CenterPress {
        if (downTime != pressStart) {
            downTime = pressStart
            fired = false
        }
        if (!fired && eventTime - pressStart >= longPressMs) {
            fired = true
            return CenterPress.LONG
        }
        return CenterPress.NONE
    }

    /** The release of the press that began at [pressStart]. */
    fun up(pressStart: Long, eventTime: Long): CenterPress {
        val result = when {
            downTime != pressStart && eventTime - pressStart >= longPressMs -> CenterPress.LONG
            downTime != pressStart -> CenterPress.TAP
            fired -> CenterPress.NONE
            eventTime - pressStart >= longPressMs -> CenterPress.LONG
            else -> CenterPress.TAP
        }
        downTime = NO_PRESS
        fired = false
        return result
    }

    private companion object {
        const val NO_PRESS = Long.MIN_VALUE
    }
}

/** What the page script says after a move or an activation (see [ELEMENT_NAV_SCRIPT]). */
internal enum class ElementResult {
    MOVED, EDGE, CLICKED, EDIT, NONE;

    companion object {
        /** `evaluateJavascript` hands back the script's string result, JSON-quoted. */
        fun parse(raw: String?): ElementResult = when (raw?.trim('"')) {
            "ok" -> MOVED
            "edge" -> EDGE
            "click" -> CLICKED
            "edit" -> EDIT
            else -> NONE
        }
    }
}

/**
 * Page script behind [BrowseMode.ELEMENTS]: outlines one link, button or field at a time and
 * moves the outline to the nearest one in the direction asked, so the arrow pad can walk a page
 * the way a mouse cannot be steered. Safe to inject again on the same page.
 * `__lumera.move('left'|'right'|'up'|'down')` returns "ok" or "edge"; `activate()` returns
 * "click", "edit" (a text field, which the app then types into) or "none"; `clear()` removes the
 * outline.
 */
internal const val ELEMENT_NAV_SCRIPT = """
(function(){
  if (window.__lumera) return;
  var SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],[role=tab],[role=menuitem],[role=checkbox],[onclick],[tabindex]:not([tabindex="-1"]),[contenteditable=""],[contenteditable="true"]';
  var cur = null;
  function visible(el){
    var r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4) return false;
    var s = getComputedStyle(el);
    if (s.visibility === 'hidden' || s.display === 'none' || parseFloat(s.opacity) === 0) return false;
    return r.bottom > 0 && r.right > 0 && r.top < innerHeight && r.left < innerWidth;
  }
  function all(){ return Array.prototype.filter.call(document.querySelectorAll(SEL), visible); }
  function centre(r){ return {x: r.left + r.width / 2, y: r.top + r.height / 2}; }
  function unmark(){
    if (cur) { cur.style.outline = cur.__lo || ''; cur.style.outlineOffset = cur.__lof || ''; }
    cur = null;
  }
  function mark(el){
    unmark();
    cur = el;
    el.__lo = el.style.outline; el.__lof = el.style.outlineOffset;
    el.style.outline = '3px solid #fff'; el.style.outlineOffset = '2px';
    el.scrollIntoView({block: 'nearest', inline: 'nearest'});
  }
  window.__lumera = {
    current: function(){ return cur; },
    move: function(dir){
      var els = all();
      if (!els.length) return 'edge';
      var from = (cur && document.contains(cur) && visible(cur)) ? cur : null;
      if (!from) {
        els.sort(function(a, b){
          var A = a.getBoundingClientRect(), B = b.getBoundingClientRect();
          return (A.top - B.top) || (A.left - B.left);
        });
        mark(els[0]);
        return 'ok';
      }
      var fc = centre(from.getBoundingClientRect()), best = null, bestScore = Infinity;
      els.forEach(function(el){
        if (el === from || from.contains(el) || el.contains(from)) return;
        var c = centre(el.getBoundingClientRect()), dx = c.x - fc.x, dy = c.y - fc.y, main, cross;
        if (dir === 'left') { main = -dx; cross = Math.abs(dy); }
        else if (dir === 'right') { main = dx; cross = Math.abs(dy); }
        else if (dir === 'up') { main = -dy; cross = Math.abs(dx); }
        else { main = dy; cross = Math.abs(dx); }
        if (main < 2) return;
        var score = main + 2 * cross;
        if (score < bestScore) { bestScore = score; best = el; }
      });
      if (!best) return 'edge';
      mark(best);
      return 'ok';
    },
    activate: function(){
      if (!cur || !document.contains(cur)) return 'none';
      var tag = cur.tagName;
      cur.focus();
      if (tag === 'TEXTAREA' || cur.isContentEditable ||
          (tag === 'INPUT' && !/^(button|submit|reset|checkbox|radio|file|image|range|color)${'$'}/i.test(cur.type))) return 'edit';
      cur.click();
      return 'click';
    },
    clear: function(){ unmark(); }
  };
})();
"""
