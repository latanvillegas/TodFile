package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackageIconAndFileManagerRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fakePng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0, 0, 0, 0x0D, 'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte()
    )

    private val fakeWebp = byteArrayOf(
        'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
        0x20, 0, 0, 0,
        'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
        'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), ' '.code.toByte()
    )

    @Test
    fun artworkRouting_includesVideoAndDocumentFormats() {
        for (ext in listOf("MTS", "m2ts", "mpeg", "ogv", "3g2", "mxf", "webm", "mov", "hevc")) {
            assertEquals(FileKind.VIDEO, FileTypeClassifier.classify("clip.$ext", false))
            assertTrue(FileTypeClassifier.matchesMimeFilter("clip.$ext", listOf("video/*")))
        }
        for (ext in DocumentCoverExtractor.supportedExtensions()) {
            assertTrue(FileTypeClassifier.classify("sample.$ext", false) != FileKind.UNKNOWN)
            assertFalse(FileTypeClassifier.mimeTypeFor("sample.$ext") == "*/*")
        }
    }

    @Test
    fun artworkRouting_includesAudioAndPackageBackups() {
        for (ext in listOf("MP3", "AIF", "AIFF", "m4b", "wav", "FLAC", "opus", "oga",
                "mka", "wv", "ape", "dsf", "dff", "caf", "spx", "aac", "wma", "mid")) {
            assertEquals(FileKind.AUDIO, FileTypeClassifier.classify("track.$ext", false))
            assertTrue(FileTypeClassifier.matchesMimeFilter("track.$ext", listOf("audio/*")))
        }
        for (ext in listOf("APK", "apk+", "APKS", "xapk", "apkm", "aab")) {
            assertTrue(PackageIconExtractor.isSupportedPackageFileName("app.$ext"))
            assertTrue(PackageIconExtractor.isSupportedPackageFileName("app.$ext.zip"))
        }
        assertFalse(PackageIconExtractor.isSupportedPackageFileName("photos.zip"))
        assertFalse(FileTypeClassifier.isPackageFile("backup.apk+.zip"))
    }

    @Test
    fun apkPlusPreview_requiresRealContainerAndKeepsOriginalIcon() {
        val backup = File(tempFolder.root, "Biblia 2.19.0+7084119.APK+")
        assertTrue(PackageIconExtractor.isSupportedPackageFileName(backup.name))
        assertFalse(PackageIconExtractor.isSupportedPackageFileName("app.apk+.txt"))
        backup.writeBytes(fakePng)
        assertNull(PackageIconExtractor.extract(backup))
        val base = ByteArrayOutputStream()
        ZipOutputStream(base).use { put(it, "res/mipmap-xxxhdpi/ic_launcher.png", fakePng) }
        ZipOutputStream(FileOutputStream(backup)).use { put(it, "base.apk", base.toByteArray()) }
        org.junit.Assert.assertArrayEquals(fakePng, PackageIconExtractor.extract(backup)?.imageBytes)
    }

    @Test
    fun xapkContainer_extractsRootIconAndPackageName() {
        val xapk = File(tempFolder.root, "sample.xapk")
        ZipOutputStream(FileOutputStream(xapk)).use { zos ->
            put(zos, "manifest.json", """{"package_name":"com.demo.xapk","version_name":"1.2.0"}""".toByteArray())
            put(zos, "icon.png", fakePng)
            put(zos, "com.demo.xapk.apk", byteArrayOf(0x50, 0x4B, 0x05, 0x06) + ByteArray(18))
        }
        val res = PackageIconExtractor.extract(xapk)
        assertNotNull(res)
        assertTrue(res!!.hasDirectRaster())
        assertEquals("com.demo.xapk", res.packageName)
    }

    @Test
    fun agp9ShortenedResourceApk_resolvesCompactOffset16ArscAndAxmlIcon() {
        val manifest = buildAxmlManifest("com.modern.shortres", iconResId = 0x7f010000, roundIconResId = 0x7f010001)
        val parsed = AxmlLiteParser.parse(manifest)
        assertNotNull(parsed)
        assertEquals(0x7f010000, parsed!!.iconResId)
        assertEquals(0x7f010001, parsed.roundIconResId)

        val arsc = buildCompactOffset16Arsc(
            pkgId = 0x7f,
            typeId = 0x01,
            poolStrings = arrayOf("res/ic.png", "res/-Y.webp"),
            valTypes = intArrayOf(0x03, 0x03),
            valData = intArrayOf(0, 1),
            density = 640
        )
        val apk = File(tempFolder.root, "modern.apk")
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            put(zos, "AndroidManifest.xml", manifest)
            put(zos, "resources.arsc", arsc)
            put(zos, "res/ic.png", fakePng)
            put(zos, "res/-Y.webp", fakeWebp)
        }
        val res = PackageIconExtractor.extract(apk)
        assertNotNull(res)
        assertTrue(res!!.hasDirectRaster())
        assertEquals("com.modern.shortres", res.packageName)
        // roundIconResId takes precedence when available
        assertEquals('R'.code.toByte(), res.imageBytes[0])
    }

    @Test
    fun nonZipApkm_returnsNullWithoutFalseEncryptionAssumption() {
        val apkm = File(tempFolder.root, "proprietary.apkm").apply {
            writeBytes("APKM\u0001\u0000opaque".toByteArray())
        }
        assertNull(PackageIconExtractor.extract(apkm))
    }

    @Test
    fun mimeFiltersAndExtendedDocumentArchiveMimes_matchAccurately() {
        assertEquals("application/epub+zip", FileTypeClassifier.mimeTypeFor("book.epub"))
        assertEquals("application/vnd.oasis.opendocument.text", FileTypeClassifier.mimeTypeFor("notes.odt"))
        assertEquals("application/rtf", FileTypeClassifier.mimeTypeFor("letter.rtf"))
        assertEquals("application/x-bzip2", FileTypeClassifier.mimeTypeFor("archive.tar.bz2"))
        assertEquals("application/x-xz", FileTypeClassifier.mimeTypeFor("archive.tar.xz"))

        assertTrue(FileTypeClassifier.matchesMimeFilter("photo.webp", listOf("image/*")))
        assertFalse(FileTypeClassifier.matchesMimeFilter("song.flac", listOf("image/*", "video/*")))
        assertTrue(FileTypeClassifier.matchesMimeFilter("bundle.xapk", listOf("application/vnd.android.package-archive")))
        assertTrue(FileTypeClassifier.matchesMimeFilter("anything.dat", listOf("*/*")))
    }

    private fun put(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun buildUtf16StringPool(strs: Array<String>): ByteArray {
        val strData = ByteArrayOutputStream()
        val offsets = IntArray(strs.size)
        for (i in strs.indices) {
            offsets[i] = strData.size()
            val u16 = strs[i].toByteArray(Charsets.UTF_16LE)
            val charLen = strs[i].length
            strData.write(charLen and 0xFF)
            strData.write((charLen ushr 8) and 0xFF)
            strData.write(u16)
            strData.write(0)
            strData.write(0)
        }
        while (strData.size() % 4 != 0) strData.write(0)
        val poolBytes = strData.toByteArray()
        val headerSize = 28
        val stringsStart = headerSize + strs.size * 4
        val total = stringsStart + poolBytes.size
        val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0x0001)
        bb.putShort(headerSize.toShort())
        bb.putInt(total)
        bb.putInt(strs.size)
        bb.putInt(0)
        bb.putInt(0)
        bb.putInt(stringsStart)
        bb.putInt(0)
        for (off in offsets) bb.putInt(off)
        bb.put(poolBytes)
        return bb.array()
    }

    private fun buildAxmlManifest(pkg: String, iconResId: Int, roundIconResId: Int): ByteArray {
        val sp = buildUtf16StringPool(arrayOf("package", "icon", "roundIcon", "manifest", "application", pkg))
        val rm = ByteBuffer.allocate(8 + 12).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0180); putShort(8); putInt(20)
            putInt(0); putInt(0x01010002); putInt(0x0101052C)
        }
        val e1 = ByteBuffer.allocate(36 + 20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0102); putShort(16); putInt(56)
            putInt(1); putInt(-1); putInt(-1); putInt(3)
            putShort(20); putShort(20); putShort(1)
            putShort(0); putShort(0); putShort(0)
            putInt(-1); putInt(0); putInt(5)
            putShort(8); put(0); put(0x03); putInt(5)
        }
        val e2 = ByteBuffer.allocate(36 + 40).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0102); putShort(16); putInt(76)
            putInt(2); putInt(-1); putInt(-1); putInt(4)
            putShort(20); putShort(20); putShort(2)
            putShort(0); putShort(0); putShort(0)
            putInt(-1); putInt(1); putInt(-1)
            putShort(8); put(0); put(0x01); putInt(iconResId)
            putInt(-1); putInt(2); putInt(-1)
            putShort(8); put(0); put(0x01); putInt(roundIconResId)
        }
        val total = 8 + sp.size + rm.capacity() + e1.capacity() + e2.capacity()
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003); putShort(8); putInt(total)
            put(sp); put(rm.array()); put(e1.array()); put(e2.array())
        }.array()
    }

    private fun buildCompactOffset16Arsc(
        pkgId: Int,
        typeId: Int,
        poolStrings: Array<String>,
        valTypes: IntArray,
        valData: IntArray,
        density: Int
    ): ByteArray {
        val globalPool = buildUtf16StringPool(poolStrings)
        val n = valTypes.size
        val typeHeaderSize = 56
        var offsetsBytes = n * 2
        if (offsetsBytes % 4 != 0) offsetsBytes += 2
        val entriesStart = typeHeaderSize + offsetsBytes
        val entriesBuf = ByteArrayOutputStream()
        val off16s = ShortArray(n)
        for (i in 0 until n) {
            off16s[i] = (entriesBuf.size() / 4).toShort()
            val eb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            eb.putShort(0)
            eb.put(0x08)
            eb.put(valTypes[i].toByte())
            eb.putInt(valData[i])
            entriesBuf.write(eb.array())
        }
        val typeChunkSize = entriesStart + entriesBuf.size()
        val tb = ByteBuffer.allocate(typeChunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0201); putShort(typeHeaderSize.toShort()); putInt(typeChunkSize)
            put(typeId.toByte()); put(0x02); putShort(0)
            putInt(n); putInt(entriesStart)
            putInt(36); putInt(0); putInt(0); put(0); put(0); putShort(density.toShort())
            position(typeHeaderSize)
            for (o in off16s) putShort(o)
            position(entriesStart)
            put(entriesBuf.toByteArray())
        }
        val pkgHeaderSize = 288
        val pkgSize = pkgHeaderSize + typeChunkSize
        val pb = ByteBuffer.allocate(pkgSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0200); putShort(pkgHeaderSize.toShort()); putInt(pkgSize); putInt(pkgId)
            position(pkgHeaderSize); put(tb.array())
        }
        val total = 12 + globalPool.size + pkgSize
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0002); putShort(12); putInt(total); putInt(1)
            put(globalPool); put(pb.array())
        }.array()
    }
}
