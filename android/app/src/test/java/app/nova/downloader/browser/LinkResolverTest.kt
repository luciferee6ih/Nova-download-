package app.nova.downloader.browser

import app.nova.downloader.download.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkResolverTest {
    @Test fun platformDetection() {
        assertEquals(LinkResolver.Platform.YOUTUBE, LinkResolver.platform("https://www.youtube.com/watch?v=abc"))
        assertEquals(LinkResolver.Platform.YOUTUBE, LinkResolver.platform("https://youtu.be/abc"))
        assertEquals(LinkResolver.Platform.TWITTER, LinkResolver.platform("https://x.com/user/status/123"))
        assertEquals(LinkResolver.Platform.INSTAGRAM, LinkResolver.platform("https://www.instagram.com/reel/Cxyz123/"))
        assertEquals(LinkResolver.Platform.TIKTOK, LinkResolver.platform("https://www.tiktok.com/@a/video/123"))
        assertEquals(LinkResolver.Platform.REDDIT, LinkResolver.platform("https://www.reddit.com/r/pics/comments/abc/x/"))
        assertEquals(LinkResolver.Platform.OTHER, LinkResolver.platform("https://example.com/post/1"))
    }

    @Test fun pageVsDirectFile() {
        assertTrue(LinkResolver.isPage("https://www.instagram.com/p/abc/"))
        assertTrue(LinkResolver.isPage("https://www.youtube.com/watch?v=abc"))
        assertFalse(LinkResolver.isPage("https://cdn.example.com/video.mp4"))
        assertFalse(LinkResolver.isPage("not a url"))
        assertFalse(LinkResolver.isPage("ftp://example.com/x"))
    }

    @Test fun youtubeOnlyBlockedWhenNoBridge() {
        // Unit tests run in the play flavor here: no NewPipeExtractor, so YouTube links are refused.
        if (!YouTubeBridge.available) {
            assertTrue(LinkResolver.isBlockedYouTube("https://youtu.be/abc"))
            assertFalse(LinkResolver.isBlockedYouTube("https://x.com/a/status/1"))
        }
    }

    @Test fun twitterVideoAndPhoto() {
        val body = """{"code":200,"message":"OK","tweet":{"text":"Look at this clip","author":{"name":"A"},"media":{"videos":[{"url":"https://video.twimg.com/ext_tw_video/1/pu/vid/720x1280/abc.mp4?tag=12","thumbnail_url":"https://pbs.twimg.com/t.jpg"}],"photos":[{"url":"https://pbs.twimg.com/media/x.jpg?name=small"}]}}}"""
        val p = LinkResolver.parseTwitter(body)
        assertNotNull(p)
        assertEquals("Look at this clip", p!!.title)
        assertEquals(2, p.items.size)
        assertEquals(MediaKind.VIDEO, p.items[0].kind)
        assertTrue(p.items[0].url.startsWith("https://video.twimg.com/"))
        assertEquals(MediaKind.IMAGE, p.items[1].kind)
        assertEquals("https://pbs.twimg.com/media/x.jpg?name=orig", p.items[1].url)
    }

    @Test fun twitterWithoutMediaIsNull() {
        assertNull(LinkResolver.parseTwitter("""{"tweet":{"text":"just text"}}"""))
        assertNull(LinkResolver.parseTwitter("garbage"))
    }

    @Test fun tiktokVideoAndPhotoPost() {
        val video = """{"code":0,"data":{"title":"Dance","play":"https://www.tikwm.com/video/media/play/1.mp4","hdplay":"https://www.tikwm.com/video/media/hdplay/1.mp4"}}"""
        val p = LinkResolver.parseTikTok(video)!!
        assertEquals(1, p.items.size)
        assertEquals("https://www.tikwm.com/video/media/hdplay/1.mp4", p.items[0].url)
        assertEquals(MediaKind.VIDEO, p.items[0].kind)
        val photos = """{"code":0,"data":{"title":"Slides","images":["https://p16.tiktok.com/a.jpg","https://p16.tiktok.com/b.jpg"]}}"""
        val g = LinkResolver.parseTikTok(photos)!!
        assertEquals(2, g.items.size)
        assertTrue(g.items.all { it.kind == MediaKind.IMAGE })
    }

    @Test fun instagramEmbedVideoAndImage() {
        val html = """<html><script>window.__additionalDataLoaded('extra',{"shortcode_media":{"display_url":"https:\/\/scontent.cdninstagram.com\/v\/t51\/a.jpg?_nc=a\u0026b=c","video_url":"https:\/\/scontent.cdninstagram.com\/v\/t50\/v.mp4?x=1","title":"Reel"}});</script></html>"""
        val p = LinkResolver.parseInstagram(html)!!
        assertEquals("Reel", p.title)
        assertEquals(2, p.items.size)
        assertEquals(MediaKind.VIDEO, p.items[0].kind)
        assertEquals("https://scontent.cdninstagram.com/v/t50/v.mp4?x=1", p.items[0].url)
        assertEquals(MediaKind.IMAGE, p.items[1].kind)
        assertEquals("https://scontent.cdninstagram.com/v/t51/a.jpg?_nc=a&b=c", p.items[1].url)
        assertNull(LinkResolver.parseInstagram("<html>login required</html>"))
    }

    @Test fun instagramCarouselDedupes() {
        val html = """{"display_url":"https:\/\/s.cdn.com\/1.jpg","image_versions2":{"candidates":[{"url":"https:\/\/s.cdn.com\/1.jpg","width":640}]}}"""
        val p = LinkResolver.parseInstagram(html)!!
        assertEquals(1, p.items.size)
    }

    @Test fun redditGalleryAndVideo() {
        val body = """[{"data":{"children":[{"data":{"title":"Sunset","url_overridden_by_dest":"https://i.redd.it/abc.jpg","media":{"reddit_video":{"fallback_url":"https://v.redd.it/xyz/DASH_720.mp4?source=fallback"}},"media_metadata":{"m1":{"s":{"u":"https://preview.redd.it/m1.jpg?width=100"}}}}}]}}]"""
        val p = LinkResolver.parseReddit(body)!!
        assertEquals("Sunset", p.title)
        assertEquals(3, p.items.size)
        assertTrue(p.items.any { it.kind == MediaKind.VIDEO && it.url.endsWith("DASH_720.mp4") })
        assertEquals(2, p.items.count { it.kind == MediaKind.IMAGE })
    }

    @Test fun openGraphTags() {
        val html = """<html><head><title>My Page</title>
            <meta property="og:title" content="My Page">
            <meta property="og:video" content="https://cdn.example.com/v.mp4">
            <meta property="og:image" content="https://cdn.example.com/i.jpg"></head>
            <body><video controls><source src="https://cdn.example.com/v2.mp4"></video></body></html>"""
        val p = LinkResolver.parseOpenGraph(html)!!
        assertEquals("My Page", p.title)
        assertEquals(3, p.items.size)
        assertEquals(2, p.items.count { it.kind == MediaKind.VIDEO })
        assertEquals(1, p.items.count { it.kind == MediaKind.IMAGE })
        assertNull(LinkResolver.parseOpenGraph("<html><head><title>Nothing</title></head></html>"))
    }

    @Test fun escapingIsHandled() {
        val html = """<meta property="og:image" content="https://cdn.example.com/a.jpg?x=1&amp;y=2">"""
        assertEquals("https://cdn.example.com/a.jpg?x=1&y=2", LinkResolver.parseOpenGraph(html)!!.items.single().url)
    }
}
