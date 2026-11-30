package dev.wristlink.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** WristLink's own palette (the blue of the app icon), light and dark. */
private val Blue = Color(0xFF2F6FED)

private val LightColors = lightColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0B2A6B),
    secondary = Color(0xFF5B6478),
    secondaryContainer = Color(0xFFE3E7F1),
    onSecondaryContainer = Color(0xFF1A2233),
    tertiary = Color(0xFF7B61FF),
    background = Color(0xFFF4F6FB),
    onBackground = Color(0xFF111521),
    surface = Color(0xFFF4F6FB),
    onSurface = Color(0xFF111521),
    surfaceVariant = Color(0xFFE6E9F2),
    onSurfaceVariant = Color(0xFF5A6275),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF0F2F8),
    surfaceContainerHighest = Color(0xFFE9ECF4),
    outline = Color(0xFF9AA1B2),
    outlineVariant = Color(0xFFDDE1EA),
    error = Color(0xFFD93B4A),
    errorContainer = Color(0xFFFFE3E5),
    onErrorContainer = Color(0xFF5C0E16),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FB1FF),
    onPrimary = Color(0xFF07214F),
    primaryContainer = Color(0xFF1C3D85),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFFB9C1D4),
    secondaryContainer = Color(0xFF2A3142),
    onSecondaryContainer = Color(0xFFDDE3F2),
    tertiary = Color(0xFFB4A5FF),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFE6E9F1),
    surface = Color(0xFF0B0E14),
    onSurface = Color(0xFFE6E9F1),
    surfaceVariant = Color(0xFF232836),
    onSurfaceVariant = Color(0xFFA5ADBF),
    surfaceContainerLowest = Color(0xFF0E121A),
    surfaceContainerLow = Color(0xFF151A24),
    surfaceContainer = Color(0xFF171C27),
    surfaceContainerHigh = Color(0xFF1E2431),
    surfaceContainerHighest = Color(0xFF262D3B),
    outline = Color(0xFF6E7689),
    outlineVariant = Color(0xFF2E3544),
    error = Color(0xFFFF8A94),
    errorContainer = Color(0xFF5C1A22),
    onErrorContainer = Color(0xFFFFDADC),
)

/** One colour per measurement, used for its tile, icon dot and chart. */
object MetricColors {
    val steps = Color(0xFFFF7A1A)
    val heart = Color(0xFFF2385A)
    val sleep = Color(0xFF7B61FF)
    val sleepLight = Color(0xFFB3A4FF)
    val sleepRem = Color(0xFF39B8FF)
    val sleepAwake = Color(0xFFFFB13D)
    val spo2 = Color(0xFF1E9BF0)
    val stress = Color(0xFFFFA000)
    val hrv = Color(0xFF00B39B)
    val breathing = Color(0xFF4FC3F7)
    val battery = Color(0xFF2FBF71)
    val noise = Color(0xFF7CB342)
}

/** Vivid two- or three-stop gradients for the filled dashboard cards (white text on top). */
object Gradients {
    val activity = listOf(Color(0xFFFF9A3C), Color(0xFFFF4F6D), Color(0xFFE8457F))
    val heart = listOf(Color(0xFFFF5A78), Color(0xFFE11D48))
    val sleep = listOf(Color(0xFF9B7BFF), Color(0xFF5B3FD6))
    val spo2 = listOf(Color(0xFF2BC0F5), Color(0xFF2563EB))
    val stress = listOf(Color(0xFFFFC233), Color(0xFFF7781F))
    val hrv = listOf(Color(0xFF1FD1AE), Color(0xFF0E9F7E))
    val breathing = listOf(Color(0xFF4FD8F0), Color(0xFF0EA5C9))
    val noise = listOf(Color(0xFFA5D64B), Color(0xFF3F9A3A))
    val watch = listOf(Color(0xFF3A7BF2), Color(0xFF6A5CFF), Color(0xFF9B4DFF))
    val exercise = listOf(Color(0xFFFF6CAB), Color(0xFF9B5CFF), Color(0xFF7366FF))
    val quick = listOf(Color(0xFFFFB347), Color(0xFFFF6A3D))
    val cardio = listOf(Color(0xFFFF5F8F), Color(0xFFD6246E))
    val strength = listOf(Color(0xFF8C7BFF), Color(0xFF4A2FD0))
    val stretch = listOf(Color(0xFF34D3B0), Color(0xFF0C9A8A))

    /** Gradient for an exercise or workout category. */
    fun forCategory(cat: String) = when (cat) {
        "quick" -> quick
        "cardio" -> cardio
        "strength", "full" -> strength
        "stretch" -> stretch
        else -> exercise
    }
}

private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun WristLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

/** Big metric number with a smaller unit after it. */
val bigNumber = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
