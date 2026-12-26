package app.nova.downloader.download

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A token bucket shared by every connection, so the speed limit is global. [limit] is read on each call,
 * so changing the setting takes effect at once; 0 or less means unlimited.
 */
class RateLimiter(private val limit: () -> Long, private val nanoTime: () -> Long = System::nanoTime) {
    private val lock = Mutex()
    private var tokens = 0.0
    private var last = 0L

    suspend fun acquire(bytes: Int) {
        val bps = limit()
        if (bps <= 0) return
        var wait: Long
        lock.withLock {
            val now = nanoTime()
            if (last == 0L) { last = now; tokens = bps / 4.0 }
            tokens = (tokens + (now - last) / 1e9 * bps).coerceAtMost(bps.toDouble() / 4.0)
            last = now
            tokens -= bytes
            wait = if (tokens < 0) ((-tokens) / bps * 1000).toLong() else 0
        }
        if (wait > 0) delay(wait)
    }
}
