package com.recall.app.core.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class RecallExtendedColors(
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val hairlineBorder: Color,
)

private val DarkExtendedColors = RecallExtendedColors(
    warning = Color(0xFFFBBF24),
    onWarning = Color(0xFF1F1600),
    warningContainer = Color(0xFF332606),
    success = Color(0xFF34D399),
    onSuccess = Color(0xFF002114),
    successContainer = Color(0xFF063322),
    hairlineBorder = Color(0xFF282E3D),
)

private val LightExtendedColors = RecallExtendedColors(
    warning = Color(0xFFD97706),
    onWarning = Color(0xFFFFFFFF),
    warningContainer = Color(0xFFFEF3C7),
    success = Color(0xFF059669),
    onSuccess = Color(0xFFFFFFFF),
    successContainer = Color(0xFFD1FAE5),
    hairlineBorder = Color(0xFFE2E6F0),
)

val LocalRecallColors = staticCompositionLocalOf { DarkExtendedColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

@Immutable
object RecallSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF7C6CF6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF25204D),
    onPrimaryContainer = Color(0xFFE4E0FF),
    secondary = Color(0xFF9E95F9),
    onSecondary = Color(0xFF111827),
    secondaryContainer = Color(0xFF23273A),
    onSecondaryContainer = Color(0xFFDCD9FE),
    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF001E2B),
    background = Color(0xFF0E1015),
    onBackground = Color(0xFFF1F3F9),
    surface = Color(0xFF161922),
    onSurface = Color(0xFFF1F3F9),
    surfaceVariant = Color(0xFF1F2430),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF353C4E),
    outlineVariant = Color(0xFF252B39),
    error = Color(0xFFF87171),
    onError = Color(0xFF2D0404),
    errorContainer = Color(0xFF3D1313),
    onErrorContainer = Color(0xFFFECACA),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF5B4CE2),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF231670),
    secondary = Color(0xFF7266E8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEF1F7),
    onSecondaryContainer = Color(0xFF1F2430),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF8F9FC),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFEEF1F7),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFCBD2E0),
    outlineVariant = Color(0xFFE5E8F0),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

val RecallTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    ),
)

val RecallShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

object RecallThemeTokens {
    val extendedColors: RecallExtendedColors
        @Composable get() = LocalRecallColors.current

    val isReducedMotion: Boolean
        @Composable get() = LocalReducedMotion.current
}

@Composable
fun RecallTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(
        LocalRecallColors provides extended,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RecallTypography,
            shapes = RecallShapes,
            content = content,
        )
    }
}
