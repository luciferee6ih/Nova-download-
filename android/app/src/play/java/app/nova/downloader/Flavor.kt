package app.nova.downloader

import android.content.Context
import app.nova.downloader.download.MediaToolkit

/** play flavor: no yt-dlp, no ffmpeg, no Spotify matching (Play policy). */
object Flavor {
    @Suppress("UNUSED_PARAMETER")
    fun toolkit(ctx: Context): MediaToolkit? = null
}
