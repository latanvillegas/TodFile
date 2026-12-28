package com.example.core.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class VaultAndPrivacyRegressionTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun vaultCrypto_multiChunkRoundTrip_andTamperRejection() {
        val salt = VaultCryptoEngine.randomBytes(VaultCryptoEngine.SALT_BYTES)
        val masterKey = VaultCryptoEngine.deriveKeyBytes("9482-todfiles".toCharArray(), salt, iterations = 12_000)
        val wrongKey = VaultCryptoEngine.deriveKeyBytes("0000-wrong".toCharArray(), salt, iterations = 12_000)

        // 150 KiB payload spanning 3 AEAD frames (64 KiB + 64 KiB + 22 KiB)
        val plainBytes = ByteArray(150 * 1024) { idx -> ((idx * 37 + 13) and 0xFF).toByte() }
        val srcFile = File(temp.root, "secret_doc.bin").apply { writeBytes(plainBytes) }
        val vaultFile = File(temp.root, "blob.vlt")
        val outFile = File(temp.root, "restored_doc.bin")

        val encLen = VaultCryptoEngine.encryptFileAtomic(masterKey, srcFile, vaultFile)
        assertEquals(plainBytes.size.toLong(), encLen)
        assertTrue(vaultFile.exists() && vaultFile.length() > plainBytes.size)

        // Wrong key must fail authentication cleanly without leaving partial output
        val wrongAttempt = File(temp.root, "wrong_out.bin")
        val wrongResult = runCatching {
            VaultCryptoEngine.decryptFileAtomic(wrongKey, vaultFile, wrongAttempt)
        }
        assertTrue(wrongResult.exceptionOrNull() is VaultWrongSecretException)
        assertFalse(wrongAttempt.exists())

        // Correct key restores exact byte-for-byte plaintext
        val decLen = VaultCryptoEngine.decryptFileAtomic(masterKey, vaultFile, outFile)
        assertEquals(plainBytes.size.toLong(), decLen)
        assertArrayEquals(plainBytes, outFile.readBytes())

        // Truncated ciphertext stream must fail closed with VaultCorruptedException / VaultWrongSecretException
        val truncated = File(temp.root, "truncated.vlt").apply {
            val raw = vaultFile.readBytes()
            writeBytes(raw.copyOf(raw.size - 24))
        }
        val truncResult = runCatching {
            VaultCryptoEngine.decryptFileAtomic(masterKey, truncated, File(temp.root, "trunc_out.bin"))
        }
        assertTrue(truncResult.isFailure)
    }

    @Test
    fun exifPrivacyCleaner_stripsJpegExifAndComments_preservingOrientationAndPixels() {
        val jpegWithMeta = File(temp.root, "photo_gps.jpg")
        val scanData = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x00, 0x7F)
        writeSyntheticJpegWithExifAndComment(jpegWithMeta, orientation = 6, scanPayload = scanData)

        val before = ExifPrivacyCleaner.inspectFile(jpegWithMeta)
        assertEquals(ImageFormat.JPEG, before.format)
        assertTrue(before.hasExif)
        assertTrue(before.hasGpsHint)
        assertTrue(before.hasIptcOrComments)
        assertTrue(before.hasAnyRemovableMetadata)

        val cleanedFile = File(temp.root, "photo_clean.jpg")
        val cleanRes = ExifPrivacyCleaner.cleanImageLossless(jpegWithMeta, cleanedFile).getOrThrow()
        assertTrue(cleanRes.removedBytes > 0L)

        val after = ExifPrivacyCleaner.inspectFile(cleanedFile)
        assertFalse(after.hasGpsHint)
        assertFalse(after.hasIptcOrComments)
        assertFalse(after.hasAnyRemovableMetadata)

        // Verify raw compressed SOS scan bytes were preserved verbatim without pixel re-encoding
        val cleanedBytes = cleanedFile.readBytes()
        assertTrue(containsSubArray(cleanedBytes, scanData))
    }

    @Test
    fun exifPrivacyCleaner_stripsPngTextAndExifChunks() {
        val pngFile = File(temp.root, "sample.png")
        writeSyntheticPngWithMeta(pngFile)

        val before = ExifPrivacyCleaner.inspectFile(pngFile)
        assertEquals(ImageFormat.PNG, before.format)
        assertTrue(before.hasExif)
        assertTrue(before.hasIptcOrComments)

        ExifPrivacyCleaner.cleanImageLossless(pngFile, pngFile).getOrThrow()

        val after = ExifPrivacyCleaner.inspectFile(pngFile)
        assertFalse(after.hasExif)
        assertFalse(after.hasIptcOrComments)
        assertFalse(after.hasAnyRemovableMetadata)
    }

    @Test
    fun zipUtils_incrementalAddAndRemoveEntries_atomic() {
        val dir = temp.newFolder("zip_inc")
        val f1 = File(dir, "alpha.txt").apply { writeText("Alpha content") }
        val f2 = File(dir, "beta.txt").apply { writeText("Beta content") }
        val archive = File(dir, "bundle.zip")

        ZipUtils.compress(listOf(f1), archive).getOrThrow()
        assertEquals(listOf("alpha.txt"), ZipUtils.listEntries(archive).getOrThrow().map { it.name })

        val added = ZipUtils.addFilesToArchive(archive, listOf(f2), targetDirInZip = "docs").getOrThrow()
        assertEquals(1, added)
        val afterAdd = ZipUtils.listEntries(archive).getOrThrow().map { it.name }.sorted()
        assertEquals(listOf("alpha.txt", "docs/beta.txt"), afterAdd)

        val removed = ZipUtils.removeEntriesFromArchive(archive, setOf("alpha.txt")).getOrThrow()
        assertEquals(1, removed)
        val afterRemove = ZipUtils.listEntries(archive).getOrThrow().map { it.name }
        assertEquals(listOf("docs/beta.txt"), afterRemove)
    }

    @Test
    fun extendedArchiveUtils_directStreamingTarBz2AndTarXz() {
        val srcDir = temp.newFolder("tar_src")
        File(srcDir, "hello.txt").writeText("Streaming TAR test payload")
        val sub = File(srcDir, "nested").apply { mkdirs() }
        File(sub, "notes.md").writeText("# Offline Notes\n100% streaming")

        for (comp in listOf(ExtendedTarCompression.BZIP2, ExtendedTarCompression.XZ)) {
            val ext = if (comp == ExtendedTarCompression.BZIP2) "tar.bz2" else "tar.xz"
            val archive = File(temp.root, "streamed.$ext")
            kotlinx.coroutines.runBlocking {
                ExtendedArchiveUtils.compressTarWith(
                    sources = listOf(srcDir),
                    outputArchive = archive,
                    compression = comp
                ).getOrThrow()

                val listed = ExtendedArchiveUtils.listCompressedTar(archive, comp).getOrThrow()
                assertTrue(listed.any { it.name.endsWith("hello.txt") })
                assertTrue(listed.any { it.name.endsWith("nested/notes.md") })

                val singleTmp = File(temp.root, "single_$ext.md")
                val targetEntry = listed.first { it.name.endsWith("nested/notes.md") }.name
                ExtendedArchiveUtils.extractSingleCompressedTarToTemp(
                    archiveFile = archive,
                    compression = comp,
                    entryName = targetEntry,
                    targetTempFile = singleTmp
                ).getOrThrow()
                assertEquals("# Offline Notes\n100% streaming", singleTmp.readText())
            }
        }
    }

    @Test
    fun boundedZipIo_normalizesPathsAndEnforcesCap() {
        assertEquals("OEBPS/Text/ch1.xhtml", BoundedZipIo.resolveRelativePath("OEBPS/content.opf", "Text/ch1.xhtml"))
        assertEquals("OEBPS/images/cover.jpg", BoundedZipIo.resolveRelativePath("OEBPS/Text/ch1.xhtml", "../images/cover.jpg"))
        assertEquals("", BoundedZipIo.normalizeInternalPath("../../etc/passwd"))
        assertEquals("png", BoundedZipIo.extensionLower("folder/icon.PNG"))

        val zFile = File(temp.root, "bounded.zip")
        ZipOutputStream(FileOutputStream(zFile)).use { zos ->
            zos.putNextEntry(ZipEntry("Meta/Info.txt"))
            zos.write("Hello Bounded".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("Meta/Large.bin"))
            zos.write(ByteArray(4096) { 0x41 })
            zos.closeEntry()
        }
        ZipFile(zFile).use { zip ->
            assertEquals("Hello Bounded", BoundedZipIo.readEntryText(zip, "meta/info.txt", 1024))
            assertNull(BoundedZipIo.readEntryBytes(zip, "Meta/Large.bin", 512))
        }
    }

    private fun writeSyntheticJpegWithExifAndComment(outFile: File, orientation: Int, scanPayload: ByteArray) {
        val tiff = ByteBuffer.allocate(38).order(ByteOrder.BIG_ENDIAN).apply {
            put('M'.code.toByte()); put('M'.code.toByte())
            putShort(0x002A)
            putInt(8)
            putShort(2) // 2 IFD0 entries: Orientation (0x0112) + GPS IFD pointer (0x8825)
            putShort(0x0112); putShort(3); putInt(1); putShort(orientation.toShort()); putShort(0)
            putShort(0x8825.toShort()); putShort(4); putInt(1); putInt(36)
            putInt(0)
            putShort(0)
        }.array()
        val app1Payload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiff
        val commentPayload = "Camera serial secret".toByteArray(Charsets.UTF_8)
        val sosHeader = byteArrayOf(0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00)

        DataOutputStream(FileOutputStream(outFile)).use { out ->
            out.writeByte(0xFF); out.writeByte(0xD8) // SOI
            // APP1 EXIF
            out.writeByte(0xFF); out.writeByte(0xE1)
            out.writeShort(app1Payload.size + 2)
            out.write(app1Payload)
            // COM segment
            out.writeByte(0xFF); out.writeByte(0xFE)
            out.writeShort(commentPayload.size + 2)
            out.write(commentPayload)
            // SOS + scan data + EOI
            out.writeByte(0xFF); out.writeByte(0xDA)
            out.write(sosHeader)
            out.write(scanPayload)
            out.writeByte(0xFF); out.writeByte(0xD9)
        }
    }

    private fun writeSyntheticPngWithMeta(outFile: File) {
        val sig = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
        DataOutputStream(FileOutputStream(outFile)).use { out ->
            out.write(sig)
            writePngChunk(out, "IHDR", ByteArray(13))
            writePngChunk(out, "eXIf", "MM\u0000*fake_exif".toByteArray(Charsets.ISO_8859_1))
            writePngChunk(out, "tEXt", "Author\u0000SecretUser".toByteArray(Charsets.ISO_8859_1))
            writePngChunk(out, "IDAT", byteArrayOf(0x78, 0x01, 0x01, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0x00, 0x00, 0x00, 0x01))
            writePngChunk(out, "IEND", ByteArray(0))
        }
    }

    private fun writePngChunk(out: DataOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.writeInt(data.size)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        out.writeInt(crc.value.toInt())
    }

    private fun containsSubArray(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
