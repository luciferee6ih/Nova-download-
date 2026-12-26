package app.nova.downloader.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.coroutineContext

/** Where tasks are persisted (Room on the device, a map in tests). */
interface TaskStore {
    suspend fun loadAll(): List<DTask>
    suspend fun save(task: DTask)
    suspend fun delete(id: String)
}

/** Moves a finished temp file to its final home (MediaStore Downloads, or the private vault). Returns a URI/path. */
fun interface Publisher {
    suspend fun publish(task: DTask, file: File): String
}

/** Network state, so Wi-Fi-only tasks wait instead of using mobile data. */
interface NetEnv {
    fun isOnline(): Boolean
    fun isUnmetered(): Boolean
}

data class EngineConfig(
    val maxParallel: Int = 3,
    val connections: Int = 4,
    val wifiOnly: Boolean = false,
    val speedLimitBps: Long = 0,
    val autoRetry: Boolean = true,
    val maxRetries: Int = 5,
    val minChunk: Long = Ranges.MIN_CHUNK,
    val retryBaseDelayMs: Long = 2_000,
)

/** An HTTP status the engine will not retry (404, 403, ...). */
class HttpError(val code: Int, msg: String) : IOException(msg)

/** The server's file changed between sessions (ETag mismatch), so ranges cannot be resumed. */
class FileChanged : IOException("file changed on server")

/**
 * Download engine in the spirit of Ketch, broader: queue with a parallel limit, multi-connection ranged
 * downloads that resume after a restart (segment progress is persisted), a global speed limit, Wi-Fi-only,
 * auto retry with backoff, and HLS (incl. AES-128) assembled into one file.
 *
 * Pure JVM: Android pieces (Room, MediaStore, connectivity) are injected, so it is unit tested with MockWebServer.
 */
class DownloadEngine(
    private val client: OkHttpClient,
    private val store: TaskStore,
    private val publisher: Publisher,
    private val workDir: File,
    private val net: NetEnv,
    private val config: () -> EngineConfig,
    private val scope: CoroutineScope,
    private val defaultUserAgent: String = "Mozilla/5.0 (Linux; Android 14) Nova/1.0",
    /** Joins stream pieces into one playable file; null leaves the joined stream as it is. */
    private val remuxer: Remuxer? = null,
    /** yt-dlp toolkit (foss flavor) for tasks with a [DTask.backend]; null in play and in tests. */
    private val external: MediaToolkit? = null,
) {
    private val _tasks = MutableStateFlow<Map<String, DTask>>(emptyMap())
    val tasks: StateFlow<Map<String, DTask>> = _tasks.asStateFlow()

    private val _speeds = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Bytes per second per running task. */
    val speeds: StateFlow<Map<String, Long>> = _speeds.asStateFlow()

    /** Task ids waiting for Wi-Fi. */
    private val _waitingWifi = MutableStateFlow<Set<String>>(emptySet())
    val waitingWifi: StateFlow<Set<String>> = _waitingWifi.asStateFlow()

    /** Fired once per task that finishes (for the "download finished" notification). */
    var onFinished: ((DTask) -> Unit)? = null

    private val jobs = ConcurrentHashMap<String, Job>()
    private val lock = Mutex()
    private val limiter = RateLimiter({ config().speedLimitBps })
    private var started = false

    /** True once [start] has loaded the saved tasks (the keep-alive waits for this after a cold restart). */
    @Volatile var loaded = false
        private set

    init { workDir.mkdirs() }

    fun task(id: String): DTask? = _tasks.value[id]

    private fun partFile(id: String) = File(workDir, "$id.part")
    private fun hlsDir(id: String) = File(workDir, "$id.hls")

    /** Loads persisted tasks. Tasks that were running when the process died go back to the queue. */
    suspend fun start() {
        if (started) return
        started = true
        val loaded = store.loadAll().map { t ->
            var n = t
            if (n.status == DStatus.RUNNING || n.status == DStatus.CONNECTING) n = n.copy(status = DStatus.QUEUED)
            if (n.status == DStatus.SCHEDULED && n.scheduledAt in 1..System.currentTimeMillis()) n = n.copy(status = DStatus.QUEUED, scheduledAt = 0)
            // A temp file that vanished means the saved ranges no longer describe real bytes.
            if (!n.isHls && !n.isDash && n.status != DStatus.DONE && n.segments.isNotEmpty() && !partFile(n.id).exists()) {
                n = n.copy(segments = n.segments.map { it.copy(done = 0) }, downloaded = 0)
            }
            n
        }
        _tasks.value = loaded.associateBy { it.id }
        loaded.forEach { store.save(it) }
        this.loaded = true
        pump()
    }

    fun enqueue(req: NewDownload): String {
        val id = UUID.randomUUID().toString()
        val ext = req.backend != null
        val hls = !ext && (req.isHls ?: isHlsUrl(req.url, req.mime))
        val dash = !ext && (req.isDash ?: (!hls && Dash.isDashUrl(req.url, req.mime)))
        val name = Names.sanitize(req.fileName?.takeIf { it.isNotBlank() } ?: Names.guess(req.url, null, req.mime))
        val t = DTask(
            id = id, url = req.url,
            // Stream downloads end as one remuxed file, so they are named .mp4 from the start.
            fileName = if (hls || dash) Remux.outputName(name.substringBeforeLast(".m3u8").substringBeforeLast(".mpd"), Remux.Container.MP4) else name,
            kind = req.kind ?: kindFromMime(req.mime, req.url), isHls = hls, isDash = dash, mime = req.mime,
            referer = req.referer, userAgent = req.userAgent, cookies = req.cookies, thumb = req.thumb,
            quality = req.quality, wifiOnly = req.wifiOnly, toVault = req.toVault, connections = req.connections,
            scheduledAt = req.scheduledAt, headers = req.headers, mirrors = req.mirrors, auth = req.auth,
            backend = req.backend, format = req.format, extra = req.extra,
            status = if (req.scheduledAt > System.currentTimeMillis()) DStatus.SCHEDULED else DStatus.QUEUED,
        )
        put(t)
        pump()
        return id
    }

    fun pause(id: String) {
        val t = task(id) ?: return
        if (t.status == DStatus.DONE) return
        jobs.remove(id)?.cancel(CancellationException("paused"))
        if (t.backend != null) external?.cancel(id)
        update(id) { it.copy(status = DStatus.PAUSED) }
        _waitingWifi.update { it - id }
        pump()
    }

    fun resume(id: String) {
        val t = task(id) ?: return
        if (t.status == DStatus.DONE || t.status.isActive) return
        update(id) { it.copy(status = DStatus.QUEUED, error = null, retries = 0, scheduledAt = 0) }
        pump()
    }

    fun retry(id: String) = resume(id)

    fun pauseAll() = _tasks.value.values.filter { it.status.isActive }.forEach { pause(it.id) }

    fun resumeAll() = _tasks.value.values.filter { it.status == DStatus.PAUSED || it.status == DStatus.FAILED }.forEach { resume(it.id) }

    /** Scheduled task whose time came (called by the WorkManager job). */
    fun activateScheduled(id: String) {
        val t = task(id) ?: return
        if (t.status == DStatus.SCHEDULED) {
            update(id) { it.copy(status = DStatus.QUEUED, scheduledAt = 0) }
            pump()
        }
    }

    fun reschedule(id: String, at: Long, wifiOnly: Boolean) {
        jobs.remove(id)?.cancel(CancellationException("rescheduled"))
        update(id) { it.copy(status = if (at > System.currentTimeMillis()) DStatus.SCHEDULED else DStatus.QUEUED, scheduledAt = at, wifiOnly = wifiOnly) }
        pump()
    }

    fun rename(id: String, name: String) = update(id) { it.copy(fileName = Names.sanitize(name)) }

    fun setConnections(id: String, n: Int) = update(id) { it.copy(connections = n.coerceIn(1, 16)) }

    fun remove(id: String) {
        jobs.remove(id)?.cancel(CancellationException("removed"))
        if (task(id)?.backend != null) external?.cancel(id)
        _tasks.update { it - id }
        _speeds.update { it - id }
        _waitingWifi.update { it - id }
        scope.launch(Dispatchers.IO) {
            partFile(id).delete()
            hlsDir(id).deleteRecursively()
            store.delete(id)
        }
        pump()
    }

    fun clearFinished() = _tasks.value.values.filter { it.status == DStatus.DONE }.forEach { remove(it.id) }

    /** Called when connectivity changes: starts waiting tasks, or stops Wi-Fi-only ones on mobile data. */
    fun onNetworkChanged() {
        val unmetered = net.isUnmetered()
        if (!unmetered) {
            _tasks.value.values.filter { it.status == DStatus.RUNNING || it.status == DStatus.CONNECTING }
                .filter { config().wifiOnly || it.wifiOnly }
                .forEach { t ->
                    jobs.remove(t.id)?.cancel(CancellationException("metered"))
                    update(t.id) { it.copy(status = DStatus.QUEUED) }
                }
        }
        pump()
    }

    private fun put(t: DTask) {
        _tasks.update { it + (t.id to t) }
        scope.launch(Dispatchers.IO) { store.save(t) }
    }

    private fun update(id: String, persist: Boolean = true, block: (DTask) -> DTask) {
        var out: DTask? = null
        _tasks.update { m -> val cur = m[id] ?: return@update m; val n = block(cur); out = n; m + (id to n) }
        if (persist) out?.let { t -> scope.launch(Dispatchers.IO) { if (_tasks.value.containsKey(t.id)) store.save(_tasks.value[t.id] ?: t) } }
    }

    /** Starts queued tasks while there is room under the parallel limit. */
    fun pump() {
        scope.launch {
            lock.withLock {
                val cfg = config()
                val all = _tasks.value.values.sortedBy { it.createdAt }
                var running = all.count { (it.status == DStatus.RUNNING || it.status == DStatus.CONNECTING) && jobs.containsKey(it.id) }
                val waiting = HashSet<String>()
                for (t in all) {
                    if (t.status != DStatus.QUEUED || jobs.containsKey(t.id)) continue
                    if ((cfg.wifiOnly || t.wifiOnly) && !net.isUnmetered()) { waiting += t.id; continue }
                    if (running >= cfg.maxParallel) break
                    running++
                    update(t.id, persist = false) { it.copy(status = DStatus.CONNECTING) }
                    jobs[t.id] = scope.launch(Dispatchers.IO) { run(t.id) }
                }
                _waitingWifi.value = waiting
            }
        }
    }

    private suspend fun run(id: String) {
        try {
            while (true) {
                try {
                    val t = task(id) ?: return
                    when {
                        t.backend != null -> runExternal(t)
                        t.isHls -> runHls(t)
                        t.isDash -> runDash(t)
                        else -> runFile(t)
                    }
                    finish(id)
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val t = task(id) ?: return
                    val cfg = config()
                    val permanent = (e is HttpError && e.code != 408 && e.code != 429 && e.code < 500) || e is IllegalArgumentException || e is UnsupportedOperationException ||
                        (e is app.nova.downloader.browser.ExternalFailure && e.kind.permanent)
                    if (e is FileChanged) {
                        // Start over from byte 0 with fresh ranges.
                        partFile(id).delete()
                        update(id) { it.copy(segments = emptyList(), downloaded = 0, etag = null) }
                        continue
                    }
                    if (!permanent && cfg.autoRetry && t.retries < cfg.maxRetries) {
                        // Every second failed attempt moves to the next mirror (if the task has any).
                        val nextUrl = if (t.mirrors.isNotEmpty() && t.retries % 2 == 1) {
                            val all = listOf(t.url) + t.mirrors
                            all[((all.indexOf(t.resolvedUrl ?: t.url).coerceAtLeast(0)) + 1) % all.size]
                        } else null
                        update(id) { it.copy(retries = it.retries + 1, error = e.message, status = DStatus.CONNECTING, resolvedUrl = nextUrl ?: it.resolvedUrl) }
                        if (nextUrl != null) { partFile(id).delete(); update(id) { it.copy(segments = emptyList(), downloaded = 0, etag = null) } }
                        delay((cfg.retryBaseDelayMs shl t.retries.coerceAtMost(4)).coerceAtMost(30_000))
                        while (!net.isOnline()) delay(1_000)
                        continue
                    }
                    update(id) { it.copy(status = DStatus.FAILED, error = e.message ?: e.javaClass.simpleName) }
                    return
                }
            }
        } finally {
            withContext(NonCancellable) {
                _speeds.update { it - id }
                jobs.remove(id)
                task(id)?.let { store.save(it) }
            }
            pump()
        }
    }

    private suspend fun finish(id: String) {
        val t = task(id) ?: return
        val file = if (t.isHls || t.segmented) File(hlsDir(id), "out") else partFile(id)
        val uri = publisher.publish(t, file)
        file.delete()
        hlsDir(id).deleteRecursively()
        val total = if (t.total > 0) t.total else t.downloaded
        update(id) { it.copy(status = DStatus.DONE, outputUri = uri, finishedAt = System.currentTimeMillis(), downloaded = total, total = total, error = null) }
        task(id)?.let { onFinished?.invoke(it) }
    }

    private fun Request.Builder.withTaskHeaders(t: DTask): Request.Builder {
        header("User-Agent", t.userAgent ?: defaultUserAgent)
        t.referer?.let { header("Referer", it) }
        t.cookies?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
        header("Accept-Encoding", "identity")
        header("Accept", "*/*")
        // Credentials may travel in the task or inside the URL (https://user:pass@host/file).
        val creds = t.auth ?: Urls.userInfo(t.url)
        creds?.takeIf { it.contains(':') }?.let {
            header("Authorization", okhttp3.Credentials.basic(it.substringBefore(':'), it.substringAfter(':')))
        }
        t.headers.forEach { (k, v) -> if (k.isNotBlank()) header(k, v) }
        return this
    }

    /** The URL a request should go to: the server's post-redirect URL when we have it, else the task's. */
    private fun fetchUrl(t: DTask): String = Urls.strip(t.resolvedUrl ?: t.url)

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) { cont.resume(response) { response.close() } }
        })
    }

    private fun check(resp: Response) {
        if (!resp.isSuccessful) { resp.close(); throw HttpError(resp.code, "HTTP ${resp.code}") }
    }

    data class Probe(val total: Long, val ranges: Boolean, val mime: String?, val disposition: String?, val etag: String?, val url: String? = null)

    /** One GET with Range: bytes=0-0 tells the size, whether ranges work, the type and the file name. */
    suspend fun probe(t: DTask): Probe {
        val req = Request.Builder().url(fetchUrl(t)).withTaskHeaders(t).header("Range", "bytes=0-0").build()
        client.newCall(req).await().use { r ->
            check(r)
            val mime = r.header("Content-Type")
            val cd = r.header("Content-Disposition")
            val etag = r.header("ETag") ?: r.header("Last-Modified")
            val finalUrl = r.request.url.toString()
            return if (r.code == 206) {
                Probe(Ranges.totalFromContentRange(r.header("Content-Range")), true, mime, cd, etag, finalUrl)
            } else {
                // A server that answers 200 to a Range request may still accept ranges (Accept-Ranges),
                // and some answer 200 while sending the whole body: only trust an explicit Accept-Ranges.
                val total = r.header("Content-Length")?.toLongOrNull() ?: -1
                val accepts = r.header("Accept-Ranges")?.contains("bytes", true) == true
                Probe(total, accepts && total > 0, mime, cd, etag, finalUrl)
            }
        }
    }

    /**
     * yt-dlp / Spotify task: the toolkit runs the process (download, ffmpeg merge/convert/tag) in
     * the task's working directory; the finished file then takes the normal publish path, so the
     * queue, notification and island treat it like any other download.
     */
    private suspend fun runExternal(t: DTask) {
        val tk = external ?: throw UnsupportedOperationException("yt-dlp is not part of this build")
        update(t.id) { it.copy(status = DStatus.RUNNING, error = null) }
        val dir = hlsDir(t.id).apply { mkdirs() }
        val out = tk.run(t, dir) { p ->
            update(t.id, persist = false) {
                it.copy(
                    downloaded = p.downloaded.coerceAtLeast(0), total = p.total,
                    extra = if (p.note != null && it.extra["source"] != p.note) it.extra + ("source" to p.note) else it.extra,
                    status = if (it.status.isActive) DStatus.RUNNING else it.status,
                )
            }
            _speeds.update { m -> m + (t.id to p.speed.coerceAtLeast(0)) }
        }
        val part = partFile(t.id)
        part.delete()
        if (!out.renameTo(part)) { out.copyTo(part, overwrite = true); out.delete() }
        val ext = out.name.substringAfterLast('.', "").lowercase()
        val base = t.fileName.substringBeforeLast('.').ifBlank { "media" }
        val name = if (ext.isNotEmpty()) "$base.$ext" else t.fileName
        val size = part.length()
        update(t.id) {
            it.copy(fileName = Names.sanitize(name), mime = Names.mimeOf(name), total = size, downloaded = size,
                kind = kindFromMime(Names.mimeOf(name), name).takeIf { k -> k != MediaKind.OTHER } ?: it.kind)
        }
    }

    private suspend fun runFile(start: DTask) {
        var t = start
        val part = partFile(t.id)
        if (t.segments.isEmpty() || t.total <= 0) {
            val p = probe(t)
            val mime = p.mime?.substringBefore(';')?.trim()
            val nameFromServer = p.disposition?.let { Names.fromContentDisposition(it) }
            val name = when {
                nameFromServer != null -> Names.ensureExt(Names.sanitize(nameFromServer), mime)
                // Redirected to a real file name: prefer it over the name guessed from the short link.
                p.url != null && p.url != t.url && Names.fromUrl(p.url)?.contains('.') == true ->
                    Names.ensureExt(Names.sanitize(Names.fromUrl(p.url)!!), mime)
                else -> Names.ensureExt(t.fileName, mime)
            }
            val conns = (if (t.connections > 0) t.connections else config().connections).coerceIn(1, 16)
            val segs = if (p.ranges && p.total > 0) Ranges.split(p.total, conns, config().minChunk)
            else listOf(Seg(0, if (p.total > 0) p.total - 1 else Long.MAX_VALUE - 1))
            part.delete()
            update(t.id) {
                it.copy(total = p.total, resumable = p.ranges && p.total > 0, mime = it.mime ?: mime, fileName = name,
                    resolvedUrl = p.url,
                    kind = if (it.kind == MediaKind.OTHER) kindFromMime(mime, it.url) else it.kind,
                    segments = segs, downloaded = 0, etag = p.etag)
            }
            t = task(t.id)!!
        } else if (!t.resumable) {
            // Server can't resume: start the single stream over.
            part.delete()
            update(t.id) { it.copy(segments = it.segments.map { s -> s.copy(done = 0) }, downloaded = 0) }
            t = task(t.id)!!
        }
        update(t.id, persist = false) { it.copy(status = DStatus.RUNNING, error = null) }

        val live = t.segments.map { LiveSeg(it.start, AtomicLong(it.end), AtomicLong(it.done)) }.toMutableList()
        val conns = (if (t.connections > 0) t.connections else config().connections).coerceIn(1, 16)
        val minChunk = config().minChunk
        RandomAccessFile(part, "rw").use { } // create
        try {
            coroutineScope {
                val ticker = launch { tick(t.id, live) }
                val workers = java.util.concurrent.atomic.AtomicInteger(0)
                lateinit var startWorker: (LiveSeg) -> Unit
                startWorker = { seg ->
                    workers.incrementAndGet()
                    launch(Dispatchers.IO) {
                        fetchSegment(t, seg)
                        workers.decrementAndGet()
                        // Dynamic split: a free connection takes over half of the slowest remaining range.
                        if (t.resumable) splitLargest(live, minChunk)?.let { startWorker(it) }
                    }
                }
                live.filter { !it.complete }.forEach { startWorker(it) }
                // Resumed with fewer open ranges than connections: split right away to use them all.
                if (t.resumable) while (workers.get() < conns) { val ns = splitLargest(live, minChunk) ?: break; startWorker(ns) }
                launch {
                    while (workers.get() > 0) delay(50)
                    ticker.cancel()
                }
            }
        } finally {
            withContext(NonCancellable) { snapshot(t.id, live, persist = true) }
        }
        val after = task(t.id)!!
        if (after.resumable && !Ranges.complete(after.segments)) throw IOException("incomplete download")
    }

    /** A range being fetched; [end] can shrink when another connection takes over its tail. */
    class LiveSeg(val start: Long, val end: AtomicLong, val done: AtomicLong) {
        val next get() = start + done.get()
        val remaining get() = end.get() - next + 1
        val complete get() = remaining <= 0
        fun toSeg() = Seg(start, end.get(), done.get().coerceAtMost(end.get() - start + 1))
    }

    private fun splitLargest(live: MutableList<LiveSeg>, minChunk: Long): LiveSeg? = synchronized(live) {
        val s = live.maxByOrNull { it.remaining } ?: return null
        val rem = s.remaining
        if (rem < 2 * minChunk) return null
        val mid = s.next + rem / 2
        val ns = LiveSeg(mid, AtomicLong(s.end.get()), AtomicLong(0))
        s.end.set(mid - 1)
        live += ns
        ns
    }

    private suspend fun fetchSegment(t: DTask, seg: LiveSeg) {
        if (t.resumable && seg.complete) return
        val b = Request.Builder().url(fetchUrl(t)).withTaskHeaders(t)
        if (t.resumable) {
            b.header("Range", "bytes=${seg.next}-${seg.end.get()}")
            t.etag?.takeIf { it.startsWith("\"") || it.startsWith("W/") }?.let { b.header("If-Range", it) }
        }
        client.newCall(b.build()).await().use { r ->
            check(r)
            if (t.resumable && r.code != 206) throw FileChanged()
            val body = r.body ?: throw IOException("empty body")
            RandomAccessFile(partFile(t.id), "rw").use { raf ->
                var pos = if (t.resumable) seg.next else 0L
                if (!t.resumable) seg.done.set(0)
                raf.seek(pos)
                val buf = ByteArray(64 * 1024)
                val input = body.byteStream()
                while (true) {
                    coroutineContext.ensureActive()
                    val end = if (t.resumable) seg.end.get() else Long.MAX_VALUE
                    if (pos > end) break
                    val want = if (end == Long.MAX_VALUE) buf.size else minOf(buf.size.toLong(), end - pos + 1).toInt()
                    val n = input.read(buf, 0, want)
                    if (n < 0) break
                    limiter.acquire(n)
                    raf.write(buf, 0, n)
                    pos += n
                    seg.done.addAndGet(n.toLong())
                }
                if (t.resumable && pos <= seg.end.get()) throw IOException("connection closed early at $pos of ${seg.end.get()}")
                if (!t.resumable) {
                    // Unknown length: the real end is what the stream gave us.
                    val len = pos
                    seg.end.set(len - 1)
                    update(t.id) { it.copy(total = len, segments = listOf(Seg(0, len - 1, len)), downloaded = len) }
                }
            }
        }
    }

    private suspend fun tick(id: String, live: List<LiveSeg>) {
        fun bytes() = synchronized(live) { live.sumOf { it.done.get() } }
        var lastBytes = bytes()
        var lastAt = System.nanoTime()
        var ema = 0.0
        var lastSave = System.currentTimeMillis()
        while (coroutineContext.isActive) {
            delay(250)
            val now = System.nanoTime()
            val b = bytes()
            val inst = (b - lastBytes) / ((now - lastAt) / 1e9)
            ema = if (ema == 0.0) inst else ema * 0.6 + inst * 0.4
            lastBytes = b; lastAt = now
            _speeds.update { it + (id to ema.toLong()) }
            val persist = System.currentTimeMillis() - lastSave > 2_000
            if (persist) lastSave = System.currentTimeMillis()
            snapshot(id, live, persist = persist)
        }
    }

    private fun snapshot(id: String, live: List<LiveSeg>, persist: Boolean) {
        val segs = synchronized(live) { live.map { it.toSeg() } }.sortedBy { it.start }
        update(id, persist = persist) { t ->
            if (!t.resumable && t.total > 0 && t.segments.size == 1 && t.segments[0].complete) return@update t
            t.copy(segments = segs, downloaded = Ranges.downloaded(segs))
        }
    }

    // ---------------------------------------------------------------- HLS

    private suspend fun fetchBytes(t: DTask, url: String, range: Hls.ByteRange? = null): ByteArray {
        val b = Request.Builder().url(url).withTaskHeaders(t)
        range?.let { b.header("Range", "bytes=${it.offset}-${it.offset + it.length - 1}") }
        client.newCall(b.build()).await().use { r ->
            check(r)
            val body = r.body ?: throw IOException("empty body")
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            val input = body.byteStream()
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                limiter.acquire(n)
                out.write(buf, 0, n)
                hlsBytes(t.id).addAndGet(n.toLong())
            }
            return out.toByteArray()
        }
    }

    private val hlsCounters = ConcurrentHashMap<String, AtomicLong>()
    private fun hlsBytes(id: String) = hlsCounters.getOrPut(id) { AtomicLong(0) }

    /** Resolves a master playlist to the chosen (or best) variant's media playlist. */
    suspend fun loadMedia(t: DTask): Pair<Hls.Media, String> {
        var url = t.url
        repeat(3) {
            val text = String(fetchBytes(t, url), Charsets.UTF_8)
            when (val pl = Hls.parse(text, url)) {
                is Hls.MediaPl -> return pl.media to url
                is Hls.Master -> {
                    val v = pl.variants.firstOrNull { it.label == t.quality } ?: pl.best() ?: throw IOException("empty master playlist")
                    url = v.url
                }
            }
        }
        throw IOException("playlist nesting too deep")
    }

    private suspend fun runHls(t: DTask) {
        update(t.id, persist = false) { it.copy(status = DStatus.CONNECTING) }
        val (media, _) = loadMedia(t)
        if (!media.endList) throw UnsupportedOperationException("live streams can't be saved")
        if (media.segments.isEmpty()) throw IOException("playlist has no segments")
        if (media.segments.any { it.key != null && !it.key.isAes128 }) throw UnsupportedOperationException("SAMPLE-AES / DRM streams are not supported")
        val dir = hlsDir(t.id).apply { mkdirs() }
        val fmp4 = media.isFmp4
        update(t.id) {
            it.copy(hlsTotal = media.segments.size, status = DStatus.RUNNING,
                fileName = it.fileName, mime = "video/mp4", kind = MediaKind.VIDEO)
        }
        val keys = ConcurrentHashMap<String, ByteArray>()
        val keyLock = Mutex()
        suspend fun keyBytes(k: Hls.Key): ByteArray {
            val uri = k.uri ?: throw IOException("AES-128 key without URI")
            keys[uri]?.let { return it }
            return keyLock.withLock { keys.getOrPut(uri) { fetchBytes(t, uri) } }
        }
        suspend fun decrypt(data: ByteArray, k: Hls.Key?, seq: Long): ByteArray =
            if (k == null || k.isNone) data else Hls.decryptAes128(data, keyBytes(k), Hls.ivFor(k, seq))

        val initFile = File(dir, "init")
        if (fmp4 && !initFile.exists()) {
            val raw = fetchBytes(t, media.initUrl!!, media.initRange)
            File(dir, "init.tmp").apply { writeBytes(decrypt(raw, media.initKey, 0)); renameTo(initFile) }
        }
        val segFiles = media.segments.indices.map { File(dir, "%06d.seg".format(it)) }
        val doneCount = AtomicLong(segFiles.count { it.exists() }.toLong())
        update(t.id) { it.copy(hlsDone = doneCount.get().toInt()) }
        val conns = (if (t.connections > 0) t.connections else config().connections).coerceIn(1, 8)
        val gate = Semaphore(conns)
        hlsCounters[t.id] = AtomicLong(segFiles.filter { it.exists() }.sumOf { it.length() })
        coroutineScope {
            val ticker = launch {
                var last = hlsBytes(t.id).get(); var lastAt = System.nanoTime(); var ema = 0.0
                while (isActive) {
                    delay(250)
                    val now = System.nanoTime(); val b = hlsBytes(t.id).get()
                    val inst = (b - last) / ((now - lastAt) / 1e9); last = b; lastAt = now
                    ema = if (ema == 0.0) inst else ema * 0.6 + inst * 0.4
                    _speeds.update { it + (t.id to ema.toLong()) }
                    val done = doneCount.get().toInt()
                    // Estimate total from average segment size so far.
                    val est = if (done > 0) (b.toDouble() / done * media.segments.size).toLong() else -1
                    update(t.id, persist = false) { it.copy(hlsDone = done, downloaded = b, total = est) }
                }
            }
            try {
                media.segments.mapIndexed { i, s ->
                    async(Dispatchers.IO) {
                        val f = segFiles[i]
                        if (f.exists()) return@async
                        gate.withPermit {
                            val data = decrypt(fetchBytes(t, s.url, s.range), s.key, s.sequence)
                            val tmp = File(dir, f.name + ".tmp")
                            tmp.writeBytes(data)
                            tmp.renameTo(f)
                            val d = doneCount.incrementAndGet().toInt()
                            update(t.id, persist = d % 10 == 0) { it.copy(hlsDone = d) }
                        }
                    }
                }.awaitAll()
            } finally {
                ticker.cancel()
                withContext(NonCancellable) { update(t.id) { it.copy(hlsDone = doneCount.get().toInt()) } }
            }
        }
        // Concatenate: [init] + segments in order, then remux into one ordinary video file.
        val joined = File(dir, "joined")
        joined.outputStream().buffered().use { os ->
            if (fmp4) initFile.inputStream().use { it.copyTo(os) }
            segFiles.forEach { f -> f.inputStream().use { it.copyTo(os) } }
        }
        finishSegmented(t.id, listOf(joined), media.segments.size, fallbackExt = if (fmp4) "mp4" else "ts")
    }

    // ---------------------------------------------------------------- DASH

    /**
     * Saves a DASH stream that is self-contained: a progressive BaseURL file is handed back to the
     * normal file path, a muxed segment list is fetched and joined. Everything else (separate audio
     * and video, DRM, live) is refused with a message instead of a broken file.
     */
    private suspend fun runDash(start: DTask) {
        update(start.id, persist = false) { it.copy(status = DStatus.CONNECTING) }
        val xml = String(fetchBytes(start, fetchUrl(start)), Charsets.UTF_8)
        val plan = Dash.plan(xml, fetchUrl(start))
        if (plan.video.progressive && plan.audio == null) {
            update(start.id) { it.copy(isDash = false, resolvedUrl = plan.video.baseUrl, segments = emptyList(), downloaded = 0, quality = it.quality ?: plan.video.label) }
            runFile(task(start.id)!!)
            return
        }
        val t = task(start.id)!!
        val dir = hlsDir(t.id).apply { mkdirs() }
        val totalSegments = plan.video.segmentUrls.size + (plan.audio?.segmentUrls?.size ?: 0)
        update(t.id) {
            it.copy(
                hlsTotal = totalSegments.coerceAtLeast(1), status = DStatus.RUNNING, kind = MediaKind.VIDEO,
                quality = it.quality ?: plan.video.label,
            )
        }
        hlsCounters[t.id] = AtomicLong(0)
        val doneCount = AtomicLong(0)
        val conns = (if (t.connections > 0) t.connections else config().connections).coerceIn(1, 8)
        val gate = Semaphore(conns)

        /** Downloads one representation into [tag] and returns the joined file. */
        suspend fun fetchStream(rep: Dash.Representation, tag: String): File = coroutineScope {
            val sub = File(dir, tag).apply { mkdirs() }
            if (rep.progressive && rep.baseUrl != null) {
                val f = File(sub, "stream")
                if (!f.exists()) f.writeBytes(fetchBytes(t, rep.baseUrl))
                doneCount.incrementAndGet()
                return@coroutineScope f
            }
            val initFile = File(sub, "init")
            if (rep.initUrl != null && !initFile.exists()) {
                File(sub, "init.tmp").apply { writeBytes(fetchBytes(t, rep.initUrl)); renameTo(initFile) }
            }
            val segFiles = rep.segmentUrls.indices.map { File(sub, "%06d.seg".format(it)) }
            rep.segmentUrls.mapIndexed { i, u ->
                async(Dispatchers.IO) {
                    val f = segFiles[i]
                    if (!f.exists()) gate.withPermit {
                        val tmp = File(sub, f.name + ".tmp")
                        tmp.writeBytes(fetchBytes(t, u))
                        tmp.renameTo(f)
                    }
                    val d = doneCount.incrementAndGet().toInt()
                    update(t.id, persist = d % 10 == 0) { it.copy(hlsDone = d) }
                }
            }.awaitAll()
            val joined = File(sub, "joined")
            joined.outputStream().buffered().use { os ->
                if (initFile.exists()) initFile.inputStream().use { it.copyTo(os) }
                segFiles.forEach { f -> f.inputStream().use { it.copyTo(os) } }
            }
            joined
        }

        coroutineScope {
            val ticker = launch {
                var last = hlsBytes(t.id).get(); var lastAt = System.nanoTime(); var ema = 0.0
                while (isActive) {
                    delay(250)
                    val now = System.nanoTime(); val b = hlsBytes(t.id).get()
                    val inst = (b - last) / ((now - lastAt) / 1e9); last = b; lastAt = now
                    ema = if (ema == 0.0) inst else ema * 0.6 + inst * 0.4
                    _speeds.update { it + (t.id to ema.toLong()) }
                    val done = doneCount.get().toInt()
                    val est = if (done > 0 && totalSegments > 0) (b.toDouble() / done * totalSegments).toLong() else -1
                    update(t.id, persist = false) { it.copy(hlsDone = done, downloaded = b, total = est) }
                }
            }
            try {
                val video = fetchStream(plan.video, "v")
                val audio = plan.audio?.let { fetchStream(it, "a") }
                ticker.cancel()
                finishSegmented(t.id, listOfNotNull(video, audio), totalSegments, fallbackExt = "mp4")
            } finally {
                ticker.cancel()
            }
        }
    }

    /**
     * Last step for every segmented download: hand the pieces to the remuxer so the owner ends up
     * with one ordinary video file (MP4, or WebM for VP9/Opus), not `.ts` fragments or a playlist.
     * If the device cannot remux those codecs the joined stream is published as it is, under its own
     * extension, so nothing is ever lost.
     */
    private suspend fun finishSegmented(id: String, pieces: List<File>, segmentCount: Int, fallbackExt: String) {
        val t = task(id) ?: return
        val dir = hlsDir(id)
        val out = File(dir, "out")
        val target = File(dir, "remuxed")
        val container = if (remuxer != null && pieces.isNotEmpty()) remuxer.remux(pieces, target) else null
        if (container != null && target.exists() && target.length() > 0) {
            target.renameTo(out)
            pieces.forEach { runCatching { it.delete() } }
            val name = Remux.outputName(t.fileName, container)
            val size = out.length()
            update(id) {
                it.copy(fileName = name, mime = container.mime, total = size, downloaded = size, hlsDone = segmentCount, remuxed = true)
            }
        } else {
            // No remuxer (plain JVM tests) or codecs the muxer refuses: publish the joined stream.
            val joined = pieces.firstOrNull()
            if (joined != null && joined != out) { out.delete(); joined.renameTo(out) }
            val size = out.length()
            // Name the file after what it really is, so nobody gets an .mp4 that is really MPEG-TS.
            val name = t.fileName.substringBeforeLast('.', t.fileName) + "." + fallbackExt
            update(id) {
                it.copy(fileName = name, mime = Names.mimeOf(name), total = size, downloaded = size, hlsDone = segmentCount, remuxed = false)
            }
        }
    }
}
