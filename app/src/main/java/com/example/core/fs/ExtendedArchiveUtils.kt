package com.example.core.fs

import com.github.junrar.Archive
import com.github.junrar.ArchiveOptions
import com.github.junrar.exception.CrcErrorException
import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarEncryptedException
import com.github.junrar.rarfile.FileHeader
import com.github.junrar.rarfile.HostSystem
import com.github.junrar.rarfile.rar5.Rar5HostOS
import com.github.junrar.rarfile.rar5.Rar5RedirType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.MemoryLimitException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

class ArchivePasswordRequiredException(message: String = "Archive requires a password") : Exception(message)
class ArchiveWrongPasswordException(message: String = "Incorrect archive password") : Exception(message)

enum class ExtendedTarCompression {
    BZIP2,
    XZ
}

/**
 * Pure-Java archive engine covering 7z (Commons Compress 1.28.0, Apache-2.0), BZIP2 / XZ
 * (Commons Compress + XZ for Java 1.13, 0BSD), TAR.BZ2 / TAR.XZ, and RAR4/RAR5/v7 extraction
 * (Junrar 8.1.2, UnRAR License — extraction only, never creates RAR).
 *
 * Security invariants:
 * - Adaptive memory limits derived from JVM maxMemory() (no unbounded dictionary allocations).
 * - Entry count, depth, expansion ratio, and total byte caps against decompression bombs.
 * - Rejects symlinks, hard links, path traversal (Zip-Slip), duplicates, and Android/data|obb.
 * - Passwords passed as CharArray and explicitly cleared in finally blocks (never persisted/logged).
 * - Zero native libraries, NDK, JNI, or libarchive.
 */
object ExtendedArchiveUtils {
    private const val IO_BUFFER_SIZE = 32 * 1024
    private const val MAX_ENTRIES = 50_000
    private const val MAX_DEPTH = 32
    private const val MAX_EXPANSION_RATIO = 200L
    private const val RESERVE_BYTES = 64L * 1024L * 1024L

    private fun computeAdaptiveMemoryLimitKiB(): Int {
        val maxMb = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).toInt()
        return ((maxMb / 4).coerceIn(16, 128)) * 1024
    }

    private fun computeMaxTotalExtractBytes(destDir: File, archiveSize: Long): Long {
        val free = runCatching { destDir.usableSpace }.getOrDefault(0L)
        val bySpace = (free - RESERVE_BYTES).coerceAtLeast(32L * 1024L * 1024L)
        val byRatio = (archiveSize.coerceAtLeast(1024L) * MAX_EXPANSION_RATIO).coerceAtMost(8L * 1024L * 1024L * 1024L)
        return minOf(bySpace, byRatio)
    }

    private fun normalizeSafeRelative(rawName: String): String? {
        val unified = rawName.replace('\\', '/')
        if (unified.isEmpty() || unified.startsWith('/') || unified.contains('\u0000')) return null
        val segments = unified.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.size > MAX_DEPTH) return null
        if (segments.any { it == "." || it == ".." || it.contains(':') }) return null
        val rel = segments.joinToString("/")
        if (SafePathGuard.isRestrictedAndroidPath(rel)) return null
        return rel
    }

    private fun isUnsafeRarLink(fh: FileHeader): Boolean {
        val redir = fh.redirection
        if (redir != null && redir.type != null && redir.type != Rar5RedirType.NONE) {
            return true
        }
        val isUnixMode = fh.hostOS == HostSystem.unix || fh.rar5HostOS == Rar5HostOS.UNIX
        return isUnixMode && (fh.fileAttr and 0xF000) == 0xA000
    }

    private fun buildRarOptions(password: CharArray?): ArchiveOptions {
        val maxDictBytes = computeAdaptiveMemoryLimitKiB().toLong() * 1024L
        val builder = ArchiveOptions.builder().maxDictionarySize(maxDictBytes)
        if (password != null && password.isNotEmpty()) {
            builder.password(password)
        }
        return builder.build()
    }

    // =========================================================================
    // 7z — List, Extract, Single-to-Temp, Create (Commons Compress 1.28.0)
    // =========================================================================

    suspend fun list7z(
        file: File,
        password: CharArray? = null
    ): Result<List<ZipEntryItem>> = withContext(Dispatchers.IO) {
        val pwCopy = password?.copyOf()
        try {
            runCatching {
                val memLimitKiB = computeAdaptiveMemoryLimitKiB()
                val items = mutableListOf<ZipEntryItem>()
                val builder = SevenZFile.builder()
                    .setFile(file)
                    .setMaxMemoryLimitKiB(memLimitKiB)
                if (pwCopy != null && pwCopy.isNotEmpty()) {
                    builder.setPassword(pwCopy)
                }
                builder.get().use { sz ->
                    var entry: SevenZArchiveEntry? = sz.nextEntry
                    while (entry != null && items.size < MAX_ENTRIES) {
                        val rel = normalizeSafeRelative(entry.name.orEmpty())
                        if (rel != null) {
                            items.add(
                                ZipEntryItem(
                                    name = rel,
                                    isDirectory = entry.isDirectory,
                                    size = entry.size.coerceAtLeast(0L),
                                    compressedSize = 0L,
                                    lastModified = runCatching {
                                        if (entry.hasLastModifiedDate) entry.lastModifiedDate.time else 0L
                                    }.getOrDefault(0L)
                                )
                            )
                        }
                        entry = sz.nextEntry
                    }
                }
                items
            }.recoverCatching { throw mapArchiveThrowable(it, hadPassword = pwCopy != null && pwCopy.isNotEmpty()) }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    suspend fun extract7z(
        file: File,
        destinationDir: File,
        selectedPaths: Set<String> = emptySet(),
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        password: CharArray? = null,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        val pwCopy = password?.copyOf()
        try {
            runCatching {
                if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                if (!destinationDir.exists() && !destinationDir.mkdirs()) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
                val memLimitKiB = computeAdaptiveMemoryLimitKiB()
                val maxTotal = computeMaxTotalExtractBytes(destinationDir, file.length())
                val seenPaths = HashSet<String>()
                val builder = SevenZFile.builder()
                    .setFile(file)
                    .setMaxMemoryLimitKiB(memLimitKiB)
                if (pwCopy != null && pwCopy.isNotEmpty()) {
                    builder.setPassword(pwCopy)
                }
                var extractedCount = 0
                var totalBytesWritten = 0L
                val buf = ByteArray(IO_BUFFER_SIZE)
                builder.get().use { sz ->
                    var entry: SevenZArchiveEntry? = sz.nextEntry
                    while (entry != null) {
                        checkActive()
                        if (extractedCount >= MAX_ENTRIES) break
                        val rel = normalizeSafeRelative(entry.name.orEmpty())
                        val matchesSelection = selectedPaths.isEmpty() || (rel != null && selectedPaths.any { sel ->
                            val normSel = sel.trimEnd('/')
                            rel == normSel || rel.startsWith("$normSel/")
                        })
                        if (rel == null || !matchesSelection) {
                            entry = sz.nextEntry
                            continue
                        }
                        if (!seenPaths.add(rel.lowercase(Locale.ROOT))) {
                            entry = sz.nextEntry
                            continue
                        }
                        val targetRaw = SafePathGuard.resolveZipEntry(destinationDir, rel).getOrThrow()
                        if (entry.isDirectory) {
                            targetRaw.mkdirs()
                        } else {
                            targetRaw.parentFile?.mkdirs()
                            val target = when {
                                !targetRaw.exists() -> targetRaw
                                conflictAction == ConflictAction.SKIP -> {
                                    entry = sz.nextEntry
                                    continue
                                }
                                conflictAction == ConflictAction.OVERWRITE -> targetRaw
                                else -> FileConflictResolver.uniqueSibling(targetRaw)
                            }
                            val tmp = AtomicFileOps.tempFileFor(target)
                            try {
                                BufferedOutputStream(FileOutputStream(tmp), IO_BUFFER_SIZE).use { out ->
                                    while (true) {
                                        checkActive()
                                        val r = sz.read(buf)
                                        if (r <= 0) break
                                        totalBytesWritten += r
                                        if (totalBytesWritten > maxTotal) {
                                            throw FileOperationException(FileOpError.FileTooLarge)
                                        }
                                        out.write(buf, 0, r)
                                    }
                                    out.flush()
                                }
                                AtomicFileOps.replaceAtomically(tmp, target)
                                extractedCount++
                                onProgress(ZipProgressState(extractedCount, 0, totalBytesWritten, 0L, rel))
                            } catch (t: Throwable) {
                                AtomicFileOps.deleteQuietly(tmp)
                                throw t
                            }
                        }
                        entry = sz.nextEntry
                    }
                }
                extractedCount
            }.recoverCatching { throw mapArchiveThrowable(it, hadPassword = pwCopy != null && pwCopy.isNotEmpty()) }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    suspend fun extractSingle7zToTemp(
        file: File,
        entryName: String,
        targetTempFile: File,
        password: CharArray? = null,
        checkActive: () -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val pwCopy = password?.copyOf()
        try {
            runCatching {
                val targetRel = normalizeSafeRelative(entryName)
                    ?: throw FileOperationException(FileOpError.InvalidName)
                val builder = SevenZFile.builder()
                    .setFile(file)
                    .setMaxMemoryLimitKiB(computeAdaptiveMemoryLimitKiB())
                if (pwCopy != null && pwCopy.isNotEmpty()) builder.setPassword(pwCopy)
                val buf = ByteArray(IO_BUFFER_SIZE)
                val maxTotal = computeMaxTotalExtractBytes(targetTempFile.parentFile ?: file.parentFile!!, file.length())
                var written = 0L
                var found = false
                builder.get().use { sz ->
                    var entry = sz.nextEntry
                    while (entry != null) {
                        checkActive()
                        if (!entry.isDirectory && normalizeSafeRelative(entry.name.orEmpty()) == targetRel) {
                            BufferedOutputStream(FileOutputStream(targetTempFile), IO_BUFFER_SIZE).use { out ->
                                while (true) {
                                    checkActive()
                                    val r = sz.read(buf)
                                    if (r <= 0) break
                                    written += r
                                    if (written > maxTotal) {
                                        throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                    }
                                    out.write(buf, 0, r)
                                }
                                out.flush()
                            }
                            found = true
                            break
                        }
                        entry = sz.nextEntry
                    }
                }
                if (!found) throw FileOperationException(FileOpError.NotFound)
                targetTempFile
            }.recoverCatching { throw mapArchiveThrowable(it, hadPassword = pwCopy != null && pwCopy.isNotEmpty()) }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    suspend fun compress7z(
        sources: List<File>,
        outputArchive: File,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (SafePathGuard.isRestrictedAndroidPath(outputArchive.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            val parent = outputArchive.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
            if (!parent.exists() && !parent.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            val tmp = AtomicFileOps.tempFileFor(outputArchive)
            val buf = ByteArray(IO_BUFFER_SIZE)
            var count = 0
            var bytes = 0L
            try {
                SevenZOutputFile(tmp).use { out ->
                    fun addRec(f: File, relPath: String, depth: Int) {
                        checkActive()
                        if (count >= MAX_ENTRIES || depth > MAX_DEPTH || SafePathGuard.isSymlink(f) || SafePathGuard.isRestrictedAndroidPath(f.path)) return
                        val safeRel = normalizeSafeRelative(relPath) ?: return
                        if (f.isDirectory) {
                            val dirEntry = out.createArchiveEntry(f, "$safeRel/")
                            out.putArchiveEntry(dirEntry)
                            out.closeArchiveEntry()
                            f.listFiles().orEmpty().forEach { child ->
                                addRec(child, "$safeRel/${child.name}", depth + 1)
                            }
                        } else if (f.isFile) {
                            val fileEntry = out.createArchiveEntry(f, safeRel)
                            out.putArchiveEntry(fileEntry)
                            BufferedInputStream(FileInputStream(f), IO_BUFFER_SIZE).use { input ->
                                while (true) {
                                    checkActive()
                                    val r = input.read(buf)
                                    if (r <= 0) break
                                    out.write(buf, 0, r)
                                    bytes += r
                                }
                            }
                            out.closeArchiveEntry()
                            count++
                            onProgress(ZipProgressState(count, 0, bytes, 0L, safeRel))
                        }
                    }
                    sources.forEach { src ->
                        if (src.exists()) addRec(src, src.name, 0)
                    }
                    out.finish()
                }
                checkActive()
                AtomicFileOps.replaceAtomically(tmp, outputArchive)
                outputArchive
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tmp)
                throw t
            }
        }
    }

    // =========================================================================
    // RAR4 / RAR5 — List, Extract, Single-to-Temp (Junrar 8.1.2, Pure Java)
    // =========================================================================

    suspend fun listRar(
        file: File,
        password: CharArray? = null
    ): Result<List<ZipEntryItem>> = withContext(Dispatchers.IO) {
        val pwCopy = password?.copyOf()
        try {
            runCatching {
                val options = buildRarOptions(pwCopy)
                val items = mutableListOf<ZipEntryItem>()
                Archive(file, options).use { arc ->
                    if (arc.isEncrypted && (pwCopy == null || pwCopy.isEmpty())) {
                        throw ArchivePasswordRequiredException()
                    }
                    var fh: FileHeader? = arc.nextFileHeader()
                    while (fh != null && items.size < MAX_ENTRIES) {
                        if (fh.isEncrypted && (pwCopy == null || pwCopy.isEmpty())) {
                            throw ArchivePasswordRequiredException()
                        }
                        val rawName = fh.fileName.orEmpty()
                        val rel = normalizeSafeRelative(rawName)
                        if (rel != null && !isUnsafeRarLink(fh)) {
                            items.add(
                                ZipEntryItem(
                                    name = rel,
                                    isDirectory = fh.isDirectory,
                                    size = fh.fullUnpackSize.coerceAtLeast(0L),
                                    compressedSize = fh.fullPackSize.coerceAtLeast(0L),
                                    lastModified = fh.mTime?.time ?: 0L
                                )
                            )
                        }
                        fh = arc.nextFileHeader()
                    }
                }
                items
            }.recoverCatching { throw mapArchiveThrowable(it, hadPassword = pwCopy != null && pwCopy.isNotEmpty()) }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    suspend fun extractRar(
        file: File,
        destinationDir: File,
        selectedPaths: Set<String> = emptySet(),
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        password: CharArray? = null,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        val pwCopy = password?.copyOf()
        try {
            runCatching {
                if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                if (!destinationDir.exists() && !destinationDir.mkdirs()) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
                val maxTotal = computeMaxTotalExtractBytes(destinationDir, file.length())
                val options = buildRarOptions(pwCopy)
                var count = 0
                var written = 0L
                val seen = HashSet<String>()
                val buf = ByteArray(IO_BUFFER_SIZE)
                Archive(file, options).use { arc ->
                    if (arc.isEncrypted && (pwCopy == null || pwCopy.isEmpty())) {
                        throw ArchivePasswordRequiredException()
                    }
                    var fh: FileHeader? = arc.nextFileHeader()
                    while (fh != null) {
                        checkActive()
                        if (count >= MAX_ENTRIES) break
                        if (isUnsafeRarLink(fh)) {
                            fh = arc.nextFileHeader()
                            continue
                        }
                        if (fh.isEncrypted && (pwCopy == null || pwCopy.isEmpty())) {
                            throw ArchivePasswordRequiredException()
                        }
                        val rel = normalizeSafeRelative(fh.fileName.orEmpty())
                        val matches = selectedPaths.isEmpty() || (rel != null && selectedPaths.any { sel ->
                            val norm = sel.trimEnd('/')
                            rel == norm || rel.startsWith("$norm/")
                        })
                        if (rel == null || !matches || !seen.add(rel.lowercase(Locale.ROOT))) {
                            fh = arc.nextFileHeader()
                            continue
                        }
                        val targetRaw = SafePathGuard.resolveZipEntry(destinationDir, rel).getOrThrow()
                        if (fh.isDirectory) {
                            targetRaw.mkdirs()
                        } else {
                            targetRaw.parentFile?.mkdirs()
                            val target = when {
                                !targetRaw.exists() -> targetRaw
                                conflictAction == ConflictAction.SKIP -> {
                                    fh = arc.nextFileHeader()
                                    continue
                                }
                                conflictAction == ConflictAction.OVERWRITE -> targetRaw
                                else -> FileConflictResolver.uniqueSibling(targetRaw)
                            }
                            val tmp = AtomicFileOps.tempFileFor(target)
                            try {
                                arc.getInputStream(fh).use { input ->
                                    BufferedOutputStream(FileOutputStream(tmp), IO_BUFFER_SIZE).use { out ->
                                        while (true) {
                                            checkActive()
                                            val r = input.read(buf)
                                            if (r <= 0) break
                                            written += r
                                            if (written > maxTotal) throw FileOperationException(FileOpError.FileTooLarge)
                                            out.write(buf, 0, r)
                                        }
                                        out.flush()
                                    }
                                }
                                AtomicFileOps.replaceAtomically(tmp, target)
                                count++
                                onProgress(ZipProgressState(count, 0, written, 0L, rel))
                            } catch (t: Throwable) {
                                AtomicFileOps.deleteQuietly(tmp)
                                throw t
                            }
                        }
                        fh = arc.nextFileHeader()
                    }
                }
                count
            }.recoverCatching { throw mapArchiveThrowable(it, hadPassword = pwCopy != null && pwCopy.isNotEmpty()) }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    suspend fun extractSingleRarToTemp(
        file: File,
        entryName: String,
        targetTempFile: File,
        password: CharArray? = null,
        checkActive: () -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val pwCopy = password?.copyOf()
        try {
            runCatching {
                val targetRel = normalizeSafeRelative(entryName)
                    ?: throw FileOperationException(FileOpError.InvalidName)
                val options = buildRarOptions(pwCopy)
                var found = false
                val maxTotal = computeMaxTotalExtractBytes(targetTempFile.parentFile ?: file.parentFile!!, file.length())
                var written = 0L
                val buf = ByteArray(IO_BUFFER_SIZE)
                Archive(file, options).use { arc ->
                    var fh: FileHeader? = arc.nextFileHeader()
                    while (fh != null) {
                        checkActive()
                        if (!fh.isDirectory && !isUnsafeRarLink(fh) && normalizeSafeRelative(fh.fileName.orEmpty()) == targetRel) {
                            arc.getInputStream(fh).use { input ->
                                BufferedOutputStream(FileOutputStream(targetTempFile), IO_BUFFER_SIZE).use { out ->
                                    while (true) {
                                        checkActive()
                                        val r = input.read(buf)
                                        if (r <= 0) break
                                        written += r
                                        if (written > maxTotal) {
                                            throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                        }
                                        out.write(buf, 0, r)
                                    }
                                    out.flush()
                                }
                            }
                            found = true
                            break
                        }
                        fh = arc.nextFileHeader()
                    }
                }
                if (!found) throw FileOperationException(FileOpError.NotFound)
                targetTempFile
            }.recoverCatching { throw mapArchiveThrowable(it, hadPassword = pwCopy != null && pwCopy.isNotEmpty()) }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    // =========================================================================
    // BZIP2 / XZ Single-Stream Extract & TAR.BZ2 / TAR.XZ Bridge
    // =========================================================================

    suspend fun extractCompressedStream(
        archiveFile: File,
        destinationDir: File,
        compression: ExtendedTarCompression,
        checkActive: () -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (!destinationDir.exists() && !destinationDir.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            val lower = archiveFile.name.lowercase(Locale.ROOT)
            val baseName = when (compression) {
                ExtendedTarCompression.BZIP2 -> lower.removeSuffix(".bz2").let {
                    archiveFile.name.take(it.length).ifBlank { "output.bin" }
                }
                ExtendedTarCompression.XZ -> lower.removeSuffix(".xz").let {
                    archiveFile.name.take(it.length).ifBlank { "output.bin" }
                }
            }
            val intended = SafePathGuard.resolveSafeChild(destinationDir, baseName).getOrThrow()
            val target = FileConflictResolver.uniqueSibling(intended)
            val tmp = AtomicFileOps.tempFileFor(target)
            val maxTotal = computeMaxTotalExtractBytes(destinationDir, archiveFile.length())
            val buf = ByteArray(IO_BUFFER_SIZE)
            var written = 0L
            try {
                openDecompressor(FileInputStream(archiveFile), compression).use { input ->
                    BufferedOutputStream(FileOutputStream(tmp), IO_BUFFER_SIZE).use { out ->
                        while (true) {
                            checkActive()
                            val r = input.read(buf)
                            if (r <= 0) break
                            written += r
                            if (written > maxTotal) throw FileOperationException(FileOpError.FileTooLarge)
                            out.write(buf, 0, r)
                        }
                        out.flush()
                    }
                }
                AtomicFileOps.replaceAtomically(tmp, target)
                target
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tmp)
                throw t
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun listCompressedTar(
        archiveFile: File,
        compression: ExtendedTarCompression,
        tempCacheDir: File? = null,
        checkActive: () -> Unit = {}
    ): Result<List<ZipEntryItem>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!archiveFile.exists() || !archiveFile.isFile) {
                throw FileOperationException(FileOpError.NotFound)
            }
            ActiveFileTracker.withActive(archiveFile) {
                openDecompressor(FileInputStream(archiveFile), compression).use { input ->
                    TarUtils.listEntriesFromStream(input, MAX_ENTRIES, checkActive).getOrThrow()
                }
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun extractCompressedTar(
        archiveFile: File,
        compression: ExtendedTarCompression,
        destinationDir: File,
        tempCacheDir: File? = null,
        selectedPaths: Set<String> = emptySet(),
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (!archiveFile.exists() || !archiveFile.isFile) {
                throw FileOperationException(FileOpError.NotFound)
            }
            val maxTotal = computeMaxTotalExtractBytes(destinationDir, archiveFile.length())
            val baseLimits = ZipUtils.computeAdaptiveLimits(destinationDir)
            val effectiveLimits = baseLimits.copy(maxTotalBytes = minOf(baseLimits.maxTotalBytes, maxTotal))
            ActiveFileTracker.withActive(archiveFile) {
                openDecompressor(FileInputStream(archiveFile), compression).use { input ->
                    TarUtils.extractEntriesFromStream(
                        inputStream = input,
                        selectedPaths = selectedPaths,
                        destinationDir = destinationDir,
                        conflictAction = conflictAction,
                        onProgress = onProgress,
                        checkActive = checkActive,
                        limits = effectiveLimits
                    ).getOrThrow()
                }
            }
        }
    }

    suspend fun extractSingleCompressedTarToTemp(
        archiveFile: File,
        compression: ExtendedTarCompression,
        entryName: String,
        targetTempFile: File,
        checkActive: () -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!archiveFile.exists() || !archiveFile.isFile) {
                throw FileOperationException(FileOpError.NotFound)
            }
            val maxTotal = computeMaxTotalExtractBytes(targetTempFile.parentFile ?: archiveFile.parentFile!!, archiveFile.length())
            val baseLimits = ZipUtils.computeAdaptiveLimits(targetTempFile.parentFile ?: targetTempFile)
            val effectiveLimits = baseLimits.copy(maxEntryBytes = minOf(baseLimits.maxEntryBytes, maxTotal))
            ActiveFileTracker.withActive(archiveFile) {
                openDecompressor(FileInputStream(archiveFile), compression).use { input ->
                    TarUtils.extractSingleFromStream(
                        inputStream = input,
                        entryName = entryName,
                        targetTempFile = targetTempFile,
                        checkActive = checkActive,
                        limits = effectiveLimits
                    ).getOrThrow()
                }
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun compressTarWith(
        sources: List<File>,
        outputArchive: File,
        compression: ExtendedTarCompression,
        tempCacheDir: File? = null,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val parent = outputArchive.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
            if (SafePathGuard.isRestrictedAndroidPath(outputArchive.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (!parent.exists() && !parent.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            if (!SafePathGuard.isValidEntryName(outputArchive.name)) {
                throw FileOperationException(FileOpError.InvalidName)
            }
            val estimatedBytes = sources.sumOf { AtomicFileOps.computeRequiredBytes(it) }
            AtomicFileOps.checkFreeSpace(parent, (estimatedBytes / 2L).coerceAtLeast(1024L))

            val outputCanon = runCatching { outputArchive.canonicalPath }.getOrDefault(outputArchive.absolutePath)
            val tmpOut = AtomicFileOps.tempFileFor(outputArchive)
            val tmpCanon = runCatching { tmpOut.canonicalPath }.getOrDefault(tmpOut.absolutePath)
            try {
                openCompressor(BufferedOutputStream(FileOutputStream(tmpOut), IO_BUFFER_SIZE), compression).use { compOut ->
                    TarUtils.compressToStream(
                        sources = sources,
                        tarOut = compOut,
                        excludedCanonicalPaths = setOf(outputCanon, tmpCanon),
                        estimatedTotalBytes = estimatedBytes,
                        onByteProgress = onProgress,
                        checkActive = checkActive
                    )
                }
                checkActive()
                AtomicFileOps.replaceAtomically(tmpOut, outputArchive)
                outputArchive
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tmpOut)
                throw t
            }
        }
    }

    private fun openDecompressor(raw: InputStream, compression: ExtendedTarCompression): InputStream {
        val buffered = BufferedInputStream(raw, IO_BUFFER_SIZE)
        val memLimitKiB = computeAdaptiveMemoryLimitKiB()
        return when (compression) {
            ExtendedTarCompression.BZIP2 -> BZip2CompressorInputStream(buffered)
            ExtendedTarCompression.XZ -> XZCompressorInputStream(buffered, false, memLimitKiB)
        }
    }

    private fun openCompressor(out: BufferedOutputStream, compression: ExtendedTarCompression) = when (compression) {
        ExtendedTarCompression.BZIP2 -> BZip2CompressorOutputStream(out)
        ExtendedTarCompression.XZ -> XZCompressorOutputStream(out)
    }

    private fun mapArchiveThrowable(t: Throwable, hadPassword: Boolean): Throwable = when (t) {
        is ArchivePasswordRequiredException, is ArchiveWrongPasswordException -> t
        is PasswordRequiredException -> ArchivePasswordRequiredException()
        is UnsupportedRarEncryptedException -> ArchivePasswordRequiredException()
        is CrcErrorException -> if (hadPassword) ArchiveWrongPasswordException() else t
        is MemoryLimitException -> FileOperationException(FileOpError.FileTooLarge)
        is RarException -> {
            val msg = t.message.orEmpty().lowercase(Locale.ROOT)
            when {
                "password" in msg || "encrypt" in msg || "wrong" in msg ->
                    if (hadPassword) ArchiveWrongPasswordException() else ArchivePasswordRequiredException()
                else -> t
            }
        }
        else -> {
            val msg = t.message.orEmpty().lowercase(Locale.ROOT)
            if (hadPassword && ("corrupt" in msg || "bad" in msg || "crc" in msg || "password" in msg)) {
                ArchiveWrongPasswordException()
            } else {
                t
            }
        }
    }
}
