package com.example.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafePathGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class ResolvedExternalMeta(
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

/**
 * Safe bridge for incoming ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE URIs.
 * Never converts arbitrary content:// URIs into filesystem paths. Reads strictly via
 * ContentResolver streams with bounded size, sanitized display names, atomic staging,
 * and SafePathGuard checks.
 */
object ExternalUriResolver {

    private const val STAGING_DIR_NAME = "external_in"
    private const val BUFFER_SIZE = 16 * 1024
    private const val STAGE_RESERVE_BYTES = 128L * 1024L * 1024L
    private const val RECEIVE_RESERVE_BYTES = 64L * 1024L * 1024L
    const val MAX_TEXT_STAGE_BYTES = 2L * 1024L * 1024L // matches TextEditor in-RAM limit

    private fun computeStagingLimit(cacheDir: File): Long =
        AtomicFileOps.computeAdaptiveCopyLimit(cacheDir, STAGE_RESERVE_BYTES)
            .coerceAtMost(2L * 1024L * 1024L * 1024L) // keep app cache bounded to 2 GB max

    fun isSupportedScheme(uri: Uri?): Boolean {
        val scheme = uri?.scheme?.lowercase() ?: return false
        return scheme == "content" || scheme == "file"
    }

    fun queryMeta(context: Context, uri: Uri, hintMime: String?): ResolvedExternalMeta {
        val scheme = uri.scheme?.lowercase()
        var name: String? = null
        var size = -1L

        if (scheme == "content") {
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            name = cursor.getString(nameIdx)
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }
        } else if (scheme == "file") {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val f = File(path)
                name = f.name
                if (f.exists()) size = f.length()
            }
        }

        val resolvedMime = runCatching {
            val crType = if (scheme == "content") context.contentResolver.getType(uri) else null
            crType?.takeIf { it.isNotBlank() && it != "*/*" }
        }.getOrNull()
            ?: hintMime?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: name?.let { FileTypeClassifier.mimeTypeFor(it) }
            ?: "*/*"

        val sanitized = sanitizeDisplayName(name, resolvedMime)
        return ResolvedExternalMeta(
            displayName = sanitized,
            mimeType = resolvedMime,
            sizeBytes = size.coerceAtLeast(-1L)
        )
    }

    fun sanitizeDisplayName(raw: String?, mimeType: String): String {
        val base = raw
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace(Regex("[\\u0000-\\u001F/:*?\"<>|]"), "_")
            ?.trim()
            ?.trimEnd('.', ' ')
            .orEmpty()
        if (base.isNotEmpty() && base != "." && base != ".." && SafePathGuard.isValidEntryName(base)) {
            return base
        }
        val ext = when {
            mimeType == "application/zip" -> ".zip"
            mimeType == "application/java-archive" -> ".jar"
            mimeType == "application/pdf" -> ".pdf"
            mimeType.startsWith("image/") -> ".jpg"
            mimeType.startsWith("video/") -> ".mp4"
            mimeType.startsWith("audio/") -> ".mp3"
            mimeType.startsWith("text/") -> ".txt"
            else -> ".bin"
        }
        return "shared_${UUID.randomUUID().toString().take(8)}$ext"
    }

    /**
     * Stages a content:// or file:// URI into app-private cacheDir/external_in (not exposed
     * by FileProvider) for viewers that require random file access (ZIP, TextEditor).
     */
    suspend fun stageToPrivateCache(
        context: Context,
        uri: Uri,
        hintMime: String?,
        maxBytes: Long? = null
    ): Result<Pair<File, ResolvedExternalMeta>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isSupportedScheme(uri)) {
                throw FileOperationException(FileOpError.PermissionDenied)
            }
            val effectiveMaxBytes = maxBytes ?: computeStagingLimit(context.cacheDir)
            val meta = queryMeta(context, uri, hintMime)
            if (meta.sizeBytes > effectiveMaxBytes) {
                throw FileOperationException(FileOpError.FileTooLarge)
            }
            val stagingDir = File(context.cacheDir, STAGING_DIR_NAME)
            if (!stagingDir.exists() && !stagingDir.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            cleanOldStagedFiles(stagingDir, maxAgeMs = 24L * 3600L * 1000L)

            val uniqueName = "${UUID.randomUUID().toString().take(8)}_${meta.displayName}"
            val target = SafePathGuard.resolveSafeChild(stagingDir, uniqueName).getOrThrow()
            val temp = AtomicFileOps.tempFileFor(target)
            ActiveFileTracker.withActive(target) {
                try {
                    copyUriToFile(context, uri, temp, effectiveMaxBytes, stagingDir, STAGE_RESERVE_BYTES) {
                        coroutineContext.ensureActive()
                    }
                    AtomicFileOps.replaceAtomically(temp, target)
                    target to meta
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(temp)
                    AtomicFileOps.deleteQuietly(target)
                    throw t
                }
            }
        }
    }

    /**
     * Receives incoming ACTION_SEND / ACTION_SEND_MULTIPLE URIs into Downloads/TodFiles/Received
     * using atomic writes, conflict-safe sibling names, and size/path validation.
     */
    suspend fun receiveSharedUris(
        context: Context,
        uris: List<Uri>,
        hintMime: String?
    ): Pair<Int, FileOpError?> = withContext(Dispatchers.IO) {
        val destDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "TodFiles/Received"
        )
        if (!destDir.exists() && !destDir.mkdirs()) {
            return@withContext 0 to FileOpError.DirectoryNotAccessible
        }
        var saved = 0
        var firstError: FileOpError? = null
        for (uri in uris) {
            coroutineContext.ensureActive()
            runCatching {
                if (!isSupportedScheme(uri)) throw FileOperationException(FileOpError.PermissionDenied)
                val meta = queryMeta(context, uri, hintMime)
                val intended = SafePathGuard.resolveSafeChild(destDir, meta.displayName).getOrThrow()
                val target = FileConflictResolver.uniqueSibling(intended)
                val maxAdaptive = AtomicFileOps.computeAdaptiveCopyLimit(destDir, RECEIVE_RESERVE_BYTES)
                if (meta.sizeBytes > 0L) {
                    AtomicFileOps.checkFreeSpace(destDir, meta.sizeBytes, RECEIVE_RESERVE_BYTES)
                }
                val temp = AtomicFileOps.tempFileFor(target, uniqueNonce = true)
                ActiveFileTracker.withActive(target) {
                    try {
                        copyUriToFile(context, uri, temp, maxAdaptive, destDir, RECEIVE_RESERVE_BYTES) {
                            coroutineContext.ensureActive()
                        }
                        AtomicFileOps.replaceAtomically(temp, target)
                        saved++
                    } catch (t: Throwable) {
                        AtomicFileOps.deleteQuietly(temp)
                        throw t
                    }
                }
            }.onFailure { err ->
                if (firstError == null) firstError = FileOpErrorMapper.toError(err)
            }
        }
        saved to firstError
    }

    private fun copyUriToFile(
        context: Context,
        uri: Uri,
        dest: File,
        maxBytes: Long,
        spaceDir: File,
        reserveBytes: Long,
        checkActive: () -> Unit
    ) {
        val inputStream = when (uri.scheme?.lowercase()) {
            "content" -> context.contentResolver.openInputStream(uri)
            "file" -> {
                val path = uri.path ?: throw FileOperationException(FileOpError.NotFound)
                if (SafePathGuard.isRestrictedAndroidPath(path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                val f = File(path)
                if (!f.exists() || !f.isFile) throw FileOperationException(FileOpError.NotFound)
                FileInputStream(f)
            }
            else -> null
        } ?: throw FileOperationException(FileOpError.NotFound)

        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        var lastSpaceCheck = 0L
        BufferedInputStream(inputStream, BUFFER_SIZE).use { input ->
            BufferedOutputStream(FileOutputStream(dest), BUFFER_SIZE).use { output ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    checkActive()
                    if (maxBytes - total < read) {
                        throw FileOperationException(FileOpError.InsufficientSpace)
                    }
                    total += read
                    if (total - lastSpaceCheck >= 8L * 1024L * 1024L) {
                        lastSpaceCheck = total
                        AtomicFileOps.checkFreeSpace(spaceDir, 4L * 1024L * 1024L, reserveBytes / 2L)
                    }
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        }
    }

    fun cleanOldStagedFiles(dir: File? = null, maxAgeMs: Long = 0L) {
        val target = dir ?: return
        if (!target.exists() || !target.isDirectory) return
        val now = System.currentTimeMillis()
        target.listFiles().orEmpty().forEach { f ->
            if (ActiveFileTracker.isActive(f)) return@forEach
            if (maxAgeMs <= 0L || now - f.lastModified() >= maxAgeMs) {
                AtomicFileOps.deleteQuietly(f)
            }
        }
    }

    fun clearStagedCache(context: Context) {
        cleanOldStagedFiles(File(context.cacheDir, STAGING_DIR_NAME), maxAgeMs = 0L)
    }
}
