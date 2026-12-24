package com.example.core.fs

import java.io.File
import java.nio.charset.Charset

data class LyricLine(
    val timeMs: Long?,
    val text: String
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val offsetMs: Long = 0L,
    val sourceLabel: String = ""
) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /**
     * Returns index of the currently active synced lyric line for [positionMs] + [extraOffsetMs].
     * Uses binary search for O(log N) lookup with zero per-frame allocation.
     */
    fun activeLineIndex(positionMs: Long, extraOffsetMs: Long = 0L): Int {
        if (!isSynced || lines.isEmpty()) return -1
        val target = saturatingAdd(saturatingAdd(positionMs, offsetMs), extraOffsetMs)
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val t = lines[mid].timeMs ?: Long.MAX_VALUE
            if (t <= target) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    private fun saturatingAdd(a: Long, b: Long): Long {
        val sum = a + b
        return if (((a xor sum) and (b xor sum)) < 0L) {
            if (a >= 0L) Long.MAX_VALUE else Long.MIN_VALUE
        } else {
            sum
        }
    }
}

/**
 * Pure-JVM bounded parser for offline local lyrics (.lrc, unambiguous .txt, and embedded USLT).
 * Strictly offline with max byte/line caps to protect RAM on low-end devices.
 */
object LyricsParser {
    const val MAX_LYRICS_BYTES = 512 * 1024
    const val MAX_LYRICS_LINES = 2000

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val META_TAG_REGEX = Regex("""^\[[a-z]{2,4}:[^]]*]$""", RegexOption.IGNORE_CASE)

    fun parseLrcOrPlain(raw: String, sourceLabel: String = ""): ParsedLyrics {
        if (raw.isBlank()) return ParsedLyrics(emptyList(), isSynced = false, sourceLabel = sourceLabel)
        val cleaned = raw.removePrefix("\uFEFF")
        val rawLines = cleaned.lineSequence().take(MAX_LYRICS_LINES).toList()

        var offsetMs = 0L
        val synced = ArrayList<LyricLine>(rawLines.size)
        val plain = ArrayList<LyricLine>(rawLines.size)

        for (line in rawLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                if (synced.isEmpty() && plain.isNotEmpty() && plain.last().text.isNotEmpty()) {
                    plain.add(LyricLine(null, ""))
                }
                continue
            }
            OFFSET_REGEX.find(trimmed)?.let { m ->
                offsetMs = m.groupValues[1].toLongOrNull() ?: offsetMs
                continue
            }
            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val text = TIMESTAMP_REGEX.replace(trimmed, "").trim()
                if (text.isEmpty()) continue
                for (match in matches) {
                    val mins = match.groupValues[1].toLongOrNull() ?: continue
                    val secs = match.groupValues[2].toLongOrNull() ?: continue
                    if (mins < 0L || secs !in 0L..59L) continue
                    val fracRaw = match.groupValues[3]
                    val millis = when (fracRaw.length) {
                        0 -> 0L
                        1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                        else -> fracRaw.take(3).toLongOrNull() ?: 0L
                    }
                    synced.add(LyricLine(mins * 60_000L + secs * 1000L + millis, text))
                }
            } else if (!META_TAG_REGEX.matches(trimmed)) {
                plain.add(LyricLine(null, trimmed))
            }
        }

        return if (synced.isNotEmpty()) {
            val sorted = synced.sortedBy { it.timeMs ?: 0L }
            ParsedLyrics(sorted, isSynced = true, offsetMs = offsetMs, sourceLabel = sourceLabel)
        } else {
            val trimmedPlain = plain.dropLastWhile { it.text.isEmpty() }
            ParsedLyrics(trimmedPlain, isSynced = false, offsetMs = 0L, sourceLabel = sourceLabel)
        }
    }

    fun readFileSafely(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        val len = file.length()
        if (len <= 0L || len > MAX_LYRICS_BYTES) return null
        return runCatching {
            val bytes = file.readBytes()
            decodeSmart(bytes)
        }.getOrNull()
    }

    fun decodeSmart(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> {
                val utf8 = String(bytes, Charsets.UTF_8)
                val replacementCount = utf8.count { it == '\uFFFD' }
                if (replacementCount > 0 && replacementCount * 10 > utf8.length.coerceAtLeast(1)) {
                    String(bytes, Charset.forName("ISO-8859-1"))
                } else {
                    utf8
                }
            }
        }
    }

    /**
     * Looks up local sidecar lyrics for an audio file path:
     * 1. `<basename>.lrc` (case-insensitive match for exact basename)
     * 2. `<basename>.txt` (only when unambiguously matching exact audio basename and non-empty)
     * 3. Embedded MP3 USLT tag via [Id3TagWriter.readMp3Lyrics]
     */
    fun findLocalLyricsForAudio(audioPath: String): ParsedLyrics? {
        if (audioPath.startsWith("content://", ignoreCase = true)) return null
        val audioFile = File(audioPath)
        if (!audioFile.exists() || !audioFile.isFile) return null
        val parent = audioFile.parentFile ?: return null
        val base = audioFile.nameWithoutExtension
        if (base.isBlank()) return null

        val lrcCandidates = listOf(File(parent, "$base.lrc"), File(parent, "$base.LRC"))
        val lrcFile = lrcCandidates.firstOrNull { it.exists() && it.isFile }
        if (lrcFile != null) {
            readFileSafely(lrcFile)?.let { text ->
                val parsed = parseLrcOrPlain(text, sourceLabel = lrcFile.name)
                if (!parsed.isEmpty) return parsed
            }
        }

        val txtCandidates = listOf(File(parent, "$base.txt"), File(parent, "$base.TXT"))
        val txtFile = txtCandidates.firstOrNull { it.exists() && it.isFile }
        if (txtFile != null) {
            readFileSafely(txtFile)?.let { text ->
                val parsed = parseLrcOrPlain(text, sourceLabel = txtFile.name)
                if (!parsed.isEmpty) return parsed
            }
        }

        if (Id3TagWriter.isWritableFormat(audioFile)) {
            Id3TagWriter.readMp3Lyrics(audioFile)?.let { embedded ->
                val parsed = parseLrcOrPlain(embedded, sourceLabel = "USLT")
                if (!parsed.isEmpty) return parsed
            }
        }
        return null
    }
}
