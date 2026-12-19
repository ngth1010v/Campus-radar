package io.github.ngth1010v.campusradar.ingest

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI

/** robots.txt rules for our agent ("CampusRadar") or "*", plus whether the site turns away AI crawlers. */
class RobotsTxt(text: String) {
    private data class Rule(val allow: Boolean, val pattern: Regex, val length: Int)
    private data class Group(val agents: List<String>, val rules: List<Rule>, val crawlDelay: Double?)

    private val groups: List<Group>
    private val ours: Group?

    init {
        val parsed = ArrayList<Group>()
        var agents = ArrayList<String>()
        var rules = ArrayList<Rule>()
        var delay: Double? = null
        var inRules = false
        fun flush() {
            if (agents.isNotEmpty()) parsed += Group(agents, rules, delay)
            agents = ArrayList(); rules = ArrayList(); delay = null; inRules = false
        }
        for (raw in text.lines()) {
            val line = raw.substringBefore('#').trim()
            val colon = line.indexOf(':').takeIf { it > 0 } ?: continue
            val field = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            when (field) {
                "user-agent" -> { if (inRules) flush(); agents += value.lowercase() }
                "allow", "disallow" -> {
                    inRules = true
                    if (value.isNotEmpty()) rules += Rule(field == "allow", toRegex(value), value.length)
                }
                "crawl-delay" -> { inRules = true; delay = value.toDoubleOrNull() }
            }
        }
        flush()
        groups = parsed
        ours = parsed.firstOrNull { g -> g.agents.any { it == AGENT } } ?: parsed.firstOrNull { "*" in it.agents }
    }

    fun isAllowed(pathAndQuery: String): Boolean {
        val g = ours ?: return true
        val best = g.rules.filter { it.pattern.containsMatchIn(pathAndQuery) }
            .maxWithOrNull(compareBy<Rule> { it.length }.thenBy { it.allow })
        return best?.allow ?: true
    }

    val crawlDelaySeconds: Double? get() = ours?.crawlDelay

    /** True if the site says Disallow: / to well-known AI crawlers (plan R3). */
    val blocksAiCrawlers: Boolean = groups.any { g ->
        g.agents.any { it in AI_AGENTS } && g.rules.any { !it.allow && it.length == 1 }
    }

    private fun toRegex(pattern: String): Regex {
        val anchored = pattern.endsWith("$")
        val body = pattern.removeSuffix("$").split('*').joinToString(".*") { Regex.escape(it) }
        return Regex("^" + body + if (anchored) "$" else "")
    }

    companion object {
        const val AGENT = "campusradar"
        val AI_AGENTS = setOf("gptbot", "chatgpt-user", "claudebot", "claude-web", "anthropic-ai", "ccbot", "google-extended", "perplexitybot", "bytespider")
        val ALLOW_ALL = RobotsTxt("")
    }
}

/** robots.txt per host, cached for 24 h in memory. A missing or failing robots.txt means "allowed". */
class RobotsPolicy(private val fetcher: HttpFetcher, private val clock: () -> Long = System::currentTimeMillis) {
    private val cache = HashMap<String, Pair<Long, RobotsTxt>>()
    private val mutex = Mutex()

    suspend fun forUrl(url: String): RobotsTxt {
        val uri = runCatching { URI(url) }.getOrNull() ?: return RobotsTxt.ALLOW_ALL
        val origin = "${uri.scheme}://${uri.rawAuthority}"
        mutex.withLock { cache[origin]?.takeIf { clock() - it.first < DAY_MS }?.let { return it.second } }
        val robots = when (val r = fetcher.fetch("$origin/robots.txt", allowHttp = true)) {
            is FetchResult.Ok -> if (r.contentType?.contains("html") == true) RobotsTxt.ALLOW_ALL else RobotsTxt(r.text())
            else -> RobotsTxt.ALLOW_ALL
        }
        mutex.withLock { cache[origin] = clock() to robots }
        return robots
    }

    suspend fun isAllowed(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return forUrl(url).isAllowed((uri.rawPath ?: "/").ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: ""))
    }

    private companion object { const val DAY_MS = 24 * 3600_000L }
}

/**
 * Keeps requests to one host at least max(Crawl-delay, 10 s) apart.
 * ponytail: one global lock, so all hosts wait in a single line; per-host locks if runs get long.
 */
class HostThrottle(private val clock: () -> Long = System::currentTimeMillis) {
    private val last = HashMap<String, Long>()
    private val mutex = Mutex()

    suspend fun await(host: String, crawlDelaySeconds: Double?) = mutex.withLock {
        val gap = maxOf(MIN_GAP_MS, ((crawlDelaySeconds ?: 0.0) * 1000).toLong()).coerceAtMost(MAX_GAP_MS)
        val wait = (last[host] ?: 0L) + gap - clock()
        if (wait > 0) delay(wait)
        last[host] = clock()
    }

    private companion object {
        const val MIN_GAP_MS = 10_000L
        const val MAX_GAP_MS = 60_000L
    }
}
