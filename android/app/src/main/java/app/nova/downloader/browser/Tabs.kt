package app.nova.downloader.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.nova.downloader.data.AppSettings
import app.nova.downloader.data.SiteRule
import app.nova.downloader.data.regionOf
import app.nova.downloader.download.Hls
import app.nova.downloader.download.MediaKind
import app.nova.downloader.download.Ranges
import app.nova.downloader.download.kindFromMime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.util.UUID

@Immutable
data class TabUi(
    val id: String,
    val url: String = "",
    val title: String = "",
    val incognito: Boolean = false,
    val progress: Int = 100,
    val canBack: Boolean = false,
    val canForward: Boolean = false,
    val media: List<FoundMedia> = emptyList(),
    val thumb: ImageBitmap? = null,
    val secure: Boolean = false,
    /** Set when the main frame failed to load; cleared on the next successful navigation. */
    val error: String? = null,
    val desktop: Boolean = false,
    val loading: Boolean = false,
    /** Find-in-page: current match and total, -1 when the bar is closed. */
    val findMatches: Int = -1,
    val findIndex: Int = 0,
)

/** What the controller needs from the rest of the app. */
interface BrowserHost {
    val settings: AppSettings
    val adBlocker: AdBlocker
    fun onAdBlocked()
    fun onVisited(url: String, title: String)
    fun onDownloadRequested(url: String, userAgent: String?, contentDisposition: String?, mime: String?, length: Long, referer: String?)
    fun openExternal(intent: Intent): Boolean
    /** Page asked for a file: the activity opens a picker and calls back (null = cancelled). */
    fun onFileChooser(accept: Array<String>, multiple: Boolean, callback: (Array<Uri>?) -> Unit): Boolean = false
}

/**
 * Owns the WebViews (one per tab), sniffs media from requests and the DOM, blocks ad hosts, applies
 * per-site rules, keeps the back/forward stack honest, follows single-page-app navigations so media
 * detection resets per page, and recovers a tab whose renderer was killed.
 *
 * Only [MAX_LIVE] WebViews stay alive; older tabs keep their serialized state and are rebuilt when
 * selected, which is what keeps a long session from running the renderer out of memory.
 */
class TabsController(private val app: Context, private val host: BrowserHost, private val scope: CoroutineScope, private val http: OkHttpClient) {
    private val _tabs = MutableStateFlow<List<TabUi>>(emptyList())
    val tabs: StateFlow<List<TabUi>> = _tabs.asStateFlow()
    private val _current = MutableStateFlow<String?>(null)
    val current: StateFlow<String?> = _current.asStateFlow()

    private val views = LinkedHashMap<String, WebView>()
    private val states = HashMap<String, Bundle>()
    private val collectors = HashMap<String, MediaCollector>()
    private val pendingLoads = HashMap<String, String>()
    /** Last URL each tab reported, so an SPA navigation can be told from a hash change. */
    private val lastPage = HashMap<String, String>()
    private val probeGate = Semaphore(3)
    private val probed = HashSet<String>()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val profilesSupported: Boolean by lazy { runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false) }

    fun tab(id: String?) = _tabs.value.firstOrNull { it.id == id }
    fun currentTab() = tab(_current.value)

    private fun upd(id: String, f: (TabUi) -> TabUi) = _tabs.update { l -> l.map { if (it.id == id) f(it) else it } }

    fun newTab(url: String? = null, incognito: Boolean = false, select: Boolean = true): String {
        val id = UUID.randomUUID().toString()
        _tabs.update { it + TabUi(id, url.orEmpty(), incognito = incognito, desktop = host.settings.desktopMode) }
        collectors[id] = MediaCollector()
        if (select) _current.value = id
        if (url != null) pendingLoads[id] = url
        return id
    }

    fun select(id: String) { if (tab(id) != null) _current.value = id }

    fun close(id: String) {
        val wasIncognito = tab(id)?.incognito == true
        destroyView(id)
        states.remove(id)
        collectors.remove(id)
        lastPage.remove(id)
        _tabs.update { l -> l.filterNot { it.id == id } }
        if (_current.value == id) _current.value = _tabs.value.lastOrNull()?.id
        if (wasIncognito && _tabs.value.none { it.incognito }) wipeIncognito()
    }

    fun closeAll(incognitoOnly: Boolean = false) = _tabs.value.filter { !incognitoOnly || it.incognito }.forEach { close(it.id) }

    private fun destroyView(id: String) {
        views.remove(id)?.let { v ->
            runCatching {
                v.stopLoading()
                v.loadUrl("about:blank")
                (v.parent as? android.view.ViewGroup)?.removeView(v)
                v.removeAllViews()
                v.destroy()
            }
        }
    }

    /** Frees the least recently used background tabs, keeping their scroll/history state. */
    private fun trimViews() {
        if (views.size <= MAX_LIVE) return
        val keep = _current.value
        val victims = views.keys.filter { it != keep }.take(views.size - MAX_LIVE)
        victims.forEach { id ->
            views[id]?.let { v -> Bundle().also { b -> runCatching { v.saveState(b) }; states[id] = b } }
            destroyView(id)
        }
    }

    private fun wipeIncognito() {
        if (profilesSupported) runCatching { ProfileStore.getInstance().deleteProfile(INCOGNITO) }
        else runCatching { WebStorage.getInstance().deleteAllData() }
    }

    /** The tab's WebView, created (or rebuilt from saved state) on first use. */
    fun webView(id: String, activity: Context): WebView {
        views[id]?.let { v ->
            (v.context as? MutableContextWrapper)?.baseContext = activity
            // Keep LRU order so trimming drops the least recently shown tab.
            views.remove(id); views[id] = v
            return v
        }
        val t = tab(id) ?: error("no tab $id")
        val v = WebView(MutableContextWrapper(activity))
        if (t.incognito && profilesSupported) runCatching { WebViewCompat.setProfile(v, INCOGNITO) }
        configure(v, t)
        views[id] = v
        trimViews()
        val saved = states.remove(id)
        if (saved != null && v.restoreState(saved) != null) return v
        val url = pendingLoads.remove(id) ?: t.url.takeIf { it.isNotBlank() }
        if (url != null) load(id, url)
        return v
    }

    fun hasView(id: String) = views.containsKey(id)

    fun acceptLanguage(s: AppSettings = host.settings): String {
        val r = regionOf(s.region)
        return "${r.lang}-${r.code},${r.lang};q=0.9,en;q=0.6"
    }

    fun load(id: String, input: String) {
        val url = toUrl(input, host.settings)
        val v = views[id]
        if (v == null) { pendingLoads[id] = url; upd(id) { it.copy(url = url) }; return }
        resetPage(id, url)
        upd(id) { it.copy(progress = 5, loading = true, error = null) }
        v.loadUrl(url, mapOf("Accept-Language" to acceptLanguage()))
    }

    /** Clears per-page state (media, find results) when a real navigation starts. */
    private fun resetPage(id: String, url: String) {
        collectors[id]?.clear()
        lastPage[id] = pageKey(url)
        synchronized(probed) { probed.clear() }
        upd(id) { it.copy(url = url, media = emptyList(), findMatches = -1, findIndex = 0) }
    }

    fun back(id: String): Boolean { val v = views[id] ?: return false; return if (v.canGoBack()) { v.goBack(); true } else false }
    fun forward(id: String) { views[id]?.takeIf { it.canGoForward() }?.goForward() }
    fun reload(id: String) { views[id]?.let { v -> resetPage(id, tab(id)?.url.orEmpty()); v.reload() } }
    fun stop(id: String) { views[id]?.stopLoading(); upd(id) { it.copy(loading = false, progress = 100) } }
    fun rescan(id: String) { views[id]?.evaluateJavascript(MediaScript.JS, null) }

    /** Desktop mode for one tab (the setting is the default for new tabs). */
    fun setDesktop(id: String, on: Boolean) {
        upd(id) { it.copy(desktop = on) }
        views[id]?.let { v -> tab(id)?.let { applyWebSettings(v.settings, it) }; v.reload() }
    }

    // ------------------------------------------------------------------ find in page

    fun find(id: String, query: String) {
        val v = views[id] ?: return
        if (query.isBlank()) { v.clearMatches(); upd(id) { it.copy(findMatches = -1, findIndex = 0) }; return }
        v.findAllAsync(query)
    }

    fun findNext(id: String, forward: Boolean) { views[id]?.findNext(forward) }

    fun closeFind(id: String) { views[id]?.clearMatches(); upd(id) { it.copy(findMatches = -1, findIndex = 0) } }

    fun applySettings() {
        views.forEach { (id, v) -> tab(id)?.let { applyWebSettings(v.settings, it) } }
    }

    /** Small preview of the page for the tabs grid (main thread, ⅓ scale). */
    fun captureThumb(id: String) {
        val v = views[id] ?: return
        if (v.width <= 0 || v.height <= 0) return
        runCatching {
            val scale = 0.3f
            val bmp = Bitmap.createBitmap((v.width * scale).toInt().coerceAtLeast(1), (v.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.RGB_565)
            val c = Canvas(bmp); c.scale(scale, scale); c.translate(-v.scrollX.toFloat(), -v.scrollY.toFloat()); v.draw(c)
            upd(id) { it.copy(thumb = bmp.asImageBitmap()) }
        }
    }

    private fun ruleFor(url: String): SiteRule? = host.settings.ruleFor(AdBlocker.hostOf(url).orEmpty())

    private fun applyWebSettings(s: WebSettings, t: TabUi) {
        val st = host.settings
        val rule = ruleFor(t.url)
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = !(rule?.blockPopups ?: st.blockPopups)
        s.cacheMode = if (t.incognito && !profilesSupported) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.setGeolocationEnabled(false)
        s.allowFileAccess = false
        s.allowContentAccess = false
        @Suppress("DEPRECATION")
        s.saveFormData = !t.incognito
        val desktop = rule?.desktop ?: t.desktop
        s.userAgentString = if (desktop) DESKTOP_UA else WebSettings.getDefaultUserAgent(app)
        if (desktop) { s.useWideViewPort = true; s.loadWithOverviewMode = true }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun configure(v: WebView, t: TabUi) {
        val id = t.id
        applyWebSettings(v.settings, t)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, !t.incognito)
        v.addJavascriptInterface(Bridge(id), MediaScript.BRIDGE)
        v.setDownloadListener { url, ua, cd, mime, len ->
            host.onDownloadRequested(url, ua, cd, mime, len, tab(id)?.url)
        }
        v.setFindListener { active, count, isDone ->
            if (isDone) upd(id) { it.copy(findMatches = count, findIndex = active) }
        }
        v.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                val rule = ruleFor(tab(id)?.url.orEmpty())
                if ((rule?.adBlock ?: host.settings.adBlock) && !request.isForMainFrame && host.adBlocker.isBlockedUrl(url)) {
                    host.onAdBlocked()
                    return WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                if (rule?.detect == false) return null
                val kind = MediaClassifier.classify(url)
                if (kind != null && !request.isForMainFrame) {
                    addMedia(id, FoundMedia(
                        url, kind, isHls = MediaClassifier.isHls(url), isDash = MediaClassifier.isDash(url),
                        quality = MediaClassifier.qualityLabel(url), pageUrl = tab(id)?.url, fromNetwork = true,
                    ))
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                val scheme = u.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") return false     // let the WebView navigate normally
                if (scheme == "about" || scheme == "data" || scheme == "blob" || scheme == "javascript") return false
                val intent = if (scheme == "intent") runCatching { Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull()
                else Intent(Intent.ACTION_VIEW, u)
                if (intent != null) {
                    intent.addCategory(Intent.CATEGORY_BROWSABLE); intent.component = null; intent.selector = null
                    host.openExternal(intent)
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                resetPage(id, url)
                upd(id) { it.copy(progress = 5, loading = true, error = null, secure = url.startsWith("https"), canBack = view.canGoBack(), canForward = view.canGoForward()) }
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                // The first paint is the earliest point worth scanning: media elements exist by now.
                view.evaluateJavascript(MediaScript.JS, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript(MediaScript.JS, null)
                upd(id) { it.copy(url = url, canBack = view.canGoBack(), canForward = view.canGoForward(), progress = 100, loading = false, title = view.title ?: it.title) }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                // Covers history.pushState as well: a different path means a new page for detection.
                if (pageKey(url) != lastPage[id]) resetPage(id, url)
                upd(id) { it.copy(url = url, canBack = view.canGoBack(), canForward = view.canGoForward()) }
                if (tab(id)?.incognito == false && !isReload) host.onVisited(url, view.title ?: "")
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                val msg = if (Build.VERSION.SDK_INT >= 23) error.description?.toString() else null
                upd(id) { it.copy(error = msg ?: "error", loading = false, progress = 100) }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
                // The renderer died (usually out of memory). Drop the dead view and rebuild on next show
                // instead of letting the whole app be killed with it.
                val url = tab(id)?.url.orEmpty()
                destroyView(id)
                if (url.isNotBlank()) pendingLoads[id] = url
                upd(id) { it.copy(loading = false, progress = 100, error = null, media = emptyList()) }
                return true
            }
        }
        v.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                upd(id) { it.copy(progress = newProgress, loading = newProgress < 100) }
            }
            override fun onReceivedTitle(view: WebView, title: String?) { upd(id) { it.copy(title = title.orEmpty()) } }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (host.settings.blockPopups && !isUserGesture) return false
                val nid = newTab(null, incognito = tab(id)?.incognito == true)
                val nv = webView(nid, (view.context as? MutableContextWrapper)?.baseContext ?: view.context)
                (resultMsg.obj as WebView.WebViewTransport).webView = nv
                resultMsg.sendToTarget()
                return true
            }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) { fullscreen.value = view to callback }
            override fun onHideCustomView() { fullscreen.value = null }
            override fun onShowFileChooser(view: WebView, filePath: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                val accept = params.acceptTypes?.filter { it.isNotBlank() }?.toTypedArray() ?: arrayOf("*/*")
                val multiple = params.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                val taken = host.onFileChooser(if (accept.isEmpty()) arrayOf("*/*") else accept, multiple) { uris ->
                    filePath.onReceiveValue(uris)
                }
                if (!taken) filePath.onReceiveValue(null)
                return taken
            }
        }
    }

    /** A page element in fullscreen (HTML5 video); the browser screen shows it over everything. */
    val fullscreen = MutableStateFlow<Pair<View, WebChromeClient.CustomViewCallback>?>(null)

    private inner class Bridge(private val id: String) {
        @JavascriptInterface
        fun onMedia(payload: String) {
            val list = runCatching { json.decodeFromString(ListSerializer(DomMedia.serializer()), payload) }.getOrNull() ?: return
            val page = tab(id)?.url.orEmpty()
            list.forEach { d -> MediaClassifier.fromDom(d, page)?.let { addMedia(id, it) } }
        }

        /** history.pushState / replaceState / popstate inside a single-page app. */
        @JavascriptInterface
        fun onNav(url: String) {
            if (url.isBlank()) return
            scope.launch(Dispatchers.Main) {
                if (pageKey(url) != lastPage[id]) {
                    resetPage(id, url)
                    views[id]?.evaluateJavascript(MediaScript.JS, null)
                }
            }
        }
    }

    private fun addMedia(id: String, m: FoundMedia) {
        val col = collectors[id] ?: return
        if (col.add(m)) _tabs.update { l -> l.map { if (it.id == id) it.copy(media = col.snapshot()) else it } }
        val key = MediaClassifier.dedupeKey(m.url)
        if (m.size < 0 && synchronized(probed) { probed.add(key) }) scope.launch(Dispatchers.IO) { probe(id, m) }
    }

    /** Fills size/type (HEAD, else 1-byte GET) and, for HLS, the variant list and best height. */
    private suspend fun probe(id: String, m: FoundMedia) = probeGate.withPermit {
        val cookies = runCatching { CookieManager.getInstance().getCookie(m.url) }.getOrNull()
        val ua = runCatching { WebSettings.getDefaultUserAgent(app) }.getOrNull() ?: "Mozilla/5.0"
        fun req(b: Request.Builder) = b.url(m.url).header("User-Agent", ua).apply {
            m.pageUrl?.let { header("Referer", it) }; cookies?.let { header("Cookie", it) }
        }.build()
        runCatching {
            if (m.isHls) {
                http.newCall(req(Request.Builder())).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    when (val pl = Hls.parse(text, m.url)) {
                        is Hls.Master -> {
                            val best = pl.best()
                            val labels = pl.variants.sortedByDescending { it.height }.map { it.label }.distinct()
                            addMedia(id, m.copy(quality = best?.label, height = best?.height ?: 0, width = best?.width ?: 0, variants = labels, size = 0))
                        }
                        is Hls.MediaPl -> addMedia(id, m.copy(durationSec = pl.media.duration.toInt(), size = 0))
                    }
                }
            } else {
                var size = -1L; var mime: String? = null
                http.newCall(req(Request.Builder().head())).execute().use { r ->
                    if (r.isSuccessful) { size = r.header("Content-Length")?.toLongOrNull() ?: -1; mime = r.header("Content-Type") }
                }
                if (size < 0) http.newCall(req(Request.Builder().header("Range", "bytes=0-0"))).execute().use { r ->
                    if (r.code == 206) size = Ranges.totalFromContentRange(r.header("Content-Range"))
                    mime = mime ?: r.header("Content-Type")
                }
                val k = if (mime != null) kindFromMime(mime, m.url).takeIf { it != MediaKind.OTHER } ?: m.kind else m.kind
                // A "video" that answers with HTML is a page, not media.
                if (mime?.startsWith("text/html") == true) return@runCatching
                addMedia(id, m.copy(size = size.coerceAtLeast(0), mime = mime, kind = k))
            }
        }
    }

    companion object {
        const val INCOGNITO = "nova-incognito"
        const val MAX_LIVE = 4
        const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

        private val schemeRe = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
        private val hostLike = Regex("^[\\p{L}0-9-]+(\\.[\\p{L}0-9-]+)+(:\\d+)?(/.*)?$")

        /** Two URLs are the same *page* when they differ only by their #fragment. */
        fun pageKey(url: String): String = url.substringBefore('#')

        /** Address-bar input → URL: URLs (with or without scheme) open directly, anything else is a search. */
        fun toUrl(input: String, s: AppSettings): String {
            val t = input.trim()
            if (schemeRe.containsMatchIn(t) || t.startsWith("about:")) return t
            if (!t.contains(' ') && (hostLike.matches(t) || t.startsWith("localhost"))) return "https://$t"
            return s.searchUrl(t)
        }
    }
}

fun Context.findActivity(): android.app.Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }
    return null
}
