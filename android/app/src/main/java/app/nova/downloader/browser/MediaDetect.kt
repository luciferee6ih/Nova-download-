package app.nova.downloader.browser

import androidx.compose.runtime.Immutable
import app.nova.downloader.download.AUDIO_EXT
import app.nova.downloader.download.IMAGE_EXT
import app.nova.downloader.download.MediaKind
import app.nova.downloader.download.Names
import kotlinx.serialization.Serializable

@Immutable
data class FoundMedia(
    val url: String,
    val kind: MediaKind,
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val mime: String? = null,
    val size: Long = -1,
    val width: Int = 0,
    val height: Int = 0,
    val quality: String? = null,
    val title: String? = null,
    val thumb: String? = null,
    val durationSec: Int = 0,
    val variants: List<String> = emptyList(),
    val pageUrl: String? = null,
    val fromNetwork: Boolean = false,
) {
    val ext: String get() = Names.fromUrl(url)?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.length in 2..5 }
        ?: Names.extOf(mime) ?: if (isHls) "m3u8" else ""
    val pixels: Long get() = width.toLong() * height
    /** Sorting score: bigger/better first. */
    val score: Long get() = (qualityHeight() * 1_000_000L) + (if (size > 0) size / 1024 else 0) + pixels

    fun qualityHeight(): Int = MediaClassifier.heightOf(quality ?: url) ?: height
}

/** What the page's JavaScript scanner reports for one element. */
@Serializable
data class DomMedia(
    val url: String,
    val tag: String,
    val w: Int = 0,
    val h: Int = 0,
    val title: String? = null,
    val poster: String? = null,
    val duration: Double = 0.0,
    val type: String? = null,
)

/**
 * Decides whether a URL seen by the WebView (request interception or DOM scan) is downloadable media.
 * Ignores HLS segment chunks (we offer the playlist instead), DASH manifests and byte-range fragments
 * (not supported), tracking pixels, sprites, favicons, data:/blob: URLs and anything from YouTube
 * (no site-specific extraction by design).
 */
object MediaClassifier {
    private val segmentLike = Regex("(?i)(\\.ts|\\.m4s|\\.m4f|\\.cmfv|\\.cmfa|\\.aac)(\\?|$)")
    private val trackerWords = listOf("pixel", "beacon", "/track", "analytics", "1x1", "spacer", "blank.gif", "favicon", "sprite", "/ads/", "doubleclick")
    private val blockedHosts = listOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com")
    private val heightRe = Regex("(?i)(?:^|[^0-9])(2160|1440|1080|720|540|480|360|240|144)p")

    fun heightOf(s: String): Int? {
        heightRe.find(s)?.let { return it.groupValues[1].toInt() }
        val l = s.lowercase()
        return when {
            "4k" in l || "uhd" in l -> 2160
            "fullhd" in l || "fhd" in l -> 1080
            else -> null
        }
    }

    fun qualityLabel(s: String, height: Int = 0): String? {
        val h = heightOf(s) ?: height.takeIf { it > 0 } ?: return null
        return if (h >= 2160) "2160p" else "${h}p"
    }

    private fun pathOf(url: String) = url.substringBefore('#').substringBefore('?').lowercase()

    fun classify(url: String, mime: String? = null): MediaKind? {
        val u = url.trim()
        if (!(u.startsWith("http://", true) || u.startsWith("https://", true))) return null
        val host = AdBlocker.hostOf(u)?.lowercase() ?: return null
        if (blockedHosts.any { host == it || host.endsWith(".$it") }) return null
        val path = pathOf(u)
        val m = mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (m.contains("dash+xml") || path.endsWith(".mpd")) return MediaKind.VIDEO
        if (m.contains("mpegurl") || path.endsWith(".m3u8")) return MediaKind.VIDEO
        if (segmentLike.containsMatchIn(u.substringBefore('#')) && !AUDIO_EXT.any { path.endsWith(it) && it != ".aac" }) return null
        if (path.endsWith(".mp4") && (path.contains("/seg") || path.contains("init.mp4") || path.contains("fragment"))) return null
        if (u.contains("bytestart=", true) || u.contains("&range=", true)) return null
        val kind = when {
            m.startsWith("video/") -> MediaKind.VIDEO
            m.startsWith("audio/") -> MediaKind.AUDIO
            m.startsWith("image/") -> MediaKind.IMAGE
            listOf(".mp4", ".webm", ".mkv", ".mov", ".m4v", ".3gp", ".avi", ".flv").any { path.endsWith(it) } -> MediaKind.VIDEO
            AUDIO_EXT.any { path.endsWith(it) } && !path.endsWith(".aac") -> MediaKind.AUDIO
            IMAGE_EXT.any { path.endsWith(it) } -> MediaKind.IMAGE
            else -> null
        } ?: return null
        if (kind == MediaKind.IMAGE) {
            if (path.endsWith(".svg") || path.endsWith(".ico")) return null
            if (trackerWords.any { u.lowercase().contains(it) }) return null
        }
        return kind
    }

    fun isDash(url: String, mime: String? = null) =
        (mime?.lowercase()?.contains("dash+xml") == true) || pathOf(url).endsWith(".mpd")

    fun isHls(url: String, mime: String? = null) =
        (mime?.lowercase()?.contains("mpegurl") == true) || pathOf(url).endsWith(".m3u8")

    /** Key that treats the same file with different cache-busting params as one item. */
    fun dedupeKey(url: String): String {
        val base = url.substringBefore('#')
        val q = base.substringAfter('?', "")
        val keep = q.split('&').filter { p ->
            val k = p.substringBefore('=').lowercase()
            k.isNotEmpty() && k !in setOf("t", "ts", "_", "cb", "cachebust", "v", "rnd", "random", "time", "sig", "signature", "expires", "token", "x-amz-signature", "x-amz-date", "x-amz-credential")
        }.sorted()
        return base.substringBefore('?').lowercase() + if (keep.isEmpty()) "" else "?" + keep.joinToString("&")
    }

    /** Builds a FoundMedia from a DOM report; images smaller than [minImagePx] on both sides are dropped. */
    fun fromDom(d: DomMedia, pageUrl: String, minImagePx: Int = 120): FoundMedia? {
        val kind = when (d.tag) {
            "video" -> MediaKind.VIDEO
            "audio" -> MediaKind.AUDIO
            "img", "og:image" -> MediaKind.IMAGE
            else -> classify(d.url, d.type)
        } ?: return null
        if (classify(d.url, d.type) == null && kind != MediaKind.IMAGE && !isHls(d.url, d.type)) {
            // <video src> without a media extension is still a video, unless it is a blob/data URL or blocked host.
            if (!(d.url.startsWith("http", true)) || AdBlocker.hostOf(d.url)?.let { h -> listOf("youtube.com", "googlevideo.com").any { h.endsWith(it) } } == true) return null
        }
        if (kind == MediaKind.IMAGE) {
            if (classify(d.url, d.type) == null && !d.url.startsWith("http", true)) return null
            if (d.w in 1 until minImagePx && d.h in 1 until minImagePx) return null
            if (d.url.lowercase().let { u -> trackerWords.any { u.contains(it) } || pathOf(u).endsWith(".svg") }) return null
        }
        val hls = isHls(d.url, d.type)
        val dash = isDash(d.url, d.type)
        return FoundMedia(
            url = d.url, kind = if (hls || dash) MediaKind.VIDEO else kind, isHls = hls, isDash = dash, mime = d.type,
            width = d.w, height = d.h, quality = qualityLabel(d.url, if (kind == MediaKind.VIDEO) d.h else 0),
            title = d.title?.takeIf { it.isNotBlank() }, thumb = d.poster, durationSec = d.duration.toInt(), pageUrl = pageUrl,
        )
    }
}

/** Per-page collection with de-duplication; network sightings and DOM reports merge into one item. */
class MediaCollector {
    private val items = LinkedHashMap<String, FoundMedia>()

    @Synchronized fun clear() = items.clear()

    @Synchronized fun add(m: FoundMedia): Boolean {
        val k = MediaClassifier.dedupeKey(m.url)
        val old = items[k]
        items[k] = if (old == null) m else old.copy(
            size = if (m.size > 0) m.size else old.size,
            width = maxOf(old.width, m.width), height = maxOf(old.height, m.height),
            title = old.title ?: m.title, thumb = old.thumb ?: m.thumb, mime = old.mime ?: m.mime,
            quality = old.quality ?: m.quality, durationSec = maxOf(old.durationSec, m.durationSec),
            variants = if (m.variants.isNotEmpty()) m.variants else old.variants,
        )
        return old == null || old != items[k]
    }

    @Synchronized fun snapshot(): List<FoundMedia> = items.values.sortedWith(compareBy<FoundMedia> { it.kind.ordinal }.thenByDescending { it.score })
}

/** JavaScript injected into every page: reports media elements (and those added later) to NovaBridge. */
object MediaScript {
    const val BRIDGE = "NovaBridge"
    val JS = """
(function(){
  if (window.__novaScan) { window.__novaScan(); return; }
  var sent = {};
  function abs(u){ try { return new URL(u, document.baseURI).href; } catch(e){ return null; } }
  function title(){ return (document.querySelector('meta[property="og:title"]')||{}).content || document.title || ''; }
  function scan(){
    var out = [];
    function push(o){ if(!o.url || o.url.indexOf('http')!==0) return; var k=o.tag+'|'+o.url; if(sent[k]) return; sent[k]=1; out.push(o); }
    document.querySelectorAll('video').forEach(function(v){
      var src = v.currentSrc || v.src;
      var poster = v.poster ? abs(v.poster) : null;
      if (src) push({url:abs(src), tag:'video', w:v.videoWidth||0, h:v.videoHeight||0, title:title(), poster:poster, duration:isFinite(v.duration)?v.duration:0});
      v.querySelectorAll('source').forEach(function(s){ if(s.src) push({url:abs(s.src), tag:'video', type:s.type||null, title:title(), poster:poster}); });
    });
    document.querySelectorAll('audio').forEach(function(a){
      var src = a.currentSrc || a.src;
      if (src) push({url:abs(src), tag:'audio', title:title(), duration:isFinite(a.duration)?a.duration:0});
      a.querySelectorAll('source').forEach(function(s){ if(s.src) push({url:abs(s.src), tag:'audio', type:s.type||null, title:title()}); });
    });
    document.querySelectorAll('img').forEach(function(i){
      var src = i.currentSrc || i.src;
      if (src && i.complete) push({url:abs(src), tag:'img', w:i.naturalWidth||0, h:i.naturalHeight||0, title:i.alt||null});
    });
    ['og:video','og:video:url','og:video:secure_url','twitter:player:stream'].forEach(function(p){
      var m=document.querySelector('meta[property="'+p+'"],meta[name="'+p+'"]'); if(m&&m.content) push({url:abs(m.content), tag:'link', title:title()});
    });
    var og=document.querySelector('meta[property="og:image"]'); if(og&&og.content) push({url:abs(og.content), tag:'og:image', title:title()});
    document.querySelectorAll('a[href]').forEach(function(a){
      var h=a.href.split('?')[0].toLowerCase();
      if(/\.(mp4|webm|mkv|mov|m4v|mp3|m4a|ogg|opus|wav|flac|m3u8|jpe?g|png|webp|gif)$/.test(h)) push({url:a.href, tag:'link', title:(a.textContent||'').trim().slice(0,80)});
    });
    if (out.length) { try { $BRIDGE.onMedia(JSON.stringify(out)); } catch(e){} }
  }
  window.__novaScan = scan;
  // Single-page apps change the URL without a page load: tell Nova so detection restarts.
  function nav(){ try { $BRIDGE.onNav(location.href); } catch(e){} }
  var ps = history.pushState, rs = history.replaceState;
  history.pushState = function(){ var r = ps.apply(this, arguments); nav(); later(); return r; };
  history.replaceState = function(){ var r = rs.apply(this, arguments); nav(); later(); return r; };
  window.addEventListener('popstate', function(){ nav(); later(); });
  window.addEventListener('hashchange', later);
  var t=null; function later(){ if(t) return; t=setTimeout(function(){ t=null; scan(); }, 600); }
  new MutationObserver(later).observe(document.documentElement, {childList:true, subtree:true, attributes:true, attributeFilter:['src','currentSrc']});
  document.addEventListener('play', later, true);
  document.addEventListener('loadedmetadata', later, true);
  document.addEventListener('load', later, true);
  scan();
})();
""".trimIndent()
}

/** Finds the first http(s) link in clipboard or shared text. */
object LinkExtractor {
    private val re = Regex("(?i)\\b((?:https?://|www\\.)[^\\s<>\"'«»]+)")

    fun first(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val m = re.find(text) ?: return null
        var u = m.groupValues[1].trimEnd('.', ',', ')', ']', '!', '?', ';', ':', '،')
        if (u.startsWith("www.", true)) u = "https://$u"
        return u
    }

    /** "cdn.example.com/trailer-4k.mp4" without scheme, for display. */
    fun pretty(url: String): String = url.substringAfter("://").removePrefix("www.").trimEnd('/')
}
