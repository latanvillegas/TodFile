package com.example.data

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import com.example.core.fs.AudioArtworkRules
import com.example.core.fs.DecodeStrategy
import com.example.core.fs.ExifTransform
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.ImageFormat
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.SingleFlightGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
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

    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    private val defaultCacheSizeKb = (maxMemoryKb / 10).coerceIn(4 * 1024, 24 * 1024)

    @Volatile
    private var imagePermits = Semaphore(4)

    @Volatile
    private var mediaRetrieverPermits = Semaphore(2)

    private val cache = object : LruCache<String, Bitmap>(defaultCacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int =
            if (bitmap.isRecycled) 0 else bitmap.byteCount / 1024
    }

    private val negativeCache = LruCache<String, Boolean>(512)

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
        negativeCache.evictAll()
    }

    fun invalidatePath(path: String) {
        val normalized = ImageFormatSniffer.classifySource(path).normalizedSource
        val toEvict = cache.snapshot().keys.filter { it.contains(":$normalized:") }
        toEvict.forEach { cache.remove(it) }
        val negToEvict = negativeCache.snapshot().keys.filter { it.contains(":$normalized:") }
        negToEvict.forEach { negativeCache.remove(it) }
    }

    fun invalidateAudioDirectory(parentPath: String) {
        val prefix = parentPath.trimEnd('/') + "/"
        cache.snapshot().keys.filter { it.startsWith("art:") && it.contains(prefix) }.forEach { cache.remove(it) }
        negativeCache.snapshot().keys.filter { it.startsWith("art:") && it.contains(prefix) }.forEach { negativeCache.remove(it) }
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
        val decoded = runCatching {
            decodeSampledBytes(bytes, maxDim = bucketPx)
                ?.let { scaleDown(it, bucketPx, recyclePrivateSource = true) }
        }.getOrNull()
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

    suspend fun loadVideoThumbnail(path: String, context: Context? = null): Bitmap? =
        withContext(Dispatchers.IO) {
            val src = ImageFormatSniffer.classifySource(path)
            if (!src.isAllowed) return@withContext null
            val key = fingerprintKey("vid", path)
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
                mediaRetrieverPermits.withPermit {
                    coroutineContext.ensureActive()
                    if (src.isContentUri && context == null) return@withPermit null
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        if (src.isContentUri) {
                            retriever.setDataSource(context, Uri.parse(src.normalizedSource))
                        } else {
                            retriever.setDataSource(src.localFilePath ?: src.normalizedSource)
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

    suspend fun loadAudioArtwork(
        path: String,
        context: Context? = null,
        reqSizePx: Int = 256,
        embeddedBytes: ByteArray? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val src = ImageFormatSniffer.classifySource(path)
        if (!src.isAllowed) return@withContext null
        val bucketPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx)
        val key = fingerprintKey("art", path, bucketPx.toString(), context)
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        if (embeddedBytes == null && negativeCache.get(key) == true) return@withContext null
        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
            if (embeddedBytes == null && negativeCache.get(key) == true) return@awaitOrLaunch null
            mediaRetrieverPermits.withPermit {
                coroutineContext.ensureActive()
                if (src.isContentUri && context == null) return@withPermit null

                // 1. Media3 MediaMetadata / APIC / PictureFrame bytes supplied by active session
                val fromMedia3 = embeddedBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
                    runCatching {
                        decodeSampledBytes(bytes, maxDim = bucketPx)
                            ?.let { scaleDown(it, bucketPx, recyclePrivateSource = true) }
                    }.getOrNull()
                }
                if (fromMedia3 != null) {
                    cache.put(key, fromMedia3)
                    return@withPermit fromMedia3
                }

                // 2. Embedded artwork via MediaMetadataRetriever (file, content://, SAF FD)
                coroutineContext.ensureActive()
                val fromRetriever = run {
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        if (src.isContentUri) {
                            retriever.setDataSource(context, Uri.parse(src.normalizedSource))
                        } else {
                            retriever.setDataSource(src.localFilePath ?: src.normalizedSource)
                        }
                        val bytes = retriever.embeddedPicture ?: return@runCatching null
                        decodeSampledBytes(bytes, maxDim = bucketPx)
                            ?.let { scaleDown(it, bucketPx, recyclePrivateSource = true) }
                    }.also {
                        runCatching { retriever.release() }
                    }.getOrNull()
                }
                if (fromRetriever != null) {
                    cache.put(key, fromRetriever)
                    return@withPermit fromRetriever
                }

                // 3. MediaStore / provider ContentResolver.loadThumbnail (API 29+)
                coroutineContext.ensureActive()
                val fromResolver = if (context != null) {
                    loadAudioThumbnailViaResolver(context, src.normalizedSource, src.isContentUri, src.localFilePath, bucketPx)
                } else null
                if (fromResolver != null) {
                    cache.put(key, fromResolver)
                    return@withPermit fromResolver
                }

                // 4. Local sidecar artwork: exact <audio_basename>.(jpg|jpeg|png|webp)
                // 5. Conservative album-folder sidecar (cover/folder/album/front/artwork) only in real album folders
                coroutineContext.ensureActive()
                val fromSidecar = if (!src.isContentUri) {
                    src.localFilePath?.let { findLocalAudioSidecarArtwork(it, bucketPx) }
                } else null

                if (fromSidecar != null) {
                    cache.put(key, fromSidecar)
                } else {
                    negativeCache.put(key, true)
                }
                fromSidecar
            }
        }
    }

    private fun findLocalAudioSidecarArtwork(audioPath: String, bucketPx: Int): Bitmap? {
        val audioFile = File(audioPath)
        val parent = audioFile.parentFile ?: return null
        if (!parent.exists() || !parent.isDirectory) return null
        val baseName = audioFile.nameWithoutExtension

        // Exact track sidecar (safe in any folder)
        if (baseName.isNotBlank()) {
            for (ext in AudioArtworkRules.SIDECAR_EXTENSIONS) {
                val exact = File(parent, "$baseName.$ext")
                if (exact.exists() && exact.isFile && exact.length() in 64L..(10L * 1024L * 1024L)) {
                    decodeSampledFile(exact, bucketPx)?.let { return it }
                }
            }
        }

        // Conservative album folder cover (rejected in Downloads, WhatsApp, DCIM, mixed folders)
        if (!AudioArtworkRules.isSafeAlbumFolderName(parent.name)) return null
        val entries = runCatching { parent.listFiles() }.getOrNull() ?: return null
        if (entries.size > 160) return null
        var audioCount = 0
        var imageCount = 0
        var otherCount = 0
        var coverCandidate: File? = null
        for (entry in entries) {
            if (!entry.isFile || entry.isHidden) continue
            val kind = FileTypeClassifier.classify(entry.name, isDirectory = false)
            when (kind) {
                FileKind.AUDIO -> audioCount++
                FileKind.IMAGE -> {
                    imageCount++
                    val lowBase = entry.nameWithoutExtension.lowercase()
                    val lowExt = entry.extension.lowercase()
                    if (coverCandidate == null &&
                        lowBase in AudioArtworkRules.ALBUM_COVER_BASENAMES &&
                        lowExt in AudioArtworkRules.SIDECAR_EXTENSIONS &&
                        entry.length() in 64L..(10L * 1024L * 1024L)
                    ) {
                        coverCandidate = entry
                    }
                }
                else -> otherCount++
            }
        }
        val candidate = coverCandidate ?: return null
        if (!AudioArtworkRules.hasAlbumFolderEvidence(parent.name, audioCount, imageCount, otherCount)) {
            return null
        }
        return decodeSampledFile(candidate, bucketPx)
    }

    private fun decodeSampledFile(file: File, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim * 2)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
            ?.let { scaleDown(it, maxDim, recyclePrivateSource = true) }
    }.getOrNull()

    private fun loadAudioThumbnailViaResolver(
        context: Context,
        source: String,
        isContentUri: Boolean,
        localPath: String?,
        bucketPx: Int
    ): Bitmap? = runCatching {
        val targetUri: Uri = if (isContentUri) {
            Uri.parse(source)
        } else {
            val path = localPath ?: return null
            val mediaUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Audio.Media._ID)
            val id = context.contentResolver.query(
                mediaUri,
                projection,
                "${MediaStore.Audio.Media.DATA}=?",
                arrayOf(path),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            } ?: return null
            ContentUris.withAppendedId(mediaUri, id)
        }
        val signal = CancellationSignal()
        val raw = context.contentResolver.loadThumbnail(targetUri, Size(bucketPx, bucketPx), signal)
        scaleDown(raw, bucketPx, recyclePrivateSource = true)
    }.getOrNull()

    suspend fun loadPackageFileIcon(
        apkPath: String,
        context: Context,
        reqSizePx: Int = 128
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!apkPath.lowercase().endsWith(".apk")) return@withContext null
        val bucketPx = ImageFormatSniffer.bucketThumbnailPx(reqSizePx)
        val key = fingerprintKey("apkicon", apkPath, bucketPx.toString())
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        if (negativeCache.get(key) == true) return@withContext null
        singleFlight.awaitOrLaunch(key) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
            imagePermits.withPermit {
                coroutineContext.ensureActive()
                val loaded = runCatching {
                    val pm = context.packageManager
                    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageArchiveInfo(apkPath, 0)
                    }
                    val appInfo = info?.applicationInfo?.apply {
                        sourceDir = apkPath
                        publicSourceDir = apkPath
                    } ?: return@runCatching null
                    val drawable = appInfo.loadIcon(pm)
                    drawableToBitmap(drawable, bucketPx.coerceIn(64, 192))
                }.getOrNull()
                if (loaded != null) {
                    cache.put(key, loaded)
                } else {
                    negativeCache.put(key, true)
                }
                loaded
            }
        }
    }

    suspend fun loadAppIcon(context: Context, packageName: String): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = "app:$packageName"
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            singleFlight.awaitOrLaunch(key) {
                cache.get(key)?.takeIf { !it.isRecycled }?.let { return@awaitOrLaunch it }
                imagePermits.withPermit {
                    coroutineContext.ensureActive()
                    runCatching {
                        val drawable = context.packageManager.getApplicationIcon(packageName)
                        drawableToBitmap(drawable, 96).also { cache.put(key, it) }
                    }.getOrNull()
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
