package com.hereliesaz.illumera.ui.browser

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.offset
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A full-screen browser for pages the app hands off: addon configuration pages and the
 * sign-in and API-key pages of the integrations.
 *
 * A TV remote has no touch, so the D-pad drives a pointer: the arrows move it, OK clicks, and
 * pushing past the top or bottom edge scrolls the page (or, at the very top, reaches the
 * toolbar). A long press of OK swaps that for element selection ([BrowseMode.ELEMENTS]): the
 * arrows hop between the page's links, buttons and fields and OK activates the outlined one;
 * a long press again returns to the pointer. Clicking a text field brings up the system
 * keyboard; Back closes it, then goes back a page, then closes the browser.
 *
 * Addon install links (`stremio://...`, or a manifest address) are not loaded: they go to
 * [onAddonLink] and the browser closes, so a configuration page can finish by installing.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun InAppBrowser(
    url: String,
    onClose: () -> Unit,
    onAddonLink: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnClose by rememberUpdatedState(onClose)
    val latestOnAddonLink by rememberUpdatedState(onAddonLink)

    var web by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf("") }
    var pageUrl by remember { mutableStateOf(url) }
    var progress by remember { mutableFloatStateOf(0f) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    // Typing: the page's own view has focus so the keyboard can talk to it.
    var typing by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf(Offset(200f, 200f)) }
    var surface by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val surfaceFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var mode by remember { mutableStateOf(BrowseMode.POINTER) }
    val centerHold = remember { CenterHold() }
    // The toolbar owns focus while the viewer is on it; otherwise the surface must.
    var toolbarFocused by remember { mutableStateOf(false) }

    // Focus is the pointer's lifeline: without it the arrows go nowhere. Take it back whenever
    // nothing else is entitled to it (a page load, a field closing, the page grabbing it).
    fun reclaimFocus() {
        if (!typing && !toolbarFocused) runCatching { surfaceFocus.requestFocus() }
    }

    LaunchedEffect(Unit) {
        // The surface may not be attached on the first pass; keep asking until it takes.
        repeat(10) {
            if (runCatching { surfaceFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            delay(100)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            web?.apply { stopLoading(); destroy() }
            web = null
        }
    }

    fun stopTyping() {
        typing = false
        web?.let {
            context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0)
            it.isFocusableInTouchMode = false
            // Setting touch-mode focus made the view focusable outright; leave it that way and
            // it takes the arrow keys from the pointer for good.
            it.isFocusable = false
            it.clearFocus()
        }
        runCatching { surfaceFocus.requestFocus() }
    }

    BackHandler {
        val page = web
        when {
            typing -> stopTyping()
            page != null && page.canGoBack() -> page.goBack()
            else -> latestOnClose()
        }
    }

    fun startTyping(page: WebView) {
        typing = true
        page.isFocusableInTouchMode = true
        page.requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(page, 0)
    }

    fun click() {
        val page = web ?: return
        val now = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(now, now, action, cursor.x, cursor.y, 0)
            page.dispatchTouchEvent(event)
            event.recycle()
        }
        // If that landed in a text field, give the page focus so the keyboard types into it.
        scope.launch {
            delay(150)
            page.evaluateJavascript(
                "(function(){var a=document.activeElement;return !!a&&(a.isContentEditable||" +
                    "/^(INPUT|TEXTAREA|SELECT)\$/.test(a.tagName))})()"
            ) { editable ->
                if (editable == "true") startTyping(page)
            }
        }
    }

    // Runs one call of the element-selection script ([ELEMENT_NAV_SCRIPT]); [then] gets its verdict.
    fun elements(call: String, then: (ElementResult) -> Unit = {}) {
        val page = web ?: return
        page.evaluateJavascript("$ELEMENT_NAV_SCRIPT;window.__lumera.$call") { raw ->
            then(ElementResult.parse(raw))
        }
    }

    fun setMode(next: BrowseMode) {
        if (next == mode) return
        mode = next
        if (next == BrowseMode.ELEMENTS) elements("move('down')") else elements("clear()")
        Toast.makeText(
            context,
            if (next == BrowseMode.ELEMENTS) "Selecting page elements" else "Pointer",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun activateElement() = elements("activate()") { result ->
        if (result == ElementResult.EDIT) web?.let(::startTyping)
    }

    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
    // Where the copy and paste menu is open, in view pixels.
    var editMenu by remember { mutableStateOf<Offset?>(null) }

    fun copy() {
        web?.evaluateJavascript(COPY_SCRIPT) { raw ->
            val text = scriptString(raw)
            if (text.isEmpty()) Toast.makeText(context, "Nothing to copy", Toast.LENGTH_SHORT).show()
            else clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("text", text))
        }
    }

    fun paste() {
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (text.isNullOrEmpty()) {
            Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        web?.evaluateJavascript(pasteScript(text)) { done ->
            if (done != "true") Toast.makeText(context, "Select a text field first", Toast.LENGTH_SHORT).show()
        }
    }

    // Held OK over (or on) a text field selects its text and offers copy and paste there;
    // anywhere else it swaps the browse mode.
    fun longPress() {
        val page = web ?: return
        val point = if (mode == BrowseMode.POINTER && surface.width > 0 && surface.height > 0) {
            cursor.x / surface.width to cursor.y / surface.height
        } else null
        page.evaluateJavascript(selectFieldScript(point)) { raw ->
            val at = scriptPoint(raw)
            if (at == null) {
                setMode(mode.toggled())
            } else {
                // Focus, without the keyboard, is what draws the highlight.
                page.isFocusableInTouchMode = true
                page.requestFocus()
                editMenu = Offset(at.first * surface.width, at.second * surface.height)
            }
        }
    }

    fun closeEditMenu() {
        editMenu = null
        stopTyping()
    }

    // An arrow in element mode: on to the next element; at the edge, scroll the page instead
    // (and past the very top, on to the toolbar).
    fun moveElement(direction: String, step: Float) {
        val page = web ?: return
        elements("move('$direction')") { result ->
            if (result != ElementResult.EDGE) return@elements
            when {
                direction == "down" -> page.scrollBy(0, (step * 3).toInt())
                direction == "up" && page.canScrollVertically(-1) -> page.scrollBy(0, -(step * 3).toInt())
                direction == "up" -> focusManager.moveFocus(FocusDirection.Up)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .onFocusChanged { toolbarFocused = it.hasFocus },
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            BrowserButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", canGoBack) { web?.goBack() }
            BrowserButton(Icons.AutoMirrored.Filled.ArrowForward, "Forward", canGoForward) { web?.goForward() }
            BrowserButton(Icons.Default.Refresh, "Reload") { web?.reload() }
            BrowserButton(Icons.Default.ContentCopy, "Copy") { copy() }
            BrowserButton(Icons.Default.ContentPaste, "Paste") { paste() }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(
                    title.ifBlank { displayHost(pageUrl) },
                    color = MaterialTheme.colorScheme.onBackground,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (title.isNotBlank()) {
                    Text(
                        displayHost(pageUrl),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            BrowserButton(Icons.Default.Close, "Close") { latestOnClose() }
        }
        Box(
            Modifier.fillMaxWidth().height(3.dp)
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f))
        ) {
            if (progress in 0.01f..0.99f) {
                Box(
                    Modifier.fillMaxWidth(progress).height(3.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { surface = it }
                .focusRequester(surfaceFocus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (typing) return@onPreviewKeyEvent false
                    val page = web
                    val key = event.key
                    val native = event.nativeKeyEvent
                    val isCenter = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter
                    if (isCenter) {
                        // Held long enough, OK swaps the mode; released sooner, it is a click.
                        val press = when (event.type) {
                            KeyEventType.KeyDown -> centerHold.down(native.downTime, native.eventTime)
                            KeyEventType.KeyUp -> centerHold.up(native.downTime, native.eventTime)
                            else -> CenterPress.NONE
                        }
                        when (press) {
                            CenterPress.LONG -> longPress()
                            CenterPress.TAP -> if (mode == BrowseMode.POINTER) click() else activateElement()
                            CenterPress.NONE -> Unit
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = cursorStep(native.repeatCount)
                    if (mode == BrowseMode.ELEMENTS) {
                        val direction = when (key) {
                            Key.DirectionLeft -> "left"
                            Key.DirectionRight -> "right"
                            Key.DirectionUp -> "up"
                            Key.DirectionDown -> "down"
                            else -> return@onPreviewKeyEvent false
                        }
                        moveElement(direction, step)
                        return@onPreviewKeyEvent true
                    }
                    val maxX = (surface.width - 1).coerceAtLeast(0).toFloat()
                    val maxY = (surface.height - 1).coerceAtLeast(0).toFloat()
                    when (key) {
                        Key.DirectionLeft -> { cursor = cursor.copy(x = (cursor.x - step).coerceAtLeast(0f)); true }
                        Key.DirectionRight -> { cursor = cursor.copy(x = (cursor.x + step).coerceAtMost(maxX)); true }
                        Key.DirectionUp -> when {
                            cursor.y > 0f -> { cursor = cursor.copy(y = (cursor.y - step).coerceAtLeast(0f)); true }
                            page != null && page.canScrollVertically(-1) -> { page.scrollBy(0, -(step * 3).toInt()); true }
                            // Already at the top of the page: on to the toolbar.
                            else -> false
                        }
                        Key.DirectionDown -> when {
                            cursor.y < maxY -> { cursor = cursor.copy(y = (cursor.y + step).coerceAtMost(maxY)); true }
                            else -> { page?.scrollBy(0, (step * 3).toInt()); true }
                        }
                        else -> false
                    }
                }
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        // The pointer drives the page; the view itself only takes focus to type.
                        isFocusable = false
                        isFocusableInTouchMode = false
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.setSupportMultipleWindows(false)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress / 100f
                                // A page that grabbed focus for itself must give it back.
                                if (view.hasFocus() && !typing) reclaimFocus()
                            }
                            override fun onReceivedTitle(view: WebView, received: String?) {
                                title = received.orEmpty()
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                when (val action = classifyLink(request.url.toString())) {
                                    LinkAction.Load -> false
                                    LinkAction.Block -> true
                                    is LinkAction.InstallAddon -> {
                                        val handler = latestOnAddonLink
                                        if (handler != null) {
                                            handler(action.manifestUrl)
                                            latestOnClose()
                                        } else {
                                            Toast.makeText(ctx, "Addon links can't be installed from here.", Toast.LENGTH_LONG).show()
                                        }
                                        true
                                    }
                                }

                            override fun onPageStarted(view: WebView, address: String, favicon: Bitmap?) {
                                pageUrl = address
                                title = ""
                                canGoBack = view.canGoBack()
                                canGoForward = view.canGoForward()
                            }

                            override fun onPageFinished(view: WebView, address: String) {
                                reclaimFocus()
                                // A new page has no outlined element yet: pick its first.
                                if (mode == BrowseMode.ELEMENTS) {
                                    view.evaluateJavascript("$ELEMENT_NAV_SCRIPT;window.__lumera.move('down')", null)
                                }
                                pageUrl = address
                                canGoBack = view.canGoBack()
                                canGoForward = view.canGoForward()
                            }
                        }
                        if (canOpenInBrowser(url)) loadUrl(url)
                        web = this
                    }
                }
            )
            editMenu?.let { at ->
                Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(at.x.toInt(), at.y.toInt()) }) {
                    DropdownMenu(expanded = true, onDismissRequest = { closeEditMenu() }) {
                        com.hereliesaz.illumera.ui.audio.FollowNavigationSounds() // Menus are their own window.
                        DropdownMenuItem(text = { Text("Copy") }, onClick = { copy(); closeEditMenu() })
                        DropdownMenuItem(text = { Text("Paste") }, onClick = { paste(); closeEditMenu() })
                    }
                }
            }
            if (mode == BrowseMode.POINTER) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color.Black.copy(alpha = 0.55f), radius = 13.dp.toPx(), center = cursor)
                    drawCircle(Color.White, radius = 10.dp.toPx(), center = cursor)
                    drawCircle(Color.Black, radius = 4.dp.toPx(), center = cursor)
                }
            }
        }
        Text(
            when {
                typing -> "Typing · Back closes the keyboard"
                mode == BrowseMode.ELEMENTS ->
                    "Arrows select links and buttons · OK opens · Hold OK for the pointer, or to copy and paste in a text field"
                else -> "Arrows move the pointer · OK clicks · Hold OK to select elements, or to copy and paste in a text field · Up past the top reaches the toolbar"
            },
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        )
    }
}

/** A toolbar icon, named for screen readers; the focused one is filled so the remote can be followed. */
@Composable
private fun BrowserButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (focused) MaterialTheme.colorScheme.onBackground else Color.Transparent,
            contentColor = if (focused) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onBackground
        )
    ) {
        Icon(icon, contentDescription = label)
    }
}
