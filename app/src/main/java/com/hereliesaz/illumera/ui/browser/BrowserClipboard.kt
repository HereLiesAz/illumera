package com.hereliesaz.illumera.ui.browser

import com.google.gson.Gson
import com.google.gson.JsonParser

/*
 * Copy and paste for [InAppBrowser]. A TV remote has no text handles, so the page is scripted:
 * select a field's whole text, read what is selected, or write into the focused field.
 * Fields inside cross-origin frames are out of a script's reach.
 */

private const val IS_FIELD = """
  function isField(e){
    return !!e && (e.tagName === 'TEXTAREA' || e.isContentEditable ||
      (e.tagName === 'INPUT' && !/^(button|submit|reset|checkbox|radio|file|image|range|color|hidden)${'$'}/i.test(e.type)));
  }
"""

/**
 * Selects all the text of the field at a point, given as fractions of the viewport, or of the
 * outlined element when [point] is null. Answers "x,y" (fractions) where the field is, or "".
 */
internal fun selectFieldScript(point: Pair<Float, Float>?): String {
    val target = if (point == null) "window.__lumera && window.__lumera.current()"
    else "document.elementFromPoint(${point.first}*innerWidth, ${point.second}*innerHeight)"
    return """
(function(){$IS_FIELD
  var e = $target;
  if (!isField(e)) return '';
  e.focus();
  if (e.select) e.select();
  else { var r = document.createRange(); r.selectNodeContents(e); var s = getSelection(); s.removeAllRanges(); s.addRange(r); }
  var b = e.getBoundingClientRect();
  return ((b.left + Math.min(b.width, 160) / 2) / innerWidth) + ',' + (b.bottom / innerHeight);
})()
"""
}

/** The selected text, else the focused field's whole text. A password is never read. */
internal const val COPY_SCRIPT = """
(function(){$IS_FIELD
  var e = document.activeElement;
  if (isField(e) && !e.isContentEditable) {
    if (e.type === 'password') return '';
    var a = e.selectionStart, b = e.selectionEnd;
    return (a != null && b > a) ? e.value.substring(a, b) : e.value;
  }
  var s = String(getSelection());
  return s || (e && e.isContentEditable ? e.innerText : '');
})()
"""

/** Puts [text] into the focused field over its selection. Answers true when there was a field. */
internal fun pasteScript(text: String): String = """
(function(t){$IS_FIELD
  var e = document.activeElement;
  if (!isField(e)) return false;
  if (e.isContentEditable) return document.execCommand('insertText', false, t);
  var v = e.value, a = e.selectionStart, b = e.selectionEnd;
  if (a == null) { a = 0; b = v.length; }
  var proto = e.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
  // The native setter, so pages that watch their fields (React) see the change.
  Object.getOwnPropertyDescriptor(proto, 'value').set.call(e, v.slice(0, a) + t + v.slice(b));
  try { e.setSelectionRange(a + t.length, a + t.length); } catch (x) {}
  e.dispatchEvent(new Event('input', {bubbles: true}));
  e.dispatchEvent(new Event('change', {bubbles: true}));
  return true;
})(${Gson().toJson(text)})
"""

/** `evaluateJavascript` hands back a JSON value; this is its string, or "" for anything else. */
internal fun scriptString(raw: String?): String = runCatching {
    JsonParser.parseString(raw).takeIf { it.isJsonPrimitive }?.asString
}.getOrNull().orEmpty()

/** The "x,y" fractions of [selectFieldScript], or null when no field was there. */
internal fun scriptPoint(raw: String?): Pair<Float, Float>? {
    val parts = scriptString(raw).split(',').mapNotNull { it.toFloatOrNull() }
    return if (parts.size == 2) parts[0].coerceIn(0f, 1f) to parts[1].coerceIn(0f, 1f) else null
}
