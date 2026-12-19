package io.github.ngth1010v.campusradar.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.ngth1010v.campusradar.CampusRadarApp
import io.github.ngth1010v.campusradar.data.repo.SettingRepository
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

private val Context.container get() = (applicationContext as CampusRadarApp).container

/** Hourly: check due sources one by one (crawl-delay per host), then hand the queue to ExtractWorker. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val onlySource = inputData.getLong(KEY_SOURCE_ID, -1)
        return try {
            val due = if (onlySource >= 0) listOfNotNull(c.database.sourceDao().get(onlySource))
            else c.database.sourceDao().due(System.currentTimeMillis())
            // Run budget ~5 min; leftover sources wait for the next run.
            withTimeoutOrNull(RUN_BUDGET_MS) { for (s in due) c.syncEngine.checkSource(s) }
            c.syncEngine.cleanup()
            c.settingRepository.put(SettingRepository.Keys.LAST_SYNC_OK_AT, System.currentTimeMillis())
            if (c.database.itemDao().queueSize() > 0) c.syncScheduler.extractNow()
            Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.retry()
        }
    }

    companion object {
        const val KEY_SOURCE_ID = "source_id"
        const val RUN_BUDGET_MS = 5 * 60_000L
    }
}

/** Drains the extraction queue while the LLM budget allows; reschedules itself for the reset time. */
class ExtractWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        when (val r = c.syncEngine.drainQueue()) {
            DrainResult.Done, DrainResult.NoProvider -> Unit
            is DrainResult.Paused -> r.until?.let { c.syncScheduler.extractAt(it) }
        }
        return Result.success()
    }
}

/** Deadline, event, snooze and quiet-hours reminders. Inexact by design. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        c.notifier.onReminder(inputData.getString(KEY_KIND) ?: return Result.success(), inputData.getLong(KEY_EVENT_ID, -1))
        return Result.success()
    }

    companion object {
        const val KEY_KIND = "kind"
        const val KEY_EVENT_ID = "event_id"
    }
}

class SyncScheduler(private val context: Context) {
    private val wm get() = WorkManager.getInstance(context)
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** One periodic job for all sources (not one per source): fewer wake-ups, one place for throttling. */
    fun ensurePeriodic() {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(60, TimeUnit.MINUTES, 15, TimeUnit.MINUTES)
            .setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** "Test now" / just added: check one source (or all due) right away. */
    fun syncNow(sourceId: Long? = null) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(network)
            .setInputData(workDataOf(SyncWorker.KEY_SOURCE_ID to (sourceId ?: -1L)))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        wm.enqueueUniqueWork("sync-now-${sourceId ?: "all"}", ExistingWorkPolicy.KEEP, req)
    }

    fun extractNow() {
        val req = OneTimeWorkRequestBuilder<ExtractWorker>().setConstraints(network).build()
        wm.enqueueUniqueWork(EXTRACT, ExistingWorkPolicy.KEEP, req)
    }

    fun extractAt(at: Long) {
        val delay = (at - System.currentTimeMillis()).coerceAtLeast(60_000)
        val req = OneTimeWorkRequestBuilder<ExtractWorker>().setConstraints(network).setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        wm.enqueueUniqueWork(EXTRACT_LATER, ExistingWorkPolicy.REPLACE, req)
    }

    fun remind(kind: String, eventId: Long, at: Long) {
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(workDataOf(ReminderWorker.KEY_KIND to kind, ReminderWorker.KEY_EVENT_ID to eventId))
            .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniqueWork("rem-$eventId-$kind", ExistingWorkPolicy.REPLACE, req)
    }

    fun cancelReminder(kind: String, eventId: Long) = wm.cancelUniqueWork("rem-$eventId-$kind")

    fun cancelAll() = wm.cancelAllWork()

    private companion object {
        const val PERIODIC = "sync"
        const val EXTRACT = "extract"
        const val EXTRACT_LATER = "extract-later"
    }
}
