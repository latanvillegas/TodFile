package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.core.fs.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private data class PaperSpec(
    val material: PaperGrain.Material,
    val sheet: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val edge: Color,
)

// Existing ThemeMode and TodFilesColors remain the sole persistent identity / palette.
private fun paperSpec(mode: ThemeMode): PaperSpec? = with(TodFilesColors) {
    when (mode) {
        ThemeMode.PAPER_SEPIA -> PaperSpec(PaperGrain.Material.SEPIA, PaperSepiaBg, PaperSepiaSurface, PaperSepiaInk, PaperSepiaMuted, PaperSepiaAccent, PaperSepiaBorder)
        ThemeMode.PAPER_BOOK -> PaperSpec(PaperGrain.Material.BOOK, PaperBookBg, PaperBookSurface, PaperBookInk, PaperBookMuted, PaperBookAccent, PaperBookBorder)
        ThemeMode.PAPER_KRAFT -> PaperSpec(PaperGrain.Material.KRAFT, PaperKraftBg, PaperKraftSurface, PaperKraftInk, PaperKraftMuted, PaperKraftAccent, PaperKraftBorder)
        ThemeMode.PAPER_LAID -> PaperSpec(PaperGrain.Material.LAID, PaperLaidBg, PaperLaidSurface, PaperLaidInk, PaperLaidMuted, PaperLaidAccent, PaperLaidBorder)
        ThemeMode.PAPER_CHARCOAL -> PaperSpec(PaperGrain.Material.CHARCOAL, PaperCharcoalBg, PaperCharcoalSurface, PaperCharcoalInk, PaperCharcoalMuted, PaperCharcoalAccent, PaperCharcoalBorder)
        ThemeMode.PAPER_IVORY -> PaperSpec(PaperGrain.Material.IVORY, PaperIvoryBg, PaperIvorySurface, PaperIvoryInk, PaperIvoryMuted, PaperIvoryAccent, PaperIvoryBorder)
        ThemeMode.PAPER_MINERAL -> PaperSpec(PaperGrain.Material.MINERAL, PaperMineralBg, PaperMineralSurface, PaperMineralInk, PaperMineralMuted, PaperMineralAccent, PaperMineralBorder)
        ThemeMode.PAPER_RECYCLED -> PaperSpec(PaperGrain.Material.RECYCLED, PaperRecycledBg, PaperRecycledSurface, PaperRecycledInk, PaperRecycledMuted, PaperRecycledAccent, PaperRecycledBorder)
        else -> null
    }
}

internal enum class PaperSurfaceKind(val side: Int, val variant: Int) {
    SHEET(1024, 0), CARD(512, 1), SWATCH(256, 2)
}

/** Byte-bounded bitmap ownership. No shared mutable Paint or BitmapShader. */
object PaperTextureCache {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private data class Key(val mode: ThemeMode, val surface: PaperSurfaceKind, val side: Int)
    private val guard = Any()
    private val generation = Mutex()
    private var epoch = 0L
    private var lowRam = false
    private val cache = object : LruCache<Key, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }

    private fun resolveSide(surface: PaperSurfaceKind, isLowRam: Boolean): Int =
        if (!isLowRam) surface.side else when (surface) {
            PaperSurfaceKind.SHEET -> 768
            PaperSurfaceKind.CARD -> 384
            PaperSurfaceKind.SWATCH -> 192
        }

    fun configureForMemory(isLowRam: Boolean) = synchronized(guard) {
        lowRam = isLowRam
        epoch++
        cache.evictAll()
        cache.resize(if (isLowRam) MAX_BYTES / 2 else MAX_BYTES)
    }

    fun clear() = synchronized(guard) {
        epoch++
        cache.evictAll()
        // Active draw nodes may still own their bitmaps. Never call recycle().
    }

    internal fun peek(mode: ThemeMode, surface: PaperSurfaceKind): Bitmap? = synchronized(guard) {
        cache.get(Key(mode, surface, resolveSide(surface, lowRam)))
    }

    internal suspend fun bitmapFor(mode: ThemeMode, surface: PaperSurfaceKind): Bitmap? {
        val spec = paperSpec(mode) ?: return null
        return withContext(Dispatchers.Default) {
            generation.withLock {
                val (key, startEpoch) = synchronized(guard) {
                    Key(mode, surface, resolveSide(surface, lowRam)) to epoch
                }
                synchronized(guard) { cache.get(key) }?.let { return@withLock it }
                val context = coroutineContext
                val base = if (surface == PaperSurfaceKind.CARD) spec.card else spec.sheet
                try {
                    val pixels = PaperGrain.render(
                        spec.material,
                        key.side,
                        base.toArgb(),
                        surface.variant,
                        surface == PaperSurfaceKind.CARD
                    ) { context.ensureActive() }
                    context.ensureActive()
                    val bitmap = Bitmap.createBitmap(pixels, key.side, key.side, Bitmap.Config.ARGB_8888)
                    context.ensureActive()
                    synchronized(guard) { if (epoch == startEpoch) cache.put(key, bitmap) }
                    bitmap
                } catch (_: OutOfMemoryError) {
                    clear()
                    null
                }
            }
        }
    }
}

@Composable
private fun rememberPaperBitmap(mode: ThemeMode, surface: PaperSurfaceKind): Bitmap? {
    val state = remember(mode, surface) { mutableStateOf(PaperTextureCache.peek(mode, surface)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(mode, surface, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                if (state.value == null) {
                    state.value = PaperTextureCache.peek(mode, surface)
                        ?: PaperTextureCache.bitmapFor(mode, surface)
                }
                awaitCancellation()
            } finally {
                state.value = null
            }
        }
    }
    return state.value
}

/**
 * Maps synthesized paper grain at exact 1:1 native device pixels (zero bilinear upscaling blur),
 * with optional editorial spine crease and natural sheet-edge patina.
 */
private fun Modifier.paperGrain(
    bitmap: Bitmap?,
    offsetKey: Int,
    bookBinding: Boolean = false,
    sheetPatina: Color? = null
): Modifier = if (bitmap == null && !bookBinding && sheetPatina == null) this else drawWithCache {
    val paint = bitmap?.let {
        val fx = ((offsetKey and 0x7fff) % it.width).toFloat()
        val fy = (((offsetKey ushr 15) and 0x7fff) % it.height).toFloat()
        val matrix = Matrix().apply {
            // Exact 1:1 texel-to-pixel mapping preserves 100% crispness of fibers, pores & laid wires.
            setTranslate(-fx, -fy)
        }
        Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            shader = BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(matrix)
            }
        }
    }
    val foldWidth = 24.dp.toPx().coerceAtMost(size.width / 8f)
    val binding = if (bookBinding && foldWidth > 0f) Brush.horizontalGradient(
        listOf(
            Color(0xFF6B5B44).copy(alpha = 0.14f),
            Color.White.copy(alpha = 0.06f),
            Color.Transparent
        ),
        endX = foldWidth
    ) else null

    val topGlow = if (sheetPatina != null && size.width > 0f && size.height > 0f) {
        Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.055f), Color.Transparent),
            center = Offset(size.width * 0.22f, size.height * 0.08f),
            radius = maxOf(size.width, size.height) * 0.72f
        )
    } else null

    val bottomVignette = if (sheetPatina != null && size.height > 0f) {
        Brush.verticalGradient(
            colors = listOf(Color.Transparent, sheetPatina),
            startY = size.height * 0.58f,
            endY = size.height
        )
    } else null

    onDrawBehind {
        paint?.let { p ->
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, p) }
        }
        topGlow?.let { drawRect(it) }
        bottomVignette?.let { drawRect(it) }
        binding?.let { drawRect(it, size = Size(foldWidth, size.height)) }
    }
}

@Composable
fun Modifier.paperSheetBackground(themeMode: ThemeMode = LocalTodFilesColors.current.themeMode): Modifier {
    if (!themeMode.isPaperTheme) return this
    val spec = remember(themeMode) { paperSpec(themeMode) }
    val bitmap = rememberPaperBitmap(themeMode, PaperSurfaceKind.SHEET)
    val patina = remember(themeMode, spec) {
        when (themeMode) {
            ThemeMode.PAPER_SEPIA, ThemeMode.PAPER_KRAFT -> spec?.ink?.copy(alpha = 0.075f)
            ThemeMode.PAPER_CHARCOAL -> Color.Black.copy(alpha = 0.18f)
            else -> spec?.ink?.copy(alpha = 0.045f)
        }
    }
    val layer = remember(bitmap, themeMode, patina) {
        Modifier.paperGrain(
            bitmap = bitmap,
            offsetKey = 0,
            bookBinding = themeMode == ThemeMode.PAPER_BOOK,
            sheetPatina = patina
        )
    }
    return then(layer)
}

/** Preserve existing root call sites, including audio chrome (not artwork). */
@Composable
fun Modifier.paperSurface(themeMode: ThemeMode = LocalTodFilesColors.current.themeMode): Modifier =
    paperSheetBackground(themeMode)

/**
 * Authentic 300gsm die-cut cardstock tile: warm tinted contact shadow (never grey plastic shadow),
 * crisp 1:1 independent fiber grain, warm guillotine-cut top highlight, and dense bottom cut edge.
 */
@Composable
fun Modifier.paperCardSurface(cornerRadius: Dp, stableKey: String): Modifier {
    val mode = LocalTodFilesColors.current.themeMode
    val spec = remember(mode) { paperSpec(mode) } ?: return this
    val bitmap = rememberPaperBitmap(mode, PaperSurfaceKind.CARD)
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val edge = remember(mode, spec) {
        if (mode.isDarkPalette) {
            Brush.verticalGradient(
                listOf(
                    spec.accent.copy(alpha = 0.34f),
                    spec.edge.copy(alpha = 0.72f),
                    Color(0xFF090807)
                )
            )
        } else {
            val topBevel = lerp(spec.card, Color(0xFFFFFDF8), 0.42f)
            val midCut = spec.edge.copy(alpha = 0.80f)
            val bottomCut = lerp(spec.edge, spec.ink, 0.24f)
            Brush.verticalGradient(listOf(topBevel, midCut, bottomCut))
        }
    }
    val shadowTint = remember(mode, spec) {
        if (mode.isDarkPalette) Color.Black else lerp(spec.ink, spec.edge, 0.25f)
    }
    val surface = remember(mode, shape, bitmap, stableKey, edge, shadowTint) {
        Modifier
            .shadow(
                elevation = 2.5.dp,
                shape = shape,
                clip = true,
                ambientColor = shadowTint.copy(alpha = if (mode.isDarkPalette) 0.85f else 0.52f),
                spotColor = shadowTint.copy(alpha = if (mode.isDarkPalette) 0.92f else 0.70f)
            )
            .background(spec.card)
            .paperGrain(bitmap, stableKey.hashCode() * 0x45d9f3b)
            .border(1.dp, edge, shape)
    }
    return then(surface)
}

/**
 * Letterpress debossed paper inset (sello prensado en bajo relieve):
 * replaces bright digital white icon boxes with a recessed stamp of the same cardstock,
 * carrying continuous paper fibers, a soft top-inner recess shadow, and a warm bottom lip.
 */
@Composable
fun Modifier.paperDebossedInset(cornerRadius: Dp, stableKey: String): Modifier {
    val mode = LocalTodFilesColors.current.themeMode
    val spec = remember(mode) { paperSpec(mode) } ?: return this
    val bitmap = rememberPaperBitmap(mode, PaperSurfaceKind.CARD)
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val recessedFill = remember(mode, spec) {
        if (mode.isDarkPalette) {
            lerp(spec.card, spec.sheet, 0.58f)
        } else {
            lerp(spec.card, spec.sheet, 0.46f)
        }
    }
    val recessedRim = remember(mode, spec) {
        if (mode.isDarkPalette) {
            Brush.verticalGradient(
                listOf(
                    Color(0xFF080706),
                    spec.edge.copy(alpha = 0.52f),
                    spec.accent.copy(alpha = 0.24f)
                )
            )
        } else {
            val topShadowRim = lerp(spec.edge, spec.ink, 0.26f)
            val sideRim = spec.edge.copy(alpha = 0.58f)
            val bottomHighlightLip = lerp(spec.card, Color(0xFFFFFDF8), 0.48f)
            Brush.verticalGradient(listOf(topShadowRim, sideRim, bottomHighlightLip))
        }
    }
    val innerShadowColor = remember(mode, spec) {
        if (mode.isDarkPalette) Color.Black.copy(alpha = 0.42f) else spec.ink.copy(alpha = 0.10f)
    }
    val insetMod = remember(mode, shape, bitmap, stableKey, recessedFill, recessedRim, innerShadowColor) {
        Modifier
            .clip(shape)
            .background(recessedFill)
            .paperGrain(bitmap, (stableKey.hashCode() xor 0x27d4eb2d) * 0x165667b1)
            .drawWithCache {
                val shadowDepth = 5.dp.toPx().coerceAtMost(size.height * 0.25f)
                val innerTopShadow = Brush.verticalGradient(
                    colors = listOf(innerShadowColor, Color.Transparent),
                    startY = 0f,
                    endY = shadowDepth
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(innerTopShadow, size = Size(size.width, shadowDepth))
                }
            }
            .border(1.dp, recessedRim, shape)
    }
    return then(insetMod)
}

/**
 * Simulates matte lithographic/archival ink absorbed into physical paper grain:
 * renders the icon into a hardware offscreen layer and blends ~17% of the real paper fibers
 * strictly inside the opaque icon strokes via SRC_ATOP (zero bleed outside the icon silhouette).
 */
@Composable
fun Modifier.paperMatteIconLayer(mode: ThemeMode = LocalTodFilesColors.current.themeMode): Modifier {
    if (!mode.isPaperTheme) return this
    val bitmap = rememberPaperBitmap(mode, PaperSurfaceKind.CARD) ?: return this
    val grainAlpha = if (mode.isDarkPalette) 30 else 44
    val layerAlpha = if (mode.isDarkPalette) 0.95f else 0.93f
    return this
        .graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            alpha = layerAlpha
        }
        .drawWithCache {
            val shaderPaint = Paint().apply {
                isAntiAlias = false
                isFilterBitmap = false
                alpha = grainAlpha
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
            onDrawWithContent {
                drawContent()
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                }
            }
        }
}

@Composable
fun PaperThemeSwatchOptionRow(
    mode: ThemeMode,
    label: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val spec = remember(mode) { requireNotNull(paperSpec(mode)) }
    val bitmap = rememberPaperBitmap(mode, PaperSurfaceKind.SWATCH)
    val shape = remember { RoundedCornerShape(10.dp) }
    val borderBrush = remember(mode, spec, selected) {
        if (selected) {
            Brush.verticalGradient(listOf(spec.accent, spec.accent))
        } else if (mode.isDarkPalette) {
            Brush.verticalGradient(listOf(spec.accent.copy(alpha = 0.36f), spec.edge))
        } else {
            Brush.verticalGradient(
                listOf(
                    lerp(spec.sheet, Color(0xFFFFFDF8), 0.34f),
                    lerp(spec.edge, spec.ink, 0.18f)
                )
            )
        }
    }
    val shadowTint = remember(mode, spec) {
        if (mode.isDarkPalette) Color.Black else spec.ink
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.5.dp)
            .heightIn(min = 50.dp)
            .shadow(
                elevation = 1.5.dp,
                shape = shape,
                clip = true,
                ambientColor = shadowTint.copy(alpha = 0.38f),
                spotColor = shadowTint.copy(alpha = 0.52f)
            )
            .background(spec.sheet)
            .paperGrain(bitmap, 0x31271421, bookBinding = mode == ThemeMode.PAPER_BOOK)
            .border(if (selected) 2.dp else 1.dp, borderBrush, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = if (mode.isDarkPalette) spec.accent else spec.ink,
                unselectedColor = spec.muted
            )
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(spec.card)
                .border(1.dp, spec.edge, CircleShape)
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(spec.accent)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = spec.ink,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
    }
}
