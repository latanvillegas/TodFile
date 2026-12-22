package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.example.core.fs.SingleFlightGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Bounded in-memory LruCache shared across images, video frames, audio album art,
 * and installed APK icons. Features:
 * - Single-flight deduplication (concurrent callers share one decode; cancels only when all leave)
 * - Adaptive Semaphore concurrency limits (tuned for low-RAM vs standard devices)
 * - Full content:// URI support via ContentResolver without path guessing
 * - File fingerprint keys (mtime + size) for local files so edits invalidate stale thumbnails
 * - Zero disk writes, zero background polling, cleared on onTrimMemory(TRIM_MEMORY_UI_HIDDEN+)
 */
object MediaThumbnailLoader {

    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    private val defaultCacheSizeKb = (maxMemoryKb / 10).coerceIn(4 * 1024, 24 * 1024)

    @Volatile
    private var imagePermits = Semaphore(4)

    @Volatile
    private var mediaRetrieverPermits = Semaphore(2)

    private val cache = object : LruCache<String, Bitmap>(defaultCacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int = bitmap.byteCount / 1024
    }

    private val singleFlight = SingleFlightGate<String, Bitmap?>(loaderScope)

    fun configureForMemory(isLowRamDevice: Boolean) {
        val targetKb = if (isLowRamDevice) {
            (maxMemoryKb / 16).coerceIn(2 * 1024, 8 * 1024)
        } else {
            defaultCacheSizeKb
        }
        cache.resize(targetKb)
        imagePermits = Semaphore(if (isLowRamDevice) 2 else 4)
        mediaRetrieverPermits = Semaphore(if (isLowRamDevice) 1 else 2)
    }

    fun cacheSizeBytes(): Long = cache.size().toLong() * 1024L

    fun trimToHalf() {
        cache.trimToSize((cache.maxSize() / 2).coerceAtLeast(1024))
    }

    fun clear() {
        cache.evictAll()
    }

    private fun fingerprintKey(prefix: String, path: String, extra: String = ""): String {
        val stamp = if (path.startsWith("content://")) {
            "uri"
        } else {
            val f = File(path)
            if (f.exists()) "${f.lastModified()}:${f.length()}" else "missing"
        }
        return if (extra.isEmpty()) "$prefix:$path:$stamp" else "$prefix:$path:$extra:$stamp"
    }

    suspend fun loadImageThumbnail(
        path: String,
        reqSizePx: Int = 256,
        context: Context? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val key = fingerprintKey("img", path, reqSizePx.toString())
        cache.get(key)?.let { return@withContext it }
        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.let { return@awaitOrLaunch it }
            imagePermits.withPermit {
                coroutineContext.ensureActive()
                decodeImageThumbnailInternal(path, reqSizePx, context)?.also {
                    cache.put(key, it)
                }
            }
        }
    }

    private fun decodeImageThumbnailInternal(
        path: String,
        reqSizePx: Int,
        context: Context?
    ): Bitmap? = runCatching {
        val isContentUri = path.startsWith("content://")
        if (isContentUri) {
            val ctx = context ?: return null
            val uri = Uri.parse(path)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            } ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, reqSizePx * 2)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, reqSizePx * 2)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, opts)
        }
    }.getOrNull()

    suspend fun loadVideoThumbnail(path: String, context: Context? = null): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = fingerprintKey("vid", path)
            cache.get(key)?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.let { return@awaitOrLaunch it }
                mediaRetrieverPermits.withPermit {
                    coroutineContext.ensureActive()
                    val isContentUri = path.startsWith("content://")
                    if (isContentUri && context == null) return@withPermit null
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        if (isContentUri) {
                            retriever.setDataSource(context, Uri.parse(path))
                        } else {
                            retriever.setDataSource(path)
                        }
                        retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?.let { scaleDown(it, 256, recyclePrivateSource = true) }
                            ?.also { cache.put(key, it) }
                    }.also {
                        runCatching { retriever.release() }
                    }.getOrNull()
                }
            }
        }

    suspend fun loadAudioArtwork(path: String, context: Context? = null): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = fingerprintKey("art", path)
            cache.get(key)?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.let { return@awaitOrLaunch it }
                mediaRetrieverPermits.withPermit {
                    coroutineContext.ensureActive()
                    val isContentUri = path.startsWith("content://")
                    if (isContentUri && context == null) return@withPermit null
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        if (isContentUri) {
                            retriever.setDataSource(context, Uri.parse(path))
                        } else {
                            retriever.setDataSource(path)
                        }
                        val bytes = retriever.embeddedPicture ?: return@runCatching null
                        decodeSampledBytes(bytes, maxDim = 512)
                            ?.let { scaleDown(it, 512, recyclePrivateSource = true) }
                            ?.also { cache.put(key, it) }
                    }.also {
                        runCatching { retriever.release() }
                    }.getOrNull()
                }
            }
        }

    suspend fun loadAppIcon(context: Context, packageName: String): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = "app:$packageName"
            cache.get(key)?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.let { return@awaitOrLaunch it }
                imagePermits.withPermit {
                    coroutineContext.ensureActive()
                    runCatching {
                        val drawable = context.packageManager.getApplicationIcon(packageName)
                        drawableToBitmap(drawable, 96).also { cache.put(key, it) }
                    }.getOrNull()
                }
            }
        }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        while (height / sample > maxDim || width / sample > maxDim) {
            sample *= 2
        }
        return sample
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim * 2)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return scaleDown(drawable.bitmap, sizePx, recyclePrivateSource = false)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }

    private fun scaleDown(src: Bitmap, maxDim: Int, recyclePrivateSource: Boolean): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        if (recyclePrivateSource && scaled !== src) {
            src.recycle()
        }
        return scaled
    }
}
