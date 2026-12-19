package pl.mat.swiatlo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Kolory z makiet: ciemny motyw do używania wieczorem. */
object Palette {
    val Bg = Color(0xFF0D0E12)
    val Card = Color(0xFF17191F)
    val Chip = Color(0xFF1F2128)
    val Track = Color(0xFF24262E)
    val TabBar = Color(0xFF121318)
    val Text = Color(0xFFECEDEF)
    val Sub = Color(0xFF8C93A0)
    val Ok = Color(0xFF3DD68C)
    val Bad = Color(0xFFF26B5B)
    val ToggleOff = Color(0xFF2A2D35)
}

private val scheme = darkColorScheme(
    primary = Palette.Text,
    onPrimary = Palette.Bg,
    secondary = Palette.Ok,
    onSecondary = Palette.Bg,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Bg,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Card,
    onSurfaceVariant = Palette.Sub,
    surfaceContainer = Palette.TabBar,
    surfaceContainerHigh = Palette.Card,
    surfaceContainerHighest = Palette.Chip,
    outline = Palette.Sub,
    error = Palette.Bad,
)

@Composable
fun SwiatloTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
