package io.github.ngth1010v.campusradar.util

import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.domain.toVnDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Thu 25/12 · 14:00–16:30 · Hall A". Dates always dd/MM, the format both languages use at school. */
object EventFormat {
    private val day get() = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.getDefault())
    private val dayYear get() = DateTimeFormatter.ofPattern("EEE dd/MM/yyyy", Locale.getDefault())
    private val time = DateTimeFormatter.ofPattern("HH:mm")

    fun line(e: EventEntity): String {
        val parts = ArrayList<String>()
        val start = e.startAt?.toVnDateTime()
        if (start != null) {
            val end = e.endAt?.toVnDateTime()
            // Year only when it is not this year, so an old or far date never passes as a near one.
            val startDay = if (start.year == java.time.LocalDate.now(io.github.ngth1010v.campusradar.domain.VN_ZONE).year) day else dayYear
            parts += buildString {
                append(start.format(startDay))
                if (!e.allDay) {
                    append(" · ").append(start.format(time))
                    if (end != null) {
                        append("–")
                        if (end.toLocalDate() != start.toLocalDate()) append(end.format(day)).append(' ')
                        append(end.format(time))
                    }
                } else if (end != null && end.toLocalDate() != start.toLocalDate()) {
                    append("–").append(end.format(day))
                }
            }
        } else if (e.regDeadlineAt != null) {
            parts += "⏰ " + dateTime(e.regDeadlineAt)
        }
        e.location?.let { parts += it }
        return parts.joinToString(" · ")
    }

    fun dateTime(ms: Long): String = ms.toVnDateTime().let { it.format(dayYear) + " " + it.format(time) }

    fun date(ms: Long): String = ms.toVnDateTime().format(dayYear)

    fun timeOf(ms: Long): String = ms.toVnDateTime().format(time)
}
