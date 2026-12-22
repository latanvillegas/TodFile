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

    fun listEntries(archiveFile: File): Result<List<ZipEntryItem>> {
        return runCatching {
            if (!archiveFile.exists()) throw FileOperationException(FileOpError.NotFound)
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
                        // Pass 1: validate entry count, path safety, and nesting depth before touching disk.
                        var inspectedCount = 0
                        val preflight = zip.entries()
                        while (preflight.hasMoreElements()) {
                            checkActive()
                            inspectedCount++
                            if (inspectedCount > maxEntries) {
                                throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                            }
                            val entry = preflight.nextElement()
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
     */
    fun compress(
        sources: List<File>,
        outputZip: File,
        onProgress: (compressedCount: Int, currentName: String) -> Unit = { _, _ -> },
        checkActive: () -> Unit = {}
    ): Result<File> {
        return runCatching {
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
            AtomicFileOps.checkFreeSpace(parent, (estimatedBytes / 2L).coerceAtLeast(1024L))

            val outputCanonical = runCatching { outputZip.canonicalPath }.getOrDefault(outputZip.absolutePath)
            val tempZip = File(parent, "${outputZip.name}.todfiles.tmp")
            val tempCanonical = runCatching { tempZip.canonicalPath }.getOrDefault(tempZip.absolutePath)
            val buffer = ByteArray(BUFFER_SIZE)
            val visitedDirs = mutableSetOf<String>()
            var count = 0

            try {
                ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip), BUFFER_SIZE)).use { zos ->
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
                                }
                            }
                            zos.closeEntry()
                            count++
                            onProgress(count, entryPath)
                        }
                    }

                    sources.forEach { src -> addEntry(src, "") }
                }
                AtomicFileOps.replaceAtomically(tempZip, outputZip)
                outputZip
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tempZip)
                throw t
            }
        }
    }
}
