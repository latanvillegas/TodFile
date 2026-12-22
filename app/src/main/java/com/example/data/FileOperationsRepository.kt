package com.example.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.example.core.fs.AnalysisReport
import com.example.core.fs.AppEntry
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.CategoryStat
import com.example.core.fs.ConflictAction
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.FolderSizeItem
import com.example.core.fs.SafeMoveEngine
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.VerifiedMoveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

class FileOperationsRepository(private val context: Context) {

    suspend fun listDirectory(
        dirPath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortOrder: SortOrder
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(dirPath)
            if (SafePathGuard.isRestrictedAndroidPath(dir.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (!dir.exists() || !dir.isDirectory) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            if (!dir.canRead()) {
                throw FileOperationException(FileOpError.PermissionDenied)
            }
            val raw = dir.listFiles().orEmpty()
                .filter { showHidden || (!it.isHidden && !it.name.startsWith(".")) }
                .map { it.toFileItem() }

            sortItems(raw, sortField, sortOrder)
        }
    }

    fun sortItems(items: List<FileItem>, field: SortField, order: SortOrder): List<FileItem> {
        val comparator = when (field) {
            SortField.NAME -> compareBy<FileItem, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.DATE -> compareBy<FileItem> { it.lastModified }
            SortField.SIZE -> compareBy<FileItem> { it.size }
            SortField.TYPE -> compareBy<FileItem> { FileTypeClassifier.extensionOf(it.name) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val directed = if (order == SortOrder.ASC) comparator else comparator.reversed()
        return items.sortedWith(compareBy<FileItem> { !it.isDirectory }.then(directed))
    }

    suspend fun searchFiles(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int = 200
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return@withContext emptyList()
        val root = File(rootPath)
        if (SafePathGuard.isRestrictedAndroidPath(root.path)) return@withContext emptyList()
        val matches = mutableListOf<FileItem>()
        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty() && matches.size < maxResults) {
            coroutineContext.ensureActive()
            val current = stack.removeFirst()
            if (SafePathGuard.isRestrictedAndroidPath(current.path)) continue
            val canonical = runCatching { current.canonicalPath }.getOrNull() ?: continue
            if (!visited.add(canonical)) continue
            val children = current.listFiles().orEmpty()
            for (child in children) {
                coroutineContext.ensureActive()
                if (!showHidden && (child.isHidden || child.name.startsWith("."))) continue
                if (child.name.lowercase().contains(needle)) {
                    matches.add(child.toFileItem())
                    if (matches.size >= maxResults) break
                }
                if (child.isDirectory && !SafePathGuard.isSymlink(child) && !SafePathGuard.isRestrictedAndroidPath(child.path)) {
                    stack.addLast(child)
                }
            }
        }
        matches.sortedBy { !it.isDirectory }
    }

    suspend fun createFolder(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = SafePathGuard.resolveSafeChild(File(parentPath), name.trim()).getOrThrow()
            if (target.exists()) throw FileOperationException(FileOpError.AlreadyExists)
            if (!target.mkdir()) throw FileOperationException(FileOpError.PermissionDenied)
            target
        }
    }

    suspend fun createTextFile(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = name.trim()
            val clean = if (trimmed.isEmpty()) trimmed else if (trimmed.contains('.')) trimmed else "$trimmed.txt"
            val target = SafePathGuard.resolveSafeChild(File(parentPath), clean).getOrThrow()
            if (target.exists()) throw FileOperationException(FileOpError.AlreadyExists)
            if (!target.createNewFile()) throw FileOperationException(FileOpError.PermissionDenied)
            target
        }
    }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(path)
            if (!src.exists()) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(src.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            val parent = src.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
            val target = SafePathGuard.resolveSafeChild(parent, newName.trim()).getOrThrow()
            if (target.exists()) throw FileOperationException(FileOpError.AlreadyExists)
            if (!src.renameTo(target)) throw FileOperationException(FileOpError.RenameFailed)
            target
        }
    }

    suspend fun deletePermanently(files: List<File>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            for (f in files) {
                coroutineContext.ensureActive()
                if (!f.exists()) continue
                if (SafePathGuard.isRestrictedAndroidPath(f.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                val ok = AtomicFileOps.deleteTreeSafely(f)
                if (ok) count++
            }
            if (files.isNotEmpty() && count == 0) {
                throw FileOperationException(FileOpError.DeleteFailed)
            }
            count
        }
    }

    suspend fun copyOrMoveSingle(
        src: File,
        destDir: File,
        move: Boolean,
        conflictAction: ConflictAction
    ): Result<File?> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineContext.ensureActive()
            if (!src.exists()) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(src.path) || SafePathGuard.isRestrictedAndroidPath(destDir.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (!destDir.exists() || !destDir.isDirectory) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            val intended = SafePathGuard.resolveSafeChild(destDir, src.name).getOrThrow()
            val target = FileConflictResolver.resolve(intended, conflictAction) ?: return@runCatching null

            if (src.canonicalPath == target.canonicalPath) return@runCatching target
            if (src.isDirectory && SafePathGuard.isWithinBase(src, destDir)) {
                throw FileOperationException(FileOpError.CannotMoveIntoSelf)
            }
            if (target.exists() && target.isDirectory != src.isDirectory) {
                throw FileOperationException(FileOpError.TypeMismatch)
            }

            val needed = AtomicFileOps.computeRequiredBytes(src, failOnLimit = true)

            if (move) {
                val moveResult = SafeMoveEngine.moveWithFullVerification(
                    src = src,
                    dest = target,
                    size = needed,
                    allowSameVolumeRename = !target.exists(),
                    requireFreshDest = false,
                    checkActive = { coroutineContext.ensureActive() }
                )
                when (moveResult) {
                    VerifiedMoveResult.FastRenamed,
                    VerifiedMoveResult.CopiedVerifiedAndDeleted -> target
                    is VerifiedMoveResult.CopiedVerifiedSourceDeleteFailed -> {
                        // Verified destination copy is intentionally preserved; report source removal error.
                        throw FileOperationException(FileOpError.DeleteFailed)
                    }
                }
            } else {
                AtomicFileOps.checkFreeSpace(destDir, needed)
                val visited = mutableSetOf<String>()
                val createdFiles = mutableListOf<File>()
                val createdDirs = mutableListOf<File>()
                val overwrittenBackups = mutableListOf<Pair<File, File>>()
                try {
                    SafeMoveEngine.copyTreeWithVerification(
                        src = src,
                        dest = target,
                        computeAndVerifyFullSha256 = false,
                        visitedDirs = visited,
                        createdFiles = createdFiles,
                        createdDirs = createdDirs,
                        overwrittenBackups = overwrittenBackups
                    ) { coroutineContext.ensureActive() }
                    overwrittenBackups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
                    target
                } catch (t: Throwable) {
                    SafeMoveEngine.rollbackDestination(createdFiles, overwrittenBackups, createdDirs)
                    throw t
                }
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    suspend fun saveTextAtomic(file: File, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            val parent = file.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
            val bytes = content.toByteArray(Charsets.UTF_8)
            AtomicFileOps.checkFreeSpace(parent, bytes.size.toLong())
            val temp = File(parent, "${file.name}.todfiles.tmp")
            try {
                BufferedOutputStream(FileOutputStream(temp)).use { output ->
                    output.write(bytes)
                    output.flush()
                }
                AtomicFileOps.replaceAtomically(temp, file)
                Unit
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(temp)
                throw t
            }
        }
    }

    suspend fun readTextSafe(file: File, maxBytes: Long = 2L * 1024 * 1024): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (file.length() > maxBytes) {
                throw FileOperationException(FileOpError.FileTooLarge)
            }
            file.readText(Charsets.UTF_8)
        }
    }

    suspend fun computeSha256(file: File): String = withContext(Dispatchers.IO) {
        runCatching {
            if (file.isDirectory || !file.exists() || !file.canRead()) return@runCatching "—"
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            BufferedInputStream(FileInputStream(file), buffer.size).use { input ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    coroutineContext.ensureActive()
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("—")
    }

    suspend fun analyzeStorage(rootPath: String): AnalysisReport = withContext(Dispatchers.IO) {
        val root = File(rootPath)
        val kindBytes = mutableMapOf<FileKind, Long>()
        val kindCounts = mutableMapOf<FileKind, Int>()
        val topFiles = mutableListOf<FileItem>()
        val folderSizes = mutableListOf<FolderSizeItem>()
        val emptyFolders = mutableListOf<FileItem>()
        val visitedDirs = mutableSetOf<String>()
        var totalBytes = 0L
        var totalFiles = 0
        var totalFolders = 0

        val topLevelChildren = root.listFiles().orEmpty()
        for (entry in topLevelChildren) {
            coroutineContext.ensureActive()
            if (SafePathGuard.isRestrictedAndroidPath(entry.path)) continue
            if (entry.isDirectory) {
                if (SafePathGuard.isSymlink(entry)) continue
                var dirBytes = 0L
                var dirFiles = 0
                val stack = ArrayDeque<File>()
                stack.add(entry)
                while (stack.isNotEmpty()) {
                    coroutineContext.ensureActive()
                    val cur = stack.removeFirst()
                    if (SafePathGuard.isRestrictedAndroidPath(cur.path)) continue
                    val canonical = runCatching { cur.canonicalPath }.getOrNull() ?: continue
                    if (!visitedDirs.add(canonical)) continue
                    totalFolders++
                    val children = cur.listFiles()
                    if (children != null && children.isEmpty() && !cur.name.startsWith(".")) {
                        if (emptyFolders.size < 60) emptyFolders.add(cur.toFileItem())
                    }
                    children?.forEach { child ->
                        if (child.isDirectory) {
                            if (!SafePathGuard.isSymlink(child) && !SafePathGuard.isRestrictedAndroidPath(child.path)) {
                                stack.addLast(child)
                            }
                        } else if (child.isFile) {
                            val size = child.length().coerceAtLeast(0L)
                            val kind = FileTypeClassifier.classify(child)
                            totalBytes += size
                            dirBytes += size
                            totalFiles++
                            dirFiles++
                            kindBytes[kind] = (kindBytes[kind] ?: 0L) + size
                            kindCounts[kind] = (kindCounts[kind] ?: 0) + 1
                            if (topFiles.size < 40 || size > (topFiles.lastOrNull()?.size ?: 0L)) {
                                topFiles.add(child.toFileItem())
                                topFiles.sortByDescending { it.size }
                                if (topFiles.size > 40) topFiles.removeAt(topFiles.lastIndex)
                            }
                        }
                    }
                }
                if (dirBytes > 0L) {
                    folderSizes.add(FolderSizeItem(entry.absolutePath, entry.name, dirBytes, dirFiles))
                }
            } else if (entry.isFile) {
                val size = entry.length().coerceAtLeast(0L)
                val kind = FileTypeClassifier.classify(entry)
                totalBytes += size
                totalFiles++
                kindBytes[kind] = (kindBytes[kind] ?: 0L) + size
                kindCounts[kind] = (kindCounts[kind] ?: 0) + 1
                topFiles.add(entry.toFileItem())
            }
        }

        val stats = listOf(
            CategoryStat("Images", kindBytes[FileKind.IMAGE] ?: 0L, kindCounts[FileKind.IMAGE] ?: 0, "images"),
            CategoryStat("Videos", kindBytes[FileKind.VIDEO] ?: 0L, kindCounts[FileKind.VIDEO] ?: 0, "videos"),
            CategoryStat("Audio", kindBytes[FileKind.AUDIO] ?: 0L, kindCounts[FileKind.AUDIO] ?: 0, "audio"),
            CategoryStat(
                "Documents",
                (kindBytes[FileKind.DOCUMENT] ?: 0L) + (kindBytes[FileKind.PDF] ?: 0L) + (kindBytes[FileKind.TEXT] ?: 0L),
                (kindCounts[FileKind.DOCUMENT] ?: 0) + (kindCounts[FileKind.PDF] ?: 0) + (kindCounts[FileKind.TEXT] ?: 0),
                "documents"
            ),
            CategoryStat("Archives", kindBytes[FileKind.ARCHIVE] ?: 0L, kindCounts[FileKind.ARCHIVE] ?: 0, "archives"),
            CategoryStat("APKs", kindBytes[FileKind.APK] ?: 0L, kindCounts[FileKind.APK] ?: 0, "apps"),
            CategoryStat("Other", kindBytes[FileKind.UNKNOWN] ?: 0L, kindCounts[FileKind.UNKNOWN] ?: 0, "other")
        ).filter { it.bytes > 0L }.sortedByDescending { it.bytes }

        AnalysisReport(
            totalScannedBytes = totalBytes,
            totalFileCount = totalFiles,
            totalFolderCount = totalFolders,
            categoryStats = stats,
            largestFiles = topFiles.sortedByDescending { it.size }.take(25),
            largestFolders = folderSizes.sortedByDescending { it.size }.take(20),
            emptyFolders = emptyFolders
        )
    }

    suspend fun loadInstalledApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }
        packages.mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val apkFile = appInfo.sourceDir?.let { File(it) }
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(info.packageName)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            AppEntry(
                packageName = info.packageName,
                label = label,
                versionName = info.versionName ?: "—",
                versionCode = versionCode,
                sourceDir = appInfo.sourceDir.orEmpty(),
                apkSize = apkFile?.takeIf { it.exists() }?.length() ?: 0L,
                isSystemApp = isSystem,
                lastUpdateTime = info.lastUpdateTime
            )
        }.sortedBy { it.label.lowercase() }
    }

    suspend fun backupApk(app: AppEntry): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(app.sourceDir)
            if (!src.exists()) throw FileOperationException(FileOpError.NotFound)
            val backupDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "TodFiles/Backups"
            )
            if (!backupDir.exists() && !backupDir.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            AtomicFileOps.checkFreeSpace(backupDir, src.length())
            val safeLabel = app.label.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = FileConflictResolver.uniqueSibling(File(backupDir, "${safeLabel}_${app.versionName}.apk"))
            SafeMoveEngine.copyTreeWithVerification(
                src = src,
                dest = dest,
                computeAndVerifyFullSha256 = false
            ) { coroutineContext.ensureActive() }
            dest
        }
    }
}
