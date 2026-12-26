package app.nova.downloader

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.nova.downloader.download.DTask
import app.nova.downloader.download.Fmt

object Notifs {
    const val CH_PROGRESS = "progress"
    const val CH_DONE = "done"
    const val ID_PROGRESS = 41
    const val ACTION_PAUSE_ALL = "app.nova.downloader.PAUSE_ALL"
    const val EXTRA_OPEN = "open"

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_PROGRESS, ctx.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CH_DONE, ctx.getString(R.string.notif_done), NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(ctx: Context, target: String, req: Int): PendingIntent =
        PendingIntent.getActivity(ctx, req, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_OPEN, target).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun progress(ctx: Context, tasks: List<DTask>, speed: Long): Notification {
        val active = tasks.filter { it.status.isActive }
        val total = active.sumOf { it.total.coerceAtLeast(0) }
        val done = active.sumOf { it.downloaded }
        val pct = if (total > 0) (done * 100 / total).toInt() else 0
        val pause = PendingIntent.getService(ctx, 1, Intent(ctx, DownloadService::class.java).setAction(ACTION_PAUSE_ALL), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(ctx, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(ctx.getString(R.string.notif_running, active.size))
            .setContentText(if (active.isEmpty()) ctx.getString(R.string.status_queued) else "${Fmt.speed(speed)} · $pct%")
            .setProgress(100, pct, total <= 0 && active.isNotEmpty())
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(ctx, "downloads", 2))
            .addAction(0, ctx.getString(R.string.pause_all), pause)
            .build()
    }

    fun finished(ctx: Context, t: DTask) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(ctx.getString(R.string.notif_done))
            .setContentText(t.fileName)
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx, "task:${t.id}", t.id.hashCode()))
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(t.id.hashCode(), n) }
    }
}
