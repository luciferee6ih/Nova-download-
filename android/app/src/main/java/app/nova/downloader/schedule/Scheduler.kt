package app.nova.downloader.schedule

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.nova.downloader.Notifs
import app.nova.downloader.graph
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Scheduled downloads: a WorkManager job per task, with a time delay and network constraint. */
object Scheduler {
    const val TAG = "nova-schedule"
    const val KEY_ID = "id"

    fun delayMs(now: Long, at: Long): Long = (at - now).coerceAtLeast(0)

    fun request(id: String, at: Long, wifiOnly: Boolean, now: Long = System.currentTimeMillis()): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
            .setInitialDelay(delayMs(now, at), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setInputData(workDataOf(KEY_ID to id))
            .addTag(TAG)
            .build()

    fun uniqueName(id: String) = "schedule-$id"

    fun schedule(ctx: Context, id: String, at: Long, wifiOnly: Boolean) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(uniqueName(id), ExistingWorkPolicy.REPLACE, request(id, at, wifiOnly))
    }

    fun cancel(ctx: Context, id: String) { WorkManager.getInstance(ctx).cancelUniqueWork(uniqueName(id)) }

    /** Next wall-clock occurrence of [hour]:[minute] after [now] ("tonight at 02:00"). */
    fun nextAt(now: Long, hour: Int, minute: Int, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz).apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }
}

/** Runs when a scheduled time (and network condition) is met: queues the task and keeps the process alive as a foreground job until it ends. */
class ScheduledDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(Scheduler.KEY_ID) ?: return Result.failure()
        val g = applicationContext.graph
        g.engine.start()
        g.engine.activateScheduled(id)
        runCatching { setForeground(foregroundInfo()) }
        var idle = 0
        while (true) {
            delay(1_000)
            val t = g.engine.task(id) ?: break
            if (!t.status.isActive) { if (++idle > 2) break } else idle = 0
        }
        return Result.success()
    }

    private fun foregroundInfo(): ForegroundInfo {
        val n = Notifs.progress(applicationContext, applicationContext.graph.engine.tasks.value.values.toList(), applicationContext.graph.engine.speeds.value.values.sum())
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(Notifs.ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(Notifs.ID_PROGRESS, n)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()
}
