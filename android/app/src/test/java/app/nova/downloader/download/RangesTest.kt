package app.nova.downloader.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RangesTest {
    @Test fun splitCoversEveryByteExactlyOnce() {
        for (total in listOf(1L, 7L, 1_000_003L, 10L * 1024 * 1024 + 13)) for (n in 1..16) {
            val segs = Ranges.split(total, n, minChunk = 1)
            assertEquals(0L, segs.first().start)
            assertEquals(total - 1, segs.last().end)
            segs.zipWithNext().forEach { (a, b) -> assertEquals(a.end + 1, b.start) }
            assertEquals(total, segs.sumOf { it.length })
            assertTrue(segs.size <= n)
        }
    }

    @Test fun respectsMinimumChunk() {
        assertEquals(1, Ranges.split(100 * 1024, 8, minChunk = 512 * 1024).size)
        assertEquals(4, Ranges.split(4L * 1024 * 1024, 8, minChunk = 1024 * 1024).size)
        assertEquals(8, Ranges.split(100L * 1024 * 1024, 8).size)
    }

    @Test fun segmentsDifferByAtMostOneByte() {
        val s = Ranges.split(1_000_003, 7, 1)
        assertTrue(s.maxOf { it.length } - s.minOf { it.length } <= 1)
    }

    @Test fun progressAndHeaders() {
        val segs = listOf(Seg(0, 99, 100), Seg(100, 199, 40))
        assertEquals(140, Ranges.downloaded(segs))
        assertFalse(Ranges.complete(segs))
        assertEquals("bytes=140-199", Ranges.header(segs[1]))
        assertTrue(Ranges.complete(listOf(Seg(0, 9, 10))))
    }

    @Test fun contentRangeParsing() {
        assertEquals(12345, Ranges.totalFromContentRange("bytes 0-0/12345"))
        assertEquals(-1, Ranges.totalFromContentRange("bytes 0-0/*"))
        assertEquals(100, Ranges.startFromContentRange("bytes 100-199/1000"))
        assertEquals(-1, Ranges.totalFromContentRange(null))
    }
}
