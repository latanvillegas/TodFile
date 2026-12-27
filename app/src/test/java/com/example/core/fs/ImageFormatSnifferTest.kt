package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageFormatSnifferTest {

    private val jpegHeader = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte()
    )
    private val pngHeader = byteArrayOf(
        0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(),
        0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    )
    private val gif89Header = "GIF89a\u0001\u0000\u0001\u0000".toByteArray(Charsets.US_ASCII)
    private val bmpHeader = byteArrayOf('B'.code.toByte(), 'M'.code.toByte(), 0x36, 0x00, 0x00, 0x00)
    private val tiffLittle = byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0x00, 0x08, 0x00)
    private val tiffBig = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0x00, 0x2A, 0x00, 0x08)
    private val icoHeader = byteArrayOf(0x00, 0x00, 0x01, 0x00, 0x01, 0x00)

    private fun webpHeader(animated: Boolean): ByteArray = ByteArray(24).apply {
        this[0] = 'R'.code.toByte(); this[1] = 'I'.code.toByte(); this[2] = 'F'.code.toByte(); this[3] = 'F'.code.toByte()
        this[8] = 'W'.code.toByte(); this[9] = 'E'.code.toByte(); this[10] = 'B'.code.toByte(); this[11] = 'P'.code.toByte()
        this[12] = 'V'.code.toByte(); this[13] = 'P'.code.toByte(); this[14] = '8'.code.toByte(); this[15] = 'X'.code.toByte()
        this[20] = if (animated) 0x02 else 0x00
    }

    private fun ftypHeader(major: String, compat: String? = null): ByteArray = ByteArray(24).apply {
        this[4] = 'f'.code.toByte(); this[5] = 't'.code.toByte(); this[6] = 'y'.code.toByte(); this[7] = 'p'.code.toByte()
        major.toByteArray(Charsets.US_ASCII).copyInto(this, 8)
        compat?.toByteArray(Charsets.US_ASCII)?.copyInto(this, 16)
    }

    @Test
    fun classifySource_localPathsAndRestrictedDirs() {
        val ok = ImageFormatSniffer.classifySource("/storage/emulated/0/DCIM/photo.jpg")
        assertTrue(ok.isAllowed)
        assertFalse(ok.isContentUri)
        assertFalse(ok.isFileUri)
        assertEquals("/storage/emulated/0/DCIM/photo.jpg", ok.localFilePath)

        val restricted = ImageFormatSniffer.classifySource("/storage/emulated/0/Android/data/com.foo/cache/a.jpg")
        assertFalse(restricted.isAllowed)
    }

    @Test
    fun classifySource_fileUriPercentDecodedAndHostless() {
        val encoded = ImageFormatSniffer.classifySource("file:///storage/emulated/0/My%20Photos/caf%C3%A9.jpg?v=1#top")
        assertTrue(encoded.isAllowed)
        assertTrue(encoded.isFileUri)
        assertFalse(encoded.isContentUri)
        assertEquals("/storage/emulated/0/My Photos/café.jpg", encoded.localFilePath)

        val remoteHost = ImageFormatSniffer.classifySource("file://evil.example/tmp/photo.jpg")
        assertFalse(remoteHost.isAllowed)
        assertNull(remoteHost.localFilePath)
    }

    @Test
    fun classifySource_contentUriCaseInsensitiveAndBlockedSchemes() {
        val upper = ImageFormatSniffer.classifySource("CONTENT://media/external/images/media/42")
        assertTrue(upper.isAllowed)
        assertTrue(upper.isContentUri)
        assertEquals("content://media/external/images/media/42", upper.normalizedSource)

        val http = ImageFormatSniffer.classifySource("https://example.com/image.jpg")
        assertFalse(http.isAllowed)
    }

    @Test
    fun sniffFormat_detectsAllSupportedMagicBytes() {
        assertEquals(ImageFormat.JPEG, ImageFormatSniffer.sniffFormat(jpegHeader))
        assertEquals(ImageFormat.PNG, ImageFormatSniffer.sniffFormat(pngHeader))
        assertEquals(ImageFormat.GIF, ImageFormatSniffer.sniffFormat(gif89Header))
        assertEquals(ImageFormat.WEBP, ImageFormatSniffer.sniffFormat(webpHeader(animated = false)))
        assertEquals(ImageFormat.BMP, ImageFormatSniffer.sniffFormat(bmpHeader))
        assertEquals(ImageFormat.TIFF, ImageFormatSniffer.sniffFormat(tiffLittle))
        assertEquals(ImageFormat.TIFF, ImageFormatSniffer.sniffFormat(tiffBig))
        assertEquals(ImageFormat.ICO, ImageFormatSniffer.sniffFormat(icoHeader))
        assertEquals(ImageFormat.HEIF, ImageFormatSniffer.sniffFormat(ftypHeader("heic")))
        assertEquals(ImageFormat.HEIF, ImageFormatSniffer.sniffFormat(ftypHeader("mif1", "heic")))
        assertEquals(ImageFormat.AVIF, ImageFormatSniffer.sniffFormat(ftypHeader("avif")))
        assertEquals(ImageFormat.AVIF, ImageFormatSniffer.sniffFormat(ftypHeader("mif1", "avis")))
        val svg = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "<svg xmlns=\"x\">".toByteArray(Charsets.US_ASCII)
        assertEquals(ImageFormat.SVG, ImageFormatSniffer.sniffFormat(svg))
        assertEquals(ImageFormat.UNKNOWN, ImageFormatSniffer.sniffFormat(byteArrayOf(0x01)))
    }

    @Test
    fun misidentifiedExtensions_sniffingAndAnimationTakePrecedence() {
        val heicAsJpg = ftypHeader("heic")
        assertEquals(
            "image/heif",
            ImageFormatSniffer.resolveEffectiveMime("image/jpg", "IMG_001.jpg", ImageFormatSniffer.sniffFormat(heicAsJpg))
        )
        assertEquals(
            "image/png",
            ImageFormatSniffer.resolveEffectiveMime("application/octet-stream", "fake.jpg", ImageFormatSniffer.sniffFormat(pngHeader))
        )
        val animWebp = webpHeader(animated = true)
        assertTrue(ImageFormatSniffer.isAnimatedWebP(animWebp))
        assertTrue(ImageFormatSniffer.mightBeAnimated(ImageFormat.WEBP, animWebp, "photo.jpg"))
        val staticWebp = webpHeader(animated = false)
        assertFalse(ImageFormatSniffer.isAnimatedWebP(staticWebp))
        assertFalse(ImageFormatSniffer.mightBeAnimated(ImageFormat.WEBP, staticWebp, "photo.jpg"))
    }

    @Test
    fun normalizeMimeAndExtensionMapping() {
        assertEquals("image/jpeg", ImageFormatSniffer.normalizeImageMime("IMAGE/JPG; charset=utf-8"))
        assertEquals("image/jpeg", ImageFormatSniffer.normalizeImageMime("image/pjpeg"))
        assertEquals("image/jpeg", ImageFormatSniffer.normalizeImageMime("image/x-jpeg"))
        assertEquals("image/png", ImageFormatSniffer.normalizeImageMime("image/x-png"))
        assertEquals("image/heif", ImageFormatSniffer.normalizeImageMime("image/x-heic"))
        assertEquals(".jpg", ImageFormatSniffer.extensionForMime("image/pjpeg"))
        assertEquals(".heic", ImageFormatSniffer.extensionForMime("image/heif"))
        assertEquals(".avif", ImageFormatSniffer.extensionForMime("image/avif"))
        assertEquals(".tiff", ImageFormatSniffer.extensionForMime("image/tiff"))
    }

    @Test
    fun fileTypeClassifier_recognizesExtendedJpegAndTiffExtensions() {
        for (ext in listOf("jpg", "jpeg", "jpe", "jfif", "pjpeg", "pjp", "tif", "tiff")) {
            assertEquals("Expected IMAGE for .$ext", FileKind.IMAGE, FileTypeClassifier.classify("sample.$ext", false))
        }
        assertEquals("image/jpeg", FileTypeClassifier.mimeTypeFor("photo.jfif"))
        assertEquals("image/jpeg", FileTypeClassifier.mimeTypeFor("photo.jpe"))
        assertEquals("image/tiff", FileTypeClassifier.mimeTypeFor("scan.tiff"))
    }

    @Test
    fun corruptAndTruncatedHeaders_flaggedAccurately() {
        assertTrue(ImageFormatSniffer.isLikelyCorruptHeader(ImageFormat.JPEG, 0L))
        assertTrue(ImageFormatSniffer.isLikelyCorruptHeader(ImageFormat.JPEG, 10L))
        assertFalse(ImageFormatSniffer.isLikelyCorruptHeader(ImageFormat.JPEG, 2048L))
        assertTrue(ImageFormatSniffer.isLikelyCorruptHeader(ImageFormat.PNG, 20L))
        assertFalse(ImageFormatSniffer.isLikelyCorruptHeader(ImageFormat.UNKNOWN, -1L))
    }

    @Test
    fun regionDecoderGating_largeBitmapFactoryOnly() {
        assertTrue(ImageFormatSniffer.shouldTryRegionDecoder(6000, 4000, 2048, ImageFormat.JPEG, decodedViaBitmapFactory = true))
        assertTrue(ImageFormatSniffer.shouldTryRegionDecoder(4000, 6000, 2048, ImageFormat.PNG, decodedViaBitmapFactory = true))
        assertTrue(ImageFormatSniffer.shouldTryRegionDecoder(3000, 2000, 2048, ImageFormat.WEBP, decodedViaBitmapFactory = true))
        // Small images skip region decoder
        assertFalse(ImageFormatSniffer.shouldTryRegionDecoder(1920, 1080, 2048, ImageFormat.JPEG, decodedViaBitmapFactory = true))
        // Non-BitmapRegionDecoder formats or ImageDecoder outputs skip region decoder
        assertFalse(ImageFormatSniffer.shouldTryRegionDecoder(6000, 4000, 2048, ImageFormat.HEIF, decodedViaBitmapFactory = true))
        assertFalse(ImageFormatSniffer.shouldTryRegionDecoder(6000, 4000, 2048, ImageFormat.AVIF, decodedViaBitmapFactory = true))
        assertFalse(ImageFormatSniffer.shouldTryRegionDecoder(6000, 4000, 2048, ImageFormat.JPEG, decodedViaBitmapFactory = false))
    }

    @Test
    fun fallbackOrderAndExifDoubleRotationGuard() {
        val localJpeg = ImageFormatSniffer.planDecodeFallbackOrder(ImageFormat.JPEG, isContentUri = false)
        assertEquals(DecodeStrategy.BITMAP_FACTORY_FILE, localJpeg.first())
        assertTrue(DecodeStrategy.BITMAP_FACTORY_RGB565_RETRY in localJpeg)
        assertTrue(DecodeStrategy.IMAGE_DECODER_SW in localJpeg)

        val contentJpeg = ImageFormatSniffer.planDecodeFallbackOrder(ImageFormat.JPEG, isContentUri = true)
        assertEquals(DecodeStrategy.BITMAP_FACTORY_FD, contentJpeg.first())
        assertTrue(DecodeStrategy.BYTE_BUFFER_RECOVER in contentJpeg)

        val contentHeif = ImageFormatSniffer.planDecodeFallbackOrder(ImageFormat.HEIF, isContentUri = true)
        assertEquals(DecodeStrategy.IMAGE_DECODER_SW, contentHeif.first())

        // ImageDecoder auto-applies EXIF — must return NORMAL to avoid double rotation
        for (exif in ExifTransform.entries) {
            assertEquals(ExifTransform.NORMAL, ImageFormatSniffer.planExifRotationToApply(DecodeStrategy.IMAGE_DECODER_SW, exif))
            assertEquals(exif, ImageFormatSniffer.planExifRotationToApply(DecodeStrategy.BITMAP_FACTORY_FILE, exif))
            assertEquals(exif, ImageFormatSniffer.planExifRotationToApply(DecodeStrategy.BITMAP_FACTORY_FD, exif))
        }
    }

    @Test
    fun sampleSizeAndThumbnailBucketing() {
        assertEquals(1, ImageFormatSniffer.computeSafeSampleSize(1200, 900, 2048))
        assertEquals(4, ImageFormatSniffer.computeSafeSampleSize(8000, 6000, 2048))
        assertEquals(8, ImageFormatSniffer.computeSafeSampleSize(8000, 6000, 2048, extraFactor = 2))
        assertEquals(128, ImageFormatSniffer.bucketThumbnailPx(80))
        assertEquals(192, ImageFormatSniffer.bucketThumbnailPx(160))
        assertEquals(384, ImageFormatSniffer.bucketThumbnailPx(300))
        assertEquals(768, ImageFormatSniffer.bucketThumbnailPx(700))
        assertEquals(1024, ImageFormatSniffer.bucketThumbnailPx(950))
    }
}
