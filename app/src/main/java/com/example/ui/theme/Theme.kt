package com.example.ui.theme

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.core.fs.ThemeMode

data class TodFilesExtendedColors(
    val border: Color,
    val pressed: Color,
    val mutedText: Color,
    val isAmoledDark: Boolean,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val isPaperTheme: Boolean = false,
    val cardSurface: Color = TodFilesColors.HomeCardLight,
    val cardBorder: Color = TodFilesColors.HomeCardLightBorder,
    val pillSurface: Color = TodFilesColors.HomePillLight,
    val pillBorder: Color = TodFilesColors.HomePillLightBorder,
    val progressTrack: Color = TodFilesColors.HomeProgressTrackLight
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

private fun buildPaperLightScheme(
    bg: Color,
    surface: Color,
    ink: Color,
    muted: Color,
    accent: Color,
    border: Color,
    pressed: Color
): ColorScheme = lightColorScheme(
    primary = accent,
    onPrimary = Color(0xFFFFFDF8),
    primaryContainer = accent.copy(alpha = 0.16f),
    onPrimaryContainer = ink,
    secondary = accent,
    onSecondary = Color(0xFFFFFDF8),
    background = bg,
    onBackground = ink,
    surface = surface,
    onSurface = ink,
    surfaceVariant = pressed,
    onSurfaceVariant = muted,
    surfaceContainer = surface,
    surfaceContainerLowest = bg,
    surfaceContainerLow = surface,
    surfaceContainerHigh = surface,
    surfaceContainerHighest = pressed,
    surfaceTint = Color.Transparent,
    outline = border,
    outlineVariant = border,
    error = Color(0xFFB42318),
    onError = Color(0xFFFFFDF8)
)

private val PaperCharcoalColorScheme = darkColorScheme(
    primary = TodFilesColors.PaperCharcoalAccent,
    onPrimary = TodFilesColors.PaperCharcoalBg,
    primaryContainer = TodFilesColors.PaperCharcoalAccent.copy(alpha = 0.22f),
    onPrimaryContainer = TodFilesColors.PaperCharcoalInk,
    secondary = TodFilesColors.PaperCharcoalAccent,
    onSecondary = TodFilesColors.PaperCharcoalBg,
    background = TodFilesColors.PaperCharcoalBg,
    onBackground = TodFilesColors.PaperCharcoalInk,
    surface = TodFilesColors.PaperCharcoalSurface,
    onSurface = TodFilesColors.PaperCharcoalInk,
    surfaceVariant = TodFilesColors.PaperCharcoalPressed,
    onSurfaceVariant = TodFilesColors.PaperCharcoalMuted,
    surfaceContainer = TodFilesColors.PaperCharcoalSurface,
    surfaceContainerLowest = TodFilesColors.PaperCharcoalBg,
    surfaceContainerLow = TodFilesColors.PaperCharcoalSurface,
    surfaceContainerHigh = TodFilesColors.PaperCharcoalSurface,
    surfaceContainerHighest = TodFilesColors.PaperCharcoalPressed,
    surfaceTint = Color.Transparent,
    outline = TodFilesColors.PaperCharcoalBorder,
    outlineVariant = TodFilesColors.PaperCharcoalBorder,
    error = Color(0xFFE57368),
    onError = TodFilesColors.PaperCharcoalBg
)

private data class ResolvedThemeBundle(
    val colorScheme: ColorScheme,
    val extended: TodFilesExtendedColors,
    val useDarkSystemBars: Boolean
)

private fun resolveThemeBundle(themeMode: ThemeMode, systemDark: Boolean): ResolvedThemeBundle = when (themeMode) {
    ThemeMode.SYSTEM -> if (systemDark) resolveThemeBundle(ThemeMode.DARK_AMOLED, true)
    else resolveThemeBundle(ThemeMode.LIGHT, false)

    ThemeMode.LIGHT -> ResolvedThemeBundle(
        colorScheme = PureLightColorScheme,
        extended = TodFilesExtendedColors(
            border = TodFilesColors.LightBorder,
            pressed = TodFilesColors.LightPressed,
            mutedText = TodFilesColors.LightOnSurfaceMuted,
            isAmoledDark = false,
            themeMode = ThemeMode.LIGHT,
            isPaperTheme = false,
            cardSurface = TodFilesColors.HomeCardLight,
            cardBorder = TodFilesColors.HomeCardLightBorder,
            pillSurface = TodFilesColors.HomePillLight,
            pillBorder = TodFilesColors.HomePillLightBorder,
            progressTrack = TodFilesColors.HomeProgressTrackLight
        ),
        useDarkSystemBars = false
    )

    ThemeMode.DARK_AMOLED -> ResolvedThemeBundle(
        colorScheme = PureAmoledDarkColorScheme,
        extended = TodFilesExtendedColors(
            border = TodFilesColors.DarkBorder,
            pressed = TodFilesColors.DarkPressed,
            mutedText = TodFilesColors.DarkOnSurfaceMuted,
            isAmoledDark = true,
            themeMode = ThemeMode.DARK_AMOLED,
            isPaperTheme = false,
            cardSurface = TodFilesColors.HomeCardDark,
            cardBorder = TodFilesColors.HomeCardDarkBorder,
            pillSurface = TodFilesColors.HomePillDark,
            pillBorder = TodFilesColors.HomePillDarkBorder,
            progressTrack = TodFilesColors.HomeProgressTrackDark
        ),
        useDarkSystemBars = true
    )

    ThemeMode.PAPER_SEPIA -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperSepiaBg, TodFilesColors.PaperSepiaSurface, TodFilesColors.PaperSepiaInk,
            TodFilesColors.PaperSepiaMuted, TodFilesColors.PaperSepiaAccent, TodFilesColors.PaperSepiaBorder, TodFilesColors.PaperSepiaPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperSepiaBorder, pressed = TodFilesColors.PaperSepiaPressed,
            mutedText = TodFilesColors.PaperSepiaMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperSepiaSurface, cardBorder = TodFilesColors.PaperSepiaBorder,
            pillSurface = TodFilesColors.PaperSepiaBg, pillBorder = TodFilesColors.PaperSepiaBorder,
            progressTrack = TodFilesColors.PaperSepiaPressed
        ),
        useDarkSystemBars = false
    )

    ThemeMode.PAPER_BOOK -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperBookBg, TodFilesColors.PaperBookSurface, TodFilesColors.PaperBookInk,
            TodFilesColors.PaperBookMuted, TodFilesColors.PaperBookAccent, TodFilesColors.PaperBookBorder, TodFilesColors.PaperBookPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperBookBorder, pressed = TodFilesColors.PaperBookPressed,
            mutedText = TodFilesColors.PaperBookMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperBookSurface, cardBorder = TodFilesColors.PaperBookBorder,
            pillSurface = TodFilesColors.PaperBookBg, pillBorder = TodFilesColors.PaperBookBorder,
            progressTrack = TodFilesColors.PaperBookPressed
        ),
        useDarkSystemBars = false
    )

    ThemeMode.PAPER_KRAFT -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperKraftBg, TodFilesColors.PaperKraftSurface, TodFilesColors.PaperKraftInk,
            TodFilesColors.PaperKraftMuted, TodFilesColors.PaperKraftAccent, TodFilesColors.PaperKraftBorder, TodFilesColors.PaperKraftPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperKraftBorder, pressed = TodFilesColors.PaperKraftPressed,
            mutedText = TodFilesColors.PaperKraftMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperKraftSurface, cardBorder = TodFilesColors.PaperKraftBorder,
            pillSurface = TodFilesColors.PaperKraftBg, pillBorder = TodFilesColors.PaperKraftBorder,
            progressTrack = TodFilesColors.PaperKraftPressed
        ),
        useDarkSystemBars = false
    )

    ThemeMode.PAPER_LAID -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperLaidBg, TodFilesColors.PaperLaidSurface, TodFilesColors.PaperLaidInk,
            TodFilesColors.PaperLaidMuted, TodFilesColors.PaperLaidAccent, TodFilesColors.PaperLaidBorder, TodFilesColors.PaperLaidPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperLaidBorder, pressed = TodFilesColors.PaperLaidPressed,
            mutedText = TodFilesColors.PaperLaidMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperLaidSurface, cardBorder = TodFilesColors.PaperLaidBorder,
            pillSurface = TodFilesColors.PaperLaidBg, pillBorder = TodFilesColors.PaperLaidBorder,
            progressTrack = TodFilesColors.PaperLaidPressed
        ),
        useDarkSystemBars = false
    )

    ThemeMode.PAPER_CHARCOAL -> ResolvedThemeBundle(
        PaperCharcoalColorScheme,
        TodFilesExtendedColors(
            border = TodFilesColors.PaperCharcoalBorder, pressed = TodFilesColors.PaperCharcoalPressed,
            mutedText = TodFilesColors.PaperCharcoalMuted, isAmoledDark = true, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperCharcoalSurface, cardBorder = TodFilesColors.PaperCharcoalBorder,
            pillSurface = TodFilesColors.PaperCharcoalPressed, pillBorder = TodFilesColors.PaperCharcoalBorder,
            progressTrack = TodFilesColors.PaperCharcoalPressed
        ),
        useDarkSystemBars = true
    )

    ThemeMode.PAPER_IVORY -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperIvoryBg, TodFilesColors.PaperIvorySurface, TodFilesColors.PaperIvoryInk,
            TodFilesColors.PaperIvoryMuted, TodFilesColors.PaperIvoryAccent, TodFilesColors.PaperIvoryBorder, TodFilesColors.PaperIvoryPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperIvoryBorder, pressed = TodFilesColors.PaperIvoryPressed,
            mutedText = TodFilesColors.PaperIvoryMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperIvorySurface, cardBorder = TodFilesColors.PaperIvoryBorder,
            pillSurface = TodFilesColors.PaperIvoryBg, pillBorder = TodFilesColors.PaperIvoryBorder,
            progressTrack = TodFilesColors.PaperIvoryPressed
        ),
        useDarkSystemBars = false
    )

    ThemeMode.PAPER_MINERAL -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperMineralBg, TodFilesColors.PaperMineralSurface, TodFilesColors.PaperMineralInk,
            TodFilesColors.PaperMineralMuted, TodFilesColors.PaperMineralAccent, TodFilesColors.PaperMineralBorder, TodFilesColors.PaperMineralPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperMineralBorder, pressed = TodFilesColors.PaperMineralPressed,
            mutedText = TodFilesColors.PaperMineralMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperMineralSurface, cardBorder = TodFilesColors.PaperMineralBorder,
            pillSurface = TodFilesColors.PaperMineralBg, pillBorder = TodFilesColors.PaperMineralBorder,
            progressTrack = TodFilesColors.PaperMineralPressed
        ),
        useDarkSystemBars = false
    )

    ThemeMode.PAPER_RECYCLED -> ResolvedThemeBundle(
        buildPaperLightScheme(
            TodFilesColors.PaperRecycledBg, TodFilesColors.PaperRecycledSurface, TodFilesColors.PaperRecycledInk,
            TodFilesColors.PaperRecycledMuted, TodFilesColors.PaperRecycledAccent, TodFilesColors.PaperRecycledBorder, TodFilesColors.PaperRecycledPressed
        ),
        TodFilesExtendedColors(
            border = TodFilesColors.PaperRecycledBorder, pressed = TodFilesColors.PaperRecycledPressed,
            mutedText = TodFilesColors.PaperRecycledMuted, isAmoledDark = false, themeMode = themeMode,
            isPaperTheme = true, cardSurface = TodFilesColors.PaperRecycledSurface, cardBorder = TodFilesColors.PaperRecycledBorder,
            pillSurface = TodFilesColors.PaperRecycledBg, pillBorder = TodFilesColors.PaperRecycledBorder,
            progressTrack = TodFilesColors.PaperRecycledPressed
        ),
        useDarkSystemBars = false
    )
}

fun themePreviewSwatches(mode: ThemeMode): Pair<Color, Color> = when (mode) {
    ThemeMode.SYSTEM -> TodFilesColors.PureWhite to TodFilesColors.ElectricBlue
    ThemeMode.LIGHT -> TodFilesColors.PureWhite to TodFilesColors.ElectricBlue
    ThemeMode.DARK_AMOLED -> TodFilesColors.PureBlack to TodFilesColors.ElectricBlueDark
    ThemeMode.PAPER_SEPIA -> TodFilesColors.PaperSepiaBg to TodFilesColors.PaperSepiaAccent
    ThemeMode.PAPER_BOOK -> TodFilesColors.PaperBookBg to TodFilesColors.PaperBookAccent
    ThemeMode.PAPER_KRAFT -> TodFilesColors.PaperKraftBg to TodFilesColors.PaperKraftAccent
    ThemeMode.PAPER_LAID -> TodFilesColors.PaperLaidBg to TodFilesColors.PaperLaidAccent
    ThemeMode.PAPER_CHARCOAL -> TodFilesColors.PaperCharcoalBg to TodFilesColors.PaperCharcoalAccent
    ThemeMode.PAPER_IVORY -> TodFilesColors.PaperIvoryBg to TodFilesColors.PaperIvoryAccent
    ThemeMode.PAPER_MINERAL -> TodFilesColors.PaperMineralBg to TodFilesColors.PaperMineralAccent
    ThemeMode.PAPER_RECYCLED -> TodFilesColors.PaperRecycledBg to TodFilesColors.PaperRecycledAccent
}

private val TodFilesShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

fun applyWindowStatusBarVisibility(window: Window, view: View, hideStatusBar: Boolean) {
    val controller = WindowCompat.getInsetsController(window, view)
    controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    // Some tablet firmware supplies a separate captionBar even with statusBars hidden.
    // Keep navigationBars out of this mask: the user only requested fullscreen at the top.
    val topBars = WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.captionBar()
    if (hideStatusBar) {
        val desiredCutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (window.attributes.layoutInDisplayCutoutMode != desiredCutout) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = desiredCutout
            }
        }
        controller.hide(topBars)
    } else {
        controller.show(topBars)
    }
}

/**
 * Reclaim top system-bar space in true fullscreen only. A vendor may continue
 * reporting a transparent caption inset after hiding the status bar.
 * Never suppress window controls in multi-window, or physical cutout/navigation insets.
 */
@Composable
fun Modifier.todFilesWindowInsets(hideStatusBar: Boolean): Modifier {
    val activity = LocalActivity.current as? ComponentActivity
    val multiWindow = remember(activity) { mutableStateOf(activity?.isInMultiWindowMode) }
    DisposableEffect(activity) {
        val listener = Consumer<MultiWindowModeChangedInfo> { info ->
            multiWindow.value = info.isInMultiWindowMode
        }
        activity?.addOnMultiWindowModeChangedListener(listener)
        multiWindow.value = activity?.isInMultiWindowMode
        onDispose { activity?.removeOnMultiWindowModeChangedListener(listener) }
    }

    if (shouldReclaimTopBars(hideStatusBar, multiWindow.value)) {
        // Protect real hardware/gesture insets first, then consume top bar
        // insets without padding, so descendant layouts cannot reintroduce the gap.
        return this.navigationBarsPadding()
            .displayCutoutPadding()
            .consumeWindowInsets(WindowInsets.statusBars.only(WindowInsetsSides.Top))
            .consumeWindowInsets(WindowInsets.captionBar.only(WindowInsetsSides.Top))
    }

    // Normal or multi-window: preserve the previous safe-area behavior.
    return this.then(if (hideStatusBar) Modifier else Modifier.statusBarsPadding())
        .windowInsetsPadding(WindowInsets.captionBar)
        .navigationBarsPadding()
        .displayCutoutPadding()
}

@Composable
fun TodFilesTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    hideStatusBar: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val bundle = resolveThemeBundle(themeMode, systemDark)
    val colorScheme = bundle.colorScheme
    val extended = bundle.extended
    val useDark = bundle.useDarkSystemBars

    val view = LocalView.current
    if (!view.isInEditMode) {
        // Do not reconfigure the decor and system bars on every unrelated recomposition.
        DisposableEffect(view, colorScheme.background, useDark, hideStatusBar) {
            val activity = view.context as? Activity
            val window = activity?.window
            if (window != null) {
                val bgArgb = colorScheme.background.toArgb()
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
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
                applyWindowStatusBarVisibility(window, view, hideStatusBar)
            }
            onDispose { }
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
