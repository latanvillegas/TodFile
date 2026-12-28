package com.example.data

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.DisplayMetrics
import android.util.LruCache
import android.util.Size
import com.example.core.fs.AudioArtworkRules
import com.example.core.fs.DecodeStrategy
import com.example.core.fs.ExifTransform
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.ImageFormat
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.LocalAudioArtworkReader
import com.example.core.fs.PackageIconExtractor
import com.example.core.fs.SingleFlightGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Bounded in-memory LruCache shared across images, video frames, audio album art,
 * and installed APK icons. Features:
 * - Single-flight deduplication (concurrent callers share one decode; cancels only when all leave)
 * - Adaptive Semaphore concurrency limits (tuned for low-RAM vs standard devices)
 * - Resilient image decoding: file:// & content:// URIs, magic-byte sniffing, EXIF orientation
 *   (never double-rotated), ImageDecoder fallback for HEIF/AVIF/progressive/CMYK JPEGs,
 *   OOM downsampling retry, and bounded byte-buffer recovery for one-shot streams
 * - Bucketed thumbnail pixel keys and file fingerprint keys (mtime + size)
 * - Zero disk writes, zero background polling, cleared on onTrimMemory(TRIM_MEMORY_UI_HIDDEN+)
 */
object MediaThumbnailLoader {

    private const val MAX_THUMB_BUFFER_BYTES = 12 * 1024 * 1024
    private const val MAX_DIR_SCAN_ENTRIES = 4096

    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    private val defaultCacheSizeKb = (maxMemoryKb / 10).coerceIn(4 * 1024, 24 * 1024)

    @Volatile
    private var imagePermits = Semaphore(4)

    @Volatile
    private var mediaRetrieverPermits = Semaphore(2)

    @Volatile
    private var documentPermits = Semaphore(2)

    private val cache = object : LruCache<String, Bitmap>(defaultCacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int =
            if (bitmap.isRecycled) 0 else bitmap.byteCount / 1024
    }

    private data class DirArtworkIndex(
        val dirModified: Long,
        val imagesByLowerStem: Map<String, String>,
        val videosByLowerStem: Map<String, String>,
        val audiosByCanonicalStem: Map<String, List<String>>,
        val albumCoverName: String?
    )

    private val dirArtworkCache = LruCache<String, DirArtworkIndex>(64)
    private val negativeCache = LruCache<String, Boolean>(512)
    // Audio and package misses may be transient (in-progress downloads, MediaStore, permissions).
    private const val AUDIO_MISS_TTL_MS = 60_000L
    private const val PKG_MISS_TTL_MS = 15_000L
    private val audioMisses = LruCache<String, Long>(512)
    private val pkgMisses = LruCache<String, Long>(256)
    @Volatile
    private var cachedDefaultIconSig: IntArray? = null
    private val audioGeneration = AtomicLong(0)
    private val _audioGenerationFlow = MutableStateFlow(0L)
    val audioGenerationFlow: StateFlow<Long> = _audioGenerationFlow.asStateFlow()

    private fun bumpAudioGeneration() {
        _audioGenerationFlow.value = audioGeneration.incrementAndGet()
    }

    private fun recentlyMissingAudio(key: String): Boolean =
        audioMisses.get(key)?.let { SystemClock.elapsedRealtime() - it < AUDIO_MISS_TTL_MS } == true

    private fun recentlyMissingPkg(key: String): Boolean =
        pkgMisses.get(key)?.let { SystemClock.elapsedRealtime() - it < PKG_MISS_TTL_MS } == true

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
        documentPermits = Semaphore(if (isLowRamDevice) 1 else 2)
    }

    fun cacheSizeBytes(): Long = cache.size().toLong() * 1024L

    fun trimToHalf() {
        cache.trimToSize((cache.maxSize() / 2).coerceAtLeast(1024))
        dirArtworkCache.trimToSize(16)
    }

    fun clear() {
        bumpAudioGeneration()
        cache.evictAll()
        dirArtworkCache.evictAll()
        negativeCache.evictAll()
        audioMisses.evictAll()
        pkgMisses.evictAll()
    }

    /** Explicit audio refresh must re-check external tags, sibling encodings and sidecars. */
    fun refreshAudioArtwork() {
        bumpAudioGeneration()
        dirArtworkCache.evictAll()
        cache.snapshot().keys.filter { it.startsWith("art:") || it.startsWith("artbytes:") }
            .forEach { cache.remove(it) }
        audioMisses.evictAll()
    }

    fun invalidatePath(path: String) {
        val normalized = ImageFormatSniffer.classifySource(path).normalizedSource
        val toEvict = cache.snapshot().keys.filter { it.contains(":$normalized:") }
        toEvict.forEach { cache.remove(it) }
        val negToEvict = negativeCache.snapshot().keys.filter { it.contains(":$normalized:") }
        negToEvict.forEach { negativeCache.remove(it) }
        audioMisses.snapshot().keys.filter { it.contains(":$normalized:") }.forEach { audioMisses.remove(it) }
        pkgMisses.snapshot().keys.filter { it.contains(":$normalized:") }.forEach { pkgMisses.remove(it) }
        File(normalized).parent?.let { dirArtworkCache.remove(it) }
        bumpAudioGeneration()
    }

    fun invalidateAudioDirectory(parentPath: String) {
        val trimmed = parentPath.trimEnd('/')
        val prefix = "$trimmed/"
        dirArtworkCache.remove(parentPath)
        dirArtworkCache.remove(trimmed)
        cache.snapshot().keys.filter { it.startsWith("art:") && it.contains(prefix) }.forEach { cache.remove(it) }
        audioMisses.snapshot().keys.filter { it.startsWith("art:") && it.contains(prefix) }.forEach { audioMisses.remove(it) }
        bumpAudioGeneration()
    }

    /**
     * Decodes and caches raw Media3 artwork bytes using the single shared LruCache so players
     * never maintain parallel caches or re-decode identical cover images on the UI thread.
     */
    suspend fun decodeArtworkBytes(
        bytes: ByteArray?,
        cacheKey: String?,
        reqSizePx: Int = 512
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (bytes == null || bytes.isEmpty()) return@withContext null
        val bucketPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx)
        val key = if (!cacheKey.isNullOrBlank()) "artbytes:$cacheKey:$bucketPx" else null
        if (key != null) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        }
        val decoded = mediaRetrieverPermits.withPermit { decodeAudioPicture(bytes, bucketPx) }
        if (decoded != null && key != null) {
            cache.put(key, decoded)
        }
        decoded
    }

    private fun fingerprintKey(
        prefix: String,
        path: String,
        extra: String = "",
        context: Context? = null
    ): String {
        val src = ImageFormatSniffer.classifySource(path)
        val stamp = if (src.isContentUri) {
            queryContentStamp(context, src.normalizedSource)
        } else {
            val local = src.localFilePath?.let { File(it) }
            if (local != null && local.exists()) "${local.lastModified()}:${local.length()}" else "missing"
        }
        return if (extra.isEmpty()) "$prefix:${src.normalizedSource}:$stamp"
        else "$prefix:${src.normalizedSource}:$extra:$stamp"
    }

    private fun queryContentStamp(context: Context?, uriStr: String): String {
        if (context == null) return "uri"
        return runCatching {
            val uri = Uri.parse(uriStr)
            val cols = arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val sz = c.getColumnIndex(OpenableColumns.SIZE).let { if (it >= 0 && !c.isNull(it)) c.getLong(it) else -1L }
                    val lm = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).let { if (it >= 0 && !c.isNull(it)) c.getLong(it) else -1L }
                    if (sz >= 0L || lm >= 0L) "$lm:$sz" else "uri"
                } else "uri"
            } ?: "uri"
        }.getOrDefault("uri")
    }

    suspend fun loadImageThumbnail(
        path: String,
        reqSizePx: Int = 256,
        context: Context? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val src = ImageFormatSniffer.classifySource(path)
        if (!src.isAllowed) return@withContext null
        val bucketPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx)
        val key = fingerprintKey("img", path, bucketPx.toString())
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
            imagePermits.withPermit {
                coroutineContext.ensureActive()
                decodeImageThumbnailInternal(src.normalizedSource, src.isContentUri, src.localFilePath, bucketPx, context)?.also {
                    cache.put(key, it)
                }
            }
        }
    }

    private fun decodeImageThumbnailInternal(
        source: String,
        isContentUri: Boolean,
        localPath: String?,
        bucketPx: Int,
        context: Context?
    ): Bitmap? = runCatching {
        if (isContentUri && context == null) return null
        val localFile = localPath?.let { File(it) }
        if (!isContentUri && (localFile == null || !localFile.exists() || !localFile.isFile || localFile.length() == 0L)) {
            return null
        }

        val header = ByteArray(ImageFormatSniffer.HEADER_SNIFF_BYTES)
        val headerLen = runCatching {
            openStream(context, source, isContentUri, localFile)?.use { it.read(header) } ?: 0
        }.getOrDefault(0)
        val format = if (headerLen > 0) ImageFormatSniffer.sniffFormat(header, headerLen) else ImageFormat.UNKNOWN
        if (format == ImageFormat.SVG) return null
        val fileSize = localFile?.length() ?: -1L
        if (ImageFormatSniffer.isLikelyCorruptHeader(format, fileSize)) return null

        val preferredConfig = if (ImageFormatSniffer.prefersAlphaConfig(format)) {
            Bitmap.Config.ARGB_8888
        } else {
            Bitmap.Config.RGB_565
        }
        val exif = readExifTransformSafe(context, source, isContentUri, localFile)
        val targetMax = (bucketPx * 2).coerceAtMost(1024)
        val strategies = ImageFormatSniffer.planDecodeFallbackOrder(format, isContentUri)

        for (strategy in strategies) {
            val result = when (strategy) {
                DecodeStrategy.BITMAP_FACTORY_FILE -> localFile?.let { f ->
                    decodeBitmapFactoryFile(f.absolutePath, targetMax, preferredConfig, extraSampleFactor = 1)
                }
                DecodeStrategy.BITMAP_FACTORY_FD -> if (context != null && isContentUri) {
                    decodeBitmapFactoryFd(context, source, targetMax, preferredConfig, extraSampleFactor = 1)
                } else null
                DecodeStrategy.BITMAP_FACTORY_STREAM -> if (context != null && isContentUri) {
                    decodeBitmapFactoryStream(context, source, targetMax, preferredConfig, extraSampleFactor = 1)
                } else null
                DecodeStrategy.BITMAP_FACTORY_RGB565_RETRY -> {
                    if (isContentUri && context != null) {
                        decodeBitmapFactoryFd(context, source, targetMax, Bitmap.Config.RGB_565, extraSampleFactor = 2)
                            ?: decodeBitmapFactoryStream(context, source, targetMax, Bitmap.Config.RGB_565, extraSampleFactor = 2)
                    } else {
                        localFile?.let { f ->
                            decodeBitmapFactoryFile(f.absolutePath, targetMax, Bitmap.Config.RGB_565, extraSampleFactor = 2)
                        }
                    }
                }
                DecodeStrategy.IMAGE_DECODER_SW -> decodeWithImageDecoder(context, source, isContentUri, localFile, targetMax)
                DecodeStrategy.BYTE_BUFFER_RECOVER -> if (isContentUri && context != null) {
                    decodeOneShotStreamThumb(context, source, targetMax, preferredConfig)
                } else null
            }

            if (result != null) {
                val (bmp, effectiveExif) = when (strategy) {
                    DecodeStrategy.BYTE_BUFFER_RECOVER -> result
                    else -> result.first to ImageFormatSniffer.planExifRotationToApply(strategy, exif)
                }
                val oriented = applyExifSafe(bmp, effectiveExif)
                return scaleDown(oriented, bucketPx, recyclePrivateSource = true)
            }
        }
        null
    }.getOrNull()

    private fun openStream(context: Context?, source: String, isContentUri: Boolean, localFile: File?): InputStream? =
        if (isContentUri) {
            context?.contentResolver?.openInputStream(Uri.parse(source))
        } else {
            localFile?.let { FileInputStream(it) }
        }

    private fun readExifTransformSafe(
        context: Context?,
        source: String,
        isContentUri: Boolean,
        localFile: File?
    ): ExifTransform {
        val tag = runCatching {
            if (isContentUri) {
                context?.contentResolver?.openInputStream(Uri.parse(source))?.use {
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

    private fun decodeBitmapFactoryFile(
        path: String,
        maxDim: Int,
        config: Bitmap.Config,
        extraSampleFactor: Int
    ): Pair<Bitmap, ExifTransform>? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
        else {
            val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim, extraSampleFactor)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = config
            }
            BitmapFactory.decodeFile(path, opts)?.let { it to ExifTransform.NORMAL }
        }
    } catch (_: OutOfMemoryError) {
        if (extraSampleFactor < 4) {
            decodeBitmapFactoryFile(path, maxDim, Bitmap.Config.RGB_565, extraSampleFactor * 2)
        } else null
    } catch (_: Throwable) {
        null
    }

    private fun decodeBitmapFactoryFd(
        context: Context,
        source: String,
        maxDim: Int,
        config: Bitmap.Config,
        extraSampleFactor: Int
    ): Pair<Bitmap, ExifTransform>? = try {
        val pfd = context.contentResolver.openFileDescriptor(Uri.parse(source), "r") ?: return null
        pfd.use { descriptor ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim, extraSampleFactor)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = config
            }
            BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, opts)?.let { it to ExifTransform.NORMAL }
        }
    } catch (_: OutOfMemoryError) {
        if (extraSampleFactor < 4) {
            decodeBitmapFactoryFd(context, source, maxDim, Bitmap.Config.RGB_565, extraSampleFactor * 2)
        } else null
    } catch (_: Throwable) {
        null
    }

    private fun decodeBitmapFactoryStream(
        context: Context,
        source: String,
        maxDim: Int,
        config: Bitmap.Config,
        extraSampleFactor: Int
    ): Pair<Bitmap, ExifTransform>? = try {
        val uri = Uri.parse(source)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim, extraSampleFactor)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = config
        }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }?.let { it to ExifTransform.NORMAL }
    } catch (_: OutOfMemoryError) {
        if (extraSampleFactor < 4) {
            decodeBitmapFactoryStream(context, source, maxDim, Bitmap.Config.RGB_565, extraSampleFactor * 2)
        } else null
    } catch (_: Throwable) {
        null
    }

    private fun decodeWithImageDecoder(
        context: Context?,
        source: String,
        isContentUri: Boolean,
        localFile: File?,
        maxDim: Int
    ): Pair<Bitmap, ExifTransform>? = try {
        val imgSource = if (isContentUri) {
            val ctx = context ?: return null
            ImageDecoder.createSource(ctx.contentResolver, Uri.parse(source))
        } else {
            val f = localFile ?: return null
            ImageDecoder.createSource(f)
        }
        val bmp = ImageDecoder.decodeBitmap(imgSource) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val sample = ImageFormatSniffer.computeSafeSampleSize(info.size.width, info.size.height, maxDim)
            if (sample > 1) decoder.setTargetSampleSize(sample)
        }
        bmp to ExifTransform.NORMAL
    } catch (_: Throwable) {
        null
    }

    private fun decodeOneShotStreamThumb(
        context: Context,
        source: String,
        maxDim: Int,
        config: Bitmap.Config
    ): Pair<Bitmap, ExifTransform>? = try {
        val bytes = context.contentResolver.openInputStream(Uri.parse(source))?.use { input ->
            readBoundedBytes(input, MAX_THUMB_BUFFER_BYTES)
        } ?: return null
        val exifTag = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val exif = ExifTransform.fromExifTag(exifTag)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val bfBmp = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = config
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } else null
        if (bfBmp != null) {
            bfBmp to exif
        } else {
            val imgSource = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            val bmp = ImageDecoder.decodeBitmap(imgSource) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val sample = ImageFormatSniffer.computeSafeSampleSize(info.size.width, info.size.height, maxDim)
                if (sample > 1) decoder.setTargetSampleSize(sample)
            }
            // ImageDecoder already applied EXIF orientation.
            bmp to ExifTransform.NORMAL
        }
    } catch (_: Throwable) {
        null
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return if (total == 0) null else out.toByteArray()
    }

    private fun applyExifSafe(raw: Bitmap, transform: ExifTransform): Bitmap {
        if (transform == ExifTransform.NORMAL) return raw
        return try {
            val matrix = Matrix()
            if (transform.flipHorizontal) matrix.postScale(-1f, 1f)
            if (transform.rotationDegrees != 0) matrix.postRotate(transform.rotationDegrees.toFloat())
            val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (transformed !== raw) raw.recycle()
            transformed
        } catch (_: Throwable) {
            raw
        }
    }

    private fun videoFrame(retriever: MediaMetadataRetriever, px: Int): Bitmap? {
        // Keep the previous timestamp, then let Android choose a representative frame.
        for (time in longArrayOf(1_000_000L, -1L)) {
            val frame = runCatching {
                retriever.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, px, px)
            }.getOrNull()
            if (frame != null) return frame
        }
        // Retain compatibility with devices whose scaled decoder rejects this codec.
        return runCatching {
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?.let { scaleDown(it, px, recyclePrivateSource = true) }
        }.getOrNull()
    }

    suspend fun loadVideoThumbnail(path: String, context: Context? = null): Bitmap? =
        withContext(Dispatchers.IO) {
            val src = ImageFormatSniffer.classifySource(path)
            if (!src.isAllowed || (src.isContentUri && context == null)) return@withContext null
            val key = fingerprintKey("vid", path, context = context)
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
                mediaRetrieverPermits.withPermit {
                    val active = currentCoroutineContext()
                    active.ensureActive()
                    val uri = if (src.isContentUri) Uri.parse(src.normalizedSource) else null
                    val local = src.localFilePath?.let { File(it) }
                    val retriever = MediaMetadataRetriever()
                    val native = try {
                        if (uri != null) retriever.setDataSource(requireNotNull(context), uri)
                        else retriever.setDataSource(src.localFilePath ?: src.normalizedSource)
                        runCatching { retriever.embeddedPicture }.getOrNull()?.let { decodeAudioPicture(it, 256) }
                            ?: videoFrame(retriever, 256)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }
                    active.ensureActive()
                    val result = native ?: if (uri != null) {
                        runCatching {
                            context?.contentResolver?.loadThumbnail(uri, Size(256, 256), null)
                                ?.let { scaleDown(it, 256, recyclePrivateSource = true) }
                        }.getOrNull()
                    } else local?.let { file ->
                        LocalAudioArtworkReader.read(file, Runnable { active.ensureActive() })
                            ?.let { decodeAudioPicture(it, 256) }
                            ?: videoSidecar(file)
                    }
                    active.ensureActive()
                    result?.also { cache.put(key, it) }
                }
            }
        }

    private fun videoSidecar(file: File): Bitmap? {
        val parent = file.parentFile ?: return null
        val images = getDirArtworkIndex(parent)?.imagesByLowerStem ?: return null
        val stem = file.nameWithoutExtension.lowercase(Locale.ROOT)
        for (key in listOf("$stem-poster", "$stem.poster", "$stem.cover", stem)) {
            val name = images[key] ?: continue
            val image = File(parent, name)
            if (image.isFile && image.length() in 64L..MAX_THUMB_BUFFER_BYTES.toLong()) {
                decodeSampledFile(image, 256)?.let { return it }
            }
        }
        return null
    }

    suspend fun loadAudioArtwork(
        path: String,
        context: Context? = null,
        reqSizePx: Int = 256,
        embeddedBytes: ByteArray? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val src = ImageFormatSniffer.classifySource(path)
        if (!src.isAllowed) return@withContext null
        val bucketPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx)
        val key = fingerprintKey("art", path, "$bucketPx:${audioGeneration.get()}", context)
        // Explicit session artwork must not join a path-only flight that may return a miss.
        if (embeddedBytes != null && embeddedBytes.isNotEmpty()) {
            val supplied = mediaRetrieverPermits.withPermit {
                decodeAudioPicture(embeddedBytes, bucketPx)
            }
            if (supplied != null) {
                cache.put(key, supplied)
                audioMisses.remove(key)
                return@withContext supplied
            }
        }
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        if (recentlyMissingAudio(key)) return@withContext null
        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
            if (recentlyMissingAudio(key)) return@awaitOrLaunch null
            mediaRetrieverPermits.withPermit {
                currentCoroutineContext().ensureActive()
                if (src.isContentUri && context == null) return@withPermit null

                val operationContext = currentCoroutineContext()
                val checkActive = Runnable { operationContext.ensureActive() }
                val local = src.localFilePath?.let { File(it) }

                // Read real embedded images directly from their container, including
                // WAV ID3 chunks after the audio payload, FLAC PICTURE and Ogg/MP4/APEv2 tags.
                // A SAF provider may expose only a pipe; the platform fallback covers it.
                val fromContainer = try {
                    val bytes = if (local != null) {
                        LocalAudioArtworkReader.read(local, checkActive)
                    } else if (src.isContentUri && context != null) {
                        context.contentResolver.openAssetFileDescriptor(Uri.parse(src.normalizedSource), "r")
                            ?.use { descriptor ->
                                descriptor.createInputStream().use { input ->
                                    LocalAudioArtworkReader.read(
                                        input.channel, descriptor.startOffset, descriptor.declaredLength, checkActive
                                    )
                                }
                            }
                    } else null
                    bytes?.let { decodeAudioPicture(it, bucketPx) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                operationContext.ensureActive()

                // Independent Android extractor fallback for containers or tag variants
                // the bounded local reader cannot interpret.
                fun readEmbedded(setSource: (MediaMetadataRetriever) -> Unit): Bitmap? = runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        setSource(retriever)
                        retriever.embeddedPicture?.let { decodeAudioPicture(it, bucketPx) }
                    } finally {
                        runCatching { retriever.release() }
                    }
                }.getOrNull()

                val fromRetriever = if (fromContainer != null) null else if (src.isContentUri) {
                    val uri = Uri.parse(src.normalizedSource)
                    readEmbedded { it.setDataSource(context!!, uri) }
                        ?: runCatching {
                            context!!.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                                readEmbedded { it.setDataSource(fd.fileDescriptor) }
                            }
                        }.getOrNull()
                } else {
                    readEmbedded { it.setDataSource(src.localFilePath ?: src.normalizedSource) }
                        ?: local?.let { file ->
                            runCatching {
                                FileInputStream(file).use { input ->
                                    readEmbedded { it.setDataSource(input.fd) }
                                }
                            }.getOrNull()
                        }
                }
                operationContext.ensureActive()

                // Never invent an image: use the actual cover of this track, its exact or
                // stripped-qualifier sidecar, an unambiguous same-track audio/video sibling,
                // MediaStore album metadata, or a verified dedicated album folder cover.
                val resolved = fromContainer ?: fromRetriever
                    ?: local?.let { findLocalAudioSidecarArtwork(it.path, bucketPx, exactOnly = true) }
                    ?: local?.let { file ->
                        LocalAudioArtworkReader.readMatchingVariant(file, checkActive)
                            ?.let { decodeAudioPicture(it, bucketPx) }
                            ?: findCanonicalAudioSiblingArtwork(file, bucketPx, checkActive)
                    }
                    ?: local?.let { file ->
                        findLocalVideoSiblingArtwork(file, bucketPx, checkActive)
                    }
                    ?: context?.let {
                        loadAudioThumbnailViaResolver(
                            it, src.normalizedSource, src.isContentUri, src.localFilePath, bucketPx, checkActive
                        )
                    }
                    ?: local?.let { findLocalAudioSidecarArtwork(it.path, bucketPx, exactOnly = false) }
                currentCoroutineContext().ensureActive()
                // Do not overwrite a cover supplied by the playback session during this flight.
                cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withPermit it }
                if (resolved != null) {
                    cache.put(key, resolved)
                    audioMisses.remove(key)
                } else {
                    audioMisses.put(key, SystemClock.elapsedRealtime())
                }
                resolved
            }
        }
    }

    private fun decodeAudioPicture(bytes: ByteArray, bucketPx: Int): Bitmap? = runCatching {
        if (bytes.isEmpty() || bytes.size > MAX_THUMB_BUFFER_BYTES) return@runCatching null
        val bitmap = decodeSampledBytes(bytes, bucketPx) ?: runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val ratio = minOf(1f, bucketPx.toFloat() / maxOf(width, height).coerceAtLeast(1))
                decoder.setTargetSize((width * ratio).toInt().coerceAtLeast(1), (height * ratio).toInt().coerceAtLeast(1))
            }
        }.getOrNull()
        bitmap?.let { scaleDown(it, bucketPx, recyclePrivateSource = true) }
    }.getOrNull()

    private fun getDirArtworkIndex(parent: File): DirArtworkIndex? {
        val dirPath = parent.absolutePath
        val dirMtime = parent.lastModified()
        dirArtworkCache.get(dirPath)?.takeIf { it.dirModified == dirMtime }?.let { return it }

        val names = runCatching { parent.list() }.getOrNull() ?: return null
        if (names.size > MAX_DIR_SCAN_ENTRIES) return null

        val imagesByStem = HashMap<String, String>()
        val videosByStem = HashMap<String, String>()
        val audiosByCanon = HashMap<String, MutableList<String>>()
        var audioCount = 0
        var imageCount = 0
        var otherCount = 0
        var coverCandidate: String? = null
        val safeAlbumDir = AudioArtworkRules.isSafeAlbumFolderName(parent.name)

        for (name in names) {
            if (name.isEmpty() || name.startsWith(".")) continue
            val dot = name.lastIndexOf('.')
            val stem = if (dot > 0) name.substring(0, dot) else name
            val extLow = if (dot > 0 && dot < name.length - 1) name.substring(dot + 1).lowercase(Locale.ROOT) else ""
            val kind = FileTypeClassifier.classify(name, isDirectory = false)
            when (kind) {
                FileKind.AUDIO -> {
                    audioCount++
                    val canonical = LocalAudioArtworkReader.stripTrackVariantQualifiers(stem).lowercase(Locale.ROOT)
                    if (AudioArtworkRules.isSafeCanonicalStem(canonical)) {
                        val bucket = audiosByCanon.getOrPut(canonical) { ArrayList(2) }
                        if (bucket.size < 6) bucket.add(name)
                    }
                }
                FileKind.IMAGE -> {
                    imageCount++
                    if (extLow in AudioArtworkRules.SIDECAR_EXTENSIONS && stem.isNotBlank()) {
                        val lowStem = stem.lowercase(Locale.ROOT)
                        imagesByStem.putIfAbsent(lowStem, name)
                        if (safeAlbumDir && coverCandidate == null && lowStem in AudioArtworkRules.ALBUM_COVER_BASENAMES) {
                            coverCandidate = name
                        }
                    }
                }
                FileKind.VIDEO -> {
                    otherCount++
                    if (extLow in AudioArtworkRules.VIDEO_SIBLING_EXTENSIONS && stem.isNotBlank()) {
                        videosByStem.putIfAbsent(stem.lowercase(Locale.ROOT), name)
                    }
                }
                else -> {
                    if (extLow.isNotEmpty()) otherCount++
                }
            }
        }

        val verifiedAlbumCover = if (
            coverCandidate != null &&
            AudioArtworkRules.hasAlbumFolderEvidence(parent.name, audioCount, imageCount, otherCount)
        ) {
            coverCandidate
        } else null

        return DirArtworkIndex(
            dirModified = dirMtime,
            imagesByLowerStem = imagesByStem,
            videosByLowerStem = videosByStem,
            audiosByCanonicalStem = audiosByCanon,
            albumCoverName = verifiedAlbumCover
        ).also { dirArtworkCache.put(dirPath, it) }
    }

    private fun findLocalAudioSidecarArtwork(audioPath: String, bucketPx: Int, exactOnly: Boolean): Bitmap? {
        val audioFile = File(audioPath)
        val parent = audioFile.parentFile ?: return null
        if (!parent.exists() || !parent.isDirectory) return null
        val baseName = audioFile.nameWithoutExtension

        if (exactOnly) {
            val candidateStems = AudioArtworkRules.candidateTrackStems(baseName)
            if (candidateStems.isEmpty()) return null
            val dirIndex by lazy(LazyThreadSafetyMode.NONE) { getDirArtworkIndex(parent) }
            for ((index, stem) in candidateStems.withIndex()) {
                for (ext in AudioArtworkRules.SIDECAR_EXTENSIONS) {
                    for (variant in listOf(ext, ext.uppercase(Locale.ROOT))) {
                        val direct = File(parent, "$stem.$variant")
                        if (direct.isFile && direct.length() in 64L..(12L * 1024L * 1024L)) {
                            decodeSampledFile(direct, bucketPx)?.let { return it }
                        }
                    }
                }
                // Try exact track sidecars before dropping version/take qualifiers.
                val images = dirIndex?.imagesByLowerStem ?: continue
                val keys = if (index == 0) listOf(stem, audioFile.name, "$stem.cover", "$stem.front")
                    else listOf(stem)
                for (key in keys) {
                    val name = images[key.lowercase(Locale.ROOT)] ?: continue
                    val image = File(parent, name)
                    if (image.isFile && image.length() in 64L..(12L * 1024L * 1024L)) {
                        decodeSampledFile(image, bucketPx)?.let { return it }
                    }
                }
            }
            return null
        }

        // Conservative album folder cover (rejected in Downloads, WhatsApp, DCIM, mixed folders).
        if (!AudioArtworkRules.isSafeAlbumFolderName(parent.name)) return null
        val dirIndex = getDirArtworkIndex(parent) ?: return null
        val coverName = dirIndex.albumCoverName ?: return null
        val candidate = File(parent, coverName)
        if (!candidate.isFile || candidate.length() !in 64L..(12L * 1024L * 1024L)) return null
        return decodeSampledFile(candidate, bucketPx)
    }

    private fun findCanonicalAudioSiblingArtwork(
        audioFile: File,
        bucketPx: Int,
        checkActive: Runnable
    ): Bitmap? {
        val parent = audioFile.parentFile ?: return null
        val canonical = LocalAudioArtworkReader.stripTrackVariantQualifiers(audioFile.nameWithoutExtension)
            .lowercase(Locale.ROOT)
        if (!AudioArtworkRules.isSafeCanonicalStem(canonical)) return null
        val dirIndex = getDirArtworkIndex(parent) ?: return null
        val siblings = dirIndex.audiosByCanonicalStem[canonical] ?: return null
        if (siblings.size <= 1) return null

        var bestBytes: ByteArray? = null
        var bestFile: File? = null
        var checked = 0
        for (sibName in siblings) {
            checkActive.run()
            if (sibName.equals(audioFile.name, ignoreCase = true)) continue
            val sibFile = File(parent, sibName)
            if (!sibFile.isFile) continue
            if (++checked > 4) break
            val art = LocalAudioArtworkReader.read(sibFile, checkActive)
            if (art != null) {
                if (bestBytes != null && !bestBytes.contentEquals(art)) return null
                bestBytes = art
            } else {
                val sibSidecarName = dirIndex.imagesByLowerStem[sibFile.nameWithoutExtension.lowercase(Locale.ROOT)]
                val sibSidecar = sibSidecarName?.let { File(parent, it) }
                    ?.takeIf { it.isFile && it.length() in 64L..(12L * 1024L * 1024L) }
                if (sibSidecar != null) {
                    if (bestFile != null && bestFile.absolutePath != sibSidecar.absolutePath) return null
                    bestFile = sibSidecar
                }
            }
        }
        bestBytes?.let { decodeAudioPicture(it, bucketPx) }?.let { return it }
        return bestFile?.let { decodeSampledFile(it, bucketPx) }
    }

    /**
     * Reuses the caller's already-acquired mediaRetrieverPermits slot to extract cover art
     * or a representative sync frame from a same-stem sibling video in the same folder
     * (e.g. an extracted .m4a/_Audio.wav clip next to its source .mp4).
     */
    private fun findLocalVideoSiblingArtwork(
        audioFile: File,
        bucketPx: Int,
        checkActive: Runnable
    ): Bitmap? {
        val parent = audioFile.parentFile ?: return null
        if (!parent.exists() || !parent.isDirectory) return null
        val candidateStems = AudioArtworkRules.candidateTrackStems(audioFile.nameWithoutExtension)
        if (candidateStems.isEmpty()) return null

        var videoFile: File? = null
        for (stem in candidateStems) {
            for (ext in AudioArtworkRules.VIDEO_SIBLING_EXTENSIONS) {
                for (variant in listOf(ext, ext.uppercase(Locale.ROOT))) {
                    val f = File(parent, "$stem.$variant")
                    if (f.isFile && f.length() > 256L) {
                        videoFile = f
                        break
                    }
                }
                if (videoFile != null) break
            }
            if (videoFile != null) break
        }
        if (videoFile == null) {
            val dirIndex = getDirArtworkIndex(parent)
            if (dirIndex != null) {
                for (stem in candidateStems) {
                    val matched = dirIndex.videosByLowerStem[stem.lowercase(Locale.ROOT)] ?: continue
                    val f = File(parent, matched)
                    if (f.isFile && f.length() > 256L) {
                        videoFile = f
                        break
                    }
                }
            }
        }
        val targetVideo = videoFile ?: return null
        checkActive.run()
        LocalAudioArtworkReader.read(targetVideo, checkActive)
            ?.let { decodeAudioPicture(it, bucketPx) }
            ?.let { return it }

        val retriever = MediaMetadataRetriever()
        return runCatching {
            checkActive.run()
            retriever.setDataSource(targetVideo.absolutePath)
            retriever.embeddedPicture?.let { decodeAudioPicture(it, bucketPx) }
                ?: videoFrame(retriever, bucketPx)
        }.also {
            runCatching { retriever.release() }
        }.getOrNull()
    }

    private fun decodeSampledFile(file: File, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val bfBitmap = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim * 2)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } else null
        val decoded = bfBitmap ?: runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val w = info.size.width
                val h = info.size.height
                val ratio = minOf(1f, (maxDim * 2).toFloat() / maxOf(w, h).coerceAtLeast(1))
                decoder.setTargetSize((w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1))
            }
        }.getOrNull()
        decoded?.let { scaleDown(it, maxDim, recyclePrivateSource = true) }
    }.getOrNull()

    private fun loadAudioThumbnailViaResolver(
        context: Context,
        source: String,
        isContentUri: Boolean,
        localPath: String?,
        bucketPx: Int,
        checkActive: Runnable
    ): Bitmap? {
        val resolver = context.contentResolver
        fun thumbnail(uri: Uri): Bitmap? {
            checkActive.run()
            return runCatching {
                resolver.loadThumbnail(uri, Size(bucketPx, bucketPx), CancellationSignal())
                    .let { scaleDown(it, bucketPx, recyclePrivateSource = true) }
            }.getOrNull()
        }
        data class AudioRow(val id: Long, val albumId: Long, val volume: String?, val albumName: String?)

        val mediaUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val targetUri = if (isContentUri) Uri.parse(source) else mediaUri
        if (isContentUri) {
            thumbnail(targetUri)?.let { return it }
            if (targetUri.authority != MediaStore.AUTHORITY) return null
        }
        // Resolve the actual MediaStore row and album ID, not an arbitrary image
        // from the folder; providers which do not expose albums simply fall back.
        val row = runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.MediaColumns.VOLUME_NAME,
                MediaStore.Audio.Media.ALBUM
            )
            if (!isContentUri && localPath == null) return null
            resolver.query(
                targetUri,
                projection,
                if (isContentUri) null else "${MediaStore.Audio.Media.DATA}=?",
                if (isContentUri) null else arrayOf(localPath!!),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) AudioRow(cursor.getLong(0), cursor.getLong(1), cursor.getString(2), cursor.getString(3)) else null
            }
        }.getOrNull()
        if (row == null) {
            // Preserve the original track-only lookup on providers that reject extra columns.
            if (isContentUri || localPath == null) return null
            val id = runCatching {
                resolver.query(
                    mediaUri, arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DATA}=?", arrayOf(localPath), null
                )?.use { if (it.moveToFirst()) it.getLong(0) else null }
            }.getOrNull() ?: return null
            return thumbnail(ContentUris.withAppendedId(mediaUri, id))
        }
        val volume = row.volume?.takeIf { it.isNotBlank() }
        val specificMediaUri = volume?.let {
            runCatching { MediaStore.Audio.Media.getContentUri(it) }.getOrNull()
        }
        val volumeMediaUri = specificMediaUri ?: mediaUri
        val trackUri = ContentUris.withAppendedId(volumeMediaUri, row.id)
        thumbnail(trackUri)?.let { return it }
        if (row.albumId <= 0L || volume == null || specificMediaUri == null ||
            volume == MediaStore.VOLUME_EXTERNAL || row.albumName.isNullOrBlank() || row.albumName.equals("<unknown>", ignoreCase = true)
        ) return null
        val albumUri = runCatching {
            ContentUris.withAppendedId(MediaStore.Audio.Albums.getContentUri(volume), row.albumId)
        }.getOrNull()
        albumUri?.let { thumbnail(it) }?.let { return it }

        // Only a known, identical MediaStore album ID on the same volume qualifies.
        // Collect at most four peers and close the cursor before extracting artwork.
        val peers: List<Pair<Long, String?>> = runCatching {
            resolver.query(
                volumeMediaUri,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA),
                "${MediaStore.Audio.Media.ALBUM_ID}=? AND ${MediaStore.Audio.Media._ID}!=?",
                arrayOf(row.albumId.toString(), row.id.toString()),
                "${MediaStore.Audio.Media._ID} ASC"
            )?.use { cursor ->
                buildList<Pair<Long, String?>> {
                    while (size < 4 && cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1))
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
        for ((peerId, peerPath) in peers) {
            checkActive.run()
            val peerSource = peerPath?.let { ImageFormatSniffer.classifySource(it) }
            val embedded = peerSource?.takeIf { it.isAllowed }?.localFilePath
                ?.let { LocalAudioArtworkReader.read(File(it), checkActive) }
                ?.let { decodeAudioPicture(it, bucketPx) }
            if (embedded != null) return embedded
            thumbnail(ContentUris.withAppendedId(volumeMediaUri, peerId))?.let { return it }
        }
        return null
    }

    suspend fun loadPackageFileIcon(
        apkPath: String,
        context: Context,
        reqSizePx: Int = 192
    ): Bitmap? = withContext(Dispatchers.IO) {
        val src = ImageFormatSniffer.classifySource(apkPath)
        if (!src.isAllowed) return@withContext null
        val targetPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx).coerceIn(96, 512)
        val key = fingerprintKey("apkicon", apkPath, targetPx.toString(), context)
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        if (recentlyMissingPkg(key)) return@withContext null

        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
            imagePermits.withPermit {
                val activeCtx = currentCoroutineContext()
                val checkActive = Runnable { activeCtx.ensureActive() }
                var stagedTmp: File? = null
                try {
                    val file: File? = if (src.isContentUri) {
                        val meta = ExternalUriResolver.queryMeta(context, Uri.parse(src.normalizedSource), null)
                        if (!PackageIconExtractor.isSupportedPackageFileName(meta.displayName) &&
                            meta.mimeType != "application/vnd.android.package-archive"
                        ) {
                            return@withPermit null
                        }
                        stagedTmp = ExternalUriResolver.stageToPrivateCache(
                            context,
                            Uri.parse(src.normalizedSource),
                            meta.mimeType,
                            maxBytes = 192L * 1024L * 1024L
                        ).getOrNull()?.first
                        stagedTmp
                    } else {
                        val local = src.localFilePath?.let { File(it) }
                        if (local == null || !local.isFile || !PackageIconExtractor.isSupportedPackageFileName(local.name)) {
                            return@withPermit null
                        }
                        local
                    }
                    if (file == null || !file.isFile || file.length() <= 0L) {
                        return@withPermit null
                    }

                    val loaded = decodePackageIconAllStages(file, context, targetPx, checkActive)
                    if (loaded != null && !loaded.isRecycled) {
                        cache.put(key, loaded)
                    } else if (file.length() > 0L) {
                        pkgMisses.put(key, SystemClock.elapsedRealtime())
                    }
                    loaded
                } finally {
                    stagedTmp?.let { runCatching { it.delete() } }
                }
            }
        }
    }

    private fun decodePackageIconAllStages(
        file: File,
        context: Context,
        targetPx: Int,
        checkActive: Runnable
    ): Bitmap? {
        val pm = context.packageManager
        val lowerName = file.name.lowercase(Locale.ROOT)
        val isPlainApk = lowerName.endsWith(".apk")

        // Stage 1: For container formats (.xapk, .apks, .apkm, .aab), extract direct/ARSC icon first.
        var extracted: PackageIconExtractor.ExtractedPackageIcon? = null
        if (!isPlainApk) {
            extracted = PackageIconExtractor.extract(file, checkActive)
            decodeExtractedPackageIcon(extracted, targetPx)?.let { return it }
        }

        checkActive.run()

        // Stage 2: Native PackageManager archive resolution (with sibling or inner split wiring).
        if (isPlainApk) {
            loadStandaloneApkViaPackageManager(file, context, pm, targetPx)?.let { return it }
            extracted = PackageIconExtractor.extract(file, checkActive)
            // Retry with explicit roundIconResId / iconResId from AXML if PM missed it
            if (extracted != null && (extracted.roundIconResId != 0 || extracted.iconResId != 0)) {
                loadStandaloneApkViaPackageManager(
                    file, context, pm, targetPx, extracted.roundIconResId, extracted.iconResId
                )?.let { return it }
            }
        } else if (extracted != null && !extracted.innerBaseApkEntry.isNullOrBlank()) {
            // VectorDrawable-only split bundle: materialize base + top density split briefly for PM
            loadContainerVectorIconViaPackageManager(file, extracted, context, pm, targetPx)?.let { return it }
        }

        checkActive.run()

        // Stage 3: Pure-JVM AXML + ARSC + AdaptiveIcon + mipmap raster extraction for standalone .apk
        if (isPlainApk) {
            decodeExtractedPackageIcon(extracted, targetPx)?.let { return it }
        }

        // Stage 4: Installed-application icon fallback when package is already installed on device
        // (covers split_config.arm64_v8a.apk modules and resource-stripped updates in Download).
        val pkgName = extracted?.packageName ?: runCatching {
            if (isPlainApk) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))?.packageName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
                }
            } else null
        }.getOrNull()

        if (!pkgName.isNullOrBlank()) {
            val installedDrawable = runCatching { pm.getApplicationIcon(pkgName) }.getOrNull()
            if (installedDrawable != null && !isSystemDefaultIcon(pm, installedDrawable)) {
                return drawableToBitmap(installedDrawable, targetPx)
            }
        }

        return null
    }

    private fun decodeExtractedPackageIcon(
        extracted: PackageIconExtractor.ExtractedPackageIcon?,
        targetPx: Int
    ): Bitmap? {
        if (extracted == null) return null
        if (extracted.hasDirectRaster()) {
            decodeSampledBytes(extracted.imageBytes, targetPx)?.let { bmp ->
                return scaleDown(bmp, targetPx, recyclePrivateSource = true)
            }
        }
        if (extracted.hasAdaptiveLayers()) {
            val fg = decodeSampledBytes(extracted.foregroundBytes, (targetPx * 1.6f).toInt()) ?: return null
            val bg = extracted.backgroundBytes?.let { decodeSampledBytes(it, (targetPx * 1.6f).toInt()) }
            val out = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawColor(extracted.backgroundColor ?: 0xFFFFFFFF.toInt())
            // AdaptiveIcon layers are authored on a 108dp canvas with central 72dp visible safe zone.
            val inset = -targetPx * 0.25f
            val layerRect = RectF(inset, inset, targetPx - inset, targetPx - inset)
            if (bg != null && !bg.isRecycled) {
                canvas.drawBitmap(bg, null, layerRect, paint)
                bg.recycle()
            }
            if (!fg.isRecycled) {
                canvas.drawBitmap(fg, null, layerRect, paint)
                fg.recycle()
            }
            return out
        }
        return null
    }

    private fun loadStandaloneApkViaPackageManager(
        apkFile: File,
        context: Context,
        pm: PackageManager,
        targetPx: Int,
        hintRoundIconId: Int = 0,
        hintIconId: Int = 0
    ): Bitmap? = runCatching {
        val path = apkFile.absolutePath
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, PackageManager.GET_META_DATA)
        } ?: return null

        val appInfo = info.applicationInfo ?: return null
        appInfo.sourceDir = path
        appInfo.publicSourceDir = path

        // Wire sibling density split APKs in the same folder when present
        val parent = apkFile.parentFile
        if (parent != null && parent.isDirectory) {
            val siblingSplits = parent.listFiles()
                ?.filter {
                    it.isFile && it.absolutePath != path &&
                        it.name.lowercase(Locale.ROOT).let { n ->
                            n.endsWith(".apk") && (n.startsWith("split_config.") || n.startsWith("config."))
                        }
                }
                ?.take(6)
                ?.map { it.absolutePath }
                .orEmpty()
            if (siblingSplits.isNotEmpty() && appInfo.splitSourceDirs.isNullOrEmpty()) {
                val arr = siblingSplits.toTypedArray()
                appInfo.splitSourceDirs = arr
                appInfo.splitPublicSourceDirs = arr
            }
        }

        val res = runCatching { pm.getResourcesForApplication(appInfo) }.getOrNull()
        val candidateIds = intArrayOf(hintRoundIconId, appInfo.icon, hintIconId).filter { it != 0 }.distinct()
        for (resId in candidateIds) {
            val hiRes = res?.let {
                runCatching { it.getDrawableForDensity(resId, DisplayMetrics.DENSITY_XXXHIGH, context.theme) }.getOrNull()
                    ?: runCatching { it.getDrawableForDensity(resId, DisplayMetrics.DENSITY_XXHIGH, null) }.getOrNull()
            }
            if (hiRes != null && !isSystemDefaultIcon(pm, hiRes)) {
                return drawableToBitmap(hiRes, targetPx)
            }
        }

        val fallbackDrawable = runCatching { appInfo.loadUnbadgedIcon(pm) }.getOrNull()
            ?: runCatching { appInfo.loadIcon(pm) }.getOrNull()
            ?: return null
        if (isSystemDefaultIcon(pm, fallbackDrawable)) {
            return null
        }
        drawableToBitmap(fallbackDrawable, targetPx)
    }.getOrNull()

    private fun loadContainerVectorIconViaPackageManager(
        containerFile: File,
        extracted: PackageIconExtractor.ExtractedPackageIcon,
        context: Context,
        pm: PackageManager,
        targetPx: Int
    ): Bitmap? {
        val baseEntry = extracted.innerBaseApkEntry ?: return null
        val tmpDir = File(context.cacheDir, "pkg_icons/${System.nanoTime()}").apply { mkdirs() }
        return try {
            ZipFile(containerFile).use { zip ->
                val baseTmp = File(tmpDir, "base.apk")
                if (!copyZipEntryBounded(zip, baseEntry, baseTmp, 96L * 1024L * 1024L)) return null
                val splitPaths = ArrayList<String>(2)
                for (spEntry in extracted.innerDensitySplitEntries.take(2)) {
                    val spTmp = File(tmpDir, "split_${splitPaths.size}.apk")
                    if (copyZipEntryBounded(zip, spEntry, spTmp, 48L * 1024L * 1024L)) {
                        splitPaths.add(spTmp.absolutePath)
                    }
                }
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(baseTmp.absolutePath, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(baseTmp.absolutePath, 0)
                }
                val appInfo = info?.applicationInfo?.apply {
                    sourceDir = baseTmp.absolutePath
                    publicSourceDir = baseTmp.absolutePath
                    if (splitPaths.isNotEmpty()) {
                        val arr = splitPaths.toTypedArray()
                        splitSourceDirs = arr
                        splitPublicSourceDirs = arr
                    }
                } ?: return null
                val drawable = runCatching { appInfo.loadUnbadgedIcon(pm) }.getOrNull()
                    ?: runCatching { appInfo.loadIcon(pm) }.getOrNull()
                    ?: return null
                if (isSystemDefaultIcon(pm, drawable)) null else drawableToBitmap(drawable, targetPx)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    private fun copyZipEntryBounded(zip: ZipFile, entryName: String, dest: File, maxBytes: Long): Boolean =
        runCatching {
            val ze = zip.getEntry(entryName) ?: return false
            if (ze.size > maxBytes) return false
            val buf = ByteArray(32 * 1024)
            var total = 0L
            zip.getInputStream(ze).use { input ->
                FileOutputStream(dest).use { out ->
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        total += n
                        if (total > maxBytes) return false
                        out.write(buf, 0, n)
                    }
                }
            }
            total > 0L
        }.getOrDefault(false)

    private fun isSystemDefaultIcon(pm: PackageManager, candidate: Drawable): Boolean = runCatching {
        val defSig = cachedDefaultIconSig ?: computeIconSignature(pm.defaultActivityIcon).also {
            cachedDefaultIconSig = it
        }
        val candSig = computeIconSignature(candidate)
        defSig.contentEquals(candSig)
    }.getOrDefault(false)

    private fun computeIconSignature(drawable: Drawable): IntArray {
        val s = 24
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawable.setBounds(0, 0, s, s)
        drawable.draw(c)
        val px = IntArray(s * s)
        bmp.getPixels(px, 0, s, 0, 0, s, s)
        bmp.recycle()
        return px
    }

    suspend fun loadAppIcon(
        context: Context,
        packageName: String,
        reqSizePx: Int = 192
    ): Bitmap? =
        withContext(Dispatchers.IO) {
            val targetPx = reqSizePx.coerceIn(96, 384)
            val key = "app:$packageName:$targetPx"
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
                imagePermits.withPermit {
                    coroutineContext.ensureActive()
                    runCatching {
                        val drawable = context.packageManager.getApplicationIcon(packageName)
                        drawableToBitmap(drawable, targetPx).also { cache.put(key, it) }
                    }.getOrNull()
                }
            }
        }

    /**
     * Renders or extracts a Moon+ Reader Pro style cover/first-page thumbnail for documents
     * (PDF, EPUB, CBZ, DOCX, PPTX, XLSX, ODT/ODS/ODP, DOC, RTF, TXT, MD, CSV, HTML) into the
     * shared bounded LruCache with single-flight deduplication and bounded concurrency.
     */
    suspend fun loadDocumentCover(
        path: String,
        reqSizePx: Int = 256,
        context: Context? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val src = ImageFormatSniffer.classifySource(path)
        if (!src.isAllowed) return@withContext null
        val bucketPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx)
        val key = fingerprintKey("doccover", path, bucketPx.toString(), context)
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        if (negativeCache.get(key) == true) return@withContext null
        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
            documentPermits.withPermit {
                val activeCtx = currentCoroutineContext()
                val checkActive = Runnable { activeCtx.ensureActive() }
                val rendered = runCatching {
                    DocumentCoverRenderer.renderCover(src, bucketPx, context, checkActive)
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                }.getOrNull()
                if (rendered != null && !rendered.isRecycled) {
                    cache.put(key, rendered)
                } else {
                    negativeCache.put(key, true)
                }
                rendered
            }
        }
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim * 2)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            return scaleDown(drawable.bitmap, sizePx, recyclePrivateSource = false)
        }
        if (drawable is android.graphics.drawable.AdaptiveIconDrawable) {
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xFFFFFFFF.toInt())
            val inset = (-sizePx * 0.25f).toInt()
            val expandMax = sizePx - inset
            drawable.background?.let { bg ->
                bg.setBounds(inset, inset, expandMax, expandMax)
                bg.draw(canvas)
            }
            drawable.foreground?.let { fg ->
                fg.setBounds(inset, inset, expandMax, expandMax)
                fg.draw(canvas)
            }
            return bitmap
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
