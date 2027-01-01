package app.skiresort3d.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AlpineBlue = Color(0xFF1D5C99)
val AlpineBlueDark = Color(0xFF154473)
val AlpineIce = Color(0xFFF2F7FB)
val AlpineSurface = Color(0xFFFFFFFF)
val AlpineInk = Color(0xFF18334B)
val AlpineMuted = Color(0xFF5A7186)
val AlpineBorder = Color(0xFFD5E2EE)
val BcOrange = Color(0xFFE07B00)
val BcOrangeBg = Color(0xFFFFF3E0)
val OfflineGreen = Color(0xFF15803D)
val OfflineGreenBg = Color(0xFFE8F7EE)
val OnlineBlueBg = Color(0xFFE8F2FC)

private val LightAlpineColors = lightColorScheme(
    primary = AlpineBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E9F8),
    onPrimaryContainer = AlpineInk,
    secondary = BcOrange,
    onSecondary = Color.White,
    secondaryContainer = BcOrangeBg,
    onSecondaryContainer = Color(0xFF7A4100),
    background = AlpineIce,
    onBackground = AlpineInk,
    surface = AlpineSurface,
    onSurface = AlpineInk,
    surfaceVariant = Color(0xFFE9F1F8),
    onSurfaceVariant = AlpineMuted,
    outline = AlpineBorder,
)

@Composable
fun SkiResortTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightAlpineColors,
        content = content,
    )
}
