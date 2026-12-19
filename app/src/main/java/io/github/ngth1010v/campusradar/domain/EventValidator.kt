package io.github.ngth1010v.campusradar.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Turns a model's event into app fields and decides whether a human must check it. Never trusts
 * the model alone: dates are re-parsed from the quoted source phrase, quotes must exist in the input,
 * links can only point at links the page really has.
 */
object EventValidator {
    const val MIN_CONFIDENCE = 0.7

    fun validate(ev: ExtractedEvent, input: AnnouncementInput): ValidatedEvent {
        val reasons = mutableSetOf<CheckReason>()
        val haystack = squash(input.title + "\n" + input.text)
        val anchor = input.anchor

        var title = TextNormalizer.stripInvisible(ev.title).replace(Regex("\\s+"), " ").trim().take(ExtractionContract.MAX_TITLE)
        if (title.isEmpty()) { reasons += CheckReason.BAD_TITLE; title = input.title.take(ExtractionContract.MAX_TITLE) }

        val (start, startAllDay) = parseLocal(ev.startLocal, reasons)
        val (end, _) = parseLocal(ev.endLocal, reasons)
        val (deadline, _) = parseLocal(ev.deadlineLocal, reasons)

        if (start == null && deadline == null) reasons += CheckReason.NO_DATE
        for (d in listOfNotNull(start, deadline)) {
            val day = d.toLocalDate()
            if (day < anchor.minusDays(30) || day > anchor.plusDays(400)) reasons += CheckReason.DATE_OUT_OF_RANGE
        }
        if (start != null && end != null) {
            if (end < start) reasons += CheckReason.END_BEFORE_START
            else if (ChronoUnit.DAYS.between(start, end) > 14) reasons += CheckReason.TOO_LONG
        }
        if (start != null && deadline != null && deadline > start.plusDays(1)) reasons += CheckReason.DEADLINE_AFTER_START

        crossCheck(ev.startSource, start, startAllDay, anchor, haystack, reasons)
        crossCheck(ev.deadlineSource, deadline, false, anchor, haystack, reasons)

        val location = ev.location?.let { TextNormalizer.stripInvisible(it).trim().take(ExtractionContract.MAX_FIELD) }?.ifEmpty { null }
        if (location != null && squash(location) !in haystack) reasons += CheckReason.LOCATION_NOT_IN_TEXT

        if (ev.confidence < MIN_CONFIDENCE) reasons += CheckReason.LOW_CONFIDENCE
        if (ev.ambiguities.any { it != Ambiguity.TIME_MISSING }) reasons += CheckReason.AMBIGUOUS
        if (start != null && startAllDay || Ambiguity.TIME_MISSING in ev.ambiguities) reasons += CheckReason.TIME_MISSING

        // 1-based index into the page's own links; the model can never supply a URL.
        val regUrl = ev.linkIndex?.let { input.links.getOrNull(it - 1) }
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

        return ValidatedEvent(
            fields = EventFields(
                title = title,
                start = start,
                end = end?.takeIf { start != null && it >= start },
                allDay = start != null && startAllDay,
                location = location,
                deadline = deadline,
                regUrl = regUrl,
            ),
            confidence = ev.confidence,
            reasons = reasons,
        )
    }

    /** "2026-12-25T14:00" → (dateTime, false); "2026-12-25" → (midnight, true). */
    private fun parseLocal(s: String?, reasons: MutableSet<CheckReason>): Pair<LocalDateTime?, Boolean> {
        if (s == null) return null to false
        return try {
            if ('T' in s) LocalDateTime.parse(s) to false else LocalDate.parse(s).atStartOfDay() to true
        } catch (e: Exception) {
            reasons += CheckReason.BAD_DATE
            null to false
        }
    }

    private fun crossCheck(
        source: String?, value: LocalDateTime?, allDay: Boolean, anchor: LocalDate, haystack: String,
        reasons: MutableSet<CheckReason>,
    ) {
        if (value == null) return
        if (source == null || squash(source) !in haystack) { reasons += CheckReason.SOURCE_TEXT_MISSING; return }
        val parsed = VnDateParser.parse(source, anchor) ?: run { reasons += CheckReason.DATE_MISMATCH; return }
        if (parsed.date != value.toLocalDate()) reasons += CheckReason.DATE_MISMATCH
        if (!allDay && parsed.time != null && parsed.time != value.toLocalTime()) reasons += CheckReason.DATE_MISMATCH
        if (parsed.weekdayMismatch) reasons += CheckReason.WEEKDAY_MISMATCH
    }

    /** Fuzzy "appears in the text": diacritic- and whitespace-insensitive. */
    private fun squash(s: String) = TextNormalizer.fold(s).replace(Regex("[^a-z0-9]"), "")
}
