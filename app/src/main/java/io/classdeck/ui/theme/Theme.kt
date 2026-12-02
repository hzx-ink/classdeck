package io.classdeck.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/* 一套自己的配色：深色为主，纸感米白做亮色，
   强调色用一个偏冷的靛蓝，避免满屏的"AI 紫"。 */
private val Indigo = Color(0xFF4C6FFF)
private val IndigoSoft = Color(0xFF8FA5FF)
private val Ink = Color(0xFF0E1116)
private val InkElevated = Color(0xFF171C24)
private val InkLine = Color(0xFF252C36)
private val Paper = Color(0xFFF7F5F0)
private val PaperElevated = Color(0xFFFFFFFF)
private val PaperLine = Color(0xFFE2DED4)
private val Coral = Color(0xFFE8654F)
private val Moss = Color(0xFF3F8F6B)

private val DarkScheme = darkColorScheme(
    primary = IndigoSoft,
    onPrimary = Color(0xFF06122E),
    primaryContainer = Color(0xFF1B2440),
    onPrimaryContainer = IndigoSoft,
    secondary = Moss,
    onSecondary = Color.White,
    tertiary = Coral,
    background = Ink,
    onBackground = Color(0xFFE7EBF0),
    surface = Ink,
    onSurface = Color(0xFFE7EBF0),
    surfaceVariant = InkElevated,
    onSurfaceVariant = Color(0xFF97A1AE),
    outline = InkLine,
    outlineVariant = InkLine,
    error = Coral
)

private val LightScheme = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4EAFF),
    onPrimaryContainer = Color(0xFF10225C),
    secondary = Moss,
    onSecondary = Color.White,
    tertiary = Coral,
    background = Paper,
    onBackground = Color(0xFF14171C),
    surface = Paper,
    onSurface = Color(0xFF14171C),
    surfaceVariant = PaperElevated,
    onSurfaceVariant = Color(0xFF5E646E),
    outline = PaperLine,
    outlineVariant = PaperLine,
    error = Color(0xFFB3261E)
)

/** 中文正文用稍大的行高，手机上更好读。 */
private val DeckTypography = Typography(
    displaySmall = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun ClassDeckTheme(forceDark: Boolean? = null, content: @Composable () -> Unit) {
    val dark = forceDark ?: isSystemInDarkTheme()
    val scheme = if (dark) DarkScheme else LightScheme
    val ctx = LocalContext.current
    SideEffect {
        (ctx as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme, typography = DeckTypography, content = content)
}

val DeckSpacing = 16.dp
