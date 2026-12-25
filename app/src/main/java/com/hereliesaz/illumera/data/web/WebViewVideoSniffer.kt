package com.hereliesaz.illumera.data.web

import android.annotation.SuppressLint
import android.content.Context
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the video on a page that builds its player with script, which reading the page's HTML
 * cannot see: the page is loaded in a hidden browser, the player is nudged to start, and the
 * address of the first video (HLS, DASH, MP4, WebM) the page or any of its frames asks for is
 * taken, as Stremio's web player does. The page's cookies and address go along as headers.
 * It plays what the page plays; it does not get past a login, a captcha or DRM.
 */
@Singleton
class WebViewVideoSniffer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun sniff(pageUrl: String, requestHeaders: Map<String, String> = emptyMap()): ResolvedWebVideo? {
        if (!pageUrl.startsWith("http", ignoreCase = true)) return null
        // A WebView lives on the main thread.
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(SNIFF_TIMEOUT_MS) { watch(pageUrl, requestHeaders) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun watch(pageUrl: String, requestHeaders: Map<String, String>): ResolvedWebVideo? {
        // Keep the headers from the exact WebView request that successfully asked for each
        // candidate. Cross-origin iframe players often require their own Referer/Origin/auth.
        val found = java.util.Collections.synchronizedMap(LinkedHashMap<String, Map<String, String>>())
        val first = CompletableDeferred<Unit>()
        fun note(address: String?, headers: Map<String, String> = emptyMap()) {
            val url = address?.trim().orEmpty()
            if (!isSniffableVideoUrl(url)) return
            val added = synchronized(found) {
                if (found.containsKey(url)) false
                else {
                    found[url] = headers.toMap()
                    true
                }
            }
            if (added) first.complete(Unit)
        }
        val web = WebView(context)
        try {
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                userAgentString = BROWSER_USER_AGENT
                allowFileAccess = false
                allowContentAccess = false
                setSupportMultipleWindows(false)
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
            web.webChromeClient = object : WebChromeClient() {
                // A page's pop-up is an advert, not the video.
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?) = false
            }
            web.webViewClient = object : WebViewClient() {
                // Runs on a worker thread for every request the page and its frames make.
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    note(request.url.toString(), request.requestHeaders)
                    return null
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !request.url.scheme.orEmpty().lowercase().let { it == "http" || it == "https" }
            }
            web.loadUrl(pageUrl, requestHeaders)
            return coroutineScope {
                // Players wait for a tap or for the page to settle: keep nudging until one starts.
                val nudger = launch {
                    delay(NUDGE_FIRST_MS)
                    while (isActive && !first.isCompleted) {
                        web.evaluateJavascript(NUDGE_SCRIPT) { note(it?.trim('"')) }
                        delay(NUDGE_EVERY_MS)
                    }
                }
                first.await()
                nudger.cancel()
                // A master playlist or a better quality often follows the first request.
                delay(SETTLE_MS)
                val candidates = synchronized(found) { found.keys.toList() }
                val best = pickBestVideo(candidates) ?: return@coroutineScope null
                val mediaRequestHeaders = synchronized(found) { found[best].orEmpty() }
                val cookies = CookieManager.getInstance().getCookie(best)
                    ?: CookieManager.getInstance().getCookie(pageUrl)
                ResolvedWebVideo(
                    best,
                    playbackHeaders(pageUrl) + requestHeaders + mediaRequestHeaders +
                        listOfNotNull(cookies?.let { "Cookie" to it })
                )
            }
        } finally {
            web.stopLoading()
            web.destroy()
        }
    }

    private companion object {
        const val SNIFF_TIMEOUT_MS = 25_000L
        const val NUDGE_FIRST_MS = 1_500L
        const val NUDGE_EVERY_MS = 2_000L
        const val SETTLE_MS = 1_200L
    }
}

/**
 * Starts whatever player the page has, as a tap would: plays its `<video>` elements (muted, so
 * autoplay is allowed), presses the common big "play" buttons and age-gate "enter" buttons.
 * Returns the address of the first `<video>` that has one, or an empty string.
 */
internal const val NUDGE_SCRIPT = """
(function(){
  var src = '';
  try {
    document.querySelectorAll('video').forEach(function(v){
      try { v.muted = true; v.play(); } catch (e) {}
      if (!src) src = v.currentSrc || v.src || '';
    });
    ['.vjs-big-play-button', '.jw-icon-display', '.plyr__control--overlaid', '.ytp-large-play-button',
     '.fp-play', '.fluid_control_playpause', '[aria-label="Play"]', '[class*="big-play"]',
     '[class*="play-btn"]', '[class*="play_button"]', '[class*="PlayButton"]'].forEach(function(sel){
      try { var e = document.querySelector(sel); if (e) e.click(); } catch (x) {}
    });
    document.querySelectorAll('[id*="age" i] a, [id*="age" i] button, [class*="age" i] a, [class*="age" i] button, [class*="disclaimer" i] a, [class*="disclaimer" i] button')
      .forEach(function(b){
        if (/^\s*(enter|i am 18|i'm 18|i am over 18|yes|agree|continue)/i.test(b.textContent || '')) { try { b.click(); } catch (x) {} }
      });
  } catch (e) {}
  return src;
})()
"""
