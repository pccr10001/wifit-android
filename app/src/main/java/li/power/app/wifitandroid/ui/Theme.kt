package li.power.app.wifitandroid.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BgDark = Color(0xFF0B0F0E)
val PanelDark = Color(0xFF121A18)
val PanelDark2 = Color(0xFF1A2421)
val NeonGreen = Color(0xFF3DFFA2)
val NeonCyan = Color(0xFF4DD8FF)
val NeonAmber = Color(0xFFFFC857)
val NeonRed = Color(0xFFFF5C7A)
val TextDim = Color(0xFF8CA39B)

private val Colors = darkColorScheme(
    primary = NeonGreen, onPrimary = Color(0xFF00210F), secondary = NeonCyan, onSecondary = Color(0xFF00202B),
    tertiary = NeonAmber, background = BgDark, onBackground = Color(0xFFD9E8E2), surface = PanelDark,
    onSurface = Color(0xFFD9E8E2), surfaceVariant = PanelDark2, onSurfaceVariant = TextDim,
    error = NeonRed, onError = Color(0xFF2B0008), outline = Color(0xFF2D3E39)
)

private val AppTypography = Typography(
    bodyMedium = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 16.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold),
    labelSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp)
)

@Composable
fun WifiTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = AppTypography, content = content)
}
