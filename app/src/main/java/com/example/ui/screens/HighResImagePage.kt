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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.ExifTransform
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
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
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
    val exifTransform: ExifTransform
)

/**
 * High-resolution image page supporting:
 * - Animated GIF/WebP playback via ImageDecoder + AnimatedImageDrawable (paused when off-screen/background)
 * - Dynamic region/tile decoding via BitmapRegionDecoder with all 8 EXIF transforms
 * - Bounded byte-accurate LRU tile cache, adaptive zoom/pan clamping, and Mutex-serialized access
 * - Seamless fallback to sampled BitmapFactory when a format/provider lacks region decoding
 */
@Composable
fun HighResImagePage(
    path: String,
    displayName: String,
    isCurrentPage: Boolean,
    onZoomStateChanged: (Boolean) -> Unit,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val isContentUri = path.startsWith("content://")
    val isLowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }

    val tileCacheBytes = remember(isLowRam) { if (isLowRam) 6 * 1024 * 1024 else 16 * 1024 * 1024 }
    val overviewMaxDim = if (isLowRam) 1024 else 1536
    val fallbackMaxDim = if (isLowRam) 1536 else 2048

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

    var animatedDrawable by remember(path) { mutableStateOf<AnimatedImageDrawable?>(null) }
    var overview by remember(path) { mutableStateOf<DecodedOverview?>(null) }
    var regionHolder by remember(path) { mutableStateOf<RegionDecoderHolder?>(null) }
    var loadFailed by remember(path) { mutableStateOf(false) }
    var isLoading by remember(path) { mutableStateOf(true) }

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offsetX by remember(path) { mutableFloatStateOf(0f) }
    var offsetY by remember(path) { mutableFloatStateOf(0f) }

    val decoderMutex = remember(path) { Mutex() }
    val tileSemaphore = remember(isLowRam) { Semaphore(if (isLowRam) 1 else 2) }
    val tileCache = remember(path, tileCacheBytes) {
        object : LruCache<TileKey, Bitmap>(tileCacheBytes) {
            override fun sizeOf(key: TileKey, value: Bitmap): Int = value.byteCount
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

    DisposableEffect(path) {
        val activeKey = if (!isContentUri) ActiveFileTracker.acquire(path) else null
        onDispose {
            activeKey?.let { ActiveFileTracker.release(it) }
            runCatching { animatedDrawable?.stop() }
            animatedDrawable = null
            visibleTiles.clear()
            tileCache.evictAll()
            val holder = regionHolder
            regionHolder = null
            if (holder != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    decoderMutex.withLock {
                        runCatching { holder.decoder.recycle() }
                        runCatching { holder.pfd?.close() }
                    }
                }
            }
        }
    }

    LaunchedEffect(path) {
        isLoading = true
        loadFailed = false
        animatedDrawable = null
        overview = null
        visibleTiles.clear()
        tileCache.evictAll()

        try {
            val loaded = withContext(Dispatchers.IO) {
                val lower = displayName.lowercase()
                val mightBeAnimated = lower.endsWith(".gif") || lower.endsWith(".webp")
                if (mightBeAnimated) {
                    val anim = tryDecodeAnimated(context, path, isContentUri)
                    if (anim != null) {
                        return@withContext Triple(anim, null, null)
                    }
                }
                val exifTransform = readExifTransform(context, path, isContentUri)
                val holder = tryOpenRegionDecoder(context, path, isContentUri, exifTransform)
                val maxBase = if (holder != null) overviewMaxDim else fallbackMaxDim
                val base = decodeSampledOverview(context, path, isContentUri, exifTransform, maxBase)
                Triple(null, base, holder)
            }
            val (anim, base, holder) = loaded
            when {
                anim != null -> {
                    animatedDrawable = anim
                    if (isCurrentPage && isResumed) runCatching { anim.start() }
                }
                base != null -> {
                    overview = base
                    regionHolder = holder
                }
                else -> {
                    runCatching { holder?.decoder?.recycle() }
                    runCatching { holder?.pfd?.close() }
                    loadFailed = true
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            loadFailed = true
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
            val cached = tileCache.get(req.key)
            if (cached != null) {
                visibleTiles[req.key] = cached to req.displayRect
                continue
            }
            val decoded = withContext(Dispatchers.IO) {
                tileSemaphore.withPermit {
                    coroutineContext.ensureActive()
                    decoderMutex.withLock {
                        coroutineContext.ensureActive()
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
                            applyExifTransform(raw, holder.exifTransform)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }
            }
            if (decoded != null) {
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            .pointerInput(path, maxZoom, fitW, fitH, viewSize) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f.coerceAtMost(maxZoom)
                        }
                    }
                )
            }
            .pointerInput(path, maxZoom, fitW, fitH, viewSize) {
                detectTransformGestures { _, pan, zoom, _ ->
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
                }
            }
    ) {
        when {
            isLoading -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            loadFailed -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Text(
                    text = stringResource(R.string.media_open_failed),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { onOpenExternal(path) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_with), color = Color.White)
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
                            translationY = offsetY
                        )
                )
            }
            overview != null -> {
                val ov = overview!!
                val hasTiles = visibleTiles.isNotEmpty()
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
                                translationY = offsetY
                            )
                    )
                } else {
                    val (dispW, dispH) = dispSize
                    Canvas(modifier = Modifier.fillMaxSize()) {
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

private fun openInputStreamFor(context: Context, source: String, isContentUri: Boolean): InputStream? =
    if (isContentUri) context.contentResolver.openInputStream(Uri.parse(source))
    else FileInputStream(File(source))

private fun tryDecodeAnimated(context: Context, source: String, isContentUri: Boolean): AnimatedImageDrawable? =
    runCatching {
        val imgSource = if (isContentUri) {
            ImageDecoder.createSource(context.contentResolver, Uri.parse(source))
        } else {
            ImageDecoder.createSource(File(source))
        }
        val drawable = ImageDecoder.decodeDrawable(imgSource) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        drawable as? AnimatedImageDrawable
    }.getOrNull()

private fun readExifTransform(context: Context, source: String, isContentUri: Boolean): ExifTransform {
    val tag = runCatching {
        if (isContentUri) {
            openInputStreamFor(context, source, true)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } else {
            ExifInterface(source).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
    return ExifTransform.fromExifTag(tag)
}

private fun tryOpenRegionDecoder(
    context: Context,
    source: String,
    isContentUri: Boolean,
    exifTransform: ExifTransform
): RegionDecoderHolder? = runCatching {
    val pfd = if (isContentUri) {
        context.contentResolver.openFileDescriptor(Uri.parse(source), "r")
    } else {
        val f = File(source)
        if (!f.exists() || !f.isFile) null
        else ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    } ?: return null

    try {
        val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(pfd)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false)
        } ?: run {
            runCatching { pfd.close() }
            return null
        }
        RegionDecoderHolder(pfd, decoder, decoder.width, decoder.height, exifTransform)
    } catch (_: Throwable) {
        runCatching { pfd.close() }
        null
    }
}.getOrNull()

private fun decodeSampledOverview(
    context: Context,
    source: String,
    isContentUri: Boolean,
    exifTransform: ExifTransform,
    maxDim: Int
): DecodedOverview? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openInputStreamFor(context, source, isContentUri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    } ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val raw = openInputStreamFor(context, source, isContentUri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    } ?: return null
    val oriented = applyExifTransform(raw, exifTransform)
    DecodedOverview(oriented, bounds.outWidth, bounds.outHeight, exifTransform)
}.getOrNull()

private fun applyExifTransform(raw: Bitmap, transform: ExifTransform): Bitmap {
    if (transform == ExifTransform.NORMAL) return raw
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
    return transformed
}
