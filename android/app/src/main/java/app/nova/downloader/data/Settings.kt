package app.nova.downloader.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder

private val Context.store by preferencesDataStore("nova_settings")

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Color palettes. VOLT (graphite + lime) is the Nova identity; the rest are optional themes. */
enum class ThemePalette(val dark: Boolean) {
    VOLT(true), MIDNIGHT(true), EMBER(true), CHERRY(true), SAGE(false), COBALT(false);
}

/** How rounded cards, fields and sheets are. */
enum class Corners(val scale: Float) { SOFT(1.25f), DEFAULT(1f), SHARP(0.55f) }

enum class NumeralStyle { PERSIAN, LATIN }

/** How the signature island behaves. */
enum class IslandStyle { LIQUID, PILL, MINIMAL, OFF }

/** Where the island sits horizontally (devices with a corner cutout). */
enum class IslandAlign { START, CENTER, END }

/** Home density. */
enum class HomeLayout { COMFORTABLE, COMPACT }

/** One-tap download behaviour presets; CUSTOM keeps whatever the user set by hand. */
enum class DownloadPreset(val parallel: Int, val connections: Int) {
    BATTERY(1, 2), BALANCED(3, 4), TURBO(5, 12), CUSTOM(0, 0);
}

/** Per-site overrides, keyed by host (without "www."). */
@Serializable
data class SiteRule(
    val host: String,
    val adBlock: Boolean = true,
    val desktop: Boolean = false,
    val detect: Boolean = true,
    val blockPopups: Boolean = true,
    val proxy: Boolean = false,
)

enum class AppLanguage(val tag: String) { SYSTEM(""), FA("fa"), EN("en") }

enum class SearchEngine(val label: String) { GOOGLE("Google"), BING("Bing"), DUCKDUCKGO("DuckDuckGo"), BRAVE("Brave") }

data class Region(val code: String, val name: String, val lang: String, val flag: String)

val Regions = listOf(
    Region("US", "United States", "en", "🇺🇸"),
    Region("GB", "United Kingdom", "en", "🇬🇧"),
    Region("DE", "Deutschland", "de", "🇩🇪"),
    Region("FR", "France", "fr", "🇫🇷"),
    Region("TR", "Türkiye", "tr", "🇹🇷"),
    Region("AE", "UAE", "ar", "🇦🇪"),
    Region("IR", "ایران", "fa", "🇮🇷"),
    Region("IN", "India", "hi", "🇮🇳"),
    Region("JP", "日本", "ja", "🇯🇵"),
    Region("KR", "대한민국", "ko", "🇰🇷"),
    Region("BR", "Brasil", "pt", "🇧🇷"),
    Region("RU", "Россия", "ru", "🇷🇺"),
    Region("CA", "Canada", "en", "🇨🇦"),
    Region("ES", "España", "es", "🇪🇸"),
    Region("IT", "Italia", "it", "🇮🇹"),
)

fun regionOf(code: String): Region = Regions.firstOrNull { it.code == code } ?: Regions.first()

@Serializable
data class Shortcut(val name: String, val url: String, val icon: String? = null)

val DefaultShortcuts = listOf(
    Shortcut("Wikipedia", "https://www.wikipedia.org"),
    Shortcut("Pexels", "https://www.pexels.com"),
    Shortcut("Pixabay", "https://pixabay.com"),
    Shortcut("Archive", "https://archive.org"),
    Shortcut("Vimeo", "https://vimeo.com"),
    Shortcut("Unsplash", "https://unsplash.com"),
    Shortcut("SoundCloud", "https://soundcloud.com"),
    Shortcut("Reddit", "https://www.reddit.com"),
)

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    val palette: ThemePalette = ThemePalette.VOLT,
    val dynamicColor: Boolean = false,
    val amoled: Boolean = false,
    val corners: Corners = Corners.DEFAULT,
    val fontScale: Float = 1f,
    val numerals: NumeralStyle = NumeralStyle.PERSIAN,
    val recentCount: Int = 3,
    val region: String = "US",
    val engine: SearchEngine = SearchEngine.GOOGLE,
    val desktopMode: Boolean = false,
    val blockPopups: Boolean = true,
    val maxParallel: Int = 3,
    val connections: Int = 4,
    val wifiOnly: Boolean = false,
    val speedLimitKb: Long = 0,
    val autoRetry: Boolean = true,
    val adBlock: Boolean = true,
    val clipboardWatch: Boolean = true,
    val autoSort: Boolean = true,
    val bestQuality: Boolean = true,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val onboarded: Boolean = false,
    val shortcuts: List<Shortcut> = DefaultShortcuts,
    // --- personalization (1.3)
    val accentHex: String = "",
    val islandStyle: IslandStyle = IslandStyle.LIQUID,
    val islandAlign: IslandAlign = IslandAlign.CENTER,
    val homeLayout: HomeLayout = HomeLayout.COMFORTABLE,
    val showShortcuts: Boolean = true,
    val showRecent: Boolean = true,
    val showStats: Boolean = true,
    val grain: Boolean = true,
    val haptics: Boolean = true,
    val reduceMotion: Boolean = false,
    val introEveryLaunch: Boolean = false,
    val preset: DownloadPreset = DownloadPreset.BALANCED,
    val siteRules: List<SiteRule> = emptyList(),
    // --- privacy routing (1.3)
    val proxyMode: String = "OFF",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val proxyUser: String = "",
    val proxyPass: String = "",
    val doh: String = "SYSTEM",
    val proxyBrowser: Boolean = true,
    val proxyDownloads: Boolean = true,
) {
    fun ruleFor(host: String): SiteRule? {
        val h = host.lowercase().removePrefix("www.")
        return siteRules.firstOrNull { it.host.equals(h, true) || h.endsWith("." + it.host.lowercase()) }
    }

    /** Custom accent as 0xAARRGGBB, or null when the palette's own accent should be used. */
    fun accentArgb(): Long? {
        val hex = accentHex.trim().removePrefix("#")
        if (hex.length != 6) return null
        return hex.toLongOrNull(16)?.let { 0xFF000000L or it }
    }

    fun searchUrl(query: String): String {
        val q = URLEncoder.encode(query, "UTF-8")
        val r = regionOf(region)
        return when (engine) {
            SearchEngine.GOOGLE -> "https://www.google.com/search?q=$q&gl=${r.code.lowercase()}&hl=${r.lang}"
            SearchEngine.BING -> "https://www.bing.com/search?q=$q&cc=${r.code}&setlang=${r.lang}"
            SearchEngine.DUCKDUCKGO -> "https://duckduckgo.com/?q=$q&kl=${r.code.lowercase()}-${r.lang}"
            SearchEngine.BRAVE -> "https://search.brave.com/search?q=$q&country=${r.code.lowercase()}"
        }
    }
}

class SettingsRepo(private val context: Context, scope: CoroutineScope) {
    companion object {
        /** Read synchronously in attachBaseContext, before DataStore is up. */
        fun languageTag(context: Context): String = context.getSharedPreferences("nova_lang", Context.MODE_PRIVATE).getString("lang", "") ?: ""
    }

    private val json = Json { ignoreUnknownKeys = true }
    private object K {
        val theme = stringPreferencesKey("theme")
        val palette = stringPreferencesKey("palette")
        val dynamic = booleanPreferencesKey("dynamic")
        val amoled = booleanPreferencesKey("amoled")
        val corners = stringPreferencesKey("corners")
        val fontScale = stringPreferencesKey("fontScale")
        val numerals = stringPreferencesKey("numerals")
        val recentCount = intPreferencesKey("recentCount")
        val region = stringPreferencesKey("region")
        val engine = stringPreferencesKey("engine")
        val desktop = booleanPreferencesKey("desktop")
        val popups = booleanPreferencesKey("popups")
        val parallel = intPreferencesKey("parallel")
        val conns = intPreferencesKey("conns")
        val wifi = booleanPreferencesKey("wifi")
        val limit = longPreferencesKey("limit")
        val retry = booleanPreferencesKey("retry")
        val shortcuts = stringPreferencesKey("shortcuts")
        val adblock = booleanPreferencesKey("adblock")
        val clip = booleanPreferencesKey("clip")
        val sort = booleanPreferencesKey("sort")
        val best = booleanPreferencesKey("best")
        val lang = stringPreferencesKey("lang")
        val onboarded = booleanPreferencesKey("onboarded")
        val accentHex = stringPreferencesKey("accentHex")
        val islandStyle = stringPreferencesKey("islandStyle")
        val islandAlign = stringPreferencesKey("islandAlign")
        val homeLayout = stringPreferencesKey("homeLayout")
        val showShortcuts = booleanPreferencesKey("showShortcuts")
        val showRecent = booleanPreferencesKey("showRecent")
        val showStats = booleanPreferencesKey("showStats")
        val grain = booleanPreferencesKey("grain")
        val haptics = booleanPreferencesKey("haptics")
        val reduceMotion = booleanPreferencesKey("reduceMotion")
        val introEvery = booleanPreferencesKey("introEvery")
        val preset = stringPreferencesKey("preset")
        val siteRules = stringPreferencesKey("siteRules")
        val proxyMode = stringPreferencesKey("proxyMode")
        val proxyHost = stringPreferencesKey("proxyHost")
        val proxyPort = intPreferencesKey("proxyPort")
        val proxyUser = stringPreferencesKey("proxyUser")
        val proxyPass = stringPreferencesKey("proxyPass")
        val doh = stringPreferencesKey("doh")
        val proxyBrowser = booleanPreferencesKey("proxyBrowser")
        val proxyDownloads = booleanPreferencesKey("proxyDownloads")
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            palette = p[K.palette]?.let { runCatching { ThemePalette.valueOf(it) }.getOrNull() } ?: d.palette,
            dynamicColor = p[K.dynamic] ?: d.dynamicColor,
            amoled = p[K.amoled] ?: d.amoled,
            corners = p[K.corners]?.let { runCatching { Corners.valueOf(it) }.getOrNull() } ?: d.corners,
            fontScale = (p[K.fontScale]?.toFloatOrNull() ?: d.fontScale).coerceIn(0.9f, 1.2f),
            numerals = p[K.numerals]?.let { runCatching { NumeralStyle.valueOf(it) }.getOrNull() } ?: d.numerals,
            recentCount = (p[K.recentCount] ?: d.recentCount).let { if (it in listOf(3, 5, 10)) it else d.recentCount },
            region = p[K.region] ?: d.region,
            engine = p[K.engine]?.let { runCatching { SearchEngine.valueOf(it) }.getOrNull() } ?: d.engine,
            desktopMode = p[K.desktop] ?: d.desktopMode,
            blockPopups = p[K.popups] ?: d.blockPopups,
            maxParallel = (p[K.parallel] ?: d.maxParallel).coerceIn(1, 6),
            connections = (p[K.conns] ?: d.connections).coerceIn(1, 16),
            wifiOnly = p[K.wifi] ?: d.wifiOnly,
            speedLimitKb = p[K.limit] ?: d.speedLimitKb,
            autoRetry = p[K.retry] ?: d.autoRetry,
            adBlock = p[K.adblock] ?: d.adBlock,
            clipboardWatch = p[K.clip] ?: d.clipboardWatch,
            autoSort = p[K.sort] ?: d.autoSort,
            bestQuality = p[K.best] ?: d.bestQuality,
            language = p[K.lang]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() } ?: d.language,
            onboarded = p[K.onboarded] ?: d.onboarded,
            shortcuts = p[K.shortcuts]?.let { runCatching { json.decodeFromString<List<Shortcut>>(it) }.getOrNull() } ?: d.shortcuts,
            accentHex = p[K.accentHex] ?: d.accentHex,
            islandStyle = p[K.islandStyle]?.let { runCatching { IslandStyle.valueOf(it) }.getOrNull() } ?: d.islandStyle,
            islandAlign = p[K.islandAlign]?.let { runCatching { IslandAlign.valueOf(it) }.getOrNull() } ?: d.islandAlign,
            homeLayout = p[K.homeLayout]?.let { runCatching { HomeLayout.valueOf(it) }.getOrNull() } ?: d.homeLayout,
            showShortcuts = p[K.showShortcuts] ?: d.showShortcuts,
            showRecent = p[K.showRecent] ?: d.showRecent,
            showStats = p[K.showStats] ?: d.showStats,
            grain = p[K.grain] ?: d.grain,
            haptics = p[K.haptics] ?: d.haptics,
            reduceMotion = p[K.reduceMotion] ?: d.reduceMotion,
            introEveryLaunch = p[K.introEvery] ?: d.introEveryLaunch,
            preset = p[K.preset]?.let { runCatching { DownloadPreset.valueOf(it) }.getOrNull() } ?: d.preset,
            siteRules = p[K.siteRules]?.let { runCatching { json.decodeFromString<List<SiteRule>>(it) }.getOrNull() } ?: d.siteRules,
            proxyMode = p[K.proxyMode] ?: d.proxyMode,
            proxyHost = p[K.proxyHost] ?: d.proxyHost,
            proxyPort = p[K.proxyPort] ?: d.proxyPort,
            proxyUser = p[K.proxyUser] ?: d.proxyUser,
            proxyPass = p[K.proxyPass] ?: d.proxyPass,
            doh = p[K.doh] ?: d.doh,
            proxyBrowser = p[K.proxyBrowser] ?: d.proxyBrowser,
            proxyDownloads = p[K.proxyDownloads] ?: d.proxyDownloads,
        )
    }

    private val _loaded = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** True once DataStore delivered the saved values (so first-run checks don't misfire on defaults). */
    val loaded: StateFlow<Boolean> = _loaded

    val state: StateFlow<AppSettings> = context.store.data.map { read(it).also { _loaded.value = true } }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    private val ioScope = scope

    fun update(block: (AppSettings) -> AppSettings) {
        ioScope.launch {
            context.store.edit { p ->
                val n = block(read(p))
                p[K.theme] = n.theme.name
                p[K.palette] = n.palette.name
                p[K.dynamic] = n.dynamicColor
                p[K.amoled] = n.amoled
                p[K.corners] = n.corners.name
                p[K.fontScale] = n.fontScale.coerceIn(0.9f, 1.2f).toString()
                p[K.numerals] = n.numerals.name
                p[K.recentCount] = n.recentCount
                p[K.region] = n.region
                p[K.engine] = n.engine.name
                p[K.desktop] = n.desktopMode
                p[K.popups] = n.blockPopups
                p[K.parallel] = n.maxParallel
                p[K.conns] = n.connections
                p[K.wifi] = n.wifiOnly
                p[K.limit] = n.speedLimitKb
                p[K.retry] = n.autoRetry
                p[K.shortcuts] = json.encodeToString(n.shortcuts)
                p[K.adblock] = n.adBlock
                p[K.clip] = n.clipboardWatch
                p[K.sort] = n.autoSort
                p[K.best] = n.bestQuality
                p[K.lang] = n.language.name
                p[K.onboarded] = n.onboarded
                p[K.accentHex] = n.accentHex
                p[K.islandStyle] = n.islandStyle.name
                p[K.islandAlign] = n.islandAlign.name
                p[K.homeLayout] = n.homeLayout.name
                p[K.showShortcuts] = n.showShortcuts
                p[K.showRecent] = n.showRecent
                p[K.showStats] = n.showStats
                p[K.grain] = n.grain
                p[K.haptics] = n.haptics
                p[K.reduceMotion] = n.reduceMotion
                p[K.introEvery] = n.introEveryLaunch
                p[K.preset] = n.preset.name
                p[K.siteRules] = json.encodeToString(n.siteRules)
                p[K.proxyMode] = n.proxyMode
                p[K.proxyHost] = n.proxyHost
                p[K.proxyPort] = n.proxyPort
                p[K.proxyUser] = n.proxyUser
                p[K.proxyPass] = n.proxyPass
                p[K.doh] = n.doh
                p[K.proxyBrowser] = n.proxyBrowser
                p[K.proxyDownloads] = n.proxyDownloads
                context.getSharedPreferences("nova_lang", Context.MODE_PRIVATE).edit().putString("lang", n.language.tag).apply()
            }
        }
    }
}
