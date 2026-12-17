package wallet.athara.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object AtharaColors {
    val Background = Color(0xFF0B0E14)
    val Surface = Color(0xFF151A24)
    val SurfaceHigh = Color(0xFF1D2330)
    val Accent = Color(0xFF4C8DFF)
    val TextPrimary = Color(0xFFF2F4F8)
    val TextMuted = Color(0xFF8A94A6)
    val Positive = Color(0xFF3DDC97)
    val Negative = Color(0xFFFF5C6C)
    val Warning = Color(0xFFFFB84D)
}

private val Scheme = darkColorScheme(
    primary = AtharaColors.Accent,
    onPrimary = Color.White,
    background = AtharaColors.Background,
    onBackground = AtharaColors.TextPrimary,
    surface = AtharaColors.Surface,
    onSurface = AtharaColors.TextPrimary,
    surfaceVariant = AtharaColors.SurfaceHigh,
    onSurfaceVariant = AtharaColors.TextMuted,
    secondaryContainer = AtharaColors.SurfaceHigh,
    onSecondaryContainer = AtharaColors.TextPrimary,
    outline = Color(0xFF2A3142),
    error = AtharaColors.Negative,
)

@Composable
fun AtharaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Typography(), content = content)
}
