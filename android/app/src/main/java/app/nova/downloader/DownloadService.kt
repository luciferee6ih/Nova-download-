package app.nova.downloader

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while downloads run (the engine itself lives in the Application graph):
 * a dataSync foreground service with a partial wake lock + Wi-Fi lock while bytes move. It is sticky,
 * survives a swipe from recents, and hands over to [KeepAliveWorker] whenever Android refuses the
 * foreground start (background start on 12+, the Android 15 dataSync time limit).
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private lateinit var locks: DownloadLocks

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        locks = DownloadLocks(this)
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val g = graph
        // A sticky restart (null intent) arrives in a fresh process: make sure the engine loads and
        // re-queues the tasks that were interrupted (Graph.start is idempotent).
        g.start()
        if (intent?.action == Notifs.ACTION_PAUSE_ALL) g.engine.pauseAll()
        if (!goForeground()) {
            blockFor(BLOCK_SHORT_MS)
            KeepAliveWorker.enqueue(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null) g.engine.pump()
        if (loop?.isActive != true) loop = scope.launch { watch() }
        return START_STICKY
    }

    private fun goForeground(): Boolean = try {
        val g = graph
        val n = Notifs.progress(this, g.engine.tasks.value.values.toList(), g.engine.speeds.value.values.sum())
        ServiceCompat.startForeground(this, Notifs.ID_PROGRESS, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        true
    } catch (e: Exception) {
        // ForegroundServiceStartNotAllowedException (12+), dataSync time limit exhausted (15+), ...
        false
    }

    private suspend fun watch() {
        val g = graph
        var idle = 0
        var tick = 0
        try {
            while (scope.isActive) {
                tick++
                val tasks = g.engine.tasks.value.values.toList()
                if (KeepAlivePolicy.needsLocks(tasks, g.engine.waitingWifi.value)) locks.acquire() else locks.release()
                if (!KeepAlivePolicy.keepRunning(tasks, g.engine.loaded || tick > KeepAlivePolicy.LOAD_GRACE_TICKS)) {
                    if (++idle >= KeepAlivePolicy.IDLE_TICKS) break
                } else idle = 0
                runCatching { NotificationManagerCompat.from(this).notify(Notifs.ID_PROGRESS, Notifs.progress(this, tasks, g.engine.speeds.value.values.sum())) }
                delay(1_000)
            }
        } finally {
            locks.release()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Swiped away from recents: downloads keep going. A delayed check restarts the queue if the OEM kills the process anyway. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (graph.engine.tasks.value.values.any { it.status.isActive }) KeepAliveWorker.enqueueLater(this)
    }

    /** Android 15+: the daily dataSync budget (6 h) ran out. Stop the foreground part and let the worker carry on. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        blockFor(BLOCK_TIMEOUT_MS)
        loop?.cancel()
        locks.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (graph.engine.tasks.value.values.any { it.status.isActive }) KeepAliveWorker.enqueue(this)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        if (::locks.isInitialized) locks.release()
        super.onDestroy()
    }

    companion object {
        private const val BLOCK_SHORT_MS = 60_000L
        private const val BLOCK_TIMEOUT_MS = 30 * 60_000L

        /** True while the service lives in this process. */
        @Volatile var running = false
            private set

        /** Until when a foreground start is known to fail (keeps the worker from bouncing the service). */
        @Volatile private var blockedUntil = 0L

        private fun blockFor(ms: Long) { blockedUntil = SystemClock.elapsedRealtime() + ms }

        /** Starts the service; when Android refuses, the expedited worker keeps the downloads alive instead. */
        fun start(ctx: Context) {
            if (!tryStart(ctx)) KeepAliveWorker.enqueue(ctx)
        }

        /** Asks for the foreground service; false when the system refused (no exception escapes). */
        fun tryStart(ctx: Context): Boolean {
            if (running) return true
            if (SystemClock.elapsedRealtime() < blockedUntil) return false
            return try {
                ctx.applicationContext.startForegroundService(Intent(ctx.applicationContext, DownloadService::class.java)) != null
            } catch (e: Exception) {
                // IllegalStateException / ForegroundServiceStartNotAllowedException from a background start.
                false
            }
        }
    }
}
