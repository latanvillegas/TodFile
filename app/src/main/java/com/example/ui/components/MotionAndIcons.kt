package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesMotion

/**
 * HyperOS-inspired silky spring press scale modifier for tactile fluidity.
 */
fun Modifier.hyperOsPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.955f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = TodFilesMotion.snappySpring(),
        label = "hyperOsScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Resolves a vivid, high-contrast glyph color when drawn on light or warm paper surfaces,
 * while preserving the original luminous AMOLED neon token untouched on dark themes.
 */
fun resolveReadableGlyphColor(raw: Color, isDarkSurface: Boolean): Color {
    if (isDarkSurface) return raw
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(
        android.graphics.Color.argb(
            255,
            (raw.red * 255f).toInt().coerceIn(0, 255),
            (raw.green * 255f).toInt().coerceIn(0, 255),
            (raw.blue * 255f).toInt().coerceIn(0, 255)
        ),
        hsv
    )
    if (hsv[1] < 0.15f) {
        hsv[2] = hsv[2].coerceAtMost(0.32f)
    } else {
        hsv[1] = hsv[1].coerceAtLeast(0.76f)
        hsv[2] = hsv[2].coerceAtMost(0.56f)
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * HyperOS continuous squircle icon badge with vivid saturated diagonal gradient
 * tint and crisp hairline rim — zero blur, razor-sharp on AMOLED, Light, and Paper themes.
 */
@Composable
fun HyperOsSquircleBadge(
    icon: ImageVector,
    color: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconFraction: Float = 0.54f,
    solidFill: Boolean = false
) {
    val ext = com.example.ui.theme.LocalTodFilesColors.current
    val glyphColor = resolveReadableGlyphColor(color, ext.isAmoledDark)
    val shape = RoundedCornerShape(size * 0.30f)
    val brush = when {
        solidFill -> Brush.linearGradient(
            colors = listOf(glyphColor, glyphColor.copy(alpha = 0.84f))
        )
        ext.isPaperTheme && !ext.isAmoledDark -> Brush.linearGradient(
            colors = listOf(
                Color(0xFFFFFCF6).copy(alpha = 0.82f),
                Color(0xFFFBF5E8).copy(alpha = 0.72f)
            )
        )
        else -> Brush.linearGradient(
            colors = listOf(glyphColor.copy(alpha = 0.20f), glyphColor.copy(alpha = 0.10f))
        )
    }
    val borderColor = when {
        solidFill -> Color.White.copy(alpha = 0.22f)
        ext.isPaperTheme && !ext.isAmoledDark -> glyphColor.copy(alpha = 0.44f)
        else -> glyphColor.copy(alpha = 0.30f)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(brush)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = shape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (solidFill) Color.White else glyphColor,
            modifier = Modifier.size(size * iconFraction)
        )
    }
}

/**
 * Spotify Encore-inspired animated 3-bar equalizer pulse.
 */
@Composable
fun EncoreEqualizerBars(
    color: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barHeight: Dp = 14.dp
) {
    val transition = rememberInfiniteTransition(label = "encoreEq")
    val b1 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq1"
    )
    val b2 by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq2"
    )
    val b3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(370, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq3"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = modifier.height(barHeight)
    ) {
        listOf(b1, b2, b3).forEach { frac ->
            val h = if (isPlaying) barHeight * frac else barHeight * 0.25f
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(h)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        }
    }
}

/**
 * 100% offline lightweight vibrant accent extractor for Spotify Encore album-art glow.
 */
fun extractVibrantAccent(bitmap: Bitmap?, fallback: Color = TodFilesColors.EncoreTeal): Color {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return fallback
    return runCatching {
        val stepX = (bitmap.width / 12).coerceAtLeast(1)
        val stepY = (bitmap.height / 12).coerceAtLeast(1)
        var bestColor = fallback
        var bestScore = -1f
        val hsv = FloatArray(3)
        var x = 0
        while (x < bitmap.width) {
            var y = 0
            while (y < bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                android.graphics.Color.colorToHSV(pixel, hsv)
                val sat = hsv[1]
                val value = hsv[2]
                // Favor bright, vivid hues that pop beautifully on pure AMOLED black
                if (value > 0.30f && sat > 0.25f) {
                    val score = sat * 0.7f + value * 0.3f
                    if (score > bestScore) {
                        bestScore = score
                        hsv[2] = value.coerceIn(0.68f, 0.96f)
                        hsv[1] = sat.coerceIn(0.55f, 0.95f)
                        bestColor = Color(android.graphics.Color.HSVToColor(hsv))
                    }
                }
                y += stepY
            }
            x += stepX
        }
        bestColor
    }.getOrDefault(fallback)
}
