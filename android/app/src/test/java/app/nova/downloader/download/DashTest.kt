package app.nova.downloader.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashTest {

    private val progressive = """
        <MPD type="static" mediaPresentationDuration="PT30S">
          <Period>
            <AdaptationSet mimeType="video/mp4">
              <Representation id="1" bandwidth="800000" width="1280" height="720" codecs="avc1.64001f,mp4a.40.2">
                <BaseURL>clip-720.mp4</BaseURL>
              </Representation>
              <Representation id="2" bandwidth="2400000" width="1920" height="1080" codecs="avc1.640028,mp4a.40.2">
                <BaseURL>clip-1080.mp4</BaseURL>
              </Representation>
            </AdaptationSet>
          </Period>
        </MPD>
    """.trimIndent()

    private val segmented = """
        <MPD type="static">
          <Period>
            <AdaptationSet mimeType="video/mp4" codecs="avc1.4d401f,mp4a.40.2">
              <Representation id="v0" bandwidth="1000000" width="854" height="480">
                <SegmentTemplate initialization="init-${'$'}RepresentationID${'$'}.m4s" media="seg-${'$'}RepresentationID${'$'}-${'$'}Number%04d${'$'}.m4s" startNumber="1">
                  <SegmentTimeline><S d="2000" r="2"/></SegmentTimeline>
                </SegmentTemplate>
              </Representation>
            </AdaptationSet>
          </Period>
        </MPD>
    """.trimIndent()

    private val splitAudioVideo = """
        <MPD type="static">
          <Period>
            <AdaptationSet mimeType="video/mp4" codecs="avc1.4d401f">
              <Representation id="v" bandwidth="900000" width="640" height="360"><BaseURL>v.mp4</BaseURL></Representation>
            </AdaptationSet>
            <AdaptationSet mimeType="audio/mp4" codecs="mp4a.40.2">
              <Representation id="a" bandwidth="128000"><BaseURL>a.m4a</BaseURL></Representation>
            </AdaptationSet>
          </Period>
        </MPD>
    """.trimIndent()

    @Test fun detectsDashUrls() {
        assertTrue(Dash.isDashUrl("https://x.test/stream.mpd", null))
        assertTrue(Dash.isDashUrl("https://x.test/s?id=1", "application/dash+xml"))
        assertTrue(!Dash.isDashUrl("https://x.test/a.m3u8", null))
    }

    @Test fun picksBestProgressiveRepresentation() {
        val rep = Dash.plan(progressive, "https://cdn.test/v/manifest.mpd").video
        assertTrue(rep.progressive)
        assertEquals("https://cdn.test/v/clip-1080.mp4", rep.baseUrl)
        assertEquals(1080, rep.height)
        assertEquals("1080p", rep.label)
    }

    @Test fun expandsSegmentTemplates() {
        assertEquals("seg-v0-0007.m4s", Dash.expand("seg-\$RepresentationID\$-\$Number%04d\$.m4s", "v0", 0, 7))
        assertEquals("seg-3.m4s", Dash.expand("seg-\$Number\$.m4s", "v0", 0, 3))
        assertEquals("800000/x.m4s", Dash.expand("\$Bandwidth\$/x.m4s", "v", 800000, 1))
    }

    @Test fun buildsSegmentListFromTimeline() {
        val rep = Dash.plan(segmented, "https://cdn.test/a/b.mpd").video
        assertEquals("https://cdn.test/a/init-v0.m4s", rep.initUrl)
        assertEquals(3, rep.segmentUrls.size)   // <S d r="2"/> = 3 segments
        assertEquals("https://cdn.test/a/seg-v0-0001.m4s", rep.segmentUrls.first())
        assertEquals("https://cdn.test/a/seg-v0-0003.m4s", rep.segmentUrls.last())
    }

    @Test fun pairsSeparateVideoAndAudioForMuxing() {
        // Since 1.3 a split stream is fine: both are fetched and muxed into one file.
        val plan = Dash.plan(splitAudioVideo, "https://cdn.test/m.mpd")
        assertTrue(plan.separate)
        assertEquals("https://cdn.test/v.mp4", plan.video.baseUrl)
        assertEquals("https://cdn.test/a.m4a", plan.audio!!.baseUrl)
    }

    @Test fun refusesLiveAndDrm() {
        val live = progressive.replace("type=\"static\"", "type=\"dynamic\"")
        assertTrue(runCatching { Dash.plan(live, "https://x/m.mpd") }.exceptionOrNull() is Dash.Unsupported)
        val drm = progressive.replace("<Period>", "<Period><ContentProtection schemeIdUri=\"urn:uuid:EDEF\"/>")
        assertTrue(runCatching { Dash.plan(drm, "https://x/m.mpd") }.exceptionOrNull() is Dash.Unsupported)
    }

    @Test fun parsesNothingFromGarbage() {
        assertNull(Dash.parse("not xml at all", "https://x/m.mpd").representations.firstOrNull())
    }
}

class UrlsTest {
    @Test fun splitsCredentialsOutOfUrls() {
        assertEquals("user:secret", Urls.userInfo("https://user:secret@files.test/a.zip"))
        assertEquals("https://files.test/a.zip", Urls.strip("https://user:secret@files.test/a.zip"))
        assertEquals("https://files.test/a.zip", Urls.strip("https://files.test/a.zip"))
        assertNull(Urls.userInfo("https://files.test/a.zip"))
    }

    @Test fun resolvesRelativeLinks() {
        assertEquals("https://a.test/icons/x.png", Urls.absolute("https://a.test/page/index.html", "/icons/x.png"))
        assertEquals("https://a.test/page/x.png", Urls.absolute("https://a.test/page/index.html", "x.png"))
        assertEquals("https://cdn.test/x.png", Urls.absolute("https://a.test/p", "https://cdn.test/x.png"))
        assertNull(Urls.absolute("https://a.test/p", "javascript:void(0)"))
    }

    @Test fun readsHosts() {
        assertEquals("files.test", Urls.host("https://www.files.test/a"))
        assertEquals("", Urls.host("nonsense"))
    }
}

class DataUrlsTest {
    @Test fun decodesBase64DataUrls() {
        val d = DataUrls.decode("data:image/png;base64,aGVsbG8=")!!
        assertEquals("image/png", d.mime)
        assertEquals("hello", String(d.bytes))
    }

    @Test fun decodesPlainDataUrls() {
        val d = DataUrls.decode("data:text/plain,hello%20world")!!
        assertEquals("hello world", String(d.bytes))
    }

    @Test fun rejectsNonDataUrls() {
        assertNull(DataUrls.decode("https://x.test/a.png"))
        assertNull(DataUrls.decode("data:image/png;base64,"))
    }

    @Test fun namesFileFromMime() {
        assertEquals("shot.png", DataUrls.fileName("image/png", "shot"))
    }
}
