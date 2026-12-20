package com.naru.scanner.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

val NaruOrange = Color(0xFFFF7A1A)
val NaruOrangeDeep = Color(0xFFE85D04)
val NaruCream = Color(0xFFF6E7D3)
val NaruInk = Color(0xFF0F0F11)

private val NaruColors = darkColorScheme(
    primary = NaruOrange,
    onPrimary = Color(0xFF1B0D03),
    primaryContainer = Color(0xFF4A2205),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFFFB27A),
    onSecondary = Color(0xFF2B1505),
    secondaryContainer = Color(0xFF3A2A1E),
    onSecondaryContainer = Color(0xFFFFDCC2),
    tertiary = NaruCream,
    onTertiary = Color(0xFF2A2016),
    background = NaruInk,
    onBackground = Color(0xFFF2EDE8),
    surface = Color(0xFF151518),
    onSurface = Color(0xFFF2EDE8),
    surfaceVariant = Color(0xFF26262B),
    onSurfaceVariant = Color(0xFFC8C2BC),
    surfaceContainerLowest = Color(0xFF0B0B0D),
    surfaceContainerLow = Color(0xFF141417),
    surfaceContainer = Color(0xFF1A1A1E),
    surfaceContainerHigh = Color(0xFF222227),
    surfaceContainerHighest = Color(0xFF2B2B31),
    outline = Color(0xFF55555C),
    outlineVariant = Color(0xFF34343A),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000),
)

private val NaruShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NaruTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NaruColors, shapes = NaruShapes) {
        // الواجهة عربي بالكامل، فبنثبت الاتجاه من اليمين للشمال حتى لو لغة الموبايل إنجليزي
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            content()
        }
    }
}
