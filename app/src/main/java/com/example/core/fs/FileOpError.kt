package com.example.core.fs

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock

/**
 * Typed, localizable file operation errors so raw technical exceptions or sensitive
 * filesystem paths are never leaked directly to the UI.
 */
sealed class FileOpError {
    data object RestrictedPath : FileOpError()
    data object NotFound : FileOpError()
    data object AlreadyExists : FileOpError()
    data object PermissionDenied : FileOpError()
    data object InsufficientSpace : FileOpError()
    data object InvalidName : FileOpError()
    data object CannotMoveIntoSelf : FileOpError()
    data object TypeMismatch : FileOpError()
    data object FileTooLarge : FileOpError()
    data object ArchiveUnsafe : FileOpError()
    data object ArchiveLimitExceeded : FileOpError()
    data object ArchiveCorrupted : FileOpError()
    data object DirectoryNotAccessible : FileOpError()
    data object Cancelled : FileOpError()
    data object IoFailure : FileOpError()
    data object TrashItemMissing : FileOpError()
    data object DeleteFailed : FileOpError()
    data object RenameFailed : FileOpError()
    data object WrongPassword : FileOpError()
    data object VolumeDisconnected : FileOpError()
    data object UnsupportedFormat : FileOpError()
}

class FileOperationException(
    val error: FileOpError,
    cause: Throwable? = null
) : IOException(error::class.simpleName, cause)

data class BatchOperationSummary(
    val succeeded: Int,
    val skipped: Int = 0,
    val failedPaths: List<String> = emptyList(),
    val firstError: FileOpError? = null,
    val total: Int = succeeded + skipped + failedPaths.size,
    val cancelledCount: Int = 0
) {
    val failedCount: Int get() = failedPaths.size
    val hasFailures: Boolean get() = failedPaths.isNotEmpty()
    val wasCancelled: Boolean get() = cancelledCount > 0 || firstError == FileOpError.Cancelled
    val isPartial: Boolean get() = succeeded > 0 && (failedPaths.isNotEmpty() || skipped > 0 || wasCancelled)
}

/**
 * Pure decision logic for the 4 combinations of (moveToTrashByDefault, confirmTrashDelete).
 * Disabling confirmation NEVER converts a Trash operation into permanent deletion.
 */
data class DeleteDecision(
    val shouldPrompt: Boolean,
    val permanent: Boolean
)

object DeletePolicyResolver {
    fun resolve(moveToTrashByDefault: Boolean, confirmTrashDelete: Boolean): DeleteDecision {
        return when {
            moveToTrashByDefault && confirmTrashDelete -> DeleteDecision(shouldPrompt = true, permanent = false)
            moveToTrashByDefault && !confirmTrashDelete -> DeleteDecision(shouldPrompt = false, permanent = false)
            !moveToTrashByDefault && confirmTrashDelete -> DeleteDecision(shouldPrompt = true, permanent = true)
            // Permanent deletion is unrecoverable: keep explicit confirmation even when trash confirmation is off.
            else -> DeleteDecision(shouldPrompt = true, permanent = true)
        }
    }
}

/**
 * Lightweight, zero-overhead reference-counted tracker of active files and directories
 * currently opened by viewers, editors, extractors, or atomic swaps so cache cleanup and
 * orphan recovery never delete or revert an in-use file.
 */
object ActiveFileTracker {
    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    private fun keyFor(path: String): String =
        runCatching { File(path).canonicalPath }.getOrDefault(path)

    fun acquire(path: String): String {
        val key = keyFor(path)
        counts.compute(key) { _, cur ->
            (cur ?: AtomicInteger(0)).apply { incrementAndGet() }
        }
        return key
    }

    fun acquire(file: File): String = acquire(file.path)

    fun release(key: String) {
        counts.computeIfPresent(key) { _, cur ->
            if (cur.decrementAndGet() <= 0) null else cur
        }
    }

    fun release(file: File) {
        release(keyFor(file.path))
    }

    fun isActive(file: File): Boolean = counts.containsKey(keyFor(file.path))

    fun isActivePath(path: String): Boolean = counts.containsKey(keyFor(path))

    inline fun <T> withActive(file: File, block: () -> T): T {
        val key = acquire(file)
        return try {
            block()
        } finally {
            release(key)
        }
    }
}

/**
 * Per-path lock pool to serialize concurrent mutations targeting the same canonical destination
 * without introducing a global bottleneck.
 */
private object PathLockPool {
    private class Entry(val lock: ReentrantLock = ReentrantLock(), var refs: Int = 0)
    private val entries = HashMap<String, Entry>()

    fun <T> withLock(path: String, block: () -> T): T {
        val key = runCatching { File(path).canonicalPath }.getOrDefault(path)
        val entry = synchronized(entries) {
            entries.getOrPut(key) { Entry() }.also { it.refs++ }
        }
        entry.lock.lock()
        return try {
            block()
        } finally {
            entry.lock.unlock()
            synchronized(entries) {
                entry.refs--
                if (entry.refs <= 0) entries.remove(key)
            }
        }
    }
}

/**
 * Safe atomic replacement preserving the original destination file until the new
 * temporary file is completely moved/copied into place. On any failure, restores the backup.
 * Also provides same-volume detection, fsync, adaptive copy verification, and safe recovery
 * of TodFiles-owned .bak/.tmp artifacts without touching user files or active operations.
 *
 * Note: renameTo atomicity depends on the underlying filesystem (e.g., POSIX ext4/f2fs offers
 * atomic same-directory rename; FAT32/exFAT/SAF/FUSE layers may not guarantee full power-loss
 * atomicity).
 */
object AtomicFileOps {

    private val BAK_ARTIFACT_REGEX = Regex("^(.+)\\.todfiles\\.(\\d+)\\.bak$")
    private val TMP_ARTIFACT_REGEX = Regex("^(.+)(?:\\.\\d+)?\\.todfiles\\.tmp$")
    private const val FULL_HASH_MAX_BYTES = 4L * 1024L * 1024L // 4 MB full SHA-256 threshold
    private const val SAMPLE_CHUNK_BYTES = 64 * 1024 // 64 KB head/mid/tail sample for large files

    const val DEFAULT_MAX_TREE_ENTRIES = 100_000
    const val DEFAULT_MAX_TREE_DEPTH = 64

    fun tempFileFor(dest: File, uniqueNonce: Boolean = false): File {
        val parent = dest.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
        val suffix = if (uniqueNonce) ".${System.nanoTime()}.todfiles.tmp" else ".todfiles.tmp"
        return File(parent, "${dest.name}$suffix")
    }

    fun syncFile(file: File) {
        if (!file.isFile) return
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                raf.fd.sync()
            }
        }
    }

    /**
     * Best-effort fsync of the parent directory metadata after atomic renames/deletes on POSIX
     * filesystems. Silently ignores filesystems that do not support directory channels.
     */
    fun syncParentDir(file: File) {
        val parent = file.parentFile ?: return
        if (!parent.isDirectory) return
        runCatching {
            FileChannel.open(parent.toPath(), StandardOpenOption.READ).use { ch ->
                ch.force(true)
            }
        }
    }

    /**
     * Checks whether [a] and [b] live on the same underlying filesystem/store so callers
     * can distinguish same-volume renames from cross-volume copy+verify+delete moves.
     */
    fun isSameVolume(a: File, b: File): Boolean {
        val probeA = existingAncestor(a) ?: return false
        val probeB = existingAncestor(b) ?: return false
        return runCatching {
            Files.getFileStore(probeA.toPath()) == Files.getFileStore(probeB.toPath())
        }.getOrElse {
            val canonA = runCatching { probeA.canonicalPath }.getOrDefault(probeA.absolutePath)
            val canonB = runCatching { probeB.canonicalPath }.getOrDefault(probeB.absolutePath)
            val rootA = canonA.split('/').take(4).joinToString("/")
            val rootB = canonB.split('/').take(4).joinToString("/")
            rootA == rootB
        }
    }

    private fun existingAncestor(file: File): File? {
        var cur: File? = file
        while (cur != null && !cur.exists()) {
            cur = cur.parentFile
        }
        return cur
    }

    /**
     * Replaces [dest] with [temp] safely. When [keepBackup] is true and [dest] existed,
     * returns the preserved backup file so multi-file transactions (e.g., ZIP extraction)
     * can roll back already-overwritten files on a later failure or cancellation.
     */
    fun replaceAtomically(temp: File, dest: File, keepBackup: Boolean = false): File? =
        PathLockPool.withLock(dest.path) {
            ActiveFileTracker.withActive(dest) {
                ActiveFileTracker.withActive(temp) {
                    if (!temp.exists()) {
                        throw FileOperationException(FileOpError.NotFound)
                    }
                    if (dest.exists() && dest.isDirectory != temp.isDirectory) {
                        deleteQuietly(temp)
                        throw FileOperationException(FileOpError.TypeMismatch)
                    }

                    val parent = dest.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
                    syncFile(temp)
                    var backup: File? = null

                    try {
                        if (dest.exists()) {
                            val candidate = File(parent, "${dest.name}.todfiles.${System.nanoTime()}.bak")
                            if (dest.renameTo(candidate)) {
                                backup = candidate
                            }
                        }

                        if (temp.renameTo(dest)) {
                            syncParentDir(dest)
                            if (keepBackup && backup != null && backup.exists()) {
                                return@withActive backup
                            }
                            backup?.let { deleteQuietly(it) }
                            return@withActive null
                        }

                        // If destination still exists and could not be moved aside to backup, never truncate it directly.
                        if (dest.exists()) {
                            throw FileOperationException(FileOpError.IoFailure)
                        }

                        // Fallback copy when rename across mount points/filesystems isn't possible:
                        // always verify full streaming SHA-256 before removing temp.
                        if (temp.isDirectory) {
                            val records = mutableListOf<VerifiedCopyRecord>()
                            SafeMoveEngine.copyTreeWithVerification(
                                src = temp,
                                dest = dest,
                                computeAndVerifyFullSha256 = true,
                                verifiedRecords = records
                            )
                            if (!verifyCopiedTreeFull(temp, dest, records)) {
                                deleteQuietly(dest)
                                throw FileOperationException(FileOpError.IoFailure)
                            }
                            syncParentDir(dest)
                            deleteTreeSafely(temp)
                        } else {
                            val (_, expectedSha) = copyFileWithSha256(temp, dest)
                            if (!verifyFileFullSha256(dest, expectedSha)) {
                                deleteQuietly(dest)
                                throw FileOperationException(FileOpError.IoFailure)
                            }
                            syncParentDir(dest)
                            deleteQuietly(temp)
                        }
                        if (keepBackup && backup != null && backup.exists()) {
                            backup
                        } else {
                            backup?.let { deleteQuietly(it) }
                            null
                        }
                    } catch (t: Throwable) {
                        deleteQuietly(temp)
                        if (backup != null && backup.exists() && !dest.exists()) {
                            backup.renameTo(dest)
                        }
                        throw t
                    }
                }
            }
        }

    /**
     * Restores a previously preserved backup file over [dest] (used by transactional ZIP rollback).
     */
    fun restoreFromBackup(backup: File, dest: File): Boolean =
        PathLockPool.withLock(dest.path) {
            if (!backup.exists()) return@withLock false
            ActiveFileTracker.withActive(dest) {
                if (dest.exists()) deleteQuietly(dest)
                if (backup.renameTo(dest)) {
                    syncFile(dest)
                    true
                } else {
                    false
                }
            }
        }

    /**
     * Metadata snapshot used to detect concurrent modifications of a source file while copying
     * during a destructive move.
     */
    data class FileSnapshot(val size: Long, val lastModified: Long)

    data class VerifiedCopyRecord(
        val source: File,
        val dest: File,
        val snapshot: FileSnapshot,
        val sha256: ByteArray
    )

    /**
     * Streams [src] to [destTemp] while computing the full SHA-256 digest of [src] in a single
     * pass (zero redundant read of [src]). Detects concurrent modification of [src] during the
     * copy and cleans up [destTemp] on any failure or cancellation.
     */
    fun copyFileWithSha256(
        src: File,
        destTemp: File,
        bufferSize: Int = 32 * 1024,
        checkActive: () -> Unit = {}
    ): Pair<FileSnapshot, ByteArray> {
        checkActive()
        if (!src.exists() || !src.isFile) {
            throw FileOperationException(FileOpError.NotFound)
        }
        if (SafePathGuard.isSymlink(src)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        val before = FileSnapshot(src.length(), src.lastModified())
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(bufferSize)
        var bytesWritten = 0L
        try {
            FileInputStream(src).use { input ->
                java.io.BufferedOutputStream(java.io.FileOutputStream(destTemp), bufferSize).use { output ->
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        checkActive()
                        md.update(buf, 0, read)
                        output.write(buf, 0, read)
                        bytesWritten += read
                    }
                    output.flush()
                }
            }
            syncFile(destTemp)
            val after = FileSnapshot(src.length(), src.lastModified())
            if (after != before || bytesWritten != before.size || destTemp.length() != before.size) {
                deleteQuietly(destTemp)
                throw FileOperationException(FileOpError.IoFailure)
            }
            return before to md.digest()
        } catch (t: Throwable) {
            deleteQuietly(destTemp)
            throw t
        }
    }

    /**
     * Streams the entire content of [file] and verifies its full SHA-256 digest matches
     * [expectedSha256]. Used as the mandatory integrity check before deleting originals in
     * destructive cross-volume or fallback copy+delete moves.
     */
    fun verifyFileFullSha256(
        file: File,
        expectedSha256: ByteArray,
        checkActive: () -> Unit = {}
    ): Boolean {
        if (!file.exists() || !file.isFile) return false
        return runCatching {
            sha256File(file, checkActive).contentEquals(expectedSha256)
        }.getOrElse { err ->
            if (err is java.util.concurrent.CancellationException) throw err
            false
        }
    }

    /**
     * Full destructive-move verification for a copied file/directory tree:
     * - Checks every copied record's source snapshot is unchanged (no concurrent modification).
     * - Confirms the destination file exists, matches size, and passes full streaming SHA-256.
     * - For directories, ensures no new files appeared in [src] since copying started.
     */
    fun verifyCopiedTreeFull(
        src: File,
        dest: File,
        records: List<VerifiedCopyRecord>,
        checkActive: () -> Unit = {},
        maxEntries: Int = DEFAULT_MAX_TREE_ENTRIES,
        maxDepth: Int = DEFAULT_MAX_TREE_DEPTH,
        expectedDirRelativePaths: Set<String>? = null
    ): Boolean {
        if (!src.exists() || !dest.exists()) return false
        if (src.isDirectory != dest.isDirectory) return false
        if (SafePathGuard.isSymlink(src) || SafePathGuard.isSymlink(dest)) return false

        if (!src.isDirectory) {
            if (records.size != 1) return false
            val only = records.first()
            val srcCanon = runCatching { src.canonicalPath }.getOrNull() ?: return false
            val destCanon = runCatching { dest.canonicalPath }.getOrNull() ?: return false
            val recSrcCanon = runCatching { only.source.canonicalPath }.getOrNull() ?: return false
            val recDestCanon = runCatching { only.dest.canonicalPath }.getOrNull() ?: return false
            if (srcCanon != recSrcCanon || destCanon != recDestCanon) return false
        }

        for (record in records) {
            checkActive()
            if (!record.source.exists() || !record.source.isFile || SafePathGuard.isSymlink(record.source)) {
                return false
            }
            if (record.source.length() != record.snapshot.size ||
                record.source.lastModified() != record.snapshot.lastModified
            ) {
                return false
            }
            if (!record.dest.exists() || !record.dest.isFile ||
                SafePathGuard.isSymlink(record.dest) ||
                record.dest.length() != record.snapshot.size
            ) {
                return false
            }
            if (!verifyFileFullSha256(record.dest, record.sha256, checkActive)) {
                return false
            }
        }
        if (src.isDirectory) {
            val expectedSrcPaths = records.mapTo(mutableSetOf()) {
                runCatching { it.source.canonicalPath }.getOrDefault(it.source.absolutePath)
            }
            val srcRootCanon = runCatching { src.canonicalPath }.getOrNull() ?: return false
            val visited = mutableSetOf<String>()
            val stack = ArrayDeque<Pair<File, Int>>()
            var seen = 0
            stack.add(src to 0)
            while (stack.isNotEmpty()) {
                checkActive()
                val (cur, depth) = stack.removeFirst()
                if (depth > maxDepth) return false
                val canonical = runCatching { cur.canonicalPath }.getOrNull() ?: return false
                if (!visited.add(canonical)) continue
                val srcRootPrefix = if (srcRootCanon.endsWith(File.separator)) srcRootCanon else srcRootCanon + File.separator
                if (canonical != srcRootCanon && !canonical.startsWith(srcRootPrefix)) return false
                val relDir = if (canonical == srcRootCanon) "" else canonical.removePrefix(srcRootPrefix)
                if (relDir.isNotEmpty()) {
                    val destDir = File(dest, relDir)
                    if (!destDir.exists() || !destDir.isDirectory || SafePathGuard.isSymlink(destDir)) {
                        return false
                    }
                    if (expectedDirRelativePaths != null && relDir !in expectedDirRelativePaths) {
                        return false
                    }
                }
                val children = cur.listFiles() ?: return false
                for (c in children) {
                    checkActive()
                    seen++
                    if (seen > maxEntries) return false
                    if (SafePathGuard.isSymlink(c)) return false
                    if (c.isDirectory) {
                        stack.addLast(c to (depth + 1))
                    } else if (c.isFile) {
                        val cCanon = runCatching { c.canonicalPath }.getOrNull() ?: return false
                        if (cCanon !in expectedSrcPaths) return false
                    } else {
                        return false
                    }
                }
            }
        }
        return true
    }

    /**
     * Non-destructive tree integrity check (must NOT be used as the sole guarantee before
     * deleting original files in destructive moves — use [verifyCopiedTreeFull] instead).
     * - Checks existence, file/directory type, and exact byte length for every entry.
     * - Fails closed (returns false) if traversal exceeds [maxEntries].
     * - When [adaptiveContentCheck] is enabled, computes full SHA-256 for files <= 4 MB and
     *   a fast 3-point 64 KB sampled digest (head/mid/tail) for larger files.
     */
    fun verifyCopiedTree(
        src: File,
        dest: File,
        maxEntries: Int = DEFAULT_MAX_TREE_ENTRIES,
        adaptiveContentCheck: Boolean = true
    ): Boolean {
        if (!src.exists() || !dest.exists()) return false
        if (src.isDirectory != dest.isDirectory) return false
        if (!src.isDirectory) {
            if (dest.length() != src.length()) return false
            if (!adaptiveContentCheck) return true
            return verifyFileContentAdaptive(src, dest)
        }
        var seen = 0
        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<Pair<File, File>>()
        stack.add(src to dest)
        while (stack.isNotEmpty()) {
            val (curSrc, curDest) = stack.removeFirst()
            val canonical = runCatching { curSrc.canonicalPath }.getOrNull() ?: return false
            if (!visited.add(canonical)) continue
            val children = curSrc.listFiles() ?: return false
            for (c in children) {
                seen++
                if (seen > maxEntries) return false
                val targetChild = File(curDest, c.name)
                if (c.isDirectory) {
                    if (SafePathGuard.isSymlink(c)) continue
                    if (!targetChild.exists() || !targetChild.isDirectory) return false
                    stack.addLast(c to targetChild)
                } else if (c.isFile) {
                    if (!targetChild.exists() || !targetChild.isFile) return false
                    if (targetChild.length() != c.length()) return false
                    if (adaptiveContentCheck && !verifyFileContentAdaptive(c, targetChild)) return false
                }
            }
        }
        return true
    }

    private fun verifyFileContentAdaptive(src: File, dest: File): Boolean {
        val len = src.length()
        if (len != dest.length()) return false
        if (len <= 0L) return true
        return runCatching {
            if (len <= FULL_HASH_MAX_BYTES) {
                sha256File(src).contentEquals(sha256File(dest))
            } else {
                sampledDigest(src, len).contentEquals(sampledDigest(dest, len))
            }
        }.getOrDefault(false)
    }

    private fun sha256File(file: File, checkActive: () -> Unit = {}): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        FileInputStream(file).use { input ->
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                checkActive()
                md.update(buf, 0, read)
            }
        }
        return md.digest()
    }

    private fun sampledDigest(file: File, len: Long): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(SAMPLE_CHUNK_BYTES)
        val midOffset = ((len / 2L) - (SAMPLE_CHUNK_BYTES / 2L)).coerceAtLeast(0L)
        val tailOffset = (len - SAMPLE_CHUNK_BYTES).coerceAtLeast(0L)
        RandomAccessFile(file, "r").use { raf ->
            for (offset in listOf(0L, midOffset, tailOffset)) {
                raf.seek(offset)
                val read = raf.read(chunk)
                if (read > 0) md.update(chunk, 0, read)
            }
        }
        return md.digest()
    }

    /**
     * Recovers TodFiles-owned backup artifacts (exact `.todfiles.<digits>.bak` suffix) and cleans
     * stale `.todfiles.tmp` files older than [staleAgeMs].
     * Safety guarantees:
     * - Skips any file or target currently tracked by [ActiveFileTracker].
     * - Skips symlinks and invalid target names.
     * - Never overwrites an existing legitimate file.
     * - When multiple `.todfiles.<digits>.bak` backups exist for a missing file, restores only
     *   the newest timestamp and leaves older ones cleaned only when stale.
     */
    fun recoverOrphanedArtifacts(
        dir: File,
        staleAgeMs: Long = 10L * 60L * 1000L,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        val children = dir.listFiles() ?: return 0
        var touched = 0
        val backupsByOriginal = mutableMapOf<String, MutableList<Pair<Long, File>>>()

        for (file in children) {
            if (!file.isFile && !file.isDirectory) continue
            if (SafePathGuard.isSymlink(file)) continue
            if (ActiveFileTracker.isActive(file)) continue

            val bakMatch = BAK_ARTIFACT_REGEX.matchEntire(file.name)
            if (bakMatch != null) {
                val originalName = bakMatch.groupValues[1]
                val ts = bakMatch.groupValues[2].toLongOrNull() ?: 0L
                if (!SafePathGuard.isValidEntryName(originalName)) continue
                backupsByOriginal.getOrPut(originalName) { mutableListOf() }.add(ts to file)
                continue
            }
            if (TMP_ARTIFACT_REGEX.matches(file.name) && (nowMs - file.lastModified() >= staleAgeMs)) {
                val match = TMP_ARTIFACT_REGEX.matchEntire(file.name)
                val targetName = match?.groupValues?.getOrNull(1)
                val target = if (targetName != null) File(dir, targetName) else null
                if (target != null && ActiveFileTracker.isActive(target)) continue
                deleteQuietly(file)
                touched++
            }
        }

        for ((originalName, list) in backupsByOriginal) {
            val original = File(dir, originalName)
            if (ActiveFileTracker.isActive(original)) continue
            val sorted = list.sortedByDescending { it.first }
            if (!original.exists()) {
                // Only recover when the backup itself is older than staleAgeMs so we don't race live swaps.
                val (newestTs, newestFile) = sorted.first()
                if (nowMs - newestFile.lastModified() >= staleAgeMs && newestTs >= 0L) {
                    if (newestFile.renameTo(original)) touched++
                    sorted.drop(1).forEach { (_, older) ->
                        if (nowMs - older.lastModified() >= staleAgeMs) {
                            deleteQuietly(older)
                            touched++
                        }
                    }
                }
            } else {
                sorted.forEach { (_, stale) ->
                    if (nowMs - stale.lastModified() >= staleAgeMs) {
                        deleteQuietly(stale)
                        touched++
                    }
                }
            }
        }
        return touched
    }

    fun checkFreeSpace(targetDir: File, requiredBytes: Long, safetyReserveBytes: Long = 0L) {
        if (requiredBytes <= 0L && safetyReserveBytes <= 0L) return
        val probe = existingAncestor(targetDir)
        val usable = probe?.usableSpace ?: 0L
        if (usable <= 0L) return
        val totalNeeded = if (Long.MAX_VALUE - requiredBytes < safetyReserveBytes) Long.MAX_VALUE
        else requiredBytes + safetyReserveBytes
        if (totalNeeded > usable) {
            throw FileOperationException(FileOpError.InsufficientSpace)
        }
    }

    fun computeAdaptiveCopyLimit(targetDir: File, safetyReserveBytes: Long = 64L * 1024L * 1024L): Long {
        val probe = existingAncestor(targetDir)
        val usable = probe?.usableSpace ?: 0L
        return if (usable <= 0L) 2L * 1024L * 1024L * 1024L
        else (usable - safetyReserveBytes).coerceAtLeast(16L * 1024L * 1024L)
    }

    fun computeRequiredBytes(
        file: File,
        maxEntries: Int = DEFAULT_MAX_TREE_ENTRIES,
        failOnLimit: Boolean = false
    ): Long {
        if (!file.exists()) return 0L
        if (!file.isDirectory) return file.length().coerceAtLeast(0L)
        var total = 0L
        var seen = 0
        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<File>()
        stack.add(file)
        while (stack.isNotEmpty()) {
            val cur = stack.removeFirst()
            val canonical = runCatching { cur.canonicalPath }.getOrNull() ?: run {
                if (failOnLimit) throw FileOperationException(FileOpError.IoFailure)
                continue
            }
            if (!visited.add(canonical)) continue
            val children = cur.listFiles() ?: run {
                if (failOnLimit) throw FileOperationException(FileOpError.DirectoryNotAccessible)
                continue
            }
            for (c in children) {
                seen++
                if (seen > maxEntries) {
                    if (failOnLimit) throw FileOperationException(FileOpError.IoFailure)
                    return total
                }
                if (c.isDirectory && !SafePathGuard.isSymlink(c)) {
                    stack.addLast(c)
                } else if (c.isFile) {
                    val sz = c.length().coerceAtLeast(0L)
                    total = if (Long.MAX_VALUE - total < sz) Long.MAX_VALUE else total + sz
                }
            }
        }
        return total
    }

    /**
     * Deletes a file or directory bottom-up without following symlinked directories.
     * Returns true only when [file] no longer exists after deletion.
     */
    fun deleteTreeSafely(file: File): Boolean {
        if (!file.exists() && !SafePathGuard.isSymlink(file)) return true
        return runCatching {
            if (!file.isDirectory || SafePathGuard.isSymlink(file)) {
                val ok = file.delete()
                ok && !file.exists()
            } else {
                val children = file.listFiles() ?: return@runCatching false
                var allOk = true
                for (child in children) {
                    if (!deleteTreeSafely(child)) allOk = false
                }
                val selfDeleted = allOk && file.delete()
                selfDeleted && !file.exists()
            }
        }.getOrDefault(false)
    }

    fun deleteQuietly(file: File) {
        runCatching {
            deleteTreeSafely(file)
        }
    }
}
