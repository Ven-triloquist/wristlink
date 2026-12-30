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
    val energy = Color(0xFFDB2777)
    val water = Color(0xFF0284C7)
    val exercise = Color(0xFFEC4899)
    /** Sleep stages drawn on the sleep tile itself. */
    val sleepAwakeOnTile = Color(0xFFFFD166)
    val sleepRemOnTile = Color(0xFF7FE3FF)
    val sleepUnknown = Color(0xFF9AA1B2)
}

/** Good / warn / bad, the same everywhere. */
object StatusColors {
    val good = Color(0xFF2FBF71)
    val warn = Color(0xFFF7781F)
    val bad = Color(0xFFF2385A)
    /** Lighter versions for small dots and rings on a gradient card. */
    val goodOnGradient = Color(0xFF6CF0A4)
    val warnOnGradient = Color(0xFFFFD166)
}

/** Stress levels: relaxed, normal, medium, high. */
val StressLevelColors = listOf(StatusColors.good, Color(0xFF1E9BF0), Color(0xFFFFA000), StatusColors.bad)

/** Heart-rate zones, in the watch's own colours: warm-up, fat burning, aerobic, anaerobic, extreme. */
val ZoneColors = listOf(Color(0xFF14B8A6), StatusColors.good, StatusColors.warn, StatusColors.bad, Color(0xFFB91C3C))

/** Text and chips on gradient cards. Secondary text stays fully white: dimmed white fails contrast. */
object OnGradient {
    val text = Color.White
    /** Behind small text on a gradient: darkens, so white text keeps its contrast. */
    val chip = Color.Black.copy(alpha = 0.16f)
}

/** Dark ink for text and icons on a white button over a gradient. */
val Ink = Color(0xFF1B1F2A)

/**
 * Two- or three-stop gradients for the filled cards, with white text on top.
 * Brighter since 0.17.5: every stop keeps at least 3:1 against white (the large-text minimum),
 * and the dark end reaches 4.5:1. Don’t add a stop lighter than 3:1.
 */
object Gradients {
    val activity = listOf(Color(0xFFEA580C), Color(0xFFE11D48), Color(0xFFBE123C))
    val heart = listOf(Color(0xFFF43F5E), Color(0xFFE11D48))
    val sleep = listOf(Color(0xFF8468F7), Color(0xFF6D4FE8))
    val spo2 = listOf(Color(0xFF0B97D6), Color(0xFF2563EB))
    val stress = listOf(Color(0xFFD97706), Color(0xFFC2410C))
    val hrv = listOf(Color(0xFF0D9488), Color(0xFF0F766E))
    val breathing = listOf(Color(0xFF0891B2), Color(0xFF0E7490))
    val noise = listOf(Color(0xFF65A30D), Color(0xFF4D7C0F))
    val energy = listOf(Color(0xFFDB2777), Color(0xFFA21CAF))
    val water = listOf(Color(0xFF0284C7), Color(0xFF0369A1))
    val watch = listOf(Color(0xFF3B82F6), Color(0xFF2563EB))
    val exercise = listOf(Color(0xFFEC4899), Color(0xFFDB2777))
    val quick = listOf(Color(0xFFEA580C), Color(0xFFC2410C))
    val cardio = listOf(Color(0xFFF43F5E), Color(0xFFE11D48))
    val strength = listOf(Color(0xFF8270F5), Color(0xFF5B3FD6))
    val stretch = listOf(Color(0xFF0D9488), Color(0xFF0F766E))
    /** Breathing exercises: their cards and the breathing player. */
    val breathe = listOf(Color(0xFF0891B2), Color(0xFF2563EB), Color(0xFF6D4FE8))
    /** A new WristLink version: the Settings update card and the Today banner. */
    val update = listOf(Color(0xFF0D9488), Color(0xFF2563EB))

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
