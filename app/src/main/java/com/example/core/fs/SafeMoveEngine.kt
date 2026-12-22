package com.example.core.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

sealed class VerifiedMoveResult {
    data object FastRenamed : VerifiedMoveResult()
    data object CopiedVerifiedAndDeleted : VerifiedMoveResult()
    data class CopiedVerifiedSourceDeleteFailed(val dest: File) : VerifiedMoveResult()
}

/**
 * Shared pure-JVM engine for verified copy and destructive move operations.
 * Guarantees that destructive copy+delete moves (cross-volume moves, Trash moves, Trash restores,
 * and replaceAtomically directory fallbacks):
 * - Refuse symlinks inside destructive trees rather than silently skipping or following them.
 * - Enforce fail-closed traversal entry and depth limits.
 * - Stream full SHA-256 on every copied file and verify destination temp before atomic swap.
 * - Re-verify source snapshots, destination full SHA-256, and directory structure before delete.
 * - Preserve the verified destination copy if source deletion fails partially or completely.
 */
object SafeMoveEngine {

    private const val DEFAULT_BUFFER_SIZE = 32 * 1024

    fun copyTreeWithVerification(
        src: File,
        dest: File,
        computeAndVerifyFullSha256: Boolean,
        visitedDirs: MutableSet<String> = mutableSetOf(),
        verifiedRecords: MutableList<AtomicFileOps.VerifiedCopyRecord>? = null,
        copiedDirRelativePaths: MutableSet<String>? = null,
        createdFiles: MutableList<File>? = null,
        createdDirs: MutableList<File>? = null,
        overwrittenBackups: MutableList<Pair<File, File>>? = null,
        maxEntries: Int = AtomicFileOps.DEFAULT_MAX_TREE_ENTRIES,
        maxDepth: Int = AtomicFileOps.DEFAULT_MAX_TREE_DEPTH,
        checkActive: () -> Unit = {}
    ) {
        val srcRootCanon = if (src.isDirectory) {
            runCatching { src.canonicalPath }.getOrNull()
                ?: throw FileOperationException(FileOpError.IoFailure)
        } else {
            ""
        }
        val counter = intArrayOf(0)
        copyInternal(
            src = src,
            dest = dest,
            srcRootCanon = srcRootCanon,
            depth = 0,
            entryCounter = counter,
            visitedDirs = visitedDirs,
            computeAndVerifyFullSha256 = computeAndVerifyFullSha256,
            verifiedRecords = verifiedRecords,
            copiedDirRelativePaths = copiedDirRelativePaths,
            createdFiles = createdFiles,
            createdDirs = createdDirs,
            overwrittenBackups = overwrittenBackups,
            maxEntries = maxEntries,
            maxDepth = maxDepth,
            checkActive = checkActive
        )
    }

    private fun copyInternal(
        src: File,
        dest: File,
        srcRootCanon: String,
        depth: Int,
        entryCounter: IntArray,
        visitedDirs: MutableSet<String>,
        computeAndVerifyFullSha256: Boolean,
        verifiedRecords: MutableList<AtomicFileOps.VerifiedCopyRecord>?,
        copiedDirRelativePaths: MutableSet<String>?,
        createdFiles: MutableList<File>?,
        createdDirs: MutableList<File>?,
        overwrittenBackups: MutableList<Pair<File, File>>?,
        maxEntries: Int,
        maxDepth: Int,
        checkActive: () -> Unit
    ) {
        checkActive()
        if (depth > maxDepth) {
            throw FileOperationException(FileOpError.IoFailure)
        }
        if (SafePathGuard.isRestrictedAndroidPath(src.path) ||
            SafePathGuard.isRestrictedAndroidPath(dest.path)
        ) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (SafePathGuard.isSymlink(src)) {
            if (computeAndVerifyFullSha256) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            return
        }

        if (src.isDirectory) {
            val srcCanonical = runCatching { src.canonicalPath }.getOrNull()
                ?: throw FileOperationException(FileOpError.IoFailure)
            if (!visitedDirs.add(srcCanonical)) return

            if (!dest.exists()) {
                createdDirs?.add(dest)
                if (!dest.mkdirs() && !dest.isDirectory) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
            }
            if (copiedDirRelativePaths != null && srcCanonical != srcRootCanon) {
                val rel = srcCanonical.removePrefix(srcRootCanon).trimStart(File.separatorChar)
                if (rel.isNotEmpty()) copiedDirRelativePaths.add(rel)
            }

            val children = src.listFiles()
                ?: throw FileOperationException(FileOpError.DirectoryNotAccessible)
            for (child in children) {
                checkActive()
                entryCounter[0]++
                if (entryCounter[0] > maxEntries) {
                    throw FileOperationException(FileOpError.IoFailure)
                }
                val childDest = File(dest, child.name)
                if (!SafePathGuard.isWithinBase(dest, childDest)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                copyInternal(
                    src = child,
                    dest = childDest,
                    srcRootCanon = srcRootCanon,
                    depth = depth + 1,
                    entryCounter = entryCounter,
                    visitedDirs = visitedDirs,
                    computeAndVerifyFullSha256 = computeAndVerifyFullSha256,
                    verifiedRecords = verifiedRecords,
                    copiedDirRelativePaths = copiedDirRelativePaths,
                    createdFiles = createdFiles,
                    createdDirs = createdDirs,
                    overwrittenBackups = overwrittenBackups,
                    maxEntries = maxEntries,
                    maxDepth = maxDepth,
                    checkActive = checkActive
                )
            }
        } else if (src.isFile) {
            dest.parentFile?.let { parent ->
                if (!parent.exists()) {
                    createdDirs?.add(parent)
                    if (!parent.mkdirs() && !parent.isDirectory) {
                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                    }
                }
            }
            val existedBefore = dest.exists()
            val temp = AtomicFileOps.tempFileFor(dest, uniqueNonce = true)
            try {
                if (computeAndVerifyFullSha256) {
                    val (snapshot, srcSha256) = AtomicFileOps.copyFileWithSha256(
                        src = src,
                        destTemp = temp,
                        bufferSize = DEFAULT_BUFFER_SIZE,
                        checkActive = checkActive
                    )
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
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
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
        } else {
            throw FileOperationException(FileOpError.IoFailure)
        }
    }

    /**
     * Moves [src] to [dest] with full streaming SHA-256 verification before deleting [src].
     *
     * Guarantee matrix:
     * - If copy, verification, concurrency check, or [onVerifiedBeforeDeleteSource] fails or is
     *   cancelled: destination artifacts are rolled back and [src] is preserved untouched.
     * - Once verified and [onVerifiedBeforeDeleteSource] succeeds (commit point): [dest] is NEVER
     *   rolled back even if deleting [src] fails partially or throws; returns
     *   [VerifiedMoveResult.CopiedVerifiedSourceDeleteFailed] so callers keep the verified copy
     *   and report the incomplete source removal.
     */
    fun moveWithFullVerification(
        src: File,
        dest: File,
        size: Long,
        allowSameVolumeRename: Boolean = true,
        requireFreshDest: Boolean = false,
        maxEntries: Int = AtomicFileOps.DEFAULT_MAX_TREE_ENTRIES,
        maxDepth: Int = AtomicFileOps.DEFAULT_MAX_TREE_DEPTH,
        checkActive: () -> Unit = {},
        onVerifiedBeforeDeleteSource: (dest: File, isDirectory: Boolean) -> Unit = { _, _ -> },
        deleteSourceFn: (File) -> Boolean = { AtomicFileOps.deleteTreeSafely(it) }
    ): VerifiedMoveResult {
        checkActive()
        if (!src.exists()) throw FileOperationException(FileOpError.NotFound)
        if (SafePathGuard.isSymlink(src)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (requireFreshDest && dest.exists()) {
            throw FileOperationException(FileOpError.AlreadyExists)
        }

        if (allowSameVolumeRename &&
            AtomicFileOps.isSameVolume(src, dest) &&
            !dest.exists()
        ) {
            val isDir = src.isDirectory
            if (src.renameTo(dest)) {
                AtomicFileOps.syncParentDir(dest)
                AtomicFileOps.syncParentDir(src)
                try {
                    onVerifiedBeforeDeleteSource(dest, isDir)
                } catch (t: Throwable) {
                    // Attempt instant same-volume rollback; if it fails, preserve dest and never delete it.
                    if (dest.exists() && !src.exists() && dest.renameTo(src)) {
                        AtomicFileOps.syncParentDir(src)
                        AtomicFileOps.syncParentDir(dest)
                    }
                    throw t
                }
                return VerifiedMoveResult.FastRenamed
            }
        }

        AtomicFileOps.checkFreeSpace(dest.parentFile ?: dest, size)

        val visitedDirs = mutableSetOf<String>()
        val verifiedRecords = mutableListOf<AtomicFileOps.VerifiedCopyRecord>()
        val copiedDirs = mutableSetOf<String>()
        val createdFiles = mutableListOf<File>()
        val createdDirs = mutableListOf<File>()
        val overwrittenBackups = mutableListOf<Pair<File, File>>()
        var committedDest = false

        try {
            copyTreeWithVerification(
                src = src,
                dest = dest,
                computeAndVerifyFullSha256 = true,
                visitedDirs = visitedDirs,
                verifiedRecords = verifiedRecords,
                copiedDirRelativePaths = copiedDirs,
                createdFiles = createdFiles,
                createdDirs = createdDirs,
                overwrittenBackups = overwrittenBackups,
                maxEntries = maxEntries,
                maxDepth = maxDepth,
                checkActive = checkActive
            )

            val verified = AtomicFileOps.verifyCopiedTreeFull(
                src = src,
                dest = dest,
                records = verifiedRecords,
                checkActive = checkActive,
                maxEntries = maxEntries,
                maxDepth = maxDepth,
                expectedDirRelativePaths = if (src.isDirectory) copiedDirs else null
            )
            if (!verified) {
                throw FileOperationException(FileOpError.IoFailure)
            }

            // Persist any caller metadata (e.g. Trash index write-ahead) before deleting source.
            onVerifiedBeforeDeleteSource(dest, dest.isDirectory)
            overwrittenBackups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
            committedDest = true
        } catch (t: Throwable) {
            if (!committedDest) {
                rollbackDestination(createdFiles, overwrittenBackups, createdDirs)
            }
            throw t
        }

        // Post-commit phase: NEVER delete the verified destination copy on source removal errors.
        val removed = runCatching { deleteSourceFn(src) }.getOrDefault(false)
        AtomicFileOps.syncParentDir(src)
        return if (removed) {
            VerifiedMoveResult.CopiedVerifiedAndDeleted
        } else {
            VerifiedMoveResult.CopiedVerifiedSourceDeleteFailed(dest)
        }
    }

    fun rollbackDestination(
        createdFiles: List<File>,
        overwrittenBackups: List<Pair<File, File>>,
        createdDirs: List<File>
    ) {
        createdFiles.asReversed().forEach { AtomicFileOps.deleteQuietly(it) }
        overwrittenBackups.asReversed().forEach { (orig, bak) ->
            AtomicFileOps.restoreFromBackup(bak, orig)
        }
        createdDirs.asReversed().forEach { dir ->
            if (dir.isDirectory && dir.list().isNullOrEmpty()) {
                AtomicFileOps.deleteQuietly(dir)
            }
        }
    }
}
