package com.example.ui.screens

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.DecodeStrategy
import com.example.core.fs.ExifTransform
import com.example.core.fs.ImageDecodeFailure
import com.example.core.fs.ImageFormat
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.ImageSourceDescriptor
import com.example.core.fs.ImageTilingMath
import com.example.core.fs.IntRectBox
import com.example.core.fs.TileKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

private const val TILE_BASE_PX = 512

private class RegionDecoderHolder(
    val pfd: ParcelFileDescriptor?,
    val decoder: BitmapRegionDecoder,
    val srcWidth: Int,
    val srcHeight: Int,
    val exifTransform: ExifTransform
)

private class DecodedOverview(
    val bitmap: Bitmap,
    val srcWidth: Int,
    val srcHeight: Int,
    val exifTransform: ExifTransform,
    val decodedViaBitmapFactory: Boolean
)

private data class LoadOutcome(
    val animated: AnimatedImageDrawable? = null,
    val overview: DecodedOverview? = null,
    val regionHolder: RegionDecoderHolder? = null,
    val failure: ImageDecodeFailure = ImageDecodeFailure.NONE
)

/**
 * High-resolution image page supporting:
 * - file:// URIs (percent-decoded), content:// URIs, and plain local paths
 * - Magic-byte format sniffing (detects misidentified/renamed JPEGs, HEIF, AVIF, PNG, animated WebP/GIF)
 * - Animated GIF/WebP playback via ImageDecoder + AnimatedImageDrawable (paused off-screen/background)
 * - Resilient multi-stage decode fallback: BitmapFactory (file / PFD / stream), RGB_565 OOM retry,
 *   ImageDecoder software fallback (without double EXIF rotation), and bounded single-pass buffer recovery
 * - Dynamic region/tile decoding via BitmapRegionDecoder for large JPEG/PNG/WebP with all 8 EXIF transforms
 * - Bounded byte-accurate LRU tile cache, recycled-bitmap guards, and typed error UI with retry
 */
@Composable
fun HighResImagePage(
    path: String,
    displayName: String,
    isCurrentPage: Boolean,
    onZoomStateChanged: (Boolean) -> Unit,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSingleTap: () -> Unit = {},
    onSwipeDismiss: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val source = remember(path) { ImageFormatSniffer.classifySource(path) }
    val isLowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }

    val tileCacheBytes = remember(isLowRam) { if (isLowRam) 6 * 1024 * 1024 else 16 * 1024 * 1024 }
    val overviewMaxDim = if (isLowRam) 1024 else 1536
    val fallbackMaxDim = if (isLowRam) 1536 else 2048
    val maxRecoveryBufferBytes = if (isLowRam) 12 * 1024 * 1024 else 24 * 1024 * 1024

    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var retryToken by remember(path) { mutableIntStateOf(0) }
    var animatedDrawable by remember(path) { mutableStateOf<AnimatedImageDrawable?>(null) }
    var overview by remember(path) { mutableStateOf<DecodedOverview?>(null) }
    var regionHolder by remember(path) { mutableStateOf<RegionDecoderHolder?>(null) }
    var failure by remember(path) { mutableStateOf(ImageDecodeFailure.NONE) }
    var isLoading by remember(path) { mutableStateOf(true) }

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offsetX by remember(path) { mutableFloatStateOf(0f) }
    var offsetY by remember(path) { mutableFloatStateOf(0f) }

    val decoderMutex = remember(path) { Mutex() }
    val tileSemaphore = remember(isLowRam) { Semaphore(if (isLowRam) 1 else 2) }
    val tileCache = remember(path, tileCacheBytes) {
        object : LruCache<TileKey, Bitmap>(tileCacheBytes) {
            override fun sizeOf(key: TileKey, value: Bitmap): Int =
                if (value.isRecycled) 0 else value.byteCount
        }
    }
    val visibleTiles = remember(path) { mutableStateMapOf<TileKey, Pair<Bitmap, IntRectBox>>() }

    val dispSize = remember(overview) {
        overview?.let { ImageTilingMath.sourceToDisplaySize(it.srcWidth, it.srcHeight, it.exifTransform) }
            ?: (0 to 0)
    }
    val maxZoom = remember(dispSize, viewSize, density) {
        ImageTilingMath.computeAdaptiveMaxZoom(dispSize.first, dispSize.second, viewSize.width, viewSize.height, density)
    }

    // Reset zoom when leaving page so returning starts cleanly fitted.
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && scale > 1f) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
        }
        if (isCurrentPage) {
            onZoomStateChanged(scale > 1.01f)
        }
    }

    LaunchedEffect(isCurrentPage, scale) {
        if (isCurrentPage) {
            onZoomStateChanged(scale > 1.01f)
        }
    }

    // Pause/start animated GIF/WebP strictly based on visibility and lifecycle.
    LaunchedEffect(animatedDrawable, isCurrentPage, isResumed) {
        val anim = animatedDrawable ?: return@LaunchedEffect
        if (isCurrentPage && isResumed) {
            runCatching { anim.start() }
        } else {
            runCatching { anim.stop() }
        }
    }

    val disposedRef = remember(path) { booleanArrayOf(false) }

    DisposableEffect(path) {
        disposedRef[0] = false
        val activeKey = source.localFilePath?.let { ActiveFileTracker.acquire(it) }
        onDispose {
            disposedRef[0] = true
            activeKey?.let { ActiveFileTracker.release(it) }
            runCatching { animatedDrawable?.stop() }
            animatedDrawable = null
            visibleTiles.clear()
            tileCache.evictAll()
            val holder = regionHolder
            regionHolder = null
            if (holder != null) {
                releaseHolderAsync(holder, decoderMutex)
            }
        }
    }

    LaunchedEffect(path, retryToken) {
        isLoading = true
        failure = ImageDecodeFailure.NONE
        animatedDrawable = null
        overview = null
        visibleTiles.clear()
        tileCache.evictAll()
        regionHolder?.let { prev ->
            regionHolder = null
            releaseHolderAsync(prev, decoderMutex)
        }

        try {
            val outcome = withContext(Dispatchers.IO) {
                loadImageResilient(
                    context = context,
                    source = source,
                    displayName = displayName,
                    overviewMaxDim = overviewMaxDim,
                    fallbackMaxDim = fallbackMaxDim,
                    maxRecoveryBufferBytes = maxRecoveryBufferBytes
                )
            }
            if (disposedRef[0]) {
                outcome.regionHolder?.let { releaseHolderAsync(it, decoderMutex) }
                return@LaunchedEffect
            }
            when {
                outcome.animated != null -> {
                    animatedDrawable = outcome.animated
                    if (isCurrentPage && isResumed) runCatching { outcome.animated.start() }
                }
                outcome.overview != null -> {
                    overview = outcome.overview
                    regionHolder = outcome.regionHolder
                }
                else -> {
                    outcome.regionHolder?.let { releaseHolderAsync(it, decoderMutex) }
                    failure = if (outcome.failure == ImageDecodeFailure.NONE) {
                        ImageDecodeFailure.DECODE_FAILED
                    } else outcome.failure
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OutOfMemoryError) {
            failure = ImageDecodeFailure.OUT_OF_MEMORY
        } catch (_: SecurityException) {
            failure = ImageDecodeFailure.PERMISSION_DENIED
        } catch (_: FileNotFoundException) {
            failure = ImageDecodeFailure.NOT_FOUND
        } catch (_: Throwable) {
            failure = ImageDecodeFailure.DECODE_FAILED
        } finally {
            isLoading = false
        }
    }

    // Dynamic tile decoding when zoomed into a BitmapRegionDecoder-backed image.
    LaunchedEffect(regionHolder, isCurrentPage, scale, offsetX, offsetY, viewSize) {
        val holder = regionHolder ?: return@LaunchedEffect
        val ov = overview ?: return@LaunchedEffect
        if (!isCurrentPage || viewSize.width <= 0 || viewSize.height <= 0 || scale <= 1.05f) {
            visibleTiles.clear()
            return@LaunchedEffect
        }

        val (dispW, dispH) = ImageTilingMath.sourceToDisplaySize(holder.srcWidth, holder.srcHeight, holder.exifTransform)
        if (dispW <= 0 || dispH <= 0) return@LaunchedEffect

        val fitScale = minOf(viewSize.width.toFloat() / dispW.toFloat(), viewSize.height.toFloat() / dispH.toFloat())
        val fitW = dispW * fitScale
        val fitH = dispH * fitScale
        val totalScale = fitScale * scale
        val targetSample = ImageTilingMath.computeSampleSizeForScale(totalScale)

        // Skip region decoding when the overview bitmap already matches or exceeds display density.
        val overviewScale = minOf(ov.bitmap.width.toFloat() / dispW.toFloat(), ov.bitmap.height.toFloat() / dispH.toFloat())
        if (totalScale <= overviewScale * 1.15f) {
            visibleTiles.clear()
            return@LaunchedEffect
        }

        val scaledW = fitW * scale
        val scaledH = fitH * scale
        val imgLeftOnScreen = (viewSize.width - scaledW) / 2f + offsetX
        val imgTopOnScreen = (viewSize.height - scaledH) / 2f + offsetY
        val visLeft = ((-imgLeftOnScreen) / totalScale).toInt().coerceIn(0, dispW)
        val visTop = ((-imgTopOnScreen) / totalScale).toInt().coerceIn(0, dispH)
        val visRight = ((viewSize.width - imgLeftOnScreen) / totalScale).toInt().coerceIn(0, dispW)
        val visBottom = ((viewSize.height - imgTopOnScreen) / totalScale).toInt().coerceIn(0, dispH)

        val requests = ImageTilingMath.planVisibleTiles(
            srcW = holder.srcWidth,
            srcH = holder.srcHeight,
            transform = holder.exifTransform,
            visibleDisplayRect = IntRectBox(visLeft, visTop, visRight, visBottom),
            sampleSize = targetSample,
            baseTilePx = TILE_BASE_PX,
            maxTiles = if (isLowRam) 12 else 24
        )
        val neededKeys = requests.mapTo(mutableSetOf()) { it.key }
        visibleTiles.keys.retainAll(neededKeys)

        for (req in requests) {
            coroutineContext.ensureActive()
            val cached = tileCache.get(req.key)?.takeIf { !it.isRecycled }
            if (cached != null) {
                visibleTiles[req.key] = cached to req.displayRect
                continue
            }
            val decoded = withContext(Dispatchers.IO) {
                tileSemaphore.withPermit {
                    coroutineContext.ensureActive()
                    decoderMutex.withLock {
                        coroutineContext.ensureActive()
                        if (disposedRef[0] || holder.decoder.isRecycled) return@withLock null
                        try {
                            val androidRect = Rect(
                                req.sourceRect.left,
                                req.sourceRect.top,
                                req.sourceRect.right,
                                req.sourceRect.bottom
                            )
                            val opts = BitmapFactory.Options().apply {
                                inSampleSize = req.key.sampleSize
                                inPreferredConfig = Bitmap.Config.ARGB_8888
                            }
                            val raw = holder.decoder.decodeRegion(androidRect, opts) ?: return@withLock null
                            applyExifTransformSafe(raw, holder.exifTransform)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: OutOfMemoryError) {
                            null
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }
            }
            if (decoded != null && !decoded.isRecycled) {
                tileCache.put(req.key, decoded)
                visibleTiles[req.key] = decoded to req.displayRect
            }
        }
    }

    val fitW: Float
    val fitH: Float
    if (dispSize.first > 0 && dispSize.second > 0 && viewSize.width > 0 && viewSize.height > 0) {
        val fitScale = minOf(
            viewSize.width.toFloat() / dispSize.first.toFloat(),
            viewSize.height.toFloat() / dispSize.second.toFloat()
        )
        fitW = dispSize.first * fitScale
        fitH = dispSize.second * fitScale
    } else {
        fitW = 0f
        fitH = 0f
    }

    var dismissOffsetY by remember(path) { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            .pointerInput(path, maxZoom, fitW, fitH, viewSize) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.15f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            val nextScale = 2.5f.coerceAtMost(maxZoom)
                            val vw = viewSize.width.toFloat().coerceAtLeast(1f)
                            val vh = viewSize.height.toFloat().coerceAtLeast(1f)
                            val rawPanX = (vw / 2f - tapOffset.x) * (nextScale - 1f)
                            val rawPanY = (vh / 2f - tapOffset.y) * (nextScale - 1f)
                            val (cx, cy) = ImageTilingMath.clampPanOffset(
                                panX = rawPanX,
                                panY = rawPanY,
                                scale = nextScale,
                                fitContentW = fitW,
                                fitContentH = fitH,
                                viewW = vw,
                                viewH = vh
                            )
                            scale = nextScale
                            offsetX = cx
                            offsetY = cy
                        }
                    }
                )
            }
            .pointerInput(path, maxZoom, fitW, fitH, viewSize) {
                val dismissThresholdPx = 92.dp.toPx()
                val touchSlopPx = 18.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var hadMultiTouch = false
                    var totalDx = 0f
                    var totalDy = 0f
                    var verticalDismissActive = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            hadMultiTouch = true
                            verticalDismissActive = false
                            dismissOffsetY = 0f
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val nextScale = (scale * zoom).coerceIn(1f, maxZoom)
                            if (nextScale <= 1.01f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                val (cx, cy) = ImageTilingMath.clampPanOffset(
                                    panX = offsetX + pan.x,
                                    panY = offsetY + pan.y,
                                    scale = nextScale,
                                    fitContentW = fitW,
                                    fitContentH = fitH,
                                    viewW = viewSize.width.toFloat(),
                                    viewH = viewSize.height.toFloat()
                                )
                                scale = nextScale
                                offsetX = cx
                                offsetY = cy
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        if (hadMultiTouch) continue

                        val change = pressed.first()
                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y

                        if (scale > 1.02f) {
                            val (cx, cy) = ImageTilingMath.clampPanOffset(
                                panX = offsetX + delta.x,
                                panY = offsetY + delta.y,
                                scale = scale,
                                fitContentW = fitW,
                                fitContentH = fitH,
                                viewW = viewSize.width.toFloat(),
                                viewH = viewSize.height.toFloat()
                            )
                            val movedX = abs(cx - offsetX) > 0.4f
                            val mostlyVertical = abs(delta.y) > abs(delta.x) * 0.9f
                            offsetX = cx
                            offsetY = cy
                            if (movedX || mostlyVertical) {
                                change.consume()
                            }
                        } else {
                            // Unzoomed: never consume horizontal drags so HorizontalPager swipes smoothly!
                            if (!verticalDismissActive &&
                                abs(totalDy) > touchSlopPx &&
                                totalDy > 0f &&
                                abs(totalDy) > abs(totalDx) * 1.65f
                            ) {
                                verticalDismissActive = true
                            }
                            if (verticalDismissActive) {
                                dismissOffsetY = (dismissOffsetY + delta.y).coerceAtLeast(0f)
                                change.consume()
                            }
                        }
                    }

                    if (verticalDismissActive) {
                        if (dismissOffsetY >= dismissThresholdPx) {
                            dismissOffsetY = 0f
                            onSwipeDismiss()
                        } else {
                            dismissOffsetY = 0f
                        }
                    }
                }
            }
    ) {
        when {
            isLoading -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            failure != ImageDecodeFailure.NONE -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                val msgRes = when (failure) {
                    ImageDecodeFailure.NOT_FOUND -> R.string.media_err_not_found
                    ImageDecodeFailure.PERMISSION_DENIED,
                    ImageDecodeFailure.RESTRICTED_PATH -> R.string.media_err_permission
                    ImageDecodeFailure.CORRUPT_OR_UNSUPPORTED -> R.string.media_err_corrupt
                    ImageDecodeFailure.OUT_OF_MEMORY -> R.string.media_err_memory
                    else -> R.string.media_open_failed
                }
                Text(
                    text = stringResource(msgRes),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { retryToken++ }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_retry), color = Color.White)
                    }
                    TextButton(onClick = { onOpenExternal(path) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_open_with), color = Color.White)
                    }
                }
            }
            animatedDrawable != null -> {
                AndroidView(
                    factory = { ctx ->
                        ImageView(ctx).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setImageDrawable(animatedDrawable)
                        }
                    },
                    update = { iv ->
                        if (iv.drawable !== animatedDrawable) {
                            iv.setImageDrawable(animatedDrawable)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY + dismissOffsetY
                        )
                )
            }
            overview != null -> {
                val ov = overview!!
                val hasTiles = visibleTiles.isNotEmpty()
                if (!ov.bitmap.isRecycled) {
                    if (!hasTiles) {
                        Image(
                            bitmap = ov.bitmap.asImageBitmap(),
                            contentDescription = displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offsetX,
                                    translationY = offsetY + dismissOffsetY
                                )
                        )
                    } else {
                        val (dispW, dispH) = dispSize
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            if (ov.bitmap.isRecycled) return@Canvas
                            val fitScale = minOf(size.width / dispW.toFloat(), size.height / dispH.toFloat())
                            val drawnW = dispW * fitScale * scale
                            val drawnH = dispH * fitScale * scale
                            val left = (size.width - drawnW) / 2f + offsetX
                            val top = (size.height - drawnH) / 2f + offsetY
                            drawImage(
                                image = ov.bitmap.asImageBitmap(),
                                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                dstSize = IntSize(drawnW.roundToInt().coerceAtLeast(1), drawnH.roundToInt().coerceAtLeast(1))
                            )
                            val totalScale = fitScale * scale
                            visibleTiles.values.forEach { (bmp, dRect) ->
                                if (!bmp.isRecycled) {
                                    val tLeft = left + dRect.left * totalScale
                                    val tTop = top + dRect.top * totalScale
                                    val tW = dRect.width * totalScale
                                    val tH = dRect.height * totalScale
                                    drawImage(
                                        image = bmp.asImageBitmap(),
                                        dstOffset = IntOffset(tLeft.roundToInt(), tTop.roundToInt()),
                                        dstSize = IntSize(tW.roundToInt().coerceAtLeast(1), tH.roundToInt().coerceAtLeast(1))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun releaseHolderAsync(holder: RegionDecoderHolder, mutex: Mutex) {
    CoroutineScope(Dispatchers.IO).launch {
        mutex.withLock {
            runCatching { holder.decoder.recycle() }
            runCatching { holder.pfd?.close() }
        }
    }
}

private fun loadImageResilient(
    context: Context,
    source: ImageSourceDescriptor,
    displayName: String,
    overviewMaxDim: Int,
    fallbackMaxDim: Int,
    maxRecoveryBufferBytes: Int
): LoadOutcome {
    if (!source.isAllowed) {
        return LoadOutcome(failure = ImageDecodeFailure.RESTRICTED_PATH)
    }
    val localFile = source.localFilePath?.let { File(it) }
    if (!source.isContentUri) {
        if (localFile == null || !localFile.exists() || !localFile.isFile) {
            return LoadOutcome(failure = ImageDecodeFailure.NOT_FOUND)
        }
        if (!localFile.canRead()) {
            return LoadOutcome(failure = ImageDecodeFailure.PERMISSION_DENIED)
        }
        if (localFile.length() == 0L) {
            return LoadOutcome(failure = ImageDecodeFailure.CORRUPT_OR_UNSUPPORTED)
        }
    }

    // 1. Sniff real magic bytes (catches misidentified/renamed JPEGs, HEIF, AVIF, animated WebP/GIF)
    val header = ByteArray(ImageFormatSniffer.HEADER_SNIFF_BYTES)
    var sawSecurityError = false
    var sawNotFound = false
    val headerLen = try {
        openInputStreamFor(context, source, localFile)?.use { it.read(header) } ?: -1
    } catch (_: SecurityException) {
        sawSecurityError = true; -1
    } catch (_: FileNotFoundException) {
        sawNotFound = true; -1
    } catch (_: Throwable) {
        -1
    }
    if (sawSecurityError) return LoadOutcome(failure = ImageDecodeFailure.PERMISSION_DENIED)
    if (sawNotFound) return LoadOutcome(failure = ImageDecodeFailure.NOT_FOUND)

    val sniffedFormat = if (headerLen > 0) ImageFormatSniffer.sniffFormat(header, headerLen) else ImageFormat.UNKNOWN
    if (sniffedFormat == ImageFormat.SVG) {
        return LoadOutcome(failure = ImageDecodeFailure.CORRUPT_OR_UNSUPPORTED)
    }
    val fileSize = localFile?.length() ?: -1L
    if (ImageFormatSniffer.isLikelyCorruptHeader(sniffedFormat, fileSize)) {
        return LoadOutcome(failure = ImageDecodeFailure.CORRUPT_OR_UNSUPPORTED)
    }

    // 2. Animated GIF / WebP check (even if misnamed .jpg)
    if (ImageFormatSniffer.mightBeAnimated(sniffedFormat, header, displayName, headerLen.coerceAtLeast(0))) {
        val anim = tryDecodeAnimated(context, source, localFile)
        if (anim != null) {
            return LoadOutcome(animated = anim)
        }
    }

    // 3. Read EXIF orientation safely
    val exifTransform = readExifTransformSafe(context, source, localFile)

    // 4. Multi-stage overview decode fallback chain
    val strategies = ImageFormatSniffer.planDecodeFallbackOrder(sniffedFormat, source.isContentUri)
    var sawOom = false
    var overview: DecodedOverview? = null

    for (strategy in strategies) {
        val attemptMax = if (strategy == DecodeStrategy.BITMAP_FACTORY_RGB565_RETRY) fallbackMaxDim else overviewMaxDim
        val decoded = when (strategy) {
            DecodeStrategy.BITMAP_FACTORY_FILE -> localFile?.let {
                tryDecodeBitmapFactoryFile(it.absolutePath, attemptMax, Bitmap.Config.ARGB_8888, exifTransform, 1) { sawOom = true }
            }
            DecodeStrategy.BITMAP_FACTORY_FD -> if (source.isContentUri) {
                tryDecodeBitmapFactoryFd(context, source.normalizedSource, attemptMax, Bitmap.Config.ARGB_8888, exifTransform, 1) { sawOom = true }
            } else null
            DecodeStrategy.BITMAP_FACTORY_STREAM -> if (source.isContentUri) {
                tryDecodeBitmapFactoryStream(context, source.normalizedSource, attemptMax, Bitmap.Config.ARGB_8888, exifTransform, 1) { sawOom = true }
            } else null
            DecodeStrategy.BITMAP_FACTORY_RGB565_RETRY -> {
                if (source.isContentUri) {
                    tryDecodeBitmapFactoryFd(context, source.normalizedSource, attemptMax, Bitmap.Config.RGB_565, exifTransform, 2) { sawOom = true }
                        ?: tryDecodeBitmapFactoryStream(context, source.normalizedSource, attemptMax, Bitmap.Config.RGB_565, exifTransform, 2) { sawOom = true }
                } else {
                    localFile?.let {
                        tryDecodeBitmapFactoryFile(it.absolutePath, attemptMax, Bitmap.Config.RGB_565, exifTransform, 2) { sawOom = true }
                    }
                }
            }
            DecodeStrategy.IMAGE_DECODER_SW -> {
                val effectiveExif = ImageFormatSniffer.planExifRotationToApply(strategy, exifTransform)
                tryDecodeImageDecoder(context, source, localFile, fallbackMaxDim, effectiveExif) { sawOom = true }
            }
            DecodeStrategy.BYTE_BUFFER_RECOVER -> if (source.isContentUri) {
                tryDecodeOneShotBuffer(context, source.normalizedSource, fallbackMaxDim, maxRecoveryBufferBytes) { sawOom = true }
            } else null
        }

        if (decoded != null) {
            overview = decoded
            break
        }
    }

    if (overview == null) {
        return LoadOutcome(
            failure = when {
                sawOom -> ImageDecodeFailure.OUT_OF_MEMORY
                sawSecurityError -> ImageDecodeFailure.PERMISSION_DENIED
                sawNotFound -> ImageDecodeFailure.NOT_FOUND
                else -> ImageDecodeFailure.CORRUPT_OR_UNSUPPORTED
            }
        )
    }

    // 5. Attach BitmapRegionDecoder ONLY for large images decoded cleanly via BitmapFactory
    //    whose format supports region decoding (JPEG/PNG/WebP), ensuring EXIF coordinates align.
    val regionHolder = if (
        ImageFormatSniffer.shouldTryRegionDecoder(
            srcWidth = overview.srcWidth,
            srcHeight = overview.srcHeight,
            overviewMaxDim = overviewMaxDim,
            format = sniffedFormat,
            decodedViaBitmapFactory = overview.decodedViaBitmapFactory
        )
    ) {
        tryOpenRegionDecoder(context, source, localFile, overview.exifTransform)?.takeIf { holder ->
            holder.srcWidth == overview.srcWidth && holder.srcHeight == overview.srcHeight
        }
    } else null

    return LoadOutcome(overview = overview, regionHolder = regionHolder)
}

private fun openInputStreamFor(
    context: Context,
    source: ImageSourceDescriptor,
    localFile: File?
): InputStream? = if (source.isContentUri) {
    context.contentResolver.openInputStream(Uri.parse(source.normalizedSource))
} else {
    localFile?.let { FileInputStream(it) }
}

private fun tryDecodeAnimated(
    context: Context,
    source: ImageSourceDescriptor,
    localFile: File?
): AnimatedImageDrawable? = runCatching {
    val imgSource = if (source.isContentUri) {
        ImageDecoder.createSource(context.contentResolver, Uri.parse(source.normalizedSource))
    } else {
        ImageDecoder.createSource(localFile ?: return null)
    }
    val drawable = ImageDecoder.decodeDrawable(imgSource) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    drawable as? AnimatedImageDrawable
}.getOrNull()

private fun readExifTransformSafe(
    context: Context,
    source: ImageSourceDescriptor,
    localFile: File?
): ExifTransform {
    val tag = runCatching {
        if (source.isContentUri) {
            openInputStreamFor(context, source, localFile)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } else {
            localFile?.absolutePath?.let {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
    return ExifTransform.fromExifTag(tag)
}

private fun tryOpenRegionDecoder(
    context: Context,
    source: ImageSourceDescriptor,
    localFile: File?,
    exifTransform: ExifTransform
): RegionDecoderHolder? = runCatching {
    val pfd = if (source.isContentUri) {
        context.contentResolver.openFileDescriptor(Uri.parse(source.normalizedSource), "r")
    } else {
        val f = localFile ?: return null
        if (!f.exists() || !f.isFile) null
        else ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    } ?: return null

    try {
        val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(pfd)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false)
        }
        if (decoder.width <= 0 || decoder.height <= 0) {
            runCatching { decoder.recycle() }
            runCatching { pfd.close() }
            return null
        }
        RegionDecoderHolder(pfd, decoder, decoder.width, decoder.height, exifTransform)
    } catch (_: Throwable) {
        runCatching { pfd.close() }
        null
    }
}.getOrNull()

private fun tryDecodeBitmapFactoryFile(
    path: String,
    maxDim: Int,
    config: Bitmap.Config,
    exif: ExifTransform,
    extraFactor: Int,
    onOom: () -> Unit
): DecodedOverview? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
    else {
        val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim, extraFactor)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = config
        }
        val raw = BitmapFactory.decodeFile(path, opts) ?: return null
        val oriented = applyExifTransformSafe(raw, exif)
        DecodedOverview(oriented, bounds.outWidth, bounds.outHeight, exif, decodedViaBitmapFactory = true)
    }
} catch (_: OutOfMemoryError) {
    onOom()
    if (extraFactor < 4) {
        tryDecodeBitmapFactoryFile(path, maxDim, Bitmap.Config.RGB_565, exif, extraFactor * 2, onOom)
    } else null
} catch (_: Throwable) {
    null
}

private fun tryDecodeBitmapFactoryFd(
    context: Context,
    uriString: String,
    maxDim: Int,
    config: Bitmap.Config,
    exif: ExifTransform,
    extraFactor: Int,
    onOom: () -> Unit
): DecodedOverview? = try {
    val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r") ?: return null
    pfd.use { descriptor ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim, extraFactor)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = config
        }
        val raw = BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, opts) ?: return null
        val oriented = applyExifTransformSafe(raw, exif)
        DecodedOverview(oriented, bounds.outWidth, bounds.outHeight, exif, decodedViaBitmapFactory = true)
    }
} catch (_: OutOfMemoryError) {
    onOom()
    if (extraFactor < 4) {
        tryDecodeBitmapFactoryFd(context, uriString, maxDim, Bitmap.Config.RGB_565, exif, extraFactor * 2, onOom)
    } else null
} catch (_: Throwable) {
    null
}

private fun tryDecodeBitmapFactoryStream(
    context: Context,
    uriString: String,
    maxDim: Int,
    config: Bitmap.Config,
    exif: ExifTransform,
    extraFactor: Int,
    onOom: () -> Unit
): DecodedOverview? = try {
    val uri = Uri.parse(uriString)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    } ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim, extraFactor)
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = config
    }
    val raw = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    } ?: return null
    val oriented = applyExifTransformSafe(raw, exif)
    DecodedOverview(oriented, bounds.outWidth, bounds.outHeight, exif, decodedViaBitmapFactory = true)
} catch (_: OutOfMemoryError) {
    onOom()
    if (extraFactor < 4) {
        tryDecodeBitmapFactoryStream(context, uriString, maxDim, Bitmap.Config.RGB_565, exif, extraFactor * 2, onOom)
    } else null
} catch (_: Throwable) {
    null
}

private fun tryDecodeImageDecoder(
    context: Context,
    source: ImageSourceDescriptor,
    localFile: File?,
    maxDim: Int,
    exifToApply: ExifTransform,
    onOom: () -> Unit
): DecodedOverview? = try {
    val imgSource = if (source.isContentUri) {
        ImageDecoder.createSource(context.contentResolver, Uri.parse(source.normalizedSource))
    } else {
        ImageDecoder.createSource(localFile ?: return null)
    }
    var srcW = 0
    var srcH = 0
    val bmp = ImageDecoder.decodeBitmap(imgSource) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        srcW = info.size.width
        srcH = info.size.height
        val sample = ImageFormatSniffer.computeSafeSampleSize(srcW, srcH, maxDim)
        if (sample > 1) decoder.setTargetSampleSize(sample)
    }
    val finalW = if (srcW > 0) srcW else bmp.width
    val finalH = if (srcH > 0) srcH else bmp.height
    val oriented = applyExifTransformSafe(bmp, exifToApply)
    // ImageDecoder auto-applies EXIF orientation; mark exifTransform = NORMAL so display math matches.
    DecodedOverview(oriented, finalW, finalH, ExifTransform.NORMAL, decodedViaBitmapFactory = false)
} catch (_: OutOfMemoryError) {
    onOom()
    null
} catch (_: Throwable) {
    null
}

private fun tryDecodeOneShotBuffer(
    context: Context,
    uriString: String,
    maxDim: Int,
    maxBytes: Int,
    onOom: () -> Unit
): DecodedOverview? = try {
    val bytes = context.contentResolver.openInputStream(Uri.parse(uriString))?.use { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        if (total == 0) null else out.toByteArray()
    } ?: return null

    val exifTag = runCatching {
        ExifInterface(ByteArrayInputStream(bytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val exif = ExifTransform.fromExifTag(exifTag)

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (raw != null) {
            val oriented = applyExifTransformSafe(raw, exif)
            return DecodedOverview(oriented, bounds.outWidth, bounds.outHeight, exif, decodedViaBitmapFactory = false)
        }
    }

    val imgSource = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
    var srcW = 0
    var srcH = 0
    val bmp = ImageDecoder.decodeBitmap(imgSource) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        srcW = info.size.width
        srcH = info.size.height
        val sample = ImageFormatSniffer.computeSafeSampleSize(srcW, srcH, maxDim)
        if (sample > 1) decoder.setTargetSampleSize(sample)
    }
    DecodedOverview(bmp, srcW.takeIf { it > 0 } ?: bmp.width, srcH.takeIf { it > 0 } ?: bmp.height, ExifTransform.NORMAL, decodedViaBitmapFactory = false)
} catch (_: OutOfMemoryError) {
    onOom()
    null
} catch (_: Throwable) {
    null
}

private fun applyExifTransformSafe(raw: Bitmap, transform: ExifTransform): Bitmap {
    if (transform == ExifTransform.NORMAL) return raw
    return try {
        val matrix = Matrix()
        if (transform.flipHorizontal) {
            matrix.postScale(-1f, 1f)
        }
        if (transform.rotationDegrees != 0) {
            matrix.postRotate(transform.rotationDegrees.toFloat())
        }
        val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (transformed !== raw) {
            raw.recycle()
        }
        transformed
    } catch (_: Throwable) {
        raw
    }
}
