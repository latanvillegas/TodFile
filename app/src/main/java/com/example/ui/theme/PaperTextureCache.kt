package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import com.example.core.fs.ThemeMode
import kotlin.math.abs
import kotlin.random.Random

/**
 * Bounded procedural tileable 128x128 paper texture generator using BitmapShader(TileMode.REPEAT).
 * - Keeps at most 2 textures in memory (evicted automatically on theme switch or onTrimMemory).
 * - Returns null on SYSTEM, LIGHT, and DARK_AMOLED (zero GPU/CPU overhead on existing themes).
 * - Drawn strictly beneath UI chrome/backgrounds, never over photos, album art, thumbnails, docs, or video.
 */
object PaperTextureCache {
    private const val TILE_SIZE = 128
    private const val MAX_CACHED_TEXTURES = 2

    private val cache = object : LruCache<ThemeMode, BitmapShader>(MAX_CACHED_TEXTURES) {}
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    fun shaderFor(mode: ThemeMode): BitmapShader? {
        if (!mode.isPaperTheme) return null
        cache.get(mode)?.let { return it }
        val bitmap = generateTileBitmap(mode)
        val shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        cache.put(mode, shader)
        return shader
    }

    fun clear() {
        cache.evictAll()
        paint.shader = null
    }

    private fun generateTileBitmap(mode: ThemeMode): Bitmap {
        val pixels = IntArray(TILE_SIZE * TILE_SIZE)
        val rng = Random(mode.name.hashCode() * 31 + 17)

        val grainAmp: Int
        val fiberCount: Int
        val fleckCount: Int
        val laidLines: Boolean
        val darkTone: Boolean
        val warmTint: Int

        when (mode) {
            ThemeMode.PAPER_SEPIA -> { grainAmp = 9; fiberCount = 65; fleckCount = 120; laidLines = false; darkTone = false; warmTint = 0x004B3014 }
            ThemeMode.PAPER_BOOK -> { grainAmp = 6; fiberCount = 45; fleckCount = 55; laidLines = false; darkTone = false; warmTint = 0x003D3222 }
            ThemeMode.PAPER_KRAFT -> { grainAmp = 14; fiberCount = 140; fleckCount = 220; laidLines = false; darkTone = false; warmTint = 0x004E2F12 }
            ThemeMode.PAPER_LAID -> { grainAmp = 6; fiberCount = 40; fleckCount = 45; laidLines = true; darkTone = false; warmTint = 0x002B3440 }
            ThemeMode.PAPER_CHARCOAL -> { grainAmp = 9; fiberCount = 50; fleckCount = 80; laidLines = false; darkTone = true; warmTint = 0x00E8DFD1 }
            ThemeMode.PAPER_IVORY -> { grainAmp = 5; fiberCount = 36; fleckCount = 40; laidLines = false; darkTone = false; warmTint = 0x005C4F32 }
            ThemeMode.PAPER_MINERAL -> { grainAmp = 8; fiberCount = 30; fleckCount = 140; laidLines = false; darkTone = false; warmTint = 0x00353A3C }
            ThemeMode.PAPER_RECYCLED -> { grainAmp = 12; fiberCount = 110; fleckCount = 260; laidLines = false; darkTone = false; warmTint = 0x003B3424 }
            else -> { grainAmp = 0; fiberCount = 0; fleckCount = 0; laidLines = false; darkTone = false; warmTint = 0 }
        }

        // Low-frequency seamless mottling + micrograin (transparent overlay blended over theme background)
        for (y in 0 until TILE_SIZE) {
            val rowWave = kotlin.math.sin(y * 2.0 * Math.PI / TILE_SIZE)
            val laidRow = laidLines && (y % 4 == 0)
            for (x in 0 until TILE_SIZE) {
                val colWave = kotlin.math.cos(x * 2.0 * Math.PI / TILE_SIZE)
                val chainCol = laidLines && (x % 32 == 0)
                val mottle = ((rowWave * colWave + 1.0) * 2.5).toInt()
                val noise = rng.nextInt(grainAmp + 1)
                var alpha = (noise + mottle).coerceIn(0, 26)
                if (laidRow) alpha = (alpha + 8).coerceAtMost(32)
                if (chainCol) alpha = (alpha + 6).coerceAtMost(34)
                val rgb = if (darkTone && rng.nextBoolean()) 0x00FFFFFF else warmTint
                pixels[y * TILE_SIZE + x] = (alpha shl 24) or rgb
            }
        }

        // Organic short fibers wrapping seamlessly across tile edges
        for (i in 0 until fiberCount) {
            val sx = rng.nextInt(TILE_SIZE)
            val sy = rng.nextInt(TILE_SIZE)
            val len = 3 + rng.nextInt(7)
            val dx = if (rng.nextBoolean()) 1 else -1
            val dy = rng.nextInt(3) - 1
            val alpha = (7 + rng.nextInt(13)).coerceIn(0, 24)
            val rgb = if (darkTone) 0x00E8DFD1 else warmTint
            val color = (alpha shl 24) or rgb
            var cx = sx
            var cy = sy
            for (step in 0 until len) {
                val idx = ((cy % TILE_SIZE + TILE_SIZE) % TILE_SIZE) * TILE_SIZE +
                    ((cx % TILE_SIZE + TILE_SIZE) % TILE_SIZE)
                val existingA = (pixels[idx] ushr 24) and 0xFF
                if (alpha > existingA) pixels[idx] = color
                if (step % 2 == 0) cx += dx else cy += dy
            }
        }

        // Subtle recycled / mineral flecks
        for (i in 0 until fleckCount) {
            val fx = rng.nextInt(TILE_SIZE)
            val fy = rng.nextInt(TILE_SIZE)
            val alpha = (10 + rng.nextInt(if (mode == ThemeMode.PAPER_RECYCLED) 20 else 12)).coerceIn(0, 32)
            val rgb = if (darkTone) {
                if (rng.nextInt(3) == 0) 0x00C89B62 else 0x00E8DFD1
            } else {
                if (abs(rng.nextInt()) % 5 == 0) 0x007C6A50 else warmTint
            }
            val idx = fy * TILE_SIZE + fx
            val existingA = (pixels[idx] ushr 24) and 0xFF
            if (alpha > existingA) pixels[idx] = (alpha shl 24) or rgb
        }

        val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
        return bitmap
    }

    internal fun drawOn(canvas: android.graphics.Canvas, width: Float, height: Float, shader: BitmapShader) {
        paint.shader = shader
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

/**
 * Applies the procedural tiled paper grain beneath content only when a paper theme is active.
 * Completely no-op on SYSTEM, LIGHT, and DARK_AMOLED.
 */
@Composable
fun Modifier.paperSurface(themeMode: ThemeMode = LocalTodFilesColors.current.themeMode): Modifier {
    if (!themeMode.isPaperTheme) return this
    val shader = remember(themeMode) { PaperTextureCache.shaderFor(themeMode) } ?: return this
    return this.drawBehind {
        PaperTextureCache.drawOn(drawContext.canvas.nativeCanvas, size.width, size.height, shader)
    }
}
