package app.nova.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import app.nova.downloader.ui.theme.paletteTokens
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.nova.downloader.data.Corners
import app.nova.downloader.data.NumeralStyle
import app.nova.downloader.data.SearchEngine
import app.nova.downloader.ui.theme.Radius
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nova.downloader.R
import app.nova.downloader.data.AppLanguage
import app.nova.downloader.data.AppSettings
import app.nova.downloader.data.DownloadPreset
import app.nova.downloader.data.HomeLayout
import app.nova.downloader.data.IslandAlign
import app.nova.downloader.data.IslandStyle
import app.nova.downloader.data.ThemeMode
import app.nova.downloader.data.ThemePalette
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.Pill
import app.nova.downloader.ui.components.NovaSheet
import app.nova.downloader.ui.components.NovaSlider
import app.nova.downloader.ui.components.NovaToggle
import app.nova.downloader.ui.components.Segmented
import app.nova.downloader.ui.components.SettingRow
import app.nova.downloader.ui.components.Stepper
import app.nova.downloader.ui.components.ValueChevron
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Space

enum class SettingSheet { ENGINE, REGION, LANGUAGE, SPEED }

/** One row in Settings. label + subtitle are the searchable text. */
@Immutable
private class RowSpec(val label: String, val sub: String, val content: @Composable () -> Unit)

/** One section with its own "restore defaults". reset == null hides the button. */
@Immutable
private class SectionSpec(val title: String, val rows: List<RowSpec>, val reset: ((AppSettings) -> AppSettings)?)

@Composable
private fun spec(label: String, sub: String = "", content: @Composable () -> Unit) = RowSpec(label, sub, content)

@Composable
fun SettingsScreen(
    s: AppSettings,
    adBlockedToday: Int,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onSheet: (SettingSheet) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onClearHistory: () -> Unit,
    onLibrary: () -> Unit,
    onReplayTour: () -> Unit = {},
    onToast: (String) -> Unit = {},
    onPrivacy: () -> Unit = {},
    onLicenses: () -> Unit = {},
    onPreset: (DownloadPreset) -> Unit = {},
    onRefreshIcons: () -> Unit = {},
    /** yt-dlp toolkit state (foss flavor); null hides the section (play flavor). */
    ytdl: app.nova.downloader.YtdlSettingsUi? = null,
    onYtdlUpdate: () -> Unit = {},
    onYtdlAuto: (Boolean) -> Unit = {},
    onSpotifyFormat: (String) -> Unit = {},
    /** Battery-optimisation exemption status; null hides the row (screenshot tests). */
    battery: Boolean? = null,
    onBattery: () -> Unit = {},
    /** Pre-filled search (screenshot tests and deep links into one section). */
    query0: String = "",
) {
    val c = Nova.colors
    var query by rememberSaveable { mutableStateOf(query0) }
    val q = query.trim()

    val appearance = SectionSpec(
        stringResource(R.string.settings_appearance),
        listOf(
            spec(stringResource(R.string.theme), stringResource(R.string.theme_system) + " " + stringResource(R.string.theme_dark) + " " + stringResource(R.string.theme_light)) {
                SettingRow(stringResource(R.string.theme), Modifier.tourTarget("settings")) {
                    Segmented(
                        listOf(stringResource(R.string.theme_system), stringResource(R.string.theme_dark), stringResource(R.string.theme_light)),
                        s.theme.ordinal, { i ->
                            val m = ThemeMode.entries[i]
                            onChange {
                                val p = when {
                                    (m == ThemeMode.LIGHT && it.palette.dark) || (m == ThemeMode.DARK && !it.palette.dark) -> ThemePalette.VOLT
                                    else -> it.palette
                                }
                                it.copy(theme = m, palette = p)
                            }
                        }, Modifier.width(220.dp),
                    )
                }
            },
            spec(stringResource(R.string.palette), stringResource(R.string.palette_desc) + " " + paletteLabel(s.palette) + " Volt Midnight Ember Cherry Sage Cobalt") {
                SettingRow(stringResource(R.string.palette), subtitle = stringResource(R.string.palette_desc)) { ValueChevron(paletteLabel(s.palette)) }
                PalettePicker(s.palette) { p ->
                    onChange { st ->
                        val t = when {
                            p == ThemePalette.VOLT -> st.theme
                            p.dark -> ThemeMode.DARK
                            else -> ThemeMode.LIGHT
                        }
                        st.copy(palette = p, theme = t)
                    }
                }
            },
            spec(stringResource(R.string.amoled), stringResource(R.string.amoled_sub) + " OLED black") {
                SettingRow(stringResource(R.string.amoled), subtitle = stringResource(R.string.amoled_sub)) {
                    NovaToggle(s.amoled, { v -> onChange { it.copy(amoled = v) } }, label = stringResource(R.string.amoled))
                }
            },
            spec(stringResource(R.string.dynamic_color), "Material You wallpaper") {
                SettingRow(stringResource(R.string.dynamic_color), subtitle = "Android 12+") {
                    NovaToggle(s.dynamicColor, { v -> onChange { it.copy(dynamicColor = v) } }, label = stringResource(R.string.dynamic_color))
                }
            },
            spec(stringResource(R.string.font_size), "Text size 90 100 110 120") {
                SettingsChoice(stringResource(R.string.font_size), listOf("90%", "100%", "110%", "120%"), fontIndex(s.fontScale)) { i ->
                    val steps = listOf(0.9f, 1f, 1.1f, 1.2f)
                    onChange { it.copy(fontScale = steps[i]) }
                }
            },
            spec(stringResource(R.string.corners), stringResource(R.string.corners_soft) + " " + stringResource(R.string.corners_default) + " " + stringResource(R.string.corners_sharp)) {
                SettingsChoice(stringResource(R.string.corners), listOf(stringResource(R.string.corners_soft), stringResource(R.string.corners_default), stringResource(R.string.corners_sharp)), s.corners.ordinal) { i ->
                    onChange { it.copy(corners = Corners.entries[i]) }
                }
            },
            spec(stringResource(R.string.numerals), stringResource(R.string.numerals_persian) + " " + stringResource(R.string.numerals_latin)) {
                SettingsChoice(stringResource(R.string.numerals), listOf(stringResource(R.string.numerals_persian), stringResource(R.string.numerals_latin)), s.numerals.ordinal) { i ->
                    onChange { it.copy(numerals = NumeralStyle.entries[i]) }
                }
            },
            spec(stringResource(R.string.language), "English فارسی") {
                SettingRow(stringResource(R.string.language), onClick = { onSheet(SettingSheet.LANGUAGE) }) { ValueChevron(languageLabel(s.language)) }
            },
        ),
    ) { it.copy(theme = ThemeMode.DARK, palette = ThemePalette.VOLT, amoled = false, dynamicColor = false, fontScale = 1f, corners = Corners.DEFAULT, numerals = NumeralStyle.PERSIAN, language = AppLanguage.SYSTEM) }

    val home = SectionSpec(
        stringResource(R.string.settings_home),
        listOf(
            spec(stringResource(R.string.recent_count), stringResource(R.string.recent_count_sub)) {
                SettingsChoice(stringResource(R.string.recent_count), listOf("3", "5", "10"), selected = listOf(3, 5, 10).indexOf(s.recentCount).coerceAtLeast(0), subtitle = stringResource(R.string.recent_count_sub)) { i ->
                    onChange { it.copy(recentCount = listOf(3, 5, 10)[i]) }
                }
            },
            spec(stringResource(R.string.library), stringResource(R.string.shortcuts)) {
                SettingRow(stringResource(R.string.library), onClick = onLibrary) { ValueChevron("") }
            },
        ),
    ) { it.copy(recentCount = 3, shortcuts = app.nova.downloader.data.DefaultShortcuts) }

    val browser = SectionSpec(
        stringResource(R.string.settings_browser),
        listOf(
            spec(stringResource(R.string.search_engine), "Google Bing DuckDuckGo Brave") {
                SettingRow(stringResource(R.string.search_engine), onClick = { onSheet(SettingSheet.ENGINE) }) { ValueChevron(s.engine.label, mono = true) }
            },
            spec(stringResource(R.string.choose_region), stringResource(R.string.region_desc)) {
                SettingRow(stringResource(R.string.choose_region), subtitle = stringResource(R.string.region_desc), onClick = { onSheet(SettingSheet.REGION) }) { ValueChevron(s.region, mono = true) }
            },
            spec(stringResource(R.string.ad_blocker), stringResource(R.string.blocked_today, L10n.num(adBlockedToday))) {
                SettingRow(stringResource(R.string.ad_blocker), subtitle = stringResource(R.string.blocked_today, L10n.num(adBlockedToday))) {
                    NovaToggle(s.adBlock, { v -> onChange { it.copy(adBlock = v) } }, label = stringResource(R.string.ad_blocker))
                }
            },
            spec(stringResource(R.string.desktop_mode)) {
                SettingRow(stringResource(R.string.desktop_mode)) { NovaToggle(s.desktopMode, { v -> onChange { it.copy(desktopMode = v) } }, label = stringResource(R.string.desktop_mode)) }
            },
            spec(stringResource(R.string.block_popups)) {
                SettingRow(stringResource(R.string.block_popups)) { NovaToggle(s.blockPopups, { v -> onChange { it.copy(blockPopups = v) } }, label = stringResource(R.string.block_popups)) }
            },
            spec(stringResource(R.string.clipboard_watch), stringResource(R.string.clipboard_watch_sub)) {
                SettingRow(stringResource(R.string.clipboard_watch), subtitle = stringResource(R.string.clipboard_watch_sub)) {
                    NovaToggle(s.clipboardWatch, { v -> onChange { it.copy(clipboardWatch = v) } }, label = stringResource(R.string.clipboard_watch))
                }
            },
        ),
    ) { it.copy(engine = SearchEngine.GOOGLE, region = "US", adBlock = true, desktopMode = false, blockPopups = true, clipboardWatch = true) }

    val downloads = SectionSpec(
        stringResource(R.string.settings_downloads),
        listOf(
            spec(stringResource(R.string.download_preset), stringResource(R.string.preset_battery) + " " + stringResource(R.string.preset_balanced) + " " + stringResource(R.string.preset_turbo)) {
                SettingsChoice(
                    stringResource(R.string.download_preset),
                    listOf(stringResource(R.string.preset_battery), stringResource(R.string.preset_balanced), stringResource(R.string.preset_turbo), stringResource(R.string.preset_custom)),
                    s.preset.ordinal,
                ) { i -> onPreset(DownloadPreset.entries[i]) }
            },
            spec(stringResource(R.string.max_parallel), "1 2 3 4 5 6") {
                SettingRow(stringResource(R.string.max_parallel)) {
                    Stepper(s.maxParallel, 1..6, { v -> onChange { it.copy(maxParallel = v) } }, stringResource(R.string.decrease), stringResource(R.string.increase))
                }
            },
            spec(stringResource(R.string.connections) + " " + stringResource(R.string.dynamic_split_note)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.connections), style = Nova.type.title.copy(fontSize = Nova.type.body.fontSize), color = c.text)
                        Text(stringResource(R.string.dynamic_split_note), style = Nova.type.caption, color = c.muted)
                    }
                    NovaSlider(s.connections, 1..16, { v -> onChange { it.copy(connections = v) } }, Modifier.width(150.dp), label = stringResource(R.string.connections))
                    Text(s.connections.toString(), style = Nova.type.numLarge, color = c.text, modifier = Modifier.width(28.dp))
                }
                Hairline()
            },
            spec(stringResource(R.string.wifi_only)) {
                SettingRow(stringResource(R.string.wifi_only)) { NovaToggle(s.wifiOnly, { v -> onChange { it.copy(wifiOnly = v) } }, label = stringResource(R.string.wifi_only)) }
            },
            *listOfNotNull(battery?.let { exempt ->
                spec(stringResource(R.string.battery_setting), stringResource(R.string.battery_setting_sub)) {
                    SettingRow(stringResource(R.string.battery_setting), subtitle = stringResource(R.string.battery_setting_sub), onClick = onBattery) {
                        ValueChevron(stringResource(if (exempt) R.string.battery_on else R.string.battery_off))
                    }
                }
            }).toTypedArray(),
            spec(stringResource(R.string.speed_limit), stringResource(R.string.unlimited)) {
                SettingRow(stringResource(R.string.speed_limit), onClick = { onSheet(SettingSheet.SPEED) }) { ValueChevron(speedLabel(s.speedLimitKb)) }
            },
            spec(stringResource(R.string.auto_retry)) {
                SettingRow(stringResource(R.string.auto_retry)) { NovaToggle(s.autoRetry, { v -> onChange { it.copy(autoRetry = v) } }, label = stringResource(R.string.auto_retry)) }
            },
            spec(stringResource(R.string.auto_sort), stringResource(R.string.auto_sort_sub)) {
                SettingRow(stringResource(R.string.auto_sort), subtitle = stringResource(R.string.auto_sort_sub)) {
                    NovaToggle(s.autoSort, { v -> onChange { it.copy(autoSort = v) } }, label = stringResource(R.string.auto_sort))
                }
            },
            spec(stringResource(R.string.save_location), "Download/Nova") {
                SettingRow(stringResource(R.string.save_location)) { ValueChevron("Download/Nova", mono = true) }
            },
        ),
    ) { it.copy(maxParallel = 3, connections = 4, wifiOnly = false, speedLimitKb = 0, autoRetry = true, autoSort = true, bestQuality = true) }

    val data = SectionSpec(
        stringResource(R.string.settings_data),
        listOf(
            spec(stringResource(R.string.backup), stringResource(R.string.backup_sub) + " JSON") {
                SettingRow(stringResource(R.string.backup), subtitle = stringResource(R.string.backup_sub), onClick = onBackup) { ValueChevron("JSON", mono = true) }
            },
            spec(stringResource(R.string.restore)) { SettingRow(stringResource(R.string.restore), onClick = onRestore) { } },
            spec(stringResource(R.string.clear_history)) { SettingRow(stringResource(R.string.clear_history), onClick = onClearHistory) { } },
        ),
        null,
    )

    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val openLink: (String) -> Unit = { u -> runCatching { uri.openUri(u) } }
    val about = SectionSpec(
        stringResource(R.string.settings_about),
        listOf(
            spec(stringResource(R.string.about_channel), stringResource(R.string.about_channel_sub) + " Telegram") {
                SettingRow(stringResource(R.string.about_channel), subtitle = stringResource(R.string.about_channel_sub), onClick = { openLink(CommunityLinks.CHANNEL) }) { ValueChevron("@theacproject", mono = true) }
            },
            spec(stringResource(R.string.about_group), stringResource(R.string.about_group_sub) + " Telegram") {
                SettingRow(stringResource(R.string.about_group), subtitle = stringResource(R.string.about_group_sub), onClick = { openLink(CommunityLinks.GROUP) }) { ValueChevron("@theacprojectgp", mono = true) }
            },
            spec(stringResource(R.string.replay_tour), stringResource(R.string.replay_tour_sub)) {
                SettingRow(stringResource(R.string.replay_tour), subtitle = stringResource(R.string.replay_tour_sub), onClick = onReplayTour) { ValueChevron("") }
            },
            spec(stringResource(R.string.licenses), stringResource(R.string.licenses_sub) + " AGPL") {
                SettingRow(stringResource(R.string.licenses), subtitle = stringResource(R.string.licenses_sub), onClick = onLicenses) { ValueChevron("AGPL-3.0", mono = true) }
            },
        ),
        null,
    )

    val personalization = SectionSpec(
        stringResource(R.string.personalization),
        listOf(
            spec(stringResource(R.string.island_style), stringResource(R.string.island_style_liquid) + " " + stringResource(R.string.island_style_pill) + " " + stringResource(R.string.island_style_minimal)) {
                SettingsChoice(
                    stringResource(R.string.island_style),
                    listOf(stringResource(R.string.island_style_liquid), stringResource(R.string.island_style_pill), stringResource(R.string.island_style_minimal), stringResource(R.string.island_style_off)),
                    s.islandStyle.ordinal,
                ) { i -> onChange { it.copy(islandStyle = IslandStyle.entries[i]) } }
            },
            spec(stringResource(R.string.island_position), stringResource(R.string.pos_center)) {
                SettingsChoice(
                    stringResource(R.string.island_position),
                    listOf(stringResource(R.string.pos_start), stringResource(R.string.pos_center), stringResource(R.string.pos_end)),
                    s.islandAlign.ordinal,
                ) { i -> onChange { it.copy(islandAlign = IslandAlign.entries[i]) } }
            },
            spec(stringResource(R.string.home_layout), stringResource(R.string.layout_comfortable) + " " + stringResource(R.string.layout_compact)) {
                SettingsChoice(
                    stringResource(R.string.home_layout),
                    listOf(stringResource(R.string.layout_comfortable), stringResource(R.string.layout_compact)),
                    s.homeLayout.ordinal,
                ) { i -> onChange { it.copy(homeLayout = HomeLayout.entries[i]) } }
            },
            spec(stringResource(R.string.show_shortcuts)) {
                SettingRow(stringResource(R.string.show_shortcuts)) { NovaToggle(s.showShortcuts, { v -> onChange { it.copy(showShortcuts = v) } }, label = stringResource(R.string.show_shortcuts)) }
            },
            spec(stringResource(R.string.show_recent)) {
                SettingRow(stringResource(R.string.show_recent)) { NovaToggle(s.showRecent, { v -> onChange { it.copy(showRecent = v) } }, label = stringResource(R.string.show_recent)) }
            },
            spec(stringResource(R.string.show_stats)) {
                SettingRow(stringResource(R.string.show_stats)) { NovaToggle(s.showStats, { v -> onChange { it.copy(showStats = v) } }, label = stringResource(R.string.show_stats)) }
            },
            spec(stringResource(R.string.film_grain)) {
                SettingRow(stringResource(R.string.film_grain)) { NovaToggle(s.grain, { v -> onChange { it.copy(grain = v) } }, label = stringResource(R.string.film_grain)) }
            },
            spec(stringResource(R.string.haptics)) {
                SettingRow(stringResource(R.string.haptics)) { NovaToggle(s.haptics, { v -> onChange { it.copy(haptics = v) } }, label = stringResource(R.string.haptics)) }
            },
            spec(stringResource(R.string.reduce_motion)) {
                SettingRow(stringResource(R.string.reduce_motion)) { NovaToggle(s.reduceMotion, { v -> onChange { it.copy(reduceMotion = v) } }, label = stringResource(R.string.reduce_motion)) }
            },
            spec(stringResource(R.string.intro_every_launch)) {
                SettingRow(stringResource(R.string.intro_every_launch)) { NovaToggle(s.introEveryLaunch, { v -> onChange { it.copy(introEveryLaunch = v) } }, label = stringResource(R.string.intro_every_launch)) }
            },
            spec(stringResource(R.string.shortcut_icons)) {
                SettingRow(stringResource(R.string.shortcut_icons), onClick = onRefreshIcons) { ValueChevron("") }
            },
        ),
    ) {
        it.copy(
            islandStyle = IslandStyle.LIQUID, islandAlign = IslandAlign.CENTER, homeLayout = HomeLayout.COMFORTABLE,
            showShortcuts = true, showRecent = true, showStats = true, grain = true, haptics = true,
            reduceMotion = false, introEveryLaunch = false, accentHex = "",
        )
    }

    val privacy = SectionSpec(
        stringResource(R.string.privacy),
        listOf(
            spec(stringResource(R.string.privacy), stringResource(R.string.privacy_sub) + " proxy socks5 tor dns doh") {
                SettingRow(stringResource(R.string.privacy), subtitle = stringResource(R.string.privacy_sub), onClick = onPrivacy) {
                    ValueChevron(if (s.proxyMode == "OFF") stringResource(R.string.proxy_off) else s.proxyMode, mono = true)
                }
            },
        ),
        null,
    )

    val extractors = ytdl?.let { y ->
        SectionSpec(
            stringResource(R.string.settings_extractors),
            listOf(
                spec(stringResource(R.string.ytdl_title), "yt-dlp ffmpeg update " + stringResource(R.string.ytdl_sub)) {
                    SettingRow(stringResource(R.string.ytdl_title), subtitle = stringResource(R.string.ytdl_sub) + " · " + (y.version ?: stringResource(R.string.ytdl_bundled)), onClick = onYtdlUpdate) {
                        ValueChevron(stringResource(if (y.updating) R.string.ytdl_updating else R.string.ytdl_update))
                    }
                },
                spec(stringResource(R.string.ytdl_auto), "yt-dlp") {
                    SettingRow(stringResource(R.string.ytdl_auto), subtitle = stringResource(R.string.ytdl_auto_sub)) {
                        NovaToggle(y.autoUpdate, onYtdlAuto, label = stringResource(R.string.ytdl_auto))
                    }
                },
                spec(stringResource(R.string.spotify_format_setting), "Spotify M4A MP3 yt-dlp") {
                    SettingRow(stringResource(R.string.spotify_format_setting), subtitle = stringResource(R.string.spotify_format_sub)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill("M4A", selected = y.spotifyFormat == "m4a", onClick = { onSpotifyFormat("m4a") })
                            Pill("MP3", selected = y.spotifyFormat == "mp3", onClick = { onSpotifyFormat("mp3") })
                        }
                    }
                },
            ),
            null,
        )
    }

    val sections = listOfNotNull(appearance, personalization, home, browser, downloads, extractors, privacy, data, about)
    val visible = sections.map { sec ->
        val rows = if (q.isEmpty()) sec.rows else sec.rows.filter {
            it.label.contains(q, true) || it.sub.contains(q, true) || sec.title.contains(q, true)
        }
        sec to rows
    }.filter { it.second.isNotEmpty() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)) {
        Spacer(Modifier.height(LocalInsets.current.top + Space.xl))
        Text(stringResource(R.string.nav_settings), style = Nova.type.pageTitle.copy(fontSize = Nova.type.pageTitle.fontSize * 1.15f), color = c.text)
        Spacer(Modifier.height(Space.md))
        SettingsSearch(query, { query = it })
        if (visible.isEmpty()) {
            Spacer(Modifier.height(Space.xxl))
            Text(stringResource(R.string.settings_no_results, query.trim()), style = Nova.type.body, color = c.muted, modifier = Modifier.fillMaxWidth())
        }
        visible.forEach { (sec, rows) ->
            Section(sec.title)
            rows.forEach { it.content() }
            val reset = sec.reset
            if (reset != null && q.isEmpty()) {
                Spacer(Modifier.height(Space.md))
                val done = stringResource(R.string.reset_done)
                Pill(stringResource(R.string.reset_section), modifier = Modifier.fillMaxWidth(), height = 44.dp, icon = Icons.Rounded.Refresh, textStyle = Nova.type.bodyStrong) {
                    onChange { reset(it) }
                    onToast(done)
                }
            }
        }
        Text(stringResource(R.string.about_text, app.nova.downloader.BuildConfig.VERSION_NAME), style = Nova.type.caption, color = c.muted, modifier = Modifier.padding(vertical = Space.lg))
        Spacer(Modifier.height(LocalInsets.current.bottom + NavHeight + Space.xl))
    }
}

private fun fontIndex(f: Float): Int = listOf(0.9f, 1f, 1.1f, 1.2f).indexOfFirst { kotlin.math.abs(it - f) < 0.021f }.coerceAtLeast(0)

@Composable
private fun SettingsSearch(value: String, onChange: (String) -> Unit) {
    val c = Nova.colors
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(Radius.field)).background(c.s1)
            .border(1.dp, c.hairline, RoundedCornerShape(Radius.field)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = c.muted, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(stringResource(R.string.settings_search_hint), style = Nova.type.body, color = c.muted, maxLines = 1)
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = Nova.type.body.copy(color = c.text),
                cursorBrush = SolidColor(c.accent.takeIf { c.isDark } ?: c.text),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search settings" },
            )
        }
        if (value.isNotEmpty()) IconBox(Icons.Rounded.Close, stringResource(R.string.back), size = 34.dp, bg = Color.Transparent, iconSize = 18.dp, onClick = { onChange("") })
    }
}

/** A labelled 2–4 way choice row (font size, corners, digits, recent count). */
@Composable
private fun SettingsChoice(title: String, options: List<String>, selected: Int = 0, subtitle: String? = null, onPick: (Int) -> Unit) {
    val c = Nova.colors
    val sel = selected
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, style = Nova.type.title, color = c.text)
        if (subtitle != null) Text(subtitle, style = Nova.type.caption, color = c.muted)
        Spacer(Modifier.height(8.dp))
        Segmented(options, sel, onPick, Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
    }
    Hairline()
}

@Composable
fun paletteLabel(p: ThemePalette): String = stringResource(
    when (p) {
        ThemePalette.VOLT -> R.string.palette_volt
        ThemePalette.MIDNIGHT -> R.string.palette_midnight
        ThemePalette.EMBER -> R.string.palette_ember
        ThemePalette.CHERRY -> R.string.palette_cherry
        ThemePalette.SAGE -> R.string.palette_sage
        ThemePalette.COBALT -> R.string.palette_cobalt
    }
)

@Composable
private fun PalettePicker(selected: ThemePalette, onPick: (ThemePalette) -> Unit) {
    val c = Nova.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ThemePalette.entries.forEach { p ->
            val tok = paletteTokens(p)
            val sel = p == selected
            Column(
                Modifier.width(104.dp).pressable(scale = 0.97f, label = paletteLabel(p)) { onPick(p) }
                    .clip(RoundedCornerShape(16.dp)).background(tok.bg)
                    .border(if (sel) 2.dp else 1.dp, if (sel) c.accent else tok.hairline, RoundedCornerShape(16.dp))
                    .padding(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(7.dp)).background(tok.accent))
                    if (sel) Icon(Icons.Rounded.Check, null, tint = tok.accent, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(paletteLabel(p), style = Nova.type.caption, color = tok.text, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf(tok.accent, tok.s2, tok.s3).forEach { Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(it)) }
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Section(t: String) {
    Spacer(Modifier.height(Space.xxl))
    Text(t, style = Nova.type.label, color = Nova.colors.muted2)
    Spacer(Modifier.height(Space.xs))
}

@Composable
fun languageLabel(l: AppLanguage) = when (l) {
    AppLanguage.SYSTEM -> stringResource(R.string.theme_system)
    AppLanguage.FA -> "فارسی"
    AppLanguage.EN -> "English"
}

@Composable
fun speedLabel(kb: Long) = if (kb <= 0) stringResource(R.string.unlimited) else if (kb >= 1024) "${kb / 1024} MB/s" else "$kb KB/s"

val SpeedSteps = listOf(0L, 256L, 512L, 1024L, 2048L, 5120L, 10240L)

@Immutable
data class Option(val key: String, val label: String, val sub: String? = null, val mono: Boolean = false)

@Composable
fun OptionSheet(visible: Boolean, title: String, options: List<Option>, selected: String, onDismiss: () -> Unit, onPick: (String) -> Unit, note: String? = null) {
    NovaSheet(visible, onDismiss) {
        val c = Nova.colors
        Text(title, style = Nova.type.sheetTitle, color = c.text)
        if (note != null) Text(note, style = Nova.type.caption, color = c.muted, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(Space.md))
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            items(options, key = { it.key }) { o ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).pressable(scale = 0.985f, label = o.label) { onPick(o.key) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(o.label, style = if (o.mono) Nova.type.numTitle else Nova.type.title, color = c.text)
                        if (o.sub != null) Text(o.sub, style = Nova.type.caption, color = c.muted)
                    }
                    if (o.key == selected) Icon(Icons.Rounded.Check, null, tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(22.dp))
                }
                Hairline()
            }
        }
    }
}

/** Community links shown in Settings → About and on the last onboarding page. */
object CommunityLinks {
    const val CHANNEL = "https://t.me/theacproject"
    const val GROUP = "https://t.me/theacprojectgp"
}
