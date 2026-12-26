package app.nova.downloader.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.saveable.rememberSaveable
import app.nova.downloader.R
import app.nova.downloader.data.AppLanguage
import app.nova.downloader.Screen
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.components.Geo
import app.nova.downloader.ui.components.GooShader
import app.nova.downloader.ui.components.LocalIslandForcePath
import app.nova.downloader.ui.components.ProgressLine
import app.nova.downloader.ui.components.SegUi
import app.nova.downloader.ui.components.VaultIcon
import app.nova.downloader.ui.components.VoltButton
import app.nova.downloader.ui.components.drawGooPath
import app.nova.downloader.ui.components.pressable
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Space
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

// =================================================================== intro

/**
 * Branded entry (≤ 1.5 s, tap to skip): a volt drop stretches out of the camera cutout (metaball neck),
 * falls with a spring and lands as the dot of "nova.", the letters slide in, then the dot springs back up
 * and spreads into the island pill as the overlay fades and Home rises in. Reduced motion skips it.
 *
 * [freezeAt] (0..1) renders a fixed frame for screenshots.
 */
@Composable
fun IntroAnimation(topInset: Dp, onDone: () -> Unit, freezeAt: Float? = null) {
    val c = Nova.colors
    val m = Nova.motion
    val d = LocalDensity.current
    val px = { v: Dp -> with(d) { v.toPx() } }
    if (m.reduced && freezeAt == null) { LaunchedEffect(Unit) { onDone() }; return }

    val drop = remember { Animatable(0f) }   // 0 = in the cutout, 1 = at the wordmark
    val word = remember { Animatable(0f) }   // letters in
    val rise = remember { Animatable(0f) }   // 0 = dot, 1 = island pill
    val fade = remember { Animatable(1f) }   // overlay alpha
    var done by remember { mutableStateOf(false) }
    fun finish() { if (!done) { done = true; onDone() } }

    if (freezeAt != null) {
        LaunchedEffect(freezeAt) {
            val f = freezeAt
            drop.snapTo((f / 0.4f).coerceIn(0f, 1f)); word.snapTo(((f - 0.25f) / 0.3f).coerceIn(0f, 1f))
            rise.snapTo(((f - 0.65f) / 0.3f).coerceIn(0f, 1f)); fade.snapTo(if (f > 0.9f) 1f - (f - 0.9f) * 10f else 1f)
        }
    } else LaunchedEffect(Unit) {
        withTimeoutOrNull(1_500) {
            coroutineScope {
                launch { drop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
                delay(280)
                launch { word.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 420f)) }
                delay(520)
                rise.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 300f))
                fade.animateTo(0f, spring(stiffness = 900f))
            }
        }
        finish()
    }

    val measurer = rememberTextMeasurer()
    val style = Nova.type.numHero.copy(color = c.text)
    val label = stringResource(R.string.intro_skip)
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) GooShader.create() else null }
    val forcePath = LocalIslandForcePath.current
    val path = remember { Path() }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .background(c.bg)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { finish() } },
    ) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val layout = remember(style, w) { measurer.measure("nova", style) }
        Box(Modifier.fillMaxSize().drawBehind {
            val cx = w / 2f
            val cy = (px(topInset) / 2).coerceAtLeast(px(12.dp))
            val cr = px(8.dp)
            val dotY = h * 0.44f
            val dotR = px(9.dp)
            val p = drop.value; val r = rise.value
            // Wordmark: letters end just left of the dot, sliding in from the dot.
            val tw = layout.size.width.toFloat()
            val textX = cx - dotR - px(4.dp) - tw + (1f - word.value) * px(18.dp)
            val textY = dotY + dotR - layout.size.height * 0.80f
            if (word.value > 0.01f && r < 0.999f) {
                drawText(layout, topLeft = Offset(textX, textY), alpha = (word.value * (1f - r * 1.4f)).coerceIn(0f, 1f))
            }
            // Drop position: falls from the cutout to the dot, then rises to the island pill.
            val pillTop = px(topInset) + px(10.dp)
            val y = cy + (dotY - cy) * p - (dotY - (pillTop + px(20.dp))) * r
            val pillW = px(230.dp) * r; val pillH = px(40.dp) * r
            val g = Geo(
                cx = cx, cy = cy, cr = cr,
                left = cx - pillW / 2, top = pillTop + px(20.dp) * (1f - r), w = pillW, h = pillH, radius = pillH / 2,
                neck = px(14.dp) * r, dripY = if (r < 0.98f) y else 0f, dripR = (dotR + px(3.dp) * (1f - p)) * (1f - r * 0.6f),
                // The neck thins as the drop leaves the cutout, then snaps (goo breaks) halfway down.
                dripNeck = (px(7.dp) * (1f - p * 1.8f)).coerceAtLeast(0f), k = px(14.dp),
            )
            val gFall = if (r == 0f) g.copy(left = cx, top = cy, w = 0f, h = 0f, radius = 0f) else g
            if (shader != null && !forcePath && Build.VERSION.SDK_INT >= 33) GooShader.draw(this, shader, gFall, c.accent)
            else drawGooPath(path, gFall, c.accent)
        })
    }
}

// =================================================================== onboarding pages

@Immutable
private data class Page(val title: Int, val body: Int)

private val Pages = listOf(
    Page(R.string.ob1_title, R.string.ob1_body),
    Page(R.string.ob2_title, R.string.ob2_body),
    Page(R.string.ob3_title, R.string.ob3_body),
    Page(R.string.ob4_title, R.string.ob4_body),
)

/**
 * First run: the language is picked before anything else (the whole UI is RTL in Persian), then the
 * four intro pages. [language] is the current choice and [onLanguage] applies it immediately, so the
 * rest of onboarding is already in the chosen language.
 */
@Composable
fun OnboardingPager(
    onSkip: () -> Unit,
    onFinish: () -> Unit,
    initialPage: Int = 0,
    language: AppLanguage = AppLanguage.SYSTEM,
    onLanguage: (AppLanguage) -> Unit = {},
    showLanguage: Boolean = true,
) {
    var picked by rememberSaveable { mutableStateOf(!showLanguage) }
    if (!picked) {
        LanguagePage(language, onPick = { onLanguage(it) }, onContinue = { picked = true })
        return
    }
    val c = Nova.colors
    val pager = rememberPagerState(initialPage) { Pages.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(c.bg).padding(horizontal = Space.gutter)) {
        Spacer(Modifier.height(LocalInsets.current.top + Space.lg))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append("nova"); pushStyle(androidx.compose.ui.text.SpanStyle(color = c.accent.takeIf { c.isDark } ?: c.text)); append("."); pop()
                }, style = Nova.type.numLarge, color = c.text)
            }
            Spacer(Modifier.weight(1f))
            if (pager.currentPage < Pages.lastIndex) Text(
                stringResource(R.string.skip), style = Nova.type.button, color = c.muted,
                modifier = Modifier.heightIn(min = 48.dp).pressable { onSkip() }.padding(horizontal = 8.dp, vertical = 14.dp),
            )
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            Column(
                Modifier.fillMaxSize().graphicsLayer {
                    // Parallax: the art travels slower than the page and fades at the edges.
                    val off = (pager.currentPage - i) + pager.currentPageOffsetFraction
                    alpha = 1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.6f
                },
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.fillMaxWidth().height(300.dp).graphicsLayer {
                        val off = (pager.currentPage - i) + pager.currentPageOffsetFraction
                        translationX = off * size.width * 0.35f
                    },
                    contentAlignment = Alignment.Center,
                ) { PageArt(i, active = pager.currentPage == i) }
                Spacer(Modifier.height(Space.xxl))
                Text(stringResource(Pages[i].title), style = Nova.type.headline.copy(fontSize = Nova.type.headline.fontSize * 0.86f), color = c.text)
                Spacer(Modifier.height(Space.md))
                Text(stringResource(Pages[i].body), style = Nova.type.body, color = c.muted)
                if (i == Pages.lastIndex) {
                    val uri = androidx.compose.ui.platform.LocalUriHandler.current
                    Spacer(Modifier.height(Space.lg))
                    Text(stringResource(R.string.onboard_community), style = Nova.type.caption, color = c.muted)
                    Spacer(Modifier.height(Space.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        app.nova.downloader.ui.components.Pill(stringResource(R.string.about_channel), height = 40.dp, onClick = { runCatching { uri.openUri(CommunityLinks.CHANNEL) } })
                        app.nova.downloader.ui.components.Pill(stringResource(R.string.about_group), height = 40.dp, onClick = { runCatching { uri.openUri(CommunityLinks.GROUP) } })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = LocalInsets.current.bottom + Space.xl), verticalAlignment = Alignment.CenterVertically) {
            Dots(pager.currentPage + pager.currentPageOffsetFraction, Pages.size)
            Spacer(Modifier.weight(1f))
            val last = pager.currentPage == Pages.lastIndex
            AnimatedContent(last, label = "obBtn", transitionSpec = { fadeIn(spring(stiffness = 600f)) togetherWith fadeOut(spring(stiffness = 900f)) }) { l ->
                VoltButton(
                    text = stringResource(if (l) R.string.start_tour else R.string.next), height = 56.dp,
                    onClick = { if (l) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = spring(dampingRatio = 0.9f, stiffness = 380f)) } },
                )
            }
        }
    }
}

/** Page dots: the active one stretches into a volt pill, following the swipe continuously. */
@Composable
private fun Dots(pos: Float, n: Int) {
    val c = Nova.colors
    val dir = LocalLayoutDirection.current
    Box(Modifier.size(width = (n * 16 + 20).dp, height = 12.dp).drawBehind {
        val gap = 16.dp.toPx(); val r = 3.5.dp.toPx()
        for (i in 0 until n) {
            val t = (1f - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)
            val extra = 20.dp.toPx() * t
            var x = i * gap + (if (pos > i) 20.dp.toPx() * (1f - t) else 0f)
            if (pos >= i + 1) x = i * gap + 20.dp.toPx()
            val left = if (dir == LayoutDirection.Rtl) size.width - x - (2 * r + extra) else x
            drawRoundRect(androidx.compose.ui.graphics.lerp(c.s3, c.accent.takeIf { c.isDark } ?: c.text, t), Offset(left, size.height / 2 - r), Size(2 * r + extra, 2 * r), CornerRadius(r))
        }
    })
}

/** Step 0 of onboarding: language, with each option written in its own script. */
@Composable
private fun LanguagePage(selected: AppLanguage, onPick: (AppLanguage) -> Unit, onContinue: () -> Unit) {
    val c = Nova.colors
    Column(
        Modifier.fillMaxSize().background(c.bg).padding(horizontal = Space.gutter),
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(LocalInsets.current.top))
        Text(stringResource(R.string.language_pick), style = Nova.type.headline.copy(fontSize = Nova.type.headline.fontSize * 0.8f), color = c.text)
        Spacer(Modifier.height(Space.sm))
        Text(stringResource(R.string.language_pick_sub), style = Nova.type.body, color = c.muted)
        Spacer(Modifier.height(Space.xxl))
        listOf(AppLanguage.FA to "فارسی", AppLanguage.EN to "English", AppLanguage.SYSTEM to stringResource(R.string.theme_system)).forEach { (lang, label) ->
            val on = lang == selected
            Row(
                Modifier.fillMaxWidth().height(62.dp)
                    .pressable(scale = 0.985f, label = label) { onPick(lang) }
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (on) c.s2 else c.s1)
                    .border(if (on) 2.dp else 1.dp, if (on) (c.accent.takeIf { c.isDark } ?: c.text) else c.hairline, RoundedCornerShape(20.dp))
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = Nova.type.title, color = c.text, modifier = Modifier.weight(1f))
                if (on) Icon(androidx.compose.material.icons.Icons.Rounded.Check, null, tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(Space.md))
        }
        Spacer(Modifier.height(Space.xl))
        VoltButton(Modifier.fillMaxWidth(), text = stringResource(R.string.next), height = 56.dp, onClick = onContinue)
        Spacer(Modifier.height(LocalInsets.current.bottom + Space.xl))
    }
}

@Composable
private fun PageArt(i: Int, active: Boolean) {
    val c = Nova.colors
    when (i) {
        0 -> PhoneArt()
        1 -> ConnectionsArt(active)
        2 -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ArtTile(Modifier.offset(y = (-14).dp)) {
                androidx.compose.material3.Icon(VaultIcon, null, tint = c.text, modifier = Modifier.size(44.dp))
                Spacer(Modifier.height(Space.md))
                Text(stringResource(R.string.vault), style = Nova.type.title, color = c.text)
                Text(stringResource(R.string.locked), style = Nova.type.caption, color = c.muted)
            }
            ArtTile(Modifier.offset(y = 18.dp), volt = true) {
                androidx.compose.material3.Icon(Icons.Outlined.DarkMode, null, tint = c.onAccent, modifier = Modifier.size(44.dp))
                Spacer(Modifier.height(Space.md))
                Text("02:00", style = Nova.type.numLarge, color = c.onAccent)
                Text(stringResource(R.string.wifi_only), style = Nova.type.caption, color = c.onAccent.copy(alpha = 0.75f))
            }
        }
        else -> Box(contentAlignment = Alignment.Center) {
            Box(Modifier.size(210.dp).clip(CircleShape).background(c.s1).border(1.dp, c.hairline, CircleShape))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append("nova"); pushStyle(androidx.compose.ui.text.SpanStyle(color = c.accent.takeIf { c.isDark } ?: c.text)); append("."); pop()
                }, style = Nova.type.numHero, color = c.text)
            }
        }
    }
}

@Composable
private fun ArtTile(modifier: Modifier, volt: Boolean = false, content: @Composable () -> Unit) {
    val c = Nova.colors
    Column(
        modifier.width(140.dp).clip(RoundedCornerShape(26.dp)).background(if (volt) c.accent else c.s1)
            .border(1.dp, if (volt) c.accent else c.hairline, RoundedCornerShape(26.dp)).padding(18.dp),
    ) { content() }
}

/** A tiny phone: address bar, a video, and the island dripping a drop — the detection story in one picture. */
@Composable
private fun PhoneArt() {
    val c = Nova.colors
    val path = remember { Path() }
    Box(Modifier.size(190.dp, 300.dp).clip(RoundedCornerShape(30.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(30.dp)).drawBehind {
        val u = 1.dp.toPx()
        // address bar + page
        drawRoundRect(c.s2, Offset(14 * u, 104 * u), Size(size.width - 28 * u, 24 * u), CornerRadius(8 * u))
        drawRoundRect(c.s3, Offset(14 * u, 138 * u), Size(size.width - 28 * u, 86 * u), CornerRadius(12 * u))
        drawCircle(c.text.copy(alpha = 0.9f), 12 * u, Offset(size.width / 2, 181 * u))
        drawRoundRect(c.s2, Offset(14 * u, 236 * u), Size(size.width * 0.55f, 8 * u), CornerRadius(4 * u))
        drawRoundRect(c.s2, Offset(14 * u, 252 * u), Size(size.width * 0.35f, 8 * u), CornerRadius(4 * u))
        // island with a drip (path renderer: same shapes as the real one)
        val cx = size.width / 2
        drawGooPath(path, Geo(cx, 12 * u, 5 * u, cx - 60 * u, 24 * u, 120 * u, 24 * u, 12 * u, 8 * u, 76 * u, 12 * u, 5 * u, 9 * u), c.accent)
    }) {
        Icon(Icons.Rounded.ArrowDownward, null, tint = c.onAccent, modifier = Modifier.align(Alignment.TopCenter).padding(top = 68.dp).size(14.dp))
    }
}

@Composable
private fun ConnectionsArt(active: Boolean) {
    val c = Nova.colors
    val m = Nova.motion
    val fill = remember { List(4) { Animatable(if (m.reduced) 0.7f else 0f) } }
    LaunchedEffect(active) {
        if (!active || m.reduced) return@LaunchedEffect
        fill.forEach { it.snapTo(0f) }
        coroutineScope { fill.forEachIndexed { i, a -> launch { delay(i * 90L); a.animateTo(listOf(0.95f, 0.7f, 0.85f, 0.55f)[i], spring(dampingRatio = 0.9f, stiffness = 60f)) } } }
    }
    Column(
        Modifier.width(260.dp).clip(RoundedCornerShape(26.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(26.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(L10n.ltr("8 connections"), style = Nova.type.numTitle, color = c.muted)
        repeat(3) { row ->
            ProgressLine({ 0f }, segments = (0 until 4).map { s -> SegUi(s / 4f, (s + 1) / 4f, (fill[(s + row) % 4].value * (1f - row * 0.15f)).coerceIn(0f, 1f)) }, height = 4.dp)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("12.4", style = Nova.type.numHero.copy(fontSize = Nova.type.numHero.fontSize * 0.7f), color = c.text)
                Text(" MB/s", style = Nova.type.numTitle, color = c.muted, modifier = Modifier.padding(bottom = 6.dp))
            }
        }
    }
}

// =================================================================== guided tour

@Immutable
data class TourStep(val target: String, val screen: Screen, val title: Int, val body: Int)

val TourSteps = listOf(
    TourStep("search", Screen.Home, R.string.tour_search_t, R.string.tour_search_b),
    TourStep("clipboard", Screen.Home, R.string.tour_clip_t, R.string.tour_clip_b),
    TourStep("shortcuts", Screen.Home, R.string.tour_short_t, R.string.tour_short_b),
    TourStep("island", Screen.Home, R.string.tour_island_t, R.string.tour_island_b),
    TourStep("address", Screen.Browser, R.string.tour_address_t, R.string.tour_address_b),
    TourStep("island", Screen.Browser, R.string.tour_drip_t, R.string.tour_drip_b),
    TourStep("speed", Screen.Downloads, R.string.tour_speed_t, R.string.tour_speed_b),
    TourStep("dl_tabs", Screen.Downloads, R.string.tour_conns_t, R.string.tour_conns_b),
    TourStep("settings", Screen.Settings, R.string.tour_settings_t, R.string.tour_settings_b),
)

/** Where tour targets are on screen (root coordinates). Targets only report while a tour runs. */
@Stable
class TourRegistry {
    var active by mutableStateOf(false)
    val rects = mutableStateMapOf<String, Rect>()
}

val LocalTour = staticCompositionLocalOf<TourRegistry?> { null }

@Composable
fun Modifier.tourTarget(key: String): Modifier {
    val reg = LocalTour.current ?: return this
    if (!reg.active) return this
    return onGloballyPositioned { reg.rects[key] = it.boundsInRoot() }
}

/**
 * Coach mark: dims the screen, cuts a rounded spotlight around the target (spring-animated between
 * steps, with a soft pulse ring) and shows a caption bubble above or below it. No arrows.
 */
@Composable
fun TourOverlay(step: Int, target: Rect?, onNext: () -> Unit, onSkip: () -> Unit) {
    val c = Nova.colors
    val m = Nova.motion
    val s = TourSteps[step]
    val d = LocalDensity.current
    val pad = with(d) { 8.dp.toPx() }
    val l = remember { Animatable(0f) }; val t = remember { Animatable(0f) }; val r = remember { Animatable(0f) }; val b = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val tr = target ?: return@LaunchedEffect
        val first = l.value == 0f && r.value == 0f
        val spec = if (first) spring<Float>(stiffness = 100_000f) else m.bouncy<Float>()
        coroutineScope {
            launch { l.animateTo(tr.left - pad, spec) }; launch { t.animateTo(tr.top - pad, spec) }
            launch { r.animateTo(tr.right + pad, spec) }; launch { b.animateTo(tr.bottom + pad, spec) }
        }
        if (!m.reduced) { pulse.snapTo(0f); pulse.animateTo(1f, spring(dampingRatio = 1f, stiffness = 40f)) }
    }
    var h by remember { mutableStateOf(0) }
    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { h = it.height }
            .pointerInput(Unit) { detectTapGestures { } }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawBehind {
                drawRect(Color.Black.copy(alpha = if (c.isDark) 0.72f else 0.55f))
                if (target != null) {
                    val rr = Rect(l.value, t.value, r.value, b.value)
                    val rad = CornerRadius(minOf(22.dp.toPx(), rr.height / 2))
                    drawRoundRect(Color.Transparent, rr.topLeft, rr.size, rad, blendMode = BlendMode.Clear)
                    drawRoundRect(c.accent.takeIf { c.isDark } ?: Color.White, rr.topLeft, rr.size, rad, style = Stroke(2.dp.toPx()))
                    val p = pulse.value
                    if (p in 0.01f..0.99f) {
                        val g = 10.dp.toPx() * p
                        drawRoundRect((c.accent.takeIf { c.isDark } ?: Color.White).copy(alpha = 0.5f * (1f - p)), Offset(rr.left - g, rr.top - g), Size(rr.width + 2 * g, rr.height + 2 * g), CornerRadius(rad.x + g), style = Stroke(2.dp.toPx()))
                    }
                }
            },
    ) {
        // Caption bubble below targets in the upper half, above those in the lower half.
        val below = target == null || target.center.y < h * 0.55f
        val y = with(d) {
            when {
                target == null -> (h / 2f - 120.dp.toPx())
                below -> target.bottom + 22.dp.toPx()
                else -> target.top - 22.dp.toPx() - 210.dp.toPx()
            }
        }
        val ay = remember { Animatable(y) }
        LaunchedEffect(y) { ay.animateTo(y, m.bouncy()) }
        Column(
            Modifier.padding(horizontal = Space.gutter).offset { IntOffset(0, ay.value.roundToInt()) }
                .fillMaxWidth().widthIn(max = 420.dp)
                .clip(RoundedCornerShape(24.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(24.dp)).padding(18.dp),
        ) {
            Text(L10n.ltr("${L10n.num(step + 1)} / ${L10n.num(TourSteps.size)}"), style = Nova.type.label, color = c.muted2)
            Spacer(Modifier.height(6.dp))
            AnimatedContent(step, label = "tourText", transitionSpec = {
                (fadeIn(spring(stiffness = 600f)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 500f)) { it / 4 }) togetherWith fadeOut(spring(stiffness = 900f))
            }) { st ->
                Column {
                    Text(stringResource(TourSteps[st].title), style = Nova.type.sheetTitle.copy(fontSize = Nova.type.sheetTitle.fontSize * 0.9f), color = c.text)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(TourSteps[st].body), style = Nova.type.body, color = c.muted)
                }
            }
            Spacer(Modifier.height(Space.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.skip), style = Nova.type.button, color = c.muted, modifier = Modifier.heightIn(min = 48.dp).pressable { onSkip() }.padding(vertical = 14.dp, horizontal = 4.dp))
                Spacer(Modifier.weight(1f))
                VoltButton(text = stringResource(if (step == TourSteps.lastIndex) R.string.done else R.string.next), height = 48.dp, onClick = onNext)
            }
        }
    }
}

