package app.nova.downloader.schedule

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class SchedulerTest {
    private val tz = TimeZone.getTimeZone("Asia/Tehran")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = Calendar.getInstance(tz).apply { clear(); set(y, mo - 1, d, h, mi) }.timeInMillis

    @Test fun nextOccurrence() {
        assertEquals(at(2026, 12, 24, 2, 0), Scheduler.nextAt(at(2026, 12, 23, 23, 30), 2, 0, tz))
        assertEquals(at(2026, 12, 23, 2, 0), Scheduler.nextAt(at(2026, 12, 23, 1, 59), 2, 0, tz))
        assertEquals(at(2026, 12, 24, 2, 0), Scheduler.nextAt(at(2026, 12, 23, 2, 0), 2, 0, tz))
    }

    @Test fun requestCarriesDelayAndNetworkConstraint() {
        val now = 1_000_000L
        val r = Scheduler.request("task-1", now + 90_000, wifiOnly = true, now = now)
        assertEquals(90_000L, r.workSpec.initialDelay)
        assertEquals(NetworkType.UNMETERED, r.workSpec.constraints.requiredNetworkType)
        assertEquals("task-1", r.workSpec.input.getString(Scheduler.KEY_ID))
        assertEquals(true, r.tags.contains(Scheduler.TAG))
        val r2 = Scheduler.request("t", now - 5, wifiOnly = false, now = now)
        assertEquals(0L, r2.workSpec.initialDelay)
        assertEquals(NetworkType.CONNECTED, r2.workSpec.constraints.requiredNetworkType)
    }
}
