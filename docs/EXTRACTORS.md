# Platform extractors — what ships, what doesn't, and why

Nova turns a *post link* into a direct media URL and then downloads it with its own engine.

## Shipped in 1.3

| Platform | How | Flavor |
|---|---|---|
| YouTube | NewPipeExtractor (`com.github.TeamNewPipe.NewPipeExtractor`, GPL-3.0) | **foss only** — the Play build refuses YouTube links by policy |
| X / Twitter | `api.fxtwitter.com` JSON (photos + mp4 variants) | both |
| TikTok | `tikwm.com` JSON (HD mp4, photo carousels) | both |
| Instagram | embed page JSON (`video_versions`, `display_url`, carousels) | both |
| Reddit | `.json` listing (`reddit_video` fallback, galleries) | both |
| Facebook | page JSON (`browser_native_hd_url` / `hd_src` / `sd_src`) | both |
| Vimeo | `player.vimeo.com/video/<id>/config` progressive renditions, HLS fallback | both |
| SoundCloud | page hydration JSON → progressive transcoding | both |
| Pinterest | pin JSON (`v.pinimg.com` mp4, `orig` image) | both |
| imgur | post JSON (`i.imgur.com` media) | both |
| anything else | Open Graph / `<video>` / JSON-LD scrape, then the browser's own sniffer | both |

HLS (`.m3u8`, incl. AES-128) and self-contained DASH (`.mpd`) are handled by the engine itself.

## yt-dlp + ffmpeg (foss flavor, since 1.3.0-beta2)

`io.github.junkfood02.youtubedl-android:library` + `:ffmpeg` **0.18.1** (GPL-3.0 — compatible with
Nova's AGPL-3.0 per AGPLv3 §13; the bundled FFmpeg 7.1 is a `--enable-gpl --enable-version3` build,
GPL-3.0-or-later). Only `fossImplementation`; the play flavor's `Flavor.toolkit()` returns `null`.

* **Init**: `Graph.start()` → `YtdlToolkit.init()` on `Dispatchers.IO` (unpacks Python + ffmpeg on
  first run). Weekly auto-update check (`YoutubeDL.updateYoutubeDL`, STABLE channel) at init when
  enabled; Settings → Extractors → yt-dlp "Update now" runs it on demand.
* **Routing** (`browser/LinkRouter.kt`, unit tested): direct file → engine; YouTube → NewPipe fast
  path, then yt-dlp ("All qualities" row in the sheet); Spotify → Spotify flow; any other page →
  yt-dlp, then built-in extractors (photo posts), then the browser. Private / geo-blocked / DRM stop
  the chain with a clear message.
* **Format sheet**: `yt-dlp -J --flat-playlist --no-playlist` → `Ytdl.parseInfo()` → one row per
  video height (H.264/MP4 preferred, muxed preferred) + audio-only (original, MP3/M4A via ffmpeg).
  Playlists enqueue every entry with the chosen rule.
* **Download**: task with `backend = "ytdlp"` runs inside Nova's queue (`DownloadEngine.runExternal`),
  progress from a machine-readable `--progress-template`, video+audio merged with the bundled ffmpeg
  (`--merge-output-format mp4/mkv`), then the normal publish path (MediaStore, notification, island).
  Browser cookies for the host are written as a temporary Netscape cookies.txt (`--cookies`).
* **Packaging**: foss variants set `jniLibs.useLegacyPackaging = true` (Python/ffmpeg are executed from
  `nativeLibraryDir`). x86/x86_64 are excluded. arm64-v8a `.so` files are 16 KB-aligned;
  armeabi-v7a ones are 4 KB (irrelevant: 16 KB pages are 64-bit only). Inside the ffmpeg package five
  arm64 libs (`libwebp*.so`, `libsharpyuv.so`) are only 4 KB-aligned — a 16 KB-page device may fail to
  load ffmpeg until upstream rebuilds them.

## Spotify (foss flavor)

Spotify audio is DRM-protected and is **never** downloaded. `browser/Spotify.kt` (unit tested) reads the
public embed page (`open.spotify.com/embed/<type>/<id>`, `__NEXT_DATA__`) for title / artists / duration
/ cover / track list, and the track page's `og:description` for the album. Each track is matched on
YouTube Music (`music.youtube.com/search?q=…#songs`, then `ytsearch`) by duration + title + artist with
penalties for live/cover/remix versions; the matched audio is downloaded, converted to M4A or MP3 and
tagged (title, artist, album, album artist, cover, source comment) with ffmpeg (ID3v2.3 fallback for MP3).
The UI states that the audio comes from a matched YouTube source.

## Known limits

* DRM streams (Widevine/PlayReady, SAMPLE-AES) cannot be saved — by design, and no workaround exists.
* Live HLS/DASH are refused; only finished (VOD) streams are saved.
* Nova's own engine still refuses DASH with separate A/V representations it cannot mux; in the foss
  build such links go through yt-dlp + ffmpeg instead.
* Private or login-only posts only work when the browser session's cookies cover them.
* Third-party JSON endpoints (fxtwitter, tikwm) can disappear or rate-limit; platforms change their
  page shapes regularly, so extractors are expected to need maintenance.
