package app.nova.downloader.download

import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * "Any link the owner gives must download": the awkward servers.
 * Redirects, no Content-Length, no Range support, Content-Disposition names, HTTP Basic auth,
 * credentials inside the URL, and a dead mirror that the engine moves off.
 */
class EngineHardCasesTest {
    private lateinit var server: MockWebServer

    @Before fun up() { server = MockWebServer() }
    @After fun down() { runCatching { server.shutdown() } }

    private fun url(path: String) = server.url(path).newBuilder().host("127.0.0.1").build().toString()
    private fun output(t: DTask) = File(t.outputUri!!).readBytes()

    @Test fun followsRedirectsAndKeepsTheFinalUrlForRanges() {
        val data = randomBytes(600 * 1024, seed = 3)
        val hits = HashMap<String, Int>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                hits[path] = (hits[path] ?: 0) + 1
                if (path.startsWith("/go")) {
                    return MockResponse().setResponseCode(302).setHeader("Location", "/real/clip.mp4")
                }
                val range = request.getHeader("Range")
                val total = data.size.toLong()
                return if (range != null) {
                    val s = range.removePrefix("bytes=").substringBefore('-').toLong()
                    val e = range.substringAfter('-').toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                    MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $s-$e/$total")
                        .setHeader("Content-Type", "video/mp4")
                        .setBody(Buffer().write(data.copyOfRange(s.toInt(), (e + 1).toInt())))
                } else {
                    MockResponse().setResponseCode(200).setBody(Buffer().write(data))
                }
            }
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(connections = 3, minChunk = 64 * 1024, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url("/go")))
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertTrue("ranged requests went to the resolved URL", (hits["/real/clip.mp4"] ?: 0) >= 2)
        assertEquals("clip.mp4", t.fileName)
        rig.scope.cancel()
    }

    @Test fun downloadsWithoutContentLengthOrRanges() {
        val data = randomBytes(300 * 1024, seed = 5)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "video/mp4")
                .removeHeader("Content-Length")
                .setChunkedBody(Buffer().write(data), 32 * 1024)
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(connections = 4, minChunk = 64 * 1024, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url("/stream")))
        val t = rig.engine.await(id, 30_000) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertTrue("single connection fallback", !t.resumable)
        assertEquals(data.size.toLong(), t.total)
        rig.scope.cancel()
    }

    @Test fun usesContentDispositionFileName() {
        val data = randomBytes(80 * 1024, seed = 7)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val total = data.size.toLong()
                val range = request.getHeader("Range")!!
                val s = range.removePrefix("bytes=").substringBefore('-').toLong()
                val e = range.substringAfter('-').toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $s-$e/$total")
                    .setHeader("Content-Type", "application/octet-stream")
                    .setHeader("Content-Disposition", "attachment; filename*=UTF-8''%D9%81%DB%8C%D9%84%D9%85.mp4")
                    .setBody(Buffer().write(data.copyOfRange(s.toInt(), (e + 1).toInt())))
            }
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(connections = 2, minChunk = 16 * 1024, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url("/d?id=9")))
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertEquals("فیلم.mp4", t.fileName)
        rig.scope.cancel()
    }

    @Test fun sendsBasicAuthFromTheTaskAndFromTheUrl() {
        val data = randomBytes(40 * 1024, seed = 11)
        val seen = ArrayList<String?>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request.getHeader("Authorization")
                if (request.getHeader("Authorization") == null) {
                    return MockResponse().setResponseCode(401).setHeader("WWW-Authenticate", "Basic realm=\"x\"")
                }
                val total = data.size.toLong()
                val range = request.getHeader("Range")!!
                val s = range.removePrefix("bytes=").substringBefore('-').toLong()
                val e = range.substringAfter('-').toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $s-$e/$total")
                    .setBody(Buffer().write(data.copyOfRange(s.toInt(), (e + 1).toInt())))
            }
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(connections = 1, retryBaseDelayMs = 50))
        val id = rig.engine.enqueue(NewDownload(url("/private/a.bin"), auth = "bob:hunter2"))
        val t = rig.engine.await(id) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        assertTrue("auth header was sent", seen.any { it?.startsWith("Basic ") == true })

        // Same file, credentials inside the URL this time.
        val withCreds = url("/private/b.bin").replace("://", "://bob:hunter2@")
        val id2 = rig.engine.enqueue(NewDownload(withCreds))
        val t2 = rig.engine.await(id2) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t2))
        rig.scope.cancel()
    }

    @Test fun movesToAMirrorWhenTheFirstHostKeepsFailing() {
        val data = randomBytes(200 * 1024, seed = 13)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/broken")) return MockResponse().setResponseCode(503)
                val total = data.size.toLong()
                val range = request.getHeader("Range")
                    ?: return MockResponse().setResponseCode(200).setBody(Buffer().write(data))
                val s = range.removePrefix("bytes=").substringBefore('-').toLong()
                val e = range.substringAfter('-').toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $s-$e/$total")
                    .setBody(Buffer().write(data.copyOfRange(s.toInt(), (e + 1).toInt())))
            }
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(connections = 2, minChunk = 32 * 1024, retryBaseDelayMs = 20, maxRetries = 6))
        val id = rig.engine.enqueue(NewDownload(url("/broken/clip.mp4"), mirrors = listOf(url("/good/clip.mp4"))))
        val t = rig.engine.await(id, 30_000) { it.status == DStatus.DONE }
        assertArrayEquals(data, output(t))
        rig.scope.cancel()
    }

    @Test fun stillFailsFastOnAPermanentError() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(404)
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(retryBaseDelayMs = 20))
        val id = rig.engine.enqueue(NewDownload(url("/missing.mp4")))
        val t = rig.engine.await(id) { it.status == DStatus.FAILED }
        assertEquals(0, t.retries)
        rig.scope.cancel()
    }
}
