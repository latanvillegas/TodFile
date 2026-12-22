package com.example.core.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class LocalPlaylist(
    val id: String,
    val name: String,
    val trackPaths: List<String>,
    val updatedAt: Long = System.currentTimeMillis()
)

data class PlaylistImportReport(
    val tracks: List<String>,
    val rejectedRemoteCount: Int,
    val missingCount: Int,
    val isHlsManifest: Boolean = false
)

/**
 * Strictly offline M3U / M3U8 playlist parser and exporter.
 * - Supports UTF-8, BOM, #EXTINF metadata, relative & absolute local paths.
 * - Explicitly rejects remote URLs (http/https/rtsp/mms) and HLS streaming manifests (#EXT-X-*).
 */
object PlaylistUtils {
    private val REMOTE_SCHEMES = listOf("http://", "https://", "rtsp://", "rtsps://", "mms://", "ftp://")

    fun isRemoteUri(line: String): Boolean {
        val low = line.trim().lowercase(Locale.ROOT)
        return REMOTE_SCHEMES.any { low.startsWith(it) }
    }

    suspend fun importPlaylist(file: File): Result<PlaylistImportReport> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            if (file.length() > 4L * 1024L * 1024L) throw FileOperationException(FileOpError.FileTooLarge)
            val raw = file.readText(Charsets.UTF_8).removePrefix("\uFEFF")
            val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (lines.any { it.startsWith("#EXT-X-STREAM-INF") || it.startsWith("#EXT-X-TARGETDURATION") }) {
                return@runCatching PlaylistImportReport(emptyList(), 0, 0, isHlsManifest = true)
            }
            val baseDir = file.parentFile
            val accepted = mutableListOf<String>()
            var rejectedRemote = 0
            var missing = 0
            for (line in lines) {
                if (line.startsWith("#")) continue
                if (isRemoteUri(line)) {
                    rejectedRemote++
                    continue
                }
                val resolved = if (line.startsWith("/")) {
                    File(line)
                } else if (baseDir != null) {
                    File(baseDir, line)
                } else {
                    File(line)
                }
                val path = runCatching { resolved.canonicalPath }.getOrDefault(resolved.absolutePath)
                if (SafePathGuard.isRestrictedAndroidPath(path)) {
                    missing++
                    continue
                }
                if (resolved.exists() && resolved.isFile) {
                    if (path !in accepted) accepted.add(path)
                } else {
                    missing++
                }
            }
            PlaylistImportReport(accepted, rejectedRemote, missing)
        }
    }

    suspend fun exportPlaylist(playlist: LocalPlaylist, destFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val parent = destFile.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
            if (!parent.exists() && !parent.mkdirs()) throw FileOperationException(FileOpError.DirectoryNotAccessible)
            val sb = StringBuilder()
            sb.append("#EXTM3U\n")
            playlist.trackPaths.filterNot { isRemoteUri(it) }.forEach { path ->
                val f = File(path)
                val title = f.nameWithoutExtension
                sb.append("#EXTINF:-1,").append(title).append('\n')
                sb.append(path).append('\n')
            }
            val tmp = AtomicFileOps.tempFileFor(destFile)
            try {
                tmp.writeText(sb.toString(), Charsets.UTF_8)
                AtomicFileOps.replaceAtomically(tmp, destFile)
                destFile
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tmp)
                throw t
            }
        }
    }
}
