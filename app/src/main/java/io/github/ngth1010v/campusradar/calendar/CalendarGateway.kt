package io.github.ngth1010v.campusradar.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.core.content.ContextCompat
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import io.github.ngth1010v.campusradar.domain.toVnDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneOffset

data class CalendarInfo(val id: Long, val name: String, val account: String, val isGoogle: Boolean)

sealed interface UpsertResult {
    data class Written(val calEventId: Long) : UpsertResult
    data object Unchanged : UpsertResult
    /** The user deleted our entry in their calendar app: never recreate it silently. */
    data object UserDeleted : UpsertResult
    data object NoPermission : UpsertResult
    data object NoCalendar : UpsertResult
    data object Failed : UpsertResult
}

/** On-device calendar only (CalendarContract). A Google-account calendar syncs to Google Calendar by itself. */
class CalendarGateway(private val context: Context) {
    private val cr get() = context.contentResolver

    fun hasPermission(): Boolean = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    suspend fun writableCalendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val out = ArrayList<CalendarInfo>()
        cr.query(
            Calendars.CONTENT_URI,
            arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE),
            "${Calendars.CALENDAR_ACCESS_LEVEL} >= ${Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${Calendars.VISIBLE} = 1", null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                out += CalendarInfo(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3) == "com.google")
            }
        }
        out.sortedByDescending { it.isGoogle }
    }

    /**
     * Idempotent: the DB's cal_event_id is the source of truth; else look up our UID; else insert.
     * [deadlineTitle] formats deadline-only events ("Deadline: %s").
     */
    suspend fun upsert(e: EventEntity, calendarId: Long?, fieldsHash: String, deadlineTitle: String, force: Boolean = false): UpsertResult =
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext UpsertResult.NoPermission
            val calId = e.calId ?: calendarId ?: return@withContext UpsertResult.NoCalendar
            try {
                var rowId = e.calEventId
                if (rowId != null) {
                    if (!exists(rowId)) {
                        if (!force) return@withContext UpsertResult.UserDeleted
                        rowId = null
                    } else if (e.calFieldsHash == fieldsHash) {
                        return@withContext UpsertResult.Unchanged
                    }
                }
                if (rowId == null) rowId = byUid(uid(e.id))
                val values = values(e, calId, deadlineTitle) ?: return@withContext UpsertResult.Failed
                if (rowId != null) {
                    cr.update(ContentUris.withAppendedId(Events.CONTENT_URI, rowId), values, null, null)
                    UpsertResult.Written(rowId)
                } else {
                    val uri = cr.insert(Events.CONTENT_URI, values) ?: return@withContext UpsertResult.Failed
                    val id = ContentUris.parseId(uri)
                    cr.insert(Reminders.CONTENT_URI, ContentValues().apply {
                        put(Reminders.EVENT_ID, id); put(Reminders.MINUTES, 60); put(Reminders.METHOD, Reminders.METHOD_ALERT)
                    })
                    UpsertResult.Written(id)
                }
            } catch (ex: Exception) {
                UpsertResult.Failed
            }
        }

    suspend fun delete(calEventId: Long) = withContext(Dispatchers.IO) {
        if (hasPermission()) runCatching { cr.delete(ContentUris.withAppendedId(Events.CONTENT_URI, calEventId), null, null) }
    }

    /** Delete-all: every entry this app created, found by our UID pattern. */
    suspend fun deleteAllCreated(): Int = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext 0
        runCatching { cr.delete(Events.CONTENT_URI, "${Events.UID_2445} LIKE ?", arrayOf("cr-%@campusradar")) }.getOrDefault(0)
    }

    /** No-permission fallback: the calendar app's own insert screen. We can't update or dedupe it later. */
    fun insertIntent(e: EventEntity, deadlineTitle: String): Intent {
        val (start, end) = span(e)
        return Intent(Intent.ACTION_INSERT, Events.CONTENT_URI).apply {
            putExtra(Events.TITLE, if (e.startAt == null) deadlineTitle.format(e.title) else e.title)
            start?.let { putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }
            end?.let { putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, it) }
            putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, e.allDay)
            e.location?.let { putExtra(Events.EVENT_LOCATION, it) }
            putExtra(Events.DESCRIPTION, description(e))
        }
    }

    private fun exists(id: Long): Boolean =
        cr.query(ContentUris.withAppendedId(Events.CONTENT_URI, id), arrayOf(Events._ID, Events.DELETED), null, null, null)
            ?.use { c -> c.moveToFirst() && c.getInt(1) == 0 } ?: false

    private fun byUid(uid: String): Long? =
        cr.query(Events.CONTENT_URI, arrayOf(Events._ID), "${Events.UID_2445} = ? AND ${Events.DELETED} = 0", arrayOf(uid), null)
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    private fun values(e: EventEntity, calId: Long, deadlineTitle: String): ContentValues? {
        val (start, end) = span(e)
        if (start == null || end == null) return null
        return ContentValues().apply {
            put(Events.CALENDAR_ID, calId)
            put(Events.TITLE, if (e.startAt == null) deadlineTitle.format(e.title) else e.title)
            put(Events.EVENT_LOCATION, e.location)
            put(Events.DESCRIPTION, description(e))
            put(Events.DTSTART, start)
            put(Events.DTEND, end)
            put(Events.ALL_DAY, if (e.allDay) 1 else 0)
            put(Events.EVENT_TIMEZONE, if (e.allDay) "UTC" else VN_ZONE.id)
            put(Events.UID_2445, uid(e.id))
        }
    }

    /** All-day events use UTC midnights, as CalendarContract requires. Deadline-only = 30 min at the deadline. */
    private fun span(e: EventEntity): Pair<Long?, Long?> {
        if (e.allDay && e.startAt != null) {
            val day = e.startAt.toVnDate()
            val endDay = (e.endAt?.toVnDate() ?: day).plusDays(1)
            return day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() to endDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val start = e.startAt ?: e.regDeadlineAt ?: return null to null
        val end = e.endAt?.takeIf { it > start } ?: (start + if (e.startAt == null) 30 * 60_000L else 2 * 3600_000L)
        return start to end
    }

    private fun description(e: EventEntity) = buildString {
        e.regUrl?.let { appendLine(it) }
        appendLine(e.sourceUrl)
        append("Added by Campus Radar")
    }

    companion object {
        fun uid(eventId: Long) = "cr-$eventId@campusradar"
    }
}
