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
        assertTrue(AudioArtworkRules.matchesExactTrackSidecar("Portada", "portada", "AVIF"))
        assertTrue(AudioArtworkRules.matchesExactTrackSidecar("Portada", "portada", "heic"))
        assertFalse(AudioArtworkRules.matchesExactTrackSidecar("Song", "Song 2", "jpg"))
        assertFalse(AudioArtworkRules.matchesExactTrackSidecar("Song", "Song", "apk"))
        assertFalse(AudioArtworkRules.matchesExactTrackSidecar("", "", "png"))
        assertFalse(AudioArtworkRules.hasAlbumFolderEvidence("Downloads", 3, 1, 0))
        assertEquals(
            listOf("Ahora Te Vas_Audio", "Ahora Te Vas"),
            AudioArtworkRules.candidateTrackStems("Ahora Te Vas_Audio")
        )
        assertEquals(
            listOf("A Un Milímetro (Version 2)", "A Un Milímetro"),
            AudioArtworkRules.candidateTrackStems("A Un Milímetro (Version 2)")
        )
        assertEquals(
            listOf("Song 2"),
            AudioArtworkRules.candidateTrackStems("Song 2")
        )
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

    @Test
    fun sidecarArtworkRoundTripWritesReplacesAndRemovesWithoutTouchingAudio() = runBlocking {
        val wav = temp.newFile("Ahora Te Vas_Audio.wav")
        val rawWave = "RIFF\u0004\u0000\u0000\u0000WAVE".toByteArray(Charsets.ISO_8859_1)
        wav.writeBytes(rawWave)
        val pngBytes = ByteArray(128) { (it and 0xff).toByte() }.also {
            it[0] = 0x89.toByte(); it[1] = 0x50; it[2] = 0x4e; it[3] = 0x47
        }
        val jpgBytes = ByteArray(96) { ((it * 7) and 0xff).toByte() }.also {
            it[0] = 0xff.toByte(); it[1] = 0xd8.toByte(); it[2] = 0xff.toByte()
        }

        val savedPng = Id3TagWriter.writeSidecarArtwork(wav, pngBytes, "image/png").getOrThrow()
        assertEquals("Ahora Te Vas_Audio.png", savedPng.name)
        assertArrayEquals(pngBytes, Id3TagWriter.readSidecarArtwork(wav)?.second)
        assertArrayEquals(rawWave, wav.readBytes())

        val savedJpg = Id3TagWriter.writeSidecarArtwork(wav, jpgBytes, "image/jpeg").getOrThrow()
        assertEquals("Ahora Te Vas_Audio.jpg", savedJpg.name)
        assertFalse("Old .png sidecar must be cleaned up on replace", savedPng.exists())
        assertArrayEquals(jpgBytes, Id3TagWriter.readSidecarArtwork(wav)?.second)

        Id3TagWriter.removeSidecarArtwork(wav).getOrThrow()
        assertFalse(savedJpg.exists())
        assertEquals(null, Id3TagWriter.readSidecarArtwork(wav))
        assertArrayEquals(rawWave, wav.readBytes())
    }
}
