package com.medchime.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.medchime.app.R
import com.medchime.app.data.Theme

data class MedColors(
    val sky: Color, val navy: Color, val ink: Color, val soft: Color, val card: Color, val line: Color, val danger: Color,
    val red: Color = Color(0xFFD42C4E), val warn: Color = Color(0xFFFFE08A), val warnInk: Color = Color(0xFF3D2C00),
    val dim: Color = Color(0xFFC3CDF0), val navyButton: Color = Color(0xFF36407A),
)

private val Light = MedColors(
    sky = Color(0xFFD5E8FB), navy = Color(0xFF1D2550), ink = Color(0xFF1D2550), soft = Color(0xFF465080),
    card = Color.White, line = Color(0xFFB3CBE4), danger = Color(0xFFB01E3D),
)
private val Dark = MedColors(
    sky = Color(0xFF2B3768), navy = Color(0xFF0D1230), ink = Color(0xFFF1F5FF), soft = Color(0xFFC3CDF0),
    card = Color(0xFF46548F), line = Color(0xFF5B69A5), danger = Color(0xFFFFC2CB),
)

val LocalColors = staticCompositionLocalOf { Light }
val LocalIs24Hour = staticCompositionLocalOf { false }
val colors: MedColors @Composable get() = LocalColors.current

@OptIn(ExperimentalTextApi::class)
private val Figtree = FontFamily(
    listOf(400, 500, 600, 700, 800).map {
        Font(R.font.figtree, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

private fun style(size: Int, weight: Int, line: Int) =
    TextStyle(fontFamily = Figtree, fontSize = size.sp, fontWeight = FontWeight(weight), lineHeight = line.sp)

private val Type = Typography(
    displayLarge = style(66, 800, 68),
    headlineMedium = style(26, 700, 32),
    headlineSmall = style(21, 800, 26),
    titleLarge = style(20, 700, 25),
    titleMedium = style(18, 700, 23),
    titleSmall = style(16, 600, 21),
    bodyLarge = style(17, 500, 24),
    bodyMedium = style(15, 500, 20),
    bodySmall = style(14, 500, 19),
    labelLarge = style(18, 700, 23),
    labelMedium = style(16, 600, 20),
    labelSmall = style(13, 600, 16),
)

@Composable
fun isDark(theme: Theme): Boolean = when (theme) {
    Theme.SYSTEM -> isSystemInDarkTheme()
    Theme.LIGHT -> false
    Theme.DARK -> true
}

@Composable
fun MedChimeTheme(theme: Theme, content: @Composable () -> Unit) {
    val dark = isDark(theme)
    val c = if (dark) Dark else Light
    // Also colours the parts Material draws itself, such as pickers and dialogs.
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = if (dark) Color(0xFFD5E8FB) else c.navy, onPrimary = if (dark) c.navy else Color.White,
        primaryContainer = c.sky, onPrimaryContainer = c.ink, secondaryContainer = c.sky, onSecondaryContainer = c.ink,
        tertiaryContainer = c.sky, onTertiaryContainer = c.ink,
        background = c.sky, onBackground = c.ink, surface = c.card, onSurface = c.ink, surfaceVariant = c.sky, onSurfaceVariant = c.soft,
        surfaceContainer = c.card, surfaceContainerLow = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.sky,
        outline = c.soft, outlineVariant = c.line, error = c.danger, scrim = Color(0xFF0D1230),
    )
    val is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    CompositionLocalProvider(LocalColors provides c, LocalIs24Hour provides is24Hour) {
        MaterialTheme(colorScheme = scheme, typography = Type, content = content)
    }
}
