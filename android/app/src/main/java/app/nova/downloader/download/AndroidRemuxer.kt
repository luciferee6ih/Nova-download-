package app.nova.downloader.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Remuxes with the platform's own MediaExtractor/MediaMuxer: samples are copied, never re-encoded,
 * so a 1 GB stream is rewritten in seconds and the picture is bit-identical.
 *
 * Handles both shapes Nova produces:
 *  - one joined HLS stream (MPEG-TS or fMP4) that already carries video and audio,
 *  - a DASH video file plus a separate DASH audio file, which become two tracks of one MP4.
 *
 * ffmpeg is deliberately not bundled: `ffmpeg-kit` and `mobile-ffmpeg` were retired in 2025 and are
 * gone from Maven Central, and a remux needs no codecs — only a container writer, which Android has
 * had since API 18. See docs/REMUX.md.
 */
class AndroidRemuxer : Remuxer {

    override suspend fun remux(inputs: List<File>, out: File): Remux.Container? = withContext(Dispatchers.IO) {
        val files = inputs.filter { it.exists() && it.length() > 0 }
        if (files.isEmpty()) return@withContext null
        val extractors = ArrayList<MediaExtractor>()
        var muxer: MediaMuxer? = null
        try {
            // Read every track of every input; decide the container from the codecs we found.
            data class Src(val ex: MediaExtractor, val track: Int, val format: MediaFormat)
            val sources = ArrayList<Src>()
            val codecs = ArrayList<String>()
            for (f in files) {
                val ex = MediaExtractor().apply { setDataSource(f.absolutePath) }
                extractors += ex
                for (i in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                    // One video and one audio track: extra renditions would confuse players.
                    if (sources.any { it.format.getString(MediaFormat.KEY_MIME)?.substringBefore('/') == mime.substringBefore('/') }) continue
                    sources += Src(ex, i, fmt)
                    codecs += mime
                }
            }
            if (sources.isEmpty()) return@withContext null
            val container = Remux.containerFor(codecs)
            val format = when (container) {
                Remux.Container.WEBM -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            out.delete()
            muxer = MediaMuxer(out.absolutePath, format)
            val trackMap = HashMap<Int, Int>()          // index in sources -> muxer track
            sources.forEachIndexed { i, s ->
                s.ex.selectTrack(s.track)
                trackMap[i] = muxer!!.addTrack(s.format)
            }
            // Rotation travels with the file when the source declared one.
            sources.firstOrNull { it.format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.let { v ->
                    val rot = runCatching { v.format.getInteger(MediaFormat.KEY_ROTATION) }.getOrNull()
                    if (rot != null && rot != 0) muxer!!.setOrientationHint(rot)
                }
            muxer!!.start()

            val bufSize = sources.maxOf { s ->
                runCatching { s.format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0).coerceAtLeast(1 shl 20)
            }
            val buffer = ByteBuffer.allocate(bufSize)
            val info = MediaCodec.BufferInfo()
            sources.forEachIndexed { i, s ->
                val track = trackMap[i]!!
                while (true) {
                    buffer.clear()
                    val size = s.ex.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = s.ex.sampleTime
                    info.flags = sampleFlags(s.ex.sampleFlags)
                    muxer!!.writeSampleData(track, buffer, info)
                    s.ex.advance()
                }
            }
            muxer!!.stop()
            container
        } catch (e: Exception) {
            // An exotic codec (or a broken stream) — the caller keeps the joined file instead.
            runCatching { out.delete() }
            null
        } finally {
            runCatching { muxer?.release() }
            extractors.forEach { runCatching { it.release() } }
        }
    }

    private fun sampleFlags(extractorFlags: Int): Int {
        var f = 0
        if (extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) f = f or MediaCodec.BUFFER_FLAG_KEY_FRAME
        if (Build.VERSION.SDK_INT >= 26 && extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
            f = f or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return f
    }
}
