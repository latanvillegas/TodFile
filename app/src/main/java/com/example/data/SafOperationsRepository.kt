package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.SafePathGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

data class SafDocumentEntry(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canDelete: Boolean,
    val canRename: Boolean
)

data class SafGrantResult(
    val granted: Boolean,
    val canRead: Boolean,
    val canWrite: Boolean,
    val displayName: String,
    val error: FileOpError? = null
)

data class SafTreeStatus(
    val uriString: String,
    val displayName: String,
    val isPersisted: Boolean,
    val canRead: Boolean,
    val canWrite: Boolean,
    val isProviderAvailable: Boolean
)

/**
 * Storage Access Framework (SAF) operations repository for SD cards, USB drives,
 * and external document providers.
 *
 * Security & durability invariants:
 * - Never fabricates physical filesystem paths for content:// URIs.
 * - Takes persistable URI permissions only when explicitly authorized by the user and supported.
 * - Validates scheme == content and DocumentsContract.isTreeUri before persisting.
 * - Checks real provider capabilities via ExternalUriResolver.queryCapabilities / DocumentFile.
 * - Uses incremental streaming for FS<->SAF and SAF<->SAF copies.
 * - Verifies destination existence and expected size before deleting source on cross-provider moves;
 *   never deletes the source on any copy, verification, or write failure.
 */
class SafOperationsRepository(private val context: Context) {

    private val resolver get() = context.contentResolver

    fun takePersistablePermission(treeUri: Uri, write: Boolean = true): Boolean =
        takePersistablePermissionDetailed(
            treeUri = treeUri,
            grantedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        ).granted

    /**
     * Takes only the persistable permission flags actually returned by the system document picker
     * Intent, validates that [treeUri] is a content:// tree URI, and verifies the resulting entry
     * in [ContentResolver.getPersistedUriPermissions]. Never throws on provider restrictions.
     */
    fun takePersistablePermissionDetailed(treeUri: Uri, grantedFlags: Int): SafGrantResult {
        if (!treeUri.scheme.equals("content", ignoreCase = true)) {
            return SafGrantResult(
                granted = false, canRead = false, canWrite = false,
                displayName = treeUri.toString(), error = FileOpError.InvalidName
            )
        }
        val isTree = runCatching { DocumentsContract.isTreeUri(treeUri) }.getOrDefault(false)
        if (!isTree) {
            return SafGrantResult(
                granted = false, canRead = false, canWrite = false,
                displayName = treeUri.lastPathSegment ?: treeUri.toString(),
                error = FileOpError.InvalidName
            )
        }
        val rwMask = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val effectiveFlags = (grantedFlags and rwMask).let { masked ->
            if (masked == 0) rwMask else masked
        }
        val wantWrite = (effectiveFlags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0

        val tookRw = runCatching {
            resolver.takePersistableUriPermission(treeUri, effectiveFlags)
            true
        }.getOrDefault(false)

        val tookAny = if (tookRw) {
            true
        } else if (wantWrite) {
            // Fallback gracefully to read-only if the provider refuses persistable write
            runCatching {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        val target = treeUri.toString()
        val persisted = runCatching {
            resolver.persistedUriPermissions.firstOrNull { it.uri.toString() == target }
        }.getOrNull()

        val hasRead = persisted?.isReadPermission == true
        val hasWrite = persisted?.isWritePermission == true
        val displayName = resolveTreeDisplayName(treeUri)

        return if (tookAny && hasRead) {
            SafGrantResult(
                granted = true,
                canRead = true,
                canWrite = hasWrite,
                displayName = displayName
            )
        } else {
            SafGrantResult(
                granted = false,
                canRead = hasRead,
                canWrite = hasWrite,
                displayName = displayName,
                error = FileOpError.PermissionDenied
            )
        }
    }

    fun releasePersistablePermission(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { resolver.releasePersistableUriPermission(treeUri, flags) }
    }

    fun isPersistedPermissionActive(uri: Uri): Boolean = runCatching {
        val target = uri.toString()
        resolver.persistedUriPermissions.any { it.uri.toString() == target && it.isReadPermission }
    }.getOrDefault(false)

    fun inspectTreeStatus(uriString: String): SafTreeStatus {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
        if (uri == null || !uri.scheme.equals("content", ignoreCase = true)) {
            return SafTreeStatus(
                uriString = uriString,
                displayName = uriString,
                isPersisted = false,
                canRead = false,
                canWrite = false,
                isProviderAvailable = false
            )
        }
        val persisted = runCatching {
            resolver.persistedUriPermissions.firstOrNull { it.uri.toString() == uriString }
        }.getOrNull()
        val authority = uri.authority
        val providerAvailable = !authority.isNullOrBlank() && runCatching {
            context.packageManager.resolveContentProvider(authority, 0) != null
        }.getOrDefault(false)
        val hasRead = persisted?.isReadPermission == true
        val hasWrite = persisted?.isWritePermission == true
        val canReadNow = if (providerAvailable && hasRead) {
            runCatching { DocumentFile.fromTreeUri(context, uri)?.canRead() == true }.getOrDefault(false)
        } else false
        val canWriteNow = if (providerAvailable && hasWrite) {
            runCatching { DocumentFile.fromTreeUri(context, uri)?.canWrite() == true }.getOrDefault(false)
        } else false
        return SafTreeStatus(
            uriString = uriString,
            displayName = if (providerAvailable && hasRead) resolveTreeDisplayName(uri)
            else uri.lastPathSegment?.substringAfterLast(':') ?: uriString,
            isPersisted = hasRead,
            canRead = canReadNow,
            canWrite = canWriteNow,
            isProviderAvailable = providerAvailable
        )
    }

    fun resolveTreeDisplayName(treeUri: Uri): String = runCatching {
        DocumentFile.fromTreeUri(context, treeUri)?.name?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast(':')
            ?: treeUri.toString()
    }.getOrDefault(treeUri.lastPathSegment ?: treeUri.toString())

    suspend fun listTreeChildren(treeUri: Uri): Result<List<SafDocumentEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val caps = ExternalUriResolver.queryCapabilities(context, treeUri)
            if (!caps.isProviderAvailable) throw FileOperationException(FileOpError.NotFound)
            val root = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw FileOperationException(FileOpError.PermissionDenied)
            if (!root.canRead()) throw FileOperationException(FileOpError.PermissionDenied)

            root.listFiles().mapNotNull { doc ->
                coroutineContext.ensureActive()
                val name = doc.name ?: return@mapNotNull null
                val childCaps = ExternalUriResolver.queryCapabilities(context, doc.uri)
                SafDocumentEntry(
                    uri = doc.uri,
                    name = name,
                    isDirectory = doc.isDirectory,
                    sizeBytes = doc.length().coerceAtLeast(0L),
                    lastModified = doc.lastModified().coerceAtLeast(0L),
                    mimeType = doc.type ?: if (doc.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "*/*",
                    canRead = childCaps.canRead || doc.canRead(),
                    canWrite = childCaps.canWrite || doc.canWrite(),
                    canDelete = childCaps.canDelete,
                    canRename = childCaps.canRename
                )
            }
        }
    }

    suspend fun createFolder(parentTreeUri: Uri, folderName: String): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = folderName.trim()
            if (!SafePathGuard.isValidEntryName(clean)) throw FileOperationException(FileOpError.InvalidName)
            val parent = DocumentFile.fromTreeUri(context, parentTreeUri)
                ?: throw FileOperationException(FileOpError.PermissionDenied)
            if (!parent.canWrite()) throw FileOperationException(FileOpError.PermissionDenied)
            val created = parent.createDirectory(clean)
                ?: throw FileOperationException(FileOpError.IoFailure)
            created.uri
        }
    }

    suspend fun renameDocument(docUri: Uri, newName: String): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = newName.trim()
            if (!SafePathGuard.isValidEntryName(clean)) throw FileOperationException(FileOpError.InvalidName)
            val caps = ExternalUriResolver.queryCapabilities(context, docUri)
            if (!caps.isProviderAvailable) throw FileOperationException(FileOpError.NotFound)
            if (!caps.canRename) throw FileOperationException(FileOpError.PermissionDenied)
            DocumentsContract.renameDocument(resolver, docUri, clean)
                ?: throw FileOperationException(FileOpError.IoFailure)
        }
    }

    suspend fun deleteDocument(docUri: Uri): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val caps = ExternalUriResolver.queryCapabilities(context, docUri)
            if (!caps.isProviderAvailable) throw FileOperationException(FileOpError.NotFound)
            if (!caps.canDelete) throw FileOperationException(FileOpError.PermissionDenied)
            if (!DocumentsContract.deleteDocument(resolver, docUri)) {
                throw FileOperationException(FileOpError.DeleteFailed)
            }
            true
        }
    }

    suspend fun copyFsToSaf(
        sourceFile: File,
        destTreeUri: Uri,
        mimeType: String = "application/octet-stream",
        displayName: String = sourceFile.name
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceFile.exists() || !sourceFile.isFile) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(sourceFile.absolutePath)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            val cleanName = displayName.trim()
            if (!SafePathGuard.isValidEntryName(cleanName)) throw FileOperationException(FileOpError.InvalidName)
            val parent = DocumentFile.fromTreeUri(context, destTreeUri)
                ?: throw FileOperationException(FileOpError.PermissionDenied)
            if (!parent.canWrite()) throw FileOperationException(FileOpError.PermissionDenied)

            val created = parent.createFile(mimeType, cleanName)
                ?: throw FileOperationException(FileOpError.IoFailure)
            try {
                val expectedBytes = sourceFile.length()
                val written = streamCopy(
                    openIn = { FileInputStream(sourceFile) },
                    openOut = { resolver.openOutputStream(created.uri, "wt") }
                )
                if (expectedBytes >= 0L && written != expectedBytes) {
                    throw FileOperationException(FileOpError.IoFailure)
                }
                created.uri
            } catch (t: Throwable) {
                runCatching { created.delete() }
                throw t
            }
        }
    }

    suspend fun copySafToFs(
        sourceUri: Uri,
        destDir: File,
        preferredName: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val caps = ExternalUriResolver.queryCapabilities(context, sourceUri)
            if (!caps.isProviderAvailable) throw FileOperationException(FileOpError.NotFound)
            if (!caps.canRead) throw FileOperationException(FileOpError.PermissionDenied)
            if (!destDir.exists() && !destDir.mkdirs()) throw FileOperationException(FileOpError.DirectoryNotAccessible)
            val rawName = preferredName ?: caps.displayName ?: "imported.bin"
            val safeName = ExternalUriResolver.sanitizeDisplayName(rawName, "application/octet-stream")
            val target = SafePathGuard.resolveSafeChild(destDir, safeName).getOrThrow()
            val temp = AtomicFileOps.tempFileFor(target, uniqueNonce = true)
            if (caps.sizeBytes > 0L) {
                AtomicFileOps.checkFreeSpace(destDir, caps.sizeBytes, 32L * 1024L * 1024L)
            }
            try {
                val written = streamCopy(
                    openIn = { resolver.openInputStream(sourceUri) },
                    openOut = { FileOutputStream(temp) }
                )
                if (caps.sizeBytes >= 0L && written != caps.sizeBytes) {
                    throw FileOperationException(FileOpError.IoFailure)
                }
                AtomicFileOps.replaceAtomically(temp, target)
                target
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(temp)
                throw t
            }
        }
    }

    suspend fun copySafToSaf(
        sourceUri: Uri,
        destTreeUri: Uri,
        mimeType: String = "application/octet-stream",
        preferredName: String? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val srcCaps = ExternalUriResolver.queryCapabilities(context, sourceUri)
            if (!srcCaps.isProviderAvailable) throw FileOperationException(FileOpError.NotFound)
            if (!srcCaps.canRead) throw FileOperationException(FileOpError.PermissionDenied)
            val destParent = DocumentFile.fromTreeUri(context, destTreeUri)
                ?: throw FileOperationException(FileOpError.PermissionDenied)
            if (!destParent.canWrite()) throw FileOperationException(FileOpError.PermissionDenied)

            val rawName = preferredName ?: srcCaps.displayName ?: "document.bin"
            val safeName = ExternalUriResolver.sanitizeDisplayName(rawName, mimeType)
            val created = destParent.createFile(mimeType, safeName)
                ?: throw FileOperationException(FileOpError.IoFailure)
            try {
                val written = streamCopy(
                    openIn = { resolver.openInputStream(sourceUri) },
                    openOut = { resolver.openOutputStream(created.uri, "wt") }
                )
                if (srcCaps.sizeBytes >= 0L && written != srcCaps.sizeBytes) {
                    throw FileOperationException(FileOpError.IoFailure)
                }
                created.uri
            } catch (t: Throwable) {
                runCatching { created.delete() }
                throw t
            }
        }
    }

    /**
     * Cross-provider move with strict verification before deleting the source:
     * source is removed only after destination exists and matches expected byte length.
     */
    suspend fun moveFsToSafVerified(
        sourceFile: File,
        destTreeUri: Uri,
        mimeType: String = "application/octet-stream"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val expectedSize = sourceFile.length()
        val copied = copyFsToSaf(sourceFile, destTreeUri, mimeType, sourceFile.name)
            .getOrElse { return@withContext Result.failure(it) }
        val destCaps = ExternalUriResolver.queryCapabilities(context, copied)
        if (!destCaps.isProviderAvailable || (expectedSize >= 0L && destCaps.sizeBytes >= 0L && destCaps.sizeBytes != expectedSize)) {
            return@withContext Result.failure(FileOperationException(FileOpError.IoFailure))
        }
        val deleted = runCatching { sourceFile.delete() }.getOrDefault(false)
        if (!deleted && sourceFile.exists()) {
            return@withContext Result.failure(FileOperationException(FileOpError.PermissionDenied))
        }
        Result.success(copied)
    }

    suspend fun moveSafToFsVerified(
        sourceUri: Uri,
        destDir: File,
        preferredName: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val srcCaps = ExternalUriResolver.queryCapabilities(context, sourceUri)
        if (!srcCaps.canDelete) return@withContext Result.failure(FileOperationException(FileOpError.PermissionDenied))
        val destFile = copySafToFs(sourceUri, destDir, preferredName)
            .getOrElse { return@withContext Result.failure(it) }
        if (!destFile.exists() || (srcCaps.sizeBytes >= 0L && destFile.length() != srcCaps.sizeBytes)) {
            return@withContext Result.failure(FileOperationException(FileOpError.IoFailure))
        }
        // Keep the verified destination even if the provider refuses source deletion.
        coroutineContext.ensureActive()
        deleteDocument(sourceUri).getOrElse { return@withContext Result.failure(it) }
        Result.success(destFile)
    }

    private suspend fun streamCopy(
        openIn: () -> java.io.InputStream?,
        openOut: () -> java.io.OutputStream?
    ): Long {
        val inputRaw = openIn() ?: throw FileOperationException(FileOpError.NotFound)
        val outputRaw = openOut() ?: run {
            runCatching { inputRaw.close() }
            throw FileOperationException(FileOpError.PermissionDenied)
        }
        val buffer = ByteArray(IO_BUFFER_SIZE)
        var total = 0L
        BufferedInputStream(inputRaw, IO_BUFFER_SIZE).use { input ->
            BufferedOutputStream(outputRaw, IO_BUFFER_SIZE).use { output ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    coroutineContext.ensureActive()
                    output.write(buffer, 0, read)
                    total += read
                }
                output.flush()
            }
        }
        return total
    }

    companion object {
        private const val IO_BUFFER_SIZE = 32 * 1024
    }
}
