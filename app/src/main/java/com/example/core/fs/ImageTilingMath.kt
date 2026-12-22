package com.example.core.fs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure Kotlin representation of all 8 EXIF orientation transforms (matching ExifInterface constants).
 * Kept free of Android framework dependencies so coordinate mapping is directly JVM unit-testable.
 */
enum class ExifTransform(
    val rotationDegrees: Int,
    val flipHorizontal: Boolean,
    val swapsDimensions: Boolean
) {
    NORMAL(0, false, false),
    FLIP_HORIZONTAL(0, true, false),
    ROTATE_180(180, false, false),
    FLIP_VERTICAL(180, true, false),
    TRANSPOSE(270, true, true),
    ROTATE_90(90, false, true),
    TRANSVERSE(90, true, true),
    ROTATE_270(270, false, true);

    companion object {
        // Matches android.media.ExifInterface ORIENTATION_* tag values (1..8).
        fun fromExifTag(tag: Int): ExifTransform = when (tag) {
            2 -> FLIP_HORIZONTAL
            3 -> ROTATE_180
            4 -> FLIP_VERTICAL
            5 -> TRANSPOSE
            6 -> ROTATE_90
            7 -> TRANSVERSE
            8 -> ROTATE_270
            else -> NORMAL
        }
    }
}

data class IntRectBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

data class TileKey(
    val col: Int,
    val row: Int,
    val sampleSize: Int
)

data class TileRequest(
    val key: TileKey,
    val sourceRect: IntRectBox,
    val displayRect: IntRectBox,
    val priorityDistance: Float
)

object ImageTilingMath {

    /**
     * Returns the oriented display dimensions of an image after applying [transform].
     */
    fun sourceToDisplaySize(srcW: Int, srcH: Int, transform: ExifTransform): Pair<Int, Int> {
        val w = srcW.coerceAtLeast(0)
        val h = srcH.coerceAtLeast(0)
        return if (transform.swapsDimensions) h to w else w to h
    }

    /**
     * Maps a normalized pixel point from oriented display space into raw encoded source space.
     * Forward transform used when drawing a raw bitmap is:
     *   1) Optional horizontal flip around center (x -> 1 - x)
     *   2) Clockwise rotation by rotationDegrees
     * So inverse (display -> source) applies inverse rotation first, then optional horizontal flip.
     */
    private fun mapDisplayPointToSource(
        dx: Int,
        dy: Int,
        dispW: Int,
        dispH: Int,
        srcW: Int,
        srcH: Int,
        transform: ExifTransform
    ): Pair<Int, Int> {
        // Inverse rotation maps (dispW, dispH) -> (srcW, srcH) before horizontal un-flip.
        val (rx, ry) = when (transform.rotationDegrees) {
            90 -> dy to (dispW - dx)
            180 -> (dispW - dx) to (dispH - dy)
            270 -> (dispH - dy) to dx
            else -> dx to dy
        }
        val sx = if (transform.flipHorizontal) (srcW - rx) else rx
        return sx.coerceIn(0, srcW) to ry.coerceIn(0, srcH)
    }

    /**
     * Converts a rectangle in oriented display coordinates into the matching raw source rectangle
     * for [android.graphics.BitmapRegionDecoder.decodeRegion].
     */
    fun displayToSourceRect(
        displayRect: IntRectBox,
        srcW: Int,
        srcH: Int,
        transform: ExifTransform
    ): IntRectBox {
        val (dispW, dispH) = sourceToDisplaySize(srcW, srcH, transform)
        if (srcW <= 0 || srcH <= 0 || dispW <= 0 || dispH <= 0) {
            return IntRectBox(0, 0, 0, 0)
        }
        val dLeft = displayRect.left.coerceIn(0, dispW)
        val dTop = displayRect.top.coerceIn(0, dispH)
        val dRight = displayRect.right.coerceIn(0, dispW)
        val dBottom = displayRect.bottom.coerceIn(0, dispH)
        if (dRight <= dLeft || dBottom <= dTop) return IntRectBox(0, 0, 0, 0)

        val p1 = mapDisplayPointToSource(dLeft, dTop, dispW, dispH, srcW, srcH, transform)
        val p2 = mapDisplayPointToSource(dRight, dBottom, dispW, dispH, srcW, srcH, transform)
        val left = minOf(p1.first, p2.first)
        val right = maxOf(p1.first, p2.first)
        val top = minOf(p1.second, p2.second)
        val bottom = maxOf(p1.second, p2.second)
        return IntRectBox(left, top, right, bottom)
    }

    /**
     * Picks a power-of-2 BitmapFactory inSampleSize matched to the current screen-to-source ratio
     * so tiles stay sharp without decoding unnecessary pixels.
     */
    fun computeSampleSizeForScale(screenPixelsPerDisplayPixel: Float): Int {
        if (screenPixelsPerDisplayPixel <= 0f || screenPixelsPerDisplayPixel.isNaN()) return 1
        var sample = 1
        while ((screenPixelsPerDisplayPixel * sample) < 0.5f && sample < 32) {
            sample *= 2
        }
        return sample
    }

    /**
     * Computes adaptive maximum zoom based on original image dimensions, viewport size, and density,
     * allowing users to inspect at least 1:1 original pixels on high-resolution photos.
     */
    fun computeAdaptiveMaxZoom(
        dispW: Int,
        dispH: Int,
        viewW: Int,
        viewH: Int,
        density: Float
    ): Float {
        if (dispW <= 0 || dispH <= 0 || viewW <= 0 || viewH <= 0) return 4f
        val fitScale = minOf(viewW.toFloat() / dispW.toFloat(), viewH.toFloat() / dispH.toFloat())
        if (fitScale <= 0f) return 4f
        // Fit-to-screen zoom = 1f; native 1:1 pixel inspection = 1 / fitScale.
        val nativePixelZoom = 1f / fitScale
        val targetMax = max(4f, nativePixelZoom * density.coerceIn(1f, 2f).coerceAtMost(1.5f))
        return targetMax.coerceIn(4f, 12f)
    }

    /**
     * Clamps pan translation (in pixels around center) so zoomed images never reveal empty borders.
     */
    fun clampPanOffset(
        panX: Float,
        panY: Float,
        scale: Float,
        fitContentW: Float,
        fitContentH: Float,
        viewW: Float,
        viewH: Float
    ): Pair<Float, Float> {
        val scaledW = fitContentW * scale
        val scaledH = fitContentH * scale
        val maxX = ((scaledW - viewW) / 2f).coerceAtLeast(0f)
        val maxY = ((scaledH - viewH) / 2f).coerceAtLeast(0f)
        return panX.coerceIn(-maxX, maxX) to panY.coerceIn(-maxY, maxY)
    }

    /**
     * Plans visible display-space tiles for the current viewport and orders them by distance from
     * the viewport center so the focal region always decodes first.
     */
    fun planVisibleTiles(
        srcW: Int,
        srcH: Int,
        transform: ExifTransform,
        visibleDisplayRect: IntRectBox,
        sampleSize: Int,
        baseTilePx: Int = 512,
        maxTiles: Int = 24
    ): List<TileRequest> {
        val (dispW, dispH) = sourceToDisplaySize(srcW, srcH, transform)
        if (dispW <= 0 || dispH <= 0 || visibleDisplayRect.isEmpty || sampleSize <= 0) {
            return emptyList()
        }
        val tileDisplaySpan = (baseTilePx.coerceAtLeast(128) * sampleSize).coerceAtLeast(128)
        val clampedLeft = visibleDisplayRect.left.coerceIn(0, dispW)
        val clampedTop = visibleDisplayRect.top.coerceIn(0, dispH)
        val clampedRight = visibleDisplayRect.right.coerceIn(0, dispW)
        val clampedBottom = visibleDisplayRect.bottom.coerceIn(0, dispH)
        if (clampedRight <= clampedLeft || clampedBottom <= clampedTop) return emptyList()

        val startCol = floor(clampedLeft.toDouble() / tileDisplaySpan).toInt().coerceAtLeast(0)
        val endCol = ceil(clampedRight.toDouble() / tileDisplaySpan).toInt()
        val startRow = floor(clampedTop.toDouble() / tileDisplaySpan).toInt().coerceAtLeast(0)
        val endRow = ceil(clampedBottom.toDouble() / tileDisplaySpan).toInt()

        val centerX = (clampedLeft + clampedRight) / 2f
        val centerY = (clampedTop + clampedBottom) / 2f

        val result = ArrayList<TileRequest>()
        for (row in startRow until endRow) {
            val dTop = row * tileDisplaySpan
            if (dTop >= dispH) break
            val dBottom = (dTop + tileDisplaySpan).coerceAtMost(dispH)
            for (col in startCol until endCol) {
                val dLeft = col * tileDisplaySpan
                if (dLeft >= dispW) break
                val dRight = (dLeft + tileDisplaySpan).coerceAtMost(dispW)
                val dRect = IntRectBox(dLeft, dTop, dRight, dBottom)
                val sRect = displayToSourceRect(dRect, srcW, srcH, transform)
                if (!sRect.isEmpty) {
                    val tx = (dLeft + dRight) / 2f
                    val ty = (dTop + dBottom) / 2f
                    val dist = hypot((tx - centerX).toDouble(), (ty - centerY).toDouble()).toFloat()
                    result.add(TileRequest(TileKey(col, row, sampleSize), sRect, dRect, dist))
                }
            }
        }
        result.sortBy { it.priorityDistance }
        return if (result.size > maxTiles) result.take(maxTiles) else result
    }
}

/**
 * Reference-counted single-flight deduplicator for concurrent async loads.
 * - Multiple concurrent callers requesting the same [key] share one loader invocation.
 * - Canceling one caller does NOT cancel the shared work while other consumers remain attached.
 * - When the last consumer cancels, the underlying loader [Job] is cancelled immediately.
 */
class SingleFlightGate<K, V>(private val scope: CoroutineScope) {

    private class Flight<V>(
        val deferred: CompletableDeferred<V>,
        var job: Job? = null,
        var waiters: Int = 0
    )

    private val mutex = Mutex()
    private val active = HashMap<K, Flight<V>>()

    suspend fun awaitOrLaunch(key: K, loader: suspend () -> V): V {
        val flight = mutex.withLock {
            val existing = active[key]
            if (existing != null) {
                existing.waiters++
                existing
            } else {
                val deferred = CompletableDeferred<V>()
                val created = Flight(deferred = deferred, waiters = 1)
                active[key] = created
                created.job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val value = loader()
                        removeIfCurrent(key, created)
                        deferred.complete(value)
                    } catch (ce: CancellationException) {
                        removeIfCurrent(key, created)
                        deferred.cancel(ce)
                        throw ce
                    } catch (t: Throwable) {
                        removeIfCurrent(key, created)
                        deferred.completeExceptionally(t)
                    } finally {
                        removeIfCurrent(key, created)
                    }
                }
                created.job?.start()
                created
            }
        }

        return try {
            flight.deferred.await()
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                releaseWaiter(key, flight, cancelWhenEmpty = true)
            }
            throw ce
        }
    }

    private suspend fun releaseWaiter(key: K, flight: Flight<V>, cancelWhenEmpty: Boolean) {
        val jobToCancel = mutex.withLock {
            if (active[key] !== flight) return@withLock null
            if (cancelWhenEmpty) {
                flight.waiters = (flight.waiters - 1).coerceAtLeast(0)
                if (flight.waiters == 0) {
                    active.remove(key)
                    flight.job
                } else {
                    null
                }
            } else {
                null
            }
        }
        jobToCancel?.cancel()
    }

    private suspend fun removeIfCurrent(key: K, flight: Flight<V>) {
        withContext(NonCancellable) {
            mutex.withLock {
                if (active[key] === flight) {
                    active.remove(key)
                }
            }
        }
    }

    suspend fun activeCount(): Int = mutex.withLock { active.size }
}
