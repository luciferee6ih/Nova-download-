package app.nova.downloader

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.DTask
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * When Nova must stay awake. Every task kind (plain HTTP, HLS/DASH, yt-dlp and Spotify) runs through
 * the engine queue with the same statuses, so one rule covers them all.
 */
object KeepAlivePolicy {
    /** Seconds with nothing active before the service / worker lets go. */
    const val IDLE_TICKS = 3
    /** Seconds after a cold (re)start we wait for the engine to load saved tasks before judging "idle". */
    const val LOAD_GRACE_TICKS = 30

    /** Keep the foreground service (or worker) alive: anything queued or downloading, or tasks not loaded yet. */
    fun keepRunning(tasks: Collection<DTask>, loaded: Boolean): Boolean = !loaded || tasks.any { it.status.isActive }

    /** Hold the CPU / Wi-Fi locks only while bytes can actually move (not while every task waits for Wi-Fi). */
    fun needsLocks(tasks: Collection<DTask>, waitingWifi: Set<String>): Boolean = tasks.any {
        it.status == DStatus.RUNNING || it.status == DStatus.CONNECTING || (it.status == DStatus.QUEUED && it.id !in waitingWifi)
    }
}

/** Partial wake lock + Wi-Fi lock held while downloads run, so screen-off / Doze does not stall sockets. */
class DownloadLocks(ctx: Context) {
    private val app = ctx.applicationContext
    private val wake: PowerManager.WakeLock? = runCatching {
        (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nova:downloads").apply { setReferenceCounted(false) }
    }.getOrNull()
    private val wifi: WifiManager.WifiLock? = runCatching {
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wm.createWifiLock(wifiMode(Build.VERSION.SDK_INT), "Nova:downloads").apply { setReferenceCounted(false) }
    }.getOrNull()
    private var wakeAt = 0L

    val held: Boolean get() = wake?.isHeld == true

    /** Acquires (or refreshes) both locks. The wake lock carries a timeout so a crash can never leak it. */
    @SuppressLint("WakelockTimeout")
    fun acquire() {
        val now = SystemClock.elapsedRealtime()
        runCatching { if (wake != null && (!wake.isHeld || now - wakeAt > REFRESH_MS)) { wake.acquire(TIMEOUT_MS); wakeAt = now } }
        runCatching { if (wifi != null && !wifi.isHeld) wifi.acquire() }
    }

    fun release() {
        runCatching { if (wake?.isHeld == true) wake.release() }
        runCatching { if (wifi?.isHeld == true) wifi.release() }
    }

    companion object {
        const val TIMEOUT_MS = 10 * 60 * 1000L
        const val REFRESH_MS = 60 * 1000L

        /** HIGH_PERF keeps Wi-Fi awake with the screen off up to Android 13; Android 14 retired it in favour of LOW_LATENCY. */
        @Suppress("DEPRECATION")
        fun wifiMode(sdk: Int): Int = if (sdk >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
    }
}

/**
 * Fallback keep-alive when the foreground service may not start (background start on Android 12+,
 * Android 15's dataSync time limit) and the delayed check after a swipe from recents. It holds the
 * locks while tasks are active and hands back to [DownloadService] as soon as that is allowed again.
 * WorkManager reschedules it by itself if the system stops it before the queue is empty.
 */
class KeepAliveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val g = app.graph
        g.start()
        if (DownloadService.running) return Result.success()
        if (DownloadService.tryStart(app)) return Result.success()
        runCatching { setForeground(foregroundInfo()) }
        val locks = DownloadLocks(app)
        try {
            var idle = 0
            var tick = 0
            while (true) {
                tick++
                val tasks = g.engine.tasks.value.values
                if (KeepAlivePolicy.needsLocks(tasks, g.engine.waitingWifi.value)) locks.acquire() else locks.release()
                if (!KeepAlivePolicy.keepRunning(tasks, g.engine.loaded || tick > KeepAlivePolicy.LOAD_GRACE_TICKS)) {
                    if (++idle >= KeepAlivePolicy.IDLE_TICKS) break
                } else idle = 0
                // The service is the better home (live notification, no job time limit): move back when allowed.
                if (tick % 30 == 0 && (DownloadService.running || DownloadService.tryStart(app))) break
                if (tick % 5 == 0) runCatching { setForeground(foregroundInfo()) }
                delay(1_000)
            }
        } finally {
            locks.release()
        }
        return Result.success()
    }

    private fun foregroundInfo(): ForegroundInfo {
        val g = applicationContext.graph
        val n = Notifs.progress(applicationContext, g.engine.tasks.value.values.toList(), g.engine.speeds.value.values.sum())
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(Notifs.ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(Notifs.ID_PROGRESS, n)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()

    companion object {
        const val TAG = "nova-keepalive"
        const val NAME_NOW = "nova-keepalive"
        const val NAME_LATER = "nova-keepalive-restart"

        fun request(delayMs: Long = 0): OneTimeWorkRequest {
            val b = OneTimeWorkRequestBuilder<KeepAliveWorker>().addTag(TAG)
            if (delayMs > 0) b.setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            else b.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            return b.build()
        }

        /** Right now, expedited when quota allows. */
        fun enqueue(ctx: Context) {
            runCatching { WorkManager.getInstance(ctx).enqueueUniqueWork(NAME_NOW, ExistingWorkPolicy.KEEP, request()) }
        }

        /** A check a few seconds later (after a swipe from recents): restarts the queue if the process was killed. */
        fun enqueueLater(ctx: Context, delayMs: Long = 5_000) {
            runCatching { WorkManager.getInstance(ctx).enqueueUniqueWork(NAME_LATER, ExistingWorkPolicy.REPLACE, request(delayMs)) }
        }
    }
}

/** Battery-optimisation exemption: asked once when the first download starts, and from Settings. */
object Battery {
    private const val PREFS = "nova_battery"
    private const val KEY_ASKED = "asked"

    /** foss may ask directly (it declares REQUEST_IGNORE_BATTERY_OPTIMIZATIONS); play only opens the settings list. */
    val directRequest: Boolean get() = BuildConfig.FLAVOR == "foss"

    fun isExempt(ctx: Context): Boolean = runCatching {
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    }.getOrDefault(false)

    fun shouldAsk(anyActive: Boolean, exempt: Boolean, asked: Boolean): Boolean = anyActive && !exempt && !asked

    fun asked(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)

    fun markAsked(ctx: Context) { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED, true).apply() }

    /** Intents to try in order: the direct request (foss), the system list, then the app's info page. */
    @SuppressLint("BatteryLife")
    fun intents(pkg: String, direct: Boolean): List<Intent> = buildList {
        if (direct) add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
        add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
    }

    fun open(ctx: Context): Boolean {
        for (i in intents(ctx.packageName, directRequest)) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }
}
