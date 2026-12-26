package app.nova.downloader

import android.content.Context
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.OutOfQuotaPolicy
import app.nova.downloader.download.Backends
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.DTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class KeepAliveTest {
    private fun t(id: String, s: DStatus, backend: String? = null) = DTask(id = id, url = "https://x/$id", fileName = "$id.bin", status = s, backend = backend)

    @Test fun serviceStaysWhileAnythingIsQueuedOrRunning() {
        assertTrue(KeepAlivePolicy.keepRunning(listOf(t("a", DStatus.DONE), t("b", DStatus.QUEUED)), loaded = true))
        assertTrue(KeepAlivePolicy.keepRunning(listOf(t("a", DStatus.CONNECTING)), loaded = true))
        assertFalse(KeepAlivePolicy.keepRunning(listOf(t("a", DStatus.PAUSED), t("b", DStatus.DONE), t("c", DStatus.FAILED), t("d", DStatus.SCHEDULED)), loaded = true))
        assertFalse(KeepAlivePolicy.keepRunning(emptyList(), loaded = true))
    }

    @Test fun coldRestartWaitsForSavedTasksToLoad() {
        // After a sticky restart the task map is empty until the engine has read the database.
        assertTrue(KeepAlivePolicy.keepRunning(emptyList(), loaded = false))
    }

    @Test fun ytdlpAndSpotifyTasksCountAsActive() {
        assertTrue(KeepAlivePolicy.keepRunning(listOf(t("y", DStatus.RUNNING, Backends.YTDLP)), loaded = true))
        assertTrue(KeepAlivePolicy.keepRunning(listOf(t("s", DStatus.QUEUED, Backends.SPOTIFY)), loaded = true))
        assertTrue(KeepAlivePolicy.needsLocks(listOf(t("y", DStatus.RUNNING, Backends.YTDLP)), emptySet()))
    }

    @Test fun locksOnlyWhileBytesCanMove() {
        assertTrue(KeepAlivePolicy.needsLocks(listOf(t("a", DStatus.RUNNING)), emptySet()))
        assertTrue(KeepAlivePolicy.needsLocks(listOf(t("a", DStatus.QUEUED)), emptySet()))
        // Everything is waiting for Wi-Fi: keep the service, but let the CPU sleep.
        assertFalse(KeepAlivePolicy.needsLocks(listOf(t("a", DStatus.QUEUED), t("b", DStatus.QUEUED)), setOf("a", "b")))
        assertTrue(KeepAlivePolicy.keepRunning(listOf(t("a", DStatus.QUEUED)), loaded = true))
        assertFalse(KeepAlivePolicy.needsLocks(listOf(t("a", DStatus.PAUSED), t("b", DStatus.DONE)), emptySet()))
    }

    @Test fun wakeLockAcquiredAndReleased() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val locks = DownloadLocks(ctx)
        assertFalse(locks.held)
        locks.acquire()
        assertTrue(locks.held)
        val wl = ShadowPowerManager.getLatestWakeLock()
        assertTrue(wl.isHeld)
        locks.acquire() // refresh is idempotent
        locks.release()
        assertFalse(locks.held)
        assertFalse(wl.isHeld)
        locks.release() // double release is safe
    }

    @Suppress("DEPRECATION")
    @Test fun wifiModePerApi() {
        assertEquals(WifiManager.WIFI_MODE_FULL_HIGH_PERF, DownloadLocks.wifiMode(26))
        assertEquals(WifiManager.WIFI_MODE_FULL_HIGH_PERF, DownloadLocks.wifiMode(33))
        assertEquals(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, DownloadLocks.wifiMode(34))
        assertEquals(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, DownloadLocks.wifiMode(36))
    }

    @Test fun fallbackWorkerIsExpeditedAndRestartCheckIsDelayed() {
        val now = KeepAliveWorker.request()
        assertTrue(now.workSpec.expedited)
        assertEquals(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST, now.workSpec.outOfQuotaPolicy)
        assertTrue(now.tags.contains(KeepAliveWorker.TAG))
        val later = KeepAliveWorker.request(5_000)
        assertFalse(later.workSpec.expedited)
        assertEquals(5_000L, later.workSpec.initialDelay)
    }

    @Test fun batteryPromptAskedOnce() {
        assertTrue(Battery.shouldAsk(anyActive = true, exempt = false, asked = false))
        assertFalse(Battery.shouldAsk(anyActive = false, exempt = false, asked = false))
        assertFalse(Battery.shouldAsk(anyActive = true, exempt = true, asked = false))
        assertFalse(Battery.shouldAsk(anyActive = true, exempt = false, asked = true))
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(Battery.asked(ctx))
        Battery.markAsked(ctx)
        assertTrue(Battery.asked(ctx))
    }

    @Test fun batteryIntentsPerFlavor() {
        val direct = Battery.intents("app.nova.downloader", direct = true)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, direct.first().action)
        assertEquals("package:app.nova.downloader", direct.first().dataString)
        val list = Battery.intents("app.nova.downloader", direct = false)
        assertTrue(list.none { it.action == Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS })
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, list.first().action)
        assertEquals(BuildConfig.FLAVOR == "foss", Battery.directRequest)
    }

    // --- manifests: the 1.3.0 betas declared ".download.DownloadService", a class that does not exist,
    // so the foreground service never started and downloads died with the app. Guard against that.

    private fun names(f: File, tag: String): List<String> {
        if (!f.exists()) return emptyList()
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(f)
        val nodes = doc.getElementsByTagName(tag)
        return (0 until nodes.length).mapNotNull { (nodes.item(it) as org.w3c.dom.Element).getAttributeNS("http://schemas.android.com/apk/res/android", "name").takeIf { n -> n.isNotEmpty() } }
    }

    @Test fun everyDeclaredComponentExists() {
        val main = File("src/main/AndroidManifest.xml")
        assertTrue("run from the app module", main.exists())
        val declared = listOf("service", "activity", "receiver").flatMap { names(main, it) }.filter { it.startsWith(".") }
        assertTrue(".DownloadService" in declared)
        declared.forEach { n -> Class.forName("app.nova.downloader$n") }
        assertEquals(DownloadService::class.java.name, "app.nova.downloader.DownloadService")
    }

    @Test fun batteryPermissionOnlyInFoss() {
        val perm = "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"
        assertFalse(perm in names(File("src/main/AndroidManifest.xml"), "uses-permission"))
        assertFalse(perm in names(File("src/play/AndroidManifest.xml"), "uses-permission"))
        assertTrue(perm in names(File("src/foss/AndroidManifest.xml"), "uses-permission"))
        assertTrue("android.permission.WAKE_LOCK" in names(File("src/main/AndroidManifest.xml"), "uses-permission"))
    }
}
