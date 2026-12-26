package app.nova.downloader.download

import java.net.URI
import java.util.Base64

/** URL helpers shared by the engine and the browser. Pure Kotlin so they are unit tested on the JVM. */
object Urls {
    /** "https://user:pass@host/f" → "user:pass" (credentials OkHttp will not send by itself). */
    fun userInfo(url: String): String? = runCatching { URI(url).userInfo }.getOrNull()?.takeIf { it.contains(':') }

    /** The same URL without credentials, so they are only ever sent in the Authorization header. */
    fun strip(url: String): String {
        val info = runCatching { URI(url) }.getOrNull() ?: return url
        if (info.userInfo.isNullOrEmpty()) return url
        return runCatching {
            URI(info.scheme, null, info.host, info.port, info.path, info.query, info.fragment).toString()
        }.getOrDefault(url)
    }

    fun host(url: String): String = runCatching { URI(url.trim()).host }.getOrNull()?.lowercase()?.removePrefix("www.").orEmpty()

    fun isHttp(url: String): Boolean = url.startsWith("http://", true) || url.startsWith("https://", true)

    /** Resolves a possibly relative link against a page URL. */
    fun absolute(base: String, link: String): String? {
        val l = link.trim()
        if (l.isBlank() || l.startsWith("javascript:", true)) return null
        if (isHttp(l)) return l
        return runCatching { URI(base).resolve(l).toString() }.getOrNull()?.takeIf { isHttp(it) }
    }
}

/** data: URLs — the browser hands these over for images the page built in memory. */
object DataUrls {
    data class Decoded(val mime: String, val bytes: ByteArray) {
        override fun equals(other: Any?) = other is Decoded && mime == other.mime && bytes.contentEquals(other.bytes)
        override fun hashCode() = 31 * mime.hashCode() + bytes.contentHashCode()
    }

    fun isDataUrl(url: String) = url.startsWith("data:", true)

    /** Returns null for anything that is not a well-formed data: URL. */
    fun decode(url: String): Decoded? {
        if (!isDataUrl(url)) return null
        val head = url.substring(5).substringBefore(',', "")
        val payload = url.substringAfter(',', "")
        if (payload.isEmpty()) return null
        val mime = head.substringBefore(';').ifBlank { "text/plain" }
        val base64 = head.contains("base64", true)
        return runCatching {
            val bytes = if (base64) Base64.getMimeDecoder().decode(payload)
            else java.net.URLDecoder.decode(payload, "UTF-8").toByteArray()
            Decoded(mime, bytes)
        }.getOrNull()
    }

    fun fileName(mime: String, fallback: String = "file"): String =
        Names.ensureExt(fallback, mime)
}
