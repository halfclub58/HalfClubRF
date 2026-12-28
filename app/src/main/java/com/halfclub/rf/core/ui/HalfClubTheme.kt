package com.halfclub.rf.core.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.halfclub.rf.core.model.ThemeMode

private val HalfClubDark = darkColorScheme(
    primary = Color(0xFF00E5D1),
    onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF005049),
    onPrimaryContainer = Color(0xFF70F8EB),
    secondary = Color(0xFF81D4FA),
    onSecondary = Color(0xFF003547),
    secondaryContainer = Color(0xFF1A3A4A),
    onSecondaryContainer = Color(0xFFCBEFFF),
    tertiary = Color(0xFFFFB74D),
    onTertiary = Color(0xFF472A00),
    background = Color(0xFF0E1318),
    onBackground = Color(0xFFE3E8EE),
    surface = Color(0xFF0E1318),
    onSurface = Color(0xFFE3E8EE),
    surfaceContainerLowest = Color(0xFF090D11),
    surfaceContainerLow = Color(0xFF141B22),
    surfaceContainer = Color(0xFF19222B),
    surfaceContainerHigh = Color(0xFF212C36),
    surfaceContainerHighest = Color(0xFF2A3642),
    outline = Color(0xFF6B7B8A),
    outlineVariant = Color(0xFF2D3944),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF4A0000),
)

private val HalfClubAmoled = HalfClubDark.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0D10),
    surfaceContainer = Color(0xFF10151A),
    surfaceContainerHigh = Color(0xFF161D24),
    surfaceContainerHighest = Color(0xFF1E2730),
    outlineVariant = Color(0xFF232C35),
)

private val HalfClubNightRed = darkColorScheme(
    primary = Color(0xFFFF3B30),
    onPrimary = Color(0xFF2A0000),
    primaryContainer = Color(0xFF4D0A06),
    onPrimaryContainer = Color(0xFFFF8A80),
    secondary = Color(0xFFD32F2F),
    onSecondary = Color(0xFF1E0000),
    secondaryContainer = Color(0xFF330606),
    onSecondaryContainer = Color(0xFFFF6E66),
    tertiary = Color(0xFFFF6D00),
    onTertiary = Color(0xFF290F00),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFF5247),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFF5247),
    surfaceVariant = Color(0xFF240505),
    onSurfaceVariant = Color(0xFFCC3A33),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0E0202),
    surfaceContainer = Color(0xFF160404),
    surfaceContainerHigh = Color(0xFF1F0606),
    surfaceContainerHighest = Color(0xFF2A0909),
    outline = Color(0xFF8C1E18),
    outlineVariant = Color(0xFF3B0C0A),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF2B0000),
)

private val HalfClubLight = lightColorScheme(
    primary = Color(0xFF006A63),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF8FF5EB),
    onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF00638C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC9E6FF),
    onSecondaryContainer = Color(0xFF001E2E),
    tertiary = Color(0xFF8A5200),
    onTertiary = Color.White,
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF161C20),
    surface = Color(0xFFF6F8FA),
    onSurface = Color(0xFF161C20),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F3F6),
    surfaceContainer = Color(0xFFE9EDF1),
    surfaceContainerHigh = Color(0xFFE2E7EC),
    surfaceContainerHighest = Color(0xFFDCE2E8),
    outline = Color(0xFF6B7783),
    outlineVariant = Color(0xFFC6CFD7),
)

private val HalfClubShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val HalfClubTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace),
)

@Composable
fun HalfClubTheme(
    mode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = when (mode) {
        ThemeMode.Dynamic -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else HalfClubLight
            } else {
                HalfClubDark
            }
        }
        ThemeMode.Dark -> HalfClubDark
        ThemeMode.Amoled -> HalfClubAmoled
        ThemeMode.NightRed -> HalfClubNightRed
        ThemeMode.Light -> HalfClubLight
    }

    MaterialTheme(
        colorScheme = scheme,
        shapes = HalfClubShapes,
        typography = HalfClubTypography,
        content = content,
    )
}
