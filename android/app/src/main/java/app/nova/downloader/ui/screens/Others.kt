package app.nova.downloader.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.nova.downloader.R
import app.nova.downloader.browser.LinkExtractor
import app.nova.downloader.browser.TabUi
import app.nova.downloader.data.Bookmark
import app.nova.downloader.data.HistoryItem
import app.nova.downloader.download.Fmt
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.EmptyState
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.Pill
import app.nova.downloader.ui.components.Segmented
import app.nova.downloader.ui.components.Thumb
import app.nova.downloader.ui.components.VaultIcon
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.components.sharedElementKey
import app.nova.downloader.ui.components.staggerIn
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Radius
import app.nova.downloader.ui.theme.Space
import app.nova.downloader.vault.VaultFile

@Composable
private fun TopBar(title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = LocalInsets.current.top + Space.island - 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        IconBox(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.back), size = 44.dp, onClick = onBack)
        Text(title, style = Nova.type.pageTitle, color = Nova.colors.text, modifier = Modifier.weight(1f), maxLines = 1)
        trailing()
    }
}

// ------------------------------------------------------------------ vault

@Composable
fun VaultScreen(
    locked: Boolean,
    items: List<VaultFile>,
    thumbs: Map<String, String> = emptyMap(),
    onUnlock: () -> Unit,
    onLock: () -> Unit,
    onOpen: (VaultFile) -> Unit,
    onExport: (VaultFile) -> Unit,
    onDelete: (VaultFile) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
) {
    val c = Nova.colors
    Column(Modifier.fillMaxSize().padding(horizontal = Space.gutter)) {
        TopBar(stringResource(R.string.vault), onBack) {
            if (!locked) {
                IconBox(Icons.Rounded.Add, stringResource(R.string.add_to_vault), size = 48.dp, bg = c.accent, tint = c.onAccent, onClick = onAdd)
                IconBox(Icons.Outlined.Lock, stringResource(R.string.lock), size = 48.dp, onClick = onLock)
            }
        }
        AnimatedContent(locked, label = "vault") { isLocked ->
            if (isLocked) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(132.dp).clip(RoundedCornerShape(40.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(40.dp)), contentAlignment = Alignment.Center) {
                    Icon(VaultIcon, null, tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(56.dp))
                }
                Spacer(Modifier.height(Space.xl))
                Text(stringResource(R.string.vault_locked_title), style = Nova.type.sheetTitle, color = c.text)
                Spacer(Modifier.height(Space.sm))
                Text(stringResource(R.string.vault_locked_sub), style = Nova.type.body, color = c.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(Space.xl))
                VoltButton(text = stringResource(R.string.unlock), icon = Icons.Outlined.Fingerprint, height = 56.dp, onClick = onUnlock)
                Spacer(Modifier.height(Space.md))
                Text(stringResource(R.string.vault_files, L10n.num(items.size)), style = Nova.type.caption, color = c.muted2)
                Spacer(Modifier.height(140.dp))
            } else Column {
                Spacer(Modifier.height(Space.md))
                Text(
                    stringResource(R.string.vault_files, L10n.num(items.size)) + " · " + L10n.ltr(Fmt.bytes(items.sumOf { it.size })),
                    style = Nova.type.caption, color = c.muted,
                )
                Spacer(Modifier.height(Space.md))
                if (items.isEmpty()) EmptyState(VaultIcon, stringResource(R.string.vault_empty), stringResource(R.string.vault_empty_sub), action = stringResource(R.string.add_to_vault), onAction = onAdd)
                LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(items, key = { it.path }) { f ->
                        var menu by remember { mutableStateOf(false) }
                        Column(Modifier.animateItem().staggerIn(items.indexOf(f))) {
                            Box(Modifier.aspectRatio(1f).pressable(scale = 0.96f, label = f.name) { onOpen(f) }) {
                                Thumb(thumbs[f.path] ?: if (f.kind == MediaKind.IMAGE || f.kind == MediaKind.VIDEO) "file://" + f.path else null, f.kind, 200.dp, Modifier.fillMaxSize(), tag = f.name.substringAfterLast('.').uppercase())
                                Icon(
                                    Icons.Outlined.FileUpload, stringResource(R.string.export), tint = Color.White,
                                    modifier = Modifier.align(Alignment.TopStart).size(40.dp).pressable { menu = !menu }.padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).padding(3.dp),
                                )
                            }
                            if (menu) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Pill(stringResource(R.string.export), height = 36.dp, onClick = { menu = false; onExport(f) })
                                IconBox(Icons.Outlined.Delete, stringResource(R.string.delete), size = 40.dp, tint = c.error, onClick = { menu = false; onDelete(f) })
                            }
                            Text(f.name, style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ tabs

@Composable
fun TabsScreen(tabs: List<TabUi>, current: String?, onSelect: (String) -> Unit, onClose: (String) -> Unit, onNew: (Boolean) -> Unit, onBack: () -> Unit) {
    val c = Nova.colors
    Column(Modifier.fillMaxSize().padding(horizontal = Space.gutter)) {
        TopBar(stringResource(R.string.tabs_n, L10n.num(tabs.size)), onBack)
        Spacer(Modifier.height(Space.lg))
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (tabs.isEmpty()) item(span = { GridItemSpan(2) }) { EmptyState(Icons.Outlined.Public, stringResource(R.string.no_tabs), stringResource(R.string.no_tabs_sub)) }
            items(tabs, key = { it.id }) { t ->
                val sel = t.id == current
                Column(
                    Modifier.animateItem().staggerIn(tabs.indexOf(t)).pressable(scale = 0.96f, label = t.title) { onSelect(t.id) }
                        .clip(RoundedCornerShape(Radius.card)).background(c.s1)
                        .border(if (sel) 2.dp else 1.dp, if (sel) (c.accent.takeIf { c.isDark } ?: c.text) else c.hairline, RoundedCornerShape(Radius.card)),
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (t.incognito) Icon(Icons.Outlined.VisibilityOff, stringResource(R.string.incognito), tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(15.dp).padding(end = 2.dp))
                        Text(t.title.ifBlank { LinkExtractor.pretty(t.url).ifBlank { stringResource(R.string.new_tab) } }, style = Nova.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.Close, stringResource(R.string.close_tab), tint = c.muted, modifier = Modifier.size(44.dp).pressable { onClose(t.id) }.padding(12.dp))
                    }
                    Box(Modifier.fillMaxWidth().aspectRatio(0.78f).padding(6.dp).clip(RoundedCornerShape(16.dp)).background(if (t.incognito) c.s3 else c.s2), contentAlignment = Alignment.Center) {
                        val th = t.thumb
                        if (th != null) androidx.compose.foundation.Image(th, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                        else Text((app.nova.downloader.browser.AdBlocker.hostOf(t.url)?.removePrefix("www.")?.take(1) ?: "·").uppercase(), style = Nova.type.numHero.copy(fontSize = Nova.type.numHero.fontSize * 0.7f), color = c.muted2)
                        if (t.media.isNotEmpty()) Text(
                            "${t.media.size}", style = Nova.type.numTitle, color = c.onAccent,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(CircleShape).background(c.accent).padding(horizontal = 9.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = Space.lg).padding(bottom = LocalInsets.current.bottom), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VoltButton(Modifier.weight(1f), text = stringResource(R.string.new_tab), icon = Icons.Rounded.Add, height = 54.dp, onClick = { onNew(false) })
            Row(
                Modifier.weight(1f).height(54.dp).pressable { onNew(true) }.clip(RoundedCornerShape(Radius.button)).background(c.s2),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                Icon(Icons.Outlined.VisibilityOff, null, tint = c.text, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.incognito), style = Nova.type.button, color = c.text)
            }
        }
    }
}

// ------------------------------------------------------------------ library

@Composable
fun LibraryScreen(
    bookmarks: List<Bookmark>,
    history: List<HistoryItem>,
    onOpen: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onRemoveHistory: (Long) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    now: Long = System.currentTimeMillis(),
) {
    val c = Nova.colors
    var tab by rememberSaveable { mutableStateOf(0) }
    var q by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = Space.gutter)) {
        TopBar(stringResource(R.string.library), onBack) {
            if (tab == 1 && history.isNotEmpty()) Pill(stringResource(R.string.clear), onClick = onClear)
        }
        Spacer(Modifier.height(Space.lg))
        Segmented(listOf(stringResource(R.string.bookmarks), stringResource(R.string.history)), tab, { tab = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(Space.md))
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = c.muted, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text(stringResource(R.string.search_library), style = Nova.type.body, color = c.muted)
                androidx.compose.foundation.text.BasicTextField(q, { q = it }, singleLine = true, textStyle = Nova.type.body.copy(color = c.text), cursorBrush = androidx.compose.ui.graphics.SolidColor(c.text), modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.height(Space.sm))
        val needle = q.trim().lowercase()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = LocalInsets.current.bottom + Space.xl)) {
            if (tab == 0) {
                val list = bookmarks.filter { needle.isEmpty() || it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle) }
                if (list.isEmpty()) item("e") { EmptyState(Icons.Outlined.Public, stringResource(R.string.no_bookmarks), stringResource(R.string.no_bookmarks_sub)) }
                items(list, key = { "b" + it.url }) { b -> LibRow(b.title, b.url, null, { onOpen(b.url) }, { onRemoveBookmark(b.url) }, Modifier.animateItem()) }
            } else {
                val list = history.filter { needle.isEmpty() || it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle) }
                if (list.isEmpty()) item("e") { EmptyState(Icons.Outlined.Public, stringResource(R.string.no_history), stringResource(R.string.no_history_sub)) }
                items(list, key = { "h" + it.id }) { h -> LibRow(h.title, h.url, relative(h.visitedAt, now), { onOpen(h.url) }, { onRemoveHistory(h.id) }, Modifier.animateItem()) }
            }
        }
    }
}

@Composable
private fun LibRow(title: String, url: String, time: String?, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
    val c = Nova.colors
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).pressable(scale = 0.985f, label = title) { onOpen() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.s2), contentAlignment = Alignment.Center) {
                Text((app.nova.downloader.browser.AdBlocker.hostOf(url)?.removePrefix("www.")?.take(1) ?: "·").uppercase(), style = Nova.type.numTitle, color = c.text)
            }
            Column(Modifier.weight(1f)) {
                Text(title.ifBlank { url }, style = Nova.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(LinkExtractor.pretty(url) + (time?.let { " · $it" } ?: ""), style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.Close, stringResource(R.string.delete), tint = c.muted, modifier = Modifier.size(44.dp).pressable { onRemove() }.padding(12.dp))
        }
        Hairline()
    }
}

// ------------------------------------------------------------------ player chrome

val PlaybackSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/**
 * Player UI around a video surface. [position] / [duration] are read in the draw phase, so the seek bar
 * moves every frame without recomposing the screen.
 */
@Composable
fun PlayerChrome(
    title: String,
    kind: MediaKind,
    thumb: String?,
    sharedKey: String?,
    playing: Boolean,
    speed: Float,
    position: () -> Long,
    duration: () -> Long,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeed: () -> Unit,
    onBack: () -> Unit,
    surface: @Composable (Modifier) -> Unit,
) {
    val c = Nova.colors
    Column(Modifier.fillMaxSize().background(Color(0xFF060607)).padding(horizontal = Space.gutter)) {
        Row(Modifier.fillMaxWidth().padding(top = LocalInsets.current.top + Space.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            IconBox(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.back), size = 44.dp, onClick = onBack)
            Text(title, style = Nova.type.numTitle, color = Color(0xFFF3F1EC), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Pill("${speed.toString().removeSuffix(".0")}×", textStyle = Nova.type.numTitle, onClick = onSpeed)
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (kind == MediaKind.AUDIO) 1f else 16f / 9f)
                .then(if (sharedKey != null) Modifier.sharedElementKey(sharedKey) else Modifier)
                .clip(RoundedCornerShape(Radius.card)).background(Color.Black)
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { o -> onSeek((position() + if (o.x > size.width / 2) 10_000 else -10_000).coerceAtLeast(0)) }) { onPlayPause() } },
            contentAlignment = Alignment.Center,
        ) {
            if (kind == MediaKind.AUDIO) Thumb(thumb, kind, 300.dp, Modifier.fillMaxSize(), radius = Radius.card)
            surface(Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(Space.xxl))
        SeekBar(position, duration, onSeek)
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                TimeText { position() }
                Spacer(Modifier.weight(1f))
                TimeText { duration() }
            }
        }
        Spacer(Modifier.height(Space.xl))
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconBox(Icons.Rounded.Replay10, stringResource(R.string.back_10), size = 56.dp, radius = 28.dp, onClick = { onSeek((position() - 10_000).coerceAtLeast(0)) })
                Box(
                    Modifier.size(84.dp).pressable(label = stringResource(if (playing) R.string.pause else R.string.play)) { onPlayPause() }.clip(CircleShape).background(c.accent.takeIf { c.isDark } ?: Color(0xFFD7FF3A)),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(playing, label = "pp") { p -> Icon(if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color(0xFF0C0C0D), modifier = Modifier.size(38.dp)) }
                }
                IconBox(Icons.Rounded.Forward10, stringResource(R.string.fwd_10), size = 56.dp, radius = 28.dp, onClick = { onSeek(position() + 10_000) })
            }
        }
        Spacer(Modifier.weight(1.2f))
        Spacer(Modifier.height(LocalInsets.current.bottom))
    }
}

@Composable
private fun TimeText(ms: () -> Long) {
    // Updates when the second changes, not every frame.
    val s by remember { androidx.compose.runtime.derivedStateOf { ms() / 1000 } }
    Text(Fmt.duration(s * 1000), style = Nova.type.numCaption, color = Color(0xFF9B988F))
}

@Composable
private fun SeekBar(position: () -> Long, duration: () -> Long, onSeek: (Long) -> Unit) {
    val c = Nova.colors
    var drag by remember { mutableFloatStateOf(-1f) }
    val desc = stringResource(R.string.seek)
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = desc }
                .pointerInput(Unit) {
                    detectTapGestures { o -> val d = duration(); if (d > 0) onSeek((o.x / size.width * d).toLong()) }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = { val d = duration(); if (d > 0 && drag >= 0) onSeek((drag * d).toLong()); drag = -1f },
                    ) { ch, _ -> drag = (ch.position.x / size.width).coerceIn(0f, 1f) }
                }
                .drawBehind {
                    val y = size.height / 2
                    val d = duration()
                    val f = if (drag >= 0) drag else if (d > 0) (position().toFloat() / d).coerceIn(0f, 1f) else 0f
                    drawLine(c.s3, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), StrokeCap.Round)
                    drawLine(Color(0xFFD7FF3A), Offset(0f, y), Offset(size.width * f, y), 4.dp.toPx(), StrokeCap.Round)
                    drawCircle(Color(0xFFF3F1EC), if (drag >= 0) 10.dp.toPx() else 7.dp.toPx(), Offset(size.width * f, y))
                },
        )
    }
}

@Suppress("unused") private val keepWidth2 = Modifier.width(1.dp)
