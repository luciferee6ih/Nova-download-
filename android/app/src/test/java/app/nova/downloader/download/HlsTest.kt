package app.nova.downloader.download

import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class HlsTest {
    private val master = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
        360/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
        https://cdn.example.com/1080/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
        720/index.m3u8
    """.trimIndent()

    @Test fun parsesMasterAndPicksBest() {
        val pl = Hls.parse(master, "https://site.com/v/master.m3u8") as Hls.Master
        assertEquals(3, pl.variants.size)
        assertEquals("https://site.com/v/360/index.m3u8", pl.variants[0].url)
        assertEquals("avc1.4d401e,mp4a.40.2", pl.variants[0].codecs)
        assertEquals(1080, pl.best()!!.height)
        assertEquals("1080p", pl.best()!!.label)
    }

    @Test fun parsesMediaPlaylistWithKeysRangesAndMap() {
        val text = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:7
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.example.com/k?id=1,2",IV=0x000102030405060708090A0B0C0D0E0F
            #EXTINF:6.0,
            seg7.m4s
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:5.5,
            #EXT-X-BYTERANGE:1000@2000
            seg8.m4s
            #EXT-X-BYTERANGE:500
            #EXTINF:4,
            seg9.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val m = (Hls.parse(text, "https://cdn.x/a/b/media.m3u8") as Hls.MediaPl).media
        assertEquals(3, m.segments.size)
        assertEquals("https://cdn.x/a/b/init.mp4", m.initUrl)
        assertEquals(Hls.ByteRange(720, 0), m.initRange)
        assertTrue(m.isFmp4)
        assertTrue(m.endList)
        val k = m.segments[0].key!!
        assertTrue(k.isAes128)
        assertEquals("https://keys.example.com/k?id=1,2", k.uri)
        assertArrayEquals(ByteArray(16) { it.toByte() }, k.iv)
        assertEquals(7L, m.segments[0].sequence)
        assertNull(m.segments[1].key)
        assertEquals(Hls.ByteRange(1000, 2000), m.segments[1].range)
        assertEquals(Hls.ByteRange(500, 3000), m.segments[2].range)
        assertEquals(15.5, m.duration, 0.001)
    }

    @Test fun ivDefaultsToSequenceNumber() {
        val iv = Hls.ivFor(Hls.Key("AES-128", "k", null), 0x0102)
        assertEquals(16, iv.size)
        assertEquals(0x01.toByte(), iv[14]); assertEquals(0x02.toByte(), iv[15]); assertEquals(0.toByte(), iv[0])
    }

    @Test fun aesRoundTrip() {
        val key = ByteArray(16) { (it * 7).toByte() }
        val iv = Hls.ivFor(Hls.Key("AES-128", null, null), 42)
        val plain = randomBytes(188 * 100 + 5)
        assertArrayEquals(plain, Hls.decryptAes128(Hls.encryptAes128(plain, key, iv), key, iv))
    }

    @Test fun downloadsEncryptedStreamIntoOneFile() {
        val key = ByteArray(16) { (it + 3).toByte() }
        val explicitIv = ByteArray(16) { (0xA0 + it).toByte() }
        val plains = (0 until 6).map { randomBytes(188 * (50 + it * 3), seed = it + 10) }
        val server = MockWebServer()
        var keyHits = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path!!
                return when {
                    p.endsWith("master.m3u8") -> MockResponse().setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=640x360\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=9000,RESOLUTION=1920x1080\nhigh.m3u8\n")
                    p.endsWith("high.m3u8") -> MockResponse().setBody(buildString {
                        append("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:100\n")
                        append("#EXT-X-KEY:METHOD=AES-128,URI=\"/key.bin\"\n")
                        for (i in 0 until 3) append("#EXTINF:4,\ns$i.ts\n")
                        append("#EXT-X-KEY:METHOD=AES-128,URI=\"/key.bin\",IV=0x" + explicitIv.joinToString("") { "%02X".format(it) } + "\n")
                        for (i in 3 until 6) append("#EXTINF:4,\ns$i.ts\n")
                        append("#EXT-X-ENDLIST\n")
                    })
                    p.endsWith("low.m3u8") -> MockResponse().setResponseCode(500)
                    p == "/key.bin" -> { keyHits++; MockResponse().setBody(Buffer().write(key)) }
                    p.contains("/s") && p.endsWith(".ts") -> {
                        val i = p.substringAfterLast("/s").removeSuffix(".ts").toInt()
                        val iv = if (i < 3) Hls.ivFor(Hls.Key("AES-128", null, null), 100L + i) else explicitIv
                        MockResponse().setBody(Buffer().write(Hls.encryptAes128(plains[i], key, iv)))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val rig = Rig(cfg = EngineConfig(connections = 3, retryBaseDelayMs = 20))
        val id = rig.engine.enqueue(NewDownload(server.url("/v/master.m3u8").newBuilder().host("127.0.0.1").build().toString(), fileName = "show.m3u8"))
        val t = rig.engine.await(id, 30_000) { it.status == DStatus.DONE || it.status == DStatus.FAILED }
        assertEquals(t.error, DStatus.DONE, t.status)
        val expected = ByteArrayOutputStream().apply { plains.forEach { write(it) } }.toByteArray()
        assertArrayEquals(expected, File(t.outputUri!!).readBytes())
        // Without a remuxer (plain JVM test) the joined MPEG-TS keeps its true extension; on a device
        // AndroidRemuxer turns it into show.mp4 — see RemuxPipelineTest.
        assertEquals("show.ts", t.fileName)
        assertEquals(6, t.hlsDone)
        assertEquals(1, keyHits) // key fetched once and cached
        rig.scope.cancel()
        server.shutdown()
    }

    @Test fun liveStreamsAreRefused() {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\na.ts\n")
        }
        server.start()
        val rig = Rig()
        val id = rig.engine.enqueue(NewDownload(server.url("/live.m3u8").newBuilder().host("127.0.0.1").build().toString()))
        val t = rig.engine.await(id) { it.status == DStatus.FAILED }
        assertTrue(t.error!!.contains("live"))
        rig.scope.cancel()
        server.shutdown()
    }
}
