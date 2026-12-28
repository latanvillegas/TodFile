package com.example.core.fs

import kotlin.math.pow

enum class MusicLibraryTab {
    SONGS,
    ALBUMS,
    ARTISTS,
    GENRES,
    FOLDERS,
    FAVORITES,
    RECENTS,
    PLAYLISTS
}

enum class MusicSortOption {
    TITLE,
    ARTIST,
    ALBUM,
    RECENT,
    SIZE
}

data class AudioTrackMeta(
    val path: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val folderPath: String = "",
    val folderName: String = "",
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val durationMs: Long = 0L
)

data class AbLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val active: Boolean = false
) {
    val isValid: Boolean
        get() = pointAMs != null && pointBMs != null && pointBMs > pointAMs + 250L

    fun shouldLoopAt(positionMs: Long): Boolean =
        active && isValid && positionMs >= (pointBMs ?: Long.MAX_VALUE)
}

object AudioPitchMath {
    const val MIN_SEMITONES = -12f
    const val MAX_SEMITONES = 12f

    fun semitonesToPitchFactor(semitones: Float): Float {
        val clamped = semitones.coerceIn(MIN_SEMITONES, MAX_SEMITONES)
        return 2.0.pow(clamped / 12.0).toFloat().coerceIn(0.5f, 2.0f)
    }

    fun formatSemitones(semitones: Float): String {
        val rounded = kotlin.math.round(semitones * 2f) / 2f
        return when {
            rounded == 0f -> "0 st"
            rounded > 0f && rounded % 1f == 0f -> "+${rounded.toInt()} st"
            rounded < 0f && rounded % 1f == 0f -> "${rounded.toInt()} st"
            rounded > 0f -> "+$rounded st"
            else -> "$rounded st"
        }
    }
}

/**
 * Strict anti-pollution rules for conservative album folder and sidecar cover matching.
 * Prevents assigning random images inside Downloads, WhatsApp, DCIM, or mixed folders as album art.
 */
object AudioArtworkRules {
    val SIDECAR_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp", "avif", "heic", "heif", "bmp", "gif", "jfif", "jpe")
    val VIDEO_SIBLING_EXTENSIONS = listOf("mp4", "mkv", "webm", "mov", "m4v")
    val ALBUM_COVER_BASENAMES = listOf("cover", "folder", "album", "front", "artwork")

    private val BLOCKED_FOLDER_NAMES = setOf(
        "download", "downloads", "descargas",
        "whatsapp", "whatsapp audio", "whatsapp documents", "whatsapp images",
        "telegram", "telegram audio", "telegram documents",
        "dcim", "camera", "pictures", "screenshots", "images", "photos",
        "documents", "documentos", "received", "todfiles",
        "bluetooth", "ringtones", "notifications", "alarms",
        "recordings", "voice recorder", "podcasts", "audiobooks",
        "emulated", "0", "sdcard", "storage", "android", "data", "obb"
    )

    private val GENERIC_STEM_NAMES = setOf(
        "audio", "music", "musica", "música", "track", "pista", "song", "cancion", "canción",
        "recording", "grabacion", "grabación", "voice", "voz", "untitled", "sin titulo", "sample"
    )

    fun matchesExactTrackSidecar(trackBase: String, coverBase: String, extension: String): Boolean =
        trackBase.isNotBlank() && trackBase.equals(coverBase, ignoreCase = true) &&
            extension.lowercase() in SIDECAR_EXTENSIONS

    /**
     * Returns ordered stem candidates for a track: first its exact stem, followed (if different
     * and non-generic) by its stem with explicit export/take qualifiers stripped (e.g. "_Audio",
     * "(Version 2)", "(Take 2)", "(Instrumental)"). Plain numbered titles like "Song 2" are preserved.
     */
    fun candidateTrackStems(trackBase: String): List<String> {
        val trimmed = trackBase.trim()
        if (trimmed.isEmpty()) return emptyList()
        val stripped = LocalAudioArtworkReader.stripTrackVariantQualifiers(trimmed)
        return if (stripped.isNotEmpty() &&
            !stripped.equals(trimmed, ignoreCase = true) &&
            stripped.lowercase() !in GENERIC_STEM_NAMES
        ) {
            listOf(trimmed, stripped)
        } else {
            listOf(trimmed)
        }
    }

    fun isSafeCanonicalStem(stem: String): Boolean {
        val norm = stem.trim().lowercase()
        return norm.length >= 4 && norm !in GENERIC_STEM_NAMES
    }

    fun isSafeAlbumFolderName(folderName: String): Boolean {
        val norm = folderName.trim().lowercase()
        if (norm.isEmpty()) return false
        return norm !in BLOCKED_FOLDER_NAMES
    }

    /**
     * Checks whether a directory listing provides clear evidence of a dedicated music/album folder:
     * - Folder name is not a generic/shared download or camera folder.
     * - Contains at least 1 audio file.
     * - No video/document/archive clutter dominating the folder (audio files >= 75% of non-image files).
     * - Limited image count (<= 6 images) so photo dumps never pollute music artwork.
     */
    fun hasAlbumFolderEvidence(
        folderName: String,
        audioCount: Int,
        imageCount: Int,
        otherNonAudioCount: Int
    ): Boolean {
        if (!isSafeAlbumFolderName(folderName)) return false
        if (audioCount <= 0) return false
        if (imageCount > 6) return false
        val totalNonImage = audioCount + otherNonAudioCount
        return totalNonImage > 0 && audioCount * 4 >= totalNonImage * 3
    }
}

enum class SmartPlaylistId {
    FAVORITES,
    MOST_PLAYED,
    RECENTLY_PLAYED,
    RECENTLY_ADDED
}

data class SmartPlaylist(
    val id: SmartPlaylistId,
    val items: List<FileItem>
)

/**
 * Pure-JVM on-demand calculator for 100% offline smart playlists.
 * Uses only real local files, user favorites, local play history, and play counts.
 */
object SmartPlaylistEngine {
    const val DEFAULT_MAX_ITEMS = 100

    fun compute(
        allAudio: List<FileItem>,
        favoritePaths: Set<String>,
        playHistory: List<String>,
        playCounts: Map<String, Int>,
        maxItems: Int = DEFAULT_MAX_ITEMS
    ): List<SmartPlaylist> {
        if (allAudio.isEmpty()) return emptyList()
        val cap = maxItems.coerceIn(1, 500)
        val byPath = allAudio.associateBy { it.path }

        val favorites = allAudio
            .asSequence()
            .filter { it.path in favoritePaths }
            .distinctBy { it.path }
            .sortedBy { it.name.lowercase() }
            .take(cap)
            .toList()

        val mostPlayed = playCounts.entries
            .asSequence()
            .filter { it.value > 0 && it.key in byPath }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { byPath[it.key]?.name?.lowercase().orEmpty() })
            .mapNotNull { byPath[it.key] }
            .take(cap)
            .toList()

        val recentlyPlayed = playHistory
            .asSequence()
            .distinct()
            .mapNotNull { byPath[it] }
            .take(cap)
            .toList()

        val recentlyAdded = allAudio
            .asSequence()
            .distinctBy { it.path }
            .sortedByDescending { it.lastModified }
            .take(cap)
            .toList()

        return listOf(
            SmartPlaylist(SmartPlaylistId.FAVORITES, favorites),
            SmartPlaylist(SmartPlaylistId.MOST_PLAYED, mostPlayed),
            SmartPlaylist(SmartPlaylistId.RECENTLY_PLAYED, recentlyPlayed),
            SmartPlaylist(SmartPlaylistId.RECENTLY_ADDED, recentlyAdded)
        )
    }
}
