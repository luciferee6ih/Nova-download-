package app.nova.downloader.ui.components

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.nova.downloader.download.MediaKind
import app.nova.downloader.ui.theme.Nova
import app.nova.downloader.ui.theme.Radius
import app.nova.downloader.ui.theme.Space
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

// ------------------------------------------------------------------ shared elements

val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** Shared-element bounds between screens (list thumbnail → player). No-op outside the nav host (tests). */
@Composable
fun Modifier.sharedElementKey(key: String): Modifier {
    val sts = LocalSharedScope.current ?: return this
    val avs = LocalNavAnimScope.current ?: return this
    val reduced = Nova.motion.reduced
    return with(sts) {
        this@sharedElementKey.sharedElement(
            rememberSharedContentState(key), avs,
            boundsTransform = BoundsTransform { _, _ -> if (reduced) spring(stiffness = 100_000f) else spring(dampingRatio = 0.86f, stiffness = 380f) },
        )
    }
}

// ------------------------------------------------------------------ preview images (tests)

/** Tests provide decoded bitmaps for thumbnail URLs so screenshots show real images without network. */
val LocalPreviewImages = staticCompositionLocalOf<Map<String, ImageBitmap>> { emptyMap() }

// ------------------------------------------------------------------ grain

private var grainCache: ImageBitmap? = null

private fun grainBitmap(): ImageBitmap = grainCache ?: run {
    val n = 160
    val px = IntArray(n * n)
    val r = Random(7)
    for (i in px.indices) {
        val v = r.nextInt(256)
        px[i] = (v shl 24) or 0x00FFFFFF.and((v shl 16) or (v shl 8) or v)
    }
    Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap().also { grainCache = it }
}

/** Subtle film grain, drawn from one cached tile (no per-frame work). */
fun Modifier.grain(alpha: Float = 0.045f): Modifier = composed {
    val on = app.nova.downloader.ui.theme.LocalGrain.current
    if (!on) this else drawBehind {
        val brush = ShaderBrush(ImageShader(grainBitmap(), TileMode.Repeated, TileMode.Repeated))
        drawRect(brush, alpha = alpha)
    }
}

// ------------------------------------------------------------------ press feedback

/** Click with scale-0.97 spring press feedback and a light haptic tick. Scale is read in the layer, not in composition. */
@Composable
fun Modifier.pressable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    label: String? = null,
    haptic: Boolean = true,
    scale: Float = 0.97f,
    onClick: () -> Unit,
): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s = animateFloatAsState(if (pressed && enabled) scale else 1f, Nova.motion.press(), label = "press")
    val view = LocalView.current
    val hapticsOn = app.nova.downloader.ui.theme.LocalHaptics.current
    return this
        .graphicsLayer { scaleX = s.value; scaleY = s.value }
        .clickable(src, indication = null, enabled = enabled, role = role, onClickLabel = label) {
            if (haptic && hapticsOn) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
}

// ------------------------------------------------------------------ basic pieces

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    val c = Nova.colors.hairline
    Box(modifier.fillMaxWidth().height(1.dp).background(c))
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text, style = Nova.type.label, color = Nova.colors.muted2)
        trailing?.invoke(this)
    }
}

@Composable
fun IconBox(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    radius: Dp = Radius.icon,
    bg: Color = Nova.colors.s2,
    tint: Color = Nova.colors.text,
    iconSize: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier
            .size(size.coerceAtLeast(40.dp))
            .then(if (onClick != null) Modifier.pressable(label = contentDescription) { onClick() } else Modifier)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(iconSize)) }
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
    textStyle: TextStyle = Nova.type.bodyStrong,
    height: Dp = 40.dp,
    onClick: (() -> Unit)? = null,
) {
    val c = Nova.colors
    val bg by animateColorAsState(if (selected) c.text else c.s2, Nova.motion.snappy(), label = "pillBg")
    val fg by animateColorAsState(if (selected) c.bg else c.text, Nova.motion.snappy(), label = "pillFg")
    Row(
        modifier
            .heightIn(min = height)
            .then(if (onClick != null) Modifier.pressable { onClick() } else Modifier)
            .clip(CircleShape)
            .drawBehind { drawRect(bg) }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        Text(text, style = textStyle, color = fg, maxLines = 1)
    }
}

@Composable
fun VoltButton(
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    contentDescription: String? = text,
    height: Dp = 48.dp,
    enabled: Boolean = true,
    textStyle: TextStyle = Nova.type.button,
    onClick: () -> Unit,
) {
    val c = Nova.colors
    Row(
        modifier
            .heightIn(min = height)
            .pressable(enabled = enabled, label = contentDescription) { onClick() }
            .clip(RoundedCornerShape(Radius.button))
            .background(if (enabled) c.accent else c.s3)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .padding(horizontal = if (text == null) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        val fg = if (enabled) c.onAccent else c.muted
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        if (text != null) Text(text, style = textStyle, color = fg, maxLines = 1)
    }
}

@Composable
fun NovaToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    val c = Nova.colors
    val t = animateFloatAsState(if (checked) 1f else 0f, Nova.motion.bouncy(), label = "toggle")
    val dir = LocalLayoutDirection.current
    Box(
        modifier
            .size(52.dp, 48.dp)
            .pressable(role = Role.Switch, label = label) { onChange(!checked) }
            .semantics { if (label != null) contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(48.dp, 28.dp).drawBehind {
            val p = t.value
            val off = c.s3; val on = c.accent
            val track = androidx.compose.ui.graphics.lerp(off, on, p)
            drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
            val r = size.height / 2 - 3.dp.toPx()
            // RTL: "on" thumb sits at the end (left), like the reference.
            val startX = if (dir == LayoutDirection.Rtl) size.width - size.height / 2 else size.height / 2
            val endX = if (dir == LayoutDirection.Rtl) size.height / 2 else size.width - size.height / 2
            val x = startX + (endX - startX) * p
            drawCircle(androidx.compose.ui.graphics.lerp(c.muted, c.onAccent, p), r, Offset(x, size.height / 2))
        })
    }
}

@Composable
fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit, decLabel: String, incLabel: String) {
    val c = Nova.colors
    Row(
        Modifier.clip(RoundedCornerShape(Radius.button + 4.dp)).background(c.s2).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepBtn("+", incLabel, value < range.last) { onChange(value + 1) }
        AnimatedNumber(value.toString(), Nova.type.numLarge, Modifier.widthIn(min = 28.dp))
        StepBtn("−", decLabel, value > range.first) { onChange(value - 1) }
    }
}

@Composable
private fun StepBtn(sym: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).pressable(enabled = enabled, label = label) { onClick() }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(sym, style = Nova.type.numLarge, color = if (enabled) Nova.colors.text else Nova.colors.muted2)
    }
}

/** Thin slider: volt active track from the start side, light thumb. Value snaps to integers in [range]. */
@Composable
fun NovaSlider(value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    val c = Nova.colors
    val dir = LocalLayoutDirection.current
    val frac = (value - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)
    val anim = animateFloatAsState(frac, Nova.motion.snappy(), label = "slider")
    var widthPx by remember { mutableIntStateOf(1) }
    val view = LocalView.current
    fun set(x: Float) {
        val f0 = (x / widthPx).coerceIn(0f, 1f)
        val f = if (dir == LayoutDirection.Rtl) 1f - f0 else f0
        val v = (range.first + f * (range.last - range.first)).roundToInt().coerceIn(range)
        if (v != value) { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); onChange(v) }
    }
    Box(
        modifier
            .height(48.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .semantics { if (label != null) contentDescription = "$label $value" }
            .pointerInput(value, widthPx) { detectTapGestures { set(it.x) } }
            .pointerInput(value, widthPx) { detectHorizontalDragGestures { ch, _ -> set(ch.position.x) } }
            .drawBehind {
                val y = size.height / 2
                val th = 4.dp.toPx()
                val r = 11.dp.toPx()
                val left = r; val right = size.width - r
                drawLine(c.s3, Offset(left, y), Offset(right, y), th, StrokeCap.Round)
                val p = anim.value
                val x = if (dir == LayoutDirection.Rtl) right - (right - left) * p else left + (right - left) * p
                val startX = if (dir == LayoutDirection.Rtl) right else left
                drawLine(c.accent, Offset(startX, y), Offset(x, y), th, StrokeCap.Round)
                drawCircle(c.text, r, Offset(x, y))
            },
    )
}

/** Segmented control with a spring-animated indicator. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Nova.colors
    var w by remember { mutableIntStateOf(0) }
    val pos = animateFloatAsState(selected.toFloat(), Nova.motion.bouncy(), label = "seg")
    val dir = LocalLayoutDirection.current
    Box(
        modifier.clip(RoundedCornerShape(Radius.button + 4.dp)).background(c.s2).padding(4.dp).onSizeChanged { w = it.width },
    ) {
        val n = options.size
        Box(Modifier.matchParentSize().drawBehind {
            val segW = size.width / n
            val p = pos.value
            val x = if (dir == LayoutDirection.Rtl) size.width - segW * (p + 1) else segW * p
            drawRoundRect(c.text, topLeft = Offset(x, 0f), size = Size(segW, size.height), cornerRadius = CornerRadius(12.dp.toPx()))
        })
        Row {
            options.forEachIndexed { i, o ->
                val fg by animateColorAsState(if (i == selected) c.bg else c.muted, Nova.motion.snappy(), label = "segFg")
                Box(
                    Modifier.weight(1f).height(44.dp).pressable(role = Role.Tab, label = o) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(o, style = Nova.type.bodyStrong, color = fg, maxLines = 1) }
            }
        }
    }
}

// ------------------------------------------------------------------ numbers

/** Each character rolls vertically with a spring when it changes. */
@Composable
fun AnimatedNumber(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Nova.colors.text) {
    val reduced = Nova.motion.reduced
    // Digits always read left-to-right, also inside RTL layouts.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(modifier, horizontalArrangement = Arrangement.Center) {
        text.forEachIndexed { i, ch ->
            if (reduced) Text(ch.toString(), style = style, color = color)
            else AnimatedContent(
                targetState = ch,
                transitionSpec = {
                    val up = (targetState.digitToIntOrNull() ?: 0) > (initialState.digitToIntOrNull() ?: 0)
                    (slideInVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { if (up) it else -it } + fadeIn(spring(stiffness = 800f))) togetherWith
                        (slideOutVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { if (up) -it else it } + fadeOut(spring(stiffness = 800f)))
                },
                label = "digit$i",
            ) { c -> Text(c.toString(), style = style, color = color) }
        }
    } }
}

// ------------------------------------------------------------------ progress

@Immutable
data class SegUi(val start: Float, val end: Float, val done: Float)

/**
 * 3-dp progress line. With [segments] (fractions of the file) each connection's range is drawn with a
 * small gap between ranges, so the user sees the connections at work. Reads [progress] in the draw phase.
 */
@Composable
fun ProgressLine(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    segments: List<SegUi> = emptyList(),
    color: Color = Nova.colors.accent,
    height: Dp = 3.dp,
) {
    val track = Nova.colors.s3
    val dir = LocalLayoutDirection.current
    Box(modifier.fillMaxWidth().height(height + 2.dp).drawBehind {
        val y = size.height / 2
        val h = height.toPx()
        val gap = 3.dp.toPx()
        fun xOf(f: Float) = if (dir == LayoutDirection.Rtl) size.width * (1f - f) else size.width * f
        fun line(a: Float, b: Float, c: Color) {
            val x1 = xOf(a); val x2 = xOf(b)
            drawLine(c, Offset(minOf(x1, x2), y), Offset(maxOf(x1, x2), y), h, StrokeCap.Butt)
        }
        if (segments.size > 1) {
            segments.forEach { s ->
                val g = gap / size.width / 2
                val a = (s.start + g).coerceAtMost(s.end); val b = (s.end - g).coerceAtLeast(a)
                line(a, b, track)
                val fillEnd = a + (b - a) * s.done.coerceIn(0f, 1f)
                if (fillEnd > a) line(a, fillEnd, color)
            }
        } else {
            line(0f, 1f, track)
            val p = progress()
            if (p > 0f) line(0f, p.coerceIn(0f, 1f), color)
        }
    })
}

@Composable
fun Ring(progress: () -> Float, modifier: Modifier = Modifier, color: Color, size: Dp = 22.dp, stroke: Dp = 2.6.dp) {
    Box(modifier.size(size).drawBehind {
        val s = stroke.toPx()
        val r = this.size.minDimension / 2 - s / 2
        drawCircle(color.copy(alpha = 0.25f), r, style = Stroke(s))
        drawArc(color, -90f, 360f * progress().coerceIn(0f, 1f), false, topLeft = Offset(s / 2, s / 2), size = Size(r * 2, r * 2), style = Stroke(s, cap = StrokeCap.Round))
    })
}

// ------------------------------------------------------------------ thumbnails

fun kindIcon(kind: MediaKind): ImageVector = when (kind) {
    MediaKind.VIDEO -> Icons.Outlined.Movie
    MediaKind.AUDIO -> Icons.Outlined.AudioFile
    MediaKind.IMAGE -> Icons.Outlined.Image
    MediaKind.OTHER -> Icons.Outlined.InsertDriveFile
}

/** Thumbnail decoded at its display size (Coil), with a kind icon while loading or when there is none. */
@Composable
fun Thumb(model: Any?, kind: MediaKind, size: Dp, modifier: Modifier = Modifier, radius: Dp = Radius.thumb, tag: String? = null, height: Dp = size) {
    val c = Nova.colors
    val px = with(LocalDensity.current) { size.roundToPx() }
    val preview = (model as? String)?.let { LocalPreviewImages.current[it] }
    Box(modifier.size(size, height).clip(RoundedCornerShape(radius)).background(c.s2), contentAlignment = Alignment.Center) {
        Icon(kindIcon(kind), null, tint = c.muted2, modifier = Modifier.size(size / 2.4f))
        when {
            preview != null -> Image(preview, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            model != null -> AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(model).size(px).crossfade(true).build(),
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
            )
        }
        if (tag != null) Text(
            app.nova.downloader.ui.L10n.ltr(tag), style = Nova.type.numCaption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
            color = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

// ------------------------------------------------------------------ entrance

/** Staggered entrance (fade + rise) for list items, once per key. Values are read in the layer. */
@Composable
fun Modifier.staggerIn(index: Int): Modifier {
    val m = Nova.motion
    if (m.reduced) return this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(m.staggerMs * index.coerceAtMost(10))
        a.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 320f))
    }
    return graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 18.dp.toPx() }
}

// ------------------------------------------------------------------ sheet

/**
 * Bottom sheet drawn in the window (no popup, so screenshots include it). Drag anywhere: nested scroll hands
 * leftover downward drags to the sheet, and a fling past 1200 px/s or a drag past 30% dismisses it.
 */
@Composable
fun NovaSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val m = Nova.motion
    val c = Nova.colors
    var heightPx by remember { mutableIntStateOf(0) }
    val offset = remember { Animatable(if (visible && m.reduced) 0f else 4000f) }
    var shown by remember { mutableStateOf(visible) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(visible, heightPx) {
        if (visible) {
            shown = true
            if (heightPx > 0 && offset.value > heightPx) offset.snapTo(heightPx.toFloat())
            offset.animateTo(0f, m.gentle())
        } else if (shown) {
            offset.animateTo(heightPx.coerceAtLeast(1).toFloat(), m.snappy())
            shown = false
        }
    }
    if (!shown && !visible) return
    fun settle(velocity: Float) {
        scope.launch {
            val dismiss = velocity > 1200f || offset.value > heightPx * 0.3f
            if (dismiss) {
                offset.animateTo(heightPx.toFloat(), if (m.reduced) m.snappy() else spring(dampingRatio = 1f, stiffness = 500f), initialVelocity = velocity)
                onDismiss()
            } else offset.animateTo(0f, if (m.reduced) m.snappy() else spring(dampingRatio = 0.75f, stiffness = 500f), initialVelocity = velocity)
        }
    }
    val nested = remember(heightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0 && offset.value > 0f) {
                    val n = (offset.value + available.y).coerceAtLeast(0f)
                    val used = n - offset.value
                    scope.launch { offset.snapTo(n) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0 && source == NestedScrollSource.UserInput) {
                    scope.launch { offset.snapTo((offset.value + available.y).coerceAtMost(heightPx.toFloat())) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset.value > 0f) { settle(available.y); return available }
                return Velocity.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = if (heightPx == 0) 0f else (1f - offset.value / heightPx).coerceIn(0f, 1f) }
                .background(c.scrim)
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
        Column(
            modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { heightPx = it.height }
                .offset { IntOffset(0, offset.value.roundToInt()) }
                .nestedScroll(nested)
                .draggable(
                    rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceIn(0f, heightPx.toFloat())) } },
                    Orientation.Vertical,
                    onDragStopped = { v -> settle(v) },
                )
                .clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet))
                .background(c.s1)
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding()
                .padding(start = Space.gutter, end = Space.gutter, top = 10.dp, bottom = 24.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp).size(36.dp, 4.dp).clip(CircleShape).background(c.s3))
            content()
        }
    }
}

// ------------------------------------------------------------------ empty state

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val c = Nova.colors
    Column(modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = Space.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(c.s1).border(1.dp, c.hairline, RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accent.takeIf { c.isDark } ?: c.text, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(Space.lg))
        Text(title, style = Nova.type.title.copy(fontSize = Nova.type.sheetTitle.fontSize), color = c.text)
        Spacer(Modifier.height(6.dp))
        Text(body, style = Nova.type.caption, color = c.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(Space.lg))
            VoltButton(text = action, onClick = onAction)
        }
    }
}

// ------------------------------------------------------------------ rows

@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 64.dp)
                .then(if (onClick != null) Modifier.pressable(scale = 0.99f, label = title) { onClick() } else Modifier)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Nova.type.title.copy(fontSize = Nova.type.body.fontSize, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = Nova.colors.text)
                if (subtitle != null) Text(subtitle, style = Nova.type.caption, color = Nova.colors.muted)
            }
            trailing()
        }
        Hairline()
    }
}

@Composable
fun ValueChevron(value: String, mono: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (mono) app.nova.downloader.ui.L10n.ltr(value) else value, style = if (mono) Nova.type.num.copy(fontSize = Nova.type.body.fontSize) else Nova.type.body, color = Nova.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Nova.colors.muted, modifier = Modifier.size(20.dp))
    }
}

// ------------------------------------------------------------------ custom icons

/** A safe: rounded body, dial and feet — the vault mark. */
val VaultIcon: ImageVector by lazy {
    ImageVector.Builder("vault", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = androidx.compose.ui.graphics.SolidColor(Color.Black), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
            moveTo(7f, 4f); lineTo(17f, 4f); arcTo(3f, 3f, 0f, false, true, 20f, 7f); lineTo(20f, 16f); arcTo(3f, 3f, 0f, false, true, 17f, 19f)
            lineTo(7f, 19f); arcTo(3f, 3f, 0f, false, true, 4f, 16f); lineTo(4f, 7f); arcTo(3f, 3f, 0f, false, true, 7f, 4f); close()
            moveTo(12f, 8.5f); arcTo(3f, 3f, 0f, true, true, 11.99f, 8.5f); close()
            moveTo(7f, 19f); lineTo(7f, 21f); moveTo(17f, 19f); lineTo(17f, 21f)
        }
        path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
            moveTo(12f, 10.5f); arcTo(1f, 1f, 0f, true, true, 11.99f, 10.5f); close()
        }
    }.build()
}
