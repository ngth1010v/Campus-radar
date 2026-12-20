package io.github.ngth1010v.campusradar.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.ngth1010v.campusradar.MainActivity
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.calendar.CalendarGateway
import io.github.ngth1010v.campusradar.data.db.EventDao
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.data.db.SourceDao
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.data.repo.SettingRepository
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Defaults
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import io.github.ngth1010v.campusradar.sync.Alerts
import io.github.ngth1010v.campusradar.sync.SyncScheduler
import io.github.ngth1010v.campusradar.util.EventFormat
import java.time.Instant
import java.time.LocalTime

/** Notifications for the decision loop, plus reminder planning. Quiet hours hold new-event alerts until morning. */
class Notifier(
    private val context: Context,
    private val settings: SettingRepository,
    private val scheduler: SyncScheduler,
    private val events: EventDao,
    private val sources: SourceDao,
    private val calendar: CalendarGateway,
    private val clock: () -> Long = System::currentTimeMillis,
) : Alerts {
    private val nm get() = NotificationManagerCompat.from(context)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannels(
            listOf(
                NotificationChannel(CH_NEW, context.getString(R.string.channel_new_events), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_REMINDERS, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CH_CHANGES, context.getString(R.string.channel_event_changes), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_PROBLEMS, context.getString(R.string.channel_sync_problems), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    // ---- Alerts ----------------------------------------------------------------------------

    override suspend fun newEvents(events: List<EventEntity>) {
        events.forEach { planReminders(it) }
        val quietEnd = quietEndIfQuietNow()
        if (quietEnd != null) {
            remindAt(KIND_QUIET, 0, quietEnd)
            return
        }
        postPending()
    }

    override suspend fun eventChanged(event: EventEntity, changes: Map<String, Pair<String?, String?>>) {
        planReminders(event)
        val fields = changes.keys.joinToString(", ") { fieldLabel(it) }
        val b = base(CH_CHANGES, event.id)
            .setContentTitle(context.getString(R.string.notif_changed_title, event.title))
            .setContentText(context.getString(R.string.notif_changed_text, fields) + " · " + EventFormat.line(event))
        val calendarOutdated = event.decision == Decision.ACCEPTED && event.calEventId != null && !event.calViaIntent &&
            event.calFieldsHash != event.fieldsHash
        if (calendarOutdated) b.addAction(0, context.getString(R.string.action_update_calendar), action(NotificationActionReceiver.UPDATE_CAL, event.id))
        post(CHANGE_OFFSET + event.id.toInt(), b)
    }

    override suspend fun sourceProblem(source: SourceEntity) {
        val b = NotificationCompat.Builder(context, CH_PROBLEMS)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle(context.getString(R.string.notif_source_problem_title, source.label))
            .setContentText(context.getString(R.string.notif_source_problem_text))
            .setContentIntent(openApp(-1))
            .setAutoCancel(true)
        post(PROBLEM_OFFSET + source.id.toInt(), b)
    }

    // ---- reminders -------------------------------------------------------------------------

    suspend fun onReminder(kind: String, eventId: Long) {
        if (kind == KIND_QUIET) { postPending(); return }
        val e = events.get(eventId) ?: return
        when (kind) {
            KIND_SNOOZE -> if (e.decision == Decision.SNOOZED) {
                val back = e.copy(decision = Decision.PENDING, snoozedUntil = null, notified = false)
                events.update(back)
                postPending()
            }
            KIND_DEADLINE -> if (e.decision == Decision.PENDING || e.decision == Decision.ACCEPTED || e.decision == Decision.SNOOZED) {
                val at = e.regDeadlineAt ?: return
                post(REMINDER_OFFSET + e.id.toInt(), base(CH_REMINDERS, e.id)
                    .setContentTitle(context.getString(R.string.notif_deadline_title, e.title))
                    .setContentText(context.getString(R.string.notif_deadline_text, EventFormat.dateTime(at)))
                    .apply { e.regUrl?.let { addAction(0, context.getString(R.string.action_open_link), openUrl(it, e.id)) } })
            }
            KIND_EVENT -> if (e.decision == Decision.ACCEPTED) {
                post(REMINDER_OFFSET + e.id.toInt(), base(CH_REMINDERS, e.id)
                    .setContentTitle(context.getString(R.string.notif_event_soon_title, e.title))
                    .setContentText(EventFormat.line(e)))
            }
        }
    }

    suspend fun planReminders(e: EventEntity) {
        val now = clock()
        if (e.decision == Decision.DECLINED) { cancelAllReminders(e.id); return }
        e.regDeadlineAt?.takeIf { it > now }?.let {
            val lead = settings.getInt(Keys.DEADLINE_LEAD_H, Defaults.DEADLINE_LEAD_H) * 3600_000L
            remindAt(KIND_DEADLINE, e.id, maxOf(now, it - lead))
        }
        val start = e.startAt
        if (e.decision == Decision.ACCEPTED && start != null && start > now) {
            val lead = settings.getInt(Keys.EVENT_LEAD_MIN, Defaults.EVENT_LEAD_MIN) * 60_000L
            remindAt(KIND_EVENT, e.id, maxOf(now, start - lead))
        } else {
            cancelReminder(KIND_EVENT, e.id)
        }
    }

    fun remindAt(kind: String, eventId: Long, at: Long) = scheduler.remind(kind, eventId, at)
    fun cancelReminder(kind: String, eventId: Long) = scheduler.cancelReminder(kind, eventId)
    fun cancelAllReminders(eventId: Long) = listOf(KIND_DEADLINE, KIND_EVENT, KIND_SNOOZE).forEach { cancelReminder(it, eventId) }

    fun cancel(eventId: Long) = nm.cancel(eventId.toInt())
    fun cancelChange(eventId: Long) = nm.cancel(CHANGE_OFFSET + eventId.toInt())
    fun cancelEverything() = nm.cancelAll()

    // ---- building ------------------------------------------------------------------------

    /** Posts every waiting event not yet announced; more than 2 at once get a group summary. */
    private suspend fun postPending() {
        val pending = events.unnotified()
        if (pending.isEmpty()) return
        val calendarReady = calendar.hasPermission() && settings.getLong(Keys.CALENDAR_ID) != null
        for (e in pending) {
            val source = sources.get(e.sourceId)?.label.orEmpty()
            val b = base(CH_NEW, e.id).setGroup(GROUP_NEW)
            when {
                e.isNotice -> b.setContentTitle(e.title).setContentText(context.getString(R.string.notif_notice_text, source))
                    .addAction(0, context.getString(R.string.action_review), openApp(e.id))
                e.needsCheck -> b.setContentTitle(context.getString(R.string.notif_needs_check_title, e.title))
                    .setContentText(EventFormat.line(e) + " · " + source)
                    .addAction(0, context.getString(R.string.action_review), openApp(e.id))
                else -> b.setContentTitle(context.getString(R.string.notif_new_title, e.title))
                    .setContentText(EventFormat.line(e) + " · " + source)
                    .addAction(0, context.getString(R.string.action_yes),
                        if (calendarReady) action(NotificationActionReceiver.YES, e.id) else openApp(e.id, accept = true))
                    .addAction(0, context.getString(R.string.action_no), action(NotificationActionReceiver.NO, e.id))
                    // Later opens the event so the user picks how long to wait.
                    .addAction(0, context.getString(R.string.action_later), openApp(e.id, later = true))
            }
            post(e.id.toInt(), b)
            events.update(e.copy(notified = true))
        }
        if (pending.size > 2) {
            post(SUMMARY_ID, NotificationCompat.Builder(context, CH_NEW)
                .setSmallIcon(R.drawable.ic_stat_radar)
                .setContentTitle(context.resources.getQuantityString(R.plurals.notif_summary, pending.size, pending.size))
                .setGroup(GROUP_NEW).setGroupSummary(true).setAutoCancel(true)
                .setContentIntent(openApp(-1)))
        }
    }

    private fun base(channel: String, eventId: Long) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat_radar)
        .setContentIntent(openApp(eventId))
        .setAutoCancel(true)
        .setCategory(NotificationCompat.CATEGORY_EVENT)

    private fun post(id: Int, b: NotificationCompat.Builder) {
        // Without POST_NOTIFICATIONS (13+) this is a no-op; the Waiting tab still shows everything.
        try { nm.notify(id, b.build()) } catch (e: SecurityException) { /* permission denied */ }
    }

    private fun action(action: String, eventId: Long): PendingIntent = PendingIntent.getBroadcast(
        context, (eventId * 8 + ACTIONS.indexOf(action)).toInt(),
        Intent(context, NotificationActionReceiver::class.java).setAction(action).putExtra(NotificationActionReceiver.EXTRA_EVENT_ID, eventId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openApp(eventId: Long, accept: Boolean = false, later: Boolean = false): PendingIntent = PendingIntent.getActivity(
        context, (eventId * 8 + if (accept) 7 else if (later) 4 else 6).toInt(),
        Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_EVENT_ID, eventId)
            .putExtra(MainActivity.EXTRA_ACCEPT, accept)
            .putExtra(MainActivity.EXTRA_LATER, later),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openUrl(url: String, eventId: Long): PendingIntent = PendingIntent.getActivity(
        context, (eventId * 8 + 5).toInt(),
        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private suspend fun quietEndIfQuietNow(): Long? {
        if (!settings.getBool(Keys.QUIET_ENABLED, true)) return null
        val start = settings.getInt(Keys.QUIET_START_MIN, Defaults.QUIET_START_MIN)
        val end = settings.getInt(Keys.QUIET_END_MIN, Defaults.QUIET_END_MIN)
        val now = Instant.ofEpochMilli(clock()).atZone(VN_ZONE)
        val m = now.hour * 60 + now.minute
        val quiet = if (start <= end) m in start until end else m >= start || m < end
        if (!quiet) return null
        var endAt = now.toLocalDate().atTime(LocalTime.of(end / 60, end % 60)).atZone(VN_ZONE)
        if (!endAt.isAfter(now)) endAt = endAt.plusDays(1)
        return endAt.toInstant().toEpochMilli()
    }

    private fun fieldLabel(k: String) = context.getString(
        when (k) {
            "start", "end" -> R.string.field_time
            "location" -> R.string.field_location
            "deadline" -> R.string.field_deadline
            "regUrl" -> R.string.field_link
            else -> R.string.field_title
        },
    )

    companion object {
        const val CH_NEW = "new_events"
        const val CH_REMINDERS = "reminders"
        const val CH_CHANGES = "event_changes"
        const val CH_PROBLEMS = "sync_problems"
        const val KIND_DEADLINE = "DEADLINE"
        const val KIND_EVENT = "EVENT"
        const val KIND_SNOOZE = "SNOOZE"
        const val KIND_QUIET = "QUIET"
        private const val GROUP_NEW = "new_events"
        private val ACTIONS = listOf(
            NotificationActionReceiver.YES, NotificationActionReceiver.NO, NotificationActionReceiver.UPDATE_CAL,
        )
        private const val SUMMARY_ID = Int.MAX_VALUE - 1
        private const val CHANGE_OFFSET = 1_000_000
        private const val REMINDER_OFFSET = 2_000_000
        private const val PROBLEM_OFFSET = 3_000_000
    }
}
