package com.example.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.DocumentCoverExtractor
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafeMoveEngine
import com.example.core.fs.SafePathGuard
import com.example.data.MediaThumbnailLoader
import com.example.data.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

/**
 * Safe, 100% offline SAF implementation backing [TodFilesDocumentsProvider].
 *
 * Security invariants:
 * - Strictly bounded to mounted shared storage roots (primary storage, Downloads, removable SD/USB).
 * - Never exposes `filesDir`, `cacheDir`, `dataDir`, `todfiles_trash`, symlinks, or
 *   `Android/data` & `Android/obb`.
 * - Routes destructive moves through [SafeMoveEngine.moveWithFullVerification] and copies through
 *   [SafeMoveEngine.copyTreeWithVerification] with full SHA-256 verification.
 */
object TodFilesDocumentsProviderHelper {

    private val DEFAULT_ROOT_PROJECTION = arrayOf(
        Root.COLUMN_ROOT_ID,
        Root.COLUMN_MIME_TYPES,
        Root.COLUMN_FLAGS,
        Root.COLUMN_ICON,
        Root.COLUMN_TITLE,
        Root.COLUMN_SUMMARY,
        Root.COLUMN_DOCUMENT_ID,
        Root.COLUMN_AVAILABLE_BYTES,
        Root.COLUMN_CAPACITY_BYTES
    )

    private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_LAST_MODIFIED,
        Document.COLUMN_FLAGS,
        Document.COLUMN_SIZE
    )

    private data class MountedSafRoot(
        val rootId: String,
        val title: String,
        val summary: String,
        val dir: File
    )

    fun authorityFor(context: Context): String = "${context.packageName}.documents"

    private fun hasStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun isPrivateAppPath(context: Context, candidate: File): Boolean {
        val privateBases = buildList {
            add(context.filesDir)
            add(context.cacheDir)
            context.dataDir?.let { add(it) }
            context.externalCacheDir?.let { add(it) }
            context.getExternalFilesDir(null)?.let { add(it) }
        }
        return privateBases.any { base -> SafePathGuard.isWithinBase(base, candidate) }
    }

    private fun resolveActiveRoots(context: Context): List<MountedSafRoot> {
        if (!AppPreferences.readExternalAccessMode(context).allowsPicker) return emptyList()
        val appName = context.getString(R.string.app_name)
        val roots = ArrayList<MountedSafRoot>(4)
        val seenCanonical = HashSet<String>()

        val primary = Environment.getExternalStorageDirectory()
        if (primary.exists() && primary.isDirectory) {
            val canon = runCatching { primary.canonicalFile }.getOrDefault(primary)
            seenCanonical.add(canon.path)
            roots.add(
                MountedSafRoot(
                    rootId = "primary",
                    title = appName,
                    summary = context.getString(R.string.main_storage),
                    dir = canon
                )
            )
        }

        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (downloads.exists() && downloads.isDirectory && !SafePathGuard.isSymlink(downloads)) {
            val canonDl = runCatching { downloads.canonicalFile }.getOrDefault(downloads)
            roots.add(
                MountedSafRoot(
                    rootId = "downloads",
                    title = "$appName · ${context.getString(R.string.cat_downloads)}",
                    summary = canonDl.name,
                    dir = canonDl
                )
            )
        }

        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        for (vol in sm?.storageVolumes.orEmpty()) {
            if (vol.isPrimary) continue
            val state = vol.state
            if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
            val volDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) vol.directory else null
            if (volDir == null || !volDir.exists() || !volDir.isDirectory) continue
            val canon = runCatching { volDir.canonicalFile }.getOrDefault(volDir)
            if (!seenCanonical.add(canon.path)) continue
            val uuidToken = (vol.uuid ?: canon.name).replace(Regex("[^A-Za-z0-9_-]"), "_")
            val desc = vol.getDescription(context).ifBlank { context.getString(R.string.sd_card) }
            roots.add(
                MountedSafRoot(
                    rootId = "vol_$uuidToken",
                    title = appName,
                    summary = desc,
                    dir = canon
                )
            )
        }

        return roots
    }

    fun buildDocumentIdForLocalFile(context: Context, target: File): String? {
        if (SafePathGuard.isRestrictedAndroidPath(target.path) || isPrivateAppPath(context, target) ||
            SafePathGuard.isSymlink(target)) {
            return null
        }
        val canonTarget = runCatching { target.canonicalFile }.getOrNull() ?: return null
        if (SafePathGuard.isRestrictedAndroidPath(canonTarget.path) || isPrivateAppPath(context, canonTarget)) {
            return null
        }
        val allRoots = resolveActiveRoots(context)
        val orderedRoots = allRoots.filter { it.rootId != "downloads" } + allRoots.filter { it.rootId == "downloads" }
        for (root in orderedRoots) {
            if (SafePathGuard.isWithinBase(root.dir, canonTarget)) {
                val basePath = root.dir.path.trimEnd(File.separatorChar)
                val rel = if (canonTarget.path == basePath) {
                    ""
                } else {
                    canonTarget.path.removePrefix("$basePath/").replace(File.separatorChar, '/')
                }
                val documentId = "${root.rootId}:$rel"
                // Do not grant a URI if its decoded path would resolve to another file.
                // In particular, the provider normalizes backslashes in document IDs.
                return documentId.takeIf {
                    runCatching { resolveDocFile(context, it).second.canonicalFile == canonTarget }
                        .getOrDefault(false)
                }
            }
        }
        return null
    }

    fun resolveDocIdToLocalFileOrNull(context: Context, documentId: String?): File? {
        return runCatching { resolveDocFile(context, documentId).second }.getOrNull()
    }

    @Throws(FileNotFoundException::class)
    private fun resolveDocFile(context: Context, documentId: String?): Pair<MountedSafRoot, File> {
        if (!AppPreferences.readExternalAccessMode(context).allowsPicker) {
            throw FileNotFoundException("External document access disabled")
        }
        if (documentId.isNullOrBlank() || documentId.indexOf('\u0000') >= 0) {
            throw FileNotFoundException("Invalid documentId")
        }
        val colon = documentId.indexOf(':')
        val rootId = if (colon >= 0) documentId.substring(0, colon) else documentId
        val rawRel = if (colon >= 0) documentId.substring(colon + 1) else ""

        val root = resolveActiveRoots(context).firstOrNull { it.rootId == rootId }
            ?: throw FileNotFoundException("Unknown storage root: $rootId")

        val cleanedRel = rawRel.replace('\\', '/').trim('/')
        if (cleanedRel.isEmpty()) {
            return root to root.dir
        }
        val segments = cleanedRel.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            throw FileNotFoundException("Rejected relative path")
        }

        val candidate = File(root.dir, cleanedRel)
        if (!SafePathGuard.isWithinBase(root.dir, candidate)) {
            throw FileNotFoundException("Path outside storage root")
        }
        if (SafePathGuard.isRestrictedAndroidPath(candidate.path) || isPrivateAppPath(context, candidate)) {
            throw FileNotFoundException("Restricted path")
        }
        if (candidate.exists() && SafePathGuard.isSymlink(candidate)) {
            throw FileNotFoundException("Symlinks are not exposed")
        }
        return root to candidate
    }

    private fun encodeDocId(root: MountedSafRoot, file: File): String {
        val basePath = root.dir.path.trimEnd(File.separatorChar)
        val fileCanon = runCatching { file.canonicalFile.path }.getOrDefault(file.absolutePath)
        val rel = if (fileCanon == basePath) {
            ""
        } else {
            fileCanon.removePrefix("$basePath/").replace(File.separatorChar, '/')
        }
        return "${root.rootId}:$rel"
    }

    fun queryRoots(context: Context, projection: Array<out String>?): Cursor {
        val cols = projection?.let { Array(it.size) { i -> it[i] } } ?: DEFAULT_ROOT_PROJECTION
        val cursor = MatrixCursor(cols)
        if (!AppPreferences.readExternalAccessMode(context).showsDocumentRoots) {
            return cursor
        }
        val roots = resolveActiveRoots(context)
        val permitted = hasStorageAccess(context)

        for (r in roots) {
            val stat = runCatching { StatFs(r.dir.path) }.getOrNull()
            val flags = Root.FLAG_SUPPORTS_CREATE or
                Root.FLAG_SUPPORTS_IS_CHILD or
                Root.FLAG_SUPPORTS_SEARCH or
                Root.FLAG_SUPPORTS_RECENTS or
                Root.FLAG_LOCAL_ONLY

            val summaryText = if (permitted) {
                r.summary
            } else {
                "${r.summary} (${context.getString(R.string.perm_denied_notice)})"
            }

            cursor.newRow().apply {
                add(Root.COLUMN_ROOT_ID, r.rootId)
                add(Root.COLUMN_MIME_TYPES, "*/*")
                add(Root.COLUMN_FLAGS, flags)
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                add(Root.COLUMN_TITLE, r.title)
                add(Root.COLUMN_SUMMARY, summaryText)
                add(Root.COLUMN_DOCUMENT_ID, "${r.rootId}:")
                add(Root.COLUMN_AVAILABLE_BYTES, stat?.availableBytes ?: 0L)
                add(Root.COLUMN_CAPACITY_BYTES, stat?.totalBytes ?: 0L)
            }
        }
        return cursor
    }

    fun isChildDocument(context: Context, parentDocumentId: String?, documentId: String?): Boolean {
        if (!hasStorageAccess(context)) return false
        return try {
            val (pRoot, parentFile) = resolveDocFile(context, parentDocumentId)
            val (cRoot, childFile) = resolveDocFile(context, documentId)
            pRoot.rootId == cRoot.rootId && SafePathGuard.isWithinBase(parentFile, childFile)
        } catch (_: Throwable) {
            false
        }
    }

    @Throws(FileNotFoundException::class)
    fun queryDocument(context: Context, documentId: String?, projection: Array<out String>?): Cursor {
        val cols = projection?.let { Array(it.size) { i -> it[i] } } ?: DEFAULT_DOCUMENT_PROJECTION
        val cursor = MatrixCursor(cols)
        if (!hasStorageAccess(context)) return cursor
        val (root, file) = resolveDocFile(context, documentId)
        if (!file.exists()) throw FileNotFoundException("Document does not exist")
        includeFileRow(context, cursor, root, file)
        return cursor
    }

    @Throws(FileNotFoundException::class)
    fun queryChildDocuments(
        context: Context,
        parentDocumentId: String?,
        projection: Array<out String>?
    ): Cursor {
        val cols = projection?.let { Array(it.size) { i -> it[i] } } ?: DEFAULT_DOCUMENT_PROJECTION
        val cursor = MatrixCursor(cols)
        if (!hasStorageAccess(context)) return cursor
        val (root, parent) = resolveDocFile(context, parentDocumentId)
        if (!parent.exists() || !parent.isDirectory) {
            throw FileNotFoundException("Directory not found")
        }
        val children = parent.listFiles().orEmpty()
        for (child in children) {
            if (child.name.startsWith(".todfiles_")) continue
            if (SafePathGuard.isRestrictedAndroidPath(child.path) || isPrivateAppPath(context, child)) continue
            if (SafePathGuard.isSymlink(child)) continue
            includeFileRow(context, cursor, root, child)
        }
        cursor.setNotificationUri(
            context.contentResolver,
            DocumentsContract.buildChildDocumentsUri(authorityFor(context), encodeDocId(root, parent))
        )
        return cursor
    }

    @Throws(FileNotFoundException::class)
    fun querySearchDocuments(
        context: Context,
        rootId: String?,
        query: String?,
        projection: Array<out String>?
    ): Cursor {
        val cols = projection?.let { Array(it.size) { i -> it[i] } } ?: DEFAULT_DOCUMENT_PROJECTION
        val cursor = MatrixCursor(cols)
        if (!hasStorageAccess(context)) return cursor
        val q = query?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (q.isEmpty()) return cursor
        val root = resolveActiveRoots(context).firstOrNull { it.rootId == rootId }
            ?: throw FileNotFoundException("Unknown root: $rootId")

        var added = 0
        var scannedDirs = 0
        val deadlineMs = android.os.SystemClock.elapsedRealtime() + 1_800L
        fun walk(dir: File, depth: Int) {
            if (added >= 150 || scannedDirs >= 2500 || depth > 8) return
            if (android.os.SystemClock.elapsedRealtime() > deadlineMs) return
            if (SafePathGuard.isRestrictedAndroidPath(dir.path) || isPrivateAppPath(context, dir)) return
            if (SafePathGuard.isSymlink(dir)) return
            scannedDirs++
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (added >= 150 || android.os.SystemClock.elapsedRealtime() > deadlineMs) break
                if (f.name.startsWith(".")) continue
                if (SafePathGuard.isRestrictedAndroidPath(f.path) || isPrivateAppPath(context, f)) continue
                if (SafePathGuard.isSymlink(f)) continue
                if (f.name.lowercase(Locale.ROOT).contains(q)) {
                    includeFileRow(context, cursor, root, f)
                    added++
                }
                if (f.isDirectory) {
                    walk(f, depth + 1)
                }
            }
        }
        walk(root.dir, 0)
        return cursor
    }

    @Throws(FileNotFoundException::class)
    fun queryRecentDocuments(
        context: Context,
        rootId: String?,
        projection: Array<out String>?
    ): Cursor {
        val cols = projection?.let { Array(it.size) { i -> it[i] } } ?: DEFAULT_DOCUMENT_PROJECTION
        val cursor = MatrixCursor(cols)
        if (!hasStorageAccess(context)) return cursor
        val root = resolveActiveRoots(context).firstOrNull { it.rootId == rootId }
            ?: throw FileNotFoundException("Unknown root: $rootId")

        val collected = ArrayList<File>(128)
        var scanned = 0
        val deadlineMs = android.os.SystemClock.elapsedRealtime() + 1_500L
        fun walk(dir: File, depth: Int) {
            if (scanned >= 2000 || depth > 4) return
            if (android.os.SystemClock.elapsedRealtime() > deadlineMs) return
            if (SafePathGuard.isRestrictedAndroidPath(dir.path) || isPrivateAppPath(context, dir)) return
            if (SafePathGuard.isSymlink(dir)) return
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (scanned >= 2000 || android.os.SystemClock.elapsedRealtime() > deadlineMs) break
                if (f.name.startsWith(".")) continue
                if (SafePathGuard.isRestrictedAndroidPath(f.path) || isPrivateAppPath(context, f)) continue
                scanned++
                if (f.isFile && f.length() > 0L) {
                    collected.add(f)
                } else if (f.isDirectory) {
                    walk(f, depth + 1)
                }
            }
        }
        walk(root.dir, 0)
        collected.sortByDescending { it.lastModified() }
        for (f in collected.take(48)) {
            includeFileRow(context, cursor, root, f)
        }
        return cursor
    }

    private fun includeFileRow(
        context: Context,
        cursor: MatrixCursor,
        root: MountedSafRoot,
        file: File
    ) {
        val isRootDir = file == root.dir
        val isDir = file.isDirectory
        val docId = encodeDocId(root, file)
        val displayName = if (isRootDir) root.title else file.name
        val mimeType = if (isDir) {
            Document.MIME_TYPE_DIR
        } else {
            val m = FileTypeClassifier.mimeTypeFor(file.name)
            if (m == "*/*") "application/octet-stream" else m
        }

        val writable = runCatching { file.canWrite() }.getOrDefault(false)
        val parentWritable = if (isRootDir) false else runCatching { file.parentFile?.canWrite() == true }.getOrDefault(false)

        var flags = 0
        if (isDir) {
            if (writable) flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        } else {
            if (writable) flags = flags or Document.FLAG_SUPPORTS_WRITE
            val kind = FileTypeClassifier.classify(file)
            if (kind == FileKind.IMAGE ||
                kind == FileKind.VIDEO ||
                kind == FileKind.AUDIO ||
                kind == FileKind.APK ||
                DocumentCoverExtractor.supportsDocumentCover(file.name)
            ) {
                flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
            }
        }
        if (!isRootDir && parentWritable) {
            flags = flags or
                Document.FLAG_SUPPORTS_DELETE or
                Document.FLAG_SUPPORTS_RENAME or
                Document.FLAG_SUPPORTS_COPY or
                Document.FLAG_SUPPORTS_MOVE
        }

        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_MIME_TYPE, mimeType)
            add(Document.COLUMN_DISPLAY_NAME, displayName)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, flags)
            add(Document.COLUMN_SIZE, if (isDir) 0L else file.length().coerceAtLeast(0L))
            add(Document.COLUMN_ICON, if (isRootDir) R.mipmap.ic_launcher else null)
        }
    }

    @Throws(FileNotFoundException::class)
    fun openDocument(
        context: Context,
        documentId: String?,
        mode: String?,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        signal?.throwIfCanceled()
        val (root, file) = resolveDocFile(context, documentId)
        if (!file.exists() || !file.isFile) {
            throw FileNotFoundException("File not found")
        }
        val accessMode = ParcelFileDescriptor.parseMode(mode ?: "r")
        // MODE_READ_WRITE includes the write bit; MODE_READ_ONLY must not trigger
        // a thumbnail invalidation or change notification when an upload closes.
        val isWrite = (accessMode and ParcelFileDescriptor.MODE_WRITE_ONLY) != 0

        return try {
            if (isWrite) {
                val handler = Handler(Looper.getMainLooper())
                ParcelFileDescriptor.open(file, accessMode, handler) {
                    MediaThumbnailLoader.invalidatePath(file.absolutePath)
                    notifyParentChanged(context, root, file.parentFile)
                }
            } else {
                ParcelFileDescriptor.open(file, accessMode)
            }
        } catch (e: IOException) {
            throw FileNotFoundException(e.localizedMessage ?: "Unable to open document")
        }
    }

    @Throws(FileNotFoundException::class)
    fun openDocumentThumbnail(
        context: Context,
        documentId: String?,
        sizeHint: Point?,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        signal?.throwIfCanceled()
        val (_, file) = resolveDocFile(context, documentId)
        if (!file.exists() || !file.isFile) throw FileNotFoundException("File not found")

        val reqPx = maxOf(sizeHint?.x ?: 256, sizeHint?.y ?: 256).coerceIn(128, 512)
        val kind = FileTypeClassifier.classify(file)
        val bmp: Bitmap = runBlocking(Dispatchers.IO) {
            when {
                kind == FileKind.IMAGE -> MediaThumbnailLoader.loadImageThumbnail(file.absolutePath, reqPx, context)
                kind == FileKind.VIDEO -> MediaThumbnailLoader.loadVideoThumbnail(file.absolutePath, context)
                kind == FileKind.AUDIO -> MediaThumbnailLoader.loadAudioArtwork(file.absolutePath, context, reqPx)
                kind == FileKind.APK -> MediaThumbnailLoader.loadPackageFileIcon(file.absolutePath, context, reqPx)
                DocumentCoverExtractor.supportsDocumentCover(file.name) ->
                    MediaThumbnailLoader.loadDocumentCover(file.absolutePath, reqPx, context)
                else -> null
            }
        } ?: throw FileNotFoundException("No thumbnail available")

        signal?.throwIfCanceled()
        val thumbDir = File(context.cacheDir, "saf_thumbs").apply { mkdirs() }
        pruneThumbCacheDir(thumbDir)
        val thumbKey = "${file.absolutePath.hashCode()}_${file.lastModified()}_${reqPx}.png"
        val outFile = File(thumbDir, thumbKey)
        if (!outFile.exists() || outFile.length() == 0L) {
            try {
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
            } catch (e: IOException) {
                throw FileNotFoundException("Failed to encode thumbnail")
            }
        }
        val pfd = ParcelFileDescriptor.open(outFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0L, outFile.length())
    }

    private fun pruneThumbCacheDir(dir: File) {
        val list = dir.listFiles() ?: return
        if (list.size <= 48) return
        list.sortedBy { it.lastModified() }
            .take(list.size - 36)
            .forEach { AtomicFileOps.deleteQuietly(it) }
    }

    @Throws(FileNotFoundException::class)
    fun createDocument(
        context: Context,
        parentDocumentId: String?,
        mimeType: String?,
        displayName: String?
    ): String {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        val (root, parent) = resolveDocFile(context, parentDocumentId)
        if (!parent.exists() || !parent.isDirectory || !parent.canWrite()) {
            throw FileNotFoundException("Parent directory is not writable")
        }
        val isDir = Document.MIME_TYPE_DIR == mimeType
        val cleanBase = sanitizeIncomingName(displayName ?: if (isDir) "New Folder" else "Document", mimeType, isDir)
        val target = resolveUniqueSafeChild(parent, cleanBase, isDir)
            ?: throw FileNotFoundException("Invalid target name")

        val created = try {
            if (isDir) target.mkdir() else target.createNewFile()
        } catch (_: IOException) {
            false
        }
        if (!created && !target.exists()) {
            throw FileNotFoundException("Failed to create document")
        }
        notifyParentChanged(context, root, parent)
        return encodeDocId(root, target)
    }

    @Throws(FileNotFoundException::class)
    fun deleteDocument(context: Context, documentId: String?) {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        val (root, target) = resolveDocFile(context, documentId)
        if (target == root.dir || !target.exists()) {
            throw FileNotFoundException("Cannot delete root or missing document")
        }
        val parent = target.parentFile
        val ok = AtomicFileOps.deleteTreeSafely(target)
        if (!ok && target.exists()) {
            throw FileNotFoundException("Failed to delete document")
        }
        MediaThumbnailLoader.invalidatePath(target.absolutePath)
        notifyParentChanged(context, root, parent)
    }

    @Throws(FileNotFoundException::class)
    fun renameDocument(
        context: Context,
        documentId: String?,
        displayName: String?
    ): String {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        val (root, src) = resolveDocFile(context, documentId)
        if (src == root.dir || !src.exists()) throw FileNotFoundException("Document not found")
        val parent = src.parentFile ?: throw FileNotFoundException("Missing parent")
        val clean = displayName?.trim().orEmpty()
        val dest = SafePathGuard.resolveSafeChild(parent, clean).getOrNull()
            ?: throw FileNotFoundException("Invalid new name")
        if (dest.exists()) throw FileNotFoundException("Target already exists")
        if (!src.renameTo(dest)) {
            throw FileNotFoundException("Rename failed")
        }
        MediaThumbnailLoader.invalidatePath(src.absolutePath)
        notifyParentChanged(context, root, parent)
        return encodeDocId(root, dest)
    }

    @Throws(FileNotFoundException::class)
    fun copyDocument(
        context: Context,
        sourceDocumentId: String?,
        targetParentDocumentId: String?
    ): String {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        val (_, src) = resolveDocFile(context, sourceDocumentId)
        val (targetRoot, targetParent) = resolveDocFile(context, targetParentDocumentId)
        if (!src.exists() || !targetParent.isDirectory) {
            throw FileNotFoundException("Source or target missing")
        }
        val dest = resolveUniqueSafeChild(targetParent, src.name, src.isDirectory)
            ?: throw FileNotFoundException("Invalid destination")
        if (src.isDirectory && SafePathGuard.isWithinBase(src, dest)) {
            throw FileNotFoundException("Cannot copy folder into itself")
        }
        try {
            SafeMoveEngine.copyTreeWithVerification(
                src = src,
                dest = dest,
                computeAndVerifyFullSha256 = true
            )
        } catch (t: Throwable) {
            throw FileNotFoundException(t.localizedMessage ?: "Copy failed")
        }
        notifyParentChanged(context, targetRoot, targetParent)
        return encodeDocId(targetRoot, dest)
    }

    @Throws(FileNotFoundException::class)
    fun moveDocument(
        context: Context,
        sourceDocumentId: String?,
        sourceParentDocumentId: String?,
        targetParentDocumentId: String?
    ): String {
        if (!hasStorageAccess(context)) throw FileNotFoundException("Storage permission required")
        val (srcRoot, src) = resolveDocFile(context, sourceDocumentId)
        val (_, targetParent) = resolveDocFile(context, targetParentDocumentId)
        val (targetRoot, _) = resolveDocFile(context, targetParentDocumentId)
        if (src == srcRoot.dir || !src.exists() || !targetParent.isDirectory) {
            throw FileNotFoundException("Invalid move parameters")
        }
        val dest = resolveUniqueSafeChild(targetParent, src.name, src.isDirectory)
            ?: throw FileNotFoundException("Invalid destination")
        if (src.isDirectory && SafePathGuard.isWithinBase(src, dest)) {
            throw FileNotFoundException("Cannot move folder into itself")
        }
        val srcParent = src.parentFile
        try {
            SafeMoveEngine.moveWithFullVerification(
                src = src,
                dest = dest,
                size = if (src.isFile) src.length().coerceAtLeast(0L) else 0L
            )
        } catch (t: Throwable) {
            throw FileNotFoundException(t.localizedMessage ?: "Move failed")
        }
        MediaThumbnailLoader.invalidatePath(src.absolutePath)
        notifyParentChanged(context, srcRoot, srcParent)
        notifyParentChanged(context, targetRoot, targetParent)
        return encodeDocId(targetRoot, dest)
    }

    private fun notifyParentChanged(context: Context, root: MountedSafRoot, parent: File?) {
        if (parent == null) return
        runCatching {
            val parentId = encodeDocId(root, parent)
            val uri = DocumentsContract.buildChildDocumentsUri(authorityFor(context), parentId)
            context.contentResolver.notifyChange(uri, null)
        }
    }

    private fun sanitizeIncomingName(raw: String, mimeType: String?, isDir: Boolean): String {
        var cleaned = raw.trim()
            .replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001F]"), "_")
            .trimEnd(' ', '.')
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            cleaned = if (isDir) "New Folder" else "Document"
        }
        if (!isDir && !cleaned.contains('.') && !mimeType.isNullOrBlank()) {
            extensionForMime(mimeType)?.let { ext ->
                cleaned = "$cleaned.$ext"
            }
        }
        return cleaned
    }

    private fun extensionForMime(mime: String): String? = when (mime.lowercase(Locale.ROOT)) {
        "application/pdf" -> "pdf"
        "application/zip", "application/x-zip-compressed" -> "zip"
        "application/x-7z-compressed" -> "7z"
        "application/vnd.rar", "application/x-rar-compressed" -> "rar"
        "application/epub+zip" -> "epub"
        "application/json" -> "json"
        "text/plain" -> "txt"
        "text/markdown" -> "md"
        "text/csv" -> "csv"
        "text/html" -> "html"
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "audio/mpeg" -> "mp3"
        "audio/flac" -> "flac"
        "audio/wav" -> "wav"
        "video/mp4" -> "mp4"
        "application/vnd.android.package-archive" -> "apk"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
        else -> null
    }

    private fun resolveUniqueSafeChild(parent: File, desiredName: String, isDir: Boolean): File? {
        val direct = SafePathGuard.resolveSafeChild(parent, desiredName).getOrNull() ?: return null
        if (!direct.exists()) return direct
        val dot = if (!isDir) desiredName.lastIndexOf('.') else -1
        val stem = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        for (i in 1..999) {
            val candidateName = "$stem ($i)$ext"
            val cand = SafePathGuard.resolveSafeChild(parent, candidateName).getOrNull() ?: continue
            if (!cand.exists()) return cand
        }
        return null
    }
}
