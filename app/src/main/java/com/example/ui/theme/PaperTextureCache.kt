package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.random.Random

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
            // A single producer prevents duplicate work and bounds temporary arrays.
            generation.withLock {
                val (key, startEpoch) = synchronized(guard) {
                    Key(mode, surface, resolveSide(surface, lowRam)) to epoch
                }
                synchronized(guard) { cache.get(key) }?.let { return@withLock it }
                val context = coroutineContext
                val base = if (surface == PaperSurfaceKind.CARD) spec.card else spec.sheet
                try {
                    val pixels = PaperGrain.render(spec.material, key.side, base.toArgb(), surface.variant,
                        surface == PaperSurfaceKind.CARD) { context.ensureActive() }
                    context.ensureActive()
                    val bitmap = Bitmap.createBitmap(pixels, key.side, key.side, Bitmap.Config.ARGB_8888)
                    context.ensureActive()
                    synchronized(guard) { if (epoch == startEpoch) cache.put(key, bitmap) }
                    bitmap
                } catch (_: OutOfMemoryError) {
                    clear()
                    null // readable solid theme fallback
                }
            }
        }
    }
}

@Composable
private fun rememberPaperBitmap(mode: ThemeMode, surface: PaperSurfaceKind): Bitmap? {
    // Keyed state + synchronous cache peek avoids stale textures and 1-frame solid flashes.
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
                // Release UI bitmap reference when stopped so onTrimMemory can reclaim RAM in background.
                state.value = null
            }
        }
    }
    return state.value
}

private fun Modifier.paperGrain(bitmap: Bitmap?, offsetKey: Int, bookBinding: Boolean = false): Modifier =
    if (bitmap == null && !bookBinding) this else drawWithCache {
        val paint = bitmap?.let {
            // PaperGrain is periodic on a seamless torus; keep uniform physical DPI across tablet viewports and cards.
            val scale = (density * 0.68f).coerceIn(0.75f, 1.45f)
            val fx = (offsetKey and 0xffff) % it.width
            val fy = ((offsetKey ushr 16) and 0xffff) % it.height
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(-fx * scale, -fy * scale)
            }
            Paint(Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(matrix) }
            }
        }
        val foldWidth = 22.dp.toPx().coerceAtMost(size.width / 8f)
        val binding = if (bookBinding && foldWidth > 0f) Brush.horizontalGradient(
            listOf(Color(0xFF75654D).copy(alpha = .12f), Color.White.copy(alpha = .07f), Color.Transparent),
            endX = foldWidth
        ) else null
        onDrawBehind {
            paint?.let { p -> drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, p) } }
            // Binding is placed once per sheet, never baked into the repeating texture.
            binding?.let { drawRect(it, size = Size(foldWidth, size.height)) }
        }
    }

@Composable
fun Modifier.paperSheetBackground(themeMode: ThemeMode = LocalTodFilesColors.current.themeMode): Modifier {
    if (!themeMode.isPaperTheme) return this
    val bitmap = rememberPaperBitmap(themeMode, PaperSurfaceKind.SHEET)
    val layer = remember(bitmap, themeMode) {
        Modifier.paperGrain(bitmap, 0, themeMode == ThemeMode.PAPER_BOOK)
    }
    return then(layer)
}

/** Preserve existing root call sites, including audio chrome (not artwork). */
@Composable
fun Modifier.paperSurface(themeMode: ThemeMode = LocalTodFilesColors.current.themeMode): Modifier =
    paperSheetBackground(themeMode)

/** Native soft contact shadow, independent grain and a directional cut edge. */
@Composable
fun Modifier.paperCardSurface(cornerRadius: Dp, stableKey: String): Modifier {
    val mode = LocalTodFilesColors.current.themeMode
    val spec = remember(mode) { paperSpec(mode) } ?: return this
    val bitmap = rememberPaperBitmap(mode, PaperSurfaceKind.CARD)
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val edge = remember(mode) {
        Brush.verticalGradient(listOf(
            Color.White.copy(alpha = if (mode.isDarkPalette) .15f else .72f),
            spec.edge.copy(alpha = .65f),
            if (mode.isDarkPalette) Color(0xFF0A0A09) else spec.edge
        ))
    }
    val surface = remember(mode, shape, bitmap, stableKey, edge) {
        Modifier.shadow(2.dp, shape, clip = true)
            .background(spec.card)
            .paperGrain(bitmap, stableKey.hashCode() * 0x45d9f3b)
            .border(1.dp, edge, shape)
    }
    return then(surface)
}

/** Preserve vivid category icon hues; only modulate coverage, without an offscreen filter. */
fun Modifier.paperMatteIconLayer(mode: ThemeMode): Modifier = if (!mode.isPaperTheme) this else graphicsLayer {
    alpha = .94f
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

@Composable
fun PaperThemeSwatchOptionRow(mode: ThemeMode, label: String, selected: Boolean, onSelect: () -> Unit) {
    val spec = remember(mode) { requireNotNull(paperSpec(mode)) }
    val bitmap = rememberPaperBitmap(mode, PaperSurfaceKind.SWATCH)
    val shape = remember(mode) {
        // Cached deterministic torn edge, non-repeating; adaptive width and font height.
        GenericShape { size, _ ->
            val random = Random(mode.name.hashCode())
            val count = (size.width / 12f).toInt().coerceIn(8, 64)
            val depth = (size.height * .055f).coerceAtMost(5f)
            moveTo(0f, depth)
            for (i in 1..count) lineTo(size.width * i / count, random.nextFloat() * depth)
            lineTo(size.width, size.height - depth)
            for (i in count - 1 downTo 0) lineTo(size.width * i / count, size.height - random.nextFloat() * depth)
            close()
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .heightIn(min = 52.dp)
            .shadow(2.dp, shape, clip = true)
            .background(spec.sheet)
            .paperGrain(bitmap, 0x31271421, mode == ThemeMode.PAPER_BOOK)
            .border(if (selected) 2.dp else 1.dp, if (selected) spec.accent else spec.edge, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(
            selectedColor = spec.ink, unselectedColor = spec.muted))
        Text(label, color = spec.ink, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(spec.card)
                    .border(1.dp, spec.edge, CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(spec.accent)
            )
        }
    }
}
