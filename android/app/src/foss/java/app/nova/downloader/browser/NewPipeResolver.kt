package app.nova.downloader.browser

import app.nova.downloader.download.MediaKind
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NPRequest
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * foss/GitHub flavor only: YouTube links go through NewPipeExtractor, never through the WebView
 * sniffer. The play flavor does not compile this class and does not ship the library.
 */
class NewPipeResolver : YouTubeResolver {
    private val ready: Boolean by lazy {
        runCatching { NewPipe.init(NpDownloader()); true }.getOrDefault(false)
    }

    override fun resolve(url: String): ResolvedPost? {
        if (!ready) return null
        val info = runCatching { StreamInfo.getInfo(ServiceList.YouTube, url) }.getOrNull() ?: return null
        val title = runCatching { info.name }.getOrNull()?.takeIf { it.isNotBlank() }
        val items = ArrayList<ResolvedLink>()

        // Muxed (video + audio) progressive streams only; the engine downloads a single URL per task.
        val muxed = runCatching {
            info.videoStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                .maxByOrNull { MediaClassifier.heightOf(it.quality) ?: 0 }
        }.getOrNull()
        if (muxed != null) {
            val mime = when (muxed.format) {
                org.schabi.newpipe.extractor.MediaFormat.MPEG_4 -> "video/mp4"
                org.schabi.newpipe.extractor.MediaFormat.WEBM -> "video/webm"
                else -> null
            }
            val ext = if (mime == "video/webm") "webm" else "mp4"
            ResolvedLink(muxed.content, MediaKind.VIDEO, mime, muxed.quality, title).let {
                items += it.copy(name = (title ?: "video") + "." + ext)
            }
        } else {
            // No muxed stream offered: fall back to the best audio so the link still yields a file.
            val audio = runCatching {
                info.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.maxByOrNull { it.bitrate }
            }.getOrNull()
            if (audio != null) {
                val mime = when (audio.format) {
                    org.schabi.newpipe.extractor.MediaFormat.M4A -> "audio/mp4"
                    org.schabi.newpipe.extractor.MediaFormat.WEBMA, org.schabi.newpipe.extractor.MediaFormat.WEBMA_OPUS -> "audio/webm"
                    else -> "audio/mpeg"
                }
                val ext = when (mime) { "audio/mp4" -> "m4a"; "audio/webm" -> "webm"; else -> "mp3" }
                items += ResolvedLink(audio.content, MediaKind.AUDIO, mime, audio.quality, (title ?: "audio") + "." + ext)
            }
        }
        return if (items.isEmpty()) null else ResolvedPost(title ?: "YouTube", items)
    }
}

/** Minimal OkHttp-backed downloader for NewPipeExtractor. */
private class NpDownloader : Downloader() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true).build()

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: NPRequest): Response {
        val b = Request.Builder().url(request.url())
        request.headers().forEach { (k, vs) -> vs.forEach { v -> b.addHeader(k, v) } }
        val data = request.dataToSend()
        val method = request.httpMethod()
        if (data != null && method != "GET" && method != "HEAD") {
            b.method(method, data.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
        } else {
            b.method(method, null)
        }
        try {
            client.newCall(b.build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.code == 429) throw ReCaptchaException("Rate limited", request.url())
                return Response(r.code, r.message, r.headers.toMultimap(), body, r.request.url.toString())
            }
        } catch (e: ReCaptchaException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e)
        }
    }
}
