// MAKS Filo – Material 3 tema (açık / koyu), marka renkleri
package tr.com.maks.filo.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Brand = Color(0xFF0F5E2E)
val BrandDark = Color(0xFF0A4523)
val Gold = Color(0xFFD4A52A)
val Ok = Color(0xFF1F9D55)
val Warn = Color(0xFFD97706)
val Bad = Color(0xFFDC2626)
val InfoBlue = Color(0xFF2563EB)

private val LightColors = lightColorScheme(
    primary = Brand, onPrimary = Color.White, primaryContainer = Color(0xFFD7EBDD), onPrimaryContainer = Color(0xFF0A2E17),
    secondary = Gold, onSecondary = Color(0xFF2B1D00), secondaryContainer = Color(0xFFF6E7BF), onSecondaryContainer = Color(0xFF3A2900),
    background = Color(0xFFF4F1EA), onBackground = Color(0xFF16201A), surface = Color(0xFFFFFDF8), onSurface = Color(0xFF16201A),
    surfaceVariant = Color(0xFFECE8DF), onSurfaceVariant = Color(0xFF4A524C), outline = Color(0xFFCFC9BC), error = Bad,
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF6FD39A), onPrimary = Color(0xFF00391B), primaryContainer = Color(0xFF1F5B3A), onPrimaryContainer = Color(0xFFD7F5E2),
    secondary = Gold, onSecondary = Color(0xFF2B1D00), secondaryContainer = Color(0xFF4A3A10), onSecondaryContainer = Color(0xFFF6E7BF),
    background = Color(0xFF0E1511), onBackground = Color(0xFFF1F4F1), surface = Color(0xFF151D18), onSurface = Color(0xFFF1F4F1),
    surfaceVariant = Color(0xFF223028), onSurfaceVariant = Color(0xFFC9D3CC), outline = Color(0xFF3B4A41), error = Color(0xFFFF6B6B),
)

/** Başlıklar için tırnaklı (serif) yazı – "el yapımı" his */
private val Display = FontFamily.Serif
private val AppTypography = Typography(
    headlineLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 30.sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 26.sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 20.sp),
)

/** theme: "auto" | "light" | "dark" */
@Composable
fun MaksTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = AppTypography, content = content)
}
