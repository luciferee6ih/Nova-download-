package app.nova.downloader.download

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesTest {
    @Test fun contentDisposition() {
        assertEquals("report final.pdf", Names.fromContentDisposition("attachment; filename=\"report final.pdf\""))
        assertEquals("ویدیو.mp4", Names.fromContentDisposition("attachment; filename*=UTF-8''%D9%88%DB%8C%D8%AF%DB%8C%D9%88.mp4"))
        assertEquals("a.zip", Names.fromContentDisposition("inline; filename=a.zip; size=3"))
    }

    @Test fun guessAndExtensions() {
        assertEquals("clip.mp4", Names.guess("https://x.com/media/clip.mp4?token=1", null, "video/mp4"))
        assertEquals("watch.mp4", Names.guess("https://x.com/watch", null, "video/mp4"))
        assertEquals("song.mp3", Names.ensureExt("song.mp3", "audio/mpeg"))
        assertEquals("pic.jpeg", Names.ensureExt("pic.jpeg", "image/jpeg"))
        assertEquals("a_b_c.txt", Names.sanitize("a/b:c.txt"))
    }

    @Test fun uniqueNames() {
        val taken = setOf("a.mp4", "a (2).mp4")
        assertEquals("a (3).mp4", Names.unique("a.mp4") { it in taken })
        assertEquals("b.mp4", Names.unique("b.mp4") { it in taken })
    }
}
