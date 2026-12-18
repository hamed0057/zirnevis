package ir.zirnevis.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import ir.zirnevis.app.R

val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_regular, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_black, FontWeight.ExtraBold),
    Font(R.font.vazirmatn_black, FontWeight.Black)
)

object ZirnevisPalette {
    val Background = Color(0xFF090B12)
    val Surface = Color(0xFF121521)
    val SurfaceElevated = Color(0xFF1A1F30)
    val SurfaceHighlight = Color(0xFF252B40)
    val Primary = Color(0xFFFF5733)
    val PrimaryMagenta = Color(0xFFFF2E7E)
    val PrimarySoft = Color(0x2EFF5733)
    val AccentGold = Color(0xFFFACC15)
    val AccentCyan = Color(0xFF38BDF8)
    val AccentViolet = Color(0xFF8B5CF6)
    val SuccessGreen = Color(0xFF10B981)
    val DangerRed = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val Divider = Color(0xFF23293E)
}

private val ZirnevisDarkColorScheme = darkColorScheme(
    primary = ZirnevisPalette.Primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3B1A16),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = ZirnevisPalette.AccentGold,
    onSecondary = Color(0xFF141106),
    tertiary = ZirnevisPalette.AccentCyan,
    background = ZirnevisPalette.Background,
    onBackground = ZirnevisPalette.TextPrimary,
    surface = ZirnevisPalette.Surface,
    onSurface = ZirnevisPalette.TextPrimary,
    surfaceVariant = ZirnevisPalette.SurfaceElevated,
    onSurfaceVariant = ZirnevisPalette.TextSecondary,
    outline = ZirnevisPalette.Divider,
    error = ZirnevisPalette.DangerRed,
    onError = Color.White
)

private val ZirnevisTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Black,
        fontSize = 26.sp,
        lineHeight = 36.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 20.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = VazirmatnFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun ZirnevisTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = ZirnevisDarkColorScheme,
            typography = ZirnevisTypography,
            content = content
        )
    }
}
