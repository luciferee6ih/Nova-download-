package app.nova.downloader.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.nova.downloader.DownloadUi
import app.nova.downloader.browser.FoundMedia
import app.nova.downloader.browser.TabUi
import app.nova.downloader.data.AppSettings
import app.nova.downloader.data.Bookmark
import app.nova.downloader.data.DefaultShortcuts
import app.nova.downloader.data.HistoryItem
import app.nova.downloader.data.ThemeMode
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.components.IslandItem
import app.nova.downloader.ui.components.IslandState
import app.nova.downloader.ui.components.LiquidIsland
import app.nova.downloader.ui.components.LocalIslandForcePath
import app.nova.downloader.ui.components.LocalPreviewImages
import app.nova.downloader.ui.components.SegUi
import app.nova.downloader.ui.components.Thumb
import app.nova.downloader.ui.components.grain
import app.nova.downloader.ui.screens.BottomNav
import app.nova.downloader.ui.screens.BrowserScreen
import app.nova.downloader.ui.screens.DlTab
import app.nova.downloader.ui.screens.DownloadDetailSheet
import app.nova.downloader.ui.screens.DownloadsScreen
import app.nova.downloader.ui.screens.HomeScreen
import app.nova.downloader.ui.screens.HomeUi
import app.nova.downloader.ui.screens.ImagePickerSheet
import app.nova.downloader.ui.screens.Insets
import app.nova.downloader.ui.screens.LibraryScreen
import app.nova.downloader.ui.screens.LocalInsets
import app.nova.downloader.ui.screens.MediaSheet
import app.nova.downloader.ui.screens.NewDownloadSheet
import app.nova.downloader.ui.screens.PlayerChrome
import app.nova.downloader.ui.screens.SettingsScreen
import app.nova.downloader.ui.screens.SizeFilter
import app.nova.downloader.ui.screens.TabsScreen
import app.nova.downloader.ui.screens.VaultScreen
import app.nova.downloader.ui.screens.IntroAnimation
import app.nova.downloader.ui.screens.OnboardingPager
import app.nova.downloader.ui.screens.TourOverlay
import app.nova.downloader.ui.screens.TourRegistry
import app.nova.downloader.ui.screens.TourSteps
import app.nova.downloader.ui.screens.LocalTour
import app.nova.downloader.ui.theme.Grotesk
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.NovaTheme
import app.nova.downloader.vault.VaultFile
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Phone 1080×2400 px (360×800 dp @ xxhdpi), Persian RTL, dark theme unless named. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-xxhdpi", application = android.app.Application::class)
class ScreensShotTest {
    @get:Rule val compose = createComposeRule()

    private val now = 1_766_460_000_000L

    private fun img(n: Int): ImageBitmap = javaClass.classLoader!!.getResourceAsStream("shots/t$n.jpg").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
    private val images by lazy { (1..6).associate { "t$it" to img(it) } }

    private fun segs(vararg done: Float): List<SegUi> { val n = done.size; return done.mapIndexed { i, d -> SegUi(i / n.toFloat(), (i + 1) / n.toFloat(), d) } }

    private fun dl(
        id: String, name: String, kind: MediaKind, status: DStatus, total: Long, done: Long, speed: Long = 0, thumb: String? = null,
        segments: List<SegUi> = emptyList(), conns: Int = segments.size.coerceAtLeast(1), hls: Boolean = false, hd: Int = 0, ht: Int = 0,
        finished: Long = 0, scheduled: Long = 0, wifi: Boolean = false,
    ) = DownloadUi(
        id, name, "https://cdn.framestock.io/$name", kind, status, total, done, speed, if (hls && ht > 0) hd / ht.toFloat() else if (total > 0) done / total.toFloat() else -1f,
        segments, conns, hls, hd, ht, thumb, null, if (status == DStatus.DONE) "content://x/$id" else null, scheduled, false, wifi, "framestock.io",
        now - 600_000, finished, false, null, 0,
    )

    private val MB = 1024L * 1024
    private val active = listOf(
        dl("a", "Aurora over Kirkjufell 4K.mp4", MediaKind.VIDEO, DStatus.RUNNING, 1229 * MB, 456 * MB, (8.4 * MB).toLong(), "t1", segs(0.62f, 0.55f, 0.48f, 0.4f, 0.04f, 0.5f, 1f, 0.95f)),
        dl("b", "Live at Forum – set 2.m4a", MediaKind.AUDIO, DStatus.RUNNING, 84 * MB, 61 * MB, (2.1 * MB).toLong(), "t2", segs(1f, 0.2f, 1f, 1f)),
        dl("c", "tokyo-rain-hls.ts", MediaKind.VIDEO, DStatus.RUNNING, -1, 210 * MB, (1.9 * MB).toLong(), "t4", hls = true, hd = 142, ht = 310, conns = 0),
        dl("d", "lake-moraine-raw.zip", MediaKind.OTHER, DStatus.PAUSED, 184 * MB, 22 * MB, 0, "t5", segs(0.0f, 0.0f, 0.0f, 0.48f)),
    )
    private val doneList = listOf(
        dl("e", "Aurora over Kirkjufell.mp4", MediaKind.VIDEO, DStatus.DONE, 1229 * MB, 1229 * MB, thumb = "t1", finished = now - 120_000),
        dl("f", "Live at Forum – set 2.m4a", MediaKind.AUDIO, DStatus.DONE, 84 * MB, 84 * MB, thumb = "t2", finished = now - 86_400_000),
        dl("g", "window-cat.jpg", MediaKind.IMAGE, DStatus.DONE, (3.1 * MB).toLong(), (3.1 * MB).toLong(), thumb = "t6", finished = now - 90_000_000),
        dl("h", "pacific-waves-1080p.mp4", MediaKind.VIDEO, DStatus.DONE, 412 * MB, 412 * MB, thumb = "t3", finished = now - 200_000_000),
    )
    private val scheduledList = listOf(
        dl("s1", "documentary-part1.mp4", MediaKind.VIDEO, DStatus.SCHEDULED, -1, 0, scheduled = now + 4 * 3_600_000, wifi = true),
    )
    private val all = active + doneList + scheduledList
    private val history = listOf(1, 2, 3, 3, 4, 5, 4, 6, 7, 6, 8, 9, 8, 10, 11, 10, 12, 11, 12, 13, 12, 13, 12, 13).map { it * MB / 1 }

    private val media = listOf(
        FoundMedia("https://cdn.framestock.io/aurora-2160p.mp4", MediaKind.VIDEO, size = 1229 * MB, quality = "2160p", title = "Aurora", height = 2160),
        FoundMedia("https://cdn.framestock.io/aurora-1080p.mp4", MediaKind.VIDEO, size = 412 * MB, quality = "1080p", title = "Aurora", height = 1080),
        FoundMedia("https://cdn.framestock.io/hls/master.m3u8", MediaKind.VIDEO, isHls = true, quality = "1080p", variants = listOf("1080p", "720p", "360p")),
        FoundMedia("https://cdn.framestock.io/ambient-bed.m4a", MediaKind.AUDIO, size = (8.4 * MB).toLong(), title = "Ambient bed", quality = null, durationSec = 312),
        FoundMedia("t3", MediaKind.IMAGE, size = 6 * MB, width = 2400, height = 1600, mime = "image/jpeg"),
        FoundMedia("t2", MediaKind.IMAGE, size = 4 * MB, width = 1920, height = 1080, mime = "image/jpeg"),
        FoundMedia("t1", MediaKind.IMAGE, size = 8 * MB, width = 4032, height = 3024, mime = "image/jpeg"),
        FoundMedia("t6", MediaKind.IMAGE, size = 900 * 1024, width = 800, height = 600, mime = "image/jpeg"),
        FoundMedia("t5", MediaKind.IMAGE, size = 5 * MB, width = 3000, height = 2000, mime = "image/jpeg"),
        FoundMedia("t4", MediaKind.IMAGE, size = 3 * MB, width = 1080, height = 1350, mime = "image/jpeg"),
    )
    private val tab = TabUi("t", "https://framestock.io/v/aurora-kirkjufell", "Aurora over Kirkjufell", progress = 64, media = media.take(9), secure = true)

    private val dlIsland = IslandState(activeCount = 2, progress = 0.62f, speed = "12.4 MB/s",
        items = listOf(
            IslandItem("a", "Aurora 4K.mp4", "8.4 MB/s", 0.38f, "t1", MediaKind.VIDEO),
            IslandItem("b", "Live at Forum.m4a", "2.1 MB/s", 0.72f, "t2", MediaKind.AUDIO),
            IslandItem("c", "tokyo-rain.ts", "1.9 MB/s", 0.46f, "t4", MediaKind.VIDEO),
        ))

    // ------------------------------------------------------------------ harness

    @Composable
    private fun Frame(
        light: Boolean = false,
        nav: Int = -1,
        island: IslandState? = null,
        forcePath: Boolean = false,
        overlay: (@Composable () -> Unit)? = null,
        content: @Composable BoxScope.() -> Unit,
    ) {
        NovaTheme(if (light) ThemeMode.LIGHT else ThemeMode.DARK, reducedMotion = true) {
            CompositionLocalProvider(
                LocalInsets provides Insets(34.dp, 12.dp),
                LocalPreviewImages provides images,
                LocalIslandForcePath provides forcePath,
            ) {
                Box(Modifier.fillMaxSize().background(Nova.colors.bg).grain()) {
                    content()
                    if (nav >= 0) BottomNav(nav, {}, Modifier.align(Alignment.BottomCenter))
                    overlay?.invoke()
                    if (island != null) {
                        if (island.expanded) Box(Modifier.fillMaxSize().background(Nova.colors.scrim))
                        LiquidIsland(island, 34.dp, {}, {}, {})
                    }
                    StatusBar(island?.expanded == true)
                }
            }
        }
    }

    @Composable
    private fun StatusBar(dim: Boolean) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                val col = Nova.colors.text.copy(alpha = if (dim) 0.6f else 1f)
                Text("9:41", fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = col)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.Wifi, null, tint = col, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("100", fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = col)
            }
        }
    }

    /** Stand-in for the WebView (which cannot render in a JVM test): a stock-footage site page. */
    @Composable
    private fun FakeSite(m: Modifier) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(m.padding(horizontal = 20.dp)) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFFF6F5F2))) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("frame/stock", fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFF111111))
                        Spacer(Modifier.weight(1f))
                        Text("Videos  Photos  Music", fontFamily = Grotesk, fontSize = 12.sp, color = Color(0xFF666666))
                    }
                    Box(Modifier.fillMaxWidth().height(180.dp)) {
                        Thumb("t1", MediaKind.VIDEO, 360.dp, Modifier.fillMaxSize(), radius = 0.dp, height = 180.dp)
                        Box(Modifier.align(Alignment.BottomStart).padding(14.dp).size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF111111))
                        }
                        Text("4K · 00:48", fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                    Text("Aurora over Kirkjufell, Iceland", fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color(0xFF111111), modifier = Modifier.padding(start = 14.dp, top = 12.dp))
                    Text("by Ragnar Ó. · Free to use · 4K / 1080p / 720p", fontFamily = Grotesk, fontSize = 12.5.sp, color = Color(0xFF666666), modifier = Modifier.padding(start = 14.dp, top = 2.dp))
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Thumb("t3", MediaKind.IMAGE, 100.dp, height = 74.dp); Thumb("t4", MediaKind.IMAGE, 100.dp, height = 74.dp); Thumb("t5", MediaKind.IMAGE, 100.dp, height = 74.dp)
                    }
                }
            }
        }
    }

    private fun shot(name: String, body: @Composable () -> Unit) {
        compose.setContent { body() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private val noop: () -> Unit = {}

    @Composable
    private fun Home(light: Boolean = false, island: IslandState? = dlIsland) = Frame(light, nav = 0, island = island) {
        HomeScreen(
            HomeUi("US", "https://cdn.example.com/trailer-4k.mp4", 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now),
            {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
        )
    }

    // ------------------------------------------------------------------ shots

    @Test fun s01_home() = shot("01-home") { Home() }

    @Test fun s02_browser_drip() = shot("02-browser-media-detected") {
        Frame(nav = 1, island = IslandState(mediaCount = 9, showMedia = true)) {
            BrowserScreen(tab, 2, {}, noop, noop, noop, noop, {}) { m -> FakeSite(m) }
        }
    }

    @Test fun s03_media_sheet() = shot("03-media-sheet") {
        Frame(nav = 1, overlay = {
            MediaSheet(true, media, "framestock.io", setOf(app.nova.downloader.browser.MediaClassifier.dedupeKey(media[1].url)), true, 8, null, noop, {}, {}, noop, noop, noop)
        }) {
            BrowserScreen(tab, 2, {}, noop, noop, noop, noop, {}) { m -> FakeSite(m) }
        }
    }

    @Test fun s04_island_panel() = shot("04-island-expanded") { Home(island = dlIsland.copy(expanded = true)) }

    @Test fun s05_downloads_active() = shot("05-downloads-active") {
        Frame(nav = 2, island = dlIsland) {
            DownloadsScreen(all, (12.4 * MB).toLong(), history, (2.8 * 1024 * MB).toLong(), DlTab.ACTIVE, noop, noop, noop, {}, {}, {}, {}, {})
        }
    }

    @Test fun s06_downloads_done() = shot("06-downloads-done") {
        Frame(nav = 2, island = dlIsland) {
            DownloadsScreen(all, (12.4 * MB).toLong(), history, (2.8 * 1024 * MB).toLong(), DlTab.DONE, noop, noop, noop, {}, {}, {}, {}, {})
        }
    }

    @Test fun s07_detail_sheet() = shot("07-download-detail-sheet") {
        Frame(nav = 2, overlay = { DownloadDetailSheet(active[0], noop, noop, noop, noop, noop, noop, noop, {}, {}, {}, { _, _ -> }) }) {
            DownloadsScreen(all, (12.4 * MB).toLong(), history, (2.8 * 1024 * MB).toLong(), DlTab.ACTIVE, noop, noop, noop, {}, {}, {}, {}, {})
        }
    }

    @Test fun s08_image_picker() = shot("08-image-picker") {
        Frame(nav = 1, overlay = { ImagePickerSheet(true, media.filter { it.kind == MediaKind.IMAGE }, noop, { _, _ -> }, setOf("t2", "t1", "t5", "t4"), SizeFilter.K500) }) {
            BrowserScreen(tab.copy(url = "https://unsplash.com/collections/nordic"), 2, {}, noop, noop, noop, noop, {}) { m -> FakeSite(m) }
        }
    }

    @Test fun s09_player() = shot("09-player") {
        Frame {
            PlayerChrome("Aurora over Kirkjufell 4K.mp4", MediaKind.VIDEO, "t1", null, true, 1.25f, { 31_000L }, { 48_000L }, noop, {}, noop, noop) { m ->
                Thumb("t1", MediaKind.VIDEO, 360.dp, m, radius = 0.dp, height = 203.dp)
            }
        }
    }

    @Test fun s10_vault_locked() = shot("10-vault-locked") {
        Frame { VaultScreen(true, vaultFiles, emptyMap(), noop, noop, {}, {}, {}, noop, noop) }
    }

    private val vaultFiles = listOf(
        VaultFile("/v/1", "aurora-private.mp4", 412 * MB, MediaKind.VIDEO, now), VaultFile("/v/2", "concert.jpg", 4 * MB, MediaKind.IMAGE, now),
        VaultFile("/v/3", "waves.jpg", 6 * MB, MediaKind.IMAGE, now), VaultFile("/v/4", "tokyo.jpg", 3 * MB, MediaKind.IMAGE, now),
        VaultFile("/v/5", "lake.jpg", 5 * MB, MediaKind.IMAGE, now), VaultFile("/v/6", "cat.jpg", 1 * MB, MediaKind.IMAGE, now),
        VaultFile("/v/7", "voice-memo.m4a", 2 * MB, MediaKind.AUDIO, now),
    )

    @Test fun s11_vault_unlocked() = shot("11-vault-unlocked") {
        Frame { VaultScreen(false, vaultFiles, mapOf("/v/1" to "t1", "/v/2" to "t2", "/v/3" to "t3", "/v/4" to "t4", "/v/5" to "t5", "/v/6" to "t6"), noop, noop, {}, {}, {}, noop, noop) }
    }

    @Test fun s12_tabs() = shot("12-tabs") {
        Frame {
            TabsScreen(
                listOf(
                    tab.copy(thumb = images["t1"]),
                    TabUi("2", "https://unsplash.com/collections/nordic", "Nordic — Unsplash", thumb = images["t5"]),
                    TabUi("3", "https://archive.org/details/movies", "Moving Image Archive", incognito = true),
                    TabUi("4", "https://soundcloud.com/discover", "SoundCloud", thumb = images["t2"]),
                ),
                "t", {}, {}, {}, noop,
            )
        }
    }

    @Test fun s13_settings() = shot("13-settings") {
        Frame(nav = 3) { SettingsScreen(AppSettings(connections = 8), 128, {}, {}, noop, noop, noop, noop) }
    }

    // ------------------------------------------------------------------ 1.3: island states, personalization, privacy

    @Test fun s31_island_downloading() = shot("31-island-downloading") {
        Frame(nav = 0, island = dlIsland) {
            HomeScreen(
                HomeUi("US", null, 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now),
                {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
            )
        }
    }

    @Test fun s32_island_done() = shot("32-island-finished") {
        Frame(nav = 0, island = IslandState(justDone = "Aurora over Kirkjufell 4K.mp4")) {
            HomeScreen(
                HomeUi("US", null, 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now),
                {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
            )
        }
    }

    @Test fun s33_island_error() = shot("33-island-failed") {
        Frame(nav = 0, island = IslandState(justFailed = "lake-moraine-raw.zip")) {
            HomeScreen(
                HomeUi("US", null, 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now),
                {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
            )
        }
    }

    @Test fun s34_island_multiple_expanded() = shot("34-island-multiple-downloads") {
        Frame(nav = 0, island = dlIsland.copy(activeCount = 3, expanded = true, privateRouting = true)) {
            HomeScreen(
                HomeUi("US", null, 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now),
                {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
            )
        }
    }

    @Test fun s35_island_minimal_style() = shot("35-island-minimal-style") {
        Frame(nav = 0, island = dlIsland.copy(style = app.nova.downloader.data.IslandStyle.MINIMAL, align = app.nova.downloader.data.IslandAlign.END)) {
            HomeScreen(
                HomeUi("US", null, 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now),
                {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
            )
        }
    }

    @Test fun s36_onboarding_language() = shot("36-onboarding-0-language") {
        Frame { OnboardingPager({}, {}, 0, app.nova.downloader.data.AppLanguage.FA, {}) }
    }

    @Test fun s37_settings_personalization() = shot("37-settings-personalization") {
        Frame(nav = 3) { SettingsScreen(AppSettings(connections = 8), 128, {}, {}, noop, noop, noop, noop, query0 = "island") }
    }

    @Test fun s47_settings_about() = shot("47-settings-about") {
        Frame(nav = 3) { SettingsScreen(AppSettings(connections = 8), 128, {}, {}, noop, noop, noop, noop, query0 = "درباره") }
    }

    @Test fun s48_onboarding_last() = shot("48-onboarding-last-community") {
        Frame { OnboardingPager({}, {}, 3, app.nova.downloader.data.AppLanguage.FA, {}, showLanguage = false) }
    }

    @Test fun s38_privacy() = shot("38-privacy-routing") {
        Frame(nav = 3) {
            app.nova.downloader.ui.screens.PrivacyScreen(
                AppSettings(proxyMode = "SOCKS5", proxyHost = "127.0.0.1", proxyPort = 1080, doh = "CLOUDFLARE"), {}, noop,
            )
        }
    }

    @Test fun s39_licenses() = shot("39-open-source-licenses") {
        Frame(nav = 3) { app.nova.downloader.ui.screens.LicensesScreen(noop) {} }
    }

    @Test fun s40_browser_privacy_on() = shot("40-browser-private-routing") {
        Frame(nav = 1, island = IslandState(mediaCount = 9, showMedia = true, privateRouting = true)) {
            BrowserScreen(tab, 2, {}, noop, noop, noop, noop, {}, privateOn = true, onTogglePrivate = noop) { m -> FakeSite(m) }
        }
    }

    @Test fun s41_home_compact() = shot("41-home-compact-layout") {
        Frame(nav = 0, island = null) {
            HomeScreen(
                HomeUi("US", null, 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now, recentCount = 5, showShortcuts = true, showRecent = true, compact = true),
                {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop,
            )
        }
    }

    // ------------------------------------------------------------------ Beta 2: yt-dlp format sheet + Spotify (foss)

    private val pickerSample = app.nova.downloader.PickerUi(
        url = "https://www.instagram.com/reel/C9xYz12AbCd/", title = "Kirkjufell at blue hour — timelapse", thumb = "t1",
        source = "yt-dlp · Instagram", durationSec = 48, uploader = "framestock",
        choices = listOf(
            app.nova.downloader.browser.FormatChoice("v1080", MediaKind.VIDEO, "1080p · MP4", "mp4", 61 * MB, 1080, "H.264", format = "1+bestaudio", best = true),
            app.nova.downloader.browser.FormatChoice("v720", MediaKind.VIDEO, "720p · MP4", "mp4", 28 * MB, 720, "H.264", format = "2+bestaudio"),
            app.nova.downloader.browser.FormatChoice("v480", MediaKind.VIDEO, "480p · MP4", "mp4", 14 * MB, 480, "H.264", format = "3+bestaudio"),
            app.nova.downloader.browser.FormatChoice("v360", MediaKind.VIDEO, "360p · MP4", "mp4", 7 * MB, 360, "H.264", format = "4"),
            app.nova.downloader.browser.FormatChoice("a", MediaKind.AUDIO, "Audio · M4A · 128k", "m4a", (0.8 * MB).toLong(), format = "bestaudio"),
            app.nova.downloader.browser.FormatChoice("a-mp3", MediaKind.AUDIO, "Audio · MP3 320k", "mp3", (0.8 * MB).toLong(), format = "bestaudio", audioConvert = "mp3"),
        ),
    )

    private val spTrack = app.nova.downloader.browser.Spotify.Track("0aB1cD2eF3gH4iJ5kL6mN7", "Night Drive", listOf("Lumen Coast"), "Harbour Lights", 214_000, "t2")

    @Test fun s42_format_picker() = shot("42-format-picker-ytdlp") {
        Frame(nav = 2, overlay = { app.nova.downloader.ui.screens.FormatPickerSheet(pickerSample, noop, {}, noop) }) {
            DownloadsScreen(all, 0, history, 0, DlTab.ACTIVE, noop, noop, noop, {}, {}, {}, {}, {})
        }
    }

    @Test fun s43_format_picker_loading() = shot("43-format-picker-reading-link") {
        Frame(nav = 0, overlay = { app.nova.downloader.ui.screens.FormatPickerSheet(app.nova.downloader.PickerUi("https://vimeo.com/76979871", "vimeo.com", loading = true), noop, {}, noop) }) { Home(island = null) }
    }

    @Test fun s44_spotify_track() = shot("44-spotify-track-sheet") {
        val col = app.nova.downloader.browser.Spotify.Collection(
            app.nova.downloader.browser.Spotify.Ref(app.nova.downloader.browser.Spotify.Type.TRACK, "0aB1cD2eF3gH4iJ5kL6mN7"), "Night Drive", "Lumen Coast", "t2", listOf(spTrack),
        )
        Frame(nav = 0, overlay = { app.nova.downloader.ui.screens.SpotifySheet(app.nova.downloader.SpotifyUi(col, "m4a"), noop, {}, noop) }) { Home(island = null) }
    }

    @Test fun s45_spotify_playlist() = shot("45-spotify-playlist-sheet") {
        val tracks = listOf(
            spTrack, spTrack.copy(id = "1", title = "Paper Moons", durationMs = 187_000), spTrack.copy(id = "2", title = "Slow Static", artists = listOf("Ivy Arc", "Lumen Coast"), durationMs = 201_000),
            spTrack.copy(id = "3", title = "Glasshouse", artists = listOf("North Ferry"), durationMs = 232_000), spTrack.copy(id = "4", title = "Low Tide", durationMs = 176_000),
        )
        val col = app.nova.downloader.browser.Spotify.Collection(
            app.nova.downloader.browser.Spotify.Ref(app.nova.downloader.browser.Spotify.Type.PLAYLIST, "0aB1cD2eF3gH4iJ5kL6mN8"), "Late Night Coast", "nova", "t5", tracks,
        )
        Frame(nav = 0, overlay = { app.nova.downloader.ui.screens.SpotifySheet(app.nova.downloader.SpotifyUi(col, "mp3"), noop, {}, noop) }) { Home(island = null) }
    }

    @Test fun s46_settings_extractors() = shot("46-settings-ytdlp") {
        Frame(nav = 3) {
            SettingsScreen(
                AppSettings(), 0, {}, {}, noop, noop, noop, noop,
                ytdl = app.nova.downloader.YtdlSettingsUi(null, false, true, "m4a", now), query0 = "yt-dlp",
            )
        }
    }

    @Test fun s14_home_light() = shot("14-home-light") { Home(light = true) }

    @Test fun s15_library() = shot("15-bookmarks-history") {
        Frame {
            LibraryScreen(
                listOf(Bookmark("https://framestock.io", "frame/stock — free 4K footage", now), Bookmark("https://archive.org", "Internet Archive", now), Bookmark("https://pixabay.com/videos", "Pixabay videos", now)),
                emptyList<HistoryItem>(), {}, {}, {}, noop, noop, now,
            )
        }
    }

    @Test fun s16_new_download() = shot("16-new-download-sheet") {
        Frame(nav = 2, overlay = { NewDownloadSheet(true, "https://cdn.example.com/trailer-4k.mp4", noop) { _, _, _, _, _ -> } }) {
            DownloadsScreen(all, 0, history, 0, DlTab.ACTIVE, noop, noop, noop, {}, {}, {}, {}, {})
        }
    }

    @Test fun s17_island_path_fallback() = shot("17-island-path-renderer-api26-32") {
        Frame(nav = 1, island = IslandState(mediaCount = 9, showMedia = true), forcePath = true) {
            BrowserScreen(tab, 2, {}, noop, noop, noop, noop, {}) { m -> FakeSite(m) }
        }
    }

    @Test fun s18_downloads_empty() = shot("18-downloads-empty") {
        Frame(nav = 2) { DownloadsScreen(emptyList(), 0, List(24) { 0L }, 0, DlTab.ACTIVE, noop, noop, noop, {}, {}, {}, {}, {}) }
    }

    // ------------------------------------------------------------------ intro, onboarding, tour

    @Test fun s19_intro_drop_falling() = shot("19-intro-1-drop-leaves-cutout") { Frame { IntroAnimation(34.dp, {}, freezeAt = 0.09f) } }
    @Test fun s20_intro_wordmark() = shot("20-intro-2-drop-lands-as-wordmark-dot") { Frame { IntroAnimation(34.dp, {}, freezeAt = 0.6f) } }
    @Test fun s21_intro_island() = shot("21-intro-3-dot-morphs-into-island") { Frame { IntroAnimation(34.dp, {}, freezeAt = 0.82f) } }

    @Test fun s22_onboarding_1() = shot("22-onboarding-1-browser-detect") { Frame { OnboardingPager({}, {}, 0) } }
    @Test fun s23_onboarding_2() = shot("23-onboarding-2-connections") { Frame { OnboardingPager({}, {}, 1) } }
    @Test fun s24_onboarding_3() = shot("24-onboarding-3-vault-schedule") { Frame { OnboardingPager({}, {}, 2) } }
    @Test fun s25_onboarding_4() = shot("25-onboarding-4-ready") { Frame { OnboardingPager({}, {}, 3) } }

    @Composable
    private fun Tour(step: Int, content: @Composable () -> Unit) {
        val reg = androidx.compose.runtime.remember { TourRegistry().apply { active = true } }
        CompositionLocalProvider(LocalTour provides reg) {
            content()
            TourOverlay(step, reg.rects[TourSteps[step].target], {}, {})
        }
    }

    @Test fun s26_tour_search() = shot("26-tour-1-search-region") {
        Frame(nav = 0, island = null) { Tour(0) { HomeScreen(HomeUi("US", "https://cdn.example.com/trailer-4k.mp4", 12, true, 3, now + 3 * 3_600_000, DefaultShortcuts.take(5), doneList, now), {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop) } }
    }

    @Test fun s27_tour_island() = shot("27-tour-4-island") {
        Frame(nav = 0) {
            Tour(3) {
                HomeScreen(HomeUi("US", null, 12, true, 0, 0, DefaultShortcuts.take(5), doneList, now), {}, noop, {}, noop, noop, noop, noop, {}, noop, {}, {}, {}, noop)
                LiquidIsland(dlIsland, 34.dp, {}, {}, {})
            }
        }
    }

    @Test fun s28_tour_drip() = shot("28-tour-6-media-drip") {
        Frame(nav = 1) {
            Tour(5) {
                BrowserScreen(tab, 2, {}, noop, noop, noop, noop, {}) { m -> FakeSite(m) }
                LiquidIsland(IslandState(mediaCount = 9, showMedia = true), 34.dp, {}, {}, {})
            }
        }
    }

    @Test fun s29_tour_speed() = shot("29-tour-7-downloads-speed") {
        Frame(nav = 2) { Tour(6) { DownloadsScreen(all, (12.4 * MB).toLong(), history, (2.8 * 1024 * MB).toLong(), DlTab.ACTIVE, noop, noop, noop, {}, {}, {}, {}, {}) } }
    }

    @Test fun s30_tour_settings() = shot("30-tour-9-settings") {
        Frame(nav = 3) { Tour(8) { SettingsScreen(AppSettings(connections = 8), 128, {}, {}, noop, noop, noop, noop) } }
    }
}
