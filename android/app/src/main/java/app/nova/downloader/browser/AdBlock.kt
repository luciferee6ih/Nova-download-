package app.nova.downloader.browser

import java.io.InputStream

/**
 * Host-list ad/tracker blocker. A request is blocked when its host or any parent domain is listed
 * (ads.example.com is blocked by example-ads list entry "example.com" only if listed, never by suffix text).
 * Accepts hosts-file lines ("0.0.0.0 ads.x.com"), plain domains, and "||domain^" rules; comments ignored.
 */
class AdBlocker(hosts: Collection<String>, private val allow: Set<String> = emptySet()) {
    private val set: HashSet<String> = HashSet(hosts.map { it.lowercase().trim('.') })

    val size get() = set.size

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        var h = host.lowercase().trim('.').substringBefore(':')
        if (h in allow) return false
        while (true) {
            if (h in set) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
            if (!h.contains('.')) return h in set // a bare TLD is never in a real list
        }
    }

    fun isBlockedUrl(url: String): Boolean = isBlocked(hostOf(url))

    companion object {
        fun hostOf(url: String): String? {
            val afterScheme = url.substringAfter("://", "")
            if (afterScheme.isEmpty()) return null
            return afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').ifBlank { null }
        }

        fun parse(lines: Sequence<String>): List<String> = lines.mapNotNull { raw ->
            val l = raw.substringBefore('#').trim()
            if (l.isEmpty() || l.startsWith("!") || l.startsWith("[")) return@mapNotNull null
            val parts = l.split(Regex("\\s+"))
            val d = when {
                l.startsWith("||") -> l.removePrefix("||").substringBefore('^').substringBefore('/')
                parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::") -> parts[1]
                parts.size == 1 -> parts[0]
                else -> null
            }?.lowercase()
            d?.takeIf { it.contains('.') && it != "localhost" && !it.all { ch -> ch.isDigit() || ch == '.' } && it.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '-' } }
        }.toList()

        fun load(input: InputStream): AdBlocker = AdBlocker(input.bufferedReader().useLines { parse(it) })
    }
}
