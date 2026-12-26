package app.nova.downloader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nova.downloader.R
import app.nova.downloader.data.AppSettings
import app.nova.downloader.net.DohProvider
import app.nova.downloader.net.ProxyMode
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.NovaToggle
import app.nova.downloader.ui.components.Segmented
import app.nova.downloader.ui.components.SettingRow
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Radius
import app.nova.downloader.ui.theme.Space

/** One library Nova ships, with the license it is used under. */
@Immutable
data class LicenseEntry(val name: String, val license: String, val url: String)

/**
 * Every third-party dependency in the shipped app and its license, checked against AGPL-3.0:
 * Apache-2.0, MIT, BSD and OFL are all one-way compatible with (A)GPL-3.0, and GPL-3.0 code is
 * explicitly allowed to be combined with AGPL-3.0 work (AGPLv3 §13).
 */
val NovaLicenses: List<LicenseEntry> = listOf(
    LicenseEntry("Nova", "AGPL-3.0-or-later", "https://github.com/luciferee6ih/Nova-download-"),
    LicenseEntry("AndroidX (core, activity, lifecycle, fragment, datastore, work, webkit, biometric, profileinstaller)", "Apache-2.0", "https://developer.android.com/jetpack/androidx"),
    LicenseEntry("Jetpack Compose (ui, foundation, material3, animation, material-icons)", "Apache-2.0", "https://developer.android.com/jetpack/compose"),
    LicenseEntry("AndroidX Room", "Apache-2.0", "https://developer.android.com/training/data-storage/room"),
    LicenseEntry("AndroidX Media3 / ExoPlayer", "Apache-2.0", "https://github.com/androidx/media"),
    LicenseEntry("Kotlin stdlib, coroutines, serialization", "Apache-2.0", "https://github.com/JetBrains/kotlin"),
    LicenseEntry("OkHttp + okio (incl. okhttp-dnsoverhttps)", "Apache-2.0", "https://square.github.io/okhttp/"),
    LicenseEntry("Coil", "Apache-2.0", "https://coil-kt.github.io/coil/"),
    LicenseEntry("KSP", "Apache-2.0", "https://github.com/google/ksp"),
    LicenseEntry("NewPipeExtractor (foss flavor only)", "GPL-3.0", "https://github.com/TeamNewPipe/NewPipeExtractor"),
    LicenseEntry("youtubedl-android: library, ffmpeg, common (foss flavor only)", "GPL-3.0", "https://github.com/JunkFood02/youtubedl-android"),
    LicenseEntry("yt-dlp (foss flavor only)", "Unlicense", "https://github.com/yt-dlp/yt-dlp"),
    LicenseEntry("FFmpeg 7.1 (Termux build, --enable-gpl --enable-version3) bundled by youtubedl-android (foss flavor only)", "GPL-3.0-or-later", "https://ffmpeg.org/legal.html"),
    LicenseEntry("CPython runtime bundled by youtubedl-android (foss flavor only)", "PSF-2.0", "https://docs.python.org/3/license.html"),
    LicenseEntry("mutagen, pycryptodomex, certifi, brotli, websockets (yt-dlp Python deps, foss only)", "GPL-2.0-or-later / BSD / MPL-2.0 / MIT", "https://github.com/yt-dlp/yt-dlp#dependencies"),
    LicenseEntry("QuickJS (yt-dlp JS runtime, foss flavor only)", "MIT", "https://bellard.org/quickjs/"),
    LicenseEntry("Mozilla Rhino (JavaScript engine used by NewPipeExtractor, foss flavor only)", "MPL-2.0", "https://github.com/mozilla/rhino"),
    LicenseEntry("Jackson databind/annotations (foss flavor only)", "Apache-2.0", "https://github.com/FasterXML/jackson"),
    LicenseEntry("Apache Commons IO / Compress (foss flavor only)", "Apache-2.0", "https://commons.apache.org/"),
    LicenseEntry("Estedad font", "SIL OFL 1.1", "https://github.com/aminabedi68/Estedad"),
    LicenseEntry("Space Grotesk font", "SIL OFL 1.1", "https://github.com/floriankarsten/space-grotesk"),
    LicenseEntry("Roborazzi, Robolectric, JUnit, MockWebServer (tests only)", "Apache-2.0 / EPL-1.0", "https://github.com/takahirom/roborazzi"),
)

@Composable
fun LicensesScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val c = Nova.colors
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.licenses), onBack)
        Text(
            stringResource(R.string.licenses_sub),
            style = Nova.type.body, color = c.muted,
            modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
        )
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.gutter)) {
            items(NovaLicenses, key = { it.name }) { e ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp)
                        .clip(RoundedCornerShape(Radius.card)).background(c.s1).padding(14.dp),
                ) {
                    Text(e.name, style = Nova.type.title, color = c.text)
                    Spacer(Modifier.height(2.dp))
                    Text(e.license, style = Nova.type.numCaption, color = c.accent.takeIf { c.isDark } ?: c.text)
                    Text(e.url, style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item { Spacer(Modifier.height(LocalInsets.current.bottom + NavHeight + Space.xl)) }
        }
    }
}

/**
 * Privacy routing: a proxy the owner supplies (HTTP or SOCKS5) for the browser and the downloader,
 * plus DNS-over-HTTPS for Nova's own requests. No VPN, nothing system-wide.
 */
@Composable
fun PrivacyScreen(
    s: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val c = Nova.colors
    var host by remember(s.proxyHost) { mutableStateOf(s.proxyHost) }
    var port by remember(s.proxyPort) { mutableStateOf(if (s.proxyPort > 0) s.proxyPort.toString() else "") }
    var user by remember(s.proxyUser) { mutableStateOf(s.proxyUser) }
    var pass by remember(s.proxyPass) { mutableStateOf(s.proxyPass) }
    val modes = listOf(ProxyMode.OFF, ProxyMode.HTTP, ProxyMode.SOCKS5)
    val modeIndex = modes.indexOfFirst { it.name == s.proxyMode }.coerceAtLeast(0)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader(stringResource(R.string.privacy), onBack)
        Column(Modifier.padding(horizontal = Space.gutter)) {
            Text(stringResource(R.string.privacy_note), style = Nova.type.caption, color = c.muted)
            Spacer(Modifier.height(Space.lg))

            Text(stringResource(R.string.proxy_mode), style = Nova.type.title, color = c.text)
            Spacer(Modifier.height(Space.sm))
            Segmented(
                listOf(stringResource(R.string.proxy_off), stringResource(R.string.proxy_http), stringResource(R.string.proxy_socks)),
                modeIndex, { i -> onChange { it.copy(proxyMode = modes[i].name) } }, Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.lg))

            Field(host, { host = it }, stringResource(R.string.proxy_host), ltr = true)
            Spacer(Modifier.height(Space.sm))
            Field(port, { port = it.filter { ch -> ch.isDigit() }.take(5) }, stringResource(R.string.proxy_port), ltr = true)
            Spacer(Modifier.height(Space.sm))
            Field(user, { user = it }, stringResource(R.string.proxy_user), ltr = true)
            Spacer(Modifier.height(Space.sm))
            Field(pass, { pass = it }, stringResource(R.string.proxy_pass), ltr = true)
            Spacer(Modifier.height(Space.md))
            VoltButton(
                Modifier.fillMaxWidth(), text = stringResource(R.string.save), height = 52.dp,
                onClick = {
                    onChange {
                        it.copy(
                            proxyHost = host.trim(), proxyPort = port.toIntOrNull() ?: 0,
                            proxyUser = user.trim(), proxyPass = pass,
                        )
                    }
                },
            )
            Spacer(Modifier.height(Space.lg))
            Hairline()

            SettingRow(stringResource(R.string.proxy_browser)) {
                NovaToggle(s.proxyBrowser, { v -> onChange { it.copy(proxyBrowser = v) } }, label = stringResource(R.string.proxy_browser))
            }
            SettingRow(stringResource(R.string.proxy_downloads)) {
                NovaToggle(s.proxyDownloads, { v -> onChange { it.copy(proxyDownloads = v) } }, label = stringResource(R.string.proxy_downloads))
            }

            Spacer(Modifier.height(Space.lg))
            Text(stringResource(R.string.doh), style = Nova.type.title, color = c.text)
            Spacer(Modifier.height(Space.sm))
            DohPicker(s.doh) { d -> onChange { it.copy(doh = d) } }
            Spacer(Modifier.height(LocalInsets.current.bottom + NavHeight + Space.xl))
        }
    }
}

@Composable
private fun DohPicker(selected: String, onPick: (String) -> Unit) {
    val c = Nova.colors
    Column(Modifier.fillMaxWidth()) {
        DohProvider.entries.forEach { p ->
            Row(
                Modifier.fillMaxWidth().height(52.dp)
                    .pressable(scale = 0.985f, label = p.label) { onPick(p.name) }
                    .clip(RoundedCornerShape(Radius.button))
                    .background(if (p.name == selected) c.s2 else c.s1)
                    .border(1.dp, if (p.name == selected) (c.accent.takeIf { c.isDark } ?: c.text) else c.hairline, RoundedCornerShape(Radius.button))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(p.label, style = Nova.type.title, color = c.text)
                Text(p.url?.substringAfter("://")?.substringBefore("/") ?: "—", style = Nova.type.numCaption, color = c.muted)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit) {
    val c = Nova.colors
    Column {
        Spacer(Modifier.height(LocalInsets.current.top + Space.island))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.gutter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            IconBox(Icons.Rounded.ArrowBack, stringResource(R.string.back), onClick = onBack)
            Text(title, style = Nova.type.pageTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(Space.md))
    }
}
