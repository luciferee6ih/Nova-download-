package app.nova.downloader

import androidx.compose.runtime.Immutable
import app.nova.downloader.browser.FormatChoice
import app.nova.downloader.browser.Spotify
import app.nova.downloader.browser.YtdlEntry
import app.nova.downloader.browser.YtdlInfo

/** State of the format sheet opened for a pasted/shared page link. */
@Immutable
data class PickerUi(
    val url: String,
    val title: String,
    val thumb: String? = null,
    /** "yt-dlp · Instagram", "NewPipe", ... */
    val source: String? = null,
    val durationSec: Long = 0,
    val uploader: String? = null,
    val choices: List<FormatChoice> = emptyList(),
    val entries: List<YtdlEntry> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    /** The link is a Spotify link (loading state shows the Spotify wording). */
    val spotify: Boolean = false,
) {
    companion object {
        fun of(url: String, info: YtdlInfo) = PickerUi(
            url = info.pageUrl.ifBlank { url }, title = info.title, thumb = info.thumb,
            source = "yt-dlp" + (info.extractor?.let { " · $it" } ?: ""), durationSec = info.durationSec,
            uploader = info.uploader, choices = info.choices, entries = info.entries,
        )
    }
}

/** State of the Spotify sheet: public metadata + the audio format the owner wants. */
@Immutable
data class SpotifyUi(val collection: Spotify.Collection, val format: String)

/** yt-dlp row in Settings (foss). */
@Immutable
data class YtdlSettingsUi(val version: String?, val updating: Boolean, val autoUpdate: Boolean, val spotifyFormat: String, val lastCheck: Long)
