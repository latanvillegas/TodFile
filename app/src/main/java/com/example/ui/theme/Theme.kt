package com.example.ui.theme

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.core.fs.ThemeMode

data class TodFilesExtendedColors(
    val border: Color,
    val pressed: Color,
    val mutedText: Color,
    val isAmoledDark: Boolean
)

/**
 * Material 3 Expressive + HyperOS fluid spring tokens.
 */
object TodFilesMotion {
    fun <T> expressiveSpring() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMedium
    )

    fun spatialOffsetSpring() = spring<IntOffset>(
        dampingRatio = 0.80f,
        stiffness = Spring.StiffnessMediumLow
    )
}

/**
 * Unified corner geometry tokens blending One UI (24-28dp cards),
 * HyperOS (squircle badges), and Fluent 2 (crisp 8-12dp controls).
 */
object TodFilesRadius {
    val OneUiCard = RoundedCornerShape(26.dp)
    val HyperOsSquircle = RoundedCornerShape(16.dp)
    val FluentControl = RoundedCornerShape(10.dp)
    val Pill = RoundedCornerShape(50)
}

val LocalTodFilesColors = staticCompositionLocalOf {
    TodFilesExtendedColors(
        border = TodFilesColors.LightBorder,
        pressed = TodFilesColors.LightPressed,
        mutedText = TodFilesColors.LightOnSurfaceMuted,
        isAmoledDark = false
    )
}

private val PureLightColorScheme = lightColorScheme(
    primary = TodFilesColors.ElectricBlue,
    onPrimary = TodFilesColors.PureWhite,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = TodFilesColors.CyanAccent,
    onSecondary = TodFilesColors.PureBlack,
    background = TodFilesColors.PureWhite,
    onBackground = TodFilesColors.LightOnSurface,
    surface = TodFilesColors.PureWhite,
    onSurface = TodFilesColors.LightOnSurface,
    surfaceVariant = TodFilesColors.PureWhite,
    onSurfaceVariant = TodFilesColors.LightOnSurfaceMuted,
    surfaceContainer = TodFilesColors.PureWhite,
    surfaceContainerLowest = TodFilesColors.PureWhite,
    surfaceContainerLow = TodFilesColors.PureWhite,
    surfaceContainerHigh = TodFilesColors.PureWhite,
    surfaceContainerHighest = TodFilesColors.PureWhite,
    surfaceTint = Color.Transparent,
    outline = TodFilesColors.LightBorder,
    outlineVariant = TodFilesColors.LightBorder,
    error = TodFilesColors.DangerRed,
    onError = TodFilesColors.PureWhite
)

private val PureAmoledDarkColorScheme = darkColorScheme(
    primary = TodFilesColors.ElectricBlueDark,
    onPrimary = TodFilesColors.PureWhite,
    primaryContainer = Color(0xFF172554),
    onPrimaryContainer = Color(0xFFBFDBFE),
    secondary = TodFilesColors.CyanAccent,
    onSecondary = TodFilesColors.PureBlack,
    background = TodFilesColors.PureBlack,
    onBackground = TodFilesColors.DarkOnSurface,
    surface = TodFilesColors.PureBlack,
    onSurface = TodFilesColors.DarkOnSurface,
    surfaceVariant = TodFilesColors.PureBlack,
    onSurfaceVariant = TodFilesColors.DarkOnSurfaceMuted,
    surfaceContainer = TodFilesColors.PureBlack,
    surfaceContainerLowest = TodFilesColors.PureBlack,
    surfaceContainerLow = TodFilesColors.PureBlack,
    surfaceContainerHigh = TodFilesColors.PureBlack,
    surfaceContainerHighest = TodFilesColors.PureBlack,
    surfaceTint = Color.Transparent,
    outline = TodFilesColors.DarkBorder,
    outlineVariant = TodFilesColors.DarkBorder,
    error = Color(0xFFFF6B63),
    onError = TodFilesColors.PureBlack
)

private val TodFilesShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun TodFilesTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK_AMOLED -> true
    }

    val colorScheme = if (useDark) PureAmoledDarkColorScheme else PureLightColorScheme
    val extended = if (useDark) {
        TodFilesExtendedColors(
            border = TodFilesColors.DarkBorder,
            pressed = TodFilesColors.DarkPressed,
            mutedText = TodFilesColors.DarkOnSurfaceMuted,
            isAmoledDark = true
        )
    } else {
        TodFilesExtendedColors(
            border = TodFilesColors.LightBorder,
            pressed = TodFilesColors.LightPressed,
            mutedText = TodFilesColors.LightOnSurfaceMuted,
            isAmoledDark = false
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity
            val window = activity?.window
            if (window != null) {
                val bgArgb = (if (useDark) TodFilesColors.PureBlack else TodFilesColors.PureWhite).toArgb()
                if (activity is ComponentActivity) {
                    val barStyle = if (useDark) {
                        SystemBarStyle.dark(bgArgb)
                    } else {
                        SystemBarStyle.light(bgArgb, bgArgb)
                    }
                    activity.enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle
                    )
                }
                window.setBackgroundDrawable(ColorDrawable(bgArgb))
                @Suppress("DEPRECATION")
                window.statusBarColor = bgArgb
                @Suppress("DEPRECATION")
                window.navigationBarColor = bgArgb
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                    window.isStatusBarContrastEnforced = false
                }
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalTodFilesColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TodFilesTypography,
            shapes = TodFilesShapes,
            content = content
        )
    }
}
