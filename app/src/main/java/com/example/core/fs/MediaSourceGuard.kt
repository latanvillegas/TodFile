package com.example.core.fs

import java.io.File
import java.net.URLDecoder
import java.util.Locale

enum class VideoAspectMode {
    FIT,
    FILL,
    ZOOM,
    ORIGINAL
}

enum class MediaErrorCategory {
    DECODER,
    SOURCE_IO,
    UNSUPPORTED_FORMAT,
    UNKNOWN
}

data class SubtitleCandidate(
    val path: String,
    val fileName: String,
    val mimeType: String,
    val languageTag: String?
)

/**
 * Pure Kotlin offline media policy, companion subtitle discovery, and error classification.
 * Kept free of Android framework dependencies so every rule is directly JVM unit-testable.
 */
object MediaSourceGuard {

    val PLAYBACK_SPEEDS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    // Matches formats actually parsed by Media3 1.12.0-rc02 DefaultSubtitleParserFactory.
    // MicroDVD (.sub) is excluded because it is unsupported by DefaultSubtitleParserFactory and
    // ambiguous with binary VobSub (.sub/.idx). Generic .xml is excluded to avoid matching NFO/metadata XMLs.
    private val SUBTITLE_MIME_BY_EXT: Map<String, String> = mapOf(
        "srt" to "application/x-subrip",
        "vtt" to "text/vtt",
        "ass" to "text/x-ssa",
        "ssa" to "text/x-ssa",
        "ttml" to "application/ttml+xml",
        "dfxp" to "application/ttml+xml"
    )

    private val ALLOWED_URI_SCHEMES = setOf("file", "content")

    /**
     * Decodes percent-encoded URI path segments up to two passes to catch single and double encoding
     * tricks (e.g. `%2e%2e`, `%252e%252e`, `%64ata`, `%00`).
     */
    fun decodePercentEncoded(raw: String): String? {
        var current = raw
        repeat(2) {
            if (!current.contains('%')) return current
            val decoded = runCatching {
                URLDecoder.decode(current.replace("+", "%2B"), "UTF-8")
            }.getOrNull() ?: return null
            if (decoded == current) return current
            current = decoded
        }
        return current
    }

    /**
     * Extracts a lowercase URI scheme if [raw] contains `scheme:...` syntax, or null for plain paths.
     */
    fun extractScheme(raw: String): String? {
        val trimmed = raw.trim()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return null
        val slashIdx = trimmed.indexOf('/')
        if (slashIdx in 0 until colonIdx) return null
        val candidate = trimmed.substring(0, colonIdx)
        val validSchemeChars = candidate.all { ch ->
            ch.isLetterOrDigit() || ch == '+' || ch == '-' || ch == '.'
        }
        return if (validSchemeChars && candidate.first().isLetter()) {
            candidate.lowercase(Locale.ROOT)
        } else {
            null
        }
    }

    /**
     * Enforces strictly offline source policy: only local absolute file paths, hostless `file://` URIs,
     * and `content://` URIs (note: a content:// provider may delegate storage externally outside the app).
     * Blocks network schemes, non-empty `file://` authorities, encoded traversal/control chars,
     * and restricted Android directories (Android/data, Android/obb, including via symlinks).
     */
    fun isAllowedSource(raw: String): Boolean {
        if (raw.isBlank()) return false
        if (raw.any { it.code < 0x20 || it.code == 0x7F }) return false
        val trimmed = raw.trim()
        val scheme = extractScheme(trimmed)
        return when (scheme) {
            null -> {
                val decoded = decodePercentEncoded(trimmed) ?: return false
                if (decoded.any { it.code < 0x20 || it.code == 0x7F }) return false
                trimmed.startsWith("/") &&
                    decoded.startsWith("/") &&
                    !SafePathGuard.isRestrictedAndroidPath(trimmed) &&
                    !SafePathGuard.isRestrictedAndroidPath(decoded)
            }
            "file" -> {
                if (!trimmed.startsWith("file://", ignoreCase = true)) return false
                val afterScheme = trimmed.substring(7)
                // Reject non-empty authority/host (e.g. file://evil.com/path).
                if (!afterScheme.startsWith("/")) return false
                val rawPath = afterScheme.substringBefore('#').substringBefore('?')
                val decodedPath = decodePercentEncoded(rawPath) ?: return false
                if (decodedPath.any { it.code < 0x20 || it.code == 0x7F }) return false
                rawPath.isNotBlank() &&
                    decodedPath.startsWith("/") &&
                    !SafePathGuard.isRestrictedAndroidPath(rawPath) &&
                    !SafePathGuard.isRestrictedAndroidPath(decodedPath)
            }
            "content" -> {
                if (!trimmed.startsWith("content://", ignoreCase = true)) return false
                val rest = trimmed.substring("content://".length)
                val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
                val decoded = decodePercentEncoded(trimmed) ?: return false
                if (decoded.any { it.code < 0x20 || it.code == 0x7F }) return false
                authority.isNotBlank()
            }
            else -> scheme in ALLOWED_URI_SCHEMES && false
        }
    }

    /**
     * Filters a playback queue down to allowed offline sources while keeping [selectedIndex]
     * anchored to the same item when possible.
     */
    fun filterAllowedSources(paths: List<String>, selectedIndex: Int): Pair<List<String>, Int> {
        if (paths.isEmpty()) return emptyList<String>() to -1
        val clampedOriginal = selectedIndex.coerceIn(0, paths.lastIndex)
        val filtered = ArrayList<String>(paths.size)
        var mappedIndex = 0
        var foundTarget = false
        for ((idx, raw) in paths.withIndex()) {
            if (isAllowedSource(raw)) {
                if (idx == clampedOriginal) {
                    mappedIndex = filtered.size
                    foundTarget = true
                } else if (!foundTarget && idx < clampedOriginal) {
                    mappedIndex = filtered.size + 1
                }
                filtered.add(raw)
            }
        }
        if (filtered.isEmpty()) return emptyList<String>() to -1
        return filtered to mappedIndex.coerceIn(0, filtered.lastIndex)
    }

    fun subtitleMimeTypeFor(fileName: String): String? {
        val ext = FileTypeClassifier.extensionOf(fileName)
        return SUBTITLE_MIME_BY_EXT[ext]
    }

    fun extractLanguageTag(videoBaseName: String, subtitleFileName: String): String? {
        val subBase = subtitleFileName.substringBeforeLast('.', missingDelimiterValue = subtitleFileName)
        if (subBase.equals(videoBaseName, ignoreCase = true)) return null
        if (!subBase.startsWith("$videoBaseName.", ignoreCase = true)) return null
        val suffix = subBase.substring(videoBaseName.length + 1).trim()
        if (suffix.isEmpty()) return null
        return suffix.take(16)
    }

    /**
     * Discovers local companion subtitle files residing next to [videoPath] sharing the video base name
     * (e.g. `movie.srt`, `movie.es.vtt`). Never accesses restricted directories or remote URIs.
     */
    fun findCompanionSubtitles(videoPath: String): List<SubtitleCandidate> {
        if (videoPath.startsWith("content://", ignoreCase = true)) return emptyList()
        val normalizedPath = if (videoPath.startsWith("file://", ignoreCase = true)) {
            videoPath.substring(7)
        } else {
            videoPath
        }
        if (!isAllowedSource(normalizedPath)) return emptyList()
        val videoFile = File(normalizedPath)
        val parent = videoFile.parentFile ?: return emptyList()
        if (!parent.isDirectory || SafePathGuard.isRestrictedAndroidPath(parent.absolutePath)) {
            return emptyList()
        }
        val baseName = videoFile.nameWithoutExtension
        if (baseName.isBlank()) return emptyList()
        val siblings = runCatching { parent.listFiles() }.getOrNull() ?: return emptyList()
        return siblings
            .asSequence()
            .filter { it.isFile && it.canRead() }
            .mapNotNull { candidate ->
                val mime = subtitleMimeTypeFor(candidate.name) ?: return@mapNotNull null
                val subBase = candidate.nameWithoutExtension
                val matchesExact = subBase.equals(baseName, ignoreCase = true)
                val matchesLang = subBase.startsWith("$baseName.", ignoreCase = true)
                if (!matchesExact && !matchesLang) return@mapNotNull null
                if (SafePathGuard.isRestrictedAndroidPath(candidate.absolutePath)) return@mapNotNull null
                SubtitleCandidate(
                    path = candidate.absolutePath,
                    fileName = candidate.name,
                    mimeType = mime,
                    languageTag = extractLanguageTag(baseName, candidate.name)
                )
            }
            .sortedBy { it.fileName.lowercase(Locale.ROOT) }
            .toList()
    }

    /**
     * Maps Media3 PlaybackException error code integers (decoupled from Android classes for JVM testing)
     * into concise user-facing error categories.
     * Matches androidx.media3.common.PlaybackException ERROR_CODE_* ranges:
     * - 2000..2999: IO / source errors
     * - 3000..3999: Parsing / container / unsupported format
     * - 4000..4999: Decoder errors
     */
    fun classifyErrorCode(errorCode: Int): MediaErrorCategory = when (errorCode) {
        in 2000..2999 -> MediaErrorCategory.SOURCE_IO
        in 3000..3999 -> MediaErrorCategory.UNSUPPORTED_FORMAT
        in 4000..4999 -> MediaErrorCategory.DECODER
        else -> MediaErrorCategory.UNKNOWN
    }

    /**
     * Clamps video aspect ratio into Android PiP's accepted [1 / 2.39, 2.39] range so
     * setAspectRatio never throws IllegalArgumentException on ultrawide or tall clips.
     */
    fun clampPipAspectRatio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toFloat() / height.toFloat()
        return when {
            ratio > 2.38f -> 238 to 100
            ratio < 0.42f -> 100 to 238
            else -> width.coerceAtMost(10000) to height.coerceAtMost(10000)
        }
    }
}

/**
 * Prevents infinite auto-skip loops when consecutive tracks fail under RepeatMode.ALL or RepeatMode.ONE.
 * Reset whenever a track begins playing cleanly or the user manually selects a new queue/track.
 */
class AudioErrorRecoveryGuard {
    var consecutiveFailureCount: Int = 0
        private set

    fun recordError(queueSize: Int, repeatMode: RepeatMode): Boolean {
        consecutiveFailureCount++
        if (queueSize <= 1) return false
        if (repeatMode == RepeatMode.ONE) return false
        return consecutiveFailureCount < queueSize
    }

    fun reset() {
        consecutiveFailureCount = 0
    }
}
