package com.example.core.fs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException

class ArchiveArtworkRegressionTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun apkFixture(): File {
        val file = temp.newFile("fixture.apk")
        val payload = ByteArray(512 * 1024).also { Random(42L).nextBytes(it) }
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("assets/payload.bin"))
            out.write(payload)
            out.closeEntry()
        }
        return file
    }

    @Test
    fun apkCompressionRunsOffCallerAndPreservesOriginalBytes() = runBlocking {
        val apk = apkFixture()
        val original = apk.readBytes()
        val caller = Thread.currentThread()
        for (level in listOf(ZipCompressionLevel.STORE, ZipCompressionLevel.BALANCED, ZipCompressionLevel.MAXIMUM)) {
            val output = File(temp.root, "fixture-${level.name}.zip")
            ArchiveCompressionRunner.run { checkActive ->
                assertNotSame(caller, Thread.currentThread())
                ZipUtils.compress(listOf(apk), output, checkActive = checkActive, compressionLevel = level).getOrThrow()
            }
            ZipFile(output).use { zip ->
                val entry = zip.getEntry(apk.name)
                assertEquals(original.size.toLong(), entry.size)
                assertArrayEquals(original, zip.getInputStream(entry).use { it.readBytes() })
            }
            assertArrayEquals(original, apk.readBytes())
        }
    }

    @Test
    fun apkTarAndGzipCompressionPreservesSourceAndEntry() = runBlocking {
        val apk = apkFixture()
        val original = apk.readBytes()
        for (container in listOf(TarUtils.OutputContainer.TAR, TarUtils.OutputContainer.TAR_GZ)) {
            val output = File(temp.root, "fixture-${container.name}.tar")
            ArchiveCompressionRunner.run { checkActive ->
                TarUtils.compress(listOf(apk), output, container, checkActive = checkActive).getOrThrow()
            }
            val entry = TarUtils.listEntries(output).getOrThrow().single()
            assertEquals(apk.name, entry.name)
            assertEquals(original.size.toLong(), entry.size)
            assertArrayEquals(original, apk.readBytes())
        }
    }

    @Test
    fun cancellationBeforeZipPromotionKeepsExistingArchiveAndRemovesTemp() = runBlocking {
        val apk = apkFixture()
        val input = apk.readBytes()
        val output = temp.newFile("existing.zip")
        val original = byteArrayOf(1, 2, 3)
        output.writeBytes(original)
        var cancelled = false
        val result = ArchiveCompressionRunner.run { checkActive ->
            ZipUtils.compress(
                listOf(apk), output,
                checkActive = {
                    checkActive()
                    if (cancelled) throw CancellationException("regression")
                },
                onByteProgress = { cancelled = true }
            )
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertArrayEquals(input, apk.readBytes())
        assertArrayEquals(original, output.readBytes())
        assertFalse(File(temp.root, "${output.name}.todfiles.tmp").exists())
    }

    @Test
    fun localSidecarMatchesOnlySameTrackAndSupportedImageExtension() {
        assertTrue(AudioArtworkRules.matchesExactTrackSidecar("Song", "SONG", "JpEg"))
        assertTrue(AudioArtworkRules.matchesExactTrackSidecar("Canción", "CANCIÓN", "PNG"))
        assertFalse(AudioArtworkRules.matchesExactTrackSidecar("Song", "Song 2", "jpg"))
        assertFalse(AudioArtworkRules.matchesExactTrackSidecar("Song", "Song", "apk"))
        assertFalse(AudioArtworkRules.matchesExactTrackSidecar("", "", "png"))
        assertFalse(AudioArtworkRules.hasAlbumFolderEvidence("Downloads", 3, 1, 0))
    }

    @Test
    fun id3ApicReadOnlyFallbackPreservesEmbeddedImageAndAudioBytes() = runBlocking {
        val mp3 = temp.newFile("covered.mp3")
        val audio = ByteArray(1024) { ((it * 31) and 0xff).toByte() }
        mp3.writeBytes(audio)
        // Synthetic PNG signature and fixture bytes; the test covers tag extraction,
        // not Android bitmap decoding.
        val artwork = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        Id3TagWriter.writeMp3Tags(
            mp3, AudioTagData(title = "Covered", artworkBytes = artwork, artworkMime = "image/png"),
            Id3TagWriter.ArtworkEditAction.REPLACE
        ).getOrThrow()
        val before = mp3.readBytes()
        val tags = Id3TagWriter.readMp3Tags(mp3).getOrThrow()
        assertArrayEquals(artwork, tags.artworkBytes)
        assertEquals("image/png", tags.artworkMime)
        assertArrayEquals(before, mp3.readBytes())
        assertArrayEquals(audio, before.takeLast(audio.size).toByteArray())
    }
}
