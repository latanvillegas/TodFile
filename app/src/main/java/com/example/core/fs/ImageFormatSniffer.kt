package com.example.core.fs

import java.util.Locale

enum class ImageFormat {
    JPEG,
    PNG,
    GIF,
    WEBP,
    BMP,
    HEIF,
    AVIF,
    TIFF,
    ICO,
    SVG,
    UNKNOWN
}

enum class ImageDecodeFailure {
    NONE,
    NOT_FOUND,
    PERMISSION_DENIED,
    RESTRICTED_PATH,
    CORRUPT_OR_UNSUPPORTED,
    OUT_OF_MEMORY,
    DECODE_FAILED
}

enum class DecodeStrategy {
    BITMAP_FACTORY_FILE,
    BITMAP_FACTORY_FD,
    BITMAP_FACTORY_STREAM,
    BITMAP_FACTORY_RGB565_RETRY,
    IMAGE_DECODER_SW,
    BYTE_BUFFER_RECOVER
}

data class ImageSourceDescriptor(
    val normalizedSource: String,
    val isContentUri: Boolean,
    val isFileUri: Boolean,
    val localFilePath: String?,
    val isAllowed: Boolean
)

/**
 * Pure Kotlin image format sniffer, URI normalizer, MIME resolver, and decode fallback planner.
 * Kept free of Android framework dependencies so every P0 rule is directly JVM unit-testable.
 */
object ImageFormatSniffer {

    const val HEADER_SNIFF_BYTES = 64

    private val HEIF_BRANDS = setOf(
        "heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs", "mif1", "msf1"
    )
    private val AVIF_BRANDS = setOf("avif", "avis")

    /**
     * Parses a plain path, `file://` URI (percent-decoded, hostless), or `content://` URI
     * case-insensitively while enforcing [MediaSourceGuard.isAllowedSource].
     */
    fun classifySource(raw: String): ImageSourceDescriptor {
        val trimmed = raw.trim()
        val allowed = MediaSourceGuard.isAllowedSource(trimmed)
        val scheme = MediaSourceGuard.extractScheme(trimmed)
        return when (scheme) {
            "content" -> ImageSourceDescriptor(
                normalizedSource = if (trimmed.startsWith("content://")) trimmed
                else "content://" + trimmed.substring("content://".length),
                isContentUri = true,
                isFileUri = false,
                localFilePath = null,
                isAllowed = allowed
            )
            "file" -> {
                val afterScheme = if (trimmed.startsWith("file://", ignoreCase = true)) {
                    trimmed.substring(7).substringBefore('#').substringBefore('?')
                } else ""
                val decoded = if (afterScheme.startsWith("/")) {
                    MediaSourceGuard.decodePercentEncoded(afterScheme)
                } else null
                ImageSourceDescriptor(
                    normalizedSource = decoded ?: trimmed,
                    isContentUri = false,
                    isFileUri = true,
                    localFilePath = decoded?.takeIf { it.startsWith("/") },
                    isAllowed = allowed && decoded != null
                )
            }
            null -> ImageSourceDescriptor(
                normalizedSource = trimmed,
                isContentUri = false,
                isFileUri = false,
                localFilePath = trimmed.takeIf { it.startsWith("/") },
                isAllowed = allowed
            )
            else -> ImageSourceDescriptor(
                normalizedSource = trimmed,
                isContentUri = false,
                isFileUri = false,
                localFilePath = null,
                isAllowed = false
            )
        }
    }

    /**
     * Sniffs true binary image format from the leading magic bytes regardless of file extension
     * or reported ContentResolver MIME type.
     */
    fun sniffFormat(header: ByteArray, length: Int = header.size): ImageFormat {
        val len = length.coerceIn(0, header.size)
        if (len < 2) return ImageFormat.UNKNOWN

        // JPEG: FF D8 FF
        if (len >= 3 && uByte(header, 0) == 0xFF && uByte(header, 1) == 0xD8 && uByte(header, 2) == 0xFF) {
            return ImageFormat.JPEG
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (len >= 8 &&
            uByte(header, 0) == 0x89 && header[1] == 'P'.code.toByte() &&
            header[2] == 'N'.code.toByte() && header[3] == 'G'.code.toByte() &&
            uByte(header, 4) == 0x0D && uByte(header, 5) == 0x0A &&
            uByte(header, 6) == 0x1A && uByte(header, 7) == 0x0A
        ) {
            return ImageFormat.PNG
        }
        // GIF: GIF87a / GIF89a
        if (len >= 6 &&
            header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() &&
            (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()
        ) {
            return ImageFormat.GIF
        }
        // WebP: RIFF....WEBP
        if (len >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return ImageFormat.WEBP
        }
        // BMP: BM
        if (header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()) {
            return ImageFormat.BMP
        }
        // TIFF: II*\0 or MM\0*
        if (len >= 4) {
            val little = header[0] == 'I'.code.toByte() && header[1] == 'I'.code.toByte() &&
                uByte(header, 2) == 0x2A && uByte(header, 3) == 0x00
            val big = header[0] == 'M'.code.toByte() && header[1] == 'M'.code.toByte() &&
                uByte(header, 2) == 0x00 && uByte(header, 3) == 0x2A
            if (little || big) return ImageFormat.TIFF
        }
        // ICO: 00 00 01 00
        if (len >= 4 &&
            uByte(header, 0) == 0x00 && uByte(header, 1) == 0x00 &&
            uByte(header, 2) == 0x01 && uByte(header, 3) == 0x00
        ) {
            return ImageFormat.ICO
        }
        // ISO BMFF ftyp box: HEIF / HEIC / AVIF
        if (len >= 12 &&
            header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
        ) {
            val majorBrand = String(header, 8, 4, Charsets.US_ASCII).lowercase(Locale.ROOT)
            if (majorBrand in AVIF_BRANDS) return ImageFormat.AVIF
            var sawHeif = majorBrand in HEIF_BRANDS
            // Always scan compatible brands before returning HEIF (e.g. mif1 + avif/avis is AVIF)
            var off = 16
            while (off + 4 <= len) {
                val compat = String(header, off, 4, Charsets.US_ASCII).lowercase(Locale.ROOT)
                if (compat in AVIF_BRANDS) return ImageFormat.AVIF
                if (compat in HEIF_BRANDS) sawHeif = true
                off += 4
            }
            if (sawHeif) return ImageFormat.HEIF
        }
        // SVG text check (skips optional UTF-8 BOM & leading whitespace)
        if (len >= 4) {
            var start = 0
            if (len >= 3 && uByte(header, 0) == 0xEF && uByte(header, 1) == 0xBB && uByte(header, 2) == 0xBF) {
                start = 3
            }
            val text = String(header, start, len - start, Charsets.US_ASCII).trimStart().lowercase(Locale.ROOT)
            if (text.startsWith("<svg") || (text.startsWith("<?xml") && text.contains("<svg"))) {
                return ImageFormat.SVG
            }
        }
        return ImageFormat.UNKNOWN
    }

    /**
     * Shared raster-header check for Java/Kotlin callers (e.g., [DocumentCoverExtractor]).
     */
    @JvmStatic
    fun isRasterImageBytes(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 16) return false
        val fmt = sniffFormat(bytes, minOf(bytes.size, HEADER_SNIFF_BYTES))
        return fmt != ImageFormat.UNKNOWN && fmt != ImageFormat.SVG
    }

    /**
     * Checks VP8X extended WebP header animation flag (bit 1 at offset 20).
     */
    fun isAnimatedWebP(header: ByteArray, length: Int = header.size): Boolean {
        val len = length.coerceIn(0, header.size)
        if (len < 21 || sniffFormat(header, len) != ImageFormat.WEBP) return false
        val isVp8x = header[12] == 'V'.code.toByte() && header[13] == 'P'.code.toByte() &&
            header[14] == '8'.code.toByte() && header[15] == 'X'.code.toByte()
        if (!isVp8x) return false
        return (uByte(header, 20) and 0x02) != 0
    }

    fun mightBeAnimated(format: ImageFormat, header: ByteArray, displayName: String, headerLen: Int = header.size): Boolean {
        if (format == ImageFormat.GIF) return true
        if (format == ImageFormat.WEBP) return isAnimatedWebP(header, headerLen)
        val lower = displayName.lowercase(Locale.ROOT)
        return format == ImageFormat.UNKNOWN && (lower.endsWith(".gif") || lower.endsWith(".webp"))
    }

    fun supportsRegionDecoding(format: ImageFormat): Boolean =
        format == ImageFormat.JPEG || format == ImageFormat.PNG || format == ImageFormat.WEBP

    fun shouldTryRegionDecoder(
        srcWidth: Int,
        srcHeight: Int,
        overviewMaxDim: Int,
        format: ImageFormat,
        decodedViaBitmapFactory: Boolean
    ): Boolean {
        if (!decodedViaBitmapFactory) return false
        if (!supportsRegionDecoding(format)) return false
        if (srcWidth <= 0 || srcHeight <= 0 || overviewMaxDim <= 0) return false
        return srcWidth > overviewMaxDim || srcHeight > overviewMaxDim
    }

    fun prefersAlphaConfig(format: ImageFormat): Boolean =
        format == ImageFormat.PNG || format == ImageFormat.WEBP ||
            format == ImageFormat.GIF || format == ImageFormat.ICO ||
            format == ImageFormat.HEIF || format == ImageFormat.AVIF

    fun isLikelyCorruptHeader(format: ImageFormat, fileSizeBytes: Long): Boolean {
        if (fileSizeBytes == 0L) return true
        if (fileSizeBytes < 0L) return false // Unknown size from content provider
        return when (format) {
            ImageFormat.JPEG -> fileSizeBytes < 16L
            ImageFormat.PNG -> fileSizeBytes < 24L
            ImageFormat.GIF -> fileSizeBytes < 14L
            ImageFormat.WEBP -> fileSizeBytes < 16L
            ImageFormat.BMP -> fileSizeBytes < 26L
            ImageFormat.HEIF, ImageFormat.AVIF -> fileSizeBytes < 24L
            ImageFormat.TIFF -> fileSizeBytes < 16L
            ImageFormat.ICO -> fileSizeBytes < 22L
            ImageFormat.SVG -> fileSizeBytes < 8L
            ImageFormat.UNKNOWN -> fileSizeBytes < 4L
        }
    }

    fun normalizeImageMime(mime: String?): String? {
        val cleaned = mime?.trim()?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (cleaned.isNullOrBlank()) return null
        return when (cleaned) {
            "image/jpg", "image/pjpeg", "image/x-jpeg", "image/x-jpg" -> "image/jpeg"
            "image/x-png" -> "image/png"
            "image/x-ms-bmp", "image/x-bmp" -> "image/bmp"
            "image/x-webp" -> "image/webp"
            "image/x-heic", "image/heic" -> "image/heif"
            "image/x-icon" -> "image/x-icon"
            else -> cleaned
        }
    }

    fun mimeForFormat(format: ImageFormat): String? = when (format) {
        ImageFormat.JPEG -> "image/jpeg"
        ImageFormat.PNG -> "image/png"
        ImageFormat.GIF -> "image/gif"
        ImageFormat.WEBP -> "image/webp"
        ImageFormat.BMP -> "image/bmp"
        ImageFormat.HEIF -> "image/heif"
        ImageFormat.AVIF -> "image/avif"
        ImageFormat.TIFF -> "image/tiff"
        ImageFormat.ICO -> "image/x-icon"
        ImageFormat.SVG -> "image/svg+xml"
        ImageFormat.UNKNOWN -> null
    }

    fun extensionForMime(mimeType: String): String = when (normalizeImageMime(mimeType)) {
        "image/jpeg" -> ".jpg"
        "image/png" -> ".png"
        "image/gif" -> ".gif"
        "image/webp" -> ".webp"
        "image/bmp" -> ".bmp"
        "image/heif" -> ".heic"
        "image/avif" -> ".avif"
        "image/tiff" -> ".tiff"
        "image/svg+xml" -> ".svg"
        "image/x-icon" -> ".ico"
        else -> ".jpg"
    }

    fun resolveEffectiveMime(
        reportedMime: String?,
        fileName: String?,
        sniffedFormat: ImageFormat
    ): String {
        mimeForFormat(sniffedFormat)?.let { return it }
        val normalized = normalizeImageMime(reportedMime)
        if (!normalized.isNullOrBlank() && normalized != "*/*" && normalized != "application/octet-stream") {
            return normalized
        }
        val fromExt = fileName?.let { FileTypeClassifier.mimeTypeFor(it) }
        if (!fromExt.isNullOrBlank() && fromExt != "*/*") {
            return fromExt
        }
        return "*/*"
    }

    fun computeSafeSampleSize(srcWidth: Int, srcHeight: Int, maxDim: Int, extraFactor: Int = 1): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxDim <= 0) return extraFactor.coerceAtLeast(1)
        var sample = 1
        while (sample < 1024 && (srcWidth / sample > maxDim || srcHeight / sample > maxDim)) {
            sample *= 2
        }
        val multiplied = sample.toLong() * extraFactor.coerceAtLeast(1).toLong()
        return multiplied.coerceIn(1L, 1024L).toInt()
    }

    /**
     * Plans ordered decode fallback strategies.
     * - Local files try decodeFile first, then RGB_565 higher-sample retry, then ImageDecoder (handles
     *   HEIF/AVIF disguised as .jpg, progressive/CMYK/non-standard JPEGs).
     * - content:// URIs try ParcelFileDescriptor (more reliable than decodeStream for progressive JPEGs),
     *   then BufferedInputStream, then RGB_565 retry, then ImageDecoder, then bounded single-buffer recovery.
     */
    fun planDecodeFallbackOrder(
        format: ImageFormat,
        isContentUri: Boolean
    ): List<DecodeStrategy> {
        val preferImageDecoderFirst = format == ImageFormat.HEIF || format == ImageFormat.AVIF
        val list = ArrayList<DecodeStrategy>(6)
        if (preferImageDecoderFirst) {
            list.add(DecodeStrategy.IMAGE_DECODER_SW)
        }
        if (isContentUri) {
            list.add(DecodeStrategy.BITMAP_FACTORY_FD)
            list.add(DecodeStrategy.BITMAP_FACTORY_STREAM)
            list.add(DecodeStrategy.BITMAP_FACTORY_RGB565_RETRY)
            if (!preferImageDecoderFirst) list.add(DecodeStrategy.IMAGE_DECODER_SW)
            list.add(DecodeStrategy.BYTE_BUFFER_RECOVER)
        } else {
            list.add(DecodeStrategy.BITMAP_FACTORY_FILE)
            list.add(DecodeStrategy.BITMAP_FACTORY_RGB565_RETRY)
            if (!preferImageDecoderFirst) list.add(DecodeStrategy.IMAGE_DECODER_SW)
        }
        return list
    }

    /**
     * Android's ImageDecoder automatically applies EXIF orientation during decoding, whereas
     * BitmapFactory returns raw sensor-oriented pixels. Never double-rotate ImageDecoder output.
     */
    fun planExifRotationToApply(strategy: DecodeStrategy, exif: ExifTransform): ExifTransform =
        if (strategy == DecodeStrategy.IMAGE_DECODER_SW) ExifTransform.NORMAL else exif

    /**
     * Buckets requested thumbnail pixel size into bounded steps so scaling icons from 50% to 400%
     * stays razor-sharp on tablets without fragmenting the bounded LruCache into dozens of keys.
     */
    fun bucketThumbnailPx(rawPx: Int): Int = when {
        rawPx <= 128 -> 128
        rawPx <= 192 -> 192
        rawPx <= 256 -> 256
        rawPx <= 384 -> 384
        rawPx <= 512 -> 512
        rawPx <= 768 -> 768
        else -> 1024
    }

    private fun uByte(bytes: ByteArray, index: Int): Int = bytes[index].toInt() and 0xFF
}
