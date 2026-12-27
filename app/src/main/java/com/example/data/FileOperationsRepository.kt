package com.example.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.example.core.fs.AnalysisPhase
import com.example.core.fs.AnalysisProgressState
import com.example.core.fs.AnalysisReport
import com.example.core.fs.AppEntry
import com.example.core.fs.AppStorageUsage
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.BatchRenameExecutionResult
import com.example.core.fs.BatchRenamePlanStep
import com.example.core.fs.CategoryStat
import com.example.core.fs.ConflictAction
import com.example.core.fs.DuplicateGroup
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.FolderSizeItem
import com.example.core.fs.PackageBadgeResolver
import com.example.core.fs.PackageIdentityRules
import com.example.core.fs.PackageSizeCalculator
import com.example.core.fs.SafeMoveEngine
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SearchFilter
import com.example.core.fs.SearchMatcher
import com.example.core.fs.SearchProgressState
import com.example.core.fs.SearchScope
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.VerifiedMoveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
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
        val filter = SearchFilter(query = query, includeHidden = showHidden, scope = SearchScope.SUBFOLDERS)
        var latest = emptyList<FileItem>()
        searchFilesProgressive(listOf(rootPath), filter, maxResults = maxResults).collect { state ->
            latest = state.results
        }
        latest
    }

    fun searchFilesProgressive(
        roots: List<String>,
        filter: SearchFilter,
        maxResults: Int = 500,
        maxDepth: Int = 16,
        maxEntriesScanned: Int = 40_000
    ): Flow<SearchProgressState> = flow {
        if (!filter.hasActiveCriteria()) {
            emit(SearchProgressState(results = emptyList(), scannedEntries = 0, isSearching = false))
            return@flow
        }
        val nowMs = System.currentTimeMillis()
        val matches = mutableListOf<FileItem>()
        val seenPaths = mutableSetOf<String>()
        val visitedDirs = mutableSetOf<String>()
        val queue = ArrayDeque<Pair<File, Int>>()
        var scanned = 0
        var truncated = false
        var lastEmitCount = 0
        var lastEmitScanned = 0

        for (r in roots) {
            val dir = File(r)
            if (dir.exists() && dir.isDirectory && !SafePathGuard.isRestrictedAndroidPath(dir.path)) {
                queue.addLast(dir to 0)
            }
        }

        emit(SearchProgressState(results = emptyList(), scannedEntries = 0, isSearching = true))

        while (queue.isNotEmpty()) {
            coroutineContext.ensureActive()
            if (matches.size >= maxResults || scanned >= maxEntriesScanned) {
                truncated = true
                break
            }
            val (current, depth) = queue.removeFirst()
            if (SafePathGuard.isRestrictedAndroidPath(current.path)) continue
            val canonical = runCatching { current.canonicalPath }.getOrNull() ?: continue
            if (!visitedDirs.add(canonical)) continue

            val children = current.listFiles().orEmpty()
            for (child in children) {
                coroutineContext.ensureActive()
                if (scanned >= maxEntriesScanned || matches.size >= maxResults) {
                    truncated = true
                    break
                }
                scanned++
                if (!filter.includeHidden && (child.isHidden || child.name.startsWith("."))) continue
                val item = child.toFileItem()
                if (SearchMatcher.matches(item, filter, nowMs) && seenPaths.add(item.path)) {
                    matches.add(item)
                }
                if (filter.scope != SearchScope.CURRENT_FOLDER &&
                    depth < maxDepth &&
                    child.isDirectory &&
                    !SafePathGuard.isSymlink(child) &&
                    !SafePathGuard.isRestrictedAndroidPath(child.path)
                ) {
                    queue.addLast(child to (depth + 1))
                }
                if ((matches.size - lastEmitCount) >= 16 || (scanned - lastEmitScanned) >= 350) {
                    lastEmitCount = matches.size
                    lastEmitScanned = scanned
                    emit(
                        SearchProgressState(
                            results = sortItems(matches, filter.sortField, filter.sortOrder),
                            scannedEntries = scanned,
                            isSearching = true,
                            truncated = truncated
                        )
                    )
                }
            }
        }

        emit(
            SearchProgressState(
                results = sortItems(matches, filter.sortField, filter.sortOrder),
                scannedEntries = scanned,
                isSearching = false,
                truncated = truncated
            )
        )
    }.flowOn(Dispatchers.IO)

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
            val clean = newName.trim()
            val target = SafePathGuard.resolveSafeChild(parent, clean).getOrThrow()
            val isCaseOnly = src.name != clean && src.name.equals(clean, ignoreCase = true)
            if (target.exists() && !isCaseOnly) throw FileOperationException(FileOpError.AlreadyExists)
            if (isCaseOnly) {
                val temp = File(parent, ".todfiles_rn_${System.nanoTime()}")
                if (!src.renameTo(temp)) throw FileOperationException(FileOpError.RenameFailed)
                if (!temp.renameTo(target)) {
                    temp.renameTo(src)
                    throw FileOperationException(FileOpError.RenameFailed)
                }
            } else {
                if (!src.renameTo(target)) throw FileOperationException(FileOpError.RenameFailed)
            }
            target
        }
    }

    suspend fun executeBatchRename(
        steps: List<BatchRenamePlanStep>,
        skippedUnchangedCount: Int = 0
    ): BatchRenameExecutionResult = withContext(Dispatchers.IO) {
        if (steps.isEmpty()) {
            return@withContext BatchRenameExecutionResult(0, skippedUnchangedCount)
        }
        val phaseOneDone = mutableListOf<Pair<BatchRenamePlanStep, File>>()
        val finalDone = mutableListOf<Pair<File, File>>() // (currentFile, originalFile)
        try {
            // Phase 1: Stage any swap/chain/case-only entries to unique temp names.
            for (step in steps) {
                coroutineContext.ensureActive()
                val parent = File(step.parentPath)
                val src = File(step.sourcePath)
                if (!src.exists()) throw FileOperationException(FileOpError.NotFound)
                if (SafePathGuard.isRestrictedAndroidPath(src.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                SafePathGuard.resolveSafeChild(parent, step.targetName).getOrThrow()
                if (step.needsTwoPhase) {
                    val temp = SafePathGuard.resolveSafeChild(parent, step.tempName).getOrThrow()
                    if (temp.exists() || !src.renameTo(temp)) {
                        throw FileOperationException(FileOpError.RenameFailed)
                    }
                    phaseOneDone.add(step to temp)
                }
            }

            // Phase 2: Move all entries to their final target names.
            val stagedMap = phaseOneDone.associateBy({ it.first.sourcePath }, { it.second })
            for (step in steps) {
                coroutineContext.ensureActive()
                val parent = File(step.parentPath)
                val origin = File(step.sourcePath)
                val current = stagedMap[step.sourcePath] ?: origin
                val target = SafePathGuard.resolveSafeChild(parent, step.targetName).getOrThrow()
                if (target.exists() && current.canonicalPath != target.canonicalPath) {
                    throw FileOperationException(FileOpError.AlreadyExists)
                }
                if (!current.renameTo(target)) {
                    throw FileOperationException(FileOpError.RenameFailed)
                }
                phaseOneDone.removeAll { it.first.sourcePath == step.sourcePath }
                finalDone.add(target to origin)
            }

            BatchRenameExecutionResult(
                renamedCount = finalDone.size,
                skippedUnchangedCount = skippedUnchangedCount
            )
        } catch (t: Throwable) {
            var rolledBack = 0
            // Rollback final renames in reverse order first so original names become free.
            for ((renamed, original) in finalDone.asReversed()) {
                val restoreOk = runCatching {
                    val parent = original.parentFile ?: return@runCatching false
                    if (original.exists() && renamed.canonicalPath != original.canonicalPath) {
                        val tmp = File(parent, ".todfiles_rb_${System.nanoTime()}")
                        renamed.renameTo(tmp) && tmp.renameTo(original)
                    } else {
                        renamed.renameTo(original)
                    }
                }.getOrDefault(false)
                if (restoreOk) rolledBack++
            }
            for ((step, temp) in phaseOneDone.asReversed()) {
                val restoreOk = runCatching {
                    temp.renameTo(File(step.sourcePath))
                }.getOrDefault(false)
                if (restoreOk) rolledBack++
            }
            if (t is CancellationException) throw t
            val opErr = if (t is FileOperationException) t.error else FileOpError.RenameFailed
            BatchRenameExecutionResult(
                renamedCount = 0,
                skippedUnchangedCount = skippedUnchangedCount,
                rolledBackCount = rolledBack,
                firstError = opErr
            )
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

    suspend fun analyzeStorage(rootPath: String): AnalysisReport =
        analyzeStorage(listOf(rootPath to File(rootPath).name), oldThresholdDays = 180) {}

    suspend fun analyzeStorage(
        roots: List<Pair<String, String>>,
        oldThresholdDays: Int = 180,
        onProgress: (AnalysisProgressState) -> Unit
    ): AnalysisReport = withContext(Dispatchers.IO) {
        val kindBytes = mutableMapOf<FileKind, Long>()
        val kindCounts = mutableMapOf<FileKind, Int>()
        val topFiles = mutableListOf<FileItem>()
        val folderSizes = mutableListOf<FolderSizeItem>()
        val emptyFolders = mutableListOf<FileItem>()
        val emptyFiles = mutableListOf<FileItem>()
        val oldFiles = mutableListOf<FileItem>()
        val sizeBuckets = HashMap<Long, MutableList<FileItem>>()
        val visitedDirs = mutableSetOf<String>()
        val volumeLabels = mutableListOf<String>()

        var totalBytes = 0L
        var totalFiles = 0
        var totalFolders = 0
        val oldCutoffMs = System.currentTimeMillis() - (oldThresholdDays.toLong() * 24L * 60L * 60L * 1000L)
        val maxFilesIndexedForDup = 25_000
        var filesSinceEmit = 0

        fun emitScanProgress() {
            onProgress(
                AnalysisProgressState(
                    phase = AnalysisPhase.SCANNING_FILES,
                    scannedFiles = totalFiles,
                    scannedFolders = totalFolders,
                    scannedBytes = totalBytes
                )
            )
        }

        emitScanProgress()

        fun recordFile(file: File): Long {
            val size = file.length().coerceAtLeast(0L)
            val item = file.toFileItem()
            val kind = item.kind
            totalBytes += size
            totalFiles++
            kindBytes[kind] = (kindBytes[kind] ?: 0L) + size
            kindCounts[kind] = (kindCounts[kind] ?: 0) + 1

            if (size == 0L) {
                if (emptyFiles.size < 120) emptyFiles.add(item)
            } else {
                if (sizeBuckets.size < maxFilesIndexedForDup) {
                    sizeBuckets.getOrPut(size) { mutableListOf() }.add(item)
                }
                if (topFiles.size < 50 || size > (topFiles.lastOrNull()?.size ?: 0L)) {
                    topFiles.add(item)
                    topFiles.sortByDescending { it.size }
                    if (topFiles.size > 50) topFiles.removeAt(topFiles.lastIndex)
                }
            }

            if (item.lastModified > 0L && item.lastModified < oldCutoffMs && !item.name.startsWith(".")) {
                if (oldFiles.size < 120) {
                    oldFiles.add(item)
                } else if (size > oldFiles.last().size) {
                    oldFiles[oldFiles.lastIndex] = item
                    oldFiles.sortByDescending { it.size }
                }
            }

            filesSinceEmit++
            if (filesSinceEmit >= 250) {
                filesSinceEmit = 0
                emitScanProgress()
            }
            return size
        }

        for ((rootPath, label) in roots) {
            coroutineContext.ensureActive()
            val root = File(rootPath)
            if (!root.exists() || !root.isDirectory || SafePathGuard.isRestrictedAndroidPath(root.path)) continue
            volumeLabels.add(label)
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
                            if (emptyFolders.size < 100) emptyFolders.add(cur.toFileItem())
                        }
                        children?.forEach { child ->
                            coroutineContext.ensureActive()
                            if (child.isDirectory) {
                                if (!SafePathGuard.isSymlink(child) && !SafePathGuard.isRestrictedAndroidPath(child.path)) {
                                    stack.addLast(child)
                                }
                            } else if (child.isFile) {
                                dirBytes += recordFile(child)
                                dirFiles++
                            }
                        }
                    }
                    if (dirBytes > 0L) {
                        folderSizes.add(FolderSizeItem(entry.absolutePath, entry.name, dirBytes, dirFiles))
                    }
                } else if (entry.isFile) {
                    recordFile(entry)
                }
            }
        }

        // 3-stage duplicate detection: exact size -> partial hash (head + tail) -> full SHA-256.
        val sizeCandidates = sizeBuckets.values.filter { it.size >= 2 }.sortedByDescending { it.first().size * (it.size - 1) }
        val totalCandidateFiles = sizeCandidates.sumOf { it.size }.coerceAtMost(2_000)
        var checkedCandidates = 0
        val hashLimiter = Semaphore(2)
        val duplicateGroups = mutableListOf<DuplicateGroup>()

        for (sameSizeGroup in sizeCandidates) {
            coroutineContext.ensureActive()
            if (checkedCandidates >= 2_000) break
            onProgress(
                AnalysisProgressState(
                    phase = AnalysisPhase.HASHING_DUPLICATES,
                    scannedFiles = totalFiles,
                    scannedFolders = totalFolders,
                    scannedBytes = totalBytes,
                    duplicateCandidatesChecked = checkedCandidates,
                    duplicateCandidatesTotal = totalCandidateFiles
                )
            )
            // Stage 2: partial hash (first 4 KiB + last 4 KiB).
            val partialGroups = mutableMapOf<String, MutableList<FileItem>>()
            for (item in sameSizeGroup) {
                coroutineContext.ensureActive()
                if (checkedCandidates >= 2_000) break
                checkedCandidates++
                val partialHash = hashLimiter.withPermit {
                    computePartialHash(File(item.path))
                } ?: continue
                partialGroups.getOrPut(partialHash) { mutableListOf() }.add(item)
            }
            // Stage 3: full SHA-256 only for files matching both exact size and partial hash.
            for (partialMatches in partialGroups.values) {
                if (partialMatches.size < 2) continue
                val fullGroups = mutableMapOf<String, MutableList<FileItem>>()
                for (item in partialMatches) {
                    coroutineContext.ensureActive()
                    val fullHash = hashLimiter.withPermit {
                        computeSha256(File(item.path))
                    }
                    if (fullHash != "—") {
                        fullGroups.getOrPut(fullHash) { mutableListOf() }.add(item)
                    }
                }
                for ((sha, dupes) in fullGroups) {
                    if (dupes.size >= 2) {
                        duplicateGroups.add(
                            DuplicateGroup(
                                sha256 = sha,
                                fileSize = dupes.first().size,
                                files = dupes.sortedBy { it.lastModified }
                            )
                        )
                    }
                }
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

        onProgress(
            AnalysisProgressState(
                phase = AnalysisPhase.COMPLETE,
                scannedFiles = totalFiles,
                scannedFolders = totalFolders,
                scannedBytes = totalBytes,
                duplicateCandidatesChecked = checkedCandidates,
                duplicateCandidatesTotal = totalCandidateFiles
            )
        )

        AnalysisReport(
            totalScannedBytes = totalBytes,
            totalFileCount = totalFiles,
            totalFolderCount = totalFolders,
            categoryStats = stats,
            largestFiles = topFiles.sortedByDescending { it.size }.take(30),
            largestFolders = folderSizes.sortedByDescending { it.size }.take(20),
            emptyFolders = emptyFolders,
            duplicateGroups = duplicateGroups.sortedByDescending { it.reclaimableBytes }.take(50),
            emptyFiles = emptyFiles.sortedBy { it.name.lowercase() },
            oldFiles = oldFiles.sortedByDescending { it.size },
            scannedVolumeLabels = volumeLabels
        )
    }

    private suspend fun computePartialHash(file: File, sampleBytes: Int = 4096): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists() || !file.isFile || !file.canRead()) return@runCatching null
                val len = file.length()
                val digest = MessageDigest.getInstance("SHA-256")
                RandomAccessFile(file, "r").use { raf ->
                    val buf = ByteArray(sampleBytes)
                    val headRead = raf.read(buf, 0, minOf(len, sampleBytes.toLong()).toInt())
                    if (headRead > 0) digest.update(buf, 0, headRead)
                    if (len > sampleBytes.toLong()) {
                        coroutineContext.ensureActive()
                        val tailStart = (len - sampleBytes.toLong()).coerceAtLeast(sampleBytes.toLong())
                        raf.seek(tailStart)
                        val tailRead = raf.read(buf, 0, sampleBytes)
                        if (tailRead > 0) digest.update(buf, 0, tailRead)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }

    suspend fun loadInstalledApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val obbRoot = File(Environment.getExternalStorageDirectory(), "Android/obb")
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }
        val statsManager = context.getSystemService(android.app.usage.StorageStatsManager::class.java)
        val userHandle = android.os.Process.myUserHandle()
        packages.mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val splits = appInfo.splitSourceDirs?.filter { it.isNotBlank() }.orEmpty()
            val apkSize = PackageSizeCalculator.calculateUniqueApkBytes(
                sourceDir = appInfo.sourceDir,
                splitSourceDirs = splits
            ) { path -> File(path).takeIf { it.exists() }?.length() ?: 0L }
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val isDisabled = !appInfo.enabled
            val isSuspended = (appInfo.flags and ApplicationInfo.FLAG_SUSPENDED) != 0
            val isArchived = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                info.archiveTimeMillis > 0L
            val isDebuggable = (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val isPreview = PackageIdentityRules.isVerifiablePreviewPackage(info.packageName)
            val hasVerifiedObb = runCatching {
                val obbDir = File(obbRoot, info.packageName)
                obbDir.exists() && obbDir.isDirectory &&
                    (obbDir.listFiles()?.any { it.isFile && it.name.endsWith(".obb", ignoreCase = true) } == true)
            }.getOrDefault(false)
            val usage = if (statsManager != null) {
                runCatching {
                    val s = statsManager.queryStatsForPackage(appInfo.storageUuid, info.packageName, userHandle)
                    AppStorageUsage(
                        codeBytes = apkSize,
                        dataBytes = s.dataBytes.coerceAtLeast(0L),
                        cacheBytes = s.cacheBytes.coerceAtLeast(0L)
                    )
                }.getOrDefault(AppStorageUsage(codeBytes = apkSize))
            } else {
                AppStorageUsage(codeBytes = apkSize)
            }
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(info.packageName)
            val rawEntry = AppEntry(
                packageName = info.packageName,
                label = label,
                versionName = info.versionName ?: "—",
                versionCode = info.longVersionCode,
                sourceDir = appInfo.sourceDir.orEmpty(),
                apkSize = apkSize,
                isSystemApp = isSystem,
                lastUpdateTime = info.lastUpdateTime,
                splitSourceDirs = splits,
                isUpdatedSystemApp = isUpdatedSystem,
                isDisabled = isDisabled,
                isSuspended = isSuspended,
                isArchived = isArchived,
                isDebuggable = isDebuggable,
                isPreviewIdentity = isPreview,
                hasVerifiedObb = hasVerifiedObb,
                storageUsage = usage
            )
            rawEntry.copy(badges = PackageBadgeResolver.resolveForInstalledApp(rawEntry))
        }.sortedBy { it.label.lowercase() }
    }

    suspend fun backupApk(app: AppEntry): Result<File> = withContext(Dispatchers.IO) {
        val backupDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "TodFiles/Backups"
        )
        exportInstalledAppToDirectory(app, backupDir)
    }

    suspend fun exportInstalledAppToDirectory(app: AppEntry, targetDir: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val baseSrc = File(app.sourceDir)
            if (!baseSrc.exists() || !baseSrc.isFile) throw FileOperationException(FileOpError.NotFound)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            val safeLabel = app.label.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { app.packageName }
            val safeVer = app.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "1.0" }
            val splitFiles = app.splitSourceDirs
                .map { File(it) }
                .filter { it.exists() && it.isFile }

            if (splitFiles.isEmpty()) {
                AtomicFileOps.checkFreeSpace(targetDir, baseSrc.length())
                val dest = FileConflictResolver.uniqueSibling(File(targetDir, "${safeLabel}_${safeVer}.apk"))
                SafeMoveEngine.copyTreeWithVerification(
                    src = baseSrc,
                    dest = dest,
                    computeAndVerifyFullSha256 = false
                ) { coroutineContext.ensureActive() }
                dest
            } else {
                val allParts = listOf("base.apk" to baseSrc) + splitFiles.mapIndexed { idx, sf ->
                    val rawName = sf.name.takeIf { it.lowercase().endsWith(".apk") && it != "base.apk" }
                        ?: "split_config_$idx.apk"
                    rawName to sf
                }
                val totalBytes = allParts.sumOf { it.second.length().coerceAtLeast(0L) }
                AtomicFileOps.checkFreeSpace(targetDir, totalBytes)
                val dest = FileConflictResolver.uniqueSibling(File(targetDir, "${safeLabel}_${safeVer}.apks"))
                val temp = AtomicFileOps.tempFileFor(dest, uniqueNonce = true)
                val buf = ByteArray(32 * 1024)
                val usedNames = HashSet<String>()
                try {
                    java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(temp), 32 * 1024)).use { zos ->
                        zos.setLevel(java.util.zip.Deflater.BEST_SPEED)
                        for ((preferredName, partFile) in allParts) {
                            coroutineContext.ensureActive()
                            var entryName = preferredName
                            var suffix = 1
                            while (!usedNames.add(entryName.lowercase())) {
                                entryName = "${preferredName.removeSuffix(".apk")}_$suffix.apk"
                                suffix++
                            }
                            val entry = java.util.zip.ZipEntry(entryName).apply {
                                time = partFile.lastModified()
                            }
                            zos.putNextEntry(entry)
                            java.io.BufferedInputStream(java.io.FileInputStream(partFile), 32 * 1024).use { input ->
                                var r: Int
                                while (input.read(buf).also { r = it } != -1) {
                                    coroutineContext.ensureActive()
                                    zos.write(buf, 0, r)
                                }
                            }
                            zos.closeEntry()
                        }
                    }
                    AtomicFileOps.syncFile(temp)
                    AtomicFileOps.replaceAtomically(temp, dest)
                    dest
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(temp)
                    throw t
                }
            }
        }
    }
}
