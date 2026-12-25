package com.smolawin.lsposed.ui.theme

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LocalReducedMotion = staticCompositionLocalOf { false }

private val FallbackDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9EC5FF),
    onPrimary = Color(0xFF002F65),
    primaryContainer = Color(0xFF0F458F),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFF8CE5C4),
    onSecondary = Color(0xFF003828),
    secondaryContainer = Color(0xFF00513B),
    onSecondaryContainer = Color(0xFFA8F7D9),
    tertiary = Color(0xFFFFD180),
    onTertiary = Color(0xFF432C00),
    tertiaryContainer = Color(0xFF604100),
    onTertiaryContainer = Color(0xFFFFE5B8),
    background = Color.Black,
    onBackground = Color(0xFFE6E9F2),
    surface = Color.Black,
    onSurface = Color(0xFFE6E9F2),
    surfaceVariant = Color(0xFF1A202C),
    onSurfaceVariant = Color(0xFFB7C0D1),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0C0F14),
    surfaceContainer = Color(0xFF131720),
    surfaceContainerHigh = Color(0xFF1A202C),
    surfaceContainerHighest = Color(0xFF232B3A),
    outline = Color(0xFF3E485B),
    outlineVariant = Color(0xFF252D3D)
)

private val FallbackLightColorScheme = lightColorScheme(
    primary = Color(0xFF1D5BC6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E4FF),
    onPrimaryContainer = Color(0xFF001A41),
    secondary = Color(0xFF006B50),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFA2F4D6),
    onSecondaryContainer = Color(0xFF002116),
    tertiary = Color(0xFF8C5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDFAA),
    onTertiaryContainer = Color(0xFF2D1A00),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF11141B),
    surface = Color(0xFFF6F8FC),
    onSurface = Color(0xFF11141B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEDF1F8),
    surfaceContainer = Color(0xFFE7ECF5),
    surfaceContainerHigh = Color(0xFFDFE6F2),
    surfaceContainerHighest = Color(0xFFD6DFEE)
)

val SmolaWinShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

val SmolaWinTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.8).sp
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.15).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

/** Tabular monospace text style for steady pixel, percent, offset, and DPI readouts. */
val TabularNumericStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum"
)

fun isSystemReducedMotion(context: Context): Boolean {
    return runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
}

@Composable
fun <T> rememberExpressiveSpatialSpring(
    dampingRatio: Float = 0.72f,
    stiffness: Float = Spring.StiffnessMediumLow
): FiniteAnimationSpec<T> {
    val reduced = LocalReducedMotion.current
    return remember(reduced, dampingRatio, stiffness) {
        if (reduced) snap() else spring(dampingRatio = dampingRatio, stiffness = stiffness)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SmolaWinTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isSystemReducedMotion(context) }

    val colorScheme = remember(context, darkTheme) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (darkTheme) {
                // Material You dynamic accents layered onto true OLED black surfaces
                dynamicDarkColorScheme(context).copy(
                    background = Color.Black,
                    surface = Color.Black,
                    surfaceContainerLowest = Color.Black,
                    surfaceContainerLow = Color(0xFF0C0F14),
                    surfaceContainer = Color(0xFF131720),
                    surfaceContainerHigh = Color(0xFF1A202C),
                    surfaceContainerHighest = Color(0xFF232B3A)
                )
            } else {
                dynamicLightColorScheme(context)
            }
        } else {
            if (darkTheme) FallbackDarkColorScheme else FallbackLightColorScheme
        }
    }

    val motionScheme = remember(reducedMotion) {
        if (reducedMotion) MotionScheme.standard() else MotionScheme.expressive()
    }

    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            shapes = SmolaWinShapes,
            typography = SmolaWinTypography,
            content = content
        )
    }
}
