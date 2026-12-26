package app.nova.downloader.browser

import app.nova.downloader.download.MediaKind
import app.nova.downloader.net.DohProvider
import app.nova.downloader.net.ProxyMode
import app.nova.downloader.net.ProxySettings
import app.nova.downloader.net.Routing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractorsTest {

    @Test fun recognisesEveryPlatformItClaims() {
        fun p(u: String) = LinkResolver.platform(u)
        assertEquals(LinkResolver.Platform.VIMEO, p("https://vimeo.com/76979871"))
        assertEquals(LinkResolver.Platform.SOUNDCLOUD, p("https://soundcloud.com/artist/track"))
        assertEquals(LinkResolver.Platform.FACEBOOK, p("https://www.facebook.com/watch/?v=123"))
        assertEquals(LinkResolver.Platform.FACEBOOK, p("https://fb.watch/abcdef/"))
        assertEquals(LinkResolver.Platform.PINTEREST, p("https://www.pinterest.com/pin/12345/"))
        assertEquals(LinkResolver.Platform.IMGUR, p("https://imgur.com/a/xyz"))
        assertEquals(LinkResolver.Platform.TIKTOK, p("https://vm.tiktok.com/ZS123/"))
        assertEquals(LinkResolver.Platform.OTHER, p("https://example.test/post/1"))
    }

    @Test fun parsesVimeoConfig() {
        val body = """
        {"video":{"title":"Nova demo"},"request":{"files":{"progressive":[
          {"url":"https://vod.test/720.mp4","quality":"720p"},
          {"url":"https://vod.test/1080.mp4","quality":"1080p"}]}}}
        """.trimIndent()
        val post = LinkResolver.parseVimeo(body)!!
        assertEquals("Nova demo", post.title)
        assertEquals("https://vod.test/1080.mp4", post.items.first().url)   // best first
        assertEquals(MediaKind.VIDEO, post.items.first().kind)
        assertEquals(2, post.items.size)
    }

    @Test fun fallsBackToVimeoHlsWhenNoProgressive() {
        val body = """{"video":{"title":"x"},"request":{"files":{"hls":{"cdns":{"a":{"url":"https://vod.test/master.m3u8"}}}}}}"""
        val post = LinkResolver.parseVimeo(body)!!
        assertTrue(post.items.single().url.endsWith(".m3u8"))
    }

    @Test fun parsesFacebookSources() {
        val html = """<title>Clip on Facebook</title><script>{"browser_native_hd_url":"https:\/\/vid.test\/hd.mp4","browser_native_sd_url":"https:\/\/vid.test\/sd.mp4"}</script>"""
        val post = LinkResolver.parseFacebook(html)!!
        assertEquals("https://vid.test/hd.mp4", post.items.first().url)
        assertEquals("HD", post.items.first().quality)
    }

    @Test fun parsesPinterestVideoAndImage() {
        val video = """{"title":"pin","url":"https://v1.pinimg.com/videos/mc/720p/aa/clip.mp4"}"""
        assertEquals(MediaKind.VIDEO, LinkResolver.parsePinterest(video)!!.items.first().kind)
        val image = """{"title":"pin","images":{"orig":{"width":1000,"url":"https://i.pinimg.com/originals/a/b.jpg"}}}"""
        assertEquals(MediaKind.IMAGE, LinkResolver.parsePinterest(image)!!.items.first().kind)
    }

    @Test fun parsesImgurMedia() {
        val html = """{"title":"album","media":[{"url":"https://i.imgur.com/a1.jpg"},{"url":"https://i.imgur.com/b2.mp4"}]}"""
        val post = LinkResolver.parseImgur(html)!!
        assertEquals(2, post.items.size)
        assertEquals(MediaKind.VIDEO, post.items.last().kind)
    }

    @Test fun parsesSoundCloudTrack() {
        val html = """{"title":"My track","media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:1/abc/stream/progressive"}]}}"""
        val post = LinkResolver.parseSoundCloud(html)!!
        assertEquals(MediaKind.AUDIO, post.items.single().kind)
    }

    @Test fun returnsNullForPagesWithNothingInThem() {
        assertNull(LinkResolver.parseVimeo("{}"))
        assertNull(LinkResolver.parseFacebook("<html><body>nothing</body></html>"))
        assertNull(LinkResolver.parsePinterest("{}"))
        assertNull(LinkResolver.parseImgur("{}"))
    }
}

class SiteIconsTest {
    private val page = """
      <html><head>
        <link rel="apple-touch-icon" sizes="180x180" href="/icons/touch.png">
        <link rel="icon" sizes="32x32" href="/favicon-32.png">
        <link rel="manifest" href="/site.webmanifest">
        <meta property="og:image" content="https://cdn.test/og.jpg">
      </head></html>
    """.trimIndent()

    @Test fun ranksAppleTouchIconFirst() {
        val list = SiteIcons.candidates(page, "https://shop.test/page/")
        assertEquals("https://shop.test/icons/touch.png", list.first().url)
        assertTrue(list.any { it.url == "https://shop.test/favicon-32.png" })
        assertTrue(list.any { it.url == "https://cdn.test/og.jpg" })
    }

    @Test fun findsTheManifestAndItsBiggestIcon() {
        assertEquals("https://shop.test/site.webmanifest", SiteIcons.manifestUrl(page, "https://shop.test/page/"))
        val manifest = """{"icons":[{"src":"/i/192.png","sizes":"192x192"},{"src":"/i/512.png","sizes":"512x512"}]}"""
        val icons = SiteIcons.manifestIcons(manifest, "https://shop.test/site.webmanifest")
        assertEquals("https://shop.test/i/512.png", icons.first().url)
    }

    @Test fun fallsBackToFaviconAndLetter() {
        assertEquals("https://shop.test/favicon.ico", SiteIcons.fallbackIcon("https://www.shop.test/a/b"))
        assertEquals("W", SiteIcons.letterFor("wikipedia", "https://wikipedia.org"))
        assertEquals("S", SiteIcons.letterFor("", "https://shop.test"))
    }
}

class RoutingTest {
    @Test fun buildsChromiumProxyRules() {
        assertNull(Routing.proxyRule(ProxySettings()))
        assertEquals("socks5://10.0.0.2:1080", Routing.proxyRule(ProxySettings(ProxyMode.SOCKS5, "10.0.0.2", 1080)))
        assertEquals("http://p.test:8080", Routing.proxyRule(ProxySettings(ProxyMode.HTTP, "p.test", 8080)))
        assertNull(Routing.proxyRule(ProxySettings(ProxyMode.HTTP, "p.test", 0)))      // invalid port
        assertNull(Routing.proxyRule(ProxySettings(ProxyMode.HTTP, "", 8080)))         // no host
    }

    @Test fun buildsJavaProxies() {
        val p = Routing.javaProxy(ProxySettings(ProxyMode.SOCKS5, "127.0.0.1", 9050))!!
        assertEquals(java.net.Proxy.Type.SOCKS, p.type())
        assertNull(Routing.javaProxy(ProxySettings()))
    }

    @Test fun describesTheCurrentRoute() {
        assertEquals("direct", Routing.describe(ProxySettings()))
        assertEquals("socks5 h:1", Routing.describe(ProxySettings(ProxyMode.SOCKS5, "h", 1)))
    }

    @Test fun knowsWhenAuthIsNeeded() {
        assertTrue(ProxySettings(ProxyMode.HTTP, "h", 1, "u", "p").needsAuth)
        assertTrue(!ProxySettings(ProxyMode.HTTP, "h", 1).needsAuth)
    }

    @Test fun dohProvidersHaveUrlsExceptSystem() {
        assertNull(DohProvider.SYSTEM.url)
        DohProvider.entries.filter { it != DohProvider.SYSTEM }.forEach {
            assertTrue(it.name, it.url!!.startsWith("https://"))
        }
    }
}
