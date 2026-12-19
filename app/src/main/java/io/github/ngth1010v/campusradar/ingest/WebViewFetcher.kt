package io.github.ngth1010v.campusradar.ingest

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.ngth1010v.campusradar.domain.UrlCanonicalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * Fallback for JS-rendered pages and JS cookie challenges: a hidden WebView, JS on, images/media/fonts
 * and third-party requests blocked, done when the page text stops growing for 1.5 s. One at a time,
 * destroyed after use. Returns the rendered outerHTML, or null on timeout/failure.
 */
class WebViewFetcher(private val context: Context, private val uaSuffix: String) {
    private val mutex = Mutex()

    suspend fun fetch(url: String): String? = mutex.withLock {
        withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.Main) { render(url) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun render(url: String): String? = suspendCancellableCoroutine { cont ->
        val handler = Handler(Looper.getMainLooper())
        val web = WebView(context.applicationContext)
        val site = UrlCanonicalizer.host(url)?.let(UrlCanonicalizer::registrableDomain)
        var finished = false

        fun done(html: String?) {
            if (finished) return
            finished = true
            handler.removeCallbacksAndMessages(null)
            web.stopLoading()
            web.destroy()
            if (cont.isActive) cont.resume(html)
        }

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkImage = true
            loadsImagesAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = WebSettings.getDefaultUserAgent(context) + " " + uaSuffix
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url
                val host = u.host?.lowercase() ?: return empty()
                val thirdParty = UrlCanonicalizer.registrableDomain(host) != site
                val heavy = BLOCKED_EXT.containsMatchIn(u.path.orEmpty())
                return if (thirdParty || heavy) empty() else null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                var lastLen = -1
                var stableSince = 0L
                val poll = object : Runnable {
                    override fun run() {
                        if (finished) return
                        view.evaluateJavascript("(document.body && document.body.innerText || '').length") { r ->
                            val len = r?.toIntOrNull() ?: 0
                            val now = System.currentTimeMillis()
                            if (len != lastLen || len == 0) { lastLen = len; stableSince = now }
                            if (len > 0 && now - stableSince >= STABLE_MS) {
                                view.evaluateJavascript("document.documentElement.outerHTML") { html ->
                                    done(runCatching { JSONArray("[$html]").getString(0) }.getOrNull())
                                }
                            } else {
                                handler.postDelayed(this, POLL_MS)
                            }
                        }
                    }
                }
                handler.postDelayed(poll, POLL_MS)
            }
        }
        cont.invokeOnCancellation { handler.post { done(null) } }
        web.loadUrl(url)
    }

    private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private companion object {
        const val TIMEOUT_MS = 25_000L
        const val STABLE_MS = 1_500L
        const val POLL_MS = 500L
        val BLOCKED_EXT = Regex("\\.(png|jpe?g|gif|webp|svg|ico|woff2?|ttf|otf|mp4|webm|mp3)$", RegexOption.IGNORE_CASE)
    }
}
