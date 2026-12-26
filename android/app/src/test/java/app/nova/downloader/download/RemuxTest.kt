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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class RemuxDecisionTest {

    @Test fun picksMp4ForTheUsualCodecs() {
        assertEquals(Remux.Container.MP4, Remux.containerFor(listOf("video/avc", "audio/mp4a-latm")))
        assertEquals(Remux.Container.MP4, Remux.containerFor(listOf("video/hevc", "audio/mpeg")))
        assertEquals(Remux.Container.MP4, Remux.containerFor(listOf("avc1.640028", "mp4a.40.2")))
    }

    @Test fun picksWebmForVpxAndOpus() {
        assertEquals(Remux.Container.WEBM, Remux.containerFor(listOf("video/x-vnd.on2.vp9", "audio/opus")))
        assertEquals(Remux.Container.WEBM, Remux.containerFor(listOf("vp09.00.41.08", "opus")))
    }

    @Test fun audioOnlyStreamsBecomeM4a() {
        assertEquals(Remux.Container.M4A, Remux.containerFor(listOf("audio/mp4a-latm")))
    }

    @Test fun renamesToTheRealContainer() {
        assertEquals("clip.mp4", Remux.outputName("clip.ts", Remux.Container.MP4))
        assertEquals("clip.mp4", Remux.outputName("clip.m3u8", Remux.Container.MP4))
        assertEquals("tokyo rain.webm", Remux.outputName("tokyo rain.mp4", Remux.Container.WEBM))
        assertEquals("video.mp4", Remux.outputName("", Remux.Container.MP4))
    }

    @Test fun knowsWhatStillLooksLikeFragments() {
        assertTrue(Remux.looksFragmented("a.ts"))
        assertTrue(Remux.looksFragmented("master.m3u8"))
        assertTrue(Remux.looksFragmented("seg-1.m4s"))
        assertFalse(Remux.looksFragmented("movie.mp4"))
        assertFalse(Remux.looksFragmented("song.m4a"))
    }
}

/**
 * The muxing path end to end, with a fake muxer standing in for MediaMuxer (which needs a device):
 * an HLS download must leave one file with an .mp4 name, and the segments must be gone.
 */
class RemuxPipelineTest {
    private lateinit var server: MockWebServer

    @Before fun up() { server = MockWebServer() }
    @After fun down() { runCatching { server.shutdown() } }

    /** Pretends to be MediaMuxer: concatenates the inputs and records what it was given. */
    private class FakeMuxer(val container: Remux.Container? = Remux.Container.MP4) : Remuxer {
        var calls = 0
        var lastInputs: List<File> = emptyList()
        override suspend fun remux(inputs: List<File>, out: File): Remux.Container? {
            calls++
            lastInputs = inputs
            if (container == null) return null
            out.outputStream().use { os -> inputs.forEach { f -> f.inputStream().use { it.copyTo(os) } } }
            return container
        }
    }

    private fun url(path: String) = server.url(path).newBuilder().host("127.0.0.1").build().toString()

    private fun serveHls(segments: List<ByteArray>, key: ByteArray? = null) {
        // url() starts the server, so the dispatcher is installed after the playlist is built.
        val playlist = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n")
            if (key != null) append("#EXT-X-KEY:METHOD=AES-128,URI=\"${url("/key.bin")}\"\n")
            segments.indices.forEach { append("#EXTINF:4.0,\n${url("/seg$it.ts")}\n") }
            append("#EXT-X-ENDLIST\n")
        }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                return when {
                    path.endsWith(".m3u8") -> MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(playlist)
                    path == "/key.bin" -> MockResponse().setBody(Buffer().write(key!!))
                    path.startsWith("/seg") -> {
                        val i = path.removePrefix("/seg").removeSuffix(".ts").toInt()
                        MockResponse().setBody(Buffer().write(segments[i]))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test fun hlsEndsAsOneMp4NotTsFragments() {
        val segs = (0 until 4).map { randomBytes(20_000, seed = it + 1) }
        serveHls(segs)
        val muxer = FakeMuxer()
        val rig = Rig(cfg = EngineConfig(connections = 2, retryBaseDelayMs = 50))
        val engine = DownloadEngine(rig.client, rig.store, CopyPublisher(rig.out), rig.work, rig.net, { rig.cfg }, rig.scope, remuxer = muxer)
        val id = engine.enqueue(NewDownload(url("/stream/master.m3u8")))
        val t = engine.await(id, 30_000) { it.status == DStatus.DONE }

        assertTrue("name must be mp4, was ${t.fileName}", t.fileName.endsWith(".mp4"))
        assertFalse(Remux.looksFragmented(t.fileName))
        assertEquals("video/mp4", t.mime)
        assertTrue(t.remuxed)
        assertEquals(1, muxer.calls)
        // One output file, byte-identical to the joined segments.
        val out = File(t.outputUri!!)
        assertEquals(segs.sumOf { it.size }.toLong(), out.length())
        assertArrayEquals(segs.reduce { a, b -> a + b }, out.readBytes())
        // Nothing left behind in the work directory.
        assertTrue(rig.work.listFiles().orEmpty().none { it.name.startsWith(id) })
        rig.scope.cancel()
    }

    @Test fun encryptedHlsIsDecryptedThenMuxed() {
        val key = ByteArray(16) { (it * 7).toByte() }
        val plain = (0 until 3).map { randomBytes(16_000, seed = it + 9) }
        val encrypted = plain.mapIndexed { i, data -> Hls.encryptAes128(data, key, Hls.ivFor(Hls.Key("AES-128", null, null), i.toLong())) }
        serveHls(encrypted, key)
        val muxer = FakeMuxer()
        val rig = Rig(cfg = EngineConfig(connections = 2, retryBaseDelayMs = 50))
        val engine = DownloadEngine(rig.client, rig.store, CopyPublisher(rig.out), rig.work, rig.net, { rig.cfg }, rig.scope, remuxer = muxer)
        val id = engine.enqueue(NewDownload(url("/enc/master.m3u8")))
        val t = engine.await(id, 30_000) { it.status == DStatus.DONE }

        assertTrue(t.fileName.endsWith(".mp4"))
        assertArrayEquals(plain.reduce { a, b -> a + b }, File(t.outputUri!!).readBytes())
        rig.scope.cancel()
    }

    @Test fun keepsTheJoinedStreamWhenTheDeviceCannotRemux() {
        val segs = (0 until 2).map { randomBytes(10_000, seed = it + 20) }
        serveHls(segs)
        val muxer = FakeMuxer(container = null)   // MediaMuxer refused these codecs
        val rig = Rig(cfg = EngineConfig(connections = 1, retryBaseDelayMs = 50))
        val engine = DownloadEngine(rig.client, rig.store, CopyPublisher(rig.out), rig.work, rig.net, { rig.cfg }, rig.scope, remuxer = muxer)
        val id = engine.enqueue(NewDownload(url("/raw/master.m3u8")))
        val t = engine.await(id, 30_000) { it.status == DStatus.DONE }

        assertFalse(t.remuxed)
        // The file is still delivered, whole, rather than lost.
        assertArrayEquals(segs.reduce { a, b -> a + b }, File(t.outputUri!!).readBytes())
        rig.scope.cancel()
    }

}
