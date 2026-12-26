package app.nova.downloader.download

import java.net.URI

/**
 * Minimal MPEG-DASH manifest reader.
 *
 * Nova downloads one *self-contained* representation: either a progressive `BaseURL` file, or an
 * init segment plus media segments that already carry both video and audio (muxed). Streams that
 * only offer separate video and audio representations would need a muxer on the device, so they are
 * reported as unsupported instead of producing a silent file. Live (`type="dynamic"`) manifests and
 * anything with ContentProtection (Widevine/PlayReady) are refused.
 *
 * Pure Kotlin + regex (no XML parser) so it runs in plain JVM unit tests.
 */
object Dash {

    data class Representation(
        val id: String,
        val mime: String,
        val bandwidth: Long,
        val width: Int,
        val height: Int,
        val hasAudio: Boolean,
        val hasVideo: Boolean,
        val baseUrl: String?,
        val initUrl: String?,
        val segmentUrls: List<String>,
    ) {
        val progressive get() = segmentUrls.isEmpty() && baseUrl != null
        val label: String? get() = if (height > 0) "${height}p" else null
    }

    data class Manifest(val dynamic: Boolean, val protected: Boolean, val representations: List<Representation>) {
        /** Best self-contained (muxed) representation, if the stream offers one. */
        fun best(): Representation? =
            representations.filter { it.hasVideo && it.hasAudio }.maxByOrNull { it.height.toLong() * 1_000_000 + it.bandwidth }

        fun bestVideoOnly(): Representation? =
            representations.filter { it.hasVideo && !it.hasAudio }.maxByOrNull { it.height.toLong() * 1_000_000 + it.bandwidth }

        fun bestAudio(): Representation? =
            representations.filter { it.mime.startsWith("audio/") || (!it.hasVideo && it.hasAudio) }.maxByOrNull { it.bandwidth }
    }

    /** What to fetch: a video stream and, when the manifest keeps them apart, its audio stream. */
    data class Plan(val video: Representation, val audio: Representation?) {
        val separate get() = audio != null
    }

    class Unsupported(msg: String) : UnsupportedOperationException(msg)

    fun isDashUrl(url: String, mime: String?): Boolean {
        val m = mime?.lowercase().orEmpty()
        return m.contains("dash+xml") || url.substringBefore('?').substringBefore('#').lowercase().endsWith(".mpd")
    }

    private fun attr(tag: String, name: String): String? =
        Regex("$name\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    private fun resolve(base: String, rel: String?): String? {
        if (rel.isNullOrBlank()) return null
        return runCatching { URI(base).resolve(rel.trim()).toString() }.getOrNull()
    }

    /** Expands $Number$ / $RepresentationID$ / $Bandwidth$ templates (with optional %0Nd padding). */
    fun expand(template: String, repId: String, bandwidth: Long, number: Long): String {
        var out = template.replace("\$RepresentationID\$", repId).replace("\$Bandwidth\$", bandwidth.toString())
        out = Regex("\\\$Number(%0(\\d+)d)?\\\$").replace(out) { m ->
            val pad = m.groupValues[2].toIntOrNull()
            if (pad != null) number.toString().padStart(pad, '0') else number.toString()
        }
        return out.replace("$$", "$")
    }

    /**
     * Parses the manifest. [url] is the manifest's own URL, used to resolve relative BaseURLs.
     * Only static (VOD) manifests with a known segment count produce segment lists.
     */
    fun parse(xml: String, url: String): Manifest {
        val dynamic = Regex("type\\s*=\\s*\"dynamic\"", RegexOption.IGNORE_CASE).containsMatchIn(xml)
        val protectedStream = xml.contains("<ContentProtection", true)
        val mpdBase = Regex("<BaseURL[^>]*>([^<]+)</BaseURL>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim()
        val docBase = resolve(url, mpdBase) ?: url

        val reps = ArrayList<Representation>()
        // Each AdaptationSet carries defaults its Representations inherit.
        val adaptationRe = Regex("<AdaptationSet\\b(.*?)</AdaptationSet>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val blocks = adaptationRe.findAll(xml).map { it.groupValues[1] }.toList().ifEmpty { listOf(xml) }
        for (block in blocks) {
            val setTag = "<AdaptationSet " + block.substringBefore('>')
            val setMime = attr(setTag, "mimeType") ?: attr(setTag, "contentType")
            val repRe = Regex("<Representation\\b([^>]*)>(.*?)</Representation>|<Representation\\b([^>]*)/>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            for (m in repRe.findAll(block)) {
                val tag = "<Representation " + (m.groupValues[1].ifBlank { m.groupValues[3] })
                val body = m.groupValues[2]
                val id = attr(tag, "id") ?: "0"
                val mime = attr(tag, "mimeType") ?: setMime ?: "video/mp4"
                val bw = attr(tag, "bandwidth")?.toLongOrNull() ?: 0
                val w = attr(tag, "width")?.toIntOrNull() ?: 0
                val h = attr(tag, "height")?.toIntOrNull() ?: 0
                val codecs = (attr(tag, "codecs") ?: attr(setTag, "codecs")).orEmpty().lowercase()
                val repBase = Regex("<BaseURL[^>]*>([^<]+)</BaseURL>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)?.trim()
                val base = resolve(docBase, repBase) ?: docBase.takeIf { repBase == null && mpdBase != null }

                // SegmentTemplate (number based) or SegmentList.
                // Segment info lives either inside the Representation or on the AdaptationSet; look in
                // the Representation first so a set-level template is not counted twice.
                val scope = if (body.contains("<Segment", true)) body else block
                val tmplTag = Regex("<SegmentTemplate\\b[^>]*>", RegexOption.IGNORE_CASE).find(scope)?.value
                val listUrls = Regex("<SegmentURL\\b[^>]*media\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                    .findAll(scope).mapNotNull { resolve(docBase, it.groupValues[1]) }.toList()
                var initUrl: String? = null
                val segs = ArrayList<String>()
                if (tmplTag != null) {
                    initUrl = resolve(docBase, attr(tmplTag, "initialization")?.let { expand(it, id, bw, 0) })
                    val media = attr(tmplTag, "media")
                    val start = attr(tmplTag, "startNumber")?.toLongOrNull() ?: 1
                    // Count = explicit <S r="..."> runs in a SegmentTimeline.
                    val timeline = Regex("<S\\b([^>]*)/?>", RegexOption.IGNORE_CASE).findAll(scope)
                        .sumOf { (attr("<S " + it.groupValues[1], "r")?.toLongOrNull() ?: 0) + 1 }
                    if (media != null && timeline > 0) {
                        for (i in 0 until timeline) segs += resolve(docBase, expand(media, id, bw, start + i)).orEmpty()
                    }
                } else if (listUrls.isNotEmpty()) {
                    initUrl = Regex("<Initialization\\b[^>]*sourceURL\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                        .find(scope)?.groupValues?.get(1)?.let { resolve(docBase, it) }
                    segs += listUrls
                }
                val hasVideo = mime.startsWith("video") && (h > 0 || codecs.contains("avc") || codecs.contains("hev") || codecs.contains("vp"))
                val hasAudio = mime.startsWith("audio") || codecs.contains("mp4a") || codecs.contains("opus") || codecs.contains("ac-3")
                reps += Representation(
                    id, mime, bw, w, h,
                    hasAudio = hasAudio || (mime.startsWith("video") && codecs.count { it == ',' } >= 1),
                    hasVideo = hasVideo,
                    baseUrl = base, initUrl = initUrl, segmentUrls = segs.filter { it.isNotBlank() },
                )
            }
        }
        return Manifest(dynamic, protectedStream, reps)
    }

    /**
     * What the engine should fetch for this manifest, or an [Unsupported] explanation. Separate video
     * and audio representations are fine since 1.3: both are fetched and muxed into one file.
     */
    fun plan(xml: String, url: String): Plan {
        val m = parse(xml, url)
        if (m.dynamic) throw Unsupported("live DASH streams can't be saved")
        if (m.protected) throw Unsupported("DRM-protected streams can't be saved")
        val muxed = m.best()
        val chosen = when {
            muxed != null -> Plan(muxed, null)
            m.bestVideoOnly() != null -> Plan(m.bestVideoOnly()!!, m.bestAudio())
            m.bestAudio() != null -> Plan(m.bestAudio()!!, null)
            else -> throw Unsupported("DASH manifest has no usable representation")
        }
        if (!chosen.video.progressive && chosen.video.segmentUrls.isEmpty()) throw Unsupported("DASH manifest has no segments")
        return chosen
    }
}
