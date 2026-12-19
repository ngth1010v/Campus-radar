package io.github.ngth1010v.campusradar.data.repo

import io.github.ngth1010v.campusradar.calendar.CalendarGateway
import io.github.ngth1010v.campusradar.calendar.UpsertResult
import io.github.ngth1010v.campusradar.data.db.EventDao
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.data.db.EventRevisionEntity
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.EventFields
import io.github.ngth1010v.campusradar.domain.EventMatcher
import io.github.ngth1010v.campusradar.domain.TextNormalizer
import io.github.ngth1010v.campusradar.domain.toEpochMs
import io.github.ngth1010v.campusradar.notify.Notifier
import kotlinx.coroutines.flow.Flow

/** The decision loop: Yes / No / Later, calendar writes and reminders. Calendar writes only ever follow a user tap. */
class EventRepository(
    private val dao: EventDao,
    private val calendar: CalendarGateway,
    private val settings: SettingRepository,
    private val notifier: Notifier,
    private val deadlineTitle: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun observeWaiting(): Flow<List<EventEntity>> = dao.observeWaiting()
    fun observeUpcoming(): Flow<List<EventEntity>> = dao.observeUpcoming(clock() - 6 * 3600_000L)
    fun observeAll(): Flow<List<EventEntity>> = dao.observeAll(500)
    fun observeWaitingCount(): Flow<Int> = dao.observeWaitingCount()
    fun observeBetween(from: Long, to: Long): Flow<List<EventEntity>> = dao.observeBetween(from, to)
    fun observe(id: Long): Flow<EventEntity?> = dao.observe(id)
    suspend fun get(id: Long): EventEntity? = dao.get(id)
    fun observeRevisions(id: Long): Flow<List<EventRevisionEntity>> = dao.observeRevisions(id)

    /** Typing without diacritics still matches: query and index are both folded. */
    fun search(query: String): Flow<List<EventEntity>> {
        val terms = TextNormalizer.titleNorm(query).split(' ').filter { it.isNotEmpty() }
        return if (terms.isEmpty()) dao.observeAll(500) else dao.search(terms.joinToString(" ") { "$it*" }, 500)
    }

    sealed interface AcceptResult {
        data object Done : AcceptResult
        data object NeedsReview : AcceptResult
        data object NeedsCalendarSetup : AcceptResult
        data object UserDeletedFromCalendar : AcceptResult
        data object CalendarFailed : AcceptResult
    }

    /**
     * Yes. From a notification [reviewed] is false, and needs-check events are refused.
     * [force] re-adds an entry the user deleted from their calendar.
     */
    suspend fun accept(id: Long, reviewed: Boolean, force: Boolean = false): AcceptResult {
        val e = dao.get(id) ?: return AcceptResult.Done
        if (e.needsCheck && !reviewed) return AcceptResult.NeedsReview
        val accepted = e.copy(decision = Decision.ACCEPTED, snoozedUntil = null, updatedAt = clock())
        dao.update(accepted)
        notifier.cancel(id)
        notifier.cancelReminder(Notifier.KIND_SNOOZE, id)
        notifier.planReminders(accepted)
        if (e.isNotice) return AcceptResult.Done
        return writeCalendar(accepted, force)
    }

    suspend fun writeCalendar(e: EventEntity, force: Boolean = false): AcceptResult {
        if (e.calViaIntent && !force) return AcceptResult.Done
        val calId = settings.getLong(SettingRepository.Keys.CALENDAR_ID)
        return when (val r = calendar.upsert(e, calId, e.fieldsHash, deadlineTitle(), force)) {
            is UpsertResult.Written -> {
                dao.update(e.copy(calEventId = r.calEventId, calId = e.calId ?: calId, calFieldsHash = e.fieldsHash, calViaIntent = false, updatedAt = clock()))
                AcceptResult.Done
            }
            UpsertResult.Unchanged -> AcceptResult.Done
            UpsertResult.UserDeleted -> AcceptResult.UserDeletedFromCalendar
            UpsertResult.NoPermission, UpsertResult.NoCalendar -> AcceptResult.NeedsCalendarSetup
            UpsertResult.Failed -> AcceptResult.CalendarFailed
        }
    }

    suspend fun updateCalendar(id: Long): AcceptResult {
        val e = dao.get(id) ?: return AcceptResult.Done
        notifier.cancelChange(id)
        return writeCalendar(e.copy(changedUnseen = false))
    }

    suspend fun markAddedViaIntent(id: Long) {
        val e = dao.get(id) ?: return
        dao.update(e.copy(calViaIntent = true, calFieldsHash = e.fieldsHash, updatedAt = clock()))
    }

    suspend fun decline(id: Long) {
        val e = dao.get(id) ?: return
        dao.update(e.copy(decision = Decision.DECLINED, snoozedUntil = null, updatedAt = clock()))
        notifier.cancel(id)
        notifier.cancelAllReminders(id)
    }

    suspend fun snooze(id: Long, minutes: Int? = null) {
        val e = dao.get(id) ?: return
        val until = clock() + (minutes ?: settings.getInt(SettingRepository.Keys.LATER_MIN, SettingRepository.Defaults.LATER_MIN)) * 60_000L
        dao.update(e.copy(decision = Decision.SNOOZED, snoozedUntil = until, updatedAt = clock()))
        notifier.cancel(id)
        notifier.remindAt(Notifier.KIND_SNOOZE, id, until)
    }

    /** Back to waiting (e.g. after declining by mistake). */
    suspend fun reset(id: Long) {
        val e = dao.get(id) ?: return
        dao.update(e.copy(decision = Decision.PENDING, snoozedUntil = null, updatedAt = clock()))
    }

    /** User review of a needs-check event: their fields win and the check is done. */
    suspend fun edit(id: Long, f: EventFields) {
        val e = dao.get(id) ?: return
        val updated = e.copy(
            title = f.title, titleNorm = TextNormalizer.titleNorm(f.title),
            startAt = f.start?.toEpochMs(), endAt = f.end?.toEpochMs(), allDay = f.allDay,
            location = f.location, locationNorm = TextNormalizer.titleNorm(f.location.orEmpty()),
            regDeadlineAt = f.deadline?.toEpochMs(), needsCheck = false, checkReasons = "",
            fieldsHash = EventMatcher.fieldsHash(f.copy(regUrl = e.regUrl)), updatedAt = clock(),
        )
        dao.update(updated)
        if (updated.decision == Decision.ACCEPTED) notifier.planReminders(updated)
    }

    suspend fun markSeen(id: Long) {
        val e = dao.get(id) ?: return
        if (e.changedUnseen) dao.update(e.copy(changedUnseen = false))
        dao.acknowledgeRevisions(id)
    }
}
