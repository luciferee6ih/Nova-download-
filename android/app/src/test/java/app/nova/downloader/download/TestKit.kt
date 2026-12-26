package app.nova.downloader.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

class MemStore : TaskStore {
    val map = ConcurrentHashMap<String, DTask>()
    override suspend fun loadAll() = map.values.toList()
    override suspend fun save(task: DTask) { map[task.id] = task }
    override suspend fun delete(id: String) { map.remove(id) }
}

class CopyPublisher(private val dir: File) : Publisher {
    override suspend fun publish(task: DTask, file: File): String {
        dir.mkdirs()
        val out = File(dir, task.fileName)
        file.copyTo(out, overwrite = true)
        return out.absolutePath
    }
}

class FakeNet(@Volatile var online: Boolean = true, @Volatile var unmetered: Boolean = true) : NetEnv {
    override fun isOnline() = online
    override fun isUnmetered() = unmetered
}

/** Serves [data] with Range support (or without), optional per-request throttling and failure injection. */
class FileServer(
    val data: ByteArray,
    var ranges: Boolean = true,
    var mime: String = "video/mp4",
    var etag: String = "\"v1\"",
) : Dispatcher() {
    val requests = CopyOnWriteArrayList<String?>()
    val served = AtomicLong(0)
    /** Bytes per 100 ms for a request whose range starts at the given offset; null = full speed. */
    var throttle: (start: Long) -> Long? = { null }
    /** Return a response to inject a failure for the n-th request (0-based), or null. */
    var fail: (n: Int, req: RecordedRequest) -> MockResponse? = { _, _ -> null }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val n = requests.size
        val range = request.getHeader("Range")
        requests += range
        fail(n, request)?.let { return it }
        val total = data.size.toLong()
        if (ranges && range != null) {
            val spec = range.removePrefix("bytes=")
            val s = spec.substringBefore('-').toLong()
            val e = spec.substringAfter('-').toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
            if (s >= total) return MockResponse().setResponseCode(416)
            val body = data.copyOfRange(s.toInt(), (e + 1).toInt())
            served.addAndGet(body.size.toLong())
            val r = MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes $s-$e/$total").setHeader("Content-Type", mime).setHeader("ETag", etag)
                .setHeader("Accept-Ranges", "bytes").setBody(Buffer().write(body))
            throttle(s)?.let { r.throttleBody(it, 100, TimeUnit.MILLISECONDS) }
            return r
        }
        served.addAndGet(total)
        val r = MockResponse().setResponseCode(200).setHeader("Content-Type", mime).setBody(Buffer().write(data))
        throttle(0)?.let { r.throttleBody(it, 100, TimeUnit.MILLISECONDS) }
        return r
    }
}

fun randomBytes(n: Int, seed: Int = 1) = Random(seed).nextBytes(n)

fun tmpDir(): File = Files.createTempDirectory("nova").toFile()

class Rig(
    val store: MemStore = MemStore(),
    val work: File = tmpDir(),
    val out: File = tmpDir(),
    val net: FakeNet = FakeNet(),
    var cfg: EngineConfig = EngineConfig(retryBaseDelayMs = 50, minChunk = 64 * 1024),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val client: OkHttpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
    val engine = DownloadEngine(client, store, CopyPublisher(out), work, net, { cfg }, scope)
}

fun DownloadEngine.await(id: String, timeoutMs: Long = 20_000, cond: (DTask) -> Boolean): DTask {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
        val t = task(id)
        if (t != null && cond(t)) return t
        Thread.sleep(20)
    }
    error("timeout waiting; last state = ${task(id)}")
}
