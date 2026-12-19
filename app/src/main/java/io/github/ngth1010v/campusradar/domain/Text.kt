package io.github.ngth1010v.campusradar.domain

import java.security.MessageDigest
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Text cleanup shared by hashing, matching, filtering and prompt building. */
object TextNormalizer {
    private val marks = Regex("\\p{M}+")
    private val spaces = Regex("[ \\t\\u00A0]+")
    private val blankLines = Regex("\\n{3,}")
    // Zero-width and bidi controls, plus C0/C1 controls except \n and \t.
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\uFEFF\\u0000-\\u0008\\u000B-\\u001F\\u007F-\\u009F]")

    // Volatile noise that changes without the announcement changing.
    private val volatile = listOf(
        Regex("(lượt xem|luot xem|lượt truy cập|views?|hits?)\\s*[:：]?\\s*[\\d.,]+", RegexOption.IGNORE_CASE),
        Regex("\\d+\\s*(giây|phút|giờ|ngày|tuần|tháng)\\s*trước", RegexOption.IGNORE_CASE),
        Regex("\\d+\\s*(seconds?|minutes?|hours?|days?|weeks?)\\s*ago", RegexOption.IGNORE_CASE),
        Regex("\\b[A-Za-z0-9+/_-]{32,}={0,2}"), // CSRF tokens, session ids, cache-busters
    )

    /** Lowercase, diacritics removed, đ→d: "Hội thảo Đổi mới" → "hoi thao doi moi". */
    fun fold(s: String): String =
        marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
            .replace('đ', 'd').replace('Đ', 'D')
            .lowercase()

    fun stripInvisible(s: String): String = invisible.replace(s, "")

    /** Collapses runs of spaces, keeps paragraph breaks. */
    fun tidy(s: String): String =
        blankLines.replace(
            stripInvisible(Normalizer.normalize(s, Normalizer.Form.NFC))
                .replace("\r\n", "\n").replace('\r', '\n')
                .lines().joinToString("\n") { spaces.replace(it, " ").trim() },
            "\n\n",
        ).trim()

    /** The text a change hash is computed from: tidy, minus counters, "x minutes ago" and today's date. */
    fun forHash(s: String, today: LocalDate? = null): String {
        var t = tidy(s)
        for (r in volatile) t = r.replace(t, "")
        if (today != null) {
            for (p in listOf("dd/MM/yyyy", "d/M/yyyy", "dd-MM-yyyy", "yyyy-MM-dd")) {
                t = t.replace(today.format(DateTimeFormatter.ofPattern(p)), "")
            }
        }
        return Regex("\\s+").replace(t, " ").trim()
    }

    fun titleNorm(s: String): String = Regex("\\s+").replace(fold(s).replace(Regex("[^a-z0-9\\s]"), " "), " ").trim()
}

object ContentHasher {
    fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun ofText(text: String, today: LocalDate? = null): String = sha256(TextNormalizer.forHash(text, today))

    /** Listings change only when their set of announcement links changes, whatever the order. */
    fun ofLinks(links: Collection<String>): String = sha256(links.toSortedSet().joinToString("\n"))
}
