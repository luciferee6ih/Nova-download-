package app.nova.downloader

import android.content.Context
import app.nova.downloader.browser.YtdlToolkit
import app.nova.downloader.download.MediaToolkit

/** foss flavor: yt-dlp + ffmpeg toolkit (youtubedl-android, GPL-3.0). */
object Flavor {
    fun toolkit(ctx: Context): MediaToolkit? = YtdlToolkit.get(ctx)
}
