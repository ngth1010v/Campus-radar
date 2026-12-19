package io.github.ngth1010v.campusradar.domain

/**
 * Removes personal data before text leaves the phone: school pages often publish student lists.
 * Emails, phone numbers and 8-10 digit student IDs are replaced; long tables of names are cut to
 * their header plus 3 rows.
 */
object Redactor {
    private val email = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val phone = Regex("(?<!\\d)(?:\\+84|0)(?:[\\s.-]?\\d){9,10}(?!\\d)")
    private val studentId = Regex("(?<![\\d/.-])\\d{8,10}(?![\\d/.-])")
    private val nameCell = Regex("^\\p{Lu}\\p{Ll}*(?:\\s+\\p{Lu}\\p{Ll}*){1,5}$")
    private const val MAX_TABLE_ROWS = 20

    fun redact(text: String): String {
        val noTables = truncateNameTables(text)
        return studentId.replace(phone.replace(email.replace(noTables, "[email]"), "[phone]"), "[id]")
    }

    /** Tables come from the extractor as "cell | cell" lines. */
    private fun truncateNameTables(text: String): String {
        val lines = text.lines()
        val out = ArrayList<String>(lines.size)
        var i = 0
        while (i < lines.size) {
            if (!isRow(lines[i])) { out += lines[i]; i++; continue }
            var j = i
            while (j < lines.size && isRow(lines[j])) j++
            val rows = lines.subList(i, j)
            val nameRows = rows.count { row -> row.split('|').any { nameCell.matches(it.trim()) } }
            if (rows.size > MAX_TABLE_ROWS && nameRows * 2 > rows.size) {
                out += rows.take(4)
                out += "[${rows.size - 4} rows removed]"
            } else {
                out += rows
            }
            i = j
        }
        return out.joinToString("\n")
    }

    private fun isRow(line: String) = line.contains(" | ")
}
