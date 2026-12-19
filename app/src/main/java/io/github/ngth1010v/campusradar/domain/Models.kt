package io.github.ngth1010v.campusradar.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** School pages, event times and reminders all live in Vietnam time. */
val VN_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

enum class SourceKind { PAGE, LISTING, FEED }

enum class FetchMode { AUTO, STATIC, WEBVIEW }

enum class SourceStatus {
    NEW, OK, NO_CHANGE_LONG, EMPTY_PAGE, JS_REQUIRED, BLOCKED_ROBOTS, TLS_ERROR, HTTP_ERROR, NETWORK,
    PARSER_SUSPECT;

    val needsAttention: Boolean get() = this !in setOf(NEW, OK, NO_CHANGE_LONG)
}

enum class ItemState { BASELINE, NEW, FILTERED_OUT, QUEUED, EXTRACTED, NO_EVENT, FAILED }

enum class QueueReason { NEW, CHANGED, MANUAL_TEST }

enum class Decision { PENDING, ACCEPTED, DECLINED, SNOOZED }

enum class EventKind { EVENTS, DEADLINE_ONLY, NOT_AN_EVENT }

enum class Ambiguity {
    YEAR_INFERRED, RELATIVE_DATE, TIME_MISSING, MULTIPLE_DATES, LOCATION_UNCLEAR, ONLINE_OR_OFFLINE_UNCLEAR, OTHER
}

/** Why an event needs a human look before it can be accepted. Stored as names in `event.check_reasons`. */
enum class CheckReason {
    LOW_CONFIDENCE, AMBIGUOUS, TIME_MISSING, BAD_DATE, DATE_OUT_OF_RANGE, END_BEFORE_START, TOO_LONG,
    DEADLINE_AFTER_START, SOURCE_TEXT_MISSING, DATE_MISMATCH, WEEKDAY_MISMATCH, LOCATION_NOT_IN_TEXT,
    NO_DATE, BAD_TITLE, ATTACHMENT_ONLY, MAY_BE_REMOVED, UNREADABLE, LOCAL_ONLY,
}

/** One event exactly as the model returned it, after JSON parsing but before validation. */
data class ExtractedEvent(
    val title: String,
    val startLocal: String?,
    val endLocal: String?,
    val startSource: String?,
    val location: String?,
    val deadlineLocal: String?,
    val deadlineSource: String?,
    val linkIndex: Int?,
    val confidence: Double,
    val ambiguities: List<Ambiguity>,
)

data class Extraction(val kind: EventKind, val events: List<ExtractedEvent>)

/** The normalized fields of an event; what is hashed for change detection and shown in diffs. */
data class EventFields(
    val title: String,
    val start: LocalDateTime?,
    val end: LocalDateTime?,
    val allDay: Boolean,
    val location: String?,
    val deadline: LocalDateTime?,
    val regUrl: String?,
)

data class ValidatedEvent(
    val fields: EventFields,
    val confidence: Double,
    val reasons: Set<CheckReason>,
) {
    val needsCheck: Boolean get() = reasons.isNotEmpty()
}

/** What the extractor knows about the announcement it sends to the model. */
data class AnnouncementInput(
    val url: String,
    val title: String,
    val publishedAt: LocalDate?,
    val links: List<String>,
    val text: String,
    val fetchedOn: LocalDate,
) {
    val anchor: LocalDate get() = publishedAt ?: fetchedOn
}

fun LocalDateTime.toEpochMs(): Long = atZone(VN_ZONE).toInstant().toEpochMilli()

fun Long.toVnDateTime(): LocalDateTime = java.time.Instant.ofEpochMilli(this).atZone(VN_ZONE).toLocalDateTime()

fun Long.toVnDate(): LocalDate = toVnDateTime().toLocalDate()
