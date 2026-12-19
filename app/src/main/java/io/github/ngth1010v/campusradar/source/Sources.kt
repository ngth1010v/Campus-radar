package io.github.ngth1010v.campusradar.source

import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.domain.ContentHasher
import io.github.ngth1010v.campusradar.domain.FetchMode
import io.github.ngth1010v.campusradar.domain.SourceKind
import io.github.ngth1010v.campusradar.domain.SourceStatus
import io.github.ngth1010v.campusradar.domain.UrlCanonicalizer
import io.github.ngth1010v.campusradar.ingest.Feeds
import io.github.ngth1010v.campusradar.ingest.Link
import io.github.ngth1010v.campusradar.ingest.ListingLinkExtractor
import io.github.ngth1010v.campusradar.ingest.LoadResult
import io.github.ngth1010v.campusradar.ingest.MainTextExtractor
import io.github.ngth1010v.campusradar.ingest.PageContent
import io.github.ngth1010v.campusradar.ingest.PageLoader
import java.time.LocalDate

data class SourceItem(
    val key: String,
    val url: String,
    val title: String?,
    val publishedAt: LocalDate?,
    /** Known at poll time for pages and feeds; for listing entries it is computed when the detail is loaded. */
    val contentHash: String?,
)

sealed interface PollResult {
    data object NotModified : PollResult
    data class Items(
        val items: List<SourceItem>,
        val pageHash: String,
        val etag: String?,
        val lastModified: String?,
        val linkCount: Int,
        val textLength: Int,
        val usedWebView: Boolean,
    ) : PollResult
    data class Failed(val status: SourceStatus, val detail: String?, val retryAfterMs: Long? = null) : PollResult
}

sealed interface ItemLoad {
    data class Ok(val content: PageContent, val hash: String) : ItemLoad
    data class Failed(val status: SourceStatus, val detail: String?) : ItemLoad
}

/**
 * Where announcements come from. Everything after [poll] / [loadItem] is source-agnostic, so a later
 * GmailSource only has to implement these two.
 */
interface Source {
    suspend fun poll(): PollResult
    /** Re-fetches one item for extraction; nothing of it is stored except its hash. */
    suspend fun loadItem(url: String): ItemLoad
}

class SourceFactory(private val loader: PageLoader) {
    fun create(s: SourceEntity): Source = when (s.kind) {
        SourceKind.PAGE -> WebPageSource(s, loader)
        SourceKind.LISTING -> WebListingSource(s, loader)
        SourceKind.FEED -> FeedSource(s, loader)
    }
}

private suspend fun loadDetail(loader: PageLoader, s: SourceEntity, url: String): ItemLoad =
    when (val r = loader.load(url, if (s.fetchMode == FetchMode.WEBVIEW) FetchMode.WEBVIEW else FetchMode.AUTO, s.allowHttp)) {
        is LoadResult.Page -> MainTextExtractor.extract(r.doc).let { ItemLoad.Ok(it, ContentHasher.ofText(it.title + "\n" + it.text)) }
        is LoadResult.Failed -> ItemLoad.Failed(r.status, r.detail)
        LoadResult.NotModified -> ItemLoad.Failed(SourceStatus.HTTP_ERROR, "304")
    }

/** One page that is itself the announcement (or a page that gets edited in place). */
class WebPageSource(private val s: SourceEntity, private val loader: PageLoader) : Source {
    override suspend fun poll(): PollResult = when (val r = loader.load(s.url, s.fetchMode, s.allowHttp, s.etag, s.lastModified)) {
        LoadResult.NotModified -> PollResult.NotModified
        is LoadResult.Failed -> PollResult.Failed(r.status, r.detail, r.retryAfterMs)
        is LoadResult.Page -> {
            val c = MainTextExtractor.extract(r.doc)
            val hash = ContentHasher.ofText(c.title + "\n" + c.text)
            PollResult.Items(
                items = listOf(SourceItem(s.canonicalUrl, s.url, c.title, c.publishedAt, hash)),
                pageHash = hash, etag = r.etag, lastModified = r.lastModified,
                linkCount = c.links.size, textLength = c.text.length, usedWebView = r.usedWebView,
            )
        }
    }

    override suspend fun loadItem(url: String) = loadDetail(loader, s, url)
}

/** An announcement list: the set of links is the change signal, each new link is a new item. */
class WebListingSource(private val s: SourceEntity, private val loader: PageLoader) : Source {
    override suspend fun poll(): PollResult = when (val r = loader.load(s.url, s.fetchMode, s.allowHttp, s.etag, s.lastModified)) {
        LoadResult.NotModified -> PollResult.NotModified
        is LoadResult.Failed -> PollResult.Failed(r.status, r.detail, r.retryAfterMs)
        is LoadResult.Page -> {
            val links = ListingLinkExtractor.extract(r.doc, r.finalUrl, s.allowedHosts.split(','))
            PollResult.Items(
                items = links.map { SourceItem(it.url, it.url, it.text, null, null) },
                pageHash = ContentHasher.ofLinks(links.map(Link::url)), etag = r.etag, lastModified = r.lastModified,
                linkCount = links.size, textLength = MainTextExtractor.extract(r.doc).text.length, usedWebView = r.usedWebView,
            )
        }
    }

    override suspend fun loadItem(url: String) = loadDetail(loader, s, url)
}

/** RSS/Atom: GUIDs give reliable "new item" signals; title+summary hash gives edits. */
class FeedSource(private val s: SourceEntity, private val loader: PageLoader) : Source {
    override suspend fun poll(): PollResult {
        val feedUrl = s.feedUrl ?: s.url
        return when (val r = loader.load(feedUrl, FetchMode.STATIC, s.allowHttp, s.etag, s.lastModified)) {
            LoadResult.NotModified -> PollResult.NotModified
            is LoadResult.Failed -> PollResult.Failed(r.status, r.detail, r.retryAfterMs)
            is LoadResult.Page -> {
                val raw = r.raw
                if (raw == null || !raw.isFeed) return PollResult.Failed(SourceStatus.PARSER_SUSPECT, "Not a feed")
                val entries = Feeds.parse(r.doc)
                val items = entries.map {
                    SourceItem(it.key, it.url, it.title, it.publishedAt, ContentHasher.ofText(it.title + "\n" + it.summary))
                }
                PollResult.Items(
                    items = items,
                    pageHash = ContentHasher.sha256(items.joinToString("\n") { it.key + it.contentHash }),
                    etag = r.etag, lastModified = r.lastModified,
                    linkCount = items.size, textLength = 0, usedWebView = false,
                )
            }
        }
    }

    override suspend fun loadItem(url: String) = loadDetail(loader, s, url)
}

/** What the "Test URL" sheet shows before a source is saved. No AI involved. */
data class ProbeResult(
    val url: String,
    val title: String,
    val suggestedKind: SourceKind,
    val feedUrl: String?,
    val fetchMode: FetchMode,
    val allowHttp: Boolean,
    val itemCount: Int,
    val newest: List<Link>,
    val dates: List<String>,
    val attachments: List<Link>,
    val aiBlocked: Boolean,
)

sealed interface ProbeOutcome {
    data class Found(val result: ProbeResult) : ProbeOutcome
    data class Failed(val status: SourceStatus, val detail: String?) : ProbeOutcome
    data object InvalidUrl : ProbeOutcome
}

class SourceProber(private val loader: PageLoader, private val today: () -> LocalDate) {

    suspend fun probe(raw: String): ProbeOutcome {
        val canonical = UrlCanonicalizer.canonicalize(raw) ?: return ProbeOutcome.InvalidUrl
        // Try HTTPS first even when given http://; plain HTTP only as an explicit fallback.
        val httpsUrl = canonical.replaceFirst(Regex("^http://"), "https://")
        var allowHttp = false
        var r = loader.load(httpsUrl)
        var url = httpsUrl
        if (r is LoadResult.Failed && canonical.startsWith("http://") && r.status in setOf(SourceStatus.NETWORK, SourceStatus.TLS_ERROR)) {
            url = canonical; allowHttp = true
            r = loader.load(canonical, allowHttp = true)
        }
        val page = when (r) {
            is LoadResult.Page -> r
            is LoadResult.Failed -> return ProbeOutcome.Failed(r.status, r.detail)
            LoadResult.NotModified -> return ProbeOutcome.Failed(SourceStatus.HTTP_ERROR, "304")
        }
        val aiBlocked = loader.aiBlocked(url)
        val mode = if (page.usedWebView) FetchMode.WEBVIEW else FetchMode.AUTO

        if (page.raw?.isFeed == true) {
            val items = Feeds.parse(page.doc)
            return ProbeOutcome.Found(
                ProbeResult(
                    url = url, title = page.doc.selectFirst("channel > title, feed > title")?.text() ?: url,
                    suggestedKind = SourceKind.FEED, feedUrl = url, fetchMode = FetchMode.STATIC, allowHttp = allowHttp,
                    itemCount = items.size, newest = items.take(3).map { Link(it.url, it.title) }, dates = emptyList(),
                    attachments = emptyList(), aiBlocked = aiBlocked,
                ),
            )
        }

        val content = MainTextExtractor.extract(page.doc)
        val links = ListingLinkExtractor.extract(page.doc, page.finalUrl)
        var feed = Feeds.discover(page.doc).firstOrNull()
        if (feed == null && "wp-content" in page.doc.outerHtml()) {
            // WordPress almost always serves /feed/ even when the theme forgets to advertise it.
            feed = Feeds.commonPaths(url).firstOrNull()?.takeIf { (loader.load(it) as? LoadResult.Page)?.raw?.isFeed == true }
        }
        val listing = links.size >= 5
        val dates = io.github.ngth1010v.campusradar.domain.VnDateParser.findAll(content.text, content.publishedAt ?: today())
            .map { it.first.take(120) }.distinct().take(5)
        return ProbeOutcome.Found(
            ProbeResult(
                url = url, title = content.title.ifEmpty { url },
                suggestedKind = if (listing) SourceKind.LISTING else SourceKind.PAGE,
                feedUrl = feed, fetchMode = mode, allowHttp = allowHttp,
                itemCount = if (listing) links.size else 1,
                newest = if (listing) links.take(3) else listOf(Link(url, content.title)),
                dates = dates, attachments = content.attachments.take(5), aiBlocked = aiBlocked,
            ),
        )
    }
}
