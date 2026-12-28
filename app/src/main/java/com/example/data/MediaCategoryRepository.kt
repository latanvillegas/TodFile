package com.example.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.example.core.fs.CategorySummary
import com.example.core.fs.DocumentCoverExtractor
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

class MediaCategoryRepository(private val context: Context) {

    suspend fun loadCategorySummaries(showHidden: Boolean = false): Map<MediaCategory, CategorySummary> = withContext(Dispatchers.IO) {
        val map = mutableMapOf<MediaCategory, CategorySummary>()
        coroutineContext.ensureActive()
        map[MediaCategory.IMAGES] = summarizeMediaUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, showHidden)
        coroutineContext.ensureActive()
        map[MediaCategory.AUDIO] = summarizeMediaUri(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, showHidden)
        coroutineContext.ensureActive()
        map[MediaCategory.VIDEOS] = summarizeMediaUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, showHidden)
        coroutineContext.ensureActive()
        map[MediaCategory.DOCUMENTS] = summarizeByExtensions(DOC_EXTENSIONS, showHidden)
        coroutineContext.ensureActive()
        map[MediaCategory.ARCHIVES] = summarizeByExtensions(ARCHIVE_EXTENSIONS, showHidden)
        coroutineContext.ensureActive()
        val thirtyDaysAgoSeconds = (System.currentTimeMillis() / 1000L) - (30L * 24L * 3600L)
        map[MediaCategory.NEW_FILES] = summarizeRecentFiles(limit = 400, sinceSeconds = thirtyDaysAgoSeconds, showHidden = showHidden)
        coroutineContext.ensureActive()
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        map[MediaCategory.DOWNLOADS] = summarizeDirectoryBounded(downloadsDir, showHidden)
        map
    }

    suspend fun loadCategoryItems(category: MediaCategory, showHidden: Boolean = false, limit: Int? = null): List<FileItem> = withContext(Dispatchers.IO) {
        when (category) {
            MediaCategory.IMAGES -> queryMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, showHidden)
            MediaCategory.AUDIO -> queryMediaStore(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, showHidden)
            MediaCategory.VIDEOS -> queryMediaStore(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, showHidden)
            MediaCategory.DOWNLOADS -> {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                collectDownloadsItemsBounded(dir, showHidden, maxItems = limit ?: 600, maxDepth = 3)
            }
            MediaCategory.DOCUMENTS -> queryFilesByExtensions(DOC_EXTENSIONS, showHidden)
            MediaCategory.ARCHIVES -> queryFilesByExtensions(ARCHIVE_EXTENSIONS, showHidden)
            MediaCategory.NEW_FILES -> {
                val thirtyDaysAgoSeconds = (System.currentTimeMillis() / 1000L) - (30L * 24L * 3600L)
                queryRecentFiles(limit = limit ?: 400, sinceSeconds = thirtyDaysAgoSeconds, showHidden = showHidden)
            }
        }
    }

    suspend fun loadRecentFiles(limit: Int = 12, showHidden: Boolean = false): List<FileItem> = withContext(Dispatchers.IO) {
        queryRecentFiles(limit = limit, sinceSeconds = 0L, showHidden = showHidden)
    }

    private fun isHiddenPath(path: String): Boolean {
        val segments = path.replace('\\', '/').split('/')
        return segments.any { it.startsWith(".") && it != "." && it != ".." }
    }

    private suspend fun summarizeRecentFiles(limit: Int, sinceSeconds: Long, showHidden: Boolean): CategorySummary {
        var count = 0
        var total = 0L
        val seen = mutableSetOf<String>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE
        )
        val selection = if (sinceSeconds > 0L) {
            "${MediaStore.Files.FileColumns.SIZE} > 0 AND ${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"
        } else {
            "${MediaStore.Files.FileColumns.SIZE} > 0"
        }
        val args = if (sinceSeconds > 0L) arrayOf(sinceSeconds.toString()) else null
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                while (cursor.moveToNext() && count <= limit) {
                    coroutineContext.ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || !seen.add(path)) continue
                    if (!showHidden && isHiddenPath(path)) continue
                    val file = File(path)
                    if (!file.exists() || file.isDirectory) continue
                    if (!showHidden && file.isHidden) continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).takeIf { it > 0L } ?: file.length() else file.length()
                    count++
                    if (count <= limit) total += size.coerceAtLeast(0L)
                }
            }
        }
        return CategorySummary(count = count.coerceAtMost(limit), totalBytes = total, partial = count > limit)
    }

    private suspend fun queryRecentFiles(limit: Int, sinceSeconds: Long, showHidden: Boolean): List<FileItem> {
        val result = mutableListOf<FileItem>()
        val seen = mutableSetOf<String>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        val selection = if (sinceSeconds > 0L) {
            "${MediaStore.Files.FileColumns.SIZE} > 0 AND ${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"
        } else {
            "${MediaStore.Files.FileColumns.SIZE} > 0"
        }
        val args = if (sinceSeconds > 0L) arrayOf(sinceSeconds.toString()) else null
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                while (cursor.moveToNext() && result.size < limit) {
                    coroutineContext.ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || !seen.add(path)) continue
                    if (!showHidden && isHiddenPath(path)) continue
                    val file = File(path)
                    if (!file.exists() || file.isDirectory) continue
                    if (!showHidden && file.isHidden) continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).takeIf { it > 0L } ?: file.length() else file.length()
                    val modified = if (dateIdx >= 0) cursor.getLong(dateIdx) * 1000L else file.lastModified()
                    result.add(
                        FileItem(
                            path = file.absolutePath,
                            name = file.name,
                            isDirectory = false,
                            size = size,
                            lastModified = modified,
                            kind = FileTypeClassifier.classify(file),
                            canRead = file.canRead(),
                            canWrite = file.canWrite()
                        )
                    )
                }
            }
        }
        return result
    }

    private fun summarizeDirectoryBounded(dir: File, showHidden: Boolean): CategorySummary {
        if (!dir.exists() || !dir.isDirectory) return CategorySummary()
        var total = 0L
        var count = 0
        var partial = false
        var scanned = 0
        fun walk(current: File, depth: Int) {
            if (scanned >= 1200 || depth > 3) { partial = true; return }
            val children = current.listFiles() ?: return
            for (child in children) {
                if (scanned >= 1200) { partial = true; break }
                if (!showHidden && (child.isHidden || child.name.startsWith("."))) continue
                if (com.example.core.fs.SafePathGuard.isRestrictedAndroidPath(child.path)) continue
                scanned++
                if (child.isFile) {
                    count++
                    total += child.length().coerceAtLeast(0L)
                } else if (child.isDirectory && !com.example.core.fs.SafePathGuard.isSymlink(child)) {
                    if (depth == 0) count++
                    walk(child, depth + 1)
                }
            }
        }
        walk(dir, 0)
        return CategorySummary(count = count, totalBytes = total, partial = partial)
    }

    private suspend fun collectDownloadsItemsBounded(
        rootDir: File,
        showHidden: Boolean,
        maxItems: Int,
        maxDepth: Int
    ): List<FileItem> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val out = ArrayList<FileItem>()
        val seen = HashSet<String>()

        suspend fun walk(dir: File, depth: Int) {
            coroutineContext.ensureActive()
            if (out.size >= maxItems || depth > maxDepth) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (out.size >= maxItems) break
                if (!child.exists()) continue
                if (!showHidden && (child.isHidden || child.name.startsWith("."))) continue
                if (com.example.core.fs.SafePathGuard.isRestrictedAndroidPath(child.path)) continue
                val abs = child.absolutePath
                if (child.isDirectory) {
                    if (com.example.core.fs.SafePathGuard.isSymlink(child)) continue
                    if (depth == 0 && seen.add(abs)) {
                        out.add(child.toFileItem())
                    }
                    walk(child, depth + 1)
                } else if (child.isFile && seen.add(abs)) {
                    out.add(child.toFileItem())
                }
            }
        }
        walk(rootDir, 0)
        return out.sortedByDescending { it.lastModified }
    }

    private suspend fun summarizeMediaUri(uri: Uri, showHidden: Boolean): CategorySummary {
        var count = 0
        var totalBytes = 0L
        val seen = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || !seen.add(path)) continue
                    if (!showHidden && isHiddenPath(path)) continue
                    val f = File(path)
                    if (!f.exists() || f.isDirectory) continue
                    if (!showHidden && f.isHidden) continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).takeIf { it > 0L } ?: f.length() else f.length()
                    count++
                    totalBytes += size.coerceAtLeast(0L)
                }
            }
        }
        return CategorySummary(count = count, totalBytes = totalBytes)
    }

    private suspend fun summarizeByExtensions(extensions: List<String>, showHidden: Boolean): CategorySummary {
        var count = 0
        var total = 0L
        val seen = mutableSetOf<String>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE
        )
        val selection = extensions.joinToString(" OR ") {
            "LOWER(${MediaStore.Files.FileColumns.DATA}) LIKE ?"
        }
        val args = extensions.map { "%.$it" }.toTypedArray()
        runCatching {
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || !seen.add(path)) continue
                    if (!showHidden && isHiddenPath(path)) continue
                    val f = File(path)
                    if (!f.exists() || f.isDirectory) continue
                    if (!showHidden && f.isHidden) continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).takeIf { it > 0L } ?: f.length() else f.length()
                    count++
                    total += size.coerceAtLeast(0L)
                }
            }
        }
        return CategorySummary(count = count, totalBytes = total)
    }

    private suspend fun queryMediaStore(uri: Uri, showHidden: Boolean): List<FileItem> {
        val collectionKind = when (uri) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI -> FileKind.AUDIO
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI -> FileKind.VIDEO
            else -> null
        }
        val list = mutableListOf<FileItem>()
        val seen = mutableSetOf<String>()
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dateIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || !seen.add(path)) continue
                    if (!showHidden && isHiddenPath(path)) continue
                    val f = File(path)
                    if (!f.exists() || f.isDirectory) continue
                    if (!showHidden && f.isHidden) continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).takeIf { it > 0 } ?: f.length() else f.length()
                    val modified = if (dateIdx >= 0) cursor.getLong(dateIdx) * 1000L else f.lastModified()
                    list.add(
                        FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            size = size,
                            lastModified = modified,
                            kind = collectionKind ?: FileTypeClassifier.classify(f),
                            canRead = f.canRead(),
                            canWrite = f.canWrite()
                        )
                    )
                }
            }
        }
        return list
    }

    private suspend fun queryFilesByExtensions(extensions: List<String>, showHidden: Boolean): List<FileItem> {
        val list = mutableListOf<FileItem>()
        val seen = mutableSetOf<String>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        val selection = extensions.joinToString(" OR ") {
            "LOWER(${MediaStore.Files.FileColumns.DATA}) LIKE ?"
        }
        val args = extensions.map { "%.$it" }.toTypedArray()

        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || !seen.add(path)) continue
                    if (!showHidden && isHiddenPath(path)) continue
                    val f = File(path)
                    if (!f.exists() || f.isDirectory) continue
                    if (!showHidden && f.isHidden) continue
                    list.add(
                        FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).takeIf { it > 0 } ?: f.length() else f.length(),
                            lastModified = if (dateIdx >= 0) cursor.getLong(dateIdx) * 1000L else f.lastModified(),
                            kind = FileTypeClassifier.classify(f),
                            canRead = f.canRead(),
                            canWrite = f.canWrite()
                        )
                    )
                }
            }
        }
        return list
    }

    companion object {
        private val DOC_EXTENSIONS = DocumentCoverExtractor.supportedExtensions().sorted()
        private val ARCHIVE_EXTENSIONS = listOf(
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "jar", "apk", "apk+", "apks", "xapk", "apkm", "aab"
        )
    }
}

fun File.toFileItem(): FileItem {
    val isDir = isDirectory
    return FileItem(
        path = absolutePath,
        name = name,
        isDirectory = isDir,
        size = if (isDir) 0L else length(),
        lastModified = lastModified(),
        kind = FileTypeClassifier.classify(this),
        childCount = if (isDir) list()?.size ?: 0 else 0,
        isHidden = isHidden || name.startsWith("."),
        canRead = canRead(),
        canWrite = canWrite(),
        canExecute = canExecute()
    )
}
