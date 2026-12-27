package com.buildledger.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * BuildLedger design tokens, transcribed from the frozen Stitch export's tailwind config
 * (identical in every design/.../code.html). Dark is the default theme.
 */
@Immutable
data class BlColors(
    val isDark: Boolean,
    val background: Color,
    val backgroundSecondary: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val surfaceElevated: Color,
    val onSurface: Color,
    val onSurfaceSecondary: Color,
    val onSurfaceMuted: Color,
    val border: Color,
    val primary: Color,
    val onPrimary: Color,
    val success: Color = Color(0xFF22C55E),
    val onSuccess: Color = Color(0xFF052E16),
    val warning: Color = Color(0xFFF59E0B),
    val onWarning: Color = Color(0xFF451A03),
    val error: Color = Color(0xFFE32636),
    val onError: Color = Color.White,
    /** Selected chip/tab fill: inverted surface (white on dark, near-black on light), as in the designs. */
    val selected: Color,
    val onSelected: Color,
    val scrim: Color,
)

val DarkBlColors = BlColors(
    isDark = true,
    background = Color(0xFF0B0B0B),
    backgroundSecondary = Color(0xFF141414),
    surface = Color(0xFF1C1C1C),
    surfaceSecondary = Color(0xFF141414),
    surfaceElevated = Color(0xFF252525),
    onSurface = Color(0xFFF5F5F5),
    onSurfaceSecondary = Color(0xFFA3A3A3),
    onSurfaceMuted = Color(0xFF737373),
    border = Color(0xFF303030),
    primary = Color(0xFFE32636),
    onPrimary = Color.White,
    selected = Color(0xFFF5F5F5),
    onSelected = Color(0xFF0B0B0B),
    scrim = Color(0xCC000000),
)

val LightBlColors = BlColors(
    isDark = false,
    background = Color(0xFFF5F5F3),
    backgroundSecondary = Color(0xFFEAEAEA),
    surface = Color(0xFFFFFFFF),
    surfaceSecondary = Color(0xFFEAEAEA),
    surfaceElevated = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    onSurfaceSecondary = Color(0xFF626262),
    onSurfaceMuted = Color(0xFF626262),
    border = Color(0xFFDDDDDD),
    primary = Color(0xFFD71929),
    onPrimary = Color.White,
    selected = Color(0xFF111111),
    onSelected = Color(0xFFFFFFFF),
    scrim = Color(0x99000000),
)

/**
 * Icon and label of the tab that is open, the same on every tab. In the dark theme the red is a touch lighter than [BlColors.primary], which is too dark there for a label
 * this small (4.3:1 instead of the 4.5:1 that text needs).
 */
val BlColors.activeTab: Color get() = if (primary == DarkBlColors.primary) Color(0xFFE8303F) else primary

/** Stronger text, lines and fills for poor sight and bright sun. Text on [BlColors.background] and [BlColors.surface] reaches at least 7:1 (`ContrastTest`). */
fun BlColors.highContrast(): BlColors = if (isDark) copy(
    background = Color.Black, backgroundSecondary = Color(0xFF0B0B0B), surface = Color(0xFF0B0B0B), surfaceSecondary = Color(0xFF0B0B0B), surfaceElevated = Color(0xFF1C1C1C),
    onSurface = Color.White, onSurfaceSecondary = Color(0xFFE0E0E0), onSurfaceMuted = Color(0xFFD0D0D0), border = Color(0xFFB0B0B0), primary = Color(0xFFFF8A93), onPrimary = Color.Black,
    success = Color(0xFF5EE08F), warning = Color(0xFFFFC457), error = Color(0xFFFF8A93), onError = Color.Black,
) else copy(
    background = Color.White, backgroundSecondary = Color(0xFFF5F5F5), surfaceSecondary = Color(0xFFF5F5F5),
    onSurface = Color.Black, onSurfaceSecondary = Color(0xFF2E2E2E), onSurfaceMuted = Color(0xFF3A3A3A), border = Color(0xFF4A4A4A), primary = Color(0xFF9C0F1C), onPrimary = Color.White,
    success = Color(0xFF0B5A2A), warning = Color(0xFF6B3F00), error = Color(0xFF9C0F1C), onError = Color.White, onSuccess = Color.White, onWarning = Color.White,
)

object BlFonts {
    val dotMatrix = FontFamily(Font(R.font.dotgothic16_regular, FontWeight.Normal))
    val sans = FontFamily(
        Font(R.font.instrument_sans_regular, FontWeight.Normal),
        Font(R.font.instrument_sans_medium, FontWeight.Medium),
        Font(R.font.instrument_sans_semibold, FontWeight.SemiBold),
        Font(R.font.instrument_sans_bold, FontWeight.Bold),
    )
    /** Source Code Pro is bundled unmodified (Reserved Font Name), so weight 500 is selected via the variation axis. */
    val mono = FontFamily(
        Font(R.font.source_code_pro, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.source_code_pro, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.source_code_pro, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )
    val symbols = FontFamily(Font(R.font.material_symbols_outlined_fill0))
    val symbolsFilled = FontFamily(Font(R.font.material_symbols_outlined_fill1))
}

private val tightLine = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private fun style(family: FontFamily, size: Int, line: Int, spacing: Float, weight: FontWeight, tnum: Boolean = false) = TextStyle(
    fontFamily = family, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp, fontWeight = weight,
    lineHeightStyle = tightLine, fontFeatureSettings = if (tnum) "tnum" else null,
)

/** Type scale from the design system (display-*, headline-*, title-*, body-*, label-*, mono-*). */
@Immutable
data class BlTypography(
    val displayLg: TextStyle = style(BlFonts.dotMatrix, 36, 40, 0.5f, FontWeight.Normal, true),
    val displayLgMobile: TextStyle = style(BlFonts.dotMatrix, 28, 34, 0.25f, FontWeight.Normal, true),
    val displayMd: TextStyle = style(BlFonts.dotMatrix, 24, 28, 0.25f, FontWeight.Normal, true),
    val displayMdMobile: TextStyle = style(BlFonts.dotMatrix, 20, 24, 0f, FontWeight.Normal, true),
    val headlineLg: TextStyle = style(BlFonts.sans, 24, 30, -0.3f, FontWeight.Bold),
    val headlineMd: TextStyle = style(BlFonts.sans, 20, 26, -0.2f, FontWeight.SemiBold),
    val headlineSm: TextStyle = style(BlFonts.sans, 17, 22, -0.1f, FontWeight.SemiBold),
    val titleMd: TextStyle = style(BlFonts.sans, 15, 20, 0f, FontWeight.SemiBold),
    val titleSm: TextStyle = style(BlFonts.sans, 13, 18, 0.1f, FontWeight.SemiBold),
    val bodyLg: TextStyle = style(BlFonts.sans, 16, 24, 0f, FontWeight.Normal),
    val bodyMd: TextStyle = style(BlFonts.sans, 14, 20, 0f, FontWeight.Normal),
    val bodySm: TextStyle = style(BlFonts.sans, 12, 16, 0.1f, FontWeight.Normal),
    val labelLg: TextStyle = style(BlFonts.sans, 14, 18, 0.2f, FontWeight.SemiBold),
    val labelMd: TextStyle = style(BlFonts.sans, 12, 16, 0.3f, FontWeight.Medium),
    val labelSm: TextStyle = style(BlFonts.sans, 12, 14, 0.4f, FontWeight.Medium),
    val monoMd: TextStyle = style(BlFonts.mono, 14, 20, 0f, FontWeight.Medium, true),
    val monoSm: TextStyle = style(BlFonts.mono, 12, 16, 0f, FontWeight.Medium, true),
)

/** Spacing (4/8 dp grid) and radii from the design tokens. */
object BlSpace {
    val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val xl = 24.dp
    val section = 24.dp; val page = 16.dp; val touch = 48.dp; val iconButton = 44.dp
}

object BlRadius {
    val sm = 8.dp; val default = 12.dp; val md = 16.dp; val lg = 20.dp; val xl = 24.dp
}

/** Motion tokens: state change 100 ms ease-out; surface enter 220 ms; exit 150 ms. */
object BlMotion { const val STATE_MS = 100; const val ENTER_MS = 220; const val EXIT_MS = 150
    /** A page or a window that comes from the side or from below: quick at first, then softly into place. */
    const val PAGE_MS = 340; val PAGE = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f) }

val LocalBlColors = staticCompositionLocalOf { DarkBlColors }
val LocalBlTypography = staticCompositionLocalOf { BlTypography() }
/** When false, dot-matrix display styles fall back to the sans face (setting on screen 253). */
val LocalDotMatrix = staticCompositionLocalOf { true }
/** The owner asked for no movement: screens change at once. */
val LocalReduceMotion = staticCompositionLocalOf { false }
/**
 * True while the app lock is shown. Design-system windows (confirm dialogs, bottom sheets, dropdowns, date pickers) don't
 * show while locked, so nothing above the lock window stays usable; their open state is kept and they reappear on unlock.
 */
val LocalAppLocked = compositionLocalOf { false }

object BlTheme {
    val colors: BlColors @Composable get() = LocalBlColors.current
    val type: BlTypography @Composable get() = LocalBlTypography.current
}

/** How much larger or smaller all text is than Android's own setting says: by the user's choice in the app, and on a small phone. 0 outside of the theme. */
val LocalTextScale = staticCompositionLocalOf { 0f }

/** Together with what was set in Android text gets at most twice as large as designed: every page and window was checked up to there. */
private const val DOUBLE = 2f
internal fun Density.withText(scale: Float): Density = if (scale == 0f || scale == 1f) this else Density(density, (fontScale * scale).coerceAtMost(maxOf(DOUBLE, fontScale * minOf(scale, 1f))))

/** For the content of a window of its own, a dialog or a sheet: it begins with Android's text size again, and gets that of the page here. */
@Composable
fun SameTextSize(content: @Composable () -> Unit) = CompositionLocalProvider(LocalDensity provides LocalDensity.current.withText(LocalTextScale.current), content = content)

/**
 * The designs are drawn for phones 390 dp wide. On a smaller phone (its narrower side counts, also when it lies on its side) text gets smaller with it: all text by half of
 * what is missing in width, headings and amounts by nearly all of it, because they take the most room. At 320 dp 12 sp become 11, 28 sp become 23.
 */
internal object SmallPhone {
    private const val DESIGN = 390f; private const val LEAST = 0.82f
    fun part(widthDp: Int): Float = (widthDp / DESIGN).coerceIn(LEAST, 1f)
    fun all(part: Float): Float = 1f - (1f - part) / 2
    /** What a style of [sp] loses besides [all]: nothing up to 15 sp, from 24 sp on so much that it has the full [part]. */
    fun large(part: Float, sp: Float): Float = 1f - (1f - part / all(part)) * ((sp - 15f) / 9f).coerceIn(0f, 1f)
    fun BlTypography.on(part: Float): BlTypography { if (part == 1f) return this
        fun TextStyle.s() = large(part, fontSize.value).let { copy(fontSize = fontSize * it, lineHeight = lineHeight * it) }
        return copy(displayLg = displayLg.s(), displayLgMobile = displayLgMobile.s(), displayMd = displayMd.s(), displayMdMobile = displayMdMobile.s(), headlineLg = headlineLg.s(), headlineMd = headlineMd.s(), headlineSm = headlineSm.s(), bodyLg = bodyLg.s()) }
}

@Composable
fun BuildLedgerTheme(darkTheme: Boolean = isSystemInDarkTheme(), dotMatrix: Boolean = true, highContrast: Boolean = false, textScale: Float = 1f, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val c = (if (darkTheme) DarkBlColors else LightBlColors).let { if (highContrast) it.highContrast() else it }
    val density = LocalDensity.current
    // A theme inside this one (a page in the light design) doesn't make its text smaller or larger a second time.
    val outer = LocalTextScale.current; val part = SmallPhone.part(LocalConfiguration.current.smallestScreenWidthDp); val scale = if (outer > 0f) outer else textScale * SmallPhone.all(part)
    val base = with(SmallPhone) { BlTypography().on(part) }
    val type = if (dotMatrix) base else base.copy(
        displayLg = base.displayLg.copy(fontFamily = BlFonts.sans, fontWeight = FontWeight.SemiBold),
        displayLgMobile = base.displayLgMobile.copy(fontFamily = BlFonts.sans, fontWeight = FontWeight.SemiBold),
        displayMd = base.displayMd.copy(fontFamily = BlFonts.sans, fontWeight = FontWeight.SemiBold),
        displayMdMobile = base.displayMdMobile.copy(fontFamily = BlFonts.sans, fontWeight = FontWeight.SemiBold),
    )
    // Material 3 is the foundation for widgets (text fields, pickers, ripple); its scheme is mapped to our tokens
    // and dynamic colour is never used.
    val scheme = if (darkTheme) darkColorScheme(
        primary = c.primary, onPrimary = c.onPrimary, background = c.background, onBackground = c.onSurface,
        surface = c.surface, onSurface = c.onSurface, surfaceVariant = c.surfaceElevated, onSurfaceVariant = c.onSurfaceSecondary,
        outline = c.border, outlineVariant = c.border, error = c.error, onError = c.onError,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceElevated, surfaceContainerHighest = c.surfaceElevated,
        surfaceContainerLow = c.backgroundSecondary, inverseSurface = c.selected, inverseOnSurface = c.onSelected, scrim = c.scrim,
    ) else lightColorScheme(
        primary = c.primary, onPrimary = c.onPrimary, background = c.background, onBackground = c.onSurface,
        surface = c.surface, onSurface = c.onSurface, surfaceVariant = c.surfaceSecondary, onSurfaceVariant = c.onSurfaceSecondary,
        outline = c.border, outlineVariant = c.border, error = c.error, onError = c.onError,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surfaceSecondary,
        surfaceContainerLow = c.backgroundSecondary, inverseSurface = c.selected, inverseOnSurface = c.onSelected, scrim = c.scrim,
    )
    CompositionLocalProvider(LocalBlColors provides c, LocalBlTypography provides type, LocalDotMatrix provides dotMatrix, LocalReduceMotion provides reduceMotion, LocalTextScale provides scale,
        LocalDensity provides if (outer > 0f) density else density.withText(scale)) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MaterialTheme.typography.copy(
                bodyLarge = type.bodyLg, bodyMedium = type.bodyMd, bodySmall = type.bodySm,
                titleMedium = type.titleMd, titleSmall = type.titleSm, labelLarge = type.labelLg, labelMedium = type.labelMd,
                labelSmall = type.labelSm, headlineSmall = type.headlineSm, headlineMedium = type.headlineMd, headlineLarge = type.headlineLg,
            ),
            content = content,
        )
    }
}
