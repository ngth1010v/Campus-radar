package io.github.ngth1010v.campusradar.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * One thing to draw on the calendar: an event's own time span, or its registration deadline.
 * All-day items use [start]/[end] dates only (end inclusive).
 */
data class CalItem(
    val eventId: Long,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val deadline: Boolean,
    val going: Boolean,
    val needsCheck: Boolean = false,
    val location: String? = null,
)

/** A timed item clipped to one day, with its side-by-side lane among overlapping items. */
data class DayPiece(val item: CalItem, val startMin: Int, val endMin: Int, val lane: Int, val lanes: Int)

/** Pure calendar math: periods, which items fall on a day, and overlap lanes. Weeks start on Monday. */
object CalendarLayout {
    const val DAY_MIN = 24 * 60
    /** Most zoomed-in view: 10 minutes fill the screen height. */
    const val MIN_SPAN_MIN = 10f
    const val DEADLINE_MIN = 30L
    const val DEFAULT_EVENT_MIN = 120L

    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Monday of every week row the month grid shows (4–6 rows). */
    fun monthWeeks(ym: YearMonth): List<LocalDate> {
        val first = weekStart(ym.atDay(1))
        val last = ym.atEndOfMonth()
        return generateSequence(first) { it.plusWeeks(1) }.takeWhile { !it.isAfter(last) }.toList()
    }

    /**
     * Calendar items for one event: its own span (if it has a start) and a deadline marker
     * that ends at the deadline (if it has one).
     */
    fun itemsOf(
        id: Long, title: String, start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean,
        deadline: LocalDateTime?, going: Boolean, needsCheck: Boolean = false, location: String? = null,
    ): List<CalItem> = buildList {
        if (start != null) {
            val e = when {
                allDay -> (end ?: start)
                end != null && end.isAfter(start) -> end
                else -> start.plusMinutes(DEFAULT_EVENT_MIN)
            }
            add(CalItem(id, title, start, e, allDay, deadline = false, going = going, needsCheck = needsCheck, location = location))
        }
        if (deadline != null) {
            add(CalItem(id, title, deadline.minusMinutes(DEADLINE_MIN), deadline, allDay = false, deadline = true, going = going, needsCheck = needsCheck))
        }
    }

    private fun touches(item: CalItem, day: LocalDate): Boolean =
        if (item.allDay) !day.isBefore(item.start.toLocalDate()) && !day.isAfter(item.end.toLocalDate())
        else item.start.isBefore(day.plusDays(1).atStartOfDay()) && item.end.isAfter(day.atStartOfDay())

    /** Everything on [day] for a month cell: all-day first, then by start time. */
    fun onDay(items: List<CalItem>, day: LocalDate): List<CalItem> =
        items.filter { touches(it, day) }.sortedWith(compareBy({ !it.allDay }, { it.start }, { it.deadline }))

    fun allDayOn(items: List<CalItem>, day: LocalDate): List<CalItem> = items.filter { it.allDay && touches(it, day) }

    /**
     * Timed items on [day], clipped to 00:00–24:00, each given a lane so overlapping items sit
     * side by side. Items in one overlap cluster share the same lane count.
     */
    fun piecesOn(items: List<CalItem>, day: LocalDate): List<DayPiece> {
        val dayStart = day.atStartOfDay()
        val raw = items.filter { !it.allDay && touches(it, day) }.map {
            val s = ChronoUnit.MINUTES.between(dayStart, it.start).coerceIn(0, DAY_MIN.toLong()).toInt()
            // Keep a few minutes of height so a zero-length item stays visible.
            val e = ChronoUnit.MINUTES.between(dayStart, it.end).coerceIn(0, DAY_MIN.toLong()).toInt().coerceAtLeast(s + 5)
            Triple(it, s, e)
        }.sortedWith(compareBy({ it.second }, { -it.third }))

        val out = ArrayList<DayPiece>(raw.size)
        var cluster = ArrayList<Pair<Triple<CalItem, Int, Int>, Int>>()
        val laneEnds = ArrayList<Int>()
        var clusterEnd = -1
        fun flush() {
            val lanes = laneEnds.size
            cluster.forEach { (t, lane) -> out += DayPiece(t.first, t.second, t.third, lane, lanes) }
            cluster = ArrayList(); laneEnds.clear()
        }
        for (t in raw) {
            if (t.second >= clusterEnd) flush()
            val free = laneEnds.indexOfFirst { it <= t.second }
            val lane = if (free >= 0) free.also { laneEnds[it] = t.third } else laneEnds.size.also { laneEnds += t.third }
            cluster += t to lane
            clusterEnd = maxOf(clusterEnd, t.third)
        }
        flush()
        return out
    }

    /** Minutes between time labels so labels stay at least [minGapPx] apart. */
    fun labelStep(spanMin: Float, heightPx: Float, minGapPx: Float): Int {
        val pxPerMin = heightPx / spanMin
        return listOf(5, 10, 15, 30, 60, 120, 180, 240).firstOrNull { it * pxPerMin >= minGapPx } ?: 360
    }

    /**
     * New visible window after a pinch/drag: zoom around [focusFrac] (0 = top, 1 = bottom of the view),
     * then pan by [panFrac] of the view height. Returns (startMin, spanMin), clamped to the day.
     */
    fun transform(startMin: Float, spanMin: Float, zoom: Float, focusFrac: Float, panFrac: Float): Pair<Float, Float> {
        val newSpan = (spanMin / zoom).coerceIn(MIN_SPAN_MIN, DAY_MIN.toFloat())
        val focusMin = startMin + focusFrac * spanMin
        val newStart = (focusMin - focusFrac * newSpan - panFrac * newSpan).coerceIn(0f, DAY_MIN - newSpan)
        return newStart to newSpan
    }

    /**
     * The window after the grid's top edge moves up by [topShiftPx] and its height goes from [fromHeightPx]
     * to [toHeightPx], keeping every time at the same screen height (same minutes per pixel, same offset).
     * Not clamped: the start can fall before 00:00; see [clampWindow].
     */
    fun regrow(startMin: Float, spanMin: Float, fromHeightPx: Float, toHeightPx: Float, topShiftPx: Float): Pair<Float, Float> {
        val pxPerMin = fromHeightPx / spanMin
        return (startMin - topShiftPx / pxPerMin) to toHeightPx / pxPerMin
    }

    /** [startMin]/[spanMin] moved and cut to fit inside the day. */
    fun clampWindow(startMin: Float, spanMin: Float): Pair<Float, Float> {
        val span = spanMin.coerceIn(MIN_SPAN_MIN, DAY_MIN.toFloat())
        return startMin.coerceIn(0f, DAY_MIN - span) to span
    }
}
