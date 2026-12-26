package app.nova.downloader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    @Test fun roundTrip() {
        val b = BackupFile(
            settings = AppSettings(region = "DE", connections = 8, adBlock = false, language = AppLanguage.FA, shortcuts = listOf(Shortcut("A", "https://a.com"))),
            bookmarks = listOf(BackupBookmark("https://x.com", "X", 5)),
            history = listOf(BackupHistory("https://y.com", "Y", 6)),
            downloads = listOf(BackupDownload("https://z.com/f.mp4", "f.mp4", done = false)),
        )
        val back = BackupCodec.decode(BackupCodec.encode(b))
        assertEquals(b, back)
    }

    @Test fun rejectsForeignFiles() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("{\"hello\":1}") }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("""{"app":"other","settings":{}}""") }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("""{"app":"nova","version":9,"settings":{}}""") }
    }
}
