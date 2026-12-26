package app.nova.downloader

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nova.downloader.browser.AdBlocker
import app.nova.downloader.browser.BrowserHost
import app.nova.downloader.browser.FoundMedia
import app.nova.downloader.browser.LinkExtractor
import app.nova.downloader.browser.LinkResolver
import app.nova.downloader.browser.LinkRouter
import app.nova.downloader.browser.ExternalFailure
import app.nova.downloader.browser.FormatChoice
import app.nova.downloader.browser.Spotify
import app.nova.downloader.browser.YouTubeBridge
import app.nova.downloader.download.Backends
import app.nova.downloader.browser.MediaClassifier
import app.nova.downloader.browser.TabsController
import app.nova.downloader.data.AppSettings
import app.nova.downloader.data.BackupBookmark
import app.nova.downloader.data.BackupCodec
import app.nova.downloader.data.BackupDownload
import app.nova.downloader.data.BackupFile
import app.nova.downloader.data.BackupHistory
import app.nova.downloader.data.Bookmark
import app.nova.downloader.data.HistoryItem
import app.nova.downloader.data.PlayPosition
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.Fmt
import app.nova.downloader.download.DTask
import app.nova.downloader.download.MediaKind
import app.nova.downloader.download.Names
import app.nova.downloader.download.NewDownload
import app.nova.downloader.download.kindFromMime
import app.nova.downloader.schedule.Scheduler
import app.nova.downloader.ui.components.IslandItem
import app.nova.downloader.ui.components.IslandState
import app.nova.downloader.ui.components.SegUi
import app.nova.downloader.vault.VaultFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

@Immutable
data class DownloadUi(
    val id: String,
    val name: String,
    val url: String,
    val kind: MediaKind,
    val status: DStatus,
    val total: Long,
    val downloaded: Long,
    val speed: Long,
    val progress: Float,
    val segments: List<SegUi>,
    val connections: Int,
    val hls: Boolean,
    val hlsDone: Int,
    val hlsTotal: Int,
    val thumb: String?,
    val error: String?,
    val outputUri: String?,
    val scheduledAt: Long,
    val waitingWifi: Boolean,
    val wifiOnly: Boolean,
    val host: String,
    val createdAt: Long,
    val finishedAt: Long,
    val toVault: Boolean,
    val mime: String?,
    val retries: Int,
    /** Spotify/yt-dlp tasks: the source the audio was matched to. */
    val note: String? = null,
) {
    val etaSec: Long get() = if (speed > 0 && total > 0) (total - downloaded).coerceAtLeast(0) / speed else -1
}

fun DTask.toUi(speed: Long, waiting: Boolean): DownloadUi {
    val segs = if (!segmented && resumable && total > 0 && segments.size > 1) segments.map {
        SegUi(it.start.toFloat() / total, (it.end + 1).toFloat() / total, it.done.toFloat() / it.length.coerceAtLeast(1))
    } else emptyList()
    val localThumb = if (status == DStatus.DONE && (kind == MediaKind.VIDEO || kind == MediaKind.IMAGE)) outputUri?.let { if (it.startsWith("/")) "file://$it" else it } else null
    return DownloadUi(
        id, fileName, url, kind, status, total, downloaded, if (status == DStatus.RUNNING) speed else 0, progress, segs,
        connections = if (segmented) 0 else segments.size.coerceAtLeast(1), hls = isHls, hlsDone = hlsDone, hlsTotal = hlsTotal,
        thumb = thumb ?: localThumb, error = error, outputUri = outputUri, scheduledAt = scheduledAt, waitingWifi = waiting,
        wifiOnly = wifiOnly, host = AdBlocker.hostOf(url).orEmpty().removePrefix("www."), createdAt = createdAt, finishedAt = finishedAt,
        toVault = toVault, mime = mime, retries = retries, note = extra["source"],
    )
}

sealed interface Screen {
    data object Home : Screen
    data object Browser : Screen
    data object Downloads : Screen
    data object Settings : Screen
    data object Tabs : Screen
    data object Vault : Screen
    data object Library : Screen
    data object Licenses : Screen
    data object Privacy : Screen
    data class Player(val src: PlaySource) : Screen
}

@Immutable
data class PlaySource(val uri: String, val title: String, val key: String, val kind: MediaKind, val thumb: String?, val sharedKey: String?)

sealed interface Effect {
    data class Toast(val res: Int, val arg: String? = null) : Effect
    data class ToastText(val text: String) : Effect
    data class OpenExternal(val uri: Uri, val mime: String?) : Effect
    data class Share(val uri: Uri, val mime: String?) : Effect
    data class Intent_(val intent: Intent) : Effect
    data object Authenticate : Effect
    data object RequestStoragePermission : Effect
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    companion object { const val ISLAND_FLASH_MS = 5_000L }

    val g = app.graph
    val settings: StateFlow<AppSettings> = g.settings.state

    private val _effects = MutableSharedFlow<Effect>(extraBufferCapacity = 8)
    val effects: SharedFlow<Effect> = _effects.asSharedFlow()
    private fun emit(e: Effect) { _effects.tryEmit(e) }

    // ------------------------------------------------------------------ battery optimisation
    /** One-time explanation sheet shown when the first download starts and Nova is still battery-optimised. */
    val batterySheet = MutableStateFlow(false)
    private val _batteryExempt = MutableStateFlow(Battery.isExempt(app))
    val batteryExempt: StateFlow<Boolean> = _batteryExempt.asStateFlow()
    fun refreshBattery() { _batteryExempt.value = Battery.isExempt(getApplication()) }
    fun openBatterySettings() { batterySheet.value = false; Battery.markAsked(getApplication()); Battery.open(getApplication()) }
    fun dismissBatterySheet() { batterySheet.value = false; Battery.markAsked(getApplication()) }

    init {
        viewModelScope.launch {
            g.engine.tasks.map { m -> m.values.any { it.status.isActive } }.distinctUntilChanged().collect { active ->
                val ctx = getApplication<Application>()
                if (Battery.shouldAsk(active, Battery.isExempt(ctx), Battery.asked(ctx))) {
                    Battery.markAsked(ctx)
                    batterySheet.value = true
                }
            }
        }
    }

    // ------------------------------------------------------------------ navigation
    private val _stack = MutableStateFlow<List<Screen>>(listOf(Screen.Home))
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()
    fun go(s: Screen) {
        val root = s == Screen.Home || s == Screen.Browser || s == Screen.Downloads || s == Screen.Settings
        _stack.value = if (root) listOf(s) else _stack.value + s
        if (s != Screen.Browser) tabs.current.value?.let { tabs.captureThumb(it) }
    }
    fun back(): Boolean {
        if (island.value.expanded) { setIslandExpanded(false); return true }
        if (_picker.value != null) { dismissPicker(); return true }
        if (_spotify.value != null) { dismissSpotify(); return true }
        if (mediaSheet.value || imagePicker.value) { mediaSheet.value = false; imagePicker.value = false; return true }
        val st = _stack.value
        if (st.lastOrNull() == Screen.Browser) { tabs.current.value?.let { if (tabs.back(it)) return true } }
        if (st.size > 1) { _stack.value = st.dropLast(1); return true }
        if (st.first() != Screen.Home) { _stack.value = listOf(Screen.Home); return true }
        return false
    }

    // ------------------------------------------------------------------ browser
    val tabs = TabsController(app, object : BrowserHost {
        override val settings: AppSettings get() = this@AppViewModel.settings.value
        override val adBlocker: AdBlocker get() = g.adBlocker
        override fun onAdBlocked() = g.adStats.hit()
        override fun onVisited(url: String, title: String) {
            viewModelScope.launch(Dispatchers.IO) {
                val lib = g.db.library()
                lib.dropRecent(url, System.currentTimeMillis() - 60_000)
                lib.addHistory(HistoryItem(url = url, title = title))
            }
        }
        override fun onDownloadRequested(url: String, userAgent: String?, contentDisposition: String?, mime: String?, length: Long, referer: String?) {
            val name = Names.guess(url, contentDisposition, mime?.takeIf { it.isNotBlank() })
            enqueue(NewDownload(url, fileName = name, mime = mime, referer = referer, userAgent = userAgent, cookies = cookiesFor(url)))
        }
        override fun openExternal(intent: Intent): Boolean { emit(Effect.Intent_(intent)); return true }
    }, viewModelScope, g.http)

    val mediaSheet = MutableStateFlow(false)
    val imagePicker = MutableStateFlow(false)
    private val _queued = MutableStateFlow<Set<String>>(emptySet())
    val queuedMedia: StateFlow<Set<String>> = _queued.asStateFlow()

    private fun ensureTab(): String = tabs.current.value ?: tabs.newTab()

    fun search(input: String) {
        if (input.isBlank()) return
        val id = ensureTab()
        tabs.load(id, input)
        go(Screen.Browser)
    }

    fun openUrl(url: String, newTab: Boolean = false, incognito: Boolean = false) {
        if (newTab || tabs.current.value == null) tabs.newTab(url, incognito) else tabs.load(tabs.current.value!!, url)
        go(Screen.Browser)
    }

    fun newTab(incognito: Boolean) { tabs.newTab(null, incognito); go(Screen.Browser) }

    private fun cookiesFor(url: String) = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    private fun ua() = runCatching { WebSettings.getDefaultUserAgent(getApplication()) }.getOrNull()

    fun downloadMedia(m: FoundMedia, toVault: Boolean = false) {
        val s = settings.value
        val title = m.title?.takeIf { it.isNotBlank() && m.kind != MediaKind.IMAGE }
        val base = Names.fromUrl(m.url) ?: "media"
        val name = when {
            m.isHls -> Names.sanitize(title ?: base.substringBeforeLast('.')) + ".ts"
            title != null && Names.extOf(m.mime) != null -> Names.sanitize(title) + "." + Names.extOf(m.mime)
            else -> Names.ensureExt(Names.sanitize(base), m.mime)
        }
        enqueue(NewDownload(
            url = m.url, fileName = name, mime = m.mime, referer = m.pageUrl, userAgent = ua(), cookies = cookiesFor(m.url),
            thumb = m.thumb ?: if (m.kind == MediaKind.IMAGE) m.url else null, quality = if (s.bestQuality) null else m.variants.lastOrNull(),
            kind = m.kind, isHls = m.isHls, isDash = m.isDash, toVault = toVault,
        ))
        _queued.update { it + MediaClassifier.dedupeKey(m.url) }
    }

    fun downloadImages(list: List<FoundMedia>, toVault: Boolean) {
        list.forEach { downloadMedia(it, toVault) }
        imagePicker.value = false
        emit(Effect.Toast(R.string.added_n, list.size.toString()))
    }

    /** What the "new download" sheet shows while a link is being resolved. */
    enum class ResolveState { IDLE, WORKING, FAILED }

    private val _resolving = MutableStateFlow(ResolveState.IDLE)
    val resolving: StateFlow<ResolveState> = _resolving.asStateFlow()
    fun clearResolve() { _resolving.value = ResolveState.IDLE }

    fun enqueue(req: NewDownload): String {
        val id = g.engine.enqueue(req)
        if (req.scheduledAt > System.currentTimeMillis()) Scheduler.schedule(getApplication(), id, req.scheduledAt, req.wifiOnly)
        else DownloadService.start(getApplication())
        emit(Effect.Toast(if (req.scheduledAt > 0) R.string.scheduled_ok else R.string.added_to_queue))
        return id
    }

    /**
     * "New download" from a pasted link: direct files go straight to the engine; page links go
     * through [LinkRouter]'s plan (foss: NewPipe → yt-dlp format sheet, Spotify sheet; both
     * flavors: built-in extractors). If nothing can be extracted the link is queued as-is.
     */
    fun enqueueLink(req: NewDownload) = routeLink(req.url.trim(), req, browserFallback = false)

    /** Clipboard / shared link: same routing; when nothing can be extracted the page opens in the browser. */
    fun quickDownload(url: String) {
        clipboardDismissed.value = url
        if (MediaClassifier.classify(url) != null) {
            enqueue(NewDownload(url, userAgent = ua(), cookies = cookiesFor(url)))
            return
        }
        routeLink(url.trim(), NewDownload(url), browserFallback = true)
    }

    // ------------------------------------------------------------------ link routing / format sheet

    private val toolkit get() = g.toolkit
    private fun caps() = LinkRouter.Caps(youtube = YouTubeBridge.available, ytdl = toolkit != null)

    private val _picker = MutableStateFlow<PickerUi?>(null)
    val picker: StateFlow<PickerUi?> = _picker.asStateFlow()
    private val _spotify = MutableStateFlow<SpotifyUi?>(null)
    val spotify: StateFlow<SpotifyUi?> = _spotify.asStateFlow()
    private var pickerReq: NewDownload? = null
    private var routeJob: kotlinx.coroutines.Job? = null

    fun dismissPicker() { routeJob?.cancel(); _picker.value = null; _resolving.value = ResolveState.IDLE }
    fun dismissSpotify() { _spotify.value = null }

    private fun routeLink(url: String, req: NewDownload, browserFallback: Boolean) {
        when (val plan = LinkRouter.plan(url, caps())) {
            LinkRouter.Plan.Invalid -> emit(Effect.Toast(R.string.link_not_resolved))
            LinkRouter.Plan.BlockedYouTube -> { emit(Effect.Toast(R.string.youtube_play_blocked)); if (browserFallback) openUrl(url, newTab = true) }
            is LinkRouter.Plan.Try -> {
                if (plan.steps == listOf(LinkRouter.Step.DIRECT)) {
                    // A direct file link starts at once; nothing opens the browser.
                    enqueue(req.copy(userAgent = req.userAgent ?: ua(), cookies = req.cookies ?: cookiesFor(url)))
                    return
                }
                routeJob?.cancel()
                routeJob = viewModelScope.launch { runPlan(plan.steps, url, req, browserFallback) }
            }
        }
    }

    private suspend fun runPlan(steps: List<LinkRouter.Step>, url: String, req: NewDownload, browserFallback: Boolean) {
        _resolving.value = ResolveState.WORKING
        pickerReq = req
        var lastError: String? = null
        val sheet = steps.first() == LinkRouter.Step.YTDLP || steps.first() == LinkRouter.Step.NEWPIPE || steps.first() == LinkRouter.Step.SPOTIFY
        if (sheet) _picker.value = PickerUi(url = url, title = LinkResolver.host(url), loading = true, spotify = steps.first() == LinkRouter.Step.SPOTIFY)
        try {
            for (step in steps) {
                when (step) {
                    LinkRouter.Step.DIRECT -> { enqueue(req); return }
                    LinkRouter.Step.SPOTIFY -> {
                        val tk = toolkit ?: continue
                        try {
                            val col = withContext(Dispatchers.IO) { tk.spotify(url) }
                            _picker.value = null
                            _spotify.value = SpotifyUi(col, tk.spotifyFormat)
                        } catch (e: ExternalFailure) {
                            _picker.value = null
                            emit(Effect.ToastText(e.message.orEmpty()))
                        }
                        return
                    }
                    LinkRouter.Step.NEWPIPE -> {
                        val res = withContext(Dispatchers.IO) { YouTubeBridge.resolve(url) }
                        if (res != null && res.items.isNotEmpty()) {
                            _picker.value = PickerUi(
                                url = url, title = res.title, source = "NewPipe", choices = res.items.mapIndexed { i, m -> m.toChoice(i) },
                                canLoadMore = toolkit != null,
                            )
                            return
                        }
                    }
                    LinkRouter.Step.YTDLP -> {
                        val tk = toolkit ?: continue
                        try {
                            val info = withContext(Dispatchers.IO) { tk.info(url, cookiesFor(url)) }
                            _picker.value = PickerUi.of(url, info)
                            return
                        } catch (e: ExternalFailure) {
                            lastError = e.message
                            if (LinkRouter.stopsChain(e.kind)) { _picker.value = null; emit(Effect.ToastText(e.message.orEmpty())); return }
                        }
                    }
                    LinkRouter.Step.BUILTIN -> {
                        val res = withContext(Dispatchers.IO) { runCatching { LinkResolver.resolve(url, cookiesFor(url)) }.getOrNull() }
                        if (res != null && res.items.isNotEmpty()) {
                            _picker.value = null
                            res.items.forEach { m ->
                                enqueue(req.copy(
                                    url = m.url, fileName = m.name ?: req.fileName, mime = m.mime ?: req.mime, quality = m.quality,
                                    kind = m.kind, referer = url, userAgent = ua(), cookies = cookiesFor(m.url),
                                    isHls = m.mime?.contains("mpegurl") == true || m.url.substringBefore('?').endsWith(".m3u8"),
                                ))
                            }
                            if (res.items.size > 1) emit(Effect.Toast(R.string.link_added_n, res.items.size.toString()))
                            return
                        }
                    }
                    LinkRouter.Step.BROWSER -> {
                        _picker.value = null
                        lastError?.let { emit(Effect.ToastText(it)) }
                        if (browserFallback) openUrl(url, newTab = true)
                        else {
                            // Nothing could be extracted: queue the link itself rather than silently doing nothing.
                            _resolving.value = ResolveState.FAILED
                            enqueue(req.copy(userAgent = ua(), cookies = cookiesFor(url)))
                            if (lastError == null) emit(Effect.Toast(R.string.link_not_resolved))
                        }
                        return
                    }
                }
            }
            // Plan ran out (e.g. yt-dlp only, and it failed).
            _picker.value = null
            emit(lastError?.let { Effect.ToastText(it) } ?: Effect.Toast(R.string.link_not_resolved))
        } finally {
            if (_resolving.value == ResolveState.WORKING) _resolving.value = ResolveState.IDLE
        }
    }

    private fun app.nova.downloader.browser.ResolvedLink.toChoice(i: Int) = FormatChoice(
        id = "np$i", kind = kind,
        label = listOfNotNull(quality, (name?.substringAfterLast('.', "") ?: Names.extOf(mime))?.uppercase()).joinToString(" · ").ifBlank { kind.name },
        ext = name?.substringAfterLast('.', "") ?: Names.extOf(mime) ?: "mp4", directUrl = url, mime = mime, best = i == 0,
        note = name,
    )

    /** "All qualities": replace the NewPipe list with yt-dlp's full format list. */
    fun pickerLoadMore() {
        val p = _picker.value ?: return
        val tk = toolkit ?: return
        _picker.value = p.copy(loadingMore = true)
        routeJob = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { tk.info(p.url, cookiesFor(p.url)) }
                _picker.value = PickerUi.of(p.url, info)
            } catch (e: ExternalFailure) {
                _picker.value = _picker.value?.copy(loadingMore = false, canLoadMore = false)
                emit(Effect.ToastText(e.message.orEmpty()))
            }
        }
    }

    fun pickFormat(c: FormatChoice) {
        val p = _picker.value ?: return
        val base = pickerReq ?: NewDownload(p.url)
        _picker.value = null
        if (c.directUrl != null) {
            enqueue(base.copy(
                url = c.directUrl, fileName = c.note ?: (Names.sanitize(p.title) + "." + c.ext), mime = c.mime, quality = c.label,
                kind = c.kind, referer = p.url, userAgent = ua(), cookies = cookiesFor(c.directUrl), thumb = p.thumb,
            ))
            return
        }
        fun task(url: String, title: String?) = base.copy(
            url = url, fileName = Names.sanitize(base.fileName?.substringBeforeLast('.') ?: title ?: p.title).take(120) + "." + c.ext,
            kind = c.kind, quality = c.label, thumb = p.thumb, cookies = cookiesFor(url), userAgent = ua(), referer = null, mime = null,
            backend = Backends.YTDLP, format = c.format, extra = c.audioConvert?.let { mapOf("audio" to it) } ?: emptyMap(),
        )
        if (p.entries.isNotEmpty()) {
            p.entries.forEach { e -> g.engine.enqueue(task(e.url, e.title)) }
            DownloadService.start(getApplication())
            emit(Effect.Toast(R.string.link_added_n, p.entries.size.toString()))
        } else enqueue(task(p.url, p.title))
    }

    fun setSpotifyFormat(f: String) {
        toolkit?.spotifyFormat = f
        _spotify.update { it?.copy(format = f) }
        refreshYtdlUi()
    }

    /** Spotify track/album/playlist: one matched-audio task per track. */
    fun downloadSpotify() {
        val sp = _spotify.value ?: return
        _spotify.value = null
        val base = pickerReq ?: NewDownload(sp.collection.ref.openUrl)
        val fmt = sp.format
        sp.collection.tracks.forEach { t ->
            val extra = buildMap {
                put("audio", fmt)
                put("sp_title", t.title)
                put("sp_artists", t.artists.joinToString("\u001F"))
                t.id?.let { put("sp_id", it) }
                t.album?.let { put("sp_album", it) }
                if (t.durationMs > 0) put("sp_duration", t.durationMs.toString())
                (t.cover ?: sp.collection.cover.takeIf { sp.collection.ref.type != Spotify.Type.PLAYLIST })?.let { put("sp_cover", it) }
            }
            g.engine.enqueue(base.copy(
                url = t.id?.let { "https://open.spotify.com/track/$it" } ?: sp.collection.ref.openUrl,
                fileName = Names.sanitize(Spotify.fileName(t, fmt)), kind = MediaKind.AUDIO, quality = "Spotify → YouTube Music",
                thumb = t.cover ?: sp.collection.cover, backend = Backends.SPOTIFY, extra = extra, referer = null, mime = null,
            ))
        }
        DownloadService.start(getApplication())
        val n = sp.collection.tracks.size
        emit(if (n > 1) Effect.Toast(R.string.link_added_n, n.toString()) else Effect.Toast(R.string.added_to_queue))
    }

    // ------------------------------------------------------------------ yt-dlp settings (foss)

    private val _ytdlUi = MutableStateFlow(toolkit?.let { YtdlSettingsUi(it.version(), false, it.autoUpdate, it.spotifyFormat, it.lastUpdateCheck()) })
    val ytdlUi: StateFlow<YtdlSettingsUi?> = _ytdlUi.asStateFlow()

    fun refreshYtdlUi() { toolkit?.let { tk -> _ytdlUi.value = YtdlSettingsUi(tk.version(), _ytdlUi.value?.updating == true, tk.autoUpdate, tk.spotifyFormat, tk.lastUpdateCheck()) } }

    fun updateYtdl() {
        val tk = toolkit ?: return
        if (_ytdlUi.value?.updating == true) return
        _ytdlUi.update { it?.copy(updating = true) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { tk.update() } }
            _ytdlUi.update { it?.copy(updating = false) }
            refreshYtdlUi()
            r.onSuccess { v -> emit(if (v != null) Effect.Toast(R.string.ytdl_updated, v) else Effect.Toast(R.string.ytdl_uptodate)) }
                .onFailure { e -> emit(Effect.ToastText((e as? ExternalFailure)?.message ?: getApplication<Application>().getString(R.string.ytdl_err_network))) }
        }
    }

    fun setYtdlAutoUpdate(v: Boolean) { toolkit?.autoUpdate = v; refreshYtdlUi() }

    // ------------------------------------------------------------------ shortcuts (speed dial)

    /** Adds a shortcut and fetches the site's own icon in the background. */
    fun addShortcut(name: String, rawUrl: String) {
        val url = app.nova.downloader.browser.TabsController.toUrl(rawUrl, settings.value)
        val sc = app.nova.downloader.data.Shortcut(name, url)
        updateSettings { it.copy(shortcuts = it.shortcuts + sc) }
        viewModelScope.launch {
            val path = runCatching { app.nova.downloader.browser.SiteIcons.fetch(getApplication(), g.http, url) }.getOrNull() ?: return@launch
            updateSettings { s -> s.copy(shortcuts = s.shortcuts.map { if (it.url == url) it.copy(icon = path) else it }) }
        }
    }

    /** Re-fetches icons for shortcuts that have none (after a restore, or when a site changed its icon). */
    fun refreshShortcutIcons() = viewModelScope.launch {
        settings.value.shortcuts.filter { it.icon == null || !java.io.File(it.icon).exists() }.forEach { sc ->
            val path = runCatching { app.nova.downloader.browser.SiteIcons.fetch(getApplication(), g.http, sc.url) }.getOrNull() ?: return@forEach
            updateSettings { s -> s.copy(shortcuts = s.shortcuts.map { if (it.url == sc.url) it.copy(icon = path) else it }) }
        }
    }

    // ------------------------------------------------------------------ privacy routing

    /** Browser toolbar toggle: turns the configured proxy on and off. */
    fun togglePrivacy() {
        val s = settings.value
        val on = s.proxyMode != "OFF"
        if (!on && (s.proxyHost.isBlank() || s.proxyPort !in 1..65535)) { emit(Effect.Toast(R.string.proxy_needs_setup)); return }
        updateSettings { it.copy(proxyMode = if (on) "OFF" else (if (it.proxyMode == "OFF") "SOCKS5" else it.proxyMode)) }
    }

    /** Applies a download behaviour preset (battery / balanced / turbo). */
    fun applyPreset(p: app.nova.downloader.data.DownloadPreset) = updateSettings {
        if (p == app.nova.downloader.data.DownloadPreset.CUSTOM) it.copy(preset = p)
        else it.copy(preset = p, maxParallel = p.parallel, connections = p.connections)
    }

    // ------------------------------------------------------------------ clipboard
    private val _clipboard = MutableStateFlow<String?>(null)
    val clipboardDismissed = MutableStateFlow<String?>(null)
    val clipboard: StateFlow<String?> = combine(_clipboard, clipboardDismissed, settings) { c, d, s -> c.takeIf { s.clipboardWatch && it != d } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun onClipboard(text: String?) { _clipboard.value = LinkExtractor.first(text) }

    // ------------------------------------------------------------------ downloads
    val downloads: StateFlow<List<DownloadUi>> = combine(g.engine.tasks, g.engine.speeds, g.engine.waitingWifi) { t, s, w ->
        t.values.sortedByDescending { it.createdAt }.map { it.toUi(s[it.id] ?: 0, it.id in w) }
    }.sample(250).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val totalSpeed: StateFlow<Long> = g.engine.speeds.map { it.values.sum() }.sample(250).stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val _history = MutableStateFlow(List(24) { 0L })
    /** Total speed sampled each second, newest last (24 bars). */
    val speedHistory: StateFlow<List<Long>> = _history.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                val v = totalSpeed.value
                if (v > 0 || _history.value.any { it > 0 }) _history.update { (it + v).takeLast(24) }
            }
        }
    }

    fun todayBytes(list: List<DownloadUi>): Long {
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        return list.filter { (it.finishedAt >= c) || (it.status != DStatus.DONE && it.createdAt >= c) }.sumOf { if (it.status == DStatus.DONE) it.total.coerceAtLeast(0) else it.downloaded }
    }

    fun pause(id: String) = g.engine.pause(id)
    fun resume(id: String) { g.engine.resume(id); DownloadService.start(getApplication()) }
    fun pauseAll() = g.engine.pauseAll()
    fun resumeAll() { g.engine.resumeAll(); DownloadService.start(getApplication()) }
    fun rename(id: String, name: String) = g.engine.rename(id, name)
    fun setConnections(id: String, n: Int) = g.engine.setConnections(id, n)
    fun clearFinished() = g.engine.clearFinished()

    fun remove(id: String, deleteFile: Boolean) {
        val t = g.engine.task(id)
        Scheduler.cancel(getApplication(), id)
        g.engine.remove(id)
        if (deleteFile && t?.outputUri != null) viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val u = t.outputUri
                if (u.startsWith("/")) java.io.File(u).delete()
                else if (u.startsWith("file:")) java.io.File(Uri.parse(u).path!!).delete()
                else getApplication<Application>().contentResolver.delete(Uri.parse(u), null, null)
            }
            g.vault.refresh()
        }
    }

    fun schedule(id: String, at: Long, wifiOnly: Boolean) {
        g.engine.reschedule(id, at, wifiOnly)
        if (at > System.currentTimeMillis()) Scheduler.schedule(getApplication(), id, at, wifiOnly) else { Scheduler.cancel(getApplication(), id); DownloadService.start(getApplication()) }
    }

    fun contentUri(d: DownloadUi): Uri? {
        val u = d.outputUri ?: return null
        val ctx = getApplication<Application>()
        return when {
            u.startsWith("/") -> androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", java.io.File(u))
            u.startsWith("file:") -> runCatching { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", java.io.File(Uri.parse(u).path!!)) }.getOrNull()
            else -> Uri.parse(u)
        }
    }

    fun open(d: DownloadUi) {
        if (d.status != DStatus.DONE) return
        val uri = contentUri(d) ?: return
        if (d.kind == MediaKind.VIDEO || d.kind == MediaKind.AUDIO) go(Screen.Player(PlaySource(uri.toString(), d.name, d.id, d.kind, d.thumb, "thumb-${d.id}")))
        else emit(Effect.OpenExternal(uri, d.mime ?: Names.mimeOf(d.name)))
    }

    fun share(d: DownloadUi) { contentUri(d)?.let { emit(Effect.Share(it, d.mime ?: Names.mimeOf(d.name))) } }

    fun moveToVault(d: DownloadUi) {
        val uri = d.outputUri ?: return
        viewModelScope.launch {
            runCatching {
                val src = if (uri.startsWith("/")) Uri.fromFile(java.io.File(uri)) else Uri.parse(uri)
                val f = g.vault.importUri(src, d.name, deleteOriginal = true)
                g.engine.remove(d.id)
                f
            }.onSuccess { emit(Effect.Toast(R.string.moved_to_vault)) }.onFailure { emit(Effect.Toast(R.string.error_generic, it.message)) }
        }
    }

    // ------------------------------------------------------------------ island
    private val _islandExpanded = MutableStateFlow(false)
    fun setIslandExpanded(v: Boolean) { _islandExpanded.value = v }

    /** Ticks while the island shows a timed state (done / failed), so it clears itself. */
    private val _islandTick = MutableStateFlow(0L)
    private val _lastFailed = MutableStateFlow<Pair<String, Long>?>(null)
    private val _lastDone = MutableStateFlow<Pair<String, Long>?>(null)

    init {
        // Watch transitions so the island can announce a finished or failed download.
        viewModelScope.launch {
            var known = emptyMap<String, DStatus>()
            downloads.collect { list ->
                list.forEach { d ->
                    val before = known[d.id]
                    if (before != d.status) {
                        when (d.status) {
                            DStatus.DONE -> if (before != null) _lastDone.value = d.name to System.currentTimeMillis()
                            DStatus.FAILED -> _lastFailed.value = d.name to System.currentTimeMillis()
                            else -> Unit
                        }
                    }
                }
                known = list.associate { it.id to it.status }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                val now = System.currentTimeMillis()
                if (_lastDone.value?.let { now - it.second > ISLAND_FLASH_MS } == true) _lastDone.value = null
                if (_lastFailed.value?.let { now - it.second > ISLAND_FLASH_MS } == true) _lastFailed.value = null
                _islandTick.value = now
            }
        }
    }

    private val islandSources = combine(tabs.current, _stack, mediaSheet) { c, s, m -> Triple(c, s, m) }
    private val islandFlashes = combine(_lastDone, _lastFailed, settings) { done, failed, s -> Triple(done, failed, s) }

    val island: StateFlow<IslandState> = combine(downloads, totalSpeed, _islandExpanded, tabs.tabs, islandSources, islandFlashes) { args ->
        @Suppress("UNCHECKED_CAST")
        val list = args[0] as List<DownloadUi>
        val speed = args[1] as Long
        val exp = args[2] as Boolean
        @Suppress("UNCHECKED_CAST")
        val tabList = args[3] as List<app.nova.downloader.browser.TabUi>
        @Suppress("UNCHECKED_CAST")
        val cs = args[4] as Triple<String?, List<Screen>, Boolean>
        @Suppress("UNCHECKED_CAST")
        val fl = args[5] as Triple<Pair<String, Long>?, Pair<String, Long>?, AppSettings>
        val s = fl.third
        val active = list.filter { it.status.isActive }
        val total = active.sumOf { it.total.coerceAtLeast(0) }
        val done = active.sumOf { it.downloaded }
        val onBrowser = cs.second.lastOrNull() == Screen.Browser
        val media = tabList.firstOrNull { it.id == cs.first }?.media.orEmpty()
        IslandState(
            activeCount = active.size, progress = if (total > 0) done.toFloat() / total else 0f,
            speed = Fmt.speed(speed), mediaCount = media.size,
            showMedia = onBrowser && media.isNotEmpty() && !cs.third, expanded = exp && active.isNotEmpty(),
            items = active.take(4).map { IslandItem(it.id, it.name, Fmt.speed(it.speed), it.progress.coerceAtLeast(0f), it.thumb, it.kind) },
            justDone = fl.first?.first, justFailed = fl.second?.first,
            privateRouting = s.proxyMode != "OFF" && s.proxyHost.isNotBlank(),
            style = s.islandStyle, align = s.islandAlign,
        )
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, IslandState())

    // ------------------------------------------------------------------ vault
    private val _vaultUnlocked = MutableStateFlow(false)
    val vaultUnlocked: StateFlow<Boolean> = _vaultUnlocked.asStateFlow()
    val vaultItems: StateFlow<List<VaultFile>> = g.vault.items
    fun requestUnlock() = emit(Effect.Authenticate)
    fun onAuthResult(ok: Boolean) { _vaultUnlocked.value = ok; if (ok) g.vault.refresh() }
    fun lockVault() { _vaultUnlocked.value = false }

    fun vaultUri(f: VaultFile): Uri {
        val ctx = getApplication<Application>()
        return androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", java.io.File(f.path))
    }
    fun openVault(f: VaultFile) {
        if (f.kind == MediaKind.VIDEO || f.kind == MediaKind.AUDIO) go(Screen.Player(PlaySource(vaultUri(f).toString(), f.name, "vault:" + f.name, f.kind, null, null)))
        else emit(Effect.OpenExternal(vaultUri(f), Names.mimeOf(f.name)))
    }
    fun exportVault(f: VaultFile) = viewModelScope.launch { runCatching { g.vault.export(f, settings.value.autoSort) }.onSuccess { emit(Effect.Toast(R.string.exported)) } }
    fun deleteVault(f: VaultFile) = viewModelScope.launch(Dispatchers.IO) { g.vault.delete(f) }
    fun importToVault(uri: Uri, name: String) = viewModelScope.launch { runCatching { g.vault.importUri(uri, name, deleteOriginal = false) }.onSuccess { emit(Effect.Toast(R.string.moved_to_vault)) } }

    // ------------------------------------------------------------------ library
    val bookmarks: StateFlow<List<Bookmark>> = g.db.library().bookmarks().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val history: StateFlow<List<HistoryItem>> = g.db.library().history().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    fun toggleBookmark(url: String, title: String) = viewModelScope.launch(Dispatchers.IO) {
        val lib = g.db.library()
        if (lib.bookmarksNow().any { it.url == url }) lib.removeBookmark(url) else lib.addBookmark(Bookmark(url, title.ifBlank { url }))
    }
    fun removeBookmark(url: String) = viewModelScope.launch(Dispatchers.IO) { g.db.library().removeBookmark(url) }
    fun removeHistory(id: Long) = viewModelScope.launch(Dispatchers.IO) { g.db.library().removeHistory(id) }
    fun clearHistory() = viewModelScope.launch(Dispatchers.IO) { g.db.library().clearHistory() }

    // ------------------------------------------------------------------ player positions
    suspend fun position(key: String): Long = withContext(Dispatchers.IO) { g.db.library().position(key)?.positionMs ?: 0 }
    fun savePosition(key: String, pos: Long, dur: Long) = viewModelScope.launch(Dispatchers.IO) {
        // Finished (last 3 s) restarts from the top next time.
        g.db.library().savePosition(PlayPosition(key, if (dur > 0 && pos > dur - 3_000) 0 else pos, dur))
    }

    // ------------------------------------------------------------------ settings + backup
    fun updateSettings(f: (AppSettings) -> AppSettings) { g.settings.update(f); viewModelScope.launch { delay(50); tabs.applySettings() } }
    fun adBlockedToday() = g.adStats.today()

    fun exportBackup(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val lib = g.db.library()
            val b = BackupFile(
                settings = settings.value,
                bookmarks = lib.bookmarksNow().map { BackupBookmark(it.url, it.title, it.createdAt) },
                history = lib.historyNow().map { BackupHistory(it.url, it.title, it.visitedAt) },
                downloads = g.engine.tasks.value.values.map { BackupDownload(it.url, it.fileName, it.referer, it.status == DStatus.DONE, it.scheduledAt, it.toVault) },
            )
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(BackupCodec.encode(b).toByteArray()) }
        }.onSuccess { emit(Effect.Toast(R.string.backup_saved)) }.onFailure { emit(Effect.Toast(R.string.error_generic, it.message)) }
    }

    fun importBackup(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val text = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val b = BackupCodec.decode(text)
            g.settings.update { b.settings }
            val lib = g.db.library()
            b.bookmarks.forEach { lib.addBookmark(Bookmark(it.url, it.title, it.createdAt)) }
            val known = lib.historyNow().map { it.url to it.visitedAt }.toSet()
            b.history.filter { (it.url to it.visitedAt) !in known }.forEach { lib.addHistory(HistoryItem(url = it.url, title = it.title, visitedAt = it.visitedAt)) }
            val existing = g.engine.tasks.value.values.map { it.url }.toSet()
            val pending = b.downloads.filter { !it.done && it.url !in existing }
            withContext(Dispatchers.Main) { pending.forEach { g.engine.enqueue(NewDownload(it.url, fileName = it.fileName, referer = it.referer, toVault = it.toVault)) } }
            pending.size
        }.onSuccess { emit(Effect.Toast(R.string.backup_restored, it.toString())) }.onFailure { emit(Effect.Toast(R.string.error_generic, it.message)) }
    }

    /** Share-to-Nova and "open with" links. */
    fun handleIncoming(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_SEND -> LinkExtractor.first(intent.getStringExtra(Intent.EXTRA_TEXT))?.let { quickDownload(it) }
            Intent.ACTION_VIEW -> intent.dataString?.let { u -> if (u.startsWith("http")) { if (kindFromMime(intent.type, u) != MediaKind.OTHER && MediaClassifier.classify(u, intent.type) != null) quickDownload(u) else openUrl(u, newTab = true) } }
        }
        when (val o = intent.getStringExtra(Notifs.EXTRA_OPEN)) {
            null -> Unit
            "downloads" -> go(Screen.Downloads)
            else -> if (o.startsWith("task:")) {
                go(Screen.Downloads)
                downloads.value.firstOrNull { it.id == o.removePrefix("task:") }?.let { open(it) }
            }
        }
    }
}
