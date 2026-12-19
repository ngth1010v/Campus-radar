package io.github.ngth1010v.campusradar.ingest

import io.github.ngth1010v.campusradar.domain.TextNormalizer
import io.github.ngth1010v.campusradar.domain.UrlCanonicalizer
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class Link(val url: String, val text: String)

data class PageContent(
    val title: String,
    val text: String,
    val links: List<Link>,
    val attachments: List<Link>,
    val publishedAt: LocalDate?,
)

/** Main-text extraction with Jsoup: drop page chrome, find the content root, keep paragraphs and table rows. */
object MainTextExtractor {
    const val MAX_CHARS = 12_000

    private const val JUNK_TAGS = "script, style, noscript, nav, header, footer, aside, form, iframe, svg, button, select, template"
    private val junkClass = Regex("(^|[\\s_-])(menu|breadcrumbs?|share|social|comments?|sidebar|footer|navbar|nav|related|widget|banner|cookie|popup|advert|ads|pagination|pager)([\\s_-]|$)", RegexOption.IGNORE_CASE)
    private val contentRoots = listOf(
        "[itemprop=articleBody]", ".entry-content", ".field-name-body", ".field--name-body", ".node__content",
        ".post-content", ".article-content", ".news-detail", "article", "main", "[role=main]", "#content", ".content",
    )
    private val attachmentExt = Regex("\\.(pdf|docx?|xlsx?|pptx?|jpe?g|png|webp|zip|rar)(\\?|$)", RegexOption.IGNORE_CASE)
    private val blockTags = setOf(
        "p", "div", "section", "article", "li", "ul", "ol", "h1", "h2", "h3", "h4", "h5", "h6", "br", "tr", "table",
        "blockquote", "pre", "dd", "dt", "figure", "figcaption", "hr", "main",
    )

    fun extract(original: Document): PageContent {
        val doc = original.clone()
        val title = title(doc)
        val published = publishedDate(doc)
        clean(doc)
        val root = contentRoot(doc)
        val text = TextNormalizer.tidy(render(root)).take(MAX_CHARS)
        val links = root.select("a[href]").mapNotNull { a ->
            val url = UrlCanonicalizer.canonicalize(a.attr("abs:href")) ?: return@mapNotNull null
            Link(url, a.text().trim())
        }.distinctBy { it.url }
        return PageContent(
            title = title,
            text = text,
            links = links.filterNot { attachmentExt.containsMatchIn(it.url) },
            attachments = links.filter { attachmentExt.containsMatchIn(it.url) },
            publishedAt = published,
        )
    }

    fun clean(doc: Document) {
        doc.select(JUNK_TAGS).remove()
        doc.select("[class], [id]").filter { el ->
            el.tagName() !in setOf("body", "html", "main", "article") &&
                (junkClass.containsMatchIn(el.className()) || junkClass.containsMatchIn(el.id()))
        }.forEach { it.remove() }
    }

    fun contentRoot(doc: Document): Element {
        for (sel in contentRoots) {
            val el = doc.select(sel).maxByOrNull { it.text().length }
            if (el != null && el.text().length >= 80) return el
        }
        // Highest text-to-link density block.
        return doc.body().select("div, section, td").maxByOrNull { el ->
            val all = el.text().length
            val linked = el.select("a").sumOf { it.text().length }
            if (all == 0) 0.0 else (all - linked) * (1.0 - linked.toDouble() / all)
        } ?: doc.body()
    }

    private fun title(doc: Document): String =
        doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()?.ifEmpty { null }
            ?: doc.selectFirst("article h1, main h1, .entry-title, h1.title, h1")?.text()?.trim()?.ifEmpty { null }
            ?: doc.title().trim()

    private fun publishedDate(doc: Document): LocalDate? {
        val raw = doc.selectFirst("meta[property=article:published_time]")?.attr("content")
            ?: doc.selectFirst("meta[itemprop=datePublished]")?.attr("content")
            ?: doc.selectFirst("time[datetime]")?.attr("datetime")
            ?: return null
        return parseIsoDate(raw)
    }

    /** Paragraph breaks, "cell | cell" table rows, everything else as plain inline text. */
    fun render(root: Element): String {
        val sb = StringBuilder()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> {
                    val tag = node.tagName()
                    if (tag == "td" || tag == "th") {
                        if (node.elementSiblingIndex() > 0) sb.append(" | ")
                        sb.append(node.text())
                        return
                    }
                    if (tag in blockTags) sb.append('\n')
                    if (tag == "li") sb.append("• ")
                    node.childNodes().forEach(::walk)
                    if (tag in blockTags) sb.append('\n')
                }
            }
        }
        walk(root)
        return sb.toString()
    }
}

/** Announcement links on a listing page: inside the content region, same site, long enough text or a date nearby. */
object ListingLinkExtractor {
    private val navUrl = Regex("/(category|categories|tag|tags|chuyen-muc|danh-muc|page|trang|author|search|login|user|lien-he|contact)(/|$)|[?&](page|p|tag|cat)=|/feed/?$", RegexOption.IGNORE_CASE)
    private val dateNear = Regex("\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4}")
    private val nonHtml = Regex("\\.(pdf|docx?|xlsx?|pptx?|jpe?g|png|gif|webp|zip|rar|mp4|mp3)(\\?|$)", RegexOption.IGNORE_CASE)
    const val MIN_TEXT = 12
    private val heading = Regex("h[1-6]")

    fun extract(original: Document, pageUrl: String, allowedHosts: Collection<String> = emptyList()): List<Link> {
        val doc = original.clone()
        MainTextExtractor.clean(doc)
        val root = MainTextExtractor.contentRoot(doc).let { if (it.select("a[href]").size < 3) doc.body() else it }
        val pageCanonical = UrlCanonicalizer.canonicalize(pageUrl)
        val site = UrlCanonicalizer.host(pageUrl)?.let(UrlCanonicalizer::registrableDomain)
        val allowed = allowedHosts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return root.select("a[href]").mapNotNull { a ->
            val url = UrlCanonicalizer.canonicalize(a.attr("abs:href")) ?: return@mapNotNull null
            val host = UrlCanonicalizer.host(url) ?: return@mapNotNull null
            val sameSite = UrlCanonicalizer.registrableDomain(host) == site || allowed.any { host == it || host.endsWith(".$it") }
            if (!sameSite || url == pageCanonical || navUrl.containsMatchIn(url) || nonHtml.containsMatchIn(url)) return@mapNotNull null
            if (runCatching { java.net.URI(url).rawPath }.getOrNull().isNullOrEmpty()) return@mapNotNull null
            val text = a.text().trim().ifEmpty { a.attr("title").trim() }
            val context = a.parent()?.parent()?.text().orEmpty()
            if (text.length < MIN_TEXT && !dateNear.containsMatchIn(context)) return@mapNotNull null
            (a.parents().any { it.normalName().matches(heading) }) to Link(url, text)
        }.groupBy { it.second.url }.map { (_, same) ->
            // A heading link beats a longer "Read more about X" link to the same post.
            same.maxWith(compareBy({ it.first }, { it.second.text.length })).second
        }
    }
}

data class FeedItem(val key: String, val url: String, val title: String, val publishedAt: LocalDate?, val summary: String)

/** RSS 2.0 / Atom discovery and parsing (Jsoup's XML parser, no extra library). */
object Feeds {
    fun discover(doc: Document): List<String> =
        doc.select("link[rel=alternate][type~=(?i)(rss|atom)\\+xml]").mapNotNull { UrlCanonicalizer.canonicalize(it.attr("abs:href")) }.distinct()

    fun commonPaths(pageUrl: String): List<String> {
        val origin = runCatching { java.net.URI(pageUrl).let { "${it.scheme}://${it.rawAuthority}" } }.getOrNull() ?: return emptyList()
        return listOf("$origin/feed/", "$origin/rss.xml")
    }

    fun parse(xml: Document): List<FeedItem> {
        val rss = xml.select("item").map { it ->
            val link = it.selectFirst("link")?.text()?.trim().orEmpty()
            val guid = it.selectFirst("guid")?.text()?.trim()
            val url = UrlCanonicalizer.canonicalize(link) ?: link
            FeedItem(
                key = guid?.ifEmpty { null }?.let { g -> if (g.startsWith("http")) UrlCanonicalizer.canonicalize(g) ?: g else g } ?: url,
                url = url,
                title = it.selectFirst("title")?.text()?.trim().orEmpty(),
                publishedAt = it.selectFirst("pubDate")?.text()?.let(::parseFeedDate),
                summary = (it.selectFirst("description")?.text().orEmpty()).let { s -> org.jsoup.Jsoup.parse(s).text() },
            )
        }
        val atom = xml.select("entry").map {
            val href = (it.selectFirst("link[rel=alternate]") ?: it.selectFirst("link"))?.attr("href").orEmpty()
            val url = UrlCanonicalizer.canonicalize(href) ?: href
            FeedItem(
                key = it.selectFirst("id")?.text()?.trim()?.ifEmpty { null } ?: url,
                url = url,
                title = it.selectFirst("title")?.text()?.trim().orEmpty(),
                publishedAt = (it.selectFirst("published") ?: it.selectFirst("updated"))?.text()?.let(::parseIsoDate),
                summary = (it.selectFirst("summary") ?: it.selectFirst("content"))?.text()?.let { s -> org.jsoup.Jsoup.parse(s).text() }.orEmpty(),
            )
        }
        return (rss + atom).filter { it.url.startsWith("http") }
    }

    private fun parseFeedDate(s: String): LocalDate? =
        runCatching { ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).withZoneSameInstant(VN_ZONE).toLocalDate() }.getOrNull()
            ?: parseIsoDate(s)
}

/** Pages that are empty without JavaScript: SPA shells, Next/Nuxt, JS cookie challenges. */
object JsDetector {
    fun needsJs(doc: Document, mainTextLength: Int): Boolean {
        if (mainTextLength >= 200) return false
        val html = doc.outerHtml()
        val shell = listOf("#app", "#root", "#__next", "#__nuxt").any { sel -> doc.selectFirst(sel)?.let { it.text().isBlank() } == true }
        val framework = "__NEXT_DATA__" in html || "window.__NUXT__" in html || "ng-version" in html
        val noscript = doc.select("noscript").any { it.text().contains("javascript", ignoreCase = true) }
        val challenge = html.length < 3000 && ("document.cookie" in html || "location.reload" in html)
        return shell || framework || noscript || challenge
    }
}

fun parseIsoDate(raw: String): LocalDate? {
    val s = raw.trim()
    return runCatching { OffsetDateTime.parse(s).atZoneSameInstant(VN_ZONE).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
}
