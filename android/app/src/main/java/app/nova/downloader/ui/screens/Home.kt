package app.nova.downloader.ui.screens

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.nova.downloader.DownloadUi
import app.nova.downloader.R
import app.nova.downloader.browser.LinkExtractor
import app.nova.downloader.data.Shortcut
import app.nova.downloader.download.Fmt
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.SectionLabel
import app.nova.downloader.ui.components.Thumb
import app.nova.downloader.ui.components.VaultIcon
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.components.sharedElementKey
import app.nova.downloader.ui.components.staggerIn
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Radius
import app.nova.downloader.ui.theme.Space
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
data class HomeUi(
    val region: String,
    val clipboard: String?,
    val vaultCount: Int,
    val vaultLocked: Boolean,
    val scheduledCount: Int,
    val nextSchedule: Long,
    val shortcuts: List<Shortcut>,
    val recent: List<DownloadUi>,
    val now: Long = System.currentTimeMillis(),
    val recentCount: Int = 3,
    val showShortcuts: Boolean = true,
    val showRecent: Boolean = true,
    val compact: Boolean = false,
)

@Composable
fun HomeScreen(
    ui: HomeUi,
    onSearch: (String) -> Unit,
    onRegion: () -> Unit,
    onClipboard: (String) -> Unit,
    onClipboardDismiss: () -> Unit,
    onNewDownload: () -> Unit,
    onVault: () -> Unit,
    onSchedule: () -> Unit,
    onShortcut: (Shortcut) -> Unit,
    onAddShortcut: () -> Unit,
    onRemoveShortcut: (Shortcut) -> Unit,
    onRecent: (DownloadUi) -> Unit,
    onRecentMore: (DownloadUi) -> Unit,
    onSeeAll: () -> Unit,
) {
    val c = Nova.colors
    val t = Nova.type
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter),
    ) {
        Spacer(Modifier.height(LocalInsets.current.top + Space.island))
        // Wordmark + vault
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                buildAnnotatedString { append("\u2066nova"); withStyle(SpanStyle(color = c.accent.takeIf { c.isDark } ?: c.text)) { append(".") }; append("\u2069") },
                style = t.numLarge, color = c.text,
                modifier = Modifier.semantics { contentDescription = "Nova" },
            )
            IconBox(VaultIcon, stringResource(R.string.vault), size = 44.dp, radius = 14.dp, iconSize = 20.dp, onClick = onVault)
        }
        if (!ui.compact) {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.home_headline), style = t.headline, color = c.text)
        }
        Spacer(Modifier.height(if (ui.compact) Space.md else Space.gutter))
        SearchField(ui.region, onSearch, onRegion)
        Spacer(Modifier.height(14.dp))

        // Bento
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ClipboardCard(ui.clipboard, onClipboard, onClipboardDismiss, onNewDownload, Modifier.weight(1.25f).fillMaxHeight().tourTarget("clipboard"))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallCard(
                    icon = VaultIcon, corner = stringResource(if (ui.vaultLocked) R.string.locked else R.string.unlocked), cornerMono = false,
                    title = stringResource(R.string.vault), sub = stringResource(R.string.vault_files, L10n.num(ui.vaultCount)), onClick = onVault,
                )
                val time = if (ui.nextSchedule > 0) SimpleDateFormat("HH:mm", Locale.US).format(Date(ui.nextSchedule)) else "—"
                SmallCard(
                    icon = Icons.Outlined.DarkMode, corner = time, cornerMono = true,
                    title = stringResource(R.string.schedule),
                    sub = if (ui.scheduledCount > 0) stringResource(R.string.schedule_files, L10n.num(ui.scheduledCount)) else stringResource(R.string.schedule_none),
                    onClick = onSchedule,
                )
            }
        }

        Spacer(Modifier.height(Space.lg))
        var editing by rememberSaveable { mutableStateOf(false) }
        if (ui.showShortcuts) {
        SectionLabel(stringResource(R.string.shortcuts)) {
            Text(
                stringResource(if (editing) R.string.done else R.string.edit), style = t.caption, color = c.muted,
                modifier = Modifier.heightIn(min = 40.dp).pressable { editing = !editing }.padding(horizontal = 4.dp, vertical = 10.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().tourTarget("shortcuts"), horizontalArrangement = Arrangement.SpaceBetween) {
            ui.shortcuts.take(5).forEachIndexed { i, s -> ShortcutTile(s, editing, { onShortcut(s) }, { onRemoveShortcut(s) }, Modifier.staggerIn(i)) }
            repeat((5 - ui.shortcuts.size).coerceAtLeast(0)) { Spacer(Modifier.width(62.dp)) }
            AddTile(onAddShortcut)
        }
        }

        if (ui.showRecent) {
        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.recent)) {
            Text(
                stringResource(R.string.see_all), style = t.button.copy(fontSize = t.caption.fontSize),
                color = if (c.isDark) c.accent else c.text,
                modifier = Modifier.heightIn(min = 40.dp).pressable { onSeeAll() }.padding(horizontal = 4.dp, vertical = 10.dp),
            )
        }
        if (ui.recent.isEmpty()) {
            Text(stringResource(R.string.recent_empty), style = t.caption, color = c.muted, modifier = Modifier.padding(vertical = Space.md))
        }
        ui.recent.take(ui.recentCount).forEachIndexed { i, d ->
            androidx.compose.runtime.key(d.id) {
                RecentRow(d, ui.now, { onRecent(d) }, { onRecentMore(d) }, Modifier.staggerIn(i + 5))
            }
        }
        }
        Spacer(Modifier.height(LocalInsets.current.bottom + NavHeight + Space.lg))
    }
}

@Composable
private fun SearchField(region: String, onSearch: (String) -> Unit, onRegion: () -> Unit) {
    val c = Nova.colors
    var q by rememberSaveable { mutableStateOf("") }
    Row(
        Modifier.tourTarget("search").fillMaxWidth().height(58.dp).clip(RoundedCornerShape(Radius.field)).background(c.s1)
            .border(1.dp, c.hairline, RoundedCornerShape(Radius.field)).padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = c.text, modifier = Modifier.size(21.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (q.isEmpty()) Text(stringResource(R.string.search_hint), style = Nova.type.body, color = c.muted, maxLines = 1)
            BasicTextField(
                q, { q = it }, singleLine = true,
                textStyle = Nova.type.body.copy(color = c.text, textDirection = TextDirection.Content),
                cursorBrush = SolidColor(c.accent.takeIf { c.isDark } ?: c.text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSearch(q) }, onSearch = { onSearch(q) }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search" },
            )
        }
        Row(
            Modifier.height(42.dp).pressable(label = stringResource(R.string.choose_region)) { onRegion() }.clip(RoundedCornerShape(12.dp)).background(c.s2).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.Language, null, tint = c.text, modifier = Modifier.size(16.dp))
            Text(region, style = Nova.type.numTitle, color = c.text)
        }
    }
}

@Composable
private fun ClipboardCard(url: String?, onDownload: (String) -> Unit, onDismiss: () -> Unit, onNew: () -> Unit, modifier: Modifier) {
    val c = Nova.colors
    Column(
        modifier.heightIn(min = 160.dp).pressable(scale = 0.98f) { if (url != null) onDownload(url) else onNew() }
            .clip(RoundedCornerShape(Radius.card)).background(c.accent).padding(Space.lg),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(if (url != null) R.string.from_clipboard else R.string.new_download), style = Nova.type.button.copy(fontSize = Nova.type.caption.fontSize), color = c.onAccent.copy(alpha = 0.75f))
            if (url != null) Icon(Icons.Rounded.Close, stringResource(R.string.dismiss), tint = c.onAccent, modifier = Modifier.size(40.dp).pressable { onDismiss() }.padding(10.dp))
            else Icon(Icons.Outlined.ContentPaste, null, tint = c.onAccent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(Space.md))
        Text(
            if (url != null) LinkExtractor.pretty(url) else stringResource(R.string.clipboard_empty),
            style = if (url != null) Nova.type.numTitle.copy(textAlign = TextAlign.End, textDirection = TextDirection.Ltr) else Nova.type.bodyStrong,
            color = c.onAccent, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.md))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(if (url != null) R.string.quick_download else R.string.paste_link_short), style = Nova.type.title, color = c.onAccent)
            Box(Modifier.size(52.dp).clip(CircleShape).background(c.onAccent), contentAlignment = Alignment.Center) {
                Icon(if (url != null) Icons.Rounded.Download else Icons.Rounded.Add, null, tint = c.accent, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun SmallCard(icon: androidx.compose.ui.graphics.vector.ImageVector, corner: String, cornerMono: Boolean, title: String, sub: String, onClick: () -> Unit) {
    val c = Nova.colors
    Column(
        Modifier.fillMaxWidth().pressable(scale = 0.98f, label = title) { onClick() }.clip(RoundedCornerShape(Radius.card)).background(c.s1)
            .border(1.dp, c.hairline, RoundedCornerShape(Radius.card)).padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = c.text, modifier = Modifier.size(20.dp))
            Text(corner, style = if (cornerMono) Nova.type.numCaption else Nova.type.caption, color = c.muted)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = Nova.type.title, color = c.text)
        Text(sub, style = Nova.type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ShortcutTile(s: Shortcut, editing: Boolean, onClick: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
    val c = Nova.colors
    Column(modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Box(
                Modifier.size(54.dp).pressable(label = s.name) { if (editing) onRemove() else onClick() }.clip(RoundedCornerShape(Radius.tile)).background(c.s1)
                    .border(1.dp, c.hairline, RoundedCornerShape(Radius.tile)),
                contentAlignment = Alignment.Center,
            ) {
                val letter = app.nova.downloader.browser.SiteIcons.letterFor(s.name, s.url)
                if (s.icon != null) {
                    // The site's own icon (fetched when the shortcut was added); the letter stays
                    // underneath and shows whenever the file is missing or can't be decoded.
                    Text(letter, style = Nova.type.numLarge.copy(fontSize = Nova.type.numLarge.fontSize * 1.05f), color = c.text)
                    coil.compose.AsyncImage(
                        model = java.io.File(s.icon), contentDescription = null,
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                } else {
                    Text(letter, style = Nova.type.numLarge.copy(fontSize = Nova.type.numLarge.fontSize * 1.05f), color = c.text)
                }
            }
            androidx.compose.animation.AnimatedVisibility(editing, Modifier.align(Alignment.TopEnd)) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(c.error), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.delete), tint = c.bg, modifier = Modifier.size(13.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(s.name, style = Nova.type.numCaption.copy(fontSize = Nova.type.label.fontSize), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    val c = Nova.colors
    Column(Modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(54.dp).pressable(label = stringResource(R.string.add_shortcut)) { onClick() }.drawBehind {
                drawRoundRect(c.muted2, cornerRadius = CornerRadius(18.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
            },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, null, tint = c.muted) }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.add), style = Nova.type.caption.copy(fontSize = Nova.type.label.fontSize), color = c.muted, maxLines = 1)
    }
}

@Composable
fun RecentRow(d: DownloadUi, now: Long, onClick: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val c = Nova.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).pressable(scale = 0.985f, label = d.name) { onClick() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumb(d.thumb, d.kind, 48.dp, Modifier.sharedElementKey("thumb-${d.id}"))
        Column(Modifier.weight(1f)) {
            Text(d.name.substringBeforeLast('.').ifBlank { d.name }, style = Nova.type.numTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = d.name.substringAfterLast('.', "").uppercase().ifBlank { "FILE" } + " · " + Fmt.bytes(d.total)
            Row {
                Text(L10n.ltr(meta), style = Nova.type.numCaption, color = c.muted, maxLines = 1)
                Text(" · " + relative(d.finishedAt.takeIf { it > 0 } ?: d.createdAt, now), style = Nova.type.caption, color = c.muted, maxLines = 1)
            }
        }
        Icon(Icons.Rounded.MoreVert, stringResource(R.string.more), tint = c.muted, modifier = Modifier.size(44.dp).pressable { onMore() }.padding(12.dp))
    }
}

@Composable
fun relative(at: Long, now: Long): String = L10n.digits(DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString())

@Suppress("unused")
@Composable
private fun Divider() = Hairline()
