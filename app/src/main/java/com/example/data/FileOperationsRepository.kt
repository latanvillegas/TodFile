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
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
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
                val ok = if (f.isDirectory && !SafePathGuard.isSymlink(f)) f.deleteRecursively() else f.delete()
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

            val sameVolume = AtomicFileOps.isSameVolume(src, destDir)
            if (move && sameVolume && !target.exists() && src.renameTo(target)) {
                return@runCatching target
            }

            if (!move || target.exists() || !sameVolume) {
                val needed = AtomicFileOps.computeRequiredBytes(src)
                AtomicFileOps.checkFreeSpace(destDir, needed)
            }

            val visited = mutableSetOf<String>()
            val verifiedRecords = mutableListOf<AtomicFileOps.VerifiedCopyRecord>()
            val createdFiles = mutableListOf<File>()
            val createdDirs = mutableListOf<File>()
            val overwrittenBackups = mutableListOf<Pair<File, File>>()
            try {
                copyRecursivelyAtomic(
                    src = src,
                    dest = target,
                    visitedDirs = visited,
                    computeAndVerifyFullSha256 = move,
                    verifiedRecords = verifiedRecords,
                    createdFiles = createdFiles,
                    createdDirs = createdDirs,
                    overwrittenBackups = overwrittenBackups
                ) { coroutineContext.ensureActive() }
                if (move) {
                    // For directory moves, ensure no new files appeared in source concurrently and
                    // re-check source snapshots + destination hashes before deleting originals.
                    if (src.isDirectory) {
                        val expectedSrcPaths = verifiedRecords.mapTo(mutableSetOf()) {
                            runCatching { it.source.canonicalPath }.getOrDefault(it.source.absolutePath)
                        }
                        val scanVisited = mutableSetOf<String>()
                        val scanStack = ArrayDeque<File>()
                        scanStack.add(src)
                        while (scanStack.isNotEmpty()) {
                            coroutineContext.ensureActive()
                            val cur = scanStack.removeFirst()
                            val cPath = runCatching { cur.canonicalPath }.getOrNull()
                                ?: throw FileOperationException(FileOpError.IoFailure)
                            if (!scanVisited.add(cPath)) continue
                            val children = cur.listFiles()
                                ?: throw FileOperationException(FileOpError.IoFailure)
                            for (c in children) {
                                if (c.isDirectory) {
                                    if (!SafePathGuard.isSymlink(c)) scanStack.addLast(c)
                                } else if (c.isFile) {
                                    val key = runCatching { c.canonicalPath }.getOrDefault(c.absolutePath)
                                    if (key !in expectedSrcPaths) {
                                        throw FileOperationException(FileOpError.IoFailure)
                                    }
                                }
                            }
                        }
                    }
                    for (record in verifiedRecords) {
                        coroutineContext.ensureActive()
                        if (!record.source.exists() ||
                            record.source.length() != record.snapshot.size ||
                            record.source.lastModified() != record.snapshot.lastModified
                        ) {
                            throw FileOperationException(FileOpError.IoFailure)
                        }
                    }
                    overwrittenBackups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
                    val deleted = if (src.isDirectory && !SafePathGuard.isSymlink(src)) {
                        src.deleteRecursively()
                    } else {
                        src.delete()
                    }
                    if (!deleted) {
                        throw FileOperationException(FileOpError.PermissionDenied)
                    }
                } else {
                    overwrittenBackups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
                }
                target
            } catch (t: Throwable) {
                createdFiles.asReversed().forEach { AtomicFileOps.deleteQuietly(it) }
                overwrittenBackups.asReversed().forEach { (orig, bak) ->
                    AtomicFileOps.restoreFromBackup(bak, orig)
                }
                createdDirs.asReversed().forEach { dir ->
                    if (dir.isDirectory && dir.list().isNullOrEmpty()) {
                        AtomicFileOps.deleteQuietly(dir)
                    }
                }
                throw t
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    private fun copyRecursivelyAtomic(
        src: File,
        dest: File,
        visitedDirs: MutableSet<String>,
        computeAndVerifyFullSha256: Boolean = false,
        verifiedRecords: MutableList<AtomicFileOps.VerifiedCopyRecord>? = null,
        createdFiles: MutableList<File>? = null,
        createdDirs: MutableList<File>? = null,
        overwrittenBackups: MutableList<Pair<File, File>>? = null,
        checkActive: () -> Unit
    ) {
        checkActive()
        if (SafePathGuard.isRestrictedAndroidPath(src.path) || SafePathGuard.isRestrictedAndroidPath(dest.path)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (src.isDirectory) {
            if (SafePathGuard.isSymlink(src)) return
            val srcCanonical = runCatching { src.canonicalPath }.getOrNull() ?: return
            if (!visitedDirs.add(srcCanonical)) return
            if (!dest.exists()) {
                createdDirs?.add(dest)
                if (!dest.mkdirs() && !dest.isDirectory) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
            }
            src.listFiles().orEmpty().forEach { child ->
                copyRecursivelyAtomic(
                    src = child,
                    dest = File(dest, child.name),
                    visitedDirs = visitedDirs,
                    computeAndVerifyFullSha256 = computeAndVerifyFullSha256,
                    verifiedRecords = verifiedRecords,
                    createdFiles = createdFiles,
                    createdDirs = createdDirs,
                    overwrittenBackups = overwrittenBackups,
                    checkActive = checkActive
                )
            }
        } else {
            dest.parentFile?.let { parent ->
                if (!parent.exists()) {
                    createdDirs?.add(parent)
                    if (!parent.mkdirs() && !parent.isDirectory) {
                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                    }
                }
            }
            val existedBefore = dest.exists()
            val temp = AtomicFileOps.tempFileFor(dest)
            val bufferSize = 32 * 1024
            try {
                if (computeAndVerifyFullSha256) {
                    val (snapshot, srcSha256) = AtomicFileOps.copyFileWithSha256(
                        src = src,
                        destTemp = temp,
                        bufferSize = bufferSize,
                        checkActive = checkActive
                    )
                    // Verify full SHA-256 of the destination temp BEFORE swapping over dest.
                    if (!AtomicFileOps.verifyFileFullSha256(temp, srcSha256, checkActive)) {
                        throw FileOperationException(FileOpError.IoFailure)
                    }
                    val backup = AtomicFileOps.replaceAtomically(temp, dest, keepBackup = existedBefore)
                    if (backup != null) {
                        overwrittenBackups?.add(dest to backup)
                    } else if (!existedBefore) {
                        createdFiles?.add(dest)
                    }
                    verifiedRecords?.add(AtomicFileOps.VerifiedCopyRecord(src, dest, snapshot, srcSha256))
                } else {
                    val buffer = ByteArray(bufferSize)
                    BufferedInputStream(FileInputStream(src), buffer.size).use { input ->
                        BufferedOutputStream(FileOutputStream(temp), buffer.size).use { output ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                checkActive()
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                    val backup = AtomicFileOps.replaceAtomically(temp, dest, keepBackup = existedBefore)
                    if (backup != null) {
                        overwrittenBackups?.add(dest to backup)
                    } else if (!existedBefore) {
                        createdFiles?.add(dest)
                    }
                }
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(temp)
                throw t
            }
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
            copyRecursivelyAtomic(src, dest, mutableSetOf()) { coroutineContext.ensureActive() }
            dest
        }
    }
}
