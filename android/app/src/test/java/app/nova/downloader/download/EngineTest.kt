package app.nova.downloader.download

import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class EngineTest {
    private lateinit var server: MockWebServer

    @Before fun up() { server = MockWebServer() }
    @After fun down() { runCatching { server.shutdown() } }

    private fun start(fs: FileServer): String { server.dispatcher = fs; server.start(); return url("/media/clip.mp4") }

    /** 127.0.0.1 literal: "localhost" may resolve to ::1 first, which MockWebServer does not listen on. */
    private fun url(path: String) = server.url(path).newBuilder().host("127.0.0.1").build().toString()

    private fun output(t: DTask) = File(t.outputUri!!).readBytes()

    @Test fun multiConnectionDownloadIsByteExact() {
        val data = randomBytes(3 * 1024 * 1024 + 17)
        val fs = FileServer(data)
        val url = start(fs)
        val rig = Rig(cfg = EngineConfig(connections = 4, minChunk = 256 * 1024, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url))
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertEquals("clip.mp4", t.fileName)
        assertEquals(data.size.toLong(), t.total)
        // probe (bytes=0-0) + one request per connection at least
        assertTrue("ranged requests: ${fs.requests}", fs.requests.count { it != null && it != "bytes=0-0" } >= 4)
        assertTrue(t.resumable)
        rig.scope.cancel()
    }

    @Test fun resumesAfterProcessDeathWithoutRefetching() {
        val data = randomBytes(2 * 1024 * 1024)
        val fs = FileServer(data).apply { throttle = { 32 * 1024L } } // ~320 KB/s per connection
        val url = start(fs)
        val store = MemStore()
        val work = tmpDir()
        val cfg = EngineConfig(connections = 4, minChunk = 128 * 1024, retryBaseDelayMs = 50)
        val r1 = Rig(store = store, work = work, cfg = cfg)
        val id = r1.engine.enqueue(NewDownload(url))
        r1.engine.await(id) { it.downloaded > data.size / 4 }
        // Simulate the process dying mid-download.
        r1.scope.cancel()
        Thread.sleep(300)
        val saved = store.map[id]!!
        assertTrue("progress persisted: ${saved.downloaded}", saved.downloaded > 0)
        val reqBefore = fs.requests.size
        // Byte intervals already on disk when the process died.
        val doneRanges = saved.segments.map { it.start until it.start + it.done }

        fs.throttle = { null }
        val r2 = Rig(store = store, work = work, cfg = cfg)
        kotlinx.coroutines.runBlocking { r2.engine.start() }
        val t = r2.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        // No request of the second session starts inside bytes that were already saved.
        val starts = fs.requests.drop(reqBefore).mapNotNull { it?.removePrefix("bytes=")?.substringBefore('-')?.toLongOrNull() }
        assertTrue("second session requests: $starts", starts.isNotEmpty())
        starts.forEach { st -> assertTrue("refetched saved byte $st (done=$doneRanges)", doneRanges.none { r -> !r.isEmpty() && st in r }) }
        r2.scope.cancel()
    }

    @Test fun pauseAndResumeContinuesFromSavedRanges() {
        val data = randomBytes(1536 * 1024)
        val fs = FileServer(data).apply { throttle = { 24 * 1024L } }
        val url = start(fs)
        val rig = Rig(cfg = EngineConfig(connections = 3, minChunk = 128 * 1024, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url))
        rig.engine.await(id) { it.downloaded > 200 * 1024 }
        rig.engine.pause(id)
        val paused = rig.engine.await(id) { it.status == DStatus.PAUSED }
        Thread.sleep(200)
        fs.throttle = { null }
        val reqBefore = fs.requests.size
        rig.engine.resume(id)
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        // After resume no request starts at byte 0 again (no probe needed, ranges continue).
        assertTrue(fs.requests.drop(reqBefore).none { it == "bytes=0-0" })
        assertTrue(paused.downloaded > 0)
        rig.scope.cancel()
    }

    @Test fun dynamicSplitHandsSlowTailToFreeConnection() {
        val data = randomBytes(1024 * 1024)
        val fs = FileServer(data)
        val half = data.size / 2L
        // The connection that starts at the second half is very slow; the first half is fast.
        fs.throttle = { s -> if (s == half) 8 * 1024L else null }
        val url = start(fs)
        val rig = Rig(cfg = EngineConfig(connections = 2, minChunk = 32 * 1024, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url))
        val t = rig.engine.await(id, 30_000) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertTrue("segments after dynamic split: ${t.segments.size}", t.segments.size > 2)
        assertTrue("a request started inside the slow range: ${fs.requests}", fs.requests.any { r ->
            val s = r?.removePrefix("bytes=")?.substringBefore('-')?.toLongOrNull() ?: -1
            s > half
        })
        rig.scope.cancel()
    }

    @Test fun serverWithoutRangesUsesOneStream() {
        val data = randomBytes(300 * 1024)
        val fs = FileServer(data, ranges = false, mime = "audio/mpeg")
        server.dispatcher = fs; server.start()
        val rig = Rig()
        val id = rig.engine.enqueue(NewDownload(url("/song")))
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertEquals("song.mp3", t.fileName)
        assertEquals(false, t.resumable)
        rig.scope.cancel()
    }

    @Test fun autoRetryRecoversFromDroppedConnections() {
        val data = randomBytes(512 * 1024)
        val fs = FileServer(data)
        val drops = AtomicInteger(0)
        fs.fail = { n, _ -> if (n in 1..2 && drops.incrementAndGet() <= 2) MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) else null }
        val url = start(fs)
        val rig = Rig(cfg = EngineConfig(connections = 1, retryBaseDelayMs = 20, minChunk = 64 * 1024))
        val id = rig.engine.enqueue(NewDownload(url))
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertTrue("retries=${t.retries}", t.retries >= 1)
        rig.scope.cancel()
    }

    @Test fun notFoundFailsWithoutRetrying() {
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = MockResponse().setResponseCode(404)
        }
        server.start()
        val rig = Rig()
        val id = rig.engine.enqueue(NewDownload(url("/missing.mp4")))
        val t = rig.engine.await(id) { it.status == DStatus.FAILED }
        assertEquals("HTTP 404", t.error)
        assertEquals(1, server.requestCount)
        rig.scope.cancel()
    }

    @Test fun queueRespectsParallelLimit() {
        val data = randomBytes(256 * 1024)
        val fs = FileServer(data).apply { throttle = { 64 * 1024L } }
        val url = start(fs)
        val rig = Rig(cfg = EngineConfig(maxParallel = 1, connections = 1, retryBaseDelayMs = 50))
        val a = rig.engine.enqueue(NewDownload(url, fileName = "a.mp4"))
        val b = rig.engine.enqueue(NewDownload(url, fileName = "b.mp4"))
        var both = false
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end) {
            val ta = rig.engine.task(a)!!; val tb = rig.engine.task(b)!!
            if (ta.status == DStatus.RUNNING && tb.status == DStatus.RUNNING) both = true
            if (ta.status == DStatus.DONE && tb.status == DStatus.DONE) break
            Thread.sleep(10)
        }
        assertEquals(false, both)
        assertEquals(DStatus.DONE, rig.engine.task(b)!!.status)
        rig.scope.cancel()
    }

    @Test fun speedLimitIsGlobal() {
        val data = randomBytes(600 * 1024)
        val url = start(FileServer(data))
        val rig = Rig(cfg = EngineConfig(connections = 3, minChunk = 64 * 1024, speedLimitBps = 200L * 1024, retryBaseDelayMs = 50))
        val t0 = System.nanoTime()
        val id = rig.engine.enqueue(NewDownload(url))
        val t = rig.engine.await(id, 30_000) { it.status == DStatus.DONE }
        val secs = (System.nanoTime() - t0) / 1e9
        assertArrayEquals(data, output(t))
        // 600 KB at 200 KB/s ≈ 3 s (minus the 50 KB initial burst).
        assertTrue("took $secs s", secs >= 2.2)
        rig.scope.cancel()
    }

    @Test fun wifiOnlyWaitsForUnmeteredNetwork() {
        val data = randomBytes(128 * 1024)
        val url = start(FileServer(data))
        val net = FakeNet(online = true, unmetered = false)
        val rig = Rig(net = net)
        val id = rig.engine.enqueue(NewDownload(url, wifiOnly = true))
        Thread.sleep(500)
        assertEquals(DStatus.QUEUED, rig.engine.task(id)!!.status)
        assertTrue(id in rig.engine.waitingWifi.value)
        net.unmetered = true
        rig.engine.onNetworkChanged()
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        rig.scope.cancel()
    }

    @Test fun scheduledTaskWaitsUntilActivated() {
        val data = randomBytes(64 * 1024)
        val url = start(FileServer(data))
        val rig = Rig()
        val id = rig.engine.enqueue(NewDownload(url, scheduledAt = System.currentTimeMillis() + 3_600_000))
        Thread.sleep(300)
        assertEquals(DStatus.SCHEDULED, rig.engine.task(id)!!.status)
        assertEquals(0, server.requestCount)
        rig.engine.activateScheduled(id)
        rig.engine.await(id) { it.status == DStatus.DONE }
        rig.scope.cancel()
    }
}
