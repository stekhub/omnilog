package com.omnilog.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnilog.app.data.settings.ThemeMode

/**
 * One fixed colour per tracked thing, used everywhere it appears. Both sets were checked for contrast and for
 * colour-blind separation between neighbours (protein/carbs/fat and calories/steps/weight/training).
 */
@Immutable
data class MetricColors(
    val calories: Color, val steps: Color, val weight: Color, val training: Color,
    val protein: Color, val carbs: Color, val fat: Color, val over: Color,
)

private val LightMetrics = MetricColors(
    calories = Color(0xFF008562), steps = Color(0xFF2F6FDE), weight = Color(0xFFA8408F), training = Color(0xFFC2560C),
    protein = Color(0xFF6A4CE2), carbs = Color(0xFFC98500), fat = Color(0xFFD43D80), over = Color(0xFFC6302F),
)
private val DarkMetrics = MetricColors(
    calories = Color(0xFF1FA187), steps = Color(0xFF4F8CF0), weight = Color(0xFFC860AE), training = Color(0xFFD9722E),
    protein = Color(0xFF9887EF), carbs = Color(0xFFD28E05), fat = Color(0xFFE24D8B), over = Color(0xFFEB6263),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF006C4F), onPrimary = Color.White,
    primaryContainer = Color(0xFFC5EEDD), onPrimaryContainer = Color(0xFF002116),
    secondary = Color(0xFF47635A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6E8E0), onSecondaryContainer = Color(0xFF11201A),
    tertiary = Color(0xFF2F6FDE), onTertiary = Color.White,
    background = Color(0xFFF1F4F3), onBackground = Color(0xFF151B19),
    surface = Color(0xFFF1F4F3), onSurface = Color(0xFF151B19),
    surfaceVariant = Color(0xFFE2E8E5), onSurfaceVariant = Color(0xFF52605A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFFAFCFB), surfaceContainerHigh = Color(0xFFE9EEEC),
    surfaceContainerHighest = Color(0xFFE2E8E5),
    outline = Color(0xFF7A8882), outlineVariant = Color(0xFFD3DBD7),
    inverseSurface = Color(0xFF26302C), inverseOnSurface = Color(0xFFEDF2F0), inversePrimary = Color(0xFF6FDBB9),
    error = Color(0xFFB3261E),
)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6FDBB9), onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF00513B), onPrimaryContainer = Color(0xFFC5EEDD),
    secondary = Color(0xFFB2CCC1), onSecondary = Color(0xFF1D352C),
    secondaryContainer = Color(0xFF2C3D37), onSecondaryContainer = Color(0xFFD6E8E0),
    tertiary = Color(0xFF9DBEFF), onTertiary = Color(0xFF002F6C),
    background = Color(0xFF0E1214), onBackground = Color(0xFFE4E9E7),
    surface = Color(0xFF0E1214), onSurface = Color(0xFFE4E9E7),
    surfaceVariant = Color(0xFF262E31), onSurfaceVariant = Color(0xFFA3B0AC),
    surfaceContainerLowest = Color(0xFF0A0D0F), surfaceContainerLow = Color(0xFF171C20),
    surfaceContainer = Color(0xFF14191C), surfaceContainerHigh = Color(0xFF20272B),
    surfaceContainerHighest = Color(0xFF2A3237),
    outline = Color(0xFF76837E), outlineVariant = Color(0xFF30393D),
    inverseSurface = Color(0xFFE4E9E7), inverseOnSurface = Color(0xFF26302C), inversePrimary = Color(0xFF006C4F),
    error = Color(0xFFFFB4AB),
)

private const val TABULAR = "tnum"

private val AppTypography = Typography().run {
    copy(
        displayMedium = displayMedium.copy(
            fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp, fontFeatureSettings = TABULAR,
        ),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(
            fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, fontFeatureSettings = TABULAR,
        ),
        headlineSmall = headlineSmall.copy(
            fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, fontFeatureSettings = TABULAR,
        ),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp, fontFeatureSettings = TABULAR),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.sp, fontFeatureSettings = TABULAR),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(letterSpacing = 0.sp, fontFeatureSettings = TABULAR),
        labelSmall = TextStyle(fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp),
)

private val LocalMetricColors = staticCompositionLocalOf { LightMetrics }

val MaterialTheme.metrics: MetricColors
    @Composable @ReadOnlyComposable get() = LocalMetricColors.current

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun OmnilogTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMetricColors provides if (dark) DarkMetrics else LightMetrics) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography, shapes = AppShapes, content = content,
        )
    }
}
