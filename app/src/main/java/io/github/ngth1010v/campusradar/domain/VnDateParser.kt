package io.github.ngth1010v.campusradar.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Deterministic parser for Vietnamese date/time phrases ("14h00 ngày 25/12/2026", "từ 8:00 đến 11:30,
 * Thứ Năm tuần sau", "ngày 25 tháng 12 năm 2026"). Used to cross-check the model and to preview
 * dates without any AI call. Day/month order is always dd/mm.
 */
object VnDateParser {

    data class Result(
        val date: LocalDate,
        val time: LocalTime?,
        val endDate: LocalDate?,
        val endTime: LocalTime?,
        val yearInferred: Boolean,
        val relative: Boolean,
        val weekdayMismatch: Boolean,
    ) {
        val start: LocalDateTime get() = date.atTime(time ?: LocalTime.MIDNIGHT)
        val end: LocalDateTime? get() = endTime?.let { (endDate ?: date).atTime(it) } ?: endDate?.atStartOfDay()
    }

    private data class DateHit(
        val range: IntRange,
        val date: LocalDate,
        val endDate: LocalDate?,
        val yearInferred: Boolean,
        val relative: Boolean,
        val explicit: Boolean,
    )

    private data class TimeHit(val range: IntRange, val time: LocalTime)

    private val rangeRx = Regex("(?<![\\d:/.,])(\\d{1,2})\\s*-\\s*(\\d{1,2})\\s*[/.](\\d{1,2})(?:\\s*[/.]\\s*(\\d{4}|\\d{2}))?(?![\\d/])")
    private val wordsRx = Regex("(?<!\\d)(\\d{1,2})\\s*thang\\s*(\\d{1,2})(?:\\s*(?:nam|,)?\\s*(\\d{4}))?(?!\\d)")
    private val dmyRx = Regex("(?<![\\d:/.,])(\\d{1,2})\\s*([/.-])\\s*(\\d{1,2})(?:\\s*\\2\\s*(\\d{4}|\\d{2}))?(?![\\d/]|\\s*(?:h|g|gio)(?![a-z])|:)")
    private val weekdayRx = Regex("(?<![a-z])(thu\\s*(hai|ba|tu|nam|sau|bay|[2-7])|chu\\s*nhat|cn)(?![a-z0-9])(?:\\s*,?\\s*tuan\\s*(sau|toi|nay))?")
    private val dayWordRx = Regex("(?<![a-z])(hom nay|ngay mai|ngay kia)(?![a-z])")
    private val timeRx = Regex("(?<![\\d/.:])(\\d{1,2})\\s*(?:(?:gio|h|g)\\s*(\\d{2})?(?![a-z\\d])|:(\\d{2})(?!\\d))")
    private val rangeGap = Regex("^\\s*(?:-|den|toi|~|>)\\s*(?:ngay\\s*)?$")
    // "tối" (evening) and "tới" (until) fold to the same "toi": a time right after it means "until".
    private val pmAfter = Regex("^\\s*(?:\\d{2}\\s*(?:phut)?)?\\s*(chieu|toi)(?![a-z])(?!\\s*\\d{1,2}\\s*(?:h|g|gio|:))")
    // "tối 7h" is evening, but "8h tới 11h" is a range: no time may come right before "toi".
    private val pmBefore = Regex("(?<![a-z])(chieu|(?<!\\d(?:h|g|gio)?\\s?)toi)\\s*$")

    fun parse(phrase: String, anchor: LocalDate): Result? {
        val f = prepare(phrase)
        val dates = findDates(f, anchor)
        val first = dates.firstOrNull() ?: return null
        val times = findTimes(f, dates)
        // The time that belongs to the first date: the closest one, preferring those right before it.
        val (time, endTime) = pickTimes(f, times)
        var endDate = first.endDate
        val second = dates.getOrNull(1)
        if (endDate == null && second != null &&
            rangeGap.matches(f.substring(first.range.last + 1, second.range.first))
        ) endDate = second.date
        return Result(
            date = first.date,
            time = time,
            endDate = endDate,
            endTime = endTime,
            yearInferred = first.yearInferred,
            relative = first.relative,
            weekdayMismatch = first.explicit && weekdayMismatch(f, first),
        )
    }

    /** Every dated line in a longer text, for previews ("detected dates") and the offline demo provider. */
    fun findAll(text: String, anchor: LocalDate): List<Pair<String, Result>> =
        text.lines().mapNotNull { line -> parse(line, anchor)?.let { line.trim() to it } }

    private fun prepare(s: String) = TextNormalizer.fold(s).replace('–', '-').replace('—', '-')

    private fun findDates(f: String, anchor: LocalDate): List<DateHit> {
        val hits = ArrayList<DateHit>()
        fun overlaps(r: IntRange) = hits.any { it.range.first <= r.last && r.first <= it.range.last }

        for (m in rangeRx.findAll(f)) {
            val (d1, d2, mo, y) = m.destructured
            val start = makeDate(d1.toInt(), mo.toInt(), y, anchor) ?: continue
            val end = runCatching { start.first.withDayOfMonth(d2.toInt()) }.getOrNull() ?: continue
            if (end < start.first) continue
            hits += DateHit(m.range, start.first, end, start.second, false, true)
        }
        for (m in wordsRx.findAll(f)) {
            if (overlaps(m.range)) continue
            val (d, mo, y) = m.destructured
            val (date, inferred) = makeDate(d.toInt(), mo.toInt(), y, anchor) ?: continue
            hits += DateHit(m.range, date, null, inferred, false, true)
        }
        for (m in dmyRx.findAll(f)) {
            if (overlaps(m.range)) continue
            val d = m.groupValues[1].toInt()
            val sep = m.groupValues[2]
            val mo = m.groupValues[3].toInt()
            val y = m.groupValues[4]
            if (sep == "." && y.isEmpty()) continue // "8.5" is a score, not 8 May
            val (date, inferred) = makeDate(d, mo, y, anchor) ?: continue
            hits += DateHit(m.range, date, null, inferred, false, true)
        }
        if (hits.isEmpty()) {
            weekdayRx.find(f)?.let { m ->
                val dow = weekdayOf(m.groupValues[1]) ?: return@let
                val monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val date = when (m.groupValues[3]) {
                    "sau", "toi" -> monday.plusWeeks(1).plusDays(dow.value - 1L)
                    "nay" -> monday.plusDays(dow.value - 1L)
                    else -> anchor.with(TemporalAdjusters.nextOrSame(dow))
                }
                hits += DateHit(m.range, date, null, false, true, false)
            }
            dayWordRx.find(f)?.let { m ->
                val date = when (m.value) {
                    "hom nay" -> anchor
                    "ngay mai" -> anchor.plusDays(1)
                    else -> anchor.plusDays(2)
                }
                hits += DateHit(m.range, date, null, false, true, false)
            }
        }
        return hits.sortedBy { it.range.first }
    }

    private fun makeDate(d: Int, m: Int, y: String, anchor: LocalDate): Pair<LocalDate, Boolean>? {
        if (d !in 1..31 || m !in 1..12) return null
        return if (y.isNotEmpty()) {
            val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
            runCatching { LocalDate.of(year, m, d) }.getOrNull()?.let { it to false }
        } else {
            // Year missing: the next occurrence on or after the anchor.
            var date = runCatching { LocalDate.of(anchor.year, m, d) }.getOrNull()
                ?: runCatching { LocalDate.of(anchor.year + 1, m, d) }.getOrNull() ?: return null
            if (date < anchor) date = runCatching { date.plusYears(1) }.getOrNull() ?: return null
            date to true
        }
    }

    private fun findTimes(f: String, dates: List<DateHit>): List<TimeHit> = timeRx.findAll(f).mapNotNull { m ->
        if (dates.any { it.explicit && it.range.first <= m.range.last && m.range.first <= it.range.last }) return@mapNotNull null
        var h = m.groupValues[1].toInt()
        val min = (m.groupValues[2].ifEmpty { m.groupValues[3] }).ifEmpty { "0" }.toInt()
        if (h > 23 || min > 59) return@mapNotNull null
        val after = f.substring(m.range.last + 1).take(14)
        val before = f.substring(0, m.range.first).takeLast(8)
        if (h in 1..11 && (pmAfter.containsMatchIn(after) || pmBefore.containsMatchIn(before))) h += 12
        TimeHit(m.range, LocalTime.of(h, min))
    }.toList()

    private fun pickTimes(f: String, times: List<TimeHit>): Pair<LocalTime?, LocalTime?> {
        val t1 = times.firstOrNull() ?: return null to null
        val t2 = times.getOrNull(1)
        val end = if (t2 != null && rangeGap.matches(f.substring(t1.range.last + 1, t2.range.first))) t2.time else null
        return t1.time to end
    }

    private fun weekdayMismatch(f: String, hit: DateHit): Boolean {
        val before = f.substring(maxOf(0, hit.range.first - 25), hit.range.first)
        val after = f.substring(hit.range.last + 1, minOf(f.length, hit.range.last + 16))
        val stated = weekdayRx.findAll(before).lastOrNull()?.groupValues?.get(1)
            ?: weekdayRx.find(after)?.takeIf { it.range.first <= 4 }?.groupValues?.get(1)
            ?: return false
        val dow = weekdayOf(stated) ?: return false
        return dow != hit.date.dayOfWeek
    }

    private fun weekdayOf(word: String): DayOfWeek? {
        val w = word.replace(Regex("\\s+"), " ")
        return when {
            w.startsWith("chu") || w == "cn" -> DayOfWeek.SUNDAY
            else -> when (w.removePrefix("thu").trim()) {
                "hai", "2" -> DayOfWeek.MONDAY
                "ba", "3" -> DayOfWeek.TUESDAY
                "tu", "4" -> DayOfWeek.WEDNESDAY
                "nam", "5" -> DayOfWeek.THURSDAY
                "sau", "6" -> DayOfWeek.FRIDAY
                "bay", "7" -> DayOfWeek.SATURDAY
                else -> null
            }
        }
    }
}
