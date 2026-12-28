package com.example.core.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ZipEntryItem(
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val compressedSize: Long,
    val lastModified: Long
)

data class ZipLimits(
    val maxTotalBytes: Long,
    val maxEntryBytes: Long,
    val maxEntries: Int = 50_000,
    val maxEntryDepth: Int = 32,
    val maxCompressionRatio: Double = 200.0,
    val ratioCheckMinBytes: Long = 16L * 1024L * 1024L
)

object ZipUtils {

    private const val BUFFER_SIZE = 16 * 1024
    private const val SAFETY_RESERVE_BYTES = 64L * 1024L * 1024L // keep 64 MB free headroom
    private const val DEFAULT_MAX_TOTAL_BYTES = 4L * 1024L * 1024L * 1024L // fallback if usableSpace unavailable
    private const val HARD_CAP_TOTAL_BYTES = 16L * 1024L * 1024L * 1024L // 16 GB upper ceiling for legitimate archives
    private const val HARD_CAP_ENTRY_BYTES = 8L * 1024L * 1024L * 1024L // 8 GB per-entry ceiling
    private const val MAX_ENTRIES = 50_000
    private const val MAX_ENTRY_DEPTH = 32
    private const val RATIO_CHECK_MIN_BYTES = 16L * 1024L * 1024L // avoid false positives on small text/JSON
    private const val MAX_COMPRESSION_RATIO = 200.0

    /**
     * Computes safe streaming extraction limits adapted to available filesystem space while
     * maintaining zip-bomb, depth, entry-count, and ratio protections.
     */
    fun computeAdaptiveLimits(destinationDir: File): ZipLimits {
        var probe: File? = destinationDir
        while (probe != null && !probe.exists()) probe = probe.parentFile
        val usable = probe?.usableSpace ?: 0L
        val maxTotal = if (usable <= 0L) {
            DEFAULT_MAX_TOTAL_BYTES
        } else {
            (usable - SAFETY_RESERVE_BYTES)
                .coerceAtLeast(16L * 1024L * 1024L)
                .coerceAtMost(HARD_CAP_TOTAL_BYTES)
        }
        val maxEntry = maxTotal.coerceAtMost(HARD_CAP_ENTRY_BYTES)
        return ZipLimits(
            maxTotalBytes = maxTotal,
            maxEntryBytes = maxEntry,
            maxEntries = MAX_ENTRIES,
            maxEntryDepth = MAX_ENTRY_DEPTH,
            maxCompressionRatio = MAX_COMPRESSION_RATIO,
            ratioCheckMinBytes = RATIO_CHECK_MIN_BYTES
        )
    }

    private fun mapAesException(t: Throwable): Throwable = when (t) {
        is AesZipCodec.PasswordRequiredException -> ArchivePasswordRequiredException(t.message ?: "Archive requires a password")
        is AesZipCodec.WrongPasswordException -> ArchiveWrongPasswordException(t.message ?: "Incorrect archive password")
        is AesZipCodec.UnsafeArchiveException -> FileOperationException(FileOpError.ArchiveUnsafe, t)
        is AesZipCodec.LimitExceededException -> FileOperationException(FileOpError.ArchiveLimitExceeded, t)
        else -> t
    }

    fun listEntries(archiveFile: File): Result<List<ZipEntryItem>> {
        return runCatching {
            if (!archiveFile.exists()) throw FileOperationException(FileOpError.NotFound)
            if (AesZipCodec.hasEncryptedEntries(archiveFile)) {
                return@runCatching try {
                    AesZipCodec.listEntries(archiveFile, MAX_ENTRIES).map { m ->
                        ZipEntryItem(
                            name = m.name,
                            isDirectory = m.isDirectory,
                            size = m.uncompressedSize,
                            compressedSize = m.compressedSize,
                            lastModified = m.lastModifiedMs
                        )
                    }
                } catch (t: Throwable) {
                    throw mapAesException(t)
                }
            }
            try {
                ZipFile(archiveFile).use { zip ->
                    val list = mutableListOf<ZipEntryItem>()
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        if (list.size >= MAX_ENTRIES) {
                            throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                        }
                        val e = entries.nextElement()
                        list.add(
                            ZipEntryItem(
                                name = e.name,
                                isDirectory = e.isDirectory,
                                size = e.size.coerceAtLeast(0L),
                                compressedSize = e.compressedSize.coerceAtLeast(0L),
                                lastModified = e.time.coerceAtLeast(0L)
                            )
                        )
                    }
                    list.sortedWith(compareBy<ZipEntryItem> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                }
            } catch (_: Throwable) {
                AesZipCodec.listEntries(archiveFile, MAX_ENTRIES).map { m ->
                    ZipEntryItem(
                        name = m.name,
                        isDirectory = m.isDirectory,
                        size = m.uncompressedSize,
                        compressedSize = m.compressedSize,
                        lastModified = m.lastModifiedMs
                    )
                }
            }
        }
    }

    /**
     * Safely extracts a ZIP archive using a pre-flight validation pass (Zip-Slip, depth,
     * restricted Android paths, entry count), real streaming limits (per-entry size, total size,
     * compression ratio), symlink checks, cancellation, free-space checks, and rollback of only
     * newly created artifacts so pre-existing files remain untouched on error/cancellation.
     */
    fun extract(
        archiveFile: File,
        destinationDir: File,
        onProgress: (extractedCount: Int, currentName: String) -> Unit = { _, _ -> },
        checkActive: () -> Unit = {},
        limits: ZipLimits = computeAdaptiveLimits(destinationDir),
        maxTotalBytes: Long = limits.maxTotalBytes,
        maxEntryBytes: Long = limits.maxEntryBytes,
        maxEntries: Int = limits.maxEntries,
        maxCompressionRatio: Double = limits.maxCompressionRatio,
        ratioCheckMinBytes: Long = limits.ratioCheckMinBytes
    ): Result<Int> {
        return runCatching {
            if (!archiveFile.exists()) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (!destinationDir.exists() && !destinationDir.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }

            val createdFiles = mutableListOf<File>()
            val createdDirs = mutableListOf<File>()
            val overwrittenBackups = mutableListOf<Pair<File, File>>() // (dest, backup)
            var totalBytes = 0L
            var extracted = 0
            val buffer = ByteArray(BUFFER_SIZE)

            ActiveFileTracker.withActive(archiveFile) {
                try {
                    ZipFile(archiveFile).use { zip ->
                        // Pass 1: validate entry count, duplicates, path safety, and nesting depth before touching disk.
                        var inspectedCount = 0
                        val seenNames = HashSet<String>()
                        val preflight = zip.entries()
                        while (preflight.hasMoreElements()) {
                            checkActive()
                            inspectedCount++
                            if (inspectedCount > maxEntries) {
                                throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                            }
                            val entry = preflight.nextElement()
                            val normKey = entry.name.replace('\\', '/').trimEnd('/')
                            if (normKey.isNotEmpty() && !seenNames.add(normKey)) {
                                throw FileOperationException(FileOpError.ArchiveUnsafe)
                            }
                            val depth = entry.name.replace('\\', '/').split('/').count { it.isNotEmpty() }
                            if (depth > limits.maxEntryDepth) {
                                throw FileOperationException(FileOpError.ArchiveUnsafe)
                            }
                            SafePathGuard.resolveZipEntry(destinationDir, entry.name).getOrThrow()
                        }

                        // Pass 2: stream extraction with overflow-safe limits and transactional backups.
                        val entries = zip.entries()
                        while (entries.hasMoreElements()) {
                            checkActive()
                            val entry = entries.nextElement()
                            val outFile = SafePathGuard.resolveZipEntry(destinationDir, entry.name).getOrThrow()

                            if (outFile.exists() && SafePathGuard.isSymlink(outFile)) {
                                throw FileOperationException(FileOpError.ArchiveUnsafe)
                            }

                            if (entry.isDirectory) {
                                if (!outFile.exists()) {
                                    trackNewDirs(outFile, destinationDir, createdDirs)
                                    if (!outFile.mkdirs() && !outFile.isDirectory) {
                                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                                    }
                                }
                            } else {
                                outFile.parentFile?.let { parent ->
                                    if (parent.exists() && SafePathGuard.isSymlink(parent)) {
                                        throw FileOperationException(FileOpError.ArchiveUnsafe)
                                    }
                                    if (!parent.exists()) {
                                        trackNewDirs(parent, destinationDir, createdDirs)
                                        if (!parent.mkdirs() && !parent.isDirectory) {
                                            throw FileOperationException(FileOpError.DirectoryNotAccessible)
                                        }
                                    }
                                }
                                if (entry.size > 0L) {
                                    AtomicFileOps.checkFreeSpace(outFile.parentFile ?: destinationDir, entry.size, SAFETY_RESERVE_BYTES)
                                }
                                val existedBefore = outFile.exists()
                                val tempFile = AtomicFileOps.tempFileFor(outFile)
                                val compressedSize = entry.compressedSize
                                var entryBytes = 0L
                                var lastSpaceCheck = 0L
                                try {
                                    zip.getInputStream(entry).use { input ->
                                        BufferedOutputStream(FileOutputStream(tempFile), BUFFER_SIZE).use { output ->
                                            var read: Int
                                            while (input.read(buffer).also { read = it } != -1) {
                                                checkActive()
                                                if (maxEntryBytes - entryBytes < read || maxTotalBytes - totalBytes < read) {
                                                    throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                                }
                                                entryBytes += read
                                                totalBytes += read
                                                if (compressedSize > 0L && entryBytes >= ratioCheckMinBytes) {
                                                    val ratio = entryBytes.toDouble() / compressedSize.toDouble()
                                                    if (ratio > maxCompressionRatio) {
                                                        throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                                    }
                                                }
                                                if (entryBytes - lastSpaceCheck >= 8L * 1024L * 1024L) {
                                                    lastSpaceCheck = entryBytes
                                                    AtomicFileOps.checkFreeSpace(outFile.parentFile ?: destinationDir, 4L * 1024L * 1024L, SAFETY_RESERVE_BYTES / 2L)
                                                }
                                                output.write(buffer, 0, read)
                                            }
                                            output.flush()
                                        }
                                    }
                                    val savedBackup = AtomicFileOps.replaceAtomically(tempFile, outFile, keepBackup = existedBefore)
                                    if (savedBackup != null) {
                                        overwrittenBackups.add(outFile to savedBackup)
                                    } else if (!existedBefore) {
                                        createdFiles.add(outFile)
                                    }
                                    extracted++
                                    onProgress(extracted, entry.name)
                                } catch (t: Throwable) {
                                    AtomicFileOps.deleteQuietly(tempFile)
                                    throw t
                                }
                            }
                        }
                    }
                    // Commit transaction: drop backups only after every entry extracted cleanly.
                    overwrittenBackups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
                    extracted
                } catch (t: Throwable) {
                    // Roll back newly created files and restore every pre-existing overwritten file.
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
            }
        }
    }

    /**
     * Selectively extracts specific files/folders from a ZIP archive with conflict handling,
     * duplicate detection, Zip-Slip/ratio/depth guards, WinZip AES-256 / ZipCrypto decryption,
     * and atomic rollback on failure.
     */
    fun extractEntries(
        archiveFile: File,
        selectedPaths: Set<String>,
        destinationDir: File,
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {},
        limits: ZipLimits = computeAdaptiveLimits(destinationDir),
        password: CharArray? = null
    ): Result<Int> = runCatching {
        if (!archiveFile.exists()) throw FileOperationException(FileOpError.NotFound)
        if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            throw FileOperationException(FileOpError.DirectoryNotAccessible)
        }

        if (AesZipCodec.hasEncryptedEntries(archiveFile)) {
            val pwCopy = password?.copyOf()
            return@runCatching try {
                ActiveFileTracker.withActive(archiveFile) {
                    AesZipCodec.extractEntries(
                        archiveFile,
                        selectedPaths,
                        pwCopy,
                        limits.maxEntries,
                        limits.maxEntryDepth,
                        limits.maxEntryBytes,
                        limits.maxTotalBytes,
                        limits.maxCompressionRatio,
                        limits.ratioCheckMinBytes,
                        { entryName, isDir ->
                            val intendedOut = SafePathGuard.resolveZipEntry(destinationDir, entryName).getOrThrow()
                            if (intendedOut.exists() && SafePathGuard.isSymlink(intendedOut)) {
                                throw FileOperationException(FileOpError.ArchiveUnsafe)
                            }
                            if (isDir) {
                                intendedOut
                            } else if (intendedOut.exists()) {
                                when (conflictAction) {
                                    ConflictAction.SKIP -> null
                                    ConflictAction.KEEP_BOTH -> FileConflictResolver.uniqueSibling(intendedOut)
                                    ConflictAction.OVERWRITE -> intendedOut
                                }
                            } else {
                                intendedOut
                            }
                        },
                        { count, bytes, total, curName ->
                            onProgress(
                                ZipProgressState(
                                    completedItems = count,
                                    totalItems = 0,
                                    bytesProcessed = bytes,
                                    totalBytes = total,
                                    currentName = curName
                                )
                            )
                        },
                        { checkActive() }
                    )
                }
            } catch (t: Throwable) {
                throw mapAesException(t)
            } finally {
                pwCopy?.fill('\u0000')
            }
        }

        val normSelected = selectedPaths.map { it.replace('\\', '/').trim('/') }.filter { it.isNotEmpty() }
        val extractAll = normSelected.isEmpty()

        val createdFiles = mutableListOf<File>()
        val createdDirs = mutableListOf<File>()
        val overwrittenBackups = mutableListOf<Pair<File, File>>()
        val buffer = ByteArray(BUFFER_SIZE)
        var totalBytesWritten = 0L
        var extracted = 0

        fun matchesSelection(entryName: String): Boolean {
            if (extractAll) return true
            val norm = entryName.replace('\\', '/').trim('/')
            return normSelected.any { sel -> norm == sel || norm.startsWith("$sel/") }
        }

        ActiveFileTracker.withActive(archiveFile) {
            try {
                ZipFile(archiveFile).use { zip ->
                    val targets = mutableListOf<ZipEntry>()
                    val seenNames = HashSet<String>()
                    var expectedTotalBytes = 0L
                    val preflight = zip.entries()
                    while (preflight.hasMoreElements()) {
                        checkActive()
                        val e = preflight.nextElement()
                        val normKey = e.name.replace('\\', '/').trimEnd('/')
                        if (normKey.isNotEmpty() && !seenNames.add(normKey)) {
                            throw FileOperationException(FileOpError.ArchiveUnsafe)
                        }
                        if (!matchesSelection(e.name)) continue
                        if (targets.size >= limits.maxEntries) {
                            throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                        }
                        val depth = e.name.replace('\\', '/').split('/').count { it.isNotEmpty() }
                        if (depth > limits.maxEntryDepth) {
                            throw FileOperationException(FileOpError.ArchiveUnsafe)
                        }
                        SafePathGuard.resolveZipEntry(destinationDir, e.name).getOrThrow()
                        targets.add(e)
                        if (!e.isDirectory && e.size > 0L) expectedTotalBytes += e.size
                    }

                    targets.forEachIndexed { _, entry ->
                        checkActive()
                        val intendedOut = SafePathGuard.resolveZipEntry(destinationDir, entry.name).getOrThrow()
                        if (intendedOut.exists() && SafePathGuard.isSymlink(intendedOut)) {
                            throw FileOperationException(FileOpError.ArchiveUnsafe)
                        }
                        if (entry.isDirectory) {
                            if (!intendedOut.exists()) {
                                trackNewDirs(intendedOut, destinationDir, createdDirs)
                                if (!intendedOut.mkdirs() && !intendedOut.isDirectory) {
                                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                                }
                            }
                            return@forEachIndexed
                        }
                        val outFile = if (intendedOut.exists()) {
                            when (conflictAction) {
                                ConflictAction.SKIP -> return@forEachIndexed
                                ConflictAction.KEEP_BOTH -> FileConflictResolver.uniqueSibling(intendedOut)
                                ConflictAction.OVERWRITE -> intendedOut
                            }
                        } else intendedOut

                        outFile.parentFile?.let { parent ->
                            if (parent.exists() && SafePathGuard.isSymlink(parent)) {
                                throw FileOperationException(FileOpError.ArchiveUnsafe)
                            }
                            if (!parent.exists()) {
                                trackNewDirs(parent, destinationDir, createdDirs)
                                if (!parent.mkdirs() && !parent.isDirectory) {
                                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                                }
                            }
                        }
                        if (entry.size > 0L) {
                            AtomicFileOps.checkFreeSpace(outFile.parentFile ?: destinationDir, entry.size, SAFETY_RESERVE_BYTES)
                        }
                        val existedBefore = outFile.exists()
                        val tempFile = AtomicFileOps.tempFileFor(outFile)
                        val compressedSize = entry.compressedSize
                        var entryBytes = 0L
                        var lastSpaceCheck = 0L
                        try {
                            zip.getInputStream(entry).use { input ->
                                BufferedOutputStream(FileOutputStream(tempFile), BUFFER_SIZE).use { output ->
                                    var read: Int
                                    while (input.read(buffer).also { read = it } != -1) {
                                        checkActive()
                                        if (limits.maxEntryBytes - entryBytes < read || limits.maxTotalBytes - totalBytesWritten < read) {
                                            throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                        }
                                        entryBytes += read
                                        totalBytesWritten += read
                                        if (compressedSize > 0L && entryBytes >= limits.ratioCheckMinBytes) {
                                            val ratio = entryBytes.toDouble() / compressedSize.toDouble()
                                            if (ratio > limits.maxCompressionRatio) {
                                                throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                            }
                                        }
                                        if (entryBytes - lastSpaceCheck >= 8L * 1024L * 1024L) {
                                            lastSpaceCheck = entryBytes
                                            AtomicFileOps.checkFreeSpace(outFile.parentFile ?: destinationDir, 4L * 1024L * 1024L, SAFETY_RESERVE_BYTES / 2L)
                                        }
                                        output.write(buffer, 0, read)
                                    }
                                    output.flush()
                                }
                            }
                            val savedBackup = AtomicFileOps.replaceAtomically(tempFile, outFile, keepBackup = existedBefore)
                            if (savedBackup != null) {
                                overwrittenBackups.add(outFile to savedBackup)
                            } else if (!existedBefore) {
                                createdFiles.add(outFile)
                            }
                            extracted++
                            onProgress(
                                ZipProgressState(
                                    completedItems = extracted,
                                    totalItems = targets.count { !it.isDirectory },
                                    bytesProcessed = totalBytesWritten,
                                    totalBytes = expectedTotalBytes,
                                    currentName = entry.name
                                )
                            )
                        } catch (t: Throwable) {
                            AtomicFileOps.deleteQuietly(tempFile)
                            throw t
                        }
                    }
                }
                overwrittenBackups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
                extracted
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
        }
    }

    /**
     * Safely extracts a single entry to an explicitly provided private temp file for on-demand viewing.
     */
    fun extractSingleToTemp(
        archiveFile: File,
        entryName: String,
        targetTempFile: File,
        checkActive: () -> Unit = {},
        limits: ZipLimits = computeAdaptiveLimits(targetTempFile.parentFile ?: targetTempFile),
        password: CharArray? = null
    ): Result<File> = runCatching {
        if (!archiveFile.exists()) throw FileOperationException(FileOpError.NotFound)
        if (AesZipCodec.hasEncryptedEntries(archiveFile)) {
            val pwCopy = password?.copyOf()
            return@runCatching try {
                ActiveFileTracker.withActive(archiveFile) {
                    AesZipCodec.extractSingleEntry(
                        archiveFile,
                        entryName,
                        targetTempFile,
                        pwCopy,
                        limits.maxEntries,
                        limits.maxEntryBytes,
                        limits.maxCompressionRatio,
                        limits.ratioCheckMinBytes
                    ) { checkActive() }
                }
            } catch (t: Throwable) {
                throw mapAesException(t)
            } finally {
                pwCopy?.fill('\u0000')
            }
        }
        val normTarget = entryName.replace('\\', '/').trim('/')
        val buffer = ByteArray(BUFFER_SIZE)
        val parent = targetTempFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val partial = AtomicFileOps.tempFileFor(targetTempFile)
        ActiveFileTracker.withActive(archiveFile) {
            try {
                ZipFile(archiveFile).use { zip ->
                    val entry = zip.getEntry(entryName)
                        ?: zip.getEntry(normTarget)
                        ?: throw FileOperationException(FileOpError.NotFound)
                    if (entry.isDirectory) throw FileOperationException(FileOpError.TypeMismatch)
                    val compressedSize = entry.compressedSize
                    var entryBytes = 0L
                    zip.getInputStream(entry).use { input ->
                        BufferedOutputStream(FileOutputStream(partial), BUFFER_SIZE).use { output ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                checkActive()
                                if (limits.maxEntryBytes - entryBytes < read) {
                                    throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                }
                                entryBytes += read
                                if (compressedSize > 0L && entryBytes >= limits.ratioCheckMinBytes) {
                                    val ratio = entryBytes.toDouble() / compressedSize.toDouble()
                                    if (ratio > limits.maxCompressionRatio) {
                                        throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                    }
                                }
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                }
                AtomicFileOps.replaceAtomically(partial, targetTempFile)
                targetTempFile
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(partial)
                AtomicFileOps.deleteQuietly(targetTempFile)
                throw t
            }
        }
    }

    /**
     * Safely decompresses a standalone GZIP (.gz) file using native GZIPInputStream with
     * adaptive storage limits, ratio bomb guard, cancellation, and backup-preserving atomic write.
     */
    fun extractGzip(
        gzFile: File,
        destinationDir: File,
        checkActive: () -> Unit = {},
        limits: ZipLimits = computeAdaptiveLimits(destinationDir)
    ): Result<File> = runCatching {
        if (!gzFile.exists()) throw FileOperationException(FileOpError.NotFound)
        if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        val outName = gzFile.name.removeSuffix(".gz").removeSuffix(".GZ")
            .takeIf { it.isNotBlank() && SafePathGuard.isValidEntryName(it) }
            ?: "${gzFile.nameWithoutExtension}.bin"
        val outFile = SafePathGuard.resolveSafeChild(destinationDir, outName).getOrThrow()
        val tempFile = AtomicFileOps.tempFileFor(outFile)
        val compressedSize = gzFile.length().coerceAtLeast(1L)
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        var lastSpaceCheck = 0L
        ActiveFileTracker.withActive(gzFile) {
            try {
                GZIPInputStream(BufferedInputStream(FileInputStream(gzFile), BUFFER_SIZE)).use { input ->
                    BufferedOutputStream(FileOutputStream(tempFile), BUFFER_SIZE).use { output ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            checkActive()
                            if (limits.maxEntryBytes - total < read) {
                                throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                            }
                            total += read
                            if (total >= limits.ratioCheckMinBytes) {
                                val ratio = total.toDouble() / compressedSize.toDouble()
                                if (ratio > limits.maxCompressionRatio) {
                                    throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                }
                            }
                            if (total - lastSpaceCheck >= 8L * 1024L * 1024L) {
                                lastSpaceCheck = total
                                AtomicFileOps.checkFreeSpace(destinationDir, 4L * 1024L * 1024L, SAFETY_RESERVE_BYTES / 2L)
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                AtomicFileOps.replaceAtomically(tempFile, outFile)
                outFile
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tempFile)
                throw t
            }
        }
    }

    private fun trackNewDirs(targetDir: File, baseDir: File, tracked: MutableList<File>) {
        val baseCanon = runCatching { baseDir.canonicalPath }.getOrDefault(baseDir.absolutePath)
        val pending = mutableListOf<File>()
        var cur: File? = targetDir
        while (cur != null && !cur.exists()) {
            val curCanon = runCatching { cur.canonicalPath }.getOrDefault(cur.absolutePath)
            if (curCanon == baseCanon) break
            pending.add(cur)
            cur = cur.parentFile
        }
        pending.asReversed().forEach { if (it !in tracked) tracked.add(it) }
    }

    /**
     * Atomically compresses the selected files/directories into a ZIP file, guarding against
     * restricted paths, symlink loops, self-inclusion, and insufficient disk space.
     * When [password] is non-empty, writes a WinZip AE-2 (AES-256 + HMAC-SHA1-80) encrypted ZIP.
     */
    fun compress(
        sources: List<File>,
        outputZip: File,
        onProgress: (compressedCount: Int, currentName: String) -> Unit = { _, _ -> },
        checkActive: () -> Unit = {},
        compressionLevel: ZipCompressionLevel = ZipCompressionLevel.BALANCED,
        onByteProgress: (ZipProgressState) -> Unit = {},
        password: CharArray? = null
    ): Result<File> {
        val pwCopy = password?.takeIf { it.isNotEmpty() }?.copyOf()
        return try {
            runCatching {
                val parent = outputZip.parentFile
                    ?: throw FileOperationException(FileOpError.InvalidName)
                if (SafePathGuard.isRestrictedAndroidPath(outputZip.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                if (!parent.exists() && !parent.mkdirs()) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
                if (!SafePathGuard.isValidEntryName(outputZip.name)) {
                    throw FileOperationException(FileOpError.InvalidName)
                }

                val estimatedBytes = sources.sumOf { AtomicFileOps.computeRequiredBytes(it) }
                val spaceFactor = if (compressionLevel == ZipCompressionLevel.STORE) estimatedBytes else estimatedBytes / 2L
                AtomicFileOps.checkFreeSpace(parent, spaceFactor.coerceAtLeast(1024L))

                val outputCanonical = runCatching { outputZip.canonicalPath }.getOrDefault(outputZip.absolutePath)
                val tempZip = File(parent, "${outputZip.name}.todfiles.tmp")

                if (pwCopy != null) {
                    try {
                        AesZipCodec.writeAes256Zip(
                            sources,
                            tempZip,
                            outputCanonical,
                            pwCopy,
                            compressionLevel.deflateLevel,
                            estimatedBytes,
                            { completed, bytes, total, curName ->
                                onProgress(completed, curName)
                                onByteProgress(
                                    ZipProgressState(
                                        completedItems = completed,
                                        totalItems = 0,
                                        bytesProcessed = bytes,
                                        totalBytes = total,
                                        currentName = curName
                                    )
                                )
                            },
                            { checkActive() }
                        )
                        checkActive()
                        AtomicFileOps.replaceAtomically(tempZip, outputZip)
                        return@runCatching outputZip
                    } catch (t: Throwable) {
                        AtomicFileOps.deleteQuietly(tempZip)
                        throw mapAesException(t)
                    }
                }

                val tempCanonical = runCatching { tempZip.canonicalPath }.getOrDefault(tempZip.absolutePath)
                val buffer = ByteArray(BUFFER_SIZE)
                val visitedDirs = mutableSetOf<String>()
                var count = 0
                var bytesProcessed = 0L

                try {
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip), BUFFER_SIZE)).use { zos ->
                        zos.setLevel(compressionLevel.deflateLevel)
                        fun addEntry(file: File, basePrefix: String) {
                            checkActive()
                            if (SafePathGuard.isRestrictedAndroidPath(file.path)) return
                            val fileCanonical = runCatching { file.canonicalPath }.getOrNull() ?: return
                            if (fileCanonical == outputCanonical || fileCanonical == tempCanonical) return

                            val entryPath = if (basePrefix.isEmpty()) file.name else "$basePrefix/${file.name}"
                            if (file.isDirectory) {
                                if (SafePathGuard.isSymlink(file)) return
                                if (!visitedDirs.add(fileCanonical)) return
                                val children = file.listFiles().orEmpty()
                                if (children.isEmpty()) {
                                    zos.putNextEntry(ZipEntry("$entryPath/"))
                                    zos.closeEntry()
                                } else {
                                    children.forEach { child -> addEntry(child, entryPath) }
                                }
                            } else if (file.isFile) {
                                val entry = ZipEntry(entryPath).apply { time = file.lastModified() }
                                zos.putNextEntry(entry)
                                BufferedInputStream(FileInputStream(file), BUFFER_SIZE).use { input ->
                                    var read: Int
                                    while (input.read(buffer).also { read = it } != -1) {
                                        checkActive()
                                        zos.write(buffer, 0, read)
                                        bytesProcessed += read
                                    }
                                }
                                zos.closeEntry()
                                count++
                                onProgress(count, entryPath)
                                onByteProgress(
                                    ZipProgressState(
                                        completedItems = count,
                                        totalItems = 0,
                                        bytesProcessed = bytesProcessed,
                                        totalBytes = estimatedBytes,
                                        currentName = entryPath
                                    )
                                )
                            }
                        }

                        sources.forEach { src -> addEntry(src, "") }
                    }
                    checkActive()
                    AtomicFileOps.replaceAtomically(tempZip, outputZip)
                    outputZip
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(tempZip)
                    throw t
                }
            }
        } finally {
            pwCopy?.fill('\u0000')
        }
    }

    /**
     * Incrementally adds files/folders into an existing standard (non-encrypted) ZIP archive
     * by streaming preserved entries + new entries into an atomic sibling `.tmp` archive without
     * unpacking to disk. Existing entries with colliding normalized paths are replaced by the new file.
     */
    fun addFilesToArchive(
        archiveFile: File,
        sources: List<File>,
        targetDirInZip: String = "",
        compressionLevel: ZipCompressionLevel = ZipCompressionLevel.BALANCED,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<Int> = runCatching {
        if (!archiveFile.exists() || !archiveFile.isFile) throw FileOperationException(FileOpError.NotFound)
        if (SafePathGuard.isRestrictedAndroidPath(archiveFile.path)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (AesZipCodec.hasEncryptedEntries(archiveFile)) {
            throw ArchivePasswordRequiredException("Cannot modify encrypted ZIP archives incrementally")
        }
        val parent = archiveFile.parentFile ?: throw FileOperationException(FileOpError.DirectoryNotAccessible)
        val newBytes = sources.sumOf { AtomicFileOps.computeRequiredBytes(it) }
        AtomicFileOps.checkFreeSpace(parent, archiveFile.length() + (newBytes / 2L).coerceAtLeast(64 * 1024L), SAFETY_RESERVE_BYTES / 2L)

        val cleanBase = BoundedZipIo.normalizeInternalPath(targetDirInZip)
        val archiveCanonical = runCatching { archiveFile.canonicalPath }.getOrDefault(archiveFile.absolutePath)
        val tempZip = AtomicFileOps.tempFileFor(archiveFile, uniqueNonce = true)
        val tempCanonical = runCatching { tempZip.canonicalPath }.getOrDefault(tempZip.absolutePath)

        // Pre-collect normalized paths that will be added so existing colliding entries are replaced cleanly
        val replacementKeys = HashSet<String>()
        val visitedCollect = HashSet<String>()
        fun collectKeys(f: File, prefix: String) {
            if (SafePathGuard.isRestrictedAndroidPath(f.path)) return
            val canon = runCatching { f.canonicalPath }.getOrNull() ?: return
            if (canon == archiveCanonical || canon == tempCanonical) return
            val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            val norm = BoundedZipIo.normalizeInternalPath(rel)
            if (norm.isEmpty()) return
            if (f.isDirectory) {
                if (SafePathGuard.isSymlink(f) || !visitedCollect.add(canon)) return
                val kids = f.listFiles().orEmpty()
                if (kids.isEmpty()) replacementKeys.add(norm)
                else kids.forEach { collectKeys(it, norm) }
            } else if (f.isFile) {
                replacementKeys.add(norm)
            }
        }
        sources.forEach { collectKeys(it, cleanBase) }
        if (replacementKeys.isEmpty()) return@runCatching 0

        val buffer = ByteArray(BUFFER_SIZE)
        var addedCount = 0
        var processedBytes = 0L

        ActiveFileTracker.withActive(archiveFile) {
            try {
                ZipFile(archiveFile).use { existingZip ->
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip), BUFFER_SIZE)).use { zos ->
                        zos.setLevel(compressionLevel.deflateLevel)
                        val seenOut = HashSet<String>()

                        // 1) Stream preserved entries from existing archive
                        val en = existingZip.entries()
                        while (en.hasMoreElements()) {
                            checkActive()
                            val oldEntry = en.nextElement()
                            val normOld = BoundedZipIo.normalizeInternalPath(oldEntry.name)
                            if (normOld.isEmpty() || normOld in replacementKeys || !seenOut.add(normOld)) continue
                            val outName = if (oldEntry.isDirectory) "$normOld/" else normOld
                            val copiedEntry = ZipEntry(outName).apply {
                                if (oldEntry.time > 0L) time = oldEntry.time
                            }
                            zos.putNextEntry(copiedEntry)
                            if (!oldEntry.isDirectory) {
                                existingZip.getInputStream(oldEntry).use { input ->
                                    var r: Int
                                    while (input.read(buffer).also { r = it } != -1) {
                                        checkActive()
                                        zos.write(buffer, 0, r)
                                        processedBytes += r
                                    }
                                }
                            }
                            zos.closeEntry()
                        }

                        // 2) Stream new files/directories
                        val visitedDirs = HashSet<String>()
                        fun writeNew(f: File, prefix: String) {
                            checkActive()
                            if (SafePathGuard.isRestrictedAndroidPath(f.path)) return
                            val canon = runCatching { f.canonicalPath }.getOrNull() ?: return
                            if (canon == archiveCanonical || canon == tempCanonical) return
                            val rel = BoundedZipIo.normalizeInternalPath(if (prefix.isEmpty()) f.name else "$prefix/${f.name}")
                            if (rel.isEmpty()) return
                            if (f.isDirectory) {
                                if (SafePathGuard.isSymlink(f) || !visitedDirs.add(canon)) return
                                val children = f.listFiles().orEmpty()
                                if (children.isEmpty()) {
                                    if (seenOut.add(rel)) {
                                        zos.putNextEntry(ZipEntry("$rel/"))
                                        zos.closeEntry()
                                        addedCount++
                                    }
                                } else {
                                    children.forEach { writeNew(it, rel) }
                                }
                            } else if (f.isFile && seenOut.add(rel)) {
                                zos.putNextEntry(ZipEntry(rel).apply { time = f.lastModified() })
                                BufferedInputStream(FileInputStream(f), BUFFER_SIZE).use { input ->
                                    var r: Int
                                    while (input.read(buffer).also { r = it } != -1) {
                                        checkActive()
                                        zos.write(buffer, 0, r)
                                        processedBytes += r
                                    }
                                }
                                zos.closeEntry()
                                addedCount++
                                onProgress(ZipProgressState(addedCount, 0, processedBytes, newBytes, rel))
                            }
                        }
                        sources.forEach { writeNew(it, cleanBase) }
                    }
                }
                checkActive()
                AtomicFileOps.replaceAtomically(tempZip, archiveFile)
                addedCount
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tempZip)
                throw t
            }
        }
    }

    /**
     * Incrementally removes selected files/subfolders from an existing standard (non-encrypted) ZIP
     * archive using atomic `.tmp` streaming replacement without unpacking to disk.
     */
    fun removeEntriesFromArchive(
        archiveFile: File,
        selectedPaths: Set<String>,
        compressionLevel: ZipCompressionLevel = ZipCompressionLevel.BALANCED,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<Int> = runCatching {
        if (!archiveFile.exists() || !archiveFile.isFile) throw FileOperationException(FileOpError.NotFound)
        if (SafePathGuard.isRestrictedAndroidPath(archiveFile.path)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (AesZipCodec.hasEncryptedEntries(archiveFile)) {
            throw ArchivePasswordRequiredException("Cannot modify encrypted ZIP archives incrementally")
        }
        val normTargets = selectedPaths.map { BoundedZipIo.normalizeInternalPath(it) }.filter { it.isNotEmpty() }
        if (normTargets.isEmpty()) return@runCatching 0

        val parent = archiveFile.parentFile ?: throw FileOperationException(FileOpError.DirectoryNotAccessible)
        AtomicFileOps.checkFreeSpace(parent, archiveFile.length().coerceAtLeast(64 * 1024L), SAFETY_RESERVE_BYTES / 2L)

        val tempZip = AtomicFileOps.tempFileFor(archiveFile, uniqueNonce = true)
        val buffer = ByteArray(BUFFER_SIZE)
        var removedCount = 0
        var keptCount = 0
        var processedBytes = 0L

        fun shouldRemove(normEntry: String): Boolean =
            normTargets.any { sel -> normEntry == sel || normEntry.startsWith("$sel/") }

        ActiveFileTracker.withActive(archiveFile) {
            try {
                ZipFile(archiveFile).use { existingZip ->
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip), BUFFER_SIZE)).use { zos ->
                        zos.setLevel(compressionLevel.deflateLevel)
                        val en = existingZip.entries()
                        while (en.hasMoreElements()) {
                            checkActive()
                            val oldEntry = en.nextElement()
                            val normOld = BoundedZipIo.normalizeInternalPath(oldEntry.name)
                            if (normOld.isEmpty()) continue
                            if (shouldRemove(normOld)) {
                                removedCount++
                                continue
                            }
                            val outName = if (oldEntry.isDirectory) "$normOld/" else normOld
                            val copiedEntry = ZipEntry(outName).apply {
                                if (oldEntry.time > 0L) time = oldEntry.time
                            }
                            zos.putNextEntry(copiedEntry)
                            if (!oldEntry.isDirectory) {
                                existingZip.getInputStream(oldEntry).use { input ->
                                    var r: Int
                                    while (input.read(buffer).also { r = it } != -1) {
                                        checkActive()
                                        zos.write(buffer, 0, r)
                                        processedBytes += r
                                    }
                                }
                            }
                            zos.closeEntry()
                            keptCount++
                            onProgress(ZipProgressState(keptCount, 0, processedBytes, 0L, normOld))
                        }
                    }
                }
                checkActive()
                AtomicFileOps.replaceAtomically(tempZip, archiveFile)
                removedCount
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tempZip)
                throw t
            }
        }
    }
}
