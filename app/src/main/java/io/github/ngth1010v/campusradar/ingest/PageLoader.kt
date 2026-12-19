package io.github.ngth1010v.campusradar.ingest

import io.github.ngth1010v.campusradar.domain.FetchMode
import io.github.ngth1010v.campusradar.domain.SourceStatus
import io.github.ngth1010v.campusradar.domain.UrlCanonicalizer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

sealed interface LoadResult {
    data class Page(
        val doc: Document,
        val finalUrl: String,
        val etag: String?,
        val lastModified: String?,
        val usedWebView: Boolean,
        val raw: FetchResult.Ok?,
    ) : LoadResult

    data object NotModified : LoadResult
    data class Failed(val status: SourceStatus, val detail: String?, val retryAfterMs: Long? = null) : LoadResult
}

/** robots.txt → per-host throttle → static fetch → WebView fallback when the page needs JavaScript. */
class PageLoader(
    private val http: HttpFetcher,
    private val webView: WebViewFetcher?,
    private val robots: RobotsPolicy,
    private val throttle: HostThrottle,
) {
    suspend fun load(
        url: String,
        mode: FetchMode = FetchMode.AUTO,
        allowHttp: Boolean = false,
        etag: String? = null,
        lastModified: String? = null,
    ): LoadResult {
        if (!robots.isAllowed(url)) return LoadResult.Failed(SourceStatus.BLOCKED_ROBOTS, null)
        val host = UrlCanonicalizer.host(url) ?: return LoadResult.Failed(SourceStatus.HTTP_ERROR, "Bad URL")
        throttle.await(host, robots.forUrl(url).crawlDelaySeconds)

        if (mode == FetchMode.WEBVIEW) return viaWebView(url)

        return when (val r = http.fetch(url, etag, lastModified, allowHttp)) {
            FetchResult.NotModified -> LoadResult.NotModified
            is FetchResult.Failed -> LoadResult.Failed(r.status, r.detail, r.retryAfterMs)
            is FetchResult.Ok -> {
                if (r.isFeed) return LoadResult.Page(r.xml(), r.finalUrl, r.etag, r.lastModified, false, r)
                val doc = r.html()
                val textLen = MainTextExtractor.extract(doc).text.length
                if (mode == FetchMode.AUTO && JsDetector.needsJs(doc, textLen)) {
                    val viaJs = viaWebView(r.finalUrl)
                    if (viaJs is LoadResult.Page) return viaJs
                    return LoadResult.Failed(SourceStatus.JS_REQUIRED, null)
                }
                if (textLen == 0 && doc.select("a[href]").isEmpty()) return LoadResult.Failed(SourceStatus.EMPTY_PAGE, null)
                LoadResult.Page(doc, r.finalUrl, r.etag, r.lastModified, false, r)
            }
        }
    }

    private suspend fun viaWebView(url: String): LoadResult {
        val html = webView?.fetch(url) ?: return LoadResult.Failed(SourceStatus.JS_REQUIRED, null)
        val doc = Jsoup.parse(html, url)
        if (MainTextExtractor.extract(doc).text.length < 50 && doc.select("a[href]").size < 3) {
            return LoadResult.Failed(SourceStatus.JS_REQUIRED, "Blocked")
        }
        return LoadResult.Page(doc, url, null, null, true, null)
    }

    suspend fun aiBlocked(url: String): Boolean = robots.forUrl(url).blocksAiCrawlers
}
