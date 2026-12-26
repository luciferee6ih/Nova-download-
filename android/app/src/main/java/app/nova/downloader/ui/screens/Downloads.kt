package app.nova.downloader.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.nova.downloader.DownloadUi
import app.nova.downloader.R
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.Fmt
import app.nova.downloader.download.MediaKind
import app.nova.downloader.schedule.Scheduler
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.EmptyState
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.NovaSheet
import app.nova.downloader.ui.components.NovaSlider
import app.nova.downloader.ui.components.NovaToggle
import app.nova.downloader.ui.components.Pill
import app.nova.downloader.ui.components.ProgressLine
import app.nova.downloader.ui.components.SectionLabel
import app.nova.downloader.ui.components.Thumb
import app.nova.downloader.ui.components.VaultIcon
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.components.AnimatedNumber
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.components.sharedElementKey
import app.nova.downloader.ui.components.staggerIn
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Radius
import app.nova.downloader.ui.theme.Space
import java.text.SimpleDateFormat
import kotlinx.coroutines.launch
import java.util.Date
import java.util.Locale

enum class DlTab { ACTIVE, DONE, SCHEDULED }

fun DownloadUi.tab(): DlTab = when (status) {
    DStatus.DONE -> DlTab.DONE
    DStatus.SCHEDULED -> DlTab.SCHEDULED
    else -> DlTab.ACTIVE
}

@Composable
fun DownloadsScreen(
    list: List<DownloadUi>,
    totalSpeed: Long,
    history: List<Long>,
    todayBytes: Long,
    initialTab: DlTab = DlTab.ACTIVE,
    onAdd: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onOpen: (DownloadUi) -> Unit,
    onDetail: (DownloadUi) -> Unit,
    onStartNow: (DownloadUi) -> Unit,
) {
    val c = Nova.colors
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val shown = remember(list, tab) { list.filter { it.tab() == tab } }
    val anyActive = list.any { it.status.isActive }
    val listState = rememberLazyListState()
    // Header collapses as the list scrolls; read in the layer only.
    val collapse by remember { derivedStateOf { if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / 400f).coerceIn(0f, 1f) } }

    LazyColumn(
        Modifier.fillMaxSize(), state = listState,
        contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = LocalInsets.current.top + Space.island, bottom = LocalInsets.current.bottom + NavHeight + Space.xl),
    ) {
        item(key = "header") {
            Column(Modifier.graphicsLayer { alpha = 1f - collapse * 0.6f }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.nav_downloads), style = Nova.type.pageTitle, color = c.text, modifier = Modifier.weight(1f))
                    IconBox(
                        if (anyActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(if (anyActive) R.string.pause_all else R.string.resume_all), size = 56.dp, radius = 18.dp,
                        onClick = { if (anyActive) onPauseAll() else onResumeAll() },
                    )
                    Spacer(Modifier.width(10.dp))
                    IconBox(Icons.Rounded.Add, stringResource(R.string.new_download), size = 56.dp, radius = 18.dp, bg = c.accent, tint = c.onAccent, onClick = onAdd)
                }
                Spacer(Modifier.height(Space.xl))
                SpeedBlock(totalSpeed, todayBytes)
                Spacer(Modifier.height(Space.lg))
                SpeedBars(history)
                Spacer(Modifier.height(Space.xl))
            }
        }
        item(key = "tabs") {
            DlTabs(tab, list.count { it.tab() == DlTab.ACTIVE }, list.count { it.tab() == DlTab.DONE }, list.count { it.tab() == DlTab.SCHEDULED }) { tab = it }
        }
        if (shown.isEmpty()) item(key = "empty-$tab") {
            when (tab) {
                DlTab.ACTIVE -> EmptyState(Icons.Rounded.Add, stringResource(R.string.empty_downloads), stringResource(R.string.empty_downloads_sub), action = stringResource(R.string.new_download), onAction = onAdd)
                DlTab.DONE -> EmptyState(Icons.Outlined.DownloadDone, stringResource(R.string.empty_done), stringResource(R.string.empty_done_sub))
                DlTab.SCHEDULED -> EmptyState(Icons.Outlined.DarkMode, stringResource(R.string.empty_scheduled), stringResource(R.string.empty_scheduled_sub))
            }
        }
        items(shown, key = { it.id }, contentType = { it.tab() }) { d ->
            val idx = shown.indexOf(d)
            Box(Modifier.animateItem().staggerIn(idx)) {
                when (tab) {
                    DlTab.ACTIVE -> ActiveRow(d, { onPause(d.id) }, { onResume(d.id) }, { onDetail(d) })
                    DlTab.DONE -> DoneRow(d, { onOpen(d) }, { onDetail(d) })
                    DlTab.SCHEDULED -> ScheduledRow(d, { onStartNow(d) }, { onDetail(d) })
                }
            }
        }
    }
}

@Composable
private fun SpeedBlock(speed: Long, today: Long) {
    val c = Nova.colors
    val parts = Fmt.speed(speed).split(' ')
    Row(Modifier.fillMaxWidth().tourTarget("speed"), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.speed_total), style = Nova.type.caption.copy(fontSize = Nova.type.body.fontSize), color = c.muted)
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.Bottom) {
                    AnimatedNumber(if (speed <= 0) "0" else parts[0], Nova.type.numHero)
                    Spacer(Modifier.width(4.dp))
                    Text(if (speed <= 0) "MB/s" else parts.getOrElse(1) { "" }, style = Nova.type.numLarge, color = c.muted, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.today), style = Nova.type.caption, color = c.muted)
            Text(L10n.ltr(Fmt.bytes(today).let { if (today <= 0) "0 B" else it }), style = Nova.type.numLarge, color = c.text)
        }
    }
}

/** 24 one-second bars, newest at the reading end; the newest six are volt. Heights spring toward their values. */
@Composable
private fun SpeedBars(history: List<Long>) {
    val c = Nova.colors
    val max = (history.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
    val anim = remember { List(24) { Animatable(0f) } }
    val motion = Nova.motion
    LaunchedEffect(history) {
        history.takeLast(24).forEachIndexed { i, v ->
            val target = (v / max).coerceIn(0.06f, 1f)
            launch { anim[i].animateTo(target, motion.gentle()) }
        }
    }
    val dir = LocalLayoutDirection.current
    Box(Modifier.fillMaxWidth().height(72.dp).drawBehind {
        val n = 24
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val h = size.height * anim[i].value.coerceAtLeast(0.06f)
            // i = 0 oldest. RTL reads right→left, so newest is drawn on the left.
            val slot = if (dir == LayoutDirection.Rtl) n - 1 - i else i
            val x = slot * (w + gap)
            val newest = i >= n - 6
            drawRoundRect(if (newest) c.accent else c.s2, Offset(x, size.height - h), Size(w, h), CornerRadius(3.dp.toPx()))
        }
    })
}


@Composable
private fun DlTabs(sel: DlTab, a: Int, d: Int, s: Int, onSelect: (DlTab) -> Unit) {
    val c = Nova.colors
    val pos = remember { mutableStateMapOf<DlTab, Pair<Float, Float>>() }
    val x = remember { Animatable(0f) }
    val w = remember { Animatable(0f) }
    val m = Nova.motion
    LaunchedEffect(sel, pos[sel]) {
        val p = pos[sel] ?: return@LaunchedEffect
        if (w.value == 0f) { x.snapTo(p.first); w.snapTo(p.second) } else {
            kotlinx.coroutines.coroutineScope { launch { x.animateTo(p.first, m.bouncy()) }; launch { w.animateTo(p.second, m.bouncy()) } }
        }
    }
    Column(Modifier.tourTarget("dl_tabs")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xl)) {
            listOf(DlTab.ACTIVE to (R.string.tab_active to a), DlTab.DONE to (R.string.tab_done to d), DlTab.SCHEDULED to (R.string.tab_scheduled to s)).forEach { (t, v) ->
                val fg by animateColorAsState(if (t == sel) c.text else c.muted, m.snappy(), label = "tab")
                Row(
                    Modifier.heightIn(min = 48.dp).pressable(role = Role.Tab, label = stringResource(v.first)) { onSelect(t) }
                        .onGloballyPositioned { pos[t] = it.positionInParent().x to it.size.width.toFloat() },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(v.first), style = Nova.type.title.copy(fontSize = Nova.type.body.fontSize * 1.12f, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold), color = fg)
                    Text(v.second.toString(), style = Nova.type.numLarge, color = fg)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(4.dp).drawBehind {
            drawRect(c.hairline, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
            drawRoundRect(c.accent.takeIf { c.isDark } ?: c.text, Offset(x.value, 0f), Size(w.value, 3.dp.toPx()), CornerRadius(2.dp.toPx()))
        })
    }
}

@Composable
fun statusText(d: DownloadUi): Pair<String, Color> {
    val c = Nova.colors
    return when {
        d.status == DStatus.PAUSED -> stringResource(R.string.status_paused) to c.warning
        d.status == DStatus.FAILED -> (stringResource(R.string.status_failed) + (d.error?.let { " · $it" } ?: "")) to c.error
        d.waitingWifi -> stringResource(R.string.waiting_wifi) to c.warning
        d.status == DStatus.QUEUED -> stringResource(R.string.status_queued) to c.muted
        d.status == DStatus.CONNECTING -> (if (d.retries > 0) stringResource(R.string.retrying, L10n.num(d.retries)) else stringResource(R.string.status_connecting)) to c.muted
        else -> (Fmt.speed(d.speed) + (Fmt.eta(d.total - d.downloaded, d.speed).takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")) to c.muted
    }
}

@Composable
private fun ActiveRow(d: DownloadUi, onPause: () -> Unit, onResume: () -> Unit, onClick: () -> Unit) {
    val c = Nova.colors
    val paused = d.status == DStatus.PAUSED || d.status == DStatus.FAILED
    val (status, statusColor) = statusText(d)
    val running = d.status == DStatus.RUNNING
    val prog = animateFloatAsState(d.progress.coerceAtLeast(0f), Nova.motion.gentle(), label = "p")
    Column(Modifier.fillMaxWidth().pressable(scale = 0.985f, label = d.name) { onClick() }.padding(top = Space.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Thumb(d.thumb, d.kind, 60.dp, Modifier.sharedElementKey("thumb-${d.id}"))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = Nova.type.numTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val sizes = if (d.hls) "${d.hlsDone} / ${d.hlsTotal} segments" else if (d.total > 0) "${Fmt.bytes(d.downloaded)} / ${Fmt.bytes(d.total)}" else Fmt.bytes(d.downloaded)
                Text(L10n.ltr(sizes), style = Nova.type.numCaption, color = c.muted, maxLines = 1)
                Text(if (running) L10n.ltr(status) else status, style = if (running) Nova.type.numCaption else Nova.type.caption, color = statusColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AnimatedContent(paused, label = "pp") { p ->
                if (p) IconBox(if (d.status == DStatus.FAILED) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow, stringResource(R.string.resume), size = 52.dp, radius = 26.dp, bg = c.accent, tint = c.onAccent, onClick = onResume)
                else IconBox(Icons.Rounded.Pause, stringResource(R.string.pause), size = 52.dp, radius = 26.dp, onClick = onPause)
            }
        }
        Spacer(Modifier.height(Space.md))
        ProgressLine({ prog.value }, segments = d.segments, color = if (paused) (if (d.status == DStatus.FAILED) c.error else c.warning) else c.accent.takeIf { c.isDark } ?: c.text)
        if (d.connections > 1) Text(
            L10n.ltr(stringResource(R.string.n_connections, d.connections.toString())), style = Nova.type.numCaption, color = c.muted,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        Spacer(Modifier.height(Space.lg))
        Hairline()
    }
}

@Composable
private fun DoneRow(d: DownloadUi, onOpen: () -> Unit, onMore: () -> Unit) {
    val c = Nova.colors
    Column(Modifier.fillMaxWidth().pressable(scale = 0.985f, label = d.name) { onOpen() }.padding(top = Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Thumb(d.thumb, d.kind, 56.dp, Modifier.sharedElementKey("thumb-${d.id}"))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = Nova.type.numTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row {
                    Text(L10n.ltr(Fmt.bytes(d.total)), style = Nova.type.numCaption, color = c.muted)
                    Text(" · " + relative(d.finishedAt, System.currentTimeMillis()) + if (d.toVault) " · " + stringResource(R.string.vault) else "", style = Nova.type.caption, color = c.muted, maxLines = 1)
                }
            }
            IconBox(Icons.Rounded.MoreVert, stringResource(R.string.more), size = 44.dp, bg = Color.Transparent, tint = c.muted, onClick = onMore)
        }
        Spacer(Modifier.height(Space.md))
        Hairline()
    }
}


@Composable
private fun ScheduledRow(d: DownloadUi, onNow: () -> Unit, onClick: () -> Unit) {
    val c = Nova.colors
    Column(Modifier.fillMaxWidth().pressable(scale = 0.985f, label = d.name) { onClick() }.padding(top = Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(Radius.thumb)).background(c.s2), contentAlignment = Alignment.Center) {
                Text(SimpleDateFormat("HH:mm", Locale.US).format(Date(d.scheduledAt)), style = Nova.type.numTitle, color = c.text)
            }
            Column(Modifier.weight(1f)) {
                Text(d.name, style = Nova.type.numTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(relative(d.scheduledAt, System.currentTimeMillis()), style = Nova.type.caption, color = c.muted)
                    if (d.wifiOnly) Icon(Icons.Outlined.Wifi, stringResource(R.string.wifi_only), tint = c.muted, modifier = Modifier.size(14.dp))
                }
            }
            Pill(stringResource(R.string.start_now), onClick = onNow)
        }
        Spacer(Modifier.height(Space.md))
        Hairline()
    }
}

// ------------------------------------------------------------------ detail sheet

@Composable
fun DownloadDetailSheet(
    d: DownloadUi?,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onVault: () -> Unit,
    onDelete: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onConnections: (Int) -> Unit,
    onSchedule: (Long, Boolean) -> Unit,
) {
    NovaSheet(d != null, onDismiss) { if (d != null) DownloadDetailContent(d, onPause, onResume, onOpen, onShare, onCopy, onVault, onDelete, onRename, onConnections, onSchedule) }
}

@Composable
fun ColumnScope.DownloadDetailContent(
    d: DownloadUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onVault: () -> Unit,
    onDelete: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onConnections: (Int) -> Unit,
    onSchedule: (Long, Boolean) -> Unit,
) {
    val c = Nova.colors
    var renaming by remember(d.id) { mutableStateOf(false) }
    var name by remember(d.id) { mutableStateOf(d.name) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Thumb(d.thumb, d.kind, 72.dp, radius = 18.dp)
        Column(Modifier.weight(1f)) {
            if (renaming) BasicTextField(
                name, { name = it }, singleLine = true,
                textStyle = Nova.type.numTitle.copy(color = c.text, textDirection = TextDirection.Ltr),
                cursorBrush = SolidColor(c.accent.takeIf { c.isDark } ?: c.text),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.s2).padding(10.dp),
            ) else Text(d.name, style = Nova.type.numTitle.copy(fontSize = Nova.type.numLarge.fontSize * 0.9f), color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(d.host, style = Nova.type.numCaption, color = c.muted, maxLines = 1)
            // Spotify tasks: which YouTube Music recording the audio came from.
            d.note?.let { Text(app.nova.downloader.ui.L10n.ltr(it), style = Nova.type.numCaption, color = c.muted2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        IconBox(if (renaming) Icons.Outlined.DownloadDone else Icons.Outlined.Edit, stringResource(R.string.rename), size = 44.dp, onClick = {
            if (renaming && name.isNotBlank()) onRename(name)
            renaming = !renaming
        })
    }
    Spacer(Modifier.height(Space.xl))
    val (status, color) = statusText(d)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(if (d.status == DStatus.DONE) stringResource(R.string.status_done) else if (d.status == DStatus.RUNNING) L10n.ltr(status) else status, style = Nova.type.bodyStrong, color = if (d.status == DStatus.DONE) c.success else color, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val pct = if (d.progress >= 0) (d.progress * 100).toInt() else 0
        AnimatedNumber("$pct%", Nova.type.numLarge.copy(fontSize = Nova.type.numLarge.fontSize * 1.4f))
    }
    Spacer(Modifier.height(Space.sm))
    val prog = animateFloatAsState(d.progress.coerceAtLeast(0f), Nova.motion.gentle(), label = "dp")
    ProgressLine({ prog.value }, segments = d.segments, height = 5.dp, color = c.accent.takeIf { c.isDark } ?: c.text)
    Spacer(Modifier.height(Space.lg))
    // Facts
    val facts = buildList {
        add(stringResource(R.string.size) to if (d.total > 0) Fmt.bytes(d.total) else stringResource(R.string.unknown_size))
        add(stringResource(R.string.downloaded) to Fmt.bytes(d.downloaded))
        if (d.status == DStatus.RUNNING) add(stringResource(R.string.speed) to Fmt.speed(d.speed))
        if (d.etaSec > 0) add(stringResource(R.string.eta) to Fmt.eta(d.total - d.downloaded, d.speed))
        add(stringResource(R.string.connections_short) to if (d.hls) "${d.hlsDone}/${d.hlsTotal} seg" else d.connections.toString())
        add(stringResource(R.string.saved_in) to if (d.toVault) stringResource(R.string.vault) else "Download/Nova")
    }
    facts.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            row.forEach { (k, v) ->
                Column(Modifier.weight(1f)) {
                    Text(k, style = Nova.type.label, color = c.muted2)
                    Text(L10n.ltr(v), style = Nova.type.numTitle, color = c.text, maxLines = 2)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    if (d.status != DStatus.DONE && !d.hls) {
        Spacer(Modifier.height(Space.md))
        var conns by remember(d.id) { mutableIntStateOf(d.connections.coerceIn(1, 16)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.connections), style = Nova.type.title, color = c.text)
                Text(stringResource(R.string.applies_next_start), style = Nova.type.caption, color = c.muted)
            }
            Text(conns.toString(), style = Nova.type.numLarge, color = c.text)
        }
        NovaSlider(conns, 1..16, { conns = it; onConnections(it) }, Modifier.fillMaxWidth(), label = stringResource(R.string.connections))
    }
    if (d.status != DStatus.DONE) {
        Spacer(Modifier.height(Space.sm))
        var wifi by remember(d.id) { mutableStateOf(d.wifiOnly) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(stringResource(R.string.tonight_2), icon = Icons.Outlined.DarkMode, onClick = { onSchedule(Scheduler.nextAt(System.currentTimeMillis(), 2, 0), wifi) })
            Pill(stringResource(R.string.in_1h), icon = Icons.Outlined.Schedule, onClick = { onSchedule(System.currentTimeMillis() + 3_600_000, wifi) })
            Spacer(Modifier.weight(1f))
            Icon(Icons.Outlined.Wifi, null, tint = c.muted, modifier = Modifier.size(18.dp))
            NovaToggle(wifi, { wifi = it }, label = stringResource(R.string.wifi_only))
        }
    }
    Spacer(Modifier.height(Space.lg))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            d.status == DStatus.DONE -> VoltButton(Modifier.weight(1f), text = stringResource(R.string.open), icon = Icons.Outlined.OpenInNew, onClick = onOpen)
            d.status.isActive -> VoltButton(Modifier.weight(1f), text = stringResource(R.string.pause), icon = Icons.Rounded.Pause, onClick = onPause)
            else -> VoltButton(Modifier.weight(1f), text = stringResource(if (d.status == DStatus.FAILED) R.string.retry else R.string.resume), icon = Icons.Rounded.PlayArrow, onClick = onResume)
        }
        if (d.status == DStatus.DONE) IconBox(Icons.Outlined.Share, stringResource(R.string.share), size = 48.dp, onClick = onShare)
        IconBox(Icons.Outlined.ContentCopy, stringResource(R.string.copy_link), size = 48.dp, onClick = onCopy)
        if (d.status == DStatus.DONE && !d.toVault) IconBox(VaultIcon, stringResource(R.string.move_to_vault), size = 48.dp, onClick = onVault)
        IconBox(Icons.Outlined.Delete, stringResource(R.string.delete_file), size = 48.dp, tint = c.error, onClick = { onDelete(true) })
    }
}

// ------------------------------------------------------------------ new download

@Composable
fun NewDownloadSheet(
    visible: Boolean,
    prefill: String?,
    onDismiss: () -> Unit,
    onStart: (url: String, name: String?, toVault: Boolean, wifiOnly: Boolean, at: Long) -> Unit,
) {
    NovaSheet(visible, onDismiss) {
        val c = Nova.colors
        var url by remember(prefill, visible) { mutableStateOf(prefill.orEmpty()) }
        var name by remember(visible) { mutableStateOf("") }
        var vault by remember(visible) { mutableStateOf(false) }
        var wifi by remember(visible) { mutableStateOf(false) }
        var when_ by remember(visible) { mutableIntStateOf(0) }
        Text(stringResource(R.string.new_download), style = Nova.type.sheetTitle, color = c.text)
        Spacer(Modifier.height(Space.lg))
        Field(url, { url = it }, stringResource(R.string.paste_link), ltr = true)
        Spacer(Modifier.height(Space.sm))
        Field(name, { name = it }, stringResource(R.string.file_name_optional), ltr = true)
        Spacer(Modifier.height(Space.lg))
        SectionLabel(stringResource(R.string.when_label))
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.now), selected = when_ == 0, onClick = { when_ = 0 })
            Pill(stringResource(R.string.tonight_2), selected = when_ == 1, onClick = { when_ = 1 })
            Pill(stringResource(R.string.in_1h), selected = when_ == 2, onClick = { when_ = 2 })
        }
        Spacer(Modifier.height(Space.sm))
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.wifi_only), style = Nova.type.title, color = c.text, modifier = Modifier.weight(1f))
            NovaToggle(wifi, { wifi = it }, label = stringResource(R.string.wifi_only))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.save_to_vault), style = Nova.type.title, color = c.text, modifier = Modifier.weight(1f))
            NovaToggle(vault, { vault = it }, label = stringResource(R.string.save_to_vault))
        }
        Spacer(Modifier.height(Space.lg))
        val ok = app.nova.downloader.browser.LinkExtractor.first(url) != null
        VoltButton(Modifier.fillMaxWidth(), text = stringResource(R.string.start), icon = Icons.Rounded.PlayArrow, height = 56.dp, enabled = ok, onClick = {
            val at = when (when_) { 1 -> Scheduler.nextAt(System.currentTimeMillis(), 2, 0); 2 -> System.currentTimeMillis() + 3_600_000; else -> 0L }
            onStart(app.nova.downloader.browser.LinkExtractor.first(url)!!, name.ifBlank { null }, vault, wifi, at)
        })
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, ltr: Boolean = false) {
    val c = Nova.colors
    Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(16.dp)).background(c.s2).border(1.dp, c.hairline, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(hint, style = Nova.type.body, color = c.muted)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = (if (ltr) Nova.type.num.copy(fontSize = Nova.type.body.fontSize) else Nova.type.body).copy(color = c.text, textDirection = TextDirection.Content, textAlign = TextAlign.Start),
            cursorBrush = SolidColor(c.accent.takeIf { c.isDark } ?: c.text),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Suppress("unused") private val unusedBorder = Modifier.border(0.dp, Color.Transparent, CircleShape)
@Suppress("unused") private fun unusedFloat() = mutableFloatStateOf(0f)
