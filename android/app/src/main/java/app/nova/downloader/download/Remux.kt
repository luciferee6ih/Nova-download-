package app.nova.downloader.download

import java.io.File

/**
 * Turning stream pieces into one ordinary video file.
 *
 * HLS gives MPEG-TS (or fMP4) segments, DASH often keeps video and audio apart. Nova joins the
 * segments and then **remuxes** them: the encoded samples are copied, unchanged, into a single MP4
 * (or WebM when the codecs are VP8/VP9/Opus), with video and audio as tracks of one file. Nothing is
 * re-encoded, so it is fast and lossless, and the result plays in any player.
 *
 * The decision-making is pure Kotlin and unit tested here; the actual copy is done by [Remuxer],
 * implemented on the device with MediaExtractor/MediaMuxer.
 */
object Remux {

    enum class Container(val ext: String, val mime: String) {
        MP4("mp4", "video/mp4"),
        WEBM("webm", "video/webm"),
        M4A("m4a", "audio/mp4"),
    }

    private val mp4Video = listOf("avc", "h264", "hev", "h265", "mp4v", "av01", "av1")
    private val webmVideo = listOf("vp8", "vp9", "vp09", "vp08")
    private val mp4Audio = listOf("mp4a", "aac", "mp3", "ac-3", "ec-3", "alac")
    private val webmAudio = listOf("opus", "vorbis")

    /** Which container can hold these codecs without re-encoding. */
    fun containerFor(codecs: List<String>): Container {
        val c = codecs.map { it.lowercase() }
        val video = c.filter { it.startsWith("video/") || mp4Video.any { v -> it.contains(v) } || webmVideo.any { v -> it.contains(v) } }
        val hasWebmVideo = c.any { s -> webmVideo.any { s.contains(it) } }
        val hasWebmAudio = c.any { s -> webmAudio.any { s.contains(it) } }
        val hasMp4Video = c.any { s -> mp4Video.any { s.contains(it) } }
        return when {
            hasWebmVideo || (hasWebmAudio && !hasMp4Video) -> Container.WEBM
            video.isEmpty() && c.isNotEmpty() -> Container.M4A    // audio-only stream
            else -> Container.MP4
        }
    }

    /** "clip.ts" → "clip.mp4". Keeps the owner's own name, only the container changes. */
    fun outputName(name: String, container: Container): String {
        val base = name.substringBeforeLast('.', name).ifBlank { "video" }
        return "$base.${container.ext}"
    }

    /** True when the file still looks like stream pieces rather than a finished video. */
    fun looksFragmented(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("ts", "m3u8", "m4s", "mpd", "cmfv", "cmfa", "part")
    }

    data class Result(val file: File, val name: String, val mime: String, val remuxed: Boolean)

    /**
     * What the engine should publish. When [ok] is false (an exotic codec MediaMuxer refuses) the
     * joined stream is still published, under its own extension, rather than lost.
     */
    fun result(joined: File, remuxedFile: File?, name: String, container: Container): Result =
        if (remuxedFile != null && remuxedFile.exists() && remuxedFile.length() > 0) {
            Result(remuxedFile, outputName(name, container), container.mime, true)
        } else {
            Result(joined, name, Names.mimeOf(name), false)
        }
}

/** Copies the samples of [inputs] into one container at [out]. Implemented on Android by MediaMuxer. */
interface Remuxer {
    /**
     * @param inputs one joined stream, or a video file plus an audio file (DASH).
     * @return the container actually written, or null when the device could not remux these codecs.
     */
    suspend fun remux(inputs: List<File>, out: File): Remux.Container?
}
