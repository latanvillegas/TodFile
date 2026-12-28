package com.example.core.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Pure-JVM streaming TAR and TAR.GZ / TGZ reader & writer.
 * Supports USTAR, GNU LongName ('L'), and PAX extended headers ('x'/'g').
 * Validates checksums, sizes, padding, and numeric fields; rejects symlinks, hard links,
 * special devices, absolute paths, traversal, and restricted Android paths.
 */
object TarUtils {

    private const val BLOCK_SIZE = 512
    private const val IO_BUFFER_SIZE = 16 * 1024
    private const val SAFETY_RESERVE_BYTES = 64L * 1024L * 1024L
    private const val MAX_META_HEADER_BYTES = 64 * 1024 // cap GNU/PAX metadata payload

    // POSIX/GNU TAR type flags
    private const val TYPE_FILE = '0'.code.toByte()
    private const val TYPE_FILE_OLD = 0.toByte()
    private const val TYPE_HARD_LINK = '1'.code.toByte()
    private const val TYPE_SYMLINK = '2'.code.toByte()
    private const val TYPE_CHAR_DEV = '3'.code.toByte()
    private const val TYPE_BLOCK_DEV = '4'.code.toByte()
    private const val TYPE_DIR = '5'.code.toByte()
    private const val TYPE_FIFO = '6'.code.toByte()
    private const val TYPE_GNU_LONG_NAME = 'L'.code.toByte()
    private const val TYPE_GNU_LONG_LINK = 'K'.code.toByte()
    private const val TYPE_PAX_EXTENDED = 'x'.code.toByte()
    private const val TYPE_PAX_GLOBAL = 'g'.code.toByte()

    enum class OutputContainer {
        TAR,
        TAR_GZ
    }

    private data class ParsedHeader(
        val name: String,
        val size: Long,
        val mtimeMs: Long,
        val typeFlag: Byte
    )

    fun isGzipStream(file: File): Boolean = runCatching {
        if (!file.exists() || !file.isFile || file.length() < 2L) return false
        val b = ByteArray(2)
        val r = FileInputStream(file).use { it.read(b) }
        r == 2 && (b[0].toInt() and 0xFF) == 0x1F && (b[1].toInt() and 0xFF) == 0x8B
    }.getOrDefault(false)

    /**
     * Checks whether the decompressed head of a GZIP stream looks like a POSIX TAR header.
     */
    fun isTarInsideGzip(file: File): Boolean = runCatching {
        if (!isGzipStream(file)) return false
        val header = ByteArray(BLOCK_SIZE)
        GZIPInputStream(BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE)).use { gz ->
            val read = readFully(gz, header, BLOCK_SIZE)
            if (read < BLOCK_SIZE || isAllZero(header)) return false
            verifyChecksum(header)
        }
    }.getOrDefault(false)

    fun isValidTarFile(file: File): Boolean = runCatching {
        if (!file.exists() || !file.isFile || file.length() < BLOCK_SIZE.toLong()) return false
        val header = ByteArray(BLOCK_SIZE)
        val read = FileInputStream(file).use { readFully(it, header, BLOCK_SIZE) }
        read == BLOCK_SIZE && !isAllZero(header) && verifyChecksum(header)
    }.getOrDefault(false)

    private fun openTarInput(file: File, compressed: Boolean): InputStream {
        val raw = BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE)
        return if (compressed) GZIPInputStream(raw, IO_BUFFER_SIZE) else raw
    }

    fun listEntries(
        archiveFile: File,
        isGzipCompressed: Boolean = isGzipStream(archiveFile),
        maxEntries: Int = 50_000,
        checkActive: () -> Unit = {}
    ): Result<List<ZipEntryItem>> = runCatching {
        if (!archiveFile.exists() || !archiveFile.isFile) {
            throw FileOperationException(FileOpError.NotFound)
        }
        openTarInput(archiveFile, isGzipCompressed).use { input ->
            listEntriesFromStream(input, maxEntries, checkActive).getOrThrow()
        }
    }

    fun listEntriesFromStream(
        inputStream: InputStream,
        maxEntries: Int = 50_000,
        checkActive: () -> Unit = {}
    ): Result<List<ZipEntryItem>> = runCatching {
        val list = mutableListOf<ZipEntryItem>()
        iterateEntries(inputStream, maxEntries, checkActive) { hdr, stream ->
            when (hdr.typeFlag) {
                TYPE_FILE, TYPE_FILE_OLD -> {
                    list.add(
                        ZipEntryItem(
                            name = hdr.name,
                            isDirectory = false,
                            size = hdr.size,
                            compressedSize = hdr.size,
                            lastModified = hdr.mtimeMs
                        )
                    )
                    skipFully(stream, paddedSize(hdr.size))
                }
                TYPE_DIR -> {
                    val dirName = if (hdr.name.endsWith("/")) hdr.name else "${hdr.name}/"
                    list.add(
                        ZipEntryItem(
                            name = dirName,
                            isDirectory = true,
                            size = 0L,
                            compressedSize = 0L,
                            lastModified = hdr.mtimeMs
                        )
                    )
                    if (hdr.size > 0L) skipFully(stream, paddedSize(hdr.size))
                }
                else -> throw FileOperationException(FileOpError.ArchiveUnsafe)
            }
        }
        list.sortedWith(compareBy<ZipEntryItem> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    fun extractEntries(
        archiveFile: File,
        selectedPaths: Set<String>,
        destinationDir: File,
        isGzipCompressed: Boolean = isGzipStream(archiveFile),
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {},
        limits: ZipLimits = ZipUtils.computeAdaptiveLimits(destinationDir)
    ): Result<Int> = runCatching {
        if (!archiveFile.exists() || !archiveFile.isFile) throw FileOperationException(FileOpError.NotFound)
        ActiveFileTracker.withActive(archiveFile) {
            openTarInput(archiveFile, isGzipCompressed).use { input ->
                extractEntriesFromStream(
                    inputStream = input,
                    selectedPaths = selectedPaths,
                    destinationDir = destinationDir,
                    conflictAction = conflictAction,
                    onProgress = onProgress,
                    checkActive = checkActive,
                    limits = limits
                ).getOrThrow()
            }
        }
    }

    fun extractEntriesFromStream(
        inputStream: InputStream,
        selectedPaths: Set<String>,
        destinationDir: File,
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        onProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {},
        limits: ZipLimits = ZipUtils.computeAdaptiveLimits(destinationDir)
    ): Result<Int> = runCatching {
        if (SafePathGuard.isRestrictedAndroidPath(destinationDir.path)) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            throw FileOperationException(FileOpError.DirectoryNotAccessible)
        }

        val normSelected = selectedPaths.map { it.replace('\\', '/').trim('/') }.filter { it.isNotEmpty() }
        val extractAll = normSelected.isEmpty()
        fun matches(entryName: String): Boolean {
            if (extractAll) return true
            val norm = entryName.replace('\\', '/').trim('/')
            return normSelected.any { sel -> norm == sel || norm.startsWith("$sel/") }
        }

        val createdFiles = mutableListOf<File>()
        val createdDirs = mutableListOf<File>()
        val backups = mutableListOf<Pair<File, File>>()
        val buffer = ByteArray(IO_BUFFER_SIZE)
        var totalBytesWritten = 0L
        var extractedCount = 0

        try {
            iterateEntries(inputStream, limits.maxEntries, checkActive) { hdr, stream ->
                when (hdr.typeFlag) {
                    TYPE_HARD_LINK, TYPE_SYMLINK, TYPE_CHAR_DEV, TYPE_BLOCK_DEV, TYPE_FIFO ->
                        throw FileOperationException(FileOpError.ArchiveUnsafe)
                    TYPE_FILE, TYPE_FILE_OLD, TYPE_DIR -> Unit
                    else -> throw FileOperationException(FileOpError.ArchiveUnsafe)
                }

                val depth = hdr.name.replace('\\', '/').split('/').count { it.isNotEmpty() }
                if (depth > limits.maxEntryDepth) {
                    throw FileOperationException(FileOpError.ArchiveUnsafe)
                }
                val intendedOut = SafePathGuard.resolveZipEntry(destinationDir, hdr.name).getOrThrow()

                if (!matches(hdr.name)) {
                    if (hdr.size > 0L) skipFully(stream, paddedSize(hdr.size))
                    return@iterateEntries
                }

                if (intendedOut.exists() && SafePathGuard.isSymlink(intendedOut)) {
                    throw FileOperationException(FileOpError.ArchiveUnsafe)
                }

                if (hdr.typeFlag == TYPE_DIR) {
                    if (!intendedOut.exists()) {
                        createdDirs.add(intendedOut)
                        if (!intendedOut.mkdirs() && !intendedOut.isDirectory) {
                            throw FileOperationException(FileOpError.DirectoryNotAccessible)
                        }
                    }
                    if (hdr.size > 0L) skipFully(stream, paddedSize(hdr.size))
                    return@iterateEntries
                }

                val outFile = if (intendedOut.exists()) {
                    when (conflictAction) {
                        ConflictAction.SKIP -> {
                            skipFully(stream, paddedSize(hdr.size))
                            return@iterateEntries
                        }
                        ConflictAction.KEEP_BOTH -> FileConflictResolver.uniqueSibling(intendedOut)
                        ConflictAction.OVERWRITE -> intendedOut
                    }
                } else intendedOut

                outFile.parentFile?.let { parent ->
                    if (parent.exists() && SafePathGuard.isSymlink(parent)) {
                        throw FileOperationException(FileOpError.ArchiveUnsafe)
                    }
                    if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                    }
                }

                if (hdr.size > limits.maxEntryBytes || limits.maxTotalBytes - totalBytesWritten < hdr.size) {
                    throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                }
                if (hdr.size > 0L) {
                    AtomicFileOps.checkFreeSpace(outFile.parentFile ?: destinationDir, hdr.size, SAFETY_RESERVE_BYTES)
                }

                val existed = outFile.exists()
                val temp = AtomicFileOps.tempFileFor(outFile)
                try {
                    BufferedOutputStream(FileOutputStream(temp), IO_BUFFER_SIZE).use { out ->
                        var remaining = hdr.size
                        while (remaining > 0L) {
                            checkActive()
                            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                            val r = stream.read(buffer, 0, toRead)
                            if (r <= 0) throw FileOperationException(FileOpError.ArchiveCorrupted)
                            out.write(buffer, 0, r)
                            remaining -= r
                            totalBytesWritten += r
                        }
                        out.flush()
                    }
                    val pad = paddingBytes(hdr.size)
                    if (pad > 0L) skipFully(stream, pad)
                    if (hdr.mtimeMs > 0L) runCatching { temp.setLastModified(hdr.mtimeMs) }
                    val bak = AtomicFileOps.replaceAtomically(temp, outFile, keepBackup = existed)
                    if (bak != null) backups.add(outFile to bak)
                    else if (!existed) createdFiles.add(outFile)
                    extractedCount++
                    onProgress(
                        ZipProgressState(
                            completedItems = extractedCount,
                            totalItems = 0,
                            bytesProcessed = totalBytesWritten,
                            totalBytes = 0L,
                            currentName = hdr.name
                        )
                    )
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(temp)
                    throw t
                }
            }
            backups.forEach { (_, bak) -> AtomicFileOps.deleteQuietly(bak) }
            extractedCount
        } catch (t: Throwable) {
            createdFiles.asReversed().forEach { AtomicFileOps.deleteQuietly(it) }
            backups.asReversed().forEach { (orig, bak) -> AtomicFileOps.restoreFromBackup(bak, orig) }
            createdDirs.asReversed().forEach { dir ->
                if (dir.isDirectory && dir.list().isNullOrEmpty()) AtomicFileOps.deleteQuietly(dir)
            }
            throw t
        }
    }

    fun extractSingleToTemp(
        archiveFile: File,
        entryName: String,
        targetTempFile: File,
        isGzipCompressed: Boolean = isGzipStream(archiveFile),
        checkActive: () -> Unit = {},
        limits: ZipLimits = ZipUtils.computeAdaptiveLimits(targetTempFile.parentFile ?: targetTempFile)
    ): Result<File> = runCatching {
        if (!archiveFile.exists()) throw FileOperationException(FileOpError.NotFound)
        ActiveFileTracker.withActive(archiveFile) {
            openTarInput(archiveFile, isGzipCompressed).use { input ->
                extractSingleFromStream(input, entryName, targetTempFile, checkActive, limits).getOrThrow()
            }
        }
    }

    fun extractSingleFromStream(
        inputStream: InputStream,
        entryName: String,
        targetTempFile: File,
        checkActive: () -> Unit = {},
        limits: ZipLimits = ZipUtils.computeAdaptiveLimits(targetTempFile.parentFile ?: targetTempFile)
    ): Result<File> = runCatching {
        val normTarget = entryName.replace('\\', '/').trim('/')
        val buffer = ByteArray(IO_BUFFER_SIZE)
        val partial = AtomicFileOps.tempFileFor(targetTempFile)
        var found = false

        try {
            iterateEntries(inputStream, limits.maxEntries, checkActive) { hdr, stream ->
                if (found) {
                    if (hdr.size > 0L) skipFully(stream, paddedSize(hdr.size))
                    return@iterateEntries
                }
                val normCur = hdr.name.replace('\\', '/').trim('/')
                if (normCur == normTarget && (hdr.typeFlag == TYPE_FILE || hdr.typeFlag == TYPE_FILE_OLD)) {
                    if (hdr.size > limits.maxEntryBytes) {
                        throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                    }
                    BufferedOutputStream(FileOutputStream(partial), IO_BUFFER_SIZE).use { out ->
                        var remaining = hdr.size
                        while (remaining > 0L) {
                            checkActive()
                            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                            val r = stream.read(buffer, 0, toRead)
                            if (r <= 0) throw FileOperationException(FileOpError.ArchiveCorrupted)
                            out.write(buffer, 0, r)
                            remaining -= r
                        }
                        out.flush()
                    }
                    found = true
                } else {
                    if (hdr.size > 0L) skipFully(stream, paddedSize(hdr.size))
                }
            }
            if (!found) throw FileOperationException(FileOpError.NotFound)
            AtomicFileOps.replaceAtomically(partial, targetTempFile)
            targetTempFile
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(partial)
            AtomicFileOps.deleteQuietly(targetTempFile)
            throw t
        }
    }

    /**
     * Streams a POSIX USTAR/GNU TAR archive directly onto [tarOut] without touching temporary files.
     */
    fun compressToStream(
        sources: List<File>,
        tarOut: OutputStream,
        excludedCanonicalPaths: Set<String> = emptySet(),
        estimatedTotalBytes: Long = 0L,
        onByteProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ) {
        val buffer = ByteArray(IO_BUFFER_SIZE)
        val visitedDirs = HashSet<String>()
        var count = 0
        var bytesProcessed = 0L

        fun addEntry(file: File, basePrefix: String) {
            checkActive()
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) return
            val canon = runCatching { file.canonicalPath }.getOrNull() ?: return
            if (canon in excludedCanonicalPaths) return

            val relPath = if (basePrefix.isEmpty()) file.name else "$basePrefix/${file.name}"
            if (file.isDirectory) {
                if (SafePathGuard.isSymlink(file)) return
                if (!visitedDirs.add(canon)) return
                writeTarHeader(tarOut, "$relPath/", 0L, file.lastModified(), TYPE_DIR)
                file.listFiles().orEmpty().forEach { child -> addEntry(child, relPath) }
            } else if (file.isFile) {
                val size = file.length().coerceAtLeast(0L)
                writeTarHeader(tarOut, relPath, size, file.lastModified(), TYPE_FILE)
                BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE).use { input ->
                    var written = 0L
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        checkActive()
                        tarOut.write(buffer, 0, read)
                        written += read
                        bytesProcessed += read
                    }
                    if (written != size) throw FileOperationException(FileOpError.IoFailure)
                }
                val pad = paddingBytes(size).toInt()
                if (pad > 0) tarOut.write(ByteArray(pad))
                count++
                onByteProgress(
                    ZipProgressState(
                        completedItems = count,
                        totalItems = 0,
                        bytesProcessed = bytesProcessed,
                        totalBytes = estimatedTotalBytes,
                        currentName = relPath
                    )
                )
            }
        }

        sources.forEach { src -> addEntry(src, "") }
        tarOut.write(ByteArray(BLOCK_SIZE * 2))
        tarOut.flush()
    }

    /**
     * Incrementally creates a TAR or TAR.GZ archive using atomic temporary writes,
     * USTAR headers, GNU LongName fallback for paths > 100 UTF-8 bytes, self-inclusion guard,
     * and symlink cycle protection.
     */
    fun compress(
        sources: List<File>,
        outputArchive: File,
        container: OutputContainer,
        onByteProgress: (ZipProgressState) -> Unit = {},
        checkActive: () -> Unit = {}
    ): Result<File> = runCatching {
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
        val neededSpace = if (container == OutputContainer.TAR) estimatedBytes else (estimatedBytes / 2L)
        AtomicFileOps.checkFreeSpace(parent, neededSpace.coerceAtLeast(1024L))

        val outputCanon = runCatching { outputArchive.canonicalPath }.getOrDefault(outputArchive.absolutePath)
        val tempFile = AtomicFileOps.tempFileFor(outputArchive)
        val tempCanon = runCatching { tempFile.canonicalPath }.getOrDefault(tempFile.absolutePath)
        val buffer = ByteArray(IO_BUFFER_SIZE)
        val visitedDirs = HashSet<String>()
        var count = 0
        var bytesProcessed = 0L

        try {
            val baseOut = BufferedOutputStream(FileOutputStream(tempFile), IO_BUFFER_SIZE)
            val streamOut: OutputStream = if (container == OutputContainer.TAR_GZ) {
                GZIPOutputStream(baseOut, IO_BUFFER_SIZE)
            } else baseOut

            streamOut.use { tarOut ->
                fun addEntry(file: File, basePrefix: String) {
                    checkActive()
                    if (SafePathGuard.isRestrictedAndroidPath(file.path)) return
                    val canon = runCatching { file.canonicalPath }.getOrNull() ?: return
                    if (canon == outputCanon || canon == tempCanon) return

                    val relPath = if (basePrefix.isEmpty()) file.name else "$basePrefix/${file.name}"
                    if (file.isDirectory) {
                        if (SafePathGuard.isSymlink(file)) return
                        if (!visitedDirs.add(canon)) return
                        writeTarHeader(tarOut, "$relPath/", 0L, file.lastModified(), TYPE_DIR)
                        file.listFiles().orEmpty().forEach { child -> addEntry(child, relPath) }
                    } else if (file.isFile) {
                        val size = file.length().coerceAtLeast(0L)
                        writeTarHeader(tarOut, relPath, size, file.lastModified(), TYPE_FILE)
                        BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE).use { input ->
                            var written = 0L
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                checkActive()
                                tarOut.write(buffer, 0, read)
                                written += read
                                bytesProcessed += read
                            }
                            if (written != size) throw FileOperationException(FileOpError.IoFailure)
                        }
                        val pad = paddingBytes(size).toInt()
                        if (pad > 0) tarOut.write(ByteArray(pad))
                        count++
                        onByteProgress(
                            ZipProgressState(
                                completedItems = count,
                                totalItems = 0,
                                bytesProcessed = bytesProcessed,
                                totalBytes = estimatedBytes,
                                currentName = relPath
                            )
                        )
                    }
                }

                sources.forEach { src -> addEntry(src, "") }
                // Two zero 512-byte EOF blocks
                tarOut.write(ByteArray(BLOCK_SIZE * 2))
                tarOut.flush()
            }
            checkActive()
            AtomicFileOps.replaceAtomically(tempFile, outputArchive)
            outputArchive
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tempFile)
            throw t
        }
    }

    private fun iterateEntries(
        input: InputStream,
        maxEntries: Int,
        checkActive: () -> Unit,
        onEntry: (ParsedHeader, InputStream) -> Unit
    ) {
        val header = ByteArray(BLOCK_SIZE)
        var pendingLongName: String? = null
        var pendingPaxPath: String? = null
        var pendingPaxSize: Long? = null
        var pendingPaxMtimeMs: Long? = null
        var count = 0

        while (true) {
            checkActive()
            val read = readFully(input, header, BLOCK_SIZE)
            if (read == 0) break
            if (read < BLOCK_SIZE) throw FileOperationException(FileOpError.ArchiveCorrupted)
            if (isAllZero(header)) break
            if (!verifyChecksum(header)) throw FileOperationException(FileOpError.ArchiveCorrupted)

            val typeFlag = header[156]
            val rawSize = parseTarNumber(header, 124, 12)
            if (rawSize < 0L) throw FileOperationException(FileOpError.ArchiveCorrupted)

            when (typeFlag) {
                TYPE_GNU_LONG_NAME -> {
                    if (rawSize > MAX_META_HEADER_BYTES) throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                    val data = ByteArray(rawSize.toInt())
                    if (readFully(input, data, data.size) != data.size) throw FileOperationException(FileOpError.ArchiveCorrupted)
                    skipFully(input, paddingBytes(rawSize))
                    pendingLongName = String(data, Charsets.UTF_8).trimEnd('\u0000')
                    continue
                }
                TYPE_GNU_LONG_LINK -> {
                    // Reject link metadata payloads safely
                    throw FileOperationException(FileOpError.ArchiveUnsafe)
                }
                TYPE_PAX_EXTENDED, TYPE_PAX_GLOBAL -> {
                    if (rawSize > MAX_META_HEADER_BYTES) throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                    val data = ByteArray(rawSize.toInt())
                    if (readFully(input, data, data.size) != data.size) throw FileOperationException(FileOpError.ArchiveCorrupted)
                    skipFully(input, paddingBytes(rawSize))
                    val pax = parsePaxHeaders(String(data, Charsets.UTF_8))
                    pax["path"]?.let { pendingPaxPath = it }
                    pax["size"]?.toLongOrNull()?.takeIf { it >= 0L }?.let { pendingPaxSize = it }
                    pax["mtime"]?.toDoubleOrNull()?.takeIf { it >= 0.0 }?.let { pendingPaxMtimeMs = (it * 1000.0).toLong() }
                    continue
                }
            }

            count++
            if (count > maxEntries) throw FileOperationException(FileOpError.ArchiveLimitExceeded)

            val baseName = parseNullTerminatedString(header, 0, 100)
            val prefix = if (isUstar(header)) parseNullTerminatedString(header, 345, 155) else ""
            val combinedName = pendingPaxPath
                ?: pendingLongName
                ?: if (prefix.isNotEmpty()) "$prefix/$baseName" else baseName
            val finalSize = pendingPaxSize ?: rawSize
            val mtimeSec = parseTarNumber(header, 136, 12).coerceAtLeast(0L)
            val finalMtimeMs = pendingPaxMtimeMs ?: (mtimeSec * 1000L)

            pendingLongName = null
            pendingPaxPath = null
            pendingPaxSize = null
            pendingPaxMtimeMs = null

            onEntry(ParsedHeader(combinedName, finalSize, finalMtimeMs, typeFlag), input)
        }
    }

    private fun writeTarHeader(out: OutputStream, path: String, size: Long, mtimeMs: Long, typeFlag: Byte) {
        val utf8Bytes = path.toByteArray(Charsets.UTF_8)
        if (utf8Bytes.size > 100) {
            val payload = utf8Bytes + byteArrayOf(0)
            writeRawHeader(out, "././@LongLink", payload.size.toLong(), 0L, TYPE_GNU_LONG_NAME)
            out.write(payload)
            val pad = paddingBytes(payload.size.toLong()).toInt()
            if (pad > 0) out.write(ByteArray(pad))
        }
        val shortName = if (utf8Bytes.size > 100) String(utf8Bytes, 0, 100, Charsets.UTF_8) else path
        writeRawHeader(out, shortName, size, mtimeMs, typeFlag)
    }

    private fun writeRawHeader(out: OutputStream, name: String, size: Long, mtimeMs: Long, typeFlag: Byte) {
        val h = ByteArray(BLOCK_SIZE)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, h, 0, nameBytes.size.coerceAtMost(100))
        writeOctal(h, 100, 8, if (typeFlag == TYPE_DIR) 0x1EDL else 0x1A4L) // 0755 / 0644
        writeOctal(h, 108, 8, 0L) // uid
        writeOctal(h, 116, 8, 0L) // gid
        writeOctal(h, 124, 12, size)
        writeOctal(h, 136, 12, (mtimeMs / 1000L).coerceAtLeast(0L))
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        h[156] = typeFlag
        // ustar magic + version
        "ustar\u0000".toByteArray(Charsets.US_ASCII).copyInto(h, 257)
        "00".toByteArray(Charsets.US_ASCII).copyInto(h, 263)

        var sum = 0L
        for (b in h) sum += (b.toInt() and 0xFF)
        val chkStr = String.format("%06o\u0000 ", sum)
        chkStr.toByteArray(Charsets.US_ASCII).copyInto(h, 148)
        out.write(h)
    }

    private fun writeOctal(dest: ByteArray, offset: Int, length: Int, value: Long) {
        val str = java.lang.Long.toOctalString(value.coerceAtLeast(0L)).padStart(length - 1, '0')
        val bytes = str.takeLast(length - 1).toByteArray(Charsets.US_ASCII)
        System.arraycopy(bytes, 0, dest, offset, bytes.size)
        dest[offset + length - 1] = 0
    }

    private fun parsePaxHeaders(text: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        var idx = 0
        while (idx < text.length) {
            val sp = text.indexOf(' ', idx)
            if (sp < 0) break
            val recLen = text.substring(idx, sp).toIntOrNull() ?: break
            if (recLen <= 0 || idx + recLen > text.length) break
            val kv = text.substring(sp + 1, idx + recLen).trimEnd('\n')
            val eq = kv.indexOf('=')
            if (eq > 0) {
                map[kv.substring(0, eq)] = kv.substring(eq + 1)
            }
            idx += recLen
        }
        return map
    }

    private fun isUstar(header: ByteArray): Boolean =
        header[257] == 'u'.code.toByte() && header[258] == 's'.code.toByte() &&
            header[259] == 't'.code.toByte() && header[260] == 'a'.code.toByte() &&
            header[261] == 'r'.code.toByte()

    private fun verifyChecksum(header: ByteArray): Boolean {
        val expected = parseTarNumber(header, 148, 8)
        if (expected < 0L) return false
        var unsignedSum = 0L
        var signedSum = 0L
        for (i in 0 until BLOCK_SIZE) {
            val b = if (i in 148 until 156) 32 else header[i].toInt()
            unsignedSum += (b and 0xFF)
            signedSum += b.toByte().toInt()
        }
        return expected == unsignedSum || expected == signedSum
    }

    private fun parseTarNumber(buf: ByteArray, offset: Int, length: Int): Long {
        val first = buf[offset].toInt() and 0xFF
        // GNU base-256 binary encoding
        if ((first and 0x80) != 0) {
            var value = (first and 0x7F).toLong()
            for (i in 1 until length) {
                value = (value shl 8) or (buf[offset + i].toInt() and 0xFF).toLong()
            }
            return value
        }
        var result = 0L
        var started = false
        for (i in 0 until length) {
            val b = buf[offset + i].toInt() and 0xFF
            if (b == 0 || b == ' '.code) {
                if (started) break
                continue
            }
            if (b < '0'.code || b > '7'.code) return -1L
            started = true
            result = (result shl 3) + (b - '0'.code)
        }
        return result
    }

    private fun parseNullTerminatedString(buf: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = (offset + length).coerceAtMost(buf.size)
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun isAllZero(buf: ByteArray): Boolean = buf.all { it == 0.toByte() }
    private fun paddingBytes(size: Long): Long = ((BLOCK_SIZE - (size % BLOCK_SIZE)) % BLOCK_SIZE)
    private fun paddedSize(size: Long): Long = size + paddingBytes(size)

    private fun readFully(input: InputStream, dest: ByteArray, count: Int): Int {
        var total = 0
        while (total < count) {
            val r = input.read(dest, total, count - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun skipFully(input: InputStream, bytes: Long) {
        var remaining = bytes
        val sink = ByteArray(IO_BUFFER_SIZE)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val r = input.read(sink, 0, minOf(remaining, sink.size.toLong()).toInt())
                if (r <= 0) break
                remaining -= r
            }
        }
    }
}
