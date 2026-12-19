package io.github.ngth1010v.campusradar.ingest

import io.github.ngth1010v.campusradar.domain.SourceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException

sealed interface FetchResult {
    data class Ok(
        val finalUrl: String,
        val bytes: ByteArray,
        val charset: String?,
        val contentType: String?,
        val etag: String?,
        val lastModified: String?,
    ) : FetchResult {
        fun html(): Document = Jsoup.parse(ByteArrayInputStream(bytes), charset, finalUrl)
        fun xml(): Document = Jsoup.parse(ByteArrayInputStream(bytes), charset, finalUrl, Parser.xmlParser())
        fun text(): String = String(bytes, charset?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8)
        val isFeed: Boolean get() = contentType?.let { "xml" in it || "rss" in it || "atom" in it } == true ||
            String(bytes, 0, minOf(bytes.size, 400)).let { "<rss" in it || "<feed" in it }
    }

    data object NotModified : FetchResult

    data class Failed(val status: SourceStatus, val detail: String?, val retryAfterMs: Long? = null) : FetchResult
}

/**
 * Plain GET with conditional headers, an honest User-Agent, a 2 MB cap, at most 5 same-or-upgraded-
 * scheme redirects and no cookies. TLS problems are reported, never bypassed.
 */
class HttpFetcher(private val client: OkHttpClient, private val userAgent: String) {

    suspend fun fetch(
        url: String,
        etag: String? = null,
        lastModified: String? = null,
        allowHttp: Boolean = false,
    ): FetchResult = withContext(Dispatchers.IO) {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            if (current.startsWith("http://") && !allowHttp) {
                return@withContext FetchResult.Failed(SourceStatus.HTTP_ERROR, DETAIL_INSECURE)
            }
            val req = Request.Builder().url(current)
                .header("User-Agent", userAgent)
                .header("Accept-Language", "vi,en;q=0.8")
                .header("Accept", "text/html,application/xhtml+xml,application/rss+xml,application/atom+xml,application/xml;q=0.9,*/*;q=0.5")
                .apply {
                    if (current == url) {
                        etag?.let { header("If-None-Match", it) }
                        lastModified?.let { header("If-Modified-Since", it) }
                    }
                }
                .get().build()
            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.isRedirect) {
                        val next = resp.header("Location")?.let { resp.request.url.resolve(it)?.toString() }
                            ?: return@withContext FetchResult.Failed(SourceStatus.HTTP_ERROR, "Bad redirect")
                        if (current.startsWith("https://") && next.startsWith("http://")) {
                            return@withContext FetchResult.Failed(SourceStatus.HTTP_ERROR, DETAIL_INSECURE)
                        }
                        current = next
                        return@repeat
                    }
                    return@withContext toResult(resp)
                }
            } catch (e: SSLException) {
                return@withContext FetchResult.Failed(SourceStatus.TLS_ERROR, e.javaClass.simpleName)
            } catch (e: CertificateException) {
                return@withContext FetchResult.Failed(SourceStatus.TLS_ERROR, e.javaClass.simpleName)
            } catch (e: UnknownHostException) {
                return@withContext FetchResult.Failed(SourceStatus.NETWORK, "Unknown host")
            } catch (e: IOException) {
                return@withContext FetchResult.Failed(SourceStatus.NETWORK, e.javaClass.simpleName)
            } catch (e: IllegalArgumentException) {
                return@withContext FetchResult.Failed(SourceStatus.HTTP_ERROR, "Bad URL")
            }
        }
        FetchResult.Failed(SourceStatus.HTTP_ERROR, "Too many redirects")
    }

    private fun toResult(resp: Response): FetchResult {
        if (resp.code == 304) return FetchResult.NotModified
        if (!resp.isSuccessful) {
            return FetchResult.Failed(SourceStatus.HTTP_ERROR, "HTTP ${resp.code}", retryAfterMs(resp.header("Retry-After")))
        }
        val body = resp.body ?: return FetchResult.Failed(SourceStatus.EMPTY_PAGE, null)
        val source = body.source()
        // Stream-abort beyond the cap instead of buffering an unbounded body.
        source.request(MAX_BYTES + 1)
        if (source.buffer.size > MAX_BYTES) return FetchResult.Failed(SourceStatus.HTTP_ERROR, "Page too large")
        val bytes = source.buffer.readByteArray()
        return FetchResult.Ok(
            finalUrl = resp.request.url.toString(),
            bytes = bytes,
            charset = body.contentType()?.charset()?.name(),
            contentType = body.contentType()?.toString(),
            etag = resp.header("ETag"),
            lastModified = resp.header("Last-Modified"),
        )
    }

    companion object {
        const val MAX_BYTES = 2L * 1024 * 1024
        const val MAX_REDIRECTS = 5
        const val DETAIL_INSECURE = "insecure"

        fun retryAfterMs(h: String?): Long? {
            if (h == null) return null
            h.trim().toLongOrNull()?.let { return it * 1000 }
            return runCatching {
                Duration.between(ZonedDateTime.now(), ZonedDateTime.parse(h, DateTimeFormatter.RFC_1123_DATE_TIME)).toMillis().coerceAtLeast(0)
            }.getOrNull()
        }
    }
}
