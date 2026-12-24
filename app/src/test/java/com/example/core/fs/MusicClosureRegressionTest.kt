package com.example.core.fs

import com.example.data.AudioMetadataCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicClosureRegressionTest {

    @After
    fun tearDown() {
        AudioMetadataCache.resetMaxEntriesForTest()
    }

    // ---- LyricsParser ----

    @Test
    fun lyricsParser_preservesDeclaredOffsetBeyondManualClamp() {
        val raw = """
            [offset:120000]
            [01:00.00]First
            [02:30.00]Second
        """.trimIndent()
        val parsed = LyricsParser.parseLrcOrPlain(raw, "test.lrc")
        assertTrue(parsed.isSynced)
        assertEquals(120_000L, parsed.offsetMs)
        // positionMs 0 + file offset 120000 + manual 0 = 120000 => index 0 ("First" at 60s)
        assertEquals(0, parsed.activeLineIndex(positionMs = 0L, extraOffsetMs = 0L))
        // positionMs 30000 + file offset 120000 + manual 0 = 150000 => index 1 ("Second" at 150s)
        assertEquals(1, parsed.activeLineIndex(positionMs = 30_000L, extraOffsetMs = 0L))
        // manual negative offset shifts back cleanly without altering file offsetMs
        assertEquals(0, parsed.activeLineIndex(positionMs = 30_000L, extraOffsetMs = -5_000L))
    }

    @Test
    fun lyricsParser_preservesNegativeOffsetAndHandlesOverflow() {
        val raw = "[offset:-95000]\n[00:10.00]Line"
        val parsed = LyricsParser.parseLrcOrPlain(raw)
        assertEquals(-95_000L, parsed.offsetMs)
        assertEquals(-1, parsed.activeLineIndex(positionMs = 50_000L))
        assertEquals(0, parsed.activeLineIndex(positionMs = 105_000L))

        // Extreme Long.MAX_VALUE offset must saturate instead of wrapping negative
        val extreme = "[offset:${Long.MAX_VALUE}]\n[00:01.00]A\n[00:05.00]B"
        val parsedExtreme = LyricsParser.parseLrcOrPlain(extreme)
        assertEquals(Long.MAX_VALUE, parsedExtreme.offsetMs)
        assertEquals(1, parsedExtreme.activeLineIndex(positionMs = 1_000L, extraOffsetMs = 5_000L))

        // Beyond Long range offset must be ignored safely
        val invalidOffset = "[offset:999999999999999999999999999]\n[00:01.00]A"
        val parsedInvalid = LyricsParser.parseLrcOrPlain(invalidOffset)
        assertEquals(0L, parsedInvalid.offsetMs)
    }

    @Test
    fun lyricsParser_rejectsInvalidSecondsAndSortsMultiTimestamps() {
        val raw = """
            [00:60.00]Invalid sixty
            [01:99.50]Invalid ninety-nine
            [00:10.00][00:40.00]Chorus
            [00:25.00]Verse
        """.trimIndent()
        val parsed = LyricsParser.parseLrcOrPlain(raw)
        assertTrue(parsed.isSynced)
        assertEquals(3, parsed.lines.size)
        assertEquals(listOf(10_000L, 25_000L, 40_000L), parsed.lines.map { it.timeMs })
        assertEquals(0, parsed.activeLineIndex(12_000L))
        assertEquals(1, parsed.activeLineIndex(30_000L))
        assertEquals(2, parsed.activeLineIndex(45_000L))
    }

    // ---- SmartPlaylistEngine ----

    @Test
    fun smartPlaylistEngine_computesDeduplicatesAndFiltersMissingPaths() {
        val a = fileItem("/music/alpha.mp3", lastModified = 100L)
        val b = fileItem("/music/beta.mp3", lastModified = 300L)
        val c = fileItem("/music/gamma.mp3", lastModified = 200L)
        val duplicateB = fileItem("/music/beta.mp3", lastModified = 300L)

        val playlists = SmartPlaylistEngine.compute(
            allAudio = listOf(c, b, a, duplicateB),
            favoritePaths = setOf("/music/gamma.mp3", "/music/beta.mp3", "/music/deleted.mp3"),
            playHistory = listOf("/music/alpha.mp3", "/music/beta.mp3", "/music/alpha.mp3", "/music/gone.mp3"),
            playCounts = mapOf("/music/gamma.mp3" to 5, "/music/alpha.mp3" to 2, "/music/gone.mp3" to 99, "/music/beta.mp3" to 0),
            maxItems = 10
        ).associateBy { it.id }

        assertEquals(listOf("/music/beta.mp3", "/music/gamma.mp3"), playlists[SmartPlaylistId.FAVORITES]!!.items.map { it.path })
        assertEquals(listOf("/music/gamma.mp3", "/music/alpha.mp3"), playlists[SmartPlaylistId.MOST_PLAYED]!!.items.map { it.path })
        assertEquals(listOf("/music/alpha.mp3", "/music/beta.mp3"), playlists[SmartPlaylistId.RECENTLY_PLAYED]!!.items.map { it.path })
        assertEquals(listOf("/music/beta.mp3", "/music/gamma.mp3", "/music/alpha.mp3"), playlists[SmartPlaylistId.RECENTLY_ADDED]!!.items.map { it.path })
        assertTrue(SmartPlaylistEngine.compute(emptyList(), emptySet(), emptyList(), emptyMap()).isEmpty())
    }

    // ---- AudioQueueLogic.windowForPersistence ----

    @Test
    fun queuePersistenceWindow_keepsExactActiveTrackWhenQueueExceedsLimit() {
        val queue600 = (0 until 600).map { "/music/track_$it.mp3" }

        // Below limit
        val small = AudioQueueLogic.windowForPersistence(queue600.take(120), currentIndex = 55, maxEntries = 400)
        assertFalse(small.wasTruncated)
        assertEquals(120, small.paths.size)
        assertEquals("/music/track_55.mp3", small.paths[small.index])

        // Near start
        val startWin = AudioQueueLogic.windowForPersistence(queue600, currentIndex = 10, maxEntries = 400)
        assertTrue(startWin.wasTruncated)
        assertEquals(400, startWin.paths.size)
        assertEquals("/music/track_10.mp3", startWin.paths[startWin.index])

        // Middle past 400 (previously corrupted by .take(400)!)
        val midWin = AudioQueueLogic.windowForPersistence(queue600, currentIndex = 450, maxEntries = 400)
        assertTrue(midWin.wasTruncated)
        assertEquals(400, midWin.paths.size)
        assertEquals("/music/track_450.mp3", midWin.paths[midWin.index])

        // Very end
        val endWin = AudioQueueLogic.windowForPersistence(queue600, currentIndex = 599, maxEntries = 400)
        assertTrue(endWin.wasTruncated)
        assertEquals(400, endWin.paths.size)
        assertEquals(399, endWin.index)
        assertEquals("/music/track_599.mp3", endWin.paths[endWin.index])

        // Empty
        val empty = AudioQueueLogic.windowForPersistence(emptyList(), currentIndex = 5, maxEntries = 400)
        assertEquals(0, empty.paths.size)
        assertEquals(0, empty.index)
        assertFalse(empty.wasTruncated)
    }

    // ---- AudioMetadataCache ----

    @Test
    fun audioMetadataCache_enforcesLruFreshnessAndInvalidation() {
        AudioMetadataCache.setMaxEntriesForTest(3)
        val f1 = fileItem("/music/1.mp3", size = 100L, lastModified = 1L)
        val f1Modified = fileItem("/music/1.mp3", size = 120L, lastModified = 2L)
        val f2 = fileItem("/music/2.mp3", size = 100L, lastModified = 1L)
        val f3 = fileItem("/music/3.mp3", size = 100L, lastModified = 1L)
        val f4 = fileItem("/music/4.mp3", size = 100L, lastModified = 1L)

        AudioMetadataCache.put(f1, AudioTrackMeta(f1.path, "One"))
        AudioMetadataCache.put(f2, AudioTrackMeta(f2.path, "Two"))
        AudioMetadataCache.put(f3, AudioTrackMeta(f3.path, "Three"))
        // Touch f1 so f2 becomes eldest
        assertNotNull(AudioMetadataCache.get(f1))
        AudioMetadataCache.put(f4, AudioTrackMeta(f4.path, "Four"))

        assertEquals(3, AudioMetadataCache.size())
        assertNull(AudioMetadataCache.get(f2))
        assertNotNull(AudioMetadataCache.get(f1))
        // Different size/mtime must miss stale entry
        assertNull(AudioMetadataCache.get(f1Modified))

        // Invalidating path removes all versions for that path only
        AudioMetadataCache.invalidatePath(f1.path)
        assertNull(AudioMetadataCache.get(f1))
        assertNotNull(AudioMetadataCache.get(f3))

        AudioMetadataCache.trimToSize(1)
        assertEquals(1, AudioMetadataCache.size())

        AudioMetadataCache.clear()
        assertEquals(0, AudioMetadataCache.size())
    }

    private fun fileItem(path: String, size: Long = 1024L, lastModified: Long = 0L): FileItem =
        FileItem(
            path = path,
            name = path.substringAfterLast('/'),
            isDirectory = false,
            size = size,
            lastModified = lastModified,
            kind = FileKind.AUDIO
        )
}
