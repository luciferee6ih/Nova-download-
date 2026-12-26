package app.nova.downloader.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.nova.downloader.R
import app.nova.downloader.browser.FoundMedia
import app.nova.downloader.browser.LinkExtractor
import app.nova.downloader.browser.MediaClassifier
import app.nova.downloader.browser.TabUi
import app.nova.downloader.download.Fmt
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.EmptyState
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.NovaSheet
import app.nova.downloader.ui.components.NovaToggle
import app.nova.downloader.ui.components.Pill
import app.nova.downloader.ui.components.Thumb
import app.nova.downloader.ui.components.VaultIcon
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.components.staggerIn
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Radius
import app.nova.downloader.ui.theme.Space

@Composable
fun BrowserScreen(
    tab: TabUi?,
    tabCount: Int,
    onAddress: (String) -> Unit,
    onBack: () -> Unit,
    onTabs: () -> Unit,
    onMenu: () -> Unit,
    onReload: () -> Unit,
    onOpenMedia: (MediaKind?) -> Unit,
    privateOn: Boolean = false,
    onTogglePrivate: () -> Unit = {},
    web: @Composable (Modifier) -> Unit,
) {
    val c = Nova.colors
    // When media is found the island drips; the page makes room for the drop with a spring.
    val drip = androidx.compose.animation.core.animateDpAsState(if (tab?.media?.isNotEmpty() == true) 58.dp else 0.dp, Nova.motion.bouncy(), label = "drip")
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.layout { m, cs ->
            // Read in the layout phase: the drip spring never recomposes the screen.
            val extra = drip.value.roundToPx()
            val p = m.measure(cs)
            layout(p.width, p.height + extra) { p.place(0, 0) }
        }.height(LocalInsets.current.top + Space.island))
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutter).tourTarget("address"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Tab count
            Box(
                Modifier.size(44.dp).pressable(label = stringResource(R.string.tabs)) { onTabs() }.semantics { contentDescription = "tabs $tabCount" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).border(1.8.dp, if (tab?.incognito == true) c.accent else c.text, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text(tabCount.coerceAtMost(99).toString(), style = Nova.type.numTitle.copy(fontSize = Nova.type.numCaption.fontSize), color = c.text) }
            }
            AddressField(tab, onAddress, onMenu, Modifier.weight(1f))
            // Privacy routing toggle: the shield fills in when traffic goes through the proxy.
            IconBox(
                if (privateOn) Icons.Rounded.Shield else Icons.Outlined.Shield,
                stringResource(if (privateOn) R.string.privacy_on else R.string.privacy_off),
                size = 40.dp, bg = c.bg,
                tint = if (privateOn) (c.accent.takeIf { c.isDark } ?: c.text) else c.muted,
                onClick = onTogglePrivate,
            )
            IconBox(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.back), size = 40.dp, bg = c.bg, onClick = onBack)
        }
        // Thin load bar
        val p by animateFloatAsState((tab?.progress ?: 100) / 100f, Nova.motion.snappy(), label = "load")
        val dir = LocalLayoutDirection.current
        Box(Modifier.padding(horizontal = Space.gutter, vertical = 8.dp).fillMaxWidth().height(2.dp).drawBehind {
            drawRect(c.hairline)
            if (p < 0.999f) {
                val w = size.width * p
                val x0 = if (dir == LayoutDirection.Rtl) size.width - w else 0f
                drawRect(c.accent, Offset(x0, 0f), androidx.compose.ui.geometry.Size(w, size.height))
            }
        })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == null || tab.url.isBlank()) {
                EmptyState(Icons.Outlined.Public, stringResource(R.string.browser_empty), stringResource(R.string.browser_empty_sub), Modifier.align(Alignment.Center))
            } else web(Modifier.fillMaxSize().padding(horizontal = 0.dp))
            // Media filter pills float above the page.
            val media = tab?.media.orEmpty()
            androidx.compose.animation.AnimatedVisibility(
                media.isNotEmpty(), Modifier.align(Alignment.BottomStart).padding(bottom = LocalInsets.current.bottom + NavHeight + 10.dp),
                enter = slideInVertically(Nova.motion.bouncy()) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            ) {
                MediaPills(media, onOpenMedia)
            }
        }
    }
}

@Composable
private fun MediaPills(media: List<FoundMedia>, onOpen: (MediaKind?) -> Unit) {
    val v = media.count { it.kind == MediaKind.VIDEO }
    val a = media.count { it.kind == MediaKind.AUDIO }
    val i = media.count { it.kind == MediaKind.IMAGE }
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (v > 0) item(key = "v") { Pill("${v} " + stringResource(R.string.filter_video), selected = true, icon = Icons.Outlined.Movie, onClick = { onOpen(MediaKind.VIDEO) }) }
        if (a > 0) item(key = "a") { Pill("${a} " + stringResource(R.string.filter_audio), icon = Icons.Outlined.MusicNote, onClick = { onOpen(MediaKind.AUDIO) }) }
        if (i > 0) item(key = "i") { Pill("${i} " + stringResource(R.string.filter_image), icon = Icons.Outlined.Image, onClick = { onOpen(MediaKind.IMAGE) }) }
    }
}

@Composable
private fun AddressField(tab: TabUi?, onGo: (String) -> Unit, onMenu: () -> Unit, modifier: Modifier) {
    val c = Nova.colors
    var editing by remember { mutableStateOf(false) }
    var text by remember(tab?.url, editing) { mutableStateOf(if (editing) tab?.url.orEmpty() else "") }
    Row(
        modifier.height(46.dp).clip(RoundedCornerShape(14.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (editing) {
            Icon(Icons.Rounded.Search, null, tint = c.muted, modifier = Modifier.size(18.dp))
            BasicTextField(
                text, { text = it }, singleLine = true,
                textStyle = Nova.type.num.copy(color = c.text, textDirection = TextDirection.Content),
                cursorBrush = SolidColor(c.accent.takeIf { c.isDark } ?: c.text),
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { editing = false; onGo(text) }),
                modifier = Modifier.weight(1f),
            )
        } else {
            // Rendered LTR: lock, url, reload (as in the reference, URLs read left-to-right).
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (tab?.secure == true) Icon(Icons.Rounded.Lock, null, tint = c.muted, modifier = Modifier.size(14.dp))
                    Text(
                        tab?.url?.let { LinkExtractor.pretty(it) }.orEmpty().ifBlank { stringResource(R.string.search_hint) },
                        style = Nova.type.num, color = if (tab?.url.isNullOrBlank()) c.muted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).pressable(scale = 1f, haptic = false) { editing = true },
                    )
                    if (tab?.incognito == true) Icon(Icons.Outlined.VisibilityOff, stringResource(R.string.incognito), tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(15.dp))
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.more), tint = c.muted, modifier = Modifier.size(40.dp).pressable { onMenu() }.padding(10.dp))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ media sheet

fun displayName(m: FoundMedia): String {
    val base = m.title?.takeIf { it.isNotBlank() } ?: app.nova.downloader.download.Names.fromUrl(m.url)?.substringBeforeLast('.') ?: LinkExtractor.pretty(m.url)
    return when {
        m.isHls -> "Adaptive stream"
        m.quality != null && !base.contains(m.quality, true) -> "${base.take(40)} ${m.quality}"
        else -> base.take(48)
    }
}

fun metaLine(m: FoundMedia, upTo: String): String = buildList {
    if (m.isHls) { add("HLS"); m.quality?.let { add("up to $it") } }
    else {
        m.ext.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
        m.quality?.let { add(it) }
        if (m.kind == MediaKind.IMAGE && m.width > 0) add("${m.width}×${m.height}")
        if (m.size > 0) add(Fmt.bytes(m.size))
    }
    if (m.durationSec > 0) add(Fmt.duration(m.durationSec * 1000L))
}.joinToString(" · ")

@Composable
fun MediaSheet(
    visible: Boolean,
    media: List<FoundMedia>,
    host: String,
    queued: Set<String>,
    bestQuality: Boolean,
    connections: Int,
    initialFilter: MediaKind?,
    onDismiss: () -> Unit,
    onDownload: (FoundMedia) -> Unit,
    onDownloadAll: (List<FoundMedia>) -> Unit,
    onImages: () -> Unit,
    onToggleQuality: () -> Unit,
    onConnections: () -> Unit,
) {
    NovaSheet(visible, onDismiss) { MediaSheetContent(media, host, queued, bestQuality, connections, initialFilter, onDownload, onDownloadAll, onImages, onToggleQuality, onConnections) }
}

@Composable
fun ColumnScope.MediaSheetContent(
    media: List<FoundMedia>,
    host: String,
    queued: Set<String>,
    bestQuality: Boolean,
    connections: Int,
    initialFilter: MediaKind?,
    onDownload: (FoundMedia) -> Unit,
    onDownloadAll: (List<FoundMedia>) -> Unit,
    onImages: () -> Unit,
    onToggleQuality: () -> Unit,
    onConnections: () -> Unit,
) {
    val c = Nova.colors
    var filter by rememberSaveable(initialFilter) { mutableStateOf(initialFilter) }
    val images = media.filter { it.kind == MediaKind.IMAGE }
    val shown = media.filter { filter == null || it.kind == filter }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.media_on_page, L10n.num(media.size)), style = Nova.type.sheetTitle, color = c.text)
            Text(host, style = Nova.type.numCaption, color = c.muted)
        }
        VoltButton(text = stringResource(R.string.all), height = 48.dp, onClick = { onDownloadAll(shown.filter { MediaClassifier.dedupeKey(it.url) !in queued }) })
    }
    Spacer(Modifier.height(Space.lg))
    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(null to R.string.filter_all, MediaKind.VIDEO to R.string.filter_video, MediaKind.AUDIO to R.string.filter_audio, MediaKind.IMAGE to R.string.filter_image).forEach { (k, s) ->
            Pill(stringResource(s), selected = filter == k, onClick = { filter = k })
        }
    }
    Spacer(Modifier.height(Space.sm))
    val bestUrl = media.filter { it.kind == MediaKind.VIDEO && !it.isHls }.maxByOrNull { it.score }?.url
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 520.dp)) {
        val nonImages = shown.filter { it.kind != MediaKind.IMAGE }
        items(nonImages, key = { it.url }) { m ->
            MediaRow(
                icon = when { m.isHls -> Icons.Rounded.GraphicEq; m.kind == MediaKind.AUDIO -> Icons.Outlined.MusicNote; else -> Icons.Outlined.Movie },
                title = displayName(m), meta = metaLine(m, stringResource(R.string.up_to)), best = m.url == bestUrl,
                queued = MediaClassifier.dedupeKey(m.url) in queued, onDownload = { onDownload(m) },
                modifier = Modifier.animateItem().staggerIn(nonImages.indexOf(m)),
            )
        }
        if (images.isNotEmpty() && (filter == null || filter == MediaKind.IMAGE)) item(key = "images") {
            val bytes = images.sumOf { it.size.coerceAtLeast(0) }
            val ext = images.groupingBy { it.ext.uppercase() }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
            MediaRow(
                icon = Icons.Outlined.Image, title = stringResource(R.string.photos),
                meta = "${images.size} × ${ext.ifBlank { "IMG" }}" + if (bytes > 0) " · " + Fmt.bytes(bytes) else "",
                best = false, queued = false, onDownload = onImages, modifier = Modifier.animateItem(),
            )
        }
    }
    Spacer(Modifier.height(Space.lg))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.default_quality), style = Nova.type.caption.copy(fontSize = Nova.type.body.fontSize), color = c.muted)
        Pill(stringResource(if (bestQuality) R.string.best else R.string.smallest), onClick = onToggleQuality)
        Text(stringResource(R.string.connections_short), style = Nova.type.caption.copy(fontSize = Nova.type.body.fontSize), color = c.muted)
        Pill(connections.toString(), textStyle = Nova.type.numTitle, onClick = onConnections)
    }
}

@Composable
private fun MediaRow(icon: ImageVector, title: String, meta: String, best: Boolean, queued: Boolean, onDownload: () -> Unit, modifier: Modifier = Modifier) {
    val c = Nova.colors
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBox(icon, null, size = 44.dp, radius = 13.dp, iconSize = 20.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = Nova.type.numTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (best) Text(
                        "BEST", style = Nova.type.numCaption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = Nova.type.label.fontSize),
                        color = c.onAccent, modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(c.accent).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(L10n.ltr(meta), style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            androidx.compose.animation.AnimatedContent(queued, label = "queued") { q ->
                if (q) Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Check, null, tint = c.success, modifier = Modifier.size(17.dp))
                    Text(stringResource(R.string.status_queued), style = Nova.type.button, color = c.success)
                } else VoltButton(icon = Icons.Rounded.Download, contentDescription = stringResource(R.string.download), height = 44.dp, onClick = onDownload)
            }
        }
        Hairline()
    }
}

// ------------------------------------------------------------------ image picker

enum class SizeFilter(val minBytes: Long) { ANY(0), K200(200 * 1024), K500(500 * 1024), M1(1024 * 1024) }

@Composable
fun ImagePickerSheet(
    visible: Boolean,
    images: List<FoundMedia>,
    onDismiss: () -> Unit,
    onDownload: (List<FoundMedia>, Boolean) -> Unit,
    initialSelected: Set<String> = emptySet(),
    initialSize: SizeFilter = SizeFilter.K500,
) {
    NovaSheet(visible, onDismiss) { ImagePickerContent(images, onDownload, initialSelected, initialSize) }
}

@Composable
fun ColumnScope.ImagePickerContent(images: List<FoundMedia>, onDownload: (List<FoundMedia>, Boolean) -> Unit, initialSelected: Set<String>, initialSize: SizeFilter) {
    val c = Nova.colors
    var sizeF by remember { mutableStateOf(initialSize) }
    var formats by remember { mutableStateOf(setOf<String>()) }
    var selected by remember(images) { mutableStateOf(initialSelected) }
    val shown = images.filter { m ->
        (m.size <= 0 || m.size >= sizeF.minBytes) && (formats.isEmpty() || m.ext.uppercase().let { e -> e in formats || (e == "JPEG" && "JPG" in formats) })
    }
    val sel = shown.filter { it.url in selected }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.images_on_page), style = Nova.type.sheetTitle, color = c.text)
            Text(stringResource(R.string.selected_of, sel.size.toString(), images.size.toString()), style = Nova.type.caption, color = c.muted)
        }
        val all = sel.size == shown.size && shown.isNotEmpty()
        Pill(stringResource(if (all) R.string.select_none else R.string.select_all), icon = Icons.Outlined.CheckBox, onClick = {
            selected = if (all) selected - shown.map { it.url }.toSet() else selected + shown.map { it.url }
        })
    }
    Spacer(Modifier.height(Space.lg))
    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val label = when (sizeF) { SizeFilter.ANY -> stringResource(R.string.any_size); SizeFilter.K200 -> stringResource(R.string.more_than, "200 KB"); SizeFilter.K500 -> stringResource(R.string.more_than, "500 KB"); SizeFilter.M1 -> stringResource(R.string.more_than, "1 MB") }
        Pill(label, selected = sizeF != SizeFilter.ANY, onClick = { sizeF = SizeFilter.entries[(sizeF.ordinal + 1) % SizeFilter.entries.size] })
        listOf("JPG", "PNG", "WEBP").forEach { f ->
            Pill(f, selected = f in formats, textStyle = Nova.type.numTitle, onClick = { formats = if (f in formats) formats - f else formats + f })
        }
    }
    Spacer(Modifier.height(Space.lg))
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f, fill = false).heightIn(max = 460.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it.url }) { m ->
            val on = m.url in selected
            val scale = animateFloatAsState(if (on) 0.94f else 1f, Nova.motion.bouncy(), label = "sel")
            Box(
                Modifier.aspectRatio(1f).animateItem()
                    .pressable(scale = 0.95f, role = androidx.compose.ui.semantics.Role.Checkbox, label = m.url) { selected = if (on) selected - m.url else selected + m.url }
                    .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
            ) {
                BoxWithThumb(m)
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp).clip(CircleShape)
                        .background(if (on) c.accent else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.25f))
                        .border(1.5.dp, if (on) c.accent else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (on) Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(16.dp)) }
            }
        }
    }
    Spacer(Modifier.height(Space.lg))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val bytes = sel.sumOf { it.size.coerceAtLeast(0) }
        VoltButton(
            Modifier.weight(1f), height = 56.dp, icon = Icons.Rounded.Download, enabled = sel.isNotEmpty(),
            text = stringResource(R.string.download_n_images, L10n.num(sel.size)) + if (bytes > 0) " · " + L10n.ltr(Fmt.bytes(bytes)) else "",
            onClick = { onDownload(sel, false) },
        )
        IconBox(VaultIcon, stringResource(R.string.save_to_vault), size = 56.dp, radius = 16.dp, onClick = { if (sel.isNotEmpty()) onDownload(sel, true) })
    }
}

@Composable
private fun BoxWithThumb(m: FoundMedia) {
    Box(Modifier.fillMaxSize()) {
        Thumb(m.url, MediaKind.IMAGE, 200.dp, Modifier.fillMaxSize(), radius = 14.dp, tag = if (m.width > 0) "${m.width}×${m.height}" else m.ext.uppercase().ifBlank { null })
    }
}

// ------------------------------------------------------------------ menu

@Composable
fun BrowserMenuSheet(
    visible: Boolean,
    bookmarked: Boolean,
    desktop: Boolean,
    onDismiss: () -> Unit,
    onBookmark: () -> Unit,
    onLibrary: () -> Unit,
    onNewTab: () -> Unit,
    onIncognito: () -> Unit,
    onDesktop: (Boolean) -> Unit,
    onShare: () -> Unit,
    onRescan: () -> Unit,
    onReload: () -> Unit = {},
) {
    NovaSheet(visible, onDismiss) {
        MenuRow(Icons.Rounded.Refresh, stringResource(R.string.reload), onReload)
        MenuRow(if (bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, stringResource(if (bookmarked) R.string.bookmarked else R.string.add_bookmark), onBookmark)
        MenuRow(Icons.Outlined.History, stringResource(R.string.library), onLibrary)
        MenuRow(Icons.Rounded.Add, stringResource(R.string.new_tab), onNewTab)
        MenuRow(Icons.Outlined.VisibilityOff, stringResource(R.string.new_incognito_tab), onIncognito)
        MenuRow(Icons.Rounded.Search, stringResource(R.string.rescan_media), onRescan)
        MenuRow(Icons.Outlined.Share, stringResource(R.string.share_link), onShare)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Outlined.DesktopWindows, null, tint = Nova.colors.text, modifier = Modifier.size(22.dp))
            Text(stringResource(R.string.desktop_mode), style = Nova.type.title, color = Nova.colors.text, modifier = Modifier.weight(1f))
            NovaToggle(desktop, onDesktop, label = stringResource(R.string.desktop_mode))
        }
    }
}

@Composable
fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).pressable(scale = 0.985f, label = text) { onClick() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = Nova.colors.text, modifier = Modifier.size(22.dp))
        Text(text, style = Nova.type.title, color = Nova.colors.text)
    }
}

@Suppress("unused")
private val keepWidth = Modifier.width(1.dp)
