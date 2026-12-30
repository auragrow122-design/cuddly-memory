package uz.chaqmoq.vpn.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0B0D11)
val SurfaceCard = Color(0xFF151922)
val SurfaceElevated = Color(0xFF1C212E)
val VoltAmber = Color(0xFFF5A623)
val LowPingGreen = Color(0xFF22C55E)
val TextPrimary = Color(0xFFF4F6FA)
val TextMuted = Color(0xFF9AA3B2)

private val ChaqmoqColorScheme = darkColorScheme(
    primary = VoltAmber,
    onPrimary = ObsidianBg,
    secondary = LowPingGreen,
    background = ObsidianBg,
    surface = SurfaceCard,
    onBackground = TextPrimary,
    onSurface = TextPrimary
)

@Composable
fun ChaqmoqTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ChaqmoqColorScheme,
        content = content
    )
}
