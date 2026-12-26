package app.nova.downloader.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.nova.downloader.R
import app.nova.downloader.data.IslandAlign
import app.nova.downloader.data.IslandStyle
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.L10n
import app.nova.downloader.ui.screens.tourTarget
import app.nova.downloader.ui.theme.Nova
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Immutable
data class IslandItem(val id: String, val name: String, val speed: String, val progress: Float, val thumb: String?, val kind: MediaKind)

@Immutable
data class IslandState(
    val activeCount: Int = 0,
    val progress: Float = 0f,
    val speed: String = "",
    val mediaCount: Int = 0,
    val showMedia: Boolean = false,
    val expanded: Boolean = false,
    val items: List<IslandItem> = emptyList(),
    /** A download that just finished; the island says so for a few seconds. */
    val justDone: String? = null,
    /** A download that just failed. */
    val justFailed: String? = null,
    /** Privacy routing is on (shown as a dot on the pill). */
    val privateRouting: Boolean = false,
    val style: IslandStyle = IslandStyle.LIQUID,
    val align: IslandAlign = IslandAlign.CENTER,
) {
    val mode: IslandMode get() = when {
        style == IslandStyle.OFF -> IslandMode.HIDDEN
        expanded && activeCount > 0 -> IslandMode.PANEL
        justFailed != null -> IslandMode.ERROR
        justDone != null && activeCount == 0 -> IslandMode.DONE
        showMedia && mediaCount > 0 -> IslandMode.MEDIA
        activeCount > 0 -> IslandMode.DOWNLOADS
        else -> IslandMode.HIDDEN
    }
}

enum class IslandMode { HIDDEN, DOWNLOADS, MEDIA, PANEL, DONE, ERROR }

/** Force the path renderer (tests compare it with AGSL). */
val LocalIslandForcePath = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Nova's "liquid island": a volt blob that flows out of the display cutout. Geometry is a signed-distance
 * scene (cutout circle + neck capsule + pill/panel + drip) merged with a polynomial smooth-min, so parts
 * melt into each other like liquid. API 33+ renders the SDF with an AGSL RuntimeShader; older devices draw
 * the same geometry as filled paths with concave fillets. Every animated value is read in draw/layout only.
 */
@Composable
fun LiquidIsland(
    state: IslandState,
    topInset: Dp,
    onToggle: () -> Unit,
    onOpenMedia: () -> Unit,
    onPauseAll: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: () -> Unit = {},
) {
    val c = Nova.colors
    val m = Nova.motion
    val d = LocalDensity.current
    val view = LocalView.current
    val forcePath = LocalIslandForcePath.current

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        // Cutout: the real one when the device reports it, else a centered camera at mid status bar.
        val cut0 = remember(wPx, topInset) {
            val r = if (Build.VERSION.SDK_INT >= 28) view.rootWindowInsets?.displayCutout?.boundingRects?.firstOrNull { it.top <= 0 || it.top < with(d) { topInset.toPx() } } else null
            if (r != null && !r.isEmpty) Triple(r.exactCenterX(), r.exactCenterY(), minOf(r.width(), r.height()) / 2f)
            else with(d) { Triple(wPx / 2f, (topInset / 2).toPx().coerceAtLeast(12.dp.toPx()), 8.dp.toPx()) }
        }
        // The owner can pull the island to one side (devices with a corner cutout).
        val cut = remember(cut0, state.align, wPx) {
            val shift = with(d) { 54.dp.toPx() }
            when (state.align) {
                IslandAlign.START -> cut0.copy(first = (cut0.first - shift).coerceAtLeast(shift))
                IslandAlign.END -> cut0.copy(first = (cut0.first + shift).coerceAtMost(wPx - shift))
                IslandAlign.CENTER -> cut0
            }
        }
        val px = { v: Dp -> with(d) { v.toPx() } }
        val pillTopTarget = px(topInset) + px(10.dp)
        val mode = state.mode
        val panelH = px(92.dp) + px(68.dp) * state.items.size.coerceIn(1, 4) + px(14.dp)

        val compact = state.style == IslandStyle.MINIMAL
        val tw = when (mode) {
            IslandMode.HIDDEN -> cut.third * 2.6f
            IslandMode.DOWNLOADS -> if (compact) px(150.dp) else px(230.dp)
            IslandMode.MEDIA -> if (compact) px(160.dp) else px(250.dp)
            IslandMode.DONE, IslandMode.ERROR -> if (compact) px(170.dp) else px(240.dp)
            IslandMode.PANEL -> wPx - px(26.dp)
        }
        val th = when (mode) { IslandMode.HIDDEN -> cut.third * 2f; IslandMode.PANEL -> panelH; else -> px(40.dp) }
        val tTop = if (mode == IslandMode.HIDDEN) cut.second - cut.third else pillTopTarget
        val tRad = if (mode == IslandMode.PANEL) px(34.dp) else th / 2
        val tNeck = if (mode == IslandMode.HIDDEN) 0f else px(14.dp)
        val tAlpha = if (mode == IslandMode.HIDDEN) 0f else 1f
        val tDrip = if (mode == IslandMode.MEDIA) px(44.dp) else 0f

        val aw = remember { Animatable(tw) }; val ah = remember { Animatable(th) }; val at = remember { Animatable(tTop) }
        val ar = remember { Animatable(tRad) }; val an = remember { Animatable(tNeck) }; val aa = remember { Animatable(tAlpha) }
        val drip = remember { Animatable(tDrip) }          // drip center below the pill bottom
        val pull = remember { Animatable(0f) }             // user's drag on the drip
        val morph: AnimationSpec<Float> = m.bouncy<Float>()
        LaunchedEffect(tw, th, tTop, tRad, tNeck, tAlpha) {
            coroutineScope {
                launch { aw.animateTo(tw, morph) }; launch { ah.animateTo(th, morph) }; launch { at.animateTo(tTop, morph) }
                launch { ar.animateTo(tRad, morph) }; launch { an.animateTo(tNeck, m.gentle()) }; launch { aa.animateTo(tAlpha, m.snappy()) }
            }
        }
        LaunchedEffect(tDrip) {
            if (tDrip > 0f && !m.reduced) drip.snapTo(-px(18.dp))
            drip.animateTo(tDrip, m.drip())
        }

        val color = when (mode) {
            IslandMode.ERROR -> c.error
            IslandMode.DONE -> c.success
            else -> c.accent
        }
        // PILL / MINIMAL styles skip the metaball neck and drip: a plain pill, cheaper to draw.
        val plain = state.style == IslandStyle.PILL || state.style == IslandStyle.MINIMAL
        val shader = remember(forcePath, plain) { if (Build.VERSION.SDK_INT >= 33 && !forcePath && !plain) GooShader.create() else null }
        val path = remember { Path() }

        // --- liquid
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = aa.value }.drawBehind {
                if (aa.value <= 0.001f) return@drawBehind
                val g = Geo(
                    cx = cut.first, cy = cut.second, cr = cut.third,
                    left = cut.first - aw.value / 2, top = at.value, w = aw.value, h = ah.value, radius = ar.value.coerceAtMost(minOf(aw.value, ah.value) / 2),
                    neck = if (plain) 0f else an.value,
                    dripY = if (!plain && (drip.value > 0f || pull.value > 0f)) at.value + ah.value + drip.value + pull.value else 0f,
                    dripR = px(21.dp), dripNeck = px(9.dp) * (1f - pull.value / px(90.dp)).coerceIn(0.25f, 1f),
                    k = px(16.dp),
                )
                if (shader != null && Build.VERSION.SDK_INT >= 33) GooShader.draw(this, shader, g, color) else drawGooPath(path, g, color)
            },
        )

        // --- content on the pill / panel (size and position read in layout, not composition)
        val onAccent = c.onAccent
        Box(
            Modifier
                .layout { measurable, _ ->
                    val w = aw.value.roundToInt().coerceAtLeast(1); val h = ah.value.roundToInt().coerceAtLeast(1)
                    val p = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                    layout(w, h) { p.place(0, 0) }
                }
                .offset { IntOffset((cut.first - aw.value / 2).roundToInt(), at.value.roundToInt()) }
                .graphicsLayer { alpha = aa.value }
                .tourTarget("island")
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(if (mode == IslandMode.PANEL) 34.dp else 999.dp))
                .then(
                    if (mode == IslandMode.HIDDEN) Modifier else Modifier
                        .pressable(scale = 0.98f, label = stringResource(R.string.island_label)) {
                            if (mode == IslandMode.MEDIA) onOpenMedia() else onToggle()
                        }
                        .pointerInput(mode) {
                            // Long press: quick actions without opening the panel.
                            detectTapGestures(
                                onLongPress = {
                                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                    onLongPress()
                                },
                            )
                        },
                ),
        ) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = { (fadeIn(spring(stiffness = 600f)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 500f), initialScale = 0.92f)) togetherWith fadeOut(spring(stiffness = 900f)) },
                label = "islandContent",
            ) { md ->
                when (md) {
                    IslandMode.DOWNLOADS -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            if (state.privateRouting) Icon(Icons.Rounded.Shield, null, tint = onAccent, modifier = Modifier.size(14.dp))
                            Ring({ state.progress }, color = onAccent)
                            Text(stringResource(R.string.island_downloads, L10n.num(state.activeCount)), style = Nova.type.button, color = onAccent, maxLines = 1)
                        }
                        Text(L10n.ltr(state.speed), style = Nova.type.numTitle.copy(fontSize = Nova.type.num.fontSize), color = onAccent, maxLines = 1)
                    }
                    IslandMode.MEDIA -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.island_media), style = Nova.type.button, color = onAccent, maxLines = 1)
                        Text(L10n.ltr(stringResource(R.string.island_items, state.mediaCount.toString())), style = Nova.type.numTitle.copy(fontSize = Nova.type.num.fontSize), color = onAccent, maxLines = 1)
                    }
                    IslandMode.DONE -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Check, null, tint = onAccent, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.island_done), style = Nova.type.button, color = onAccent, maxLines = 1)
                        Text(L10n.ltr(state.justDone.orEmpty()), style = Nova.type.numCaption, color = onAccent.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IslandMode.ERROR -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = Nova.colors.bg, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.island_failed), style = Nova.type.button, color = Nova.colors.bg, maxLines = 1)
                        Text(L10n.ltr(state.justFailed.orEmpty()), style = Nova.type.numCaption, color = Nova.colors.bg.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IslandMode.PANEL -> IslandPanel(state, onAccent, onPauseAll)
                    IslandMode.HIDDEN -> Box(Modifier.fillMaxSize())
                }
            }
        }

        // --- drip handle: tap or drag down to open the media sheet
        if (mode == IslandMode.MEDIA && !plain) {
            val scope = rememberCoroutineScope()
            val tracker = remember { VelocityTracker() }
            val dripDesc = stringResource(R.string.island_drip)
            Box(
                Modifier
                    .offset { IntOffset((cut.first - px(24.dp)).roundToInt(), (at.value + ah.value + drip.value + pull.value - px(24.dp)).roundToInt()) }
                    .size(48.dp)
                    .semantics { contentDescription = dripDesc }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { tracker.resetTracking() },
                            onDragEnd = {
                                val v = tracker.calculateVelocity().y
                                val open = pull.value > 36.dp.toPx() || v > 900f
                                scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 300f), initialVelocity = -v.coerceAtMost(3000f)) }
                                if (open) { view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM.takeIf { Build.VERSION.SDK_INT >= 30 } ?: android.view.HapticFeedbackConstants.LONG_PRESS); onOpenMedia() }
                            },
                            onDragCancel = { scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.5f)) } },
                        ) { change, dy ->
                            tracker.addPosition(change.uptimeMillis, change.position)
                            // Rubber band: the further it goes, the harder it pulls back.
                            val resist = 1f - (pull.value / 140.dp.toPx()).coerceIn(0f, 0.8f)
                            scope.launch { pull.snapTo((pull.value + dy * resist).coerceIn(0f, 120.dp.toPx())) }
                        }
                    }
                    .pressable(label = dripDesc) { onOpenMedia() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Download, null, tint = onAccent, modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun IslandPanel(state: IslandState, onAccent: Color, onPauseAll: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.island_downloading), style = Nova.type.button, color = onAccent.copy(alpha = 0.75f))
                Row(verticalAlignment = Alignment.Bottom) {
                    val parts = state.speed.split(' ')
                    AnimatedNumber(parts.firstOrNull().orEmpty(), Nova.type.numHero.copy(fontSize = Nova.type.numHero.fontSize * 0.72f), color = onAccent)
                    Spacer(Modifier.width(6.dp))
                    Text(parts.drop(1).joinToString(" "), style = Nova.type.numTitle, color = onAccent, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            val pause = stringResource(R.string.pause_all)
            Box(
                Modifier.size(60.dp).pressable(label = pause) { onPauseAll() }.clip(CircleShape).background(onAccent).semantics { contentDescription = pause },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Pause, null, tint = Nova.colors.accent, modifier = Modifier.size(26.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        state.items.take(4).forEach { it ->
            Row(Modifier.fillMaxWidth().height(68.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Thumb(it.thumb, it.kind, 44.dp, radius = 22.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(L10n.ltr(it.name), style = Nova.type.numTitle, color = onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(L10n.ltr(it.speed), style = Nova.type.numCaption, color = onAccent.copy(alpha = 0.75f), maxLines = 1)
                    }
                    Spacer(Modifier.height(8.dp))
                    ProgressLine({ it.progress }, color = onAccent, segments = emptyList(), height = 3.dp)
                }
            }
        }
    }
}

/** Scene geometry in px. dripY = 0 means no drip. */
@Immutable
data class Geo(
    val cx: Float, val cy: Float, val cr: Float,
    val left: Float, val top: Float, val w: Float, val h: Float, val radius: Float,
    val neck: Float, val dripY: Float, val dripR: Float, val dripNeck: Float, val k: Float,
)

/** Fallback renderer (API < 33): same geometry as filled shapes; concave quadratic fillets make the joins liquid. */
internal fun DrawScope.drawGooPath(path: Path, g: Geo, color: Color) {
    drawRoundRect(color, Offset(g.left, g.top), Size(g.w, g.h), CornerRadius(g.radius))
    drawCircle(color, g.cr, Offset(g.cx, g.cy))
    if (g.neck > 0.5f) {
        val half = g.neck.coerceAtMost(g.w / 2)
        val topY = g.cy - g.cr
        drawRoundRect(color, Offset(g.cx - half, topY), Size(half * 2, (g.top + g.radius) - topY), CornerRadius(half))
        bridge(path, g.cx, g.top, half, g.k, up = true); drawPath(path, color)
    }
    if (g.dripY > 0f) {
        val bottom = g.top + g.h
        val half = g.dripNeck
        if (half > 0.5f && g.dripY - g.dripR > bottom - half) {
            drawRoundRect(color, Offset(g.cx - half, bottom - half), Size(half * 2, g.dripY - bottom + half), CornerRadius(half))
            bridge(path, g.cx, bottom, half, g.k * 0.8f, up = false); drawPath(path, color)
        }
        drawCircle(color, g.dripR, Offset(g.cx, g.dripY))
    }
}

/** A fillet pair where a neck of half-width [half] meets a horizontal edge at [y]; [up] = the neck rises above it. */
private fun bridge(path: Path, cx: Float, y: Float, half: Float, f: Float, up: Boolean) {
    val s = if (up) -1f else 1f
    path.reset()
    path.moveTo(cx - half - f, y - s)
    path.quadraticBezierTo(cx - half, y, cx - half, y + s * f)
    path.lineTo(cx + half, y + s * f)
    path.quadraticBezierTo(cx + half, y, cx + half + f, y - s)
    path.close()
}

/** AGSL SDF scene: round box ∪ circle ∪ capsules with smooth-min (k) blending, 1-px antialiased edge. */
internal object GooShader {
    private const val SRC = """
uniform float4 uCut;    // cx, cy, r, neckHalf
uniform float4 uBox;    // left, top, w, h
uniform float uRad;
uniform float4 uDrip;   // y, r, neckHalf, unused
uniform float uK;
layout(color) uniform half4 uColor;

float sdBox(float2 p, float2 c, float2 b, float r) {
    float2 q = abs(p - c) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float sdCapsule(float2 p, float2 a, float2 b, float r) {
    float2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0);
    return length(pa - ba * h) - r;
}
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}
half4 main(float2 p) {
    float2 c = uBox.xy + uBox.zw * 0.5;
    float d = sdBox(p, c, uBox.zw * 0.5, uRad);
    float dc = length(p - uCut.xy) - uCut.z;
    if (uCut.w > 0.5) {
        float neck = sdCapsule(p, float2(uCut.x, uCut.y - uCut.z + uCut.w), float2(uCut.x, uBox.y + uRad), uCut.w);
        dc = smin(dc, neck, uK * 0.5);
        d = smin(d, dc, uK);
    } else {
        d = min(d, dc);
    }
    if (uDrip.x > 0.0 && uDrip.y > 0.5) {
        float2 dp = float2(uCut.x, uDrip.x);
        float dd = length(p - dp) - uDrip.y;
        if (uDrip.z > 0.75) {
            float dn = sdCapsule(p, float2(uCut.x, uBox.y + uBox.w - uDrip.z), dp, uDrip.z);
            dd = smin(dd, dn, uK * 0.6);
            d = smin(d, dd, uK);
        } else {
            d = min(d, dd);
        }
    }
    float a = clamp(0.5 - d, 0.0, 1.0);
    return uColor * a;
}
"""

    @RequiresApi(33)
    fun create(): Any? = runCatching { RuntimeShader(SRC) }.getOrNull()

    @RequiresApi(33)
    fun draw(scope: DrawScope, any: Any, g: Geo, color: Color) {
        val sh = any as RuntimeShader
        sh.setFloatUniform("uCut", g.cx, g.cy, g.cr, g.neck)
        sh.setFloatUniform("uBox", g.left, g.top, g.w, g.h)
        sh.setFloatUniform("uRad", g.radius)
        sh.setFloatUniform("uDrip", g.dripY, g.dripR, g.dripNeck, 0f)
        sh.setFloatUniform("uK", g.k)
        sh.setColorUniform("uColor", color.toArgb())
        val bottom = maxOf(g.top + g.h, g.dripY + g.dripR) + g.k
        scope.drawRect(ShaderBrush(sh), Offset.Zero, Size(scope.size.width, bottom.coerceAtMost(scope.size.height)))
    }
}
