package app.nova.downloader.ui.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.nova.downloader.R
import app.nova.downloader.data.AppLanguage
import app.nova.downloader.data.Corners
import app.nova.downloader.data.NumeralStyle
import app.nova.downloader.data.ThemeMode
import app.nova.downloader.data.ThemePalette

/** Semantic color tokens. Components read these, never raw hex. */
@Immutable
data class NovaColors(
    val bg: Color, val s1: Color, val s2: Color, val s3: Color, val hairline: Color,
    val text: Color, val muted: Color, val muted2: Color,
    val accent: Color, val onAccent: Color,
    val error: Color, val warning: Color, val success: Color,
    val scrim: Color, val isDark: Boolean,
)

val DarkTokens = NovaColors(
    bg = Color(0xFF0C0C0D), s1 = Color(0xFF151517), s2 = Color(0xFF1E1E21), s3 = Color(0xFF28282C), hairline = Color(0xFF2C2C31),
    text = Color(0xFFF3F1EC), muted = Color(0xFF9B988F), muted2 = Color(0xFF6E6B64),
    accent = Color(0xFFD7FF3A), onAccent = Color(0xFF0C0C0D),
    error = Color(0xFFFF5D5D), warning = Color(0xFFFFB020), success = Color(0xFF7BE38A),
    scrim = Color(0x99000000), isDark = true,
)

val LightTokens = NovaColors(
    bg = Color(0xFFF1EFE9), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE8E5DD), s3 = Color(0xFFDCD8CE), hairline = Color(0xFFD9D5CB),
    text = Color(0xFF121212), muted = Color(0xFF5E5B54), muted2 = Color(0xFF6C685F),
    accent = Color(0xFF121212), onAccent = Color(0xFFF1EFE9),
    error = Color(0xFFC62828), warning = Color(0xFF9A5B00), success = Color(0xFF1F7A33),
    scrim = Color(0x66000000), isDark = false,
)

val MidnightTokens = NovaColors(
    bg = Color(0xFF070B16), s1 = Color(0xFF0F1526), s2 = Color(0xFF182136), s3 = Color(0xFF223050), hairline = Color(0xFF1E2941),
    text = Color(0xFFE9EEF9), muted = Color(0xFF8E9AB5), muted2 = Color(0xFF5C6782),
    accent = Color(0xFF6FA8FF), onAccent = Color(0xFF06101F),
    error = Color(0xFFFF6B81), warning = Color(0xFFFFC24D), success = Color(0xFF5FE3A1),
    scrim = Color(0x99000000), isDark = true,
)

val EmberTokens = NovaColors(
    bg = Color(0xFF0E0A07), s1 = Color(0xFF19130D), s2 = Color(0xFF231B12), s3 = Color(0xFF2E2317), hairline = Color(0xFF2C2217),
    text = Color(0xFFF5EBDD), muted = Color(0xFFA3937D), muted2 = Color(0xFF736552),
    accent = Color(0xFFFFB020), onAccent = Color(0xFF1A1000),
    error = Color(0xFFFF6A4D), warning = Color(0xFFFFD166), success = Color(0xFF8FD98A),
    scrim = Color(0x99000000), isDark = true,
)

val CherryTokens = NovaColors(
    bg = Color(0xFF12090D), s1 = Color(0xFF1C0F15), s2 = Color(0xFF28151D), s3 = Color(0xFF361C27), hairline = Color(0xFF331923),
    text = Color(0xFFF8E9EF), muted = Color(0xFFB48C9A), muted2 = Color(0xFF7C5B68),
    accent = Color(0xFFFF5C7A), onAccent = Color(0xFF1A0509),
    error = Color(0xFFFF7070), warning = Color(0xFFFFC857), success = Color(0xFF74E0A8),
    scrim = Color(0x99000000), isDark = true,
)

val SageTokens = NovaColors(
    bg = Color(0xFFEFF2E6), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE3E8D6), s3 = Color(0xFFD5DCC4), hairline = Color(0xFFD0D6BF),
    text = Color(0xFF14200F), muted = Color(0xFF56634D), muted2 = Color(0xFF6B7860),
    accent = Color(0xFF2C5E1F), onAccent = Color(0xFFF3F8EC),
    error = Color(0xFFBF2E2E), warning = Color(0xFF8A5A00), success = Color(0xFF246B33),
    scrim = Color(0x66000000), isDark = false,
)

val CobaltTokens = NovaColors(
    bg = Color(0xFFEEF2F7), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE2E9F2), s3 = Color(0xFFD3DDEA), hairline = Color(0xFFCBD6E4),
    text = Color(0xFF0D1826), muted = Color(0xFF55657A), muted2 = Color(0xFF6A7A8E),
    accent = Color(0xFF1257D6), onAccent = Color(0xFFF4F8FF),
    error = Color(0xFFC62828), warning = Color(0xFF8A5A00), success = Color(0xFF1C6B49),
    scrim = Color(0x66000000), isDark = false,
)

fun paletteTokens(p: ThemePalette): NovaColors = when (p) {
    ThemePalette.VOLT -> DarkTokens
    ThemePalette.MIDNIGHT -> MidnightTokens
    ThemePalette.EMBER -> EmberTokens
    ThemePalette.CHERRY -> CherryTokens
    ThemePalette.SAGE -> SageTokens
    ThemePalette.COBALT -> CobaltTokens
}

val Estedad = FontFamily(
    Font(R.font.estedad_regular, FontWeight.Normal),
    Font(R.font.estedad_medium, FontWeight.Medium),
    Font(R.font.estedad_semibold, FontWeight.SemiBold),
    Font(R.font.estedad_bold, FontWeight.Bold),
    Font(R.font.estedad_extrabold, FontWeight.ExtraBold),
    Font(R.font.estedad_black, FontWeight.Black),
)

/** Numbers, URLs and file names. */
val Grotesk = FontFamily(
    Font(R.font.spacegrotesk_regular, FontWeight.Normal),
    Font(R.font.spacegrotesk_bold, FontWeight.Bold),
)

private val tight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Type scale (sp): 64 hero number, 36 headline, 30 page title, 22 sheet title, 15 body, 12.5 caption, 11.5 label. */
@Immutable
data class NovaType(
    val headline: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.Black, fontSize = 36.sp, lineHeight = 44.sp, lineHeightStyle = tight),
    val pageTitle: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.Black, fontSize = 30.sp, lineHeight = 38.sp, lineHeightStyle = tight),
    val sheetTitle: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.Black, fontSize = 22.sp, lineHeight = 30.sp, lineHeightStyle = tight),
    val title: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 22.sp),
    val body: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp),
    val bodyStrong: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, lineHeight = 22.sp),
    val caption: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 19.sp),
    val label: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, lineHeight = 16.sp, letterSpacing = 0.06.em),
    val button: TextStyle = TextStyle(fontFamily = Estedad, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, lineHeight = 18.sp),
    val numHero: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 64.sp, lineHeight = 64.sp, letterSpacing = (-0.04).em, lineHeightStyle = tight),
    val numLarge: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.02).em),
    val numTitle: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = (-0.01).em),
    val num: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    val numCaption: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 18.sp),
)

/** 4-dp spacing rhythm. */
object Space {
    val xs: Dp = 4.dp; val sm: Dp = 8.dp; val md: Dp = 12.dp; val lg: Dp = 16.dp
    val gutter: Dp = 20.dp; val xl: Dp = 24.dp; val xxl: Dp = 32.dp
    /** Room below the status bar for the liquid island on root screens. */
    val island: Dp = 62.dp
}

/** Corner scale chosen in Appearance (soft / default / sharp). */
val LocalCornerScale = staticCompositionLocalOf { 1f }

/** False when the owner asked for Latin digits in a Persian UI. */
val LocalLatinDigits = staticCompositionLocalOf { false }

/** Film grain overlay; the owner can turn it off in Personalization. */
val LocalGrain = staticCompositionLocalOf { true }

/** Haptic feedback on presses; off when the owner asked for a quiet UI. */
val LocalHaptics = staticCompositionLocalOf { true }

object Radius {
    val button: Dp @Composable @ReadOnlyComposable get() = 12.dp * LocalCornerScale.current
    val icon: Dp @Composable @ReadOnlyComposable get() = 15.dp * LocalCornerScale.current
    val tile: Dp @Composable @ReadOnlyComposable get() = 18.dp * LocalCornerScale.current
    val field: Dp @Composable @ReadOnlyComposable get() = 18.dp * LocalCornerScale.current
    val card: Dp @Composable @ReadOnlyComposable get() = 22.dp * LocalCornerScale.current
    val thumb: Dp @Composable @ReadOnlyComposable get() = 14.dp * LocalCornerScale.current
    val sheet: Dp @Composable @ReadOnlyComposable get() = 30.dp * LocalCornerScale.current
}

/** Spring-only motion tokens. With reduced motion every spec snaps. */
@Immutable
class NovaMotion(val reduced: Boolean) {
    fun <T> snappy(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = 0.82f, stiffness = 700f)
    fun <T> gentle(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow)
    fun <T> bouncy(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = 0.55f, stiffness = 380f)
    fun <T> drip(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = 0.42f, stiffness = 210f)
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow * 2)
    val staggerMs: Long get() = if (reduced) 0 else 28
}

val LocalColors = staticCompositionLocalOf { DarkTokens }
val LocalType = staticCompositionLocalOf { NovaType() }
val LocalMotion = staticCompositionLocalOf { NovaMotion(false) }

/** Pure-black surfaces for OLED panels (dark palettes only). */
fun amoledTokens(c: NovaColors): NovaColors =
    if (!c.isDark) c else c.copy(bg = Color.Black, s1 = Color(0xFF060607), s2 = Color(0xFF0E0E10), s3 = Color(0xFF17171A), hairline = Color(0xFF202024))

/** Type scale at a chosen font size (0.9 = 90%, 1 = default, 1.2 = 120%). */
fun novaType(scale: Float): NovaType {
    val d = NovaType()
    if (scale == 1f) return d
    fun TextStyle.at(f: Float) = copy(fontSize = fontSize * f, lineHeight = lineHeight * f)
    return NovaType(
        headline = d.headline.at(scale), pageTitle = d.pageTitle.at(scale), sheetTitle = d.sheetTitle.at(scale),
        title = d.title.at(scale), body = d.body.at(scale), bodyStrong = d.bodyStrong.at(scale),
        caption = d.caption.at(scale), label = d.label.at(scale), button = d.button.at(scale),
        numHero = d.numHero.at(scale), numLarge = d.numLarge.at(scale), numTitle = d.numTitle.at(scale),
        num = d.num.at(scale), numCaption = d.numCaption.at(scale),
    )
}

object Nova {
    val colors: NovaColors @Composable @ReadOnlyComposable get() = LocalColors.current
    val type: NovaType @Composable @ReadOnlyComposable get() = LocalType.current
    val motion: NovaMotion @Composable @ReadOnlyComposable get() = LocalMotion.current
}

/** System "Remove animations" (animator duration scale 0). */
@Composable
fun systemReducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}

@Composable
fun NovaTheme(
    mode: ThemeMode = ThemeMode.DARK,
    palette: ThemePalette = ThemePalette.VOLT,
    reducedMotion: Boolean = systemReducedMotion(),
    grain: Boolean = true,
    haptics: Boolean = true,
    fontScale: Float = 1f,
    cornerScale: Float = 1f,
    amoled: Boolean = false,
    numerals: NumeralStyle = NumeralStyle.PERSIAN,
    language: AppLanguage = AppLanguage.SYSTEM,
    dynamicColor: Boolean = false,
    /** Custom accent as 0xAARRGGBB, or null to keep the palette's own. */
    accentArgb: Long? = null,
    content: @Composable () -> Unit,
) {
    // A light-only palette renders light and a dark-only one renders dark, whatever the mode says.
    val dark = if (palette == ThemePalette.VOLT) {
        when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    } else palette.dark
    var c = if (palette == ThemePalette.VOLT && !dark) LightTokens else paletteTokens(palette)
    if (amoled) c = amoledTokens(c)
    val ctx = LocalContext.current
    // Material You (Android 12+): optional, replaces the palette colors but keeps the semantic roles.
    val dyn = if (dynamicColor && Build.VERSION.SDK_INT >= 31) {
        val m = runCatching { if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx) }.getOrNull()
        m?.let {
            NovaColors(
                bg = it.background, s1 = it.surface, s2 = it.surfaceVariant, s3 = it.surfaceVariant, hairline = it.outline,
                text = it.onBackground, muted = it.onSurfaceVariant, muted2 = it.onSurfaceVariant,
                accent = it.primary, onAccent = it.onPrimary, error = it.error, warning = c.warning, success = c.success,
                scrim = c.scrim, isDark = dark,
            )
        }
    } else null
    if (dyn != null) c = dyn
    // A custom accent keeps the palette but repaints the one highlight colour.
    accentArgb?.let { argb ->
        val a = Color(argb.toULong() shl 32)
        val luminance = 0.299f * a.red + 0.587f * a.green + 0.114f * a.blue
        c = c.copy(accent = a, onAccent = if (luminance > 0.6f) Color(0xFF0C0C0D) else Color.White)
    }
    val scheme = if (dark) darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.s1, onSurface = c.text, surfaceVariant = c.s2, onSurfaceVariant = c.muted, outline = c.hairline, error = c.error,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.s1, onSurface = c.text, surfaceVariant = c.s2, onSurfaceVariant = c.muted, outline = c.hairline, error = c.error,
    )
    val motion = remember(reducedMotion) { NovaMotion(reducedMotion) }
    val type = remember(fontScale) { novaType(fontScale) }
    val faUi = language == AppLanguage.FA || (language == AppLanguage.SYSTEM && ctx.resources.configuration.locales[0].language == "fa")
    CompositionLocalProvider(
        LocalColors provides c, LocalType provides type, LocalMotion provides motion,
        LocalCornerScale provides cornerScale, LocalLatinDigits provides (numerals == NumeralStyle.LATIN && faUi),
        LocalGrain provides grain, LocalHaptics provides haptics,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
