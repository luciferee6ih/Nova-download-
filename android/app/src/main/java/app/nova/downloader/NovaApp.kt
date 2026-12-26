package app.nova.downloader

import android.app.Application
import android.content.Context
import app.nova.downloader.browser.AdBlocker
import app.nova.downloader.data.NovaDb
import app.nova.downloader.data.RoomTaskStore
import app.nova.downloader.data.SettingsRepo
import app.nova.downloader.download.AndroidNet
import app.nova.downloader.download.AndroidRemuxer
import app.nova.downloader.download.AndroidPublisher
import app.nova.downloader.download.DownloadEngine
import app.nova.downloader.net.DohProvider
import app.nova.downloader.net.ProxyMode
import app.nova.downloader.net.ProxySettings
import app.nova.downloader.net.Routing
import app.nova.downloader.download.EngineConfig
import app.nova.downloader.vault.VaultRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NovaApp : Application(), coil.ImageLoaderFactory {
    val graph: Graph by lazy { Graph(this) }

    override fun onCreate() {
        super.onCreate()
        Notifs.channels(this)
        graph.start()
    }

    /** Thumbnails: video frames for local videos, decoded at the requested size; memory + disk caches. */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(coil.decode.VideoFrameDecoder.Factory()) }
        .crossfade(true)
        .respectCacheHeaders(false)
        .build()
}

val Context.graph: Graph get() = (applicationContext as NovaApp).graph

/** App-wide singletons. */
class Graph(val app: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: NovaDb by lazy { NovaDb.create(app) }
    val settings = SettingsRepo(app, scope)
    /** Plain client used to bootstrap DNS-over-HTTPS (it must not depend on DoH itself). */
    private val bootstrapHttp: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    /** The current privacy routing, read from settings on every connection. */
    fun routing(): ProxySettings {
        val s = settings.state.value
        return ProxySettings(
            mode = runCatching { ProxyMode.valueOf(s.proxyMode) }.getOrDefault(ProxyMode.OFF),
            host = s.proxyHost, port = s.proxyPort, user = s.proxyUser, password = s.proxyPass,
            doh = runCatching { DohProvider.valueOf(s.doh) }.getOrDefault(DohProvider.SYSTEM),
            proxyDownloads = s.proxyDownloads, proxyBrowser = s.proxyBrowser,
        )
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).retryOnConnectionFailure(true)
        .proxySelector(Routing.dynamicProxySelector { routing() })
        .dns(Routing.dynamicDns({ routing() }, { bootstrapHttp }))
        .proxyAuthenticator { _, response ->
            val r = routing()
            if (!r.needsAuth || r.mode != ProxyMode.HTTP || response.request.header("Proxy-Authorization") != null) null
            else response.request.newBuilder()
                .header("Proxy-Authorization", okhttp3.Credentials.basic(r.user, r.password)).build()
        }
        .build()
    /** yt-dlp + ffmpeg (foss only; null in the play flavor). Cheap to create: unpacking happens in [start]. */
    val toolkit: app.nova.downloader.download.MediaToolkit? = runCatching { Flavor.toolkit(app) }.getOrNull()
    val net = AndroidNet(app)
    val vault = VaultRepo(app)
    val workDir: File = File(app.getExternalFilesDir(null) ?: app.filesDir, "parts")
    val engine = DownloadEngine(
        client = http,
        store = RoomTaskStore(db.downloads()),
        publisher = AndroidPublisher(app, vault) { settings.state.value.autoSort },
        workDir = workDir,
        net = net,
        config = {
            val s = settings.state.value
            EngineConfig(maxParallel = s.maxParallel, connections = s.connections, wifiOnly = s.wifiOnly, speedLimitBps = s.speedLimitKb * 1024, autoRetry = s.autoRetry)
        },
        scope = scope,
        remuxer = AndroidRemuxer(),
        external = toolkit,
    )
    val adBlocker: AdBlocker by lazy { runCatching { app.assets.open("adblock_hosts.txt").use { AdBlocker.load(it) } }.getOrElse { AdBlocker(emptyList()) } }
    val adStats = AdStats(app)

    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch(Dispatchers.IO) { vault.refresh(); engine.start() }
        // Unpack Python + ffmpeg (first run only) and run the weekly yt-dlp update check, off the main thread.
        toolkit?.let { tk -> scope.launch(Dispatchers.IO) { runCatching { tk.init() } } }
        net.register { engine.onNetworkChanged() }
        engine.onFinished = { Notifs.finished(app, it) }
        // Foreground service while anything is downloading.
        scope.launch {
            engine.tasks.map { m -> m.values.any { it.status.isActive } }.distinctUntilChanged().collect { active ->
                if (active) DownloadService.start(app)
            }
        }
    }
}

/** "128 blocked today" counter. */
class AdStats(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("nova_adstats", Context.MODE_PRIVATE)
    private val today get() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    private val count = AtomicInteger(if (prefs.getString("day", "") == today) prefs.getInt("n", 0) else 0)
    @Volatile private var day = today

    fun hit() {
        val t = today
        if (t != day) { day = t; count.set(0) }
        val n = count.incrementAndGet()
        if (n % 10 == 0 || n < 10) prefs.edit().putString("day", t).putInt("n", n).apply()
    }

    fun today(): Int = if (day == today) count.get() else 0
}
