package app.nova.downloader.ui.screens

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import app.nova.downloader.ui.components.IslandState
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.nova.downloader.AppViewModel
import app.nova.downloader.DownloadUi
import app.nova.downloader.PlaySource
import app.nova.downloader.R
import app.nova.downloader.Screen
import app.nova.downloader.data.AppLanguage
import app.nova.downloader.data.Regions
import app.nova.downloader.data.SearchEngine
import app.nova.downloader.data.Shortcut
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.components.LiquidIsland
import app.nova.downloader.ui.components.LocalNavAnimScope
import app.nova.downloader.ui.components.LocalSharedScope
import app.nova.downloader.ui.components.NovaSheet
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.components.grain
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

@Immutable
data class Insets(val top: Dp, val bottom: Dp)

val LocalInsets = staticCompositionLocalOf { Insets(0.dp, 0.dp) }
val NavHeight = 76.dp

private val roots = listOf(Screen.Home, Screen.Browser, Screen.Downloads, Screen.Settings)

/** Flat bottom bar: hairline on top, active item in text color with a small volt dot that springs between items. */
@Composable
fun BottomNav(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Nova.colors
    val items = listOf(
        Icons.Outlined.Home to R.string.nav_home, Icons.Outlined.Explore to R.string.nav_browser,
        Icons.Outlined.FileDownload to R.string.nav_downloads, Icons.Outlined.Tune to R.string.nav_settings,
    )
    val dot = remember { Animatable(selected.toFloat()) }
    val m = Nova.motion
    LaunchedEffect(selected) { if (selected >= 0) dot.animateTo(selected.toFloat(), m.bouncy()) }
    val dir = LocalLayoutDirection.current
    val bottom = LocalInsets.current.bottom
    Box(
        modifier.fillMaxWidth().background(c.bg).drawBehind {
            drawRect(c.hairline, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()))
            if (selected >= 0) {
                val w = size.width / items.size
                val i = dot.value
                val cx = if (dir == LayoutDirection.Rtl) size.width - (i + 0.5f) * w else (i + 0.5f) * w
                drawCircle(c.accent.takeIf { c.isDark } ?: c.text, 2.5.dp.toPx(), Offset(cx, 66.dp.toPx()))
            }
        }.padding(bottom = bottom),
    ) {
        Row(Modifier.fillMaxWidth().height(NavHeight).padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceAround) {
            items.forEachIndexed { i, (icon, label) ->
                val on = i == selected
                Column(
                    Modifier.weight(1f).height(60.dp).pressable(role = Role.Tab, label = stringResource(label)) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val fg = if (on) c.text else c.muted2
                    Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp))
                    Text(stringResource(label), style = Nova.type.label.copy(letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified, fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.ExtraBold else androidx.compose.ui.text.font.FontWeight.SemiBold), color = fg)
                }
            }
        }
    }
}

/** In-app toast. */
val ToastFlow = MutableStateFlow<String?>(null)

@Composable
fun AppRoot(vm: AppViewModel) {
    val c = Nova.colors
    val stack by vm.stack.collectAsState()
    val screen = stack.last()
    val settings by vm.settings.collectAsState()
    val island by vm.island.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val ytdlState by vm.ytdlUi.collectAsState()
    val batteryExempt by vm.batteryExempt.collectAsState()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val clipboardMgr = LocalClipboardManager.current

    var detailId by remember { mutableStateOf<String?>(null) }
    var newDl by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<SettingSheet?>(null) }
    var menu by remember { mutableStateOf(false) }
    var addShortcut by remember { mutableStateOf(false) }
    var mediaFilter by remember { mutableStateOf<MediaKind?>(null) }
    var connsSheet by remember { mutableStateOf(false) }
    var dlTab by remember { mutableStateOf(DlTab.ACTIVE) }
    var islandMenu by remember { mutableStateOf(false) }

    // Intro (every cold start), first-run pages, then the guided tour.
    // The intro plays on a first run, and after that only if the owner asked for it.
    var intro by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val loadedForIntro by vm.g.settings.loaded.collectAsState()
    LaunchedEffect(loadedForIntro) {
        if (loadedForIntro && settings.onboarded && !settings.introEveryLaunch) intro = false
    }
    var pages by remember { mutableStateOf(false) }
    var tourStep by remember { mutableStateOf(-1) }
    val loaded by vm.g.settings.loaded.collectAsState()
    val tour = remember { TourRegistry() }
    LaunchedEffect(intro, loaded) { if (!intro && loaded && !settings.onboarded && tourStep < 0) pages = true }
    LaunchedEffect(tourStep) {
        tour.active = tourStep >= 0
        if (tourStep >= 0) vm.go(TourSteps[tourStep].screen)
    }
    fun endTour() { tourStep = -1; pages = false; vm.updateSettings { it.copy(onboarded = true) }; vm.go(Screen.Home) }
    val homeIn = remember { Animatable(if (intro) 0f else 1f) }
    val motion = Nova.motion
    LaunchedEffect(intro) { if (!intro) homeIn.animateTo(1f, motion.gentle()) }

    BackHandler(enabled = stack.size > 1 || screen != Screen.Home || island.expanded || detailId != null || newDl || sheet != null || menu || vm.mediaSheet.value || vm.imagePicker.value) {
        when {
            detailId != null -> detailId = null
            newDl -> newDl = false
            sheet != null -> sheet = null
            menu -> menu = false
            else -> vm.back()
        }
    }

    CompositionLocalProvider(LocalInsets provides Insets(top, bottom), LocalTour provides tour) {
        Box(Modifier.fillMaxSize().background(c.bg).grain()) {
            SharedTransitionLayout(Modifier.graphicsLayer { alpha = homeIn.value; translationY = (1f - homeIn.value) * 48.dp.toPx() }) {
                val reduced = Nova.motion.reduced
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = { navTransition(initialState, targetState, reduced) },
                    contentKey = { if (it is Screen.Player) "player" else it.javaClass.simpleName },
                    label = "nav",
                ) { s ->
                    CompositionLocalProvider(LocalSharedScope provides this@SharedTransitionLayout, LocalNavAnimScope provides this@AnimatedContent) {
                        when (s) {
                            Screen.Home -> {
                                val clip by vm.clipboard.collectAsState()
                                val vaultItems by vm.vaultItems.collectAsState()
                                val locked by vm.vaultUnlocked.collectAsState()
                                val scheduled = downloads.filter { it.status == DStatus.SCHEDULED }
                                HomeScreen(
                                    HomeUi(settings.region, clip, vaultItems.size, !locked, scheduled.size, scheduled.minOfOrNull { it.scheduledAt } ?: 0, settings.shortcuts, downloads.filter { it.status == DStatus.DONE }, recentCount = settings.recentCount,
                                        showShortcuts = settings.showShortcuts, showRecent = settings.showRecent,
                                        compact = settings.homeLayout == app.nova.downloader.data.HomeLayout.COMPACT),
                                    onSearch = vm::search, onRegion = { sheet = SettingSheet.REGION },
                                    onClipboard = vm::quickDownload, onClipboardDismiss = { vm.clipboardDismissed.value = clip },
                                    onNewDownload = { newDl = true }, onVault = { vm.go(Screen.Vault) },
                                    onSchedule = { dlTab = DlTab.SCHEDULED; vm.go(Screen.Downloads) },
                                    onShortcut = { vm.openUrl(it.url, newTab = true) }, onAddShortcut = { addShortcut = true },
                                    onRemoveShortcut = { sc -> vm.updateSettings { it.copy(shortcuts = it.shortcuts - sc) } },
                                    onRecent = vm::open, onRecentMore = { detailId = it.id }, onSeeAll = { dlTab = DlTab.DONE; vm.go(Screen.Downloads) },
                                )
                            }
                            Screen.Browser -> BrowserRoute(vm, onMenu = { menu = true }, onMedia = { k ->
                                if (k == MediaKind.IMAGE) vm.imagePicker.value = true else { mediaFilter = k; vm.mediaSheet.value = true }
                            })
                            Screen.Downloads -> {
                                val speed by vm.totalSpeed.collectAsState()
                                val hist by vm.speedHistory.collectAsState()
                                DownloadsScreen(
                                    downloads, speed, hist, vm.todayBytes(downloads), dlTab,
                                    onAdd = { newDl = true }, onPauseAll = vm::pauseAll, onResumeAll = vm::resumeAll,
                                    onPause = vm::pause, onResume = vm::resume, onOpen = vm::open, onDetail = { detailId = it.id },
                                    onStartNow = { vm.schedule(it.id, 0, it.wifiOnly) },
                                )
                            }
                            Screen.Settings -> SettingsScreen(
                                settings, vm.adBlockedToday(), vm::updateSettings, { sheet = it },
                                onBackup = { BackupLauncher.export?.invoke() }, onRestore = { BackupLauncher.import?.invoke() },
                                onClearHistory = { vm.clearHistory() }, onLibrary = { vm.go(Screen.Library) },
                                onReplayTour = { tourStep = 0 },
                                onPrivacy = { vm.go(Screen.Privacy) }, onLicenses = { vm.go(Screen.Licenses) },
                                onPreset = { vm.applyPreset(it) },
                                onRefreshIcons = { vm.refreshShortcutIcons(); ToastFlow.value = null },
                                ytdl = ytdlState, onYtdlUpdate = vm::updateYtdl, onYtdlAuto = vm::setYtdlAutoUpdate, onSpotifyFormat = vm::setSpotifyFormat,
                                battery = batteryExempt, onBattery = vm::openBatterySettings,
                            )
                            Screen.Licenses -> LicensesScreen(onBack = { vm.back() }, onOpen = { vm.openUrl(it, newTab = true) })
                            Screen.Privacy -> PrivacyScreen(settings, vm::updateSettings, onBack = { vm.back() })
                            Screen.Tabs -> {
                                val tabs by vm.tabs.tabs.collectAsState()
                                val cur by vm.tabs.current.collectAsState()
                                TabsScreen(tabs, cur, onSelect = { vm.tabs.select(it); vm.go(Screen.Browser) }, onClose = vm.tabs::close, onNew = vm::newTab, onBack = { vm.back() })
                            }
                            Screen.Vault -> {
                                val unlocked by vm.vaultUnlocked.collectAsState()
                                val items by vm.vaultItems.collectAsState()
                                LaunchedEffect(Unit) { if (!unlocked) vm.requestUnlock() }
                                VaultScreen(!unlocked, items, onUnlock = vm::requestUnlock, onLock = vm::lockVault, onOpen = vm::openVault,
                                    onExport = { vm.exportVault(it) }, onDelete = { vm.deleteVault(it) }, onAdd = { BackupLauncher.vaultPick?.invoke() }, onBack = { vm.back() })
                            }
                            Screen.Library -> {
                                val b by vm.bookmarks.collectAsState()
                                val h by vm.history.collectAsState()
                                LibraryScreen(b, h, onOpen = { vm.openUrl(it, newTab = true) }, onRemoveBookmark = { vm.removeBookmark(it) }, onRemoveHistory = { vm.removeHistory(it) }, onClear = { vm.clearHistory() }, onBack = { vm.back() })
                            }
                            is Screen.Player -> PlayerRoute(s.src, vm)
                        }
                    }
                }
            }

            // Bottom navigation on root screens.
            val rootIndex = roots.indexOf(screen)
            AnimatedVisibility(
                rootIndex >= 0, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(Nova.motion.gentle()) { it }, exit = slideOutVertically(Nova.motion.snappy()) { it },
            ) { BottomNav(rootIndex, { vm.go(roots[it]) }) }

            // Liquid island + its scrim.
            if (screen !is Screen.Player) {
                AnimatedVisibility(island.expanded, enter = fadeIn(Nova.motion.snappy()), exit = fadeOut(Nova.motion.snappy())) {
                    Box(Modifier.fillMaxSize().background(c.scrim).pressable(scale = 1f, haptic = false) { vm.setIslandExpanded(false) })
                }
                // During the tour's island steps a clearly-labelled sample state shows what the island does.
                val shownIsland = when {
                    tourStep >= 0 && TourSteps[tourStep].target == "island" && screen == Screen.Browser && island.mode != app.nova.downloader.ui.components.IslandMode.MEDIA -> IslandState(mediaCount = 3, showMedia = true)
                    tourStep >= 0 && TourSteps[tourStep].target == "island" && island.activeCount == 0 -> IslandState(activeCount = 1, progress = 0.4f, speed = stringResource(R.string.sample))
                    else -> island
                }
                LiquidIsland(
                    shownIsland, top,
                    onToggle = { vm.setIslandExpanded(!island.expanded) },
                    onOpenMedia = { mediaFilter = null; vm.mediaSheet.value = true },
                    onPauseAll = { vm.pauseAll(); vm.setIslandExpanded(false) },
                    onLongPress = { islandMenu = true },
                )
            }

            // Sheets
            val tabs by vm.tabs.tabs.collectAsState()
            val cur by vm.tabs.current.collectAsState()
            val tab = tabs.firstOrNull { it.id == cur }
            val mediaOpen by vm.mediaSheet.collectAsState()
            val pickerOpen by vm.imagePicker.collectAsState()
            val queued by vm.queuedMedia.collectAsState()
            MediaSheet(
                mediaOpen, tab?.media.orEmpty(), app.nova.downloader.browser.AdBlocker.hostOf(tab?.url.orEmpty()).orEmpty().removePrefix("www."), queued,
                settings.bestQuality, settings.connections, mediaFilter,
                onDismiss = { vm.mediaSheet.value = false }, onDownload = { vm.downloadMedia(it) },
                onDownloadAll = { l -> l.filter { it.kind != MediaKind.IMAGE }.forEach { vm.downloadMedia(it) } },
                onImages = { vm.mediaSheet.value = false; vm.imagePicker.value = true },
                onToggleQuality = { vm.updateSettings { it.copy(bestQuality = !it.bestQuality) } }, onConnections = { connsSheet = true },
            )
            ImagePickerSheet(pickerOpen, tab?.media.orEmpty().filter { it.kind == MediaKind.IMAGE }, onDismiss = { vm.imagePicker.value = false }, onDownload = vm::downloadImages)

            val detail = downloads.firstOrNull { it.id == detailId }
            DownloadDetailSheet(
                detail, onDismiss = { detailId = null },
                onPause = { detail?.let { vm.pause(it.id) } }, onResume = { detail?.let { vm.resume(it.id) } },
                onOpen = { detail?.let { detailId = null; vm.open(it) } }, onShare = { detail?.let { vm.share(it) } },
                onCopy = { detail?.let { clipboardMgr.setText(AnnotatedString(it.url)); vm.clipboardDismissed.value = it.url; ToastFlow.value = "link" } },
                onVault = { detail?.let { vm.moveToVault(it); detailId = null } },
                onDelete = { del -> detail?.let { vm.remove(it.id, del); detailId = null } },
                onRename = { n -> detail?.let { vm.rename(it.id, n) } },
                onConnections = { n -> detail?.let { vm.setConnections(it.id, n) } },
                onSchedule = { at, w -> detail?.let { vm.schedule(it.id, at, w); detailId = null } },
            )
            val pickerState by vm.picker.collectAsState()
            FormatPickerSheet(pickerState, onDismiss = vm::dismissPicker, onPick = vm::pickFormat, onMore = vm::pickerLoadMore)
            val spotifyState by vm.spotify.collectAsState()
            SpotifySheet(spotifyState, onDismiss = vm::dismissSpotify, onFormat = vm::setSpotifyFormat, onDownload = vm::downloadSpotify)
            val clip by vm.clipboard.collectAsState()
            NewDownloadSheet(newDl, clip, onDismiss = { newDl = false }) { url, name, vault, wifi, at ->
                newDl = false
                vm.enqueueLink(app.nova.downloader.download.NewDownload(url, fileName = name, toVault = vault, wifiOnly = wifi, scheduledAt = at))
            }
            OptionSheet(
                sheet == SettingSheet.ENGINE, stringResource(R.string.search_engine),
                SearchEngine.entries.map { Option(it.name, it.label, mono = true) }, settings.engine.name, { sheet = null },
                { k -> vm.updateSettings { it.copy(engine = SearchEngine.valueOf(k)) }; sheet = null },
            )
            OptionSheet(
                sheet == SettingSheet.REGION, stringResource(R.string.choose_region),
                Regions.map { Option(it.code, it.name, "${it.code} · ${it.lang}") }, settings.region, { sheet = null },
                { k -> vm.updateSettings { it.copy(region = k) }; sheet = null }, note = stringResource(R.string.region_honest),
            )
            OptionSheet(
                sheet == SettingSheet.LANGUAGE, stringResource(R.string.language),
                AppLanguage.entries.map { Option(it.name, languageLabel(it)) }, settings.language.name, { sheet = null },
                { k -> sheet = null; LanguageSwitch.apply?.invoke(AppLanguage.valueOf(k)) },
            )
            OptionSheet(
                sheet == SettingSheet.SPEED, stringResource(R.string.speed_limit),
                SpeedSteps.map { Option(it.toString(), speedLabel(it), mono = it > 0) }, settings.speedLimitKb.toString(), { sheet = null },
                { k -> vm.updateSettings { it.copy(speedLimitKb = k.toLong()) }; sheet = null },
            )
            OptionSheet(
                connsSheet, stringResource(R.string.connections), (1..16).map { Option(it.toString(), it.toString(), mono = true) }, settings.connections.toString(),
                { connsSheet = false }, { k -> vm.updateSettings { it.copy(connections = k.toInt()) }; connsSheet = false },
            )
            BrowserMenuSheet(
                menu, bookmarked = false, desktop = settings.desktopMode, onDismiss = { menu = false },
                onBookmark = { tab?.let { vm.toggleBookmark(it.url, it.title) }; menu = false; ToastFlow.value = "bookmark" },
                onLibrary = { menu = false; vm.go(Screen.Library) },
                onNewTab = { menu = false; vm.newTab(false) }, onIncognito = { menu = false; vm.newTab(true) },
                onDesktop = { v -> vm.updateSettings { it.copy(desktopMode = v) }; cur?.let { id -> vm.tabs.reload(id) } },
                onShare = { menu = false; tab?.url?.let { ShareText.invoke(it) } },
                onRescan = { menu = false; cur?.let { vm.tabs.rescan(it) } },
                onReload = { menu = false; cur?.let { vm.tabs.reload(it) } },
            )
            AddShortcutSheet(addShortcut, onDismiss = { addShortcut = false }) { n, u ->
                addShortcut = false
                vm.addShortcut(n, u)
            }
            // Island long-press: the actions it would otherwise hide behind the panel.
            IslandActionsSheet(
                islandMenu, island.activeCount, onDismiss = { islandMenu = false },
                onPauseAll = { islandMenu = false; vm.pauseAll() },
                onResumeAll = { islandMenu = false; vm.resumeAll() },
                onOpenDownloads = { islandMenu = false; vm.go(Screen.Downloads) },
            )
            // First download while Nova is still battery-optimised: explain once, then open the system screen.
            val batteryAsk by vm.batterySheet.collectAsState()
            BatterySheet(batteryAsk, app.nova.downloader.Battery.directRequest, onDismiss = vm::dismissBatterySheet, onAllow = vm::openBatterySettings)
            ToastHost()

            if (pages) OnboardingPager(
                onSkip = { endTour() }, onFinish = { pages = false; tourStep = 0 },
                language = settings.language,
                onLanguage = { l -> LanguageSwitch.apply?.invoke(l) },
            )
            if (tourStep >= 0) TourOverlay(
                tourStep, tour.rects[TourSteps[tourStep].target],
                onNext = { if (tourStep >= TourSteps.lastIndex) endTour() else tourStep++ }, onSkip = { endTour() },
            )
            if (intro) IntroAnimation(top, onDone = { intro = false })
        }
    }
}

private fun navTransition(from: Screen, to: Screen, reduced: Boolean): ContentTransform {
    if (reduced) return fadeIn(spring(stiffness = 100_000f)) togetherWith fadeOut(spring(stiffness = 100_000f))
    val fi = roots.indexOf(from); val ti = roots.indexOf(to)
    return if (fi >= 0 && ti >= 0) {
        // Tab switch: soft cross-fade with a slight scale.
        (fadeIn(spring(stiffness = 700f)) + scaleIn(spring(dampingRatio = 0.9f, stiffness = 600f), initialScale = 0.985f)) togetherWith fadeOut(spring(stiffness = 900f))
    } else if (ti < 0) {
        // Push: enters from the reading end.
        (slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) { -it / 6 } + fadeIn(spring(stiffness = 600f))) togetherWith
            (fadeOut(spring(stiffness = 900f)) + scaleOut(spring(stiffness = 600f), targetScale = 0.97f))
    } else {
        (fadeIn(spring(stiffness = 600f)) + scaleIn(spring(stiffness = 600f), initialScale = 0.97f)) togetherWith
            (slideOutHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) { -it / 6 } + fadeOut(spring(stiffness = 900f)))
    }
}

/** Activity-provided hooks (SAF pickers, language switch, share). */
object BackupLauncher { var export: (() -> Unit)? = null; var import: (() -> Unit)? = null; var vaultPick: (() -> Unit)? = null }
object LanguageSwitch { var apply: ((AppLanguage) -> Unit)? = null }
object ShareText { var send: ((String) -> Unit)? = null; fun invoke(s: String) { send?.invoke(s) } }

@Composable
private fun BrowserRoute(vm: AppViewModel, onMenu: () -> Unit, onMedia: (MediaKind?) -> Unit) {
    val tabs by vm.tabs.tabs.collectAsState()
    val cur by vm.tabs.current.collectAsState()
    val full by vm.tabs.fullscreen.collectAsState()
    val tab = tabs.firstOrNull { it.id == cur }
    val s by vm.settings.collectAsState()
    BrowserScreen(
        tab, tabs.size, onAddress = { vm.search(it) }, onBack = { if (cur == null || !vm.tabs.back(cur!!)) vm.back() },
        onTabs = { vm.go(Screen.Tabs) }, onMenu = onMenu, onReload = { cur?.let { vm.tabs.reload(it) } }, onOpenMedia = onMedia,
        privateOn = s.proxyMode != "OFF" && s.proxyHost.isNotBlank(),
        onTogglePrivate = { vm.togglePrivacy() },
    ) { m ->
        val id = cur ?: return@BrowserScreen
        AndroidView(
            factory = { ctx -> FrameLayout(ctx) },
            update = { frame ->
                val wv = vm.tabs.webView(id, frame.context)
                if (wv.parent !== frame) {
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    frame.removeAllViews()
                    frame.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            onRelease = { frame -> frame.removeAllViews() },
            modifier = m,
        )
    }
    full?.let { (view, cb) ->
        BackHandler { cb.onCustomViewHidden(); vm.tabs.fullscreen.value = null }
        AndroidView(factory = { FrameLayout(it).apply { setBackgroundColor(android.graphics.Color.BLACK); (view.parent as? ViewGroup)?.removeView(view); addView(view) } }, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun PlayerRoute(src: PlaySource, vm: AppViewModel) {
    val ctx = LocalContext.current
    val player = remember { ExoPlayer.Builder(ctx).build() }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var speedSheet by remember { mutableStateOf(false) }
    val pos = remember { mutableLongStateOf(0L) }
    val dur = remember { mutableLongStateOf(0L) }
    LaunchedEffect(src.uri) {
        val start = vm.position(src.key)
        player.setMediaItem(MediaItem.fromUri(src.uri))
        player.prepare()
        if (start > 0) player.seekTo(start)
        player.playWhenReady = true
    }
    // Position: read every frame while playing, but only the seek bar's draw reads it.
    LaunchedEffect(player) {
        var lastSave = 0L
        while (true) {
            withFrameMillis { }
            pos.longValue = player.currentPosition
            dur.longValue = player.duration.coerceAtLeast(0)
            if (!player.isPlaying) delay(200)
            if (System.currentTimeMillis() - lastSave > 5_000) { lastSave = System.currentTimeMillis(); vm.savePosition(src.key, pos.longValue, dur.longValue) }
        }
    }
    val life = LocalLifecycleOwner.current
    DisposableEffect(player, life) {
        val l = object : Player.Listener { override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying } }
        player.addListener(l)
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        life.lifecycle.addObserver(obs)
        onDispose {
            vm.savePosition(src.key, player.currentPosition, player.duration)
            life.lifecycle.removeObserver(obs)
            player.removeListener(l)
            player.release()
        }
    }
    Box(Modifier.fillMaxSize()) {
        PlayerChrome(
            src.title, src.kind, src.thumb, src.sharedKey, playing, speed, { pos.longValue }, { dur.longValue },
            onPlayPause = { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } },
            onSeek = { player.seekTo(it); pos.longValue = it }, onSpeed = { speedSheet = true }, onBack = { vm.back() },
        ) { m ->
            if (src.kind != MediaKind.AUDIO) AndroidView(
                factory = { PlayerView(it).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; this.player = player; setShutterBackgroundColor(android.graphics.Color.BLACK) } },
                modifier = m,
            )
        }
        OptionSheet(
            speedSheet, stringResource(R.string.playback_speed), PlaybackSpeeds.map { Option(it.toString(), "${it.toString().removeSuffix(".0")}×", mono = true) }, speed.toString(),
            { speedSheet = false }, { k -> speed = k.toFloat(); player.setPlaybackSpeed(speed); speedSheet = false },
        )
    }
}

@Composable
private fun AddShortcutSheet(visible: Boolean, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    NovaSheet(visible, onDismiss) {
        var name by remember(visible) { mutableStateOf("") }
        var url by remember(visible) { mutableStateOf("") }
        Text(stringResource(R.string.add_shortcut), style = Nova.type.sheetTitle, color = Nova.colors.text)
        Spacer(Modifier.height(Space.lg))
        Field(name, { name = it }, stringResource(R.string.shortcut_name))
        Spacer(Modifier.height(Space.sm))
        Field(url, { url = it }, stringResource(R.string.shortcut_url), ltr = true)
        Spacer(Modifier.height(Space.lg))
        VoltButton(Modifier.fillMaxWidth(), text = stringResource(R.string.save), height = 54.dp, enabled = name.isNotBlank() && url.contains('.'), onClick = { onSave(name.trim(), url.trim()) })
    }
}

/** Why Nova asks to skip battery optimisation, shown once when the first download starts. */
@Composable
fun BatterySheet(visible: Boolean, direct: Boolean, onDismiss: () -> Unit, onAllow: () -> Unit) {
    NovaSheet(visible, onDismiss) {
        Text(stringResource(R.string.battery_title), style = Nova.type.sheetTitle, color = Nova.colors.text)
        Spacer(Modifier.height(Space.sm))
        Text(stringResource(R.string.battery_body), style = Nova.type.body, color = Nova.colors.muted)
        if (!direct) {
            Spacer(Modifier.height(Space.sm))
            Text(stringResource(R.string.battery_body_list), style = Nova.type.caption, color = Nova.colors.muted)
        }
        Spacer(Modifier.height(Space.lg))
        VoltButton(Modifier.fillMaxWidth(), text = stringResource(R.string.battery_allow), height = 54.dp, onClick = onAllow)
        Spacer(Modifier.height(Space.sm))
        Text(
            stringResource(R.string.battery_later), style = Nova.type.bodyStrong, color = Nova.colors.muted,
            modifier = Modifier.fillMaxWidth().pressable(label = stringResource(R.string.battery_later)) { onDismiss() }.padding(vertical = 14.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun IslandActionsSheet(
    visible: Boolean,
    active: Int,
    onDismiss: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    NovaSheet(visible, onDismiss) {
        Text(stringResource(R.string.island_actions), style = Nova.type.sheetTitle, color = Nova.colors.text)
        Spacer(Modifier.height(Space.lg))
        VoltButton(Modifier.fillMaxWidth(), text = stringResource(if (active > 0) R.string.pause_all else R.string.resume_all), height = 52.dp, onClick = { if (active > 0) onPauseAll() else onResumeAll() })
        Spacer(Modifier.height(Space.sm))
        VoltButton(Modifier.fillMaxWidth(), text = stringResource(R.string.open_downloads), height = 52.dp, onClick = onOpenDownloads)
    }
}

@Composable
private fun ToastHost() {
    val msg by ToastFlow.collectAsState()
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(msg) { if (msg != null) { shown = msg; delay(2200); if (ToastFlow.value == msg) ToastFlow.value = null; shown = null } }
    val text = when (val m = shown) { null -> null; "link" -> stringResource(R.string.link_copied); "bookmark" -> stringResource(R.string.bookmark_toggled); else -> m }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(text != null, enter = slideInVertically(Nova.motion.bouncy()) { it } + fadeIn(), exit = slideOutVertically(Nova.motion.snappy()) { it } + fadeOut()) {
            Text(
                text.orEmpty(), style = Nova.type.bodyStrong, color = Nova.colors.bg,
                modifier = Modifier.padding(bottom = LocalInsets.current.bottom + NavHeight + 16.dp).clip(RoundedCornerShape(16.dp)).background(Nova.colors.text).padding(horizontal = 18.dp, vertical = 12.dp),
            )
        }
    }
}

