package io.github.ngth1010v.campusradar.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.ngth1010v.campusradar.CampusRadarApp
import io.github.ngth1010v.campusradar.data.repo.EventRepository
import kotlinx.coroutines.launch

/** Yes / No / Later / Update calendar straight from the notification, app not opened. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CampusRadarApp
        val id = intent.getLongExtra(EXTRA_EVENT_ID, -1).takeIf { it >= 0 } ?: return
        val pending = goAsync()
        app.appScope.launch {
            try {
                val repo = app.container.eventRepository
                when (intent.action) {
                    YES -> if (repo.accept(id, reviewed = false) != EventRepository.AcceptResult.Done) {
                        // Couldn't finish silently (needs review / calendar setup): leave it waiting in the app.
                        app.container.notifier.cancel(id)
                    }
                    NO -> repo.decline(id)
                    LATER -> repo.snooze(id)
                    UPDATE_CAL -> repo.updateCalendar(id)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_EVENT_ID = "event_id"
        const val YES = "io.github.ngth1010v.campusradar.YES"
        const val NO = "io.github.ngth1010v.campusradar.NO"
        const val LATER = "io.github.ngth1010v.campusradar.LATER"
        const val UPDATE_CAL = "io.github.ngth1010v.campusradar.UPDATE_CAL"
    }
}
