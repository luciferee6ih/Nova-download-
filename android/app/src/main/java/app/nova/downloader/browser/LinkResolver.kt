package app.nova.downloader.browser

import app.nova.downloader.BuildConfig
import app.nova.downloader.download.MediaKind
import app.nova.downloader.download.kindFromMime
import app.nova.downloader.security.Obf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** One downloadable file extracted from a post/page link. */
data class ResolvedLink(
    val url: String,
    val kind: MediaKind,
    val mime: String? = null,
    val quality: String? = null,
    val name: String? = null,
)

data class ResolvedPost(val title: String, val items: List<ResolvedLink>)

/** Implemented only in the foss flavor (NewPipeExtractor). The play flavor never ships it. */
interface YouTubeResolver {
    fun resolve(url: String): ResolvedPost?
}

object YouTubeBridge {
    private val impl: YouTubeResolver? by lazy {
        if (!BuildConfig.YOUTUBE) return@lazy null
        runCatching {
            Class.forName("app.nova.downloader.browser.NewPipeResolver").getDeclaredConstructor().newInstance() as YouTubeResolver
        }.getOrNull()
    }

    val available: Boolean get() = impl != null

    fun resolve(url: String): ResolvedPost? = runCatching { impl?.resolve(url) }.getOrNull()
}

/**
 * Turns a post/page link (Instagram, X/Twitter, TikTok, Reddit, YouTube in the foss flavor, or any
 * page with Open Graph video/image tags) into direct media links so the normal download engine can
 * fetch them. Pure parsing helpers are kept separate so they can be unit tested without a network.
 */
object LinkResolver {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()

    // Endpoints the extractors call: XOR-packed so they are not plain strings in the APK.
    private val FX = Obf.secret(38, 27, 2, 17, 66, 20, 28, 47, 47, 31, 31, 79, 87, 86, 71, 119, 39, 27, 2, 4, 67, 0, 80, 111, 35, 64)
    private val TIKWM = Obf.secret(38, 27, 2, 17, 66, 20, 28, 47, 57, 24, 1, 79, 69, 71, 88, 119, 35, 65, 21, 14, 92, 1, 82, 112, 39, 64, 73, 20, 67, 66, 14)
    private val IG = Obf.secret(38, 27, 2, 17, 66, 20, 28, 47, 57, 24, 1, 79, 88, 64, 64, 116, 47, 8, 4, 0, 92, 0, 80, 111, 35, 64)
    private val VIMEO_CFG = Obf.secret(38, 27, 2, 17, 66, 20, 28, 47, 62, 3, 23, 24, 84, 92, 29, 118, 39, 2, 19, 14, 31, 77, 92, 109, 97, 25, 31, 5, 84, 65, 28)

    private const val UA_MOBILE = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    enum class Platform { YOUTUBE, TWITTER, INSTAGRAM, TIKTOK, REDDIT, PINTEREST, FACEBOOK, VIMEO, SOUNDCLOUD, IMGUR, OTHER }

    fun host(url: String): String = runCatching { java.net.URI(url.trim()).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: ""

    fun isYouTube(url: String): Boolean {
        val h = host(url)
        return h == "youtu.be" || h == "youtube.com" || h == "m.youtube.com" || h == "music.youtube.com" || h == "youtube-nocookie.com"
    }

    fun platform(url: String): Platform {
        val h = host(url)
        return when {
            isYouTube(url) -> Platform.YOUTUBE
            h == "x.com" || h == "twitter.com" || h == "mobile.twitter.com" || h == "fxtwitter.com" || h == "vxtwitter.com" -> Platform.TWITTER
            h == "instagram.com" || h == "instagr.am" -> Platform.INSTAGRAM
            h == "tiktok.com" || h == "vm.tiktok.com" || h == "vt.tiktok.com" -> Platform.TIKTOK
            h == "reddit.com" || h == "redd.it" || h.endsWith(".reddit.com") -> Platform.REDDIT
            h == "pinterest.com" || h == "pin.it" || h.endsWith(".pinterest.com") -> Platform.PINTEREST
            h == "facebook.com" || h == "fb.watch" || h == "m.facebook.com" || h.endsWith(".facebook.com") -> Platform.FACEBOOK
            h == "vimeo.com" || h == "player.vimeo.com" || h.endsWith(".vimeo.com") -> Platform.VIMEO
            h == "soundcloud.com" || h == "m.soundcloud.com" || h.endsWith(".soundcloud.com") -> Platform.SOUNDCLOUD
            h == "imgur.com" || h == "i.imgur.com" || h.endsWith(".imgur.com") -> Platform.IMGUR
            else -> Platform.OTHER
        }
    }

    /** True when the link should go through resolution instead of being fetched as-is. */
    fun isPage(url: String): Boolean {
        val u = url.trim()
        if (!(u.startsWith("http://", true) || u.startsWith("https://", true))) return false
        if (host(u).isBlank()) return false
        return MediaClassifier.classify(u) == null
    }

    fun isBlockedYouTube(url: String): Boolean = isYouTube(url) && !YouTubeBridge.available

    // ------------------------------------------------------------------ parsing (unit tested)

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun link(url: String, kind: MediaKind, mime: String? = null, quality: String? = null, title: String? = null, index: Int = 0): ResolvedLink? {
        val u = unescape(url)
        if (!(u.startsWith("http://", true) || u.startsWith("https://", true))) return null
        val k = if (kind == MediaKind.OTHER) kindFromMime(mime, u) else kind
        if (k == MediaKind.OTHER) return null
        val base = title?.trim()?.take(40)?.takeIf { it.isNotBlank() }
        return ResolvedLink(u, k, mime, quality, base?.let { if (index == 0 && k == MediaKind.VIDEO) it else "$it-${index + 1}" })
    }

    private fun unescape(s: String): String = s.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&").replace("\\u003D", "=").replace("\\u003d", "=").trim()

    /** api.fxtwitter.com JSON: photos + videos (mp4). */
    fun parseTwitter(body: String): ResolvedPost? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val tw = root.obj("tweet") ?: return@runCatching null
        val text = tw.str("text") ?: "X post"
        val media = tw.obj("media") ?: return@runCatching null
        val out = ArrayList<ResolvedLink>()
        media.arr("videos")?.forEachIndexed { i, e ->
            val o = e as? JsonObject ?: return@forEachIndexed
            val v = o.str("url") ?: return@forEachIndexed
            link(v, MediaKind.VIDEO, "video/mp4", o.str("quality") ?: "HD", text, i)?.let { out += it }
        }
        media.arr("photos")?.forEachIndexed { i, e ->
            val o = e as? JsonObject ?: return@forEachIndexed
            val u = o.str("url") ?: return@forEachIndexed
            link(u.replace("?name=small", "?name=orig").replace("?name=medium", "?name=orig"), MediaKind.IMAGE, null, null, text, out.size)?.let { out += it }
        }
        if (out.isEmpty()) null else ResolvedPost(text, out)
    }.getOrNull()

    /** tikwm.com JSON: data.play (mp4) or data.images[] for photo posts. */
    fun parseTikTok(body: String): ResolvedPost? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val data = root.obj("data") ?: return@runCatching null
        val title = data.str("title")?.takeIf { it.isNotBlank() } ?: "TikTok"
        val out = ArrayList<ResolvedLink>()
        data.arr("images")?.forEachIndexed { i, e ->
            val u = (e as? JsonPrimitive)?.contentOrNull ?: return@forEachIndexed
            link(u, MediaKind.IMAGE, null, null, title, i)?.let { out += it }
        }
        if (out.isEmpty()) {
            data.str("hdplay")?.takeIf { it.startsWith("http") }?.let { link(it, MediaKind.VIDEO, "video/mp4", "HD", title) }?.let { out += it }
            if (out.isEmpty()) data.str("play")?.let { link(it, MediaKind.VIDEO, "video/mp4", null, title) }?.let { out += it }
        }
        if (out.isEmpty()) null else ResolvedPost(title, out)
    }.getOrNull()

    /** Instagram embed page: display_url / video_url inside the JSON blob, or EmbeddedMediaImage src. */
    fun parseInstagram(html: String): ResolvedPost? = runCatching {
        val out = LinkedHashMap<String, ResolvedLink>()
        val title = Regex("\"title\":\"(.*?)\"").find(html)?.groupValues?.get(1)?.let { unescape(it) }?.takeIf { it.isNotBlank() }
        val videoRe = Regex("\"(?:video_url|video_versions)\"\\s*:\\s*(?:\\[\\{\"url\":\\s*)?\"([^\"]+)\"")
        videoRe.findAll(html).forEach { m ->
            link(m.groupValues[1], MediaKind.VIDEO, "video/mp4", "HD", title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        // Post JSON (public pages): image_versions2 candidates
        Regex("\"url\"\\s*:\\s*\"(https:[^\"]+?)\"\\s*,\\s*\"(?:width|height)\"").findAll(html).forEach { m ->
            val u = unescape(m.groupValues[1])
            if (Regex("\\.(jpe?g|png|webp)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)) {
                link(u, MediaKind.IMAGE, null, null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
            }
        }
        Regex("\"(?:display_url|display_src)\"\\s*:\\s*\"([^\"]+)\"").findAll(html).forEach { m ->
            link(m.groupValues[1], MediaKind.IMAGE, null, null, title, out.size)?.let { out.putIfAbsent(it.url.removeSuffix("&bypass=true"), it) }
        }
        Regex("class=\"EmbeddedMediaImage\"[^>]*src=\"([^\"]+)\"").findAll(html).forEach { m ->
            link(m.groupValues[1], MediaKind.IMAGE, null, null, title, out.size)?.let { out.putIfAbsent(it.url.removeSuffix("&bypass=true"), it) }
        }
        val items = out.values.toList()
        if (items.isEmpty()) null else ResolvedPost(title ?: "Instagram", items)
    }.getOrNull()

    /** Reddit .json listing: direct image/video links, gallery media_metadata, video fallback_url. */
    fun parseReddit(body: String): ResolvedPost? = runCatching {
        val root = json.parseToJsonElement(body)
        val listing = (root as? JsonArray)?.firstOrNull() ?: root
        val children = listing.jsonObject.obj("data")?.arr("children") ?: return@runCatching null
        val out = LinkedHashMap<String, ResolvedLink>()
        var title: String? = null
        children.forEach { c ->
            val d = (c as? JsonObject)?.obj("data") ?: return@forEach
            if (d.str("title") != null) title = title ?: d.str("title")
            d.obj("media")?.obj("reddit_video")?.str("fallback_url")?.let { link(it.substringBefore("?"), MediaKind.VIDEO, "video/mp4", "HD", title, out.size) }?.let { out.putIfAbsent(it.url, it) }
            d.str("url_overridden_by_dest")?.let { u ->
                val isImg = Regex("\\.(jpe?g|png|webp|gif)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)
                val isVid = Regex("\\.mp4(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)
                when { isImg -> link(u, MediaKind.IMAGE, null, null, title, out.size); isVid -> link(u, MediaKind.VIDEO, "video/mp4", null, title, out.size); else -> null }?.let { out.putIfAbsent(it.url, it) }
            }
            d.obj("media_metadata")?.forEach { (_, e) ->
                val s = (e as? JsonObject)?.obj("s") ?: return@forEach
                val u = s.str("u") ?: s.str("gif") ?: s.str("mp4") ?: return@forEach
                link(u, kindFromMime(null, u).takeIf { it != MediaKind.OTHER } ?: MediaKind.IMAGE, null, null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
            }
        }
        val items = out.values.toList()
        if (items.isEmpty()) null else ResolvedPost(title ?: "Reddit", items)
    }.getOrNull()

    /** Any page with og:video / og:image or a plain &lt;video src&gt;. */
    fun parseOpenGraph(html: String): ResolvedPost? = runCatching {
        val out = LinkedHashMap<String, ResolvedLink>()
        val title = Regex("<meta[^>]+(?:property|name)=\"og:title\"[^>]+content=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: Regex("<title[^>]*>([^<]+)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        title?.let { unescape(it).take(60) }
        val metas = Regex("<meta[^>]+>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.toList()
        fun meta(prop: String): List<String> = metas.mapNotNull { tag ->
            val p = Regex("(?:property|name)=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            if (!p.equals(prop, true)) null else Regex("content=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
        }
        (meta("og:video:secure_url") + meta("og:video:url") + meta("og:video") + meta("twitter:player:stream")).forEach { raw ->
            link(raw, MediaKind.VIDEO, "video/mp4", null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        (meta("og:image:secure_url") + meta("og:image") + meta("twitter:image")).forEach { raw ->
            link(raw, MediaKind.IMAGE, null, null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        Regex("<(?:video|source)[^>]+src=\"([^\"]+)\"", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            link(m.groupValues[1], MediaKind.VIDEO, null, null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        val items = out.values.take(10).toList()
        if (items.isEmpty()) null else ResolvedPost(title ?: "Media", items)
    }.getOrNull()

    /** player.vimeo.com config JSON: request.files.progressive[] (mp4 with a quality label). */
    fun parseVimeo(body: String): ResolvedPost? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val title = root.obj("video")?.str("title") ?: "Vimeo"
        val files = root.obj("request")?.obj("files") ?: return@runCatching null
        val out = ArrayList<ResolvedLink>()
        files.arr("progressive")?.forEach { e ->
            val o = e as? JsonObject ?: return@forEach
            val u = o.str("url") ?: return@forEach
            val q = o.str("quality") ?: o.str("height")
            link(u, MediaKind.VIDEO, "video/mp4", q, title, out.size)?.let { out += it }
        }
        // Keep the best progressive rendition first.
        val sorted = out.sortedByDescending { MediaClassifier.heightOf(it.quality ?: "") ?: 0 }
        if (sorted.isEmpty()) {
            // Only HLS/DASH offered: hand the playlist over, the engine can save HLS.
            val hls = files.obj("hls")?.obj("cdns")?.values?.firstNotNullOfOrNull { (it as? JsonObject)?.str("url") }
            hls?.let { return@runCatching ResolvedPost(title, listOf(ResolvedLink(it, MediaKind.VIDEO, "application/vnd.apple.mpegurl", null, title))) }
            null
        } else ResolvedPost(title, sorted)
    }.getOrNull()

    /** SoundCloud page: hydration JSON gives the track title and its progressive transcoding URL. */
    fun parseSoundCloud(html: String): ResolvedPost? = runCatching {
        val title = Regex("\"title\"\\s*:\\s*\"([^\"]{1,120})\"").find(html)?.groupValues?.get(1)?.let { unescape(it) }
        val progressive = Regex("\"url\"\\s*:\\s*\"(https://api-v2\\.soundcloud\\.com/media/[^\"]+)\"").find(html)?.groupValues?.get(1)
            ?: Regex("\"(https://[^\"]*?/media/soundcloud[^\"]*?)\"").find(html)?.groupValues?.get(1)
        val direct = Regex("\"(https://[^\"]+?\\.mp3[^\"]*)\"").find(html)?.groupValues?.get(1)
        val url = direct ?: progressive ?: return@runCatching null
        ResolvedPost(title ?: "SoundCloud", listOfNotNull(link(url, MediaKind.AUDIO, "audio/mpeg", null, title)))
            .takeIf { it.items.isNotEmpty() }
    }.getOrNull()

    /** Facebook watch/video pages: hd_src / sd_src (or browser_native_*_url) inside the page JSON. */
    fun parseFacebook(html: String): ResolvedPost? = runCatching {
        val title = Regex("<title[^>]*>([^<]{1,120})</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        val out = LinkedHashMap<String, ResolvedLink>()
        listOf(
            "browser_native_hd_url" to "HD", "hd_src" to "HD", "playable_url_quality_hd" to "HD",
            "browser_native_sd_url" to "SD", "sd_src" to "SD", "playable_url" to "SD",
        ).forEach { (key, q) ->
            Regex("\"$key\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)?.let { raw ->
                link(raw, MediaKind.VIDEO, "video/mp4", q, title, out.size)?.let { out.putIfAbsent(it.url, it) }
            }
        }
        if (out.isEmpty()) null else ResolvedPost(title ?: "Facebook", out.values.toList())
    }.getOrNull()

    /** Pinterest pin: the resource response JSON carries images.orig.url and, for video pins, V_720P. */
    fun parsePinterest(html: String): ResolvedPost? = runCatching {
        val title = Regex("\"title\"\\s*:\\s*\"([^\"]{1,120})\"").find(html)?.groupValues?.get(1)?.let { unescape(it) }
        val out = LinkedHashMap<String, ResolvedLink>()
        Regex("\"url\"\\s*:\\s*\"(https://v1?\\.pinimg\\.com/videos/[^\"]+\\.mp4)\"").findAll(html).forEach { m ->
            link(m.groupValues[1], MediaKind.VIDEO, "video/mp4", "HD", title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        if (out.isEmpty()) Regex("\"orig\"\\s*:\\s*\\{[^}]*?\"url\"\\s*:\\s*\"([^\"]+)\"").findAll(html).forEach { m ->
            link(m.groupValues[1], MediaKind.IMAGE, null, null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        if (out.isEmpty()) null else ResolvedPost(title ?: "Pinterest", out.values.toList())
    }.getOrNull()

    /** imgur album/post page: the media array in the embedded JSON. */
    fun parseImgur(html: String): ResolvedPost? = runCatching {
        val title = Regex("\"title\"\\s*:\\s*\"([^\"]{1,120})\"").find(html)?.groupValues?.get(1)?.let { unescape(it) }
        val out = LinkedHashMap<String, ResolvedLink>()
        Regex("\"url\"\\s*:\\s*\"(https://i\\.imgur\\.com/[^\"]+)\"").findAll(html).forEach { m ->
            val u = unescape(m.groupValues[1])
            val kind = if (u.endsWith(".mp4", true)) MediaKind.VIDEO else MediaKind.IMAGE
            link(u, kind, if (kind == MediaKind.VIDEO) "video/mp4" else null, null, title, out.size)?.let { out.putIfAbsent(it.url, it) }
        }
        if (out.isEmpty()) null else ResolvedPost(title ?: "imgur", out.values.toList())
    }.getOrNull()

    // ------------------------------------------------------------------ network

    private fun get(url: String, headers: Map<String, String> = emptyMap()): String? = runCatching {
        val b = Request.Builder().url(url).header("User-Agent", UA_MOBILE)
            .header("Accept-Language", "en-US,en;q=0.9")
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    }.getOrNull()

    /** Blocking; call from an IO dispatcher. Returns null when nothing could be extracted. */
    fun resolve(url: String, cookies: String? = null): ResolvedPost? {
        val u = url.trim()
        return when (platform(u)) {
            Platform.YOUTUBE -> YouTubeBridge.resolve(u)
            Platform.TWITTER -> {
                val api = u.replace("https://x.com/", FX.get()).replace("https://twitter.com/", FX.get())
                    .replace("https://mobile.twitter.com/", FX.get()).substringBefore("?")
                get(api)?.let { parseTwitter(it) }
            }
            Platform.TIKTOK -> {
                val enc = URLEncoder.encode(u, "UTF-8")
                get(TIKWM.get() + enc + "&hd=1")?.let { parseTikTok(it) }
            }
            Platform.INSTAGRAM -> {
                val code = Regex("/(?:p|reel|reels|tv|share)/([A-Za-z0-9_-]+)").find(u)?.groupValues?.get(1)
                val html = if (code != null) get(IG.get() + "reel/$code/embed/captioned/") ?: get(IG.get() + "p/$code/embed/captioned/") else null
                (if (html != null) parseInstagram(html) else null) ?: get(u, cookies?.let { mapOf("Cookie" to it) } ?: emptyMap())?.let { parseInstagram(it) ?: parseOpenGraph(it) }
            }
            Platform.REDDIT -> get(u.substringBefore("?").trimEnd('/') + ".json?raw_json=1")?.let { parseReddit(it) } ?: get(u)?.let { parseOpenGraph(it) }
            Platform.VIMEO -> {
                val id = Regex("vimeo\\.com/(?:video/)?(\\d+)").find(u)?.groupValues?.get(1)
                (if (id != null) get(VIMEO_CFG.get() + "$id/config")?.let { parseVimeo(it) } else null)
                    ?: get(u)?.let { parseOpenGraph(it) }
            }
            Platform.SOUNDCLOUD -> get(u)?.let { parseSoundCloud(it) ?: parseOpenGraph(it) }
            Platform.FACEBOOK -> get(u, cookies?.let { mapOf("Cookie" to it) } ?: emptyMap())?.let { parseFacebook(it) ?: parseOpenGraph(it) }
            Platform.PINTEREST -> get(u)?.let { parsePinterest(it) ?: parseOpenGraph(it) }
            Platform.IMGUR -> get(u)?.let { parseImgur(it) ?: parseOpenGraph(it) }
            Platform.OTHER -> get(u, cookies?.let { mapOf("Cookie" to it) } ?: emptyMap())?.let { parseOpenGraph(it) }
        }
    }
}
