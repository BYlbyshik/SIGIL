package dev.sigil.android.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val LocalEnglish = staticCompositionLocalOf { false }
@Composable fun tx(ru: String, en: String): String = if (LocalEnglish.current) en else ru
val Acid = Color(0xFFBBF291)
val Mint = Color(0xFF91DCCC)
val Ink = Color(0xFF0A1519)

private val Dark = darkColorScheme(
    primary = Acid, onPrimary = Ink, primaryContainer = Color(0xFF293D30), onPrimaryContainer = Acid,
    secondary = Mint, onSecondary = Ink, background = Color(0xFF0A1419), onBackground = Color(0xFFE9F0EB),
    surface = Color(0xFF101D23), onSurface = Color(0xFFE9F0EB), surfaceVariant = Color(0xFF19292F),
    onSurfaceVariant = Color(0xFF91A5AB), outline = Color(0xFF35474D), outlineVariant = Color(0xFF24363D),
    error = Color(0xFFFFB4AB)
)
private val Light = lightColorScheme(
    primary = Color(0xFF315C39), onPrimary = Color.White, primaryContainer = Color(0xFFD9F2CD), onPrimaryContainer = Ink,
    secondary = Color(0xFF246B5F), onSecondary = Color.White, background = Color(0xFFF1F3EC), onBackground = Ink,
    surface = Color(0xFFFBFCF7), onSurface = Ink, surfaceVariant = Color(0xFFE3EAE1),
    onSurfaceVariant = Color(0xFF566B6B), outline = Color(0xFF92A4A0), outlineVariant = Color(0xFFD0DCD4)
)
private val Type = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-1.3).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 30.sp, lineHeight = 35.sp, letterSpacing = (-0.8).sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 23.sp, lineHeight = 29.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.25.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 10.sp, letterSpacing = 1.sp)
)
@Composable fun SigilTheme(light: Boolean, english: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalEnglish provides english) { MaterialTheme(colorScheme = if (light) Light else Dark, typography = Type, content = content) }
}
fun readableSize(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(java.util.Locale.US, bytes / 1024.0)
    else -> "%.2f MB".format(java.util.Locale.US, bytes / (1024.0 * 1024))
}
