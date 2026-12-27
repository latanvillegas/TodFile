package com.example.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.ImageFormatSniffer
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

data class UriCapabilities(
    val canRead: Boolean,
    val canWrite: Boolean,
    val isSeekable: Boolean,
    val canDelete: Boolean,
    val canRename: Boolean,
    val displayName: String?,
    val sizeBytes: Long,
    val isProviderAvailable: Boolean,
    val isRestricted: Boolean = false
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

    /**
     * Queries effective capabilities of a content:// or file:// URI (read/write/seekable/delete/
     * rename/provider availability) without assuming physical paths or bypassing Android restrictions.
     */
    fun queryCapabilities(context: Context, uri: Uri): UriCapabilities {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file") {
            val path = uri.path ?: return UriCapabilities(
                canRead = false, canWrite = false, isSeekable = false,
                canDelete = false, canRename = false, displayName = null,
                sizeBytes = -1L, isProviderAvailable = false
            )
            val restricted = SafePathGuard.isRestrictedAndroidPath(path)
            if (restricted) {
                return UriCapabilities(
                    canRead = false, canWrite = false, isSeekable = false,
                    canDelete = false, canRename = false, displayName = File(path).name,
                    sizeBytes = -1L, isProviderAvailable = true, isRestricted = true
                )
            }
            val file = File(path)
            val exists = runCatching { file.exists() }.getOrDefault(false)
            val canRead = exists && runCatching { file.canRead() }.getOrDefault(false)
            val canWrite = exists && runCatching { file.canWrite() }.getOrDefault(false)
            val parentWritable = file.parentFile?.let { runCatching { it.canWrite() }.getOrDefault(false) } ?: false
            return UriCapabilities(
                canRead = canRead,
                canWrite = canWrite,
                isSeekable = canRead && file.isFile,
                canDelete = exists && parentWritable,
                canRename = exists && parentWritable,
                displayName = file.name.ifBlank { null },
                sizeBytes = if (exists && file.isFile) file.length() else -1L,
                isProviderAvailable = exists,
                isRestricted = false
            )
        }
        if (scheme != "content") {
            return UriCapabilities(
                canRead = false, canWrite = false, isSeekable = false,
                canDelete = false, canRename = false, displayName = null,
                sizeBytes = -1L, isProviderAvailable = false
            )
        }

        val authority = uri.authority
        val providerAvailable = if (authority.isNullOrBlank()) {
            false
        } else {
            runCatching {
                context.packageManager.resolveContentProvider(authority, 0) != null
            }.getOrDefault(false)
        }
        if (!providerAvailable) {
            return UriCapabilities(
                canRead = false, canWrite = false, isSeekable = false,
                canDelete = false, canRename = false, displayName = null,
                sizeBytes = -1L, isProviderAvailable = false
            )
        }

        var name: String? = null
        var size = -1L
        var docFlags = 0
        var hasDocFlags = false
        val isDocument = runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)
        val projection = if (isDocument) {
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_FLAGS)
        } else {
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        }
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    if (isDocument) {
                        val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                        if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) {
                            docFlags = cursor.getInt(flagsIdx)
                            hasDocFlags = true
                        }
                    }
                }
            }
        }

        var canRead = false
        var isSeekable = false
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                canRead = true
                if (pfd.statSize >= 0L) {
                    isSeekable = true
                    if (size < 0L) size = pfd.statSize
                }
            }
        }.onFailure {
            canRead = runCatching {
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }.getOrDefault(false)
        }

        val canWrite = if (hasDocFlags) {
            (docFlags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
        } else {
            runCatching {
                context.contentResolver.openFileDescriptor(uri, "wa")?.use { true } ?: false
            }.getOrDefault(false)
        }
        val canDelete = hasDocFlags && (docFlags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
        val canRename = hasDocFlags && (docFlags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0

        return UriCapabilities(
            canRead = canRead,
            canWrite = canWrite,
            isSeekable = isSeekable,
            canDelete = canDelete,
            canRename = canRename,
            displayName = name,
            sizeBytes = size.coerceAtLeast(-1L),
            isProviderAvailable = true,
            isRestricted = false
        )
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

        val rawCrType = runCatching {
            if (scheme == "content") context.contentResolver.getType(uri) else null
        }.getOrNull()
        val candidateMime = ImageFormatSniffer.normalizeImageMime(rawCrType)
            ?.takeIf { it != "*/*" && it != "application/octet-stream" }
            ?: ImageFormatSniffer.normalizeImageMime(hintMime)
                ?.takeIf { it != "*/*" && it != "application/octet-stream" }

        val sniffedFormat = if (candidateMime == null || candidateMime.startsWith("image/") || candidateMime == "*/*") {
            sniffHeaderFormat(context, uri, scheme)
        } else {
            com.example.core.fs.ImageFormat.UNKNOWN
        }

        val resolvedMime = ImageFormatSniffer.resolveEffectiveMime(
            reportedMime = candidateMime ?: rawCrType ?: hintMime,
            fileName = name,
            sniffedFormat = sniffedFormat
        )

        val sanitized = sanitizeDisplayName(name, resolvedMime)
        return ResolvedExternalMeta(
            displayName = sanitized,
            mimeType = resolvedMime,
            sizeBytes = size.coerceAtLeast(-1L)
        )
    }

    private fun sniffHeaderFormat(
        context: Context,
        uri: Uri,
        scheme: String?
    ): com.example.core.fs.ImageFormat = runCatching {
        val buffer = ByteArray(ImageFormatSniffer.HEADER_SNIFF_BYTES)
        val stream = when (scheme) {
            "content" -> context.contentResolver.openInputStream(uri)
            "file" -> uri.path?.takeIf { !SafePathGuard.isRestrictedAndroidPath(it) }?.let { path ->
                File(path).takeIf { it.exists() && it.isFile }?.let { FileInputStream(it) }
            }
            else -> null
        } ?: return@runCatching com.example.core.fs.ImageFormat.UNKNOWN
        val read = stream.use { it.read(buffer) }
        if (read <= 0) com.example.core.fs.ImageFormat.UNKNOWN
        else ImageFormatSniffer.sniffFormat(buffer, read)
    }.getOrDefault(com.example.core.fs.ImageFormat.UNKNOWN)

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
        val normMime = ImageFormatSniffer.normalizeImageMime(mimeType) ?: mimeType
        val ext = when {
            normMime == "application/vnd.android.package-archive" -> ".apk"
            normMime == "application/zip" -> ".zip"
            normMime == "application/java-archive" -> ".jar"
            normMime == "application/pdf" -> ".pdf"
            normMime == "application/epub+zip" -> ".epub"
            normMime.startsWith("image/") -> ImageFormatSniffer.extensionForMime(normMime)
            normMime.startsWith("video/") -> ".mp4"
            normMime.startsWith("audio/") -> ".mp3"
            normMime.startsWith("text/") -> ".txt"
            else -> ".bin"
        }
        return "shared_${UUID.randomUUID().toString().take(8)}$ext"
    }

    fun isDirectoryMime(mime: String?): Boolean {
        val lower = mime?.trim()?.lowercase() ?: return false
        return lower == DocumentsContract.Document.MIME_TYPE_DIR ||
            lower == "resource/folder" ||
            lower == "inode/directory" ||
            lower == "x-directory/normal" ||
            lower == "vnd.android.cursor.dir/file"
    }

    /**
     * Safely resolves known local directory URIs (`file://`, ExternalStorageProvider, DownloadsProvider,
     * and TodFilesDocumentsProvider) to an existing non-restricted [File] directory.
     */
    fun resolveLocalDirectoryIfSafe(context: Context, uri: Uri): File? = runCatching {
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme == "file") {
            val p = uri.path ?: return null
            if (SafePathGuard.isRestrictedAndroidPath(p)) return null
            val f = File(p)
            return if (f.exists() && f.isDirectory && !SafePathGuard.isSymlink(f)) f else null
        }
        if (scheme != "content") return null

        val authority = uri.authority.orEmpty()
        if (authority == "${context.packageName}.documents") {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                ?: runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            val dir = com.example.service.TodFilesDocumentsProviderHelper.resolveDocIdToLocalFileOrNull(context, docId)
            return if (dir != null && dir.exists() && dir.isDirectory) dir else null
        }

        if (authority == "com.android.externalstorage.documents") {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                ?: runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
                ?: return null
            val colon = docId.indexOf(':')
            val volId = if (colon >= 0) docId.substring(0, colon) else docId
            val rel = if (colon >= 0) docId.substring(colon + 1).trim('/') else ""
            if (rel.split('/').any { it == ".." }) return null

            val baseDir: File? = if (volId.equals("primary", ignoreCase = true)) {
                Environment.getExternalStorageDirectory()
            } else {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? android.os.storage.StorageManager
                sm?.storageVolumes?.firstOrNull { it.uuid.equals(volId, ignoreCase = true) }?.let { vol ->
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) vol.directory else null
                }
            }
            if (baseDir == null || !baseDir.isDirectory) return null
            val target = if (rel.isEmpty()) baseDir else File(baseDir, rel)
            if (!SafePathGuard.isWithinBase(baseDir, target) || SafePathGuard.isRestrictedAndroidPath(target.path)) {
                return null
            }
            return if (target.exists() && target.isDirectory && !SafePathGuard.isSymlink(target)) target else null
        }

        if (authority == "com.android.providers.downloads.documents" || authority == "downloads") {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                ?: runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            if (docId != null && docId.startsWith("raw:")) {
                val rawPath = docId.removePrefix("raw:")
                if (!SafePathGuard.isRestrictedAndroidPath(rawPath)) {
                    val f = File(rawPath)
                    if (f.exists() && f.isDirectory && !SafePathGuard.isSymlink(f)) return f
                    if (f.exists() && f.isFile) return f.parentFile?.takeIf { it.isDirectory }
                }
            }
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return if (dl.exists() && dl.isDirectory) dl else null
        }

        null
    }.getOrNull()

    /**
     * Stages a content:// or file:// URI into app-private cacheDir/external_in (not exposed
     * by FileProvider) for viewers that require random file access (ZIP, TextEditor, PackageInspector).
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
     * or a user-chosen destination directory using atomic writes, conflict-safe sibling names,
     * and size/path validation.
     */
    suspend fun receiveSharedUris(
        context: Context,
        uris: List<Uri>,
        hintMime: String?
    ): Pair<Int, FileOpError?> {
        val defaultDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "TodFiles/Received"
        )
        return receiveSharedUrisToDirectory(context, uris, hintMime, defaultDir, null)
    }

    suspend fun receiveSharedUrisToDirectory(
        context: Context,
        uris: List<Uri>,
        hintMime: String?,
        destDir: File,
        singleCustomName: String? = null
    ): Pair<Int, FileOpError?> = withContext(Dispatchers.IO) {
        if (SafePathGuard.isRestrictedAndroidPath(destDir.path) || SafePathGuard.isSymlink(destDir)) {
            return@withContext 0 to FileOpError.RestrictedPath
        }
        if (!destDir.exists() && !destDir.mkdirs()) {
            return@withContext 0 to FileOpError.DirectoryNotAccessible
        }
        var saved = 0
        var firstError: FileOpError? = null
        for ((index, uri) in uris.withIndex()) {
            coroutineContext.ensureActive()
            runCatching {
                if (!isSupportedScheme(uri)) throw FileOperationException(FileOpError.PermissionDenied)
                val meta = queryMeta(context, uri, hintMime)
                val effectiveName = if (uris.size == 1 && index == 0 && !singleCustomName.isNullOrBlank()) {
                    sanitizeDisplayName(singleCustomName, meta.mimeType)
                } else {
                    meta.displayName
                }
                val intended = SafePathGuard.resolveSafeChild(destDir, effectiveName).getOrThrow()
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
        TempFileManager.clearAllManagedTemp(context)
    }
}
