package app.nova.downloader.browser

import app.nova.downloader.download.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaClassifierTest {
    @Test fun classifiesByExtensionAndMime() {
        assertEquals(MediaKind.VIDEO, MediaClassifier.classify("https://cdn.site.com/v/clip.mp4?x=1"))
        assertEquals(MediaKind.VIDEO, MediaClassifier.classify("https://cdn.site.com/hls/master.m3u8"))
        assertEquals(MediaKind.AUDIO, MediaClassifier.classify("https://a.com/track.m4a"))
        assertEquals(MediaKind.AUDIO, MediaClassifier.classify("https://a.com/stream", "audio/mpeg"))
        assertEquals(MediaKind.IMAGE, MediaClassifier.classify("https://img.com/p/photo.JPG"))
        assertEquals(MediaKind.VIDEO, MediaClassifier.classify("https://x.com/play", "application/vnd.apple.mpegurl"))
    }

    @Test fun ignoresFragmentsTrackersAndUnsupported() {
        assertNull(MediaClassifier.classify("https://cdn.com/hls/seg-00042.ts"))
        assertNull(MediaClassifier.classify("https://cdn.com/dash/chunk-5.m4s"))
        // DASH is supported since 1.3, so an .mpd is a video now.
        assertEquals(MediaKind.VIDEO, MediaClassifier.classify("https://cdn.com/manifest.mpd"))
        assertNull(MediaClassifier.classify("https://t.com/pixel.gif?u=1"))
        assertNull(MediaClassifier.classify("https://site.com/favicon.png"))
        assertNull(MediaClassifier.classify("https://site.com/logo.svg"))
        assertNull(MediaClassifier.classify("blob:https://site.com/123"))
        assertNull(MediaClassifier.classify("data:image/png;base64,AAAA"))
        assertNull(MediaClassifier.classify("https://www.youtube.com/watch.mp4"))
        assertNull(MediaClassifier.classify("https://r1.googlevideo.com/videoplayback.mp4"))
        assertNull(MediaClassifier.classify("https://site.com/page.html"))
    }

    @Test fun qualityLabels() {
        assertEquals("1080p", MediaClassifier.qualityLabel("https://x.com/clip_1080p.mp4"))
        assertEquals("2160p", MediaClassifier.qualityLabel("https://x.com/aurora-4k.mp4"))
        assertEquals("720p", MediaClassifier.qualityLabel("https://x.com/a.mp4", 720))
        assertNull(MediaClassifier.qualityLabel("https://x.com/a.mp4"))
    }

    @Test fun dedupeIgnoresCacheBusters() {
        assertEquals(
            MediaClassifier.dedupeKey("https://x.com/a.mp4?t=1&id=5"),
            MediaClassifier.dedupeKey("https://X.com/a.mp4?id=5&t=999"),
        )
        assertTrue(MediaClassifier.dedupeKey("https://x.com/a.mp4?id=5") != MediaClassifier.dedupeKey("https://x.com/a.mp4?id=6"))
    }

    @Test fun domReportsFilterSmallImages() {
        assertNull(MediaClassifier.fromDom(DomMedia("https://x.com/icon.png", "img", 32, 32), "https://x.com"))
        val big = MediaClassifier.fromDom(DomMedia("https://x.com/photo.jpg", "img", 2400, 1600), "https://x.com")!!
        assertEquals(MediaKind.IMAGE, big.kind)
        val v = MediaClassifier.fromDom(DomMedia("https://x.com/stream/abc", "video", 1920, 1080, title = "Clip"), "https://x.com")!!
        assertEquals(MediaKind.VIDEO, v.kind)
        assertEquals("1080p", v.quality)
        assertTrue(MediaClassifier.fromDom(DomMedia("https://x.com/m.m3u8", "video"), "p")!!.isHls)
    }

    @Test fun collectorMergesNetworkAndDom() {
        val c = MediaCollector()
        assertTrue(c.add(FoundMedia("https://x.com/a.mp4", MediaKind.VIDEO, fromNetwork = true)))
        c.add(FoundMedia("https://x.com/a.mp4?t=2", MediaKind.VIDEO, size = 1000, title = "A"))
        val s = c.snapshot()
        assertEquals(1, s.size)
        assertEquals(1000, s[0].size)
        assertEquals("A", s[0].title)
    }
}

class AdBlockTest {
    private val list = AdBlocker.parse(sequenceOf(
        "# comment", "0.0.0.0 ads.example.com", "127.0.0.1 tracker.net", "||doubleclick.net^", "plain-ads.org", "! adblock comment", "localhost", "0.0.0.0 0.0.0.0",
    ))

    @Test fun parsesAllFormats() {
        assertEquals(setOf("ads.example.com", "tracker.net", "doubleclick.net", "plain-ads.org"), list.toSet())
    }

    @Test fun matchesHostAndSubdomainsOnly() {
        val b = AdBlocker(list)
        assertTrue(b.isBlocked("ads.example.com"))
        assertTrue(b.isBlocked("x.y.ads.example.com"))
        assertTrue(b.isBlockedUrl("https://stats.g.doubleclick.net/pixel?x=1"))
        assertFalse(b.isBlocked("example.com"))
        assertFalse(b.isBlocked("notdoubleclick.net"))
        assertFalse(b.isBlocked("doubleclick.net.evil.com"))
        assertFalse(b.isBlockedUrl("https://news.site.com/doubleclick.net"))
        assertTrue(b.isBlocked("TRACKER.NET:443"))
    }

    @Test fun allowListWins() {
        val b = AdBlocker(list, allow = setOf("ads.example.com"))
        assertFalse(b.isBlocked("ads.example.com"))
    }

    @Test fun bundledListLoads() {
        val f = java.io.File("src/main/assets/adblock_hosts.txt")
        val b = f.inputStream().use { AdBlocker.load(it) }
        assertTrue(b.size > 200)
        assertTrue(b.isBlocked("pagead2.googlesyndication.com"))
        assertFalse(b.isBlocked("wikipedia.org"))
    }
}

class LinkExtractorTest {
    @Test fun findsLinks() {
        assertEquals("https://cdn.example.com/trailer-4k.mp4", LinkExtractor.first("ببین این: https://cdn.example.com/trailer-4k.mp4، عالیه"))
        assertEquals("https://www.site.com/a", LinkExtractor.first("go www.site.com/a."))
        assertNull(LinkExtractor.first("no links here"))
        assertEquals("cdn.example.com/trailer-4k.mp4", LinkExtractor.pretty("https://www.cdn.example.com/trailer-4k.mp4"))
    }

    @Test fun addressBarInput() {
        val s = app.nova.downloader.data.AppSettings(region = "DE")
        assertEquals("https://example.com", TabsController.toUrl("example.com", s))
        assertEquals("http://a.b/c", TabsController.toUrl("http://a.b/c", s))
        val q = TabsController.toUrl("cats video", s)
        assertTrue(q, q.startsWith("https://www.google.com/search?q=cats+video") && q.contains("gl=de") && q.contains("hl=de"))
    }
}
