package app.nova.downloader.download

/** Splitting a file into byte ranges for parallel connections, and reading progress back from them. */
object Ranges {
    const val MIN_CHUNK = 512L * 1024

    /**
     * Splits [total] bytes into at most [connections] contiguous inclusive ranges, each at least [minChunk]
     * long (except a file smaller than one chunk, which gets a single range). Ranges cover 0..total-1 exactly.
     */
    fun split(total: Long, connections: Int, minChunk: Long = MIN_CHUNK): List<Seg> {
        require(total > 0) { "total must be positive" }
        val maxByChunk = (total / minChunk.coerceAtLeast(1)).coerceAtLeast(1)
        val n = connections.coerceAtLeast(1).toLong().coerceAtMost(maxByChunk).toInt()
        val base = total / n
        val rem = total % n
        val out = ArrayList<Seg>(n)
        var start = 0L
        for (i in 0 until n) {
            val len = base + if (i < rem) 1 else 0
            out += Seg(start, start + len - 1)
            start += len
        }
        return out
    }

    fun downloaded(segs: List<Seg>): Long = segs.sumOf { it.done.coerceAtMost(it.length) }

    fun complete(segs: List<Seg>): Boolean = segs.isNotEmpty() && segs.all { it.complete }

    /** Value of a Range header that fetches what [seg] still misses. */
    fun header(seg: Seg): String = "bytes=${seg.next}-${seg.end}"

    /** Parses "bytes 0-0/12345" → 12345; "bytes 0-0/(star)" → -1. */
    fun totalFromContentRange(v: String?): Long {
        if (v.isNullOrBlank()) return -1
        val t = v.substringAfterLast('/').trim()
        return t.toLongOrNull() ?: -1
    }

    /** Parses the start of "bytes 100-199/1000" → 100. */
    fun startFromContentRange(v: String?): Long =
        v?.substringAfter("bytes", "")?.trim()?.substringBefore('-')?.trim()?.toLongOrNull() ?: -1
}
