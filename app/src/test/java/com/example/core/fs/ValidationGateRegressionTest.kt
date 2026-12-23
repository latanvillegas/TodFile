package com.example.core.fs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

class ValidationGateRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // MediaDspModels & DspPresets (pure JVM math, no Android AudioEffect/GL)
    // =========================================================================

    @Test
    fun dspDefaults_areDisabledOnCleanInstall() {
        assertFalse(AudioDspProfile().enabled)
        assertFalse(VideoVisualProfile().enabled)
        assertTrue(VideoVisualProfile().isIdentity())
        assertEquals(11, MusicAudioPresetId.entries.size)
        assertEquals(7, VideoAudioPresetId.entries.size)
        assertEquals(9, VideoVisualPresetId.entries.size)
    }

    @Test
    fun dspColorMatrix_neutralProfileIsExactIdentity() {
        val m = DspPresets.combineColorMatrix4x4(VideoVisualProfile())
        val expected = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        assertArrayEquals(expected, m, 1e-5f)
    }

    @Test
    fun dspColorMatrix_columnMajorContrastBrightnessAndGrayscale() {
        // Grayscale of pure red (1, 0, 0, 1) yields Rec.709 luminance (0.2126, 0.2126, 0.2126, 1)
        val gray = DspPresets.combineColorMatrix4x4(VideoVisualProfile(enabled = true, grayscale = true))
        val rOut = mulVec(gray, floatArrayOf(1f, 0f, 0f, 1f))
        assertEquals(0.2126f, rOut[0], 1e-3f)
        assertEquals(0.2126f, rOut[1], 1e-3f)
        assertEquals(0.2126f, rOut[2], 1e-3f)
        assertEquals(1f, rOut[3], 1e-5f)

        // Contrast=2.0 around 0.5 pivot maps 0.5 -> 0.5, 0.75 -> 1.0; +0.1 brightness adds 0.1
        val cb = DspPresets.combineColorMatrix4x4(VideoVisualProfile(enabled = true, contrast = 2f, brightness = 0.1f))
        val mid = mulVec(cb, floatArrayOf(0.5f, 0.5f, 0.5f, 1f))
        assertEquals(0.6f, mid[0], 1e-4f)
        assertEquals(0.6f, mid[1], 1e-4f)
        assertEquals(0.6f, mid[2], 1e-4f)
    }

    @Test
    fun dspColorMatrix_temperatureShiftsWarmAndCool() {
        val warm = DspPresets.combineColorMatrix4x4(VideoVisualProfile(enabled = true, temperature = 1f))
        val whiteWarm = mulVec(warm, floatArrayOf(0.5f, 0.5f, 0.5f, 1f))
        assertTrue("Warm temperature must boost red over blue", whiteWarm[0] > whiteWarm[2])

        val cool = DspPresets.combineColorMatrix4x4(VideoVisualProfile(enabled = true, temperature = -1f))
        val whiteCool = mulVec(cool, floatArrayOf(0.5f, 0.5f, 0.5f, 1f))
        assertTrue("Cool temperature must boost blue over red", whiteCool[2] > whiteCool[0])
    }

    @Test
    fun dspBandResampling_interpolation_andHeadroomBounds() {
        assertEquals(DspPresets.ZERO_BANDS, DspPresets.resampleToRefBands(emptyList()))
        val clamped = DspPresets.resampleToRefBands(listOf(99f, -99f, 3f, 0f, 5f))
        assertEquals(DspPresets.REF_FREQUENCIES_HZ.size, clamped.size)
        assertTrue(clamped.all { it in DspPresets.MIN_BAND_DB..DspPresets.MAX_BAND_DB })

        val bassProfile = DspPresets.musicPreset(MusicAudioPresetId.BASS)
        val lowGain = DspPresets.computeEffectiveBandGainDb(bassProfile, 60f)
        val highGain = DspPresets.computeEffectiveBandGainDb(bassProfile, 12_000f)
        assertTrue(lowGain > highGain)
        assertTrue(lowGain in DspPresets.MIN_BAND_DB..DspPresets.MAX_BAND_DB)

        val peakProfile = AudioDspProfile(enabled = true, preampDb = 6f, bandGainsDb = List(10) { 12f })
        val headroom = DspPresets.computeHeadroomCompensationDb(peakProfile, peakProfile.bandGainsDb)
        assertEquals(-10f, headroom, 1e-4f)
        val flatProfile = AudioDspProfile(enabled = true, preampDb = -2f, bandGainsDb = List(10) { 0f })
        assertEquals(0f, DspPresets.computeHeadroomCompensationDb(flatProfile, flatProfile.bandGainsDb), 1e-4f)
    }

    // =========================================================================
    // ExtendedArchiveUtils & TarUtils (real small deterministic fixtures)
    // =========================================================================

    @Test
    fun archiveFormatSniffer_detectsMagicBytesAndCapabilitiesHonestly() {
        assertEquals(ArchiveFormat.SEVEN_ZIP, ArchiveFormatSniffer.sniffBytes(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C), 6, "a.7z"))
        assertEquals(ArchiveFormat.RAR, ArchiveFormatSniffer.sniffBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21), 4, "a.rar"))
        assertEquals(ArchiveFormat.TAR_XZ, ArchiveFormatSniffer.sniffBytes(byteArrayOf(0xFD.toByte(), 0x37, 0x7A, 0x58, 0x5A, 0x00), 6, "a.tar.xz"))
        assertEquals(ArchiveFormat.XZ, ArchiveFormatSniffer.sniffBytes(byteArrayOf(0xFD.toByte(), 0x37, 0x7A, 0x58, 0x5A, 0x00), 6, "a.xz"))
        assertEquals(ArchiveFormat.TAR_BZ2, ArchiveFormatSniffer.sniffBytes(byteArrayOf(0x42, 0x5A, 0x68, 0x39), 4, "a.tar.bz2"))
        assertEquals(ArchiveFormat.BZIP2, ArchiveFormatSniffer.sniffBytes(byteArrayOf(0x42, 0x5A, 0x68, 0x39), 4, "a.bz2"))
        assertFalse("RAR creation is intentionally not supported", ArchiveFormat.RAR.canCreate)
        assertTrue(ArchiveFormat.SEVEN_ZIP.canCreate)
        assertTrue(ArchiveFormat.TAR_XZ.canCreate)
        assertTrue(ArchiveFormat.TAR_BZ2.canCreate)
    }

    @Test
    fun sevenZip_roundTrip_createListExtract() = runBlocking {
        val srcDir = tempFolder.newFolder("sz_src")
        val payload = "TodFiles 7z round-trip fixture\nLine 2".toByteArray(Charsets.UTF_8)
        File(srcDir, "hello.txt").writeBytes(payload)
        val sub = File(srcDir, "sub").apply { mkdirs() }
        File(sub, "nested.bin").writeBytes(ByteArray(2048) { (it % 251).toByte() })

        val out7z = File(tempFolder.root, "bundle.7z")
        val created = ExtendedArchiveUtils.compress7z(listOf(srcDir), out7z)
        assertTrue("7z create failed: ${created.exceptionOrNull()}", created.isSuccess)
        assertTrue(out7z.exists() && out7z.length() > 0L)

        val entries = ExtendedArchiveUtils.list7z(out7z).getOrThrow()
        assertTrue(entries.any { it.name.endsWith("hello.txt") })
        assertTrue(entries.any { it.name.endsWith("sub/nested.bin") })

        val dest = tempFolder.newFolder("sz_out")
        val count = ExtendedArchiveUtils.extract7z(out7z, dest).getOrThrow()
        assertEquals(2, count)
        assertArrayEquals(payload, File(dest, "sz_src/hello.txt").readBytes())
        assertEquals(2048L, File(dest, "sz_src/sub/nested.bin").length())
    }

    @Test
    fun tarBz2_and_tarXz_roundTrip_createListExtract() = runBlocking {
        val srcFile = File(tempFolder.newFolder("tb_src"), "sample.txt")
        val content = "Compact compressed TAR fixture ".repeat(50).toByteArray(Charsets.UTF_8)
        srcFile.writeBytes(content)
        val cache = tempFolder.newFolder("tb_cache")

        for (comp in listOf(ExtendedTarCompression.BZIP2, ExtendedTarCompression.XZ)) {
            val ext = if (comp == ExtendedTarCompression.BZIP2) "tar.bz2" else "tar.xz"
            val arc = File(tempFolder.root, "out.$ext")
            val cRes = ExtendedArchiveUtils.compressTarWith(listOf(srcFile), arc, comp, cache)
            assertTrue("$ext compress failed: ${cRes.exceptionOrNull()}", cRes.isSuccess)

            val listRes = ExtendedArchiveUtils.listCompressedTar(arc, comp, cache)
            assertTrue("$ext list failed: ${listRes.exceptionOrNull()}", listRes.isSuccess)
            assertTrue(listRes.getOrThrow().any { it.name.endsWith("sample.txt") })

            val dest = tempFolder.newFolder("dest_$ext")
            val extRes = ExtendedArchiveUtils.extractCompressedTar(arc, comp, dest, cache)
            assertTrue("$ext extract failed: ${extRes.exceptionOrNull()}", extRes.isSuccess)
            assertArrayEquals(content, File(dest, "sample.txt").readBytes())
        }
    }

    @Test
    fun extendedArchive_rejectsCorruptRarAnd7zGracefully() = runBlocking {
        val corruptRar = File(tempFolder.root, "bad.rar").apply { writeBytes("Rar!corrupt".toByteArray()) }
        val rarRes = ExtendedArchiveUtils.listRar(corruptRar)
        assertTrue(rarRes.isFailure)

        val corrupt7z = File(tempFolder.root, "bad.7z").apply { writeBytes(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C, 0, 0)) }
        val szRes = ExtendedArchiveUtils.list7z(corrupt7z)
        assertTrue(szRes.isFailure)
    }

    @Test
    fun extendedArchive_blocksRestrictedAndroidDestination() = runBlocking {
        val src = File(tempFolder.root, "ok.txt").apply { writeText("hi") }
        val out7z = File(tempFolder.root, "ok.7z")
        ExtendedArchiveUtils.compress7z(listOf(src), out7z).getOrThrow()

        val restricted = File("/storage/emulated/0/Android/data/com.other.app")
        val res = ExtendedArchiveUtils.extract7z(out7z, restricted)
        assertTrue(res.isFailure)
        val err = res.exceptionOrNull()
        assertTrue(err is FileOperationException && err.error == FileOpError.RestrictedPath)
    }

    // =========================================================================
    // EpubParser (DRM detection, path traversal rejection, safe parsing)
    // =========================================================================

    @Test
    fun epubParser_rejectsRootEscapingRelativePaths() {
        assertEquals("", EpubParser.resolveRelativePath("OEBPS/ch1.xhtml", "../../etc/passwd"))
        assertEquals("", EpubParser.resolveRelativePath("ch1.xhtml", "../secret.xml"))
        assertEquals("OEBPS/images/fig1.png", EpubParser.resolveRelativePath("OEBPS/text/ch1.xhtml", "../images/fig1.png"))
    }

    @Test
    fun epubParser_detectsDrmProtectedEpub() = runBlocking {
        val drmEpub = File(tempFolder.root, "drm.epub")
        ZipOutputStream(FileOutputStream(drmEpub)).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/encryption.xml"))
            zos.write(
                """<encryption><EncryptedData><EncryptionMethod Algorithm="http://ns.adobe.com/adept/encryption"/></EncryptedData></encryption>"""
                    .toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write("""<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray())
            zos.closeEntry()
        }
        val res = EpubParser.parse(drmEpub)
        assertTrue("Expected DrmProtected, got $res", res is EpubLoadResult.DrmProtected)
    }

    @Test
    fun epubParser_rejectsInvalidAndNonEpubFiles() = runBlocking {
        val fake = File(tempFolder.root, "fake.epub").apply { writeText("not a zip") }
        assertTrue(EpubParser.parse(fake) is EpubLoadResult.Corrupted)

        val emptyZip = File(tempFolder.root, "empty.epub")
        ZipOutputStream(FileOutputStream(emptyZip)).use { zos ->
            zos.putNextEntry(ZipEntry("readme.txt"))
            zos.write("hello".toByteArray())
            zos.closeEntry()
        }
        assertTrue(EpubParser.parse(emptyZip) is EpubLoadResult.Unsupported)
    }

    // =========================================================================
    // Id3TagWriter (preserves unknown frames & exact MPEG payload bytes)
    // =========================================================================

    @Test
    fun id3TagWriter_preservesUnknownFrameAndExactMpegPayload() = runBlocking {
        val mp3 = File(tempFolder.root, "track.mp3")
        val fakeMpegAudio = ByteArray(1024) { ((it * 31) and 0xFF).toByte() }
        // Build minimal ID3v2.3 header containing a custom unknown frame "PRIV" + "TIT2"
        val privPayload = "example.com\u0000opaque-data".toByteArray(Charsets.ISO_8859_1)
        val tit2Payload = byteArrayOf(0x03) + "Old Title".toByteArray(Charsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            write("PRIV".toByteArray(Charsets.ISO_8859_1))
            write(intToBe32(privPayload.size))
            write(byteArrayOf(0x00, 0x00))
            write(privPayload)

            write("TIT2".toByteArray(Charsets.ISO_8859_1))
            write(intToBe32(tit2Payload.size))
            write(byteArrayOf(0x00, 0x00))
            write(tit2Payload)
        }.toByteArray()
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            3, 0, 0,
            ((body.size shr 21) and 0x7F).toByte(),
            ((body.size shr 14) and 0x7F).toByte(),
            ((body.size shr 7) and 0x7F).toByte(),
            (body.size and 0x7F).toByte()
        )
        mp3.writeBytes(header + body + fakeMpegAudio)

        val writeRes = Id3TagWriter.writeMp3Tags(
            mp3,
            AudioTagData(title = "New Title", artist = "Tester")
        )
        assertTrue("writeMp3Tags failed: ${writeRes.exceptionOrNull()}", writeRes.isSuccess)

        val readBack = Id3TagWriter.readMp3Tags(mp3).getOrThrow()
        assertEquals("New Title", readBack.title)
        assertEquals("Tester", readBack.artist)

        val bytes = mp3.readBytes()
        val newBodySize = ((bytes[6].toInt() and 0x7F) shl 21) or
            ((bytes[7].toInt() and 0x7F) shl 14) or
            ((bytes[8].toInt() and 0x7F) shl 7) or
            (bytes[9].toInt() and 0x7F)
        val mpegAfter = bytes.copyOfRange(10 + newBodySize, bytes.size)
        assertArrayEquals("MPEG audio bytes must be untouched", fakeMpegAudio, mpegAfter)
        val tagSlice = String(bytes.copyOfRange(10, 10 + newBodySize), Charsets.ISO_8859_1)
        assertTrue("Unknown PRIV frame must be preserved", tagSlice.contains("PRIV") && tagSlice.contains("opaque-data"))
    }

    @Test
    fun id3TagWriter_rejectsNonMp3() = runBlocking {
        val flac = File(tempFolder.root, "audio.flac").apply { writeBytes(byteArrayOf(0x66, 0x4C, 0x61, 0x43)) }
        assertFalse(Id3TagWriter.isWritableFormat(flac))
        assertTrue(Id3TagWriter.writeMp3Tags(flac, AudioTagData(title = "x")).isFailure)
    }

    private fun mulVec(m: FloatArray, v: FloatArray): FloatArray {
        val out = FloatArray(4)
        for (row in 0..3) {
            out[row] = m[0 * 4 + row] * v[0] +
                m[1 * 4 + row] * v[1] +
                m[2 * 4 + row] * v[2] +
                m[3 * 4 + row] * v[3]
        }
        return out
    }

    private fun intToBe32(v: Int): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )
}
