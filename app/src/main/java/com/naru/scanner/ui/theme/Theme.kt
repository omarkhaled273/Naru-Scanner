package com.naru.scanner.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naru.scanner.R
import com.naru.scanner.i18n.ArStr
import com.naru.scanner.i18n.EnStr
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.settings.DarkMode
import com.naru.scanner.settings.Palette
import com.naru.scanner.settings.Prefs

/** لون كل ثيم + لون تاني للتدرّج. */
data class PaletteSpec(val seed: Color, val accent: Color)

fun Palette.spec(): PaletteSpec = when (this) {
    Palette.NARU -> PaletteSpec(Color(0xFFFF7A1A), Color(0xFFFFB347))
    Palette.OCEAN -> PaletteSpec(Color(0xFF2F7BFF), Color(0xFF34D1FF))
    Palette.SAKURA -> PaletteSpec(Color(0xFFFF5C8A), Color(0xFFFFA3C2))
    Palette.JADE -> PaletteSpec(Color(0xFF12B886), Color(0xFF7CE0B5))
    Palette.VIOLET -> PaletteSpec(Color(0xFF8B5CF6), Color(0xFFC4A7FF))
    Palette.GOLD -> PaletteSpec(Color(0xFFF2A900), Color(0xFFFFD66B))
    Palette.MIDNIGHT -> PaletteSpec(Color(0xFF22C3EE), Color(0xFF6E7BFF))
}

/** ألوان إضافية مش موجودة في Material. */
data class NaruExtras(val accent: Color, val heroStart: Color, val heroEnd: Color, val success: Color, val isDark: Boolean) {
    val heroBrush: Brush get() = Brush.linearGradient(listOf(heroStart, heroEnd))
}

val LocalExtras = staticCompositionLocalOf {
    NaruExtras(Color(0xFFFFB347), Color(0xFFFF7A1A), Color(0xFFE85D04), Color(0xFF22C55E), true)
}

private fun onColor(c: Color) = if (c.luminance() > 0.45f) Color(0xFF1A1206) else Color.White

fun schemeFor(p: Palette, dark: Boolean): ColorScheme {
    val seed = p.spec().seed
    return if (dark) {
        val bg = lerp(Color(0xFF0D0D10), seed, 0.035f)
        darkColorScheme(
            primary = seed,
            onPrimary = onColor(seed),
            primaryContainer = lerp(bg, seed, 0.30f),
            onPrimaryContainer = lerp(Color.White, seed, 0.25f),
            secondary = lerp(seed, Color.White, 0.30f),
            onSecondary = Color(0xFF151515),
            secondaryContainer = lerp(bg, seed, 0.16f),
            onSecondaryContainer = lerp(Color.White, seed, 0.18f),
            tertiary = p.spec().accent,
            onTertiary = onColor(p.spec().accent),
            background = bg,
            onBackground = Color(0xFFF3F1EE),
            surface = bg,
            onSurface = Color(0xFFF3F1EE),
            surfaceVariant = lerp(Color(0xFF25252B), seed, 0.06f),
            onSurfaceVariant = Color(0xFFB9B5B0),
            surfaceContainerLowest = lerp(Color(0xFF09090B), seed, 0.02f),
            surfaceContainerLow = lerp(Color(0xFF131317), seed, 0.04f),
            surfaceContainer = lerp(Color(0xFF18181D), seed, 0.05f),
            surfaceContainerHigh = lerp(Color(0xFF202026), seed, 0.06f),
            surfaceContainerHighest = lerp(Color(0xFF2A2A31), seed, 0.07f),
            outline = Color(0xFF55555E),
            outlineVariant = Color(0xFF2E2E35),
            error = Color(0xFFFF6B6B),
            onError = Color(0xFF2B0000),
            inverseSurface = Color(0xFFEDEBE8),
            inverseOnSurface = Color(0xFF1A1A1E),
        )
    } else {
        val primary = lerp(seed, Color.Black, 0.10f)
        val bg = lerp(Color(0xFFF8F7F5), seed, 0.03f)
        lightColorScheme(
            primary = primary,
            onPrimary = onColor(primary),
            primaryContainer = lerp(Color.White, seed, 0.20f),
            onPrimaryContainer = lerp(seed, Color.Black, 0.60f),
            secondary = lerp(seed, Color.Black, 0.30f),
            onSecondary = Color.White,
            secondaryContainer = lerp(Color.White, seed, 0.12f),
            onSecondaryContainer = lerp(seed, Color.Black, 0.55f),
            tertiary = lerp(p.spec().accent, Color.Black, 0.15f),
            onTertiary = Color.White,
            background = bg,
            onBackground = Color(0xFF1A1A1E),
            surface = bg,
            onSurface = Color(0xFF1A1A1E),
            surfaceVariant = lerp(Color(0xFFECEAE6), seed, 0.05f),
            onSurfaceVariant = Color(0xFF5E5B57),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = lerp(Color(0xFFFCFBFA), seed, 0.02f),
            surfaceContainer = lerp(Color(0xFFFFFFFF), seed, 0.035f),
            surfaceContainerHigh = lerp(Color(0xFFF1EFEC), seed, 0.05f),
            surfaceContainerHighest = lerp(Color(0xFFE9E6E2), seed, 0.06f),
            outline = Color(0xFFB4B0AA),
            outlineVariant = Color(0xFFE2DFDA),
            error = Color(0xFFD32F2F),
            onError = Color.White,
            inverseSurface = Color(0xFF2B2B30),
            inverseOnSurface = Color(0xFFF2F0ED),
        )
    }
}

val Plex = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_medium, FontWeight.Medium),
    Font(R.font.plex_semibold, FontWeight.SemiBold),
    Font(R.font.plex_bold, FontWeight.Bold),
    Font(R.font.plex_bold, FontWeight.ExtraBold),
    Font(R.font.plex_bold, FontWeight.Black),
)

private fun ts(size: Int, weight: FontWeight, line: Int) =
    TextStyle(fontFamily = Plex, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val NaruType = Typography(
    displayLarge = ts(52, FontWeight.Bold, 60),
    displayMedium = ts(42, FontWeight.Bold, 50),
    displaySmall = ts(34, FontWeight.Bold, 42),
    headlineLarge = ts(30, FontWeight.Bold, 38),
    headlineMedium = ts(26, FontWeight.Bold, 34),
    headlineSmall = ts(22, FontWeight.Bold, 30),
    titleLarge = ts(20, FontWeight.Bold, 28),
    titleMedium = ts(16, FontWeight.SemiBold, 24),
    titleSmall = ts(14, FontWeight.SemiBold, 20),
    bodyLarge = ts(16, FontWeight.Normal, 24),
    bodyMedium = ts(14, FontWeight.Normal, 21),
    bodySmall = ts(12, FontWeight.Normal, 18),
    labelLarge = ts(14, FontWeight.SemiBold, 20),
    labelMedium = ts(12, FontWeight.Medium, 16),
    labelSmall = ts(11, FontWeight.Medium, 14),
)

private val NaruShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
private fun animate(c: Color): Color {
    val v by animateColorAsState(c, tween(450), label = "theme")
    return v
}

/** تغيير الثيم بيتحرك بنعومة بدل ما يقلب مرة واحدة. */
@Composable
private fun animated(s: ColorScheme): ColorScheme = s.copy(
    primary = animate(s.primary),
    onPrimary = animate(s.onPrimary),
    primaryContainer = animate(s.primaryContainer),
    onPrimaryContainer = animate(s.onPrimaryContainer),
    secondary = animate(s.secondary),
    secondaryContainer = animate(s.secondaryContainer),
    onSecondaryContainer = animate(s.onSecondaryContainer),
    tertiary = animate(s.tertiary),
    background = animate(s.background),
    onBackground = animate(s.onBackground),
    surface = animate(s.surface),
    onSurface = animate(s.onSurface),
    surfaceVariant = animate(s.surfaceVariant),
    onSurfaceVariant = animate(s.onSurfaceVariant),
    surfaceContainerLowest = animate(s.surfaceContainerLowest),
    surfaceContainerLow = animate(s.surfaceContainerLow),
    surfaceContainer = animate(s.surfaceContainer),
    surfaceContainerHigh = animate(s.surfaceContainerHigh),
    surfaceContainerHighest = animate(s.surfaceContainerHighest),
    outline = animate(s.outline),
    outlineVariant = animate(s.outlineVariant),
)

@Composable
fun isDarkNow(): Boolean = when (Prefs.darkMode) {
    DarkMode.SYSTEM -> isSystemInDarkTheme()
    DarkMode.LIGHT -> false
    DarkMode.DARK -> true
}

@Composable
fun NaruTheme(content: @Composable () -> Unit) {
    val dark = isDarkNow()
    val palette = Prefs.palette
    val spec = palette.spec()
    val scheme = animated(schemeFor(palette, dark))
    val extras = NaruExtras(
        accent = animate(spec.accent),
        heroStart = animate(if (dark) spec.seed else lerp(spec.seed, Color.Black, 0.05f)),
        heroEnd = animate(if (dark) lerp(spec.seed, Color(0xFF2A0F00), 0.45f) else lerp(spec.accent, spec.seed, 0.35f)),
        success = Color(0xFF22C55E),
        isDark = dark,
    )
    val ar = Prefs.isArabic
    MaterialTheme(colorScheme = scheme, typography = NaruType, shapes = NaruShapes) {
        CompositionLocalProvider(
            LocalStr provides if (ar) ArStr else EnStr,
            LocalExtras provides extras,
            LocalLayoutDirection provides if (ar) LayoutDirection.Rtl else LayoutDirection.Ltr,
            LocalContentColor provides scheme.onBackground,
        ) {
            content()
        }
    }
}
