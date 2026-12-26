package app.nova.downloader.download

import java.net.URLDecoder
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object Fmt {
    fun bytes(b: Long): String {
        if (b < 0) return "—"
        if (b < 1024) return "$b B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        val exp = (ln(b.toDouble()) / ln(1024.0)).toInt().coerceIn(1, units.size)
        val v = b / 1024.0.pow(exp)
        return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, units[exp - 1])
    }

    fun speed(bps: Long): String = bytes(bps) + "/s"

    fun eta(remaining: Long, bps: Long): String {
        if (remaining <= 0 || bps <= 0) return ""
        val s = remaining / bps
        return when {
            s >= 3600 -> String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
            else -> String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        }
    }

    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }
}

/** Pure-Kotlin file name and MIME helpers (no android.* so the engine runs in plain JVM tests). */
object Names {
    private val illegal = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    private val extToMime = mapOf(
        "mp4" to "video/mp4", "m4v" to "video/x-m4v", "webm" to "video/webm", "mkv" to "video/x-matroska",
        "mov" to "video/quicktime", "3gp" to "video/3gpp", "avi" to "video/x-msvideo", "flv" to "video/x-flv",
        "ts" to "video/mp2t", "m3u8" to "application/vnd.apple.mpegurl",
        "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg", "oga" to "audio/ogg",
        "opus" to "audio/opus", "wav" to "audio/wav", "flac" to "audio/flac", "weba" to "audio/webm",
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif",
        "avif" to "image/avif", "bmp" to "image/bmp", "svg" to "image/svg+xml",
        "pdf" to "application/pdf", "zip" to "application/zip", "apk" to "application/vnd.android.package-archive",
        "txt" to "text/plain", "html" to "text/html",
    )
    private val mimeToExt: Map<String, String> = buildMap {
        extToMime.forEach { (e, m) -> if (m !in this) put(m, e) }
        put("audio/mp3", "mp3"); put("audio/x-m4a", "m4a"); put("video/mpeg", "mpg"); put("audio/x-wav", "wav")
        put("application/x-mpegurl", "m3u8"); put("audio/mpegurl", "m3u8"); put("image/jpg", "jpg")
    }

    fun sanitize(name: String): String {
        val n = name.replace(illegal, "_").trim().trim('.')
        return (if (n.isBlank()) "file" else n).take(120)
    }

    /** RFC 6266 filename* first, then filename=, then the last URL path segment. */
    fun fromContentDisposition(cd: String?): String? {
        if (cd.isNullOrBlank()) return null
        Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
            val cs = it.groupValues[1].ifBlank { "UTF-8" }
            return runCatching { URLDecoder.decode(it.groupValues[2].trim().trim('"'), cs) }.getOrNull()
        }
        Regex("filename\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1] }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1].trim() }
        return null
    }

    fun fromUrl(url: String): String? {
        val path = url.substringBefore('#').substringBefore('?').substringAfter("://", "").substringAfter('/', "")
        val last = path.trimEnd('/').substringAfterLast('/')
        if (last.isBlank()) return null
        return runCatching { URLDecoder.decode(last.replace("+", "%2B"), "UTF-8") }.getOrDefault(last)
    }

    fun guess(url: String, contentDisposition: String?, mime: String?): String {
        val raw = fromContentDisposition(contentDisposition) ?: fromUrl(url)
            ?: url.substringAfter("://").substringBefore('/').ifBlank { "file" }
        return ensureExt(sanitize(raw), mime)
    }

    fun extOf(mime: String?): String? = mime?.substringBefore(';')?.trim()?.lowercase()?.let { mimeToExt[it] }

    fun ensureExt(name: String, mime: String?): String {
        val m = mime?.substringBefore(';')?.trim()?.lowercase()
        if (m.isNullOrEmpty() || m == "application/octet-stream") return name
        val ext = mimeToExt[m] ?: return name
        val cur = name.substringAfterLast('.', "").lowercase()
        if (cur == ext || (cur == "jpeg" && ext == "jpg")) return name
        val known = cur.isNotEmpty() && cur in extToMime && cur != "bin" && cur != "php" && cur != "html"
        return if (known) name else (if (cur.isEmpty() || cur.length > 5 || cur == "bin" || cur == "php") name.removeSuffix(".$cur") else name) + "." + ext
    }

    fun mimeOf(name: String): String = extToMime[name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

    /** "clip.mp4" taken → "clip (2).mp4". */
    fun unique(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 2
        while (taken("$base ($i)$ext")) i++
        return "$base ($i)$ext"
    }
}
