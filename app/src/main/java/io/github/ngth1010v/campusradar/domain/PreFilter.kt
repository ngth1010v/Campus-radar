package io.github.ngth1010v.campusradar.domain

/**
 * Cheap keyword gate before any AI call. Matching is diacritic-insensitive and on word boundaries,
 * so "han" (hạn) does not match "Hà Nội" folded to "ha noi" nor "thanh".
 */
class PreFilter(include: List<String>, exclude: List<String>) {
    private val includeRx = include.mapNotNull(::wordRegex)
    private val excludeRx = exclude.mapNotNull(::wordRegex)

    fun matches(title: String, text: String? = null): Boolean {
        val t = TextNormalizer.fold(title).trim()
        // Student lists and results: personal data, never events.
        if (LIST_TITLE_PREFIXES.any { t.startsWith(it) }) return false
        val head = TextNormalizer.fold(text.orEmpty().take(1000))
        if (excludeRx.any { it.containsMatchIn(t) || it.containsMatchIn(head) }) return false
        return includeRx.any { it.containsMatchIn(t) } || includeRx.any { it.containsMatchIn(head) }
    }

    companion object {
        val DEFAULT_INCLUDE = listOf(
            "thông báo", "hội thảo", "hội nghị", "seminar", "workshop", "đăng ký", "hạn", "hạn chót",
            "deadline", "lịch thi", "lịch học", "sự kiện", "cuộc thi", "tuyển", "học bổng", "talkshow",
            "webinar", "event", "register", "competition", "scholarship", "ngày hội", "tập huấn",
            "sinh hoạt công dân",
        )
        val LIST_TITLE_PREFIXES = listOf("danh sach", "ket qua")

        fun parseKeywords(csv: String): List<String> = csv.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

        private fun wordRegex(kw: String): Regex? {
            val f = TextNormalizer.fold(kw).trim()
            if (f.isEmpty()) return null
            return Regex("(?<![a-z0-9])" + Regex.escape(f) + "(?![a-z0-9])")
        }
    }
}
