package app.nova.downloader.browser

import android.content.Context
import app.nova.downloader.download.Urls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale

/**
 * Finds the best icon for a speed-dial shortcut: apple-touch-icon, the web app manifest's icons,
 * `<link rel=icon>` (largest `sizes`), then `/favicon.ico`. The parsing half is pure and unit tested;
 * [fetch] downloads the winner into the app's private `icons/` folder and returns its path.
 */
object SiteIcons {

    data class Candidate(val url: String, val size: Int, val rank: Int) {
        /** Bigger is better; apple-touch-icon beats a manifest icon beats a favicon. */
        val score: Int get() = size * 10 + rank
    }

    private val sizeRe = Regex("(\\d+)\\s*[xX]\\s*(\\d+)")

    private fun sizeOf(spec: String?): Int {
        spec ?: return 0
        if (spec.equals("any", true)) return 512
        return sizeRe.findAll(spec).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0
    }

    private fun attr(tag: String, name: String): String? =
        Regex("$name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    /** Icon candidates from a page's HTML, best first. [pageUrl] resolves relative hrefs. */
    fun candidates(html: String, pageUrl: String): List<Candidate> {
        val out = ArrayList<Candidate>()
        Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase(Locale.US) ?: return@forEach
            val href = attr(tag, "href") ?: return@forEach
            val abs = Urls.absolute(pageUrl, href) ?: return@forEach
            val size = sizeOf(attr(tag, "sizes"))
            when {
                rel.contains("apple-touch-icon") -> out += Candidate(abs, if (size > 0) size else 180, 3)
                rel.contains("icon") && !rel.contains("mask") -> out += Candidate(abs, if (size > 0) size else 32, 1)
            }
        }
        // og:image is a decent last resort for sites with no declared icon.
        Regex("<meta[^>]+property=[\"']og:image[\"'][^>]*>", RegexOption.IGNORE_CASE).find(html)?.value
            ?.let { attr(it, "content") }?.let { Urls.absolute(pageUrl, it) }
            ?.let { out += Candidate(it, 64, 0) }
        return out.sortedByDescending { it.score }
    }

    /** Icon URLs declared by a web app manifest (manifest.json), best first. */
    fun manifestIcons(json: String, manifestUrl: String): List<Candidate> {
        val out = ArrayList<Candidate>()
        Regex("\\{[^{}]*\"src\"\\s*:\\s*\"([^\"]+)\"[^{}]*}").findAll(json).forEach { m ->
            val block = m.value
            val src = m.groupValues[1]
            val abs = Urls.absolute(manifestUrl, src.replace("\\/", "/")) ?: return@forEach
            val size = sizeOf(Regex("\"sizes\"\\s*:\\s*\"([^\"]+)\"").find(block)?.groupValues?.get(1))
            out += Candidate(abs, if (size > 0) size else 128, 2)
        }
        return out.sortedByDescending { it.score }
    }

    fun manifestUrl(html: String, pageUrl: String): String? {
        val tag = Regex("<link\\b[^>]*rel=[\"']manifest[\"'][^>]*>", RegexOption.IGNORE_CASE).find(html)?.value ?: return null
        return attr(tag, "href")?.let { Urls.absolute(pageUrl, it) }
    }

    fun fallbackIcon(pageUrl: String): String? {
        val host = Urls.host(pageUrl).ifBlank { return null }
        return "https://$host/favicon.ico"
    }

    /** First letter for the avatar fallback the UI draws when no icon can be fetched. */
    fun letterFor(name: String, url: String): String {
        val base = name.trim().ifBlank { Urls.host(url) }
        return base.firstOrNull()?.uppercase() ?: "?"
    }

    fun iconFile(ctx: Context, url: String): File =
        File(File(ctx.filesDir, "icons").apply { mkdirs() }, Urls.host(url).ifBlank { "site" }.replace('.', '_') + ".img")

    /**
     * Downloads the best icon for [pageUrl] and returns the saved file path, or null when nothing
     * usable was found. Blocking network work runs on IO.
     */
    suspend fun fetch(ctx: Context, http: OkHttpClient, pageUrl: String): String? = withContext(Dispatchers.IO) {
        val page = runCatching {
            http.newCall(Request.Builder().url(pageUrl).header("User-Agent", UA).build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            }
        }.getOrNull()
        val list = ArrayList<Candidate>()
        if (page != null) {
            list += candidates(page, pageUrl)
            manifestUrl(page, pageUrl)?.let { mu ->
                runCatching {
                    http.newCall(Request.Builder().url(mu).header("User-Agent", UA).build()).execute().use { r ->
                        if (r.isSuccessful) r.body?.string() else null
                    }
                }.getOrNull()?.let { list += manifestIcons(it, mu) }
            }
        }
        fallbackIcon(pageUrl)?.let { list += Candidate(it, 16, 0) }

        for (c in list.sortedByDescending { it.score }.take(4)) {
            val bytes = runCatching {
                http.newCall(Request.Builder().url(c.url).header("User-Agent", UA).build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body?.bytes()?.takeIf { it.size in 1..(1024 * 1024) }
                }
            }.getOrNull() ?: continue
            val f = iconFile(ctx, pageUrl)
            runCatching { f.writeBytes(bytes) }.onSuccess { return@withContext f.absolutePath }
        }
        null
    }

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}
