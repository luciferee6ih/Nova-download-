package app.nova.downloader.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nova.downloader.PickerUi
import app.nova.downloader.R
import app.nova.downloader.SpotifyUi
import app.nova.downloader.browser.FormatChoice
import app.nova.downloader.browser.Spotify
import app.nova.downloader.download.Fmt
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.Hairline
import app.nova.downloader.ui.components.IconBox
import app.nova.downloader.ui.components.NovaSheet
import app.nova.downloader.ui.components.Pill
import app.nova.downloader.ui.components.SectionLabel
import app.nova.downloader.ui.components.Thumb
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.components.staggerIn
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Space

// ------------------------------------------------------------------ format picker (yt-dlp / NewPipe)

@Composable
fun FormatPickerSheet(state: PickerUi?, onDismiss: () -> Unit, onPick: (FormatChoice) -> Unit, onMore: () -> Unit) {
    // Keep the last state while the sheet animates out.
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    val p = last
    NovaSheet(state != null, onDismiss) {
        if (p != null) FormatPickerContent(p, onPick, onMore)
    }
}

@Composable
private fun Header(thumb: String?, kind: MediaKind, title: String, sub: String) {
    val c = Nova.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Thumb(thumb, kind, 64.dp, radius = 14.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = Nova.type.sheetTitle.copy(fontSize = Nova.type.title.fontSize * 1.1f), color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(L10n.ltr(sub), style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Note(icon: ImageVector, text: String) {
    val c = Nova.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.s2).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = c.muted, modifier = Modifier.size(18.dp))
        Text(text, style = Nova.type.caption, color = c.muted)
    }
}

@Composable
private fun Loading(text: String) {
    val c = Nova.colors
    Column(Modifier.fillMaxWidth().padding(vertical = Space.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.GraphicEq, null, tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(Space.sm))
        Text(text, style = Nova.type.body, color = c.muted)
    }
}

@Composable
fun ColumnScope.FormatPickerContent(p: PickerUi, onPick: (FormatChoice) -> Unit, onMore: () -> Unit) {
    val c = Nova.colors
    if (p.loading) {
        Text(stringResource(if (p.spotify) R.string.spotify_reading else R.string.pick_reading), style = Nova.type.sheetTitle, color = c.text)
        Text(L10n.ltr(p.url), style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Loading(stringResource(R.string.pick_wait))
        return
    }
    val meta = listOfNotNull(
        p.uploader, p.durationSec.takeIf { it > 0 }?.let { Fmt.duration(it * 1000) },
        p.entries.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.pick_items, L10n.num(it.size)) }, p.source,
    ).joinToString(" · ")
    val kind = if (p.choices.any { it.kind == MediaKind.VIDEO }) MediaKind.VIDEO else MediaKind.AUDIO
    Header(p.thumb, kind, p.title, meta)
    Spacer(Modifier.height(Space.lg))
    var tab by remember(p.url) { mutableStateOf(if (kind == MediaKind.VIDEO) MediaKind.VIDEO else MediaKind.AUDIO) }
    val hasVideo = p.choices.any { it.kind == MediaKind.VIDEO }
    val hasAudio = p.choices.any { it.kind == MediaKind.AUDIO }
    if (hasVideo && hasAudio) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.pick_video), selected = tab == MediaKind.VIDEO, icon = Icons.Outlined.Movie, onClick = { tab = MediaKind.VIDEO })
            Pill(stringResource(R.string.pick_audio), selected = tab == MediaKind.AUDIO, icon = Icons.Outlined.MusicNote, onClick = { tab = MediaKind.AUDIO })
        }
        Spacer(Modifier.height(Space.sm))
    }
    val shown = p.choices.filter { it.kind == tab || !(hasVideo && hasAudio) }
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 430.dp)) {
        items(shown, key = { it.id }) { ch ->
            ChoiceRow(ch, Modifier.animateItem().staggerIn(shown.indexOf(ch))) { onPick(ch) }
        }
        if (p.canLoadMore) item(key = "more") {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBox(Icons.Rounded.ExpandMore, null, size = 44.dp, radius = 13.dp, iconSize = 20.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.pick_more), style = Nova.type.title, color = c.text)
                    Text(stringResource(R.string.pick_more_sub), style = Nova.type.caption, color = c.muted)
                }
                AnimatedContent(p.loadingMore, label = "more") { l ->
                    if (l) Text(stringResource(R.string.pick_wait_short), style = Nova.type.button, color = c.muted)
                    else Pill(stringResource(R.string.pick_more_btn), onClick = onMore)
                }
            }
        }
    }
    Spacer(Modifier.height(Space.md))
    val merges = shown.any { it.format?.contains('+') == true }
    Note(Icons.Outlined.Info, stringResource(if (p.entries.isNotEmpty()) R.string.pick_playlist_note else if (merges) R.string.pick_merge_note else R.string.pick_queue_note))
}

@Composable
private fun ChoiceRow(ch: FormatChoice, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Nova.colors
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBox(if (ch.kind == MediaKind.AUDIO) Icons.Outlined.MusicNote else Icons.Outlined.Movie, null, size = 44.dp, radius = 13.dp, iconSize = 20.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(L10n.ltr(ch.label), style = Nova.type.numTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (ch.best) Text(
                        "BEST", style = Nova.type.numCaption.copy(fontWeight = FontWeight.Bold, fontSize = Nova.type.label.fontSize),
                        color = c.onAccent, modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(c.accent).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                val meta = listOfNotNull(
                    ch.sizeBytes.takeIf { it > 0 }?.let { "≈ " + Fmt.bytes(it) },
                    ch.note?.takeIf { ch.directUrl == null },
                    ch.audioConvert?.let { "ffmpeg" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(L10n.ltr(meta), style = Nova.type.numCaption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            VoltButton(icon = Icons.Rounded.Download, contentDescription = stringResource(R.string.download), height = 44.dp, onClick = onClick)
        }
        Hairline()
    }
}

// ------------------------------------------------------------------ Spotify

@Composable
fun SpotifySheet(state: SpotifyUi?, onDismiss: () -> Unit, onFormat: (String) -> Unit, onDownload: () -> Unit) {
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    val s = last
    NovaSheet(state != null, onDismiss) {
        if (s != null) SpotifyContent(s, onFormat, onDownload)
    }
}

@Composable
fun ColumnScope.SpotifyContent(s: SpotifyUi, onFormat: (String) -> Unit, onDownload: () -> Unit) {
    val c = Nova.colors
    val col = s.collection
    val single = col.ref.type == Spotify.Type.TRACK
    val t0 = col.tracks.firstOrNull()
    val sub = if (single && t0 != null) listOfNotNull(t0.artist, t0.album, t0.durationMs.takeIf { it > 0 }?.let { Fmt.duration(it) }).joinToString(" · ")
    else listOfNotNull(col.owner, stringResource(R.string.spotify_tracks, L10n.num(col.tracks.size))).joinToString(" · ")
    Header(col.cover ?: t0?.cover, MediaKind.AUDIO, col.name, "Spotify · $sub")
    Spacer(Modifier.height(Space.md))
    Note(Icons.Outlined.Info, stringResource(R.string.spotify_source_note))
    Spacer(Modifier.height(Space.md))
    if (!single) {
        SectionLabel(stringResource(R.string.spotify_tracks, L10n.num(col.tracks.size)))
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 300.dp)) {
            items(col.tracks.withIndex().toList(), key = { (i, t) -> (t.id ?: "") + i }) { (i, t) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(L10n.num(i + 1), style = Nova.type.numCaption, color = c.muted2, modifier = Modifier.size(24.dp, 20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = Nova.type.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, style = Nova.type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (t.durationMs > 0) Text(L10n.ltr(Fmt.duration(t.durationMs)), style = Nova.type.numCaption, color = c.muted)
                }
                Hairline()
            }
        }
        Spacer(Modifier.height(Space.md))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.spotify_format), style = Nova.type.body, color = c.muted, modifier = Modifier.weight(1f))
        Pill("M4A", selected = s.format == "m4a", onClick = { onFormat("m4a") })
        Pill("MP3", selected = s.format == "mp3", onClick = { onFormat("mp3") })
    }
    Spacer(Modifier.height(Space.lg))
    Box(Modifier.fillMaxWidth()) {
        VoltButton(
            Modifier.fillMaxWidth(),
            text = if (single) stringResource(R.string.spotify_download) else stringResource(R.string.spotify_download_all, L10n.num(col.tracks.size)),
            icon = Icons.Rounded.Download, height = 56.dp, onClick = onDownload,
        )
    }
}
