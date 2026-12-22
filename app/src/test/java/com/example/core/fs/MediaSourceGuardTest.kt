package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaSourceGuardTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun offlinePolicy_allowsOnlyLocalPathsFileAndContentUris() {
        assertTrue(MediaSourceGuard.isAllowedSource("/storage/emulated/0/Music/song.mp3"))
        assertTrue(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Movies/clip.mp4"))
        assertTrue(MediaSourceGuard.isAllowedSource("content://media/external/audio/media/42"))
        assertTrue(MediaSourceGuard.isAllowedSource("CONTENT://com.android.providers.downloads/document/99"))

        assertFalse(MediaSourceGuard.isAllowedSource(""))
        assertFalse(MediaSourceGuard.isAllowedSource("   "))
        assertFalse(MediaSourceGuard.isAllowedSource("http://example.com/song.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("https://example.com/video.mp4"))
        assertFalse(MediaSourceGuard.isAllowedSource("rtsp://stream.local/live"))
        assertFalse(MediaSourceGuard.isAllowedSource("rtmp://stream.local/live"))
        assertFalse(MediaSourceGuard.isAllowedSource("ftp://server/file.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("ws://server/socket"))
        assertFalse(MediaSourceGuard.isAllowedSource("wss://server/socket"))
        assertFalse(MediaSourceGuard.isAllowedSource("data:audio/mpeg;base64,AAAA"))
        assertFalse(MediaSourceGuard.isAllowedSource("javascript:alert(1)"))
        assertFalse(MediaSourceGuard.isAllowedSource("/storage/emulated/0/Android/data/com.foo/a.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Android/obb/com.foo/b.mp4"))
        assertFalse(MediaSourceGuard.isAllowedSource("/storage/emulated/0/Music/bad\nname.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("relative/path.mp3"))
    }

    @Test
    fun filterAllowedSources_removesRemoteAndRemapsSelectedIndex() {
        val raw = listOf(
            "https://evil.example/a.mp3",
            "/storage/emulated/0/Music/one.mp3",
            "rtsp://evil.example/b.mp3",
            "/storage/emulated/0/Music/two.mp3",
            "content://media/external/audio/media/7"
        )
        val (filtered, mappedIdx) = MediaSourceGuard.filterAllowedSources(raw, selectedIndex = 3)
        assertEquals(
            listOf(
                "/storage/emulated/0/Music/one.mp3",
                "/storage/emulated/0/Music/two.mp3",
                "content://media/external/audio/media/7"
            ),
            filtered
        )
        assertEquals(1, mappedIdx)

        val (emptyFiltered, emptyIdx) = MediaSourceGuard.filterAllowedSources(
            listOf("http://a", "https://b"),
            selectedIndex = 0
        )
        assertTrue(emptyFiltered.isEmpty())
        assertEquals(-1, emptyIdx)
    }

    @Test
    fun subtitleDiscovery_matchesExactAndLanguageVariantsOnly() {
        val dir = tempFolder.newFolder("movies")
        val video = File(dir, "vacation.mp4").apply { writeText("v") }
        File(dir, "vacation.srt").apply { writeText("s1") }
        File(dir, "vacation.es.vtt").apply { writeText("s2") }
        File(dir, "vacation.en.ass").apply { writeText("s3") }
        File(dir, "vacation_other.srt").apply { writeText("ignore") }
        File(dir, "unrelated.srt").apply { writeText("ignore") }
        File(dir, "vacation.txt").apply { writeText("ignore") }

        val subs = MediaSourceGuard.findCompanionSubtitles(video.absolutePath)
        assertEquals(listOf("vacation.en.ass", "vacation.es.vtt", "vacation.srt"), subs.map { it.fileName })
        assertEquals("en", subs[0].languageTag)
        assertEquals("text/x-ssa", subs[0].mimeType)
        assertEquals("es", subs[1].languageTag)
        assertEquals("text/vtt", subs[1].mimeType)
        assertNull(subs[2].languageTag)
        assertEquals("application/x-subrip", subs[2].mimeType)

        assertTrue(MediaSourceGuard.findCompanionSubtitles("content://media/external/video/media/1").isEmpty())
    }

    @Test
    fun errorClassificationAndPipAspectRatio_stayWithinSafeBounds() {
        assertEquals(MediaErrorCategory.SOURCE_IO, MediaSourceGuard.classifyErrorCode(2005))
        assertEquals(MediaErrorCategory.UNSUPPORTED_FORMAT, MediaSourceGuard.classifyErrorCode(3001))
        assertEquals(MediaErrorCategory.DECODER, MediaSourceGuard.classifyErrorCode(4003))
        assertEquals(MediaErrorCategory.UNKNOWN, MediaSourceGuard.classifyErrorCode(1000))

        assertEquals(16 to 9, MediaSourceGuard.clampPipAspectRatio(0, 0))
        assertEquals(1920 to 1080, MediaSourceGuard.clampPipAspectRatio(1920, 1080))
        assertEquals(238 to 100, MediaSourceGuard.clampPipAspectRatio(4000, 1000))
        assertEquals(100 to 238, MediaSourceGuard.clampPipAspectRatio(500, 3000))
    }

    @Test
    fun audioQueueLogic_remainsConsistentForAllRepeatAndShuffleModes() {
        assertEquals(1, AudioQueueLogic.nextIndex(0, 3, RepeatMode.OFF, shuffle = false))
        assertNull(AudioQueueLogic.nextIndex(2, 3, RepeatMode.OFF, shuffle = false))
        assertEquals(0, AudioQueueLogic.nextIndex(2, 3, RepeatMode.ALL, shuffle = false))
        assertEquals(1, AudioQueueLogic.nextIndex(1, 3, RepeatMode.ONE, shuffle = false))
        assertEquals(1, AudioQueueLogic.previousIndex(1, 3, positionMs = 5000L, RepeatMode.OFF))
        assertEquals(2, AudioQueueLogic.previousIndex(0, 3, positionMs = 500L, RepeatMode.ALL))
        val picked = AudioQueueLogic.nextIndex(1, 3, RepeatMode.ALL, shuffle = true) { 1 }
        assertEquals(2, picked)
    }

    @Test
    fun offlinePolicy_blocksEncodedTraversalHostSpoofingAndNullBytes() {
        assertFalse(MediaSourceGuard.isAllowedSource("file://evil.example/storage/emulated/0/song.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Android/%64ata/com.foo/a.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Android/foo/%2e%2e/data/x.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Android/foo/%252e%252e/obb/x.mp4"))
        assertFalse(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Music/song%00.mp3"))
        assertFalse(MediaSourceGuard.isAllowedSource("content:///empty-authority/item"))
        assertFalse(MediaSourceGuard.isAllowedSource("content://media/external/audio/%00bad"))
        assertTrue(MediaSourceGuard.isAllowedSource("file:///storage/emulated/0/Music/My%20Song.mp3"))
    }

    @Test
    fun subtitleDiscovery_excludesUnsupportedMicroDvdSubAndGenericXml() {
        assertNull(MediaSourceGuard.subtitleMimeTypeFor("movie.sub"))
        assertNull(MediaSourceGuard.subtitleMimeTypeFor("movie.xml"))
        assertEquals("application/x-subrip", MediaSourceGuard.subtitleMimeTypeFor("movie.srt"))
        assertEquals("application/ttml+xml", MediaSourceGuard.subtitleMimeTypeFor("movie.ttml"))
        assertEquals("application/ttml+xml", MediaSourceGuard.subtitleMimeTypeFor("movie.dfxp"))

        val dir = tempFolder.newFolder("subs_filter")
        val video = File(dir, "clip.mp4").apply { writeText("v") }
        File(dir, "clip.sub").apply { writeText("{1}{25}hello") }
        File(dir, "clip.xml").apply { writeText("<movie/>") }
        File(dir, "clip.srt").apply { writeText("1\n00:00:00,000 --> 00:00:01,000\nHi") }

        val subs = MediaSourceGuard.findCompanionSubtitles(video.absolutePath)
        assertEquals(listOf("clip.srt"), subs.map { it.fileName })
    }

    @Test
    fun audioErrorRecoveryGuard_stopsInfiniteLoopsOnRepeatAllAndOne() {
        val guard = AudioErrorRecoveryGuard()
        // Queue of 3 under RepeatMode.ALL: skip 2 times, stop on the 3rd consecutive failure.
        assertTrue(guard.recordError(queueSize = 3, repeatMode = RepeatMode.ALL))
        assertTrue(guard.recordError(queueSize = 3, repeatMode = RepeatMode.ALL))
        assertFalse(guard.recordError(queueSize = 3, repeatMode = RepeatMode.ALL))
        assertEquals(3, guard.consecutiveFailureCount)

        // Reset restores recovery after successful playback.
        guard.reset()
        assertEquals(0, guard.consecutiveFailureCount)
        assertTrue(guard.recordError(queueSize = 3, repeatMode = RepeatMode.OFF))

        // RepeatMode.ONE and single-track queues never auto-skip.
        guard.reset()
        assertFalse(guard.recordError(queueSize = 3, repeatMode = RepeatMode.ONE))
        guard.reset()
        assertFalse(guard.recordError(queueSize = 1, repeatMode = RepeatMode.ALL))
    }
}
