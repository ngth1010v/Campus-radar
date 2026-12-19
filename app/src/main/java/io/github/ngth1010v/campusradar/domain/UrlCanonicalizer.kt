package io.github.ngth1010v.campusradar.domain

import java.net.URI

object UrlCanonicalizer {
    private val dropParams = Regex("^(utm_.*|fbclid|gclid|mc_cid|mc_eid|sessionid|phpsessid|jsessionid|sid|_ga|ref)$", RegexOption.IGNORE_CASE)
    private val hasScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:(?!\\d)")
    private val pct = Regex("%([0-9A-Fa-f]{2})")
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private val secondLevel = setOf("edu", "com", "gov", "org", "net", "ac", "info", "name", "int", "health")

    /**
     * Canonical form used as an item key: lowercase scheme/host, no fragment, no tracking or session
     * params, sorted query, no trailing slash, unreserved percent-escapes decoded. Null if not http(s).
     */
    fun canonicalize(raw: String, base: String? = null): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val uri = try {
            val u = if (base != null) URI(base).resolve(URI(encodeSpaces(trimmed)))
            else URI(encodeSpaces(if (hasScheme.containsMatchIn(trimmed)) trimmed else "https://$trimmed"))
            u.normalize()
        } catch (e: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        val port = when {
            uri.port == -1 -> ""
            scheme == "http" && uri.port == 80 -> ""
            scheme == "https" && uri.port == 443 -> ""
            else -> ":${uri.port}"
        }
        var path = normalizeEscapes(uri.rawPath.orEmpty())
        if (path.length > 1) path = path.trimEnd('/')
        if (path == "/") path = ""
        val query = uri.rawQuery
            ?.split('&')
            ?.filter { it.isNotEmpty() && !dropParams.matches(it.substringBefore('=')) }
            ?.map { normalizeEscapes(it) }
            ?.sorted()
            ?.joinToString("&")
            .orEmpty()
        return buildString {
            append(scheme).append("://").append(host).append(port).append(path)
            if (query.isNotEmpty()) append('?').append(query)
        }
    }

    /** "student.uit.edu.vn" → "uit.edu.vn"; "www.example.com" → "example.com". */
    fun registrableDomain(host: String): String {
        val labels = host.lowercase().trimEnd('.').split('.')
        if (labels.size <= 2) return labels.joinToString(".")
        val take = if (labels.last().length == 2 && labels[labels.size - 2] in secondLevel) 3 else 2
        return labels.takeLast(take).joinToString(".")
    }

    fun host(url: String): String? = try { URI(url).host?.lowercase() } catch (e: Exception) { null }

    private fun encodeSpaces(s: String) = s.replace(" ", "%20")

    private fun normalizeEscapes(s: String): String = pct.replace(s) { m ->
        val c = m.groupValues[1].toInt(16).toChar()
        if (c in UNRESERVED) c.toString() else "%" + m.groupValues[1].uppercase()
    }
}
