package com.example.data

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.ArchiveFormat
import com.example.core.fs.ArchiveFormatSniffer
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.BinaryDiffOffset
import com.example.core.fs.ChecksumAlgorithm
import com.example.core.fs.ChecksumFileEntry
import com.example.core.fs.ChecksumFileParser
import com.example.core.fs.ChecksumResult
import com.example.core.fs.CompareHelper
import com.example.core.fs.FileComparisonReport
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileSnapshot
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.FolderDiffEntry
import com.example.core.fs.FolderDiffStatus
import com.example.core.fs.HexViewerHelper
import com.example.core.fs.HexWindow
import com.example.core.fs.ImageFormat
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.LineEnding
import com.example.core.fs.MetadataEntry
import com.example.core.fs.MetadataStatus
import com.example.core.fs.SafePathGuard
import com.example.core.fs.TextCodecHelper
import com.example.core.fs.TextDocumentLoadResult
import com.example.core.fs.TextEncodingOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import kotlin.coroutines.coroutineContext

class ExternalModificationException : IllegalStateException("File modified externally")

data class LargeTextChunk(
    val byteOffset: Long,
    val byteLength: Int,
    val nextByteOffset: Long,
    val prevByteOffset: Long,
    val text: String,
    val totalBytes: Long,
    val encoding: TextEncodingOption,
    val lineNumberStart: Long? = null
)

data class SparseLineEntry(
    val byteOffset: Long,
    val lineNumber: Long
)

class TechnicalToolsRepository(private val context: Context) {

    companion object {
        const val MAX_TEXT_EDIT_BYTES = 2L * 1024L * 1024L // 2 MB safe editable threshold
        const val TEXT_PREVIEW_BYTES = 512 * 1024 // 512 KB chunked read-only preview
        const val HEX_WINDOW_BYTES = 4096 // 4 KB paged hex window
        const val MAX_COMPARE_TEXT_BYTES = 512L * 1024L
        const val MAX_FOLDER_COMPARE_ENTRIES = 5_000
        const val MAX_FOLDER_COMPARE_DEPTH = 16
        private const val IO_BUFFER_SIZE = 32 * 1024
    }

    // =========================================================================
    // P2 — Native Text & Code Document Loading / Atomic Saving
    // =========================================================================

    suspend fun loadTextDocument(
        file: File,
        forcedEncoding: TextEncodingOption? = null
    ): Result<TextDocumentLoadResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) throw FileOperationException(FileOpError.RestrictedPath)

            val totalBytes = file.length().coerceAtLeast(0L)
            val snapshot = FileSnapshot(lastModified = file.lastModified(), sizeBytes = totalBytes)
            val isOversized = totalBytes > MAX_TEXT_EDIT_BYTES
            val readLimit = if (isOversized) TEXT_PREVIEW_BYTES else totalBytes.toInt()
            val raw = ByteArray(readLimit)
            var totalRead = 0
            FileInputStream(file).use { input ->
                while (totalRead < readLimit) {
                    coroutineContext.ensureActive()
                    val r = input.read(raw, totalRead, readLimit - totalRead)
                    if (r <= 0) break
                    totalRead += r
                }
            }
            val exactBytes = if (totalRead == raw.size) raw else raw.copyOf(totalRead)
            val isBinary = TextCodecHelper.isLikelyBinary(exactBytes)
            val (decodedText, detectedEnc, detectedEol) = if (isBinary && forcedEncoding == null) {
                Triple("", TextEncodingOption.UTF_8, LineEnding.LF)
            } else {
                TextCodecHelper.decodeBytes(exactBytes, forcedEncoding)
            }

            TextDocumentLoadResult(
                text = decodedText,
                encoding = detectedEnc,
                lineEnding = detectedEol,
                isBinary = isBinary,
                isReadOnly = isOversized || isBinary || !file.canWrite(),
                isTruncated = isOversized && totalBytes > totalRead,
                totalBytes = totalBytes,
                snapshot = snapshot
            )
        }
    }

    suspend fun saveTextDocumentAtomic(
        file: File,
        normalizedLfText: String,
        encoding: TextEncodingOption,
        lineEnding: LineEnding,
        expectedSnapshot: FileSnapshot?,
        forceOverwrite: Boolean = false
    ): Result<FileSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (!forceOverwrite && expectedSnapshot != null && file.exists()) {
                val curMod = file.lastModified()
                val curSize = file.length()
                if (curMod != expectedSnapshot.lastModified || curSize != expectedSnapshot.sizeBytes) {
                    throw ExternalModificationException()
                }
            }
            val parent = file.parentFile ?: throw FileOperationException(FileOpError.InvalidName)
            if (!parent.exists() && !parent.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            val encoded = TextCodecHelper.encodeText(normalizedLfText, encoding, lineEnding)
            AtomicFileOps.checkFreeSpace(parent, encoded.size.toLong().coerceAtLeast(1024L))
            val temp = AtomicFileOps.tempFileFor(file)
            ActiveFileTracker.withActive(file) {
                try {
                    FileOutputStream(temp).use { out ->
                        out.write(encoded)
                        out.flush()
                        runCatching { out.fd.sync() }
                    }
                    AtomicFileOps.replaceAtomically(temp, file, keepBackup = file.exists())?.let { bak ->
                        AtomicFileOps.deleteQuietly(bak)
                    }
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(temp)
                    throw t
                }
            }
            FileSnapshot(lastModified = file.lastModified(), sizeBytes = file.length())
        }
    }

    // =========================================================================
    // P3 — Large Text File Streaming Viewer (> 2 MB, Read-Only, Boundary-Safe)
    // =========================================================================

    suspend fun readTextChunk(
        file: File,
        byteOffset: Long,
        chunkBytes: Int = 64 * 1024,
        forcedEncoding: TextEncodingOption? = null,
        knownLineStart: Long? = null
    ): Result<LargeTextChunk> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) throw FileOperationException(FileOpError.RestrictedPath)

            val total = file.length().coerceAtLeast(0L)
            if (total == 0L) {
                return@runCatching LargeTextChunk(
                    byteOffset = 0L,
                    byteLength = 0,
                    nextByteOffset = 0L,
                    prevByteOffset = 0L,
                    text = "",
                    totalBytes = 0L,
                    encoding = forcedEncoding ?: TextEncodingOption.UTF_8,
                    lineNumberStart = 1L
                )
            }

            // Detect encoding from first 4 KB if not forced
            val effectiveEncoding = forcedEncoding ?: run {
                val head = ByteArray(minOf(4096L, total).toInt())
                val hr = FileInputStream(file).use { it.read(head) }.coerceAtLeast(0)
                TextCodecHelper.decodeBytes(if (hr == head.size) head else head.copyOf(hr), null).second
            }

            val unit = when (effectiveEncoding) {
                TextEncodingOption.UTF_16LE, TextEncodingOption.UTF_16BE -> 2
                else -> 1
            }
            var start = byteOffset.coerceIn(0L, (total - 1L).coerceAtLeast(0L))
            if (unit == 2) {
                start = (start / 2L) * 2L
            }

            val safeChunk = chunkBytes.coerceIn(4 * 1024, 256 * 1024)
            val maxRead = minOf((safeChunk + 8).toLong(), total - start).toInt()
            val raw = ByteArray(maxRead)
            var readTotal = 0
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                while (readTotal < maxRead) {
                    coroutineContext.ensureActive()
                    val r = raf.read(raw, readTotal, maxRead - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
            }

            // Align start forward off UTF-8 continuation bytes (0x80..0xBF)
            var leadSkip = 0
            if (start > 0L && effectiveEncoding == TextEncodingOption.UTF_8) {
                while (leadSkip < minOf(3, readTotal) && (raw[leadSkip].toInt() and 0xC0) == 0x80) {
                    leadSkip++
                }
            }
            val effectiveStart = (start + leadSkip).coerceAtMost(total)

            // Align end backward so we never split a multi-byte UTF-8 sequence or UTF-16 surrogate pair
            var endIdx = minOf(readTotal, leadSkip + safeChunk)
            if (effectiveStart + (endIdx - leadSkip) < total) {
                if (effectiveEncoding == TextEncodingOption.UTF_8) {
                    var cont = 0
                    while (endIdx > leadSkip && cont < 4) {
                        val b = raw[endIdx - 1].toInt() and 0xFF
                        if ((b and 0xC0) == 0x80) {
                            endIdx--
                            cont++
                        } else if (b >= 0xC0) {
                            val expectedLen = when {
                                b >= 0xF0 -> 4
                                b >= 0xE0 -> 3
                                else -> 2
                            }
                            if (cont + 1 < expectedLen) {
                                endIdx--
                            }
                            break
                        } else {
                            break
                        }
                    }
                } else if (effectiveEncoding == TextEncodingOption.UTF_16LE && endIdx - leadSkip >= 2) {
                    val lastHi = raw[endIdx - 1].toInt() and 0xFF
                    if (lastHi in 0xD8..0xDB) endIdx -= 2
                } else if (effectiveEncoding == TextEncodingOption.UTF_16BE && endIdx - leadSkip >= 2) {
                    val lastHi = raw[endIdx - 2].toInt() and 0xFF
                    if (lastHi in 0xD8..0xDB) endIdx -= 2
                }
            }
            if (endIdx <= leadSkip && readTotal > leadSkip) {
                endIdx = readTotal
            }
            val slice = raw.copyOfRange(leadSkip, endIdx)
            val (decoded, _, _) = TextCodecHelper.decodeBytes(slice, effectiveEncoding)
            val consumed = slice.size
            val nextOff = (effectiveStart + consumed).coerceAtMost(total)
            val prevOff = (start - safeChunk).coerceAtLeast(0L).let { if (unit == 2) (it / 2L) * 2L else it }
            val lineStart = when {
                effectiveStart == 0L -> 1L
                knownLineStart != null -> knownLineStart
                else -> null
            }
            LargeTextChunk(
                byteOffset = effectiveStart,
                byteLength = consumed,
                nextByteOffset = nextOff,
                prevByteOffset = prevOff,
                text = decoded,
                totalBytes = total,
                encoding = effectiveEncoding,
                lineNumberStart = lineStart
            )
        }
    }

    suspend fun buildSparseLineIndex(
        file: File,
        stepBytes: Long = 1024L * 1024L,
        maxEntries: Int = 512
    ): Result<List<SparseLineEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            val entries = mutableListOf(SparseLineEntry(0L, 1L))
            val buf = ByteArray(IO_BUFFER_SIZE)
            var offset = 0L
            var lineCount = 1L
            var nextMark = stepBytes
            BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE).use { input ->
                var read: Int
                while (input.read(buf).also { read = it } != -1 && entries.size < maxEntries) {
                    coroutineContext.ensureActive()
                    for (i in 0 until read) {
                        if (buf[i] == '\n'.code.toByte()) {
                            lineCount++
                        }
                        val pos = offset + i + 1L
                        if (pos >= nextMark && entries.size < maxEntries) {
                            entries.add(SparseLineEntry(pos, lineCount))
                            nextMark += stepBytes
                        }
                    }
                    offset += read
                }
            }
            entries
        }
    }

    suspend fun searchTextInLargeFile(
        file: File,
        query: String,
        startOffset: Long = 0L,
        encoding: TextEncodingOption = TextEncodingOption.UTF_8,
        ignoreCase: Boolean = true
    ): Result<Long?> = withContext(Dispatchers.IO) {
        runCatching {
            if (query.isEmpty() || !file.exists() || !file.isFile) return@runCatching null
            val charset = when (encoding) {
                TextEncodingOption.UTF_16LE -> Charsets.UTF_16LE
                TextEncodingOption.UTF_16BE -> Charsets.UTF_16BE
                TextEncodingOption.ISO_8859_1 -> Charsets.ISO_8859_1
                else -> Charsets.UTF_8
            }
            val needle = query.toByteArray(charset)
            if (needle.isEmpty()) return@runCatching null
            if (!ignoreCase) {
                return@runCatching searchBytesInFile(file.absolutePath, needle, startOffset).getOrNull()
            }
            val total = file.length()
            val chunkSize = 64 * 1024
            val overlap = (needle.size * 2).coerceAtLeast(16)
            val buf = ByteArray(chunkSize + overlap)
            var filePos = startOffset.coerceAtLeast(0L)
            RandomAccessFile(file, "r").use { raf ->
                while (filePos < total) {
                    coroutineContext.ensureActive()
                    raf.seek(filePos)
                    val read = raf.read(buf, 0, minOf(buf.size.toLong(), total - filePos).toInt())
                    if (read <= 0) break
                    val text = String(buf, 0, read, charset)
                    val idx = text.indexOf(query, ignoreCase = true)
                    if (idx >= 0) {
                        val prefixBytes = text.substring(0, idx).toByteArray(charset).size
                        return@runCatching filePos + prefixBytes
                    }
                    if (read < chunkSize) break
                    filePos = (filePos + read - overlap).coerceAtLeast(filePos + 1L)
                }
            }
            null
        }
    }

    // =========================================================================
    // P3 — Paged Hex Viewer & Cancelable Search
    // =========================================================================

    suspend fun readHexWindow(
        sourcePath: String,
        offset: Long,
        length: Int = HEX_WINDOW_BYTES
    ): Result<HexWindow> = withContext(Dispatchers.IO) {
        runCatching {
            val safeOffset = offset.coerceAtLeast(0L)
            val safeLen = length.coerceIn(64, 16 * 1024)
            if (sourcePath.startsWith("content://")) {
                val uri = Uri.parse(sourcePath)
                val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                if (pfd != null) {
                    pfd.use { fd ->
                        val size = fd.statSize.coerceAtLeast(0L)
                        if (size > 0L) {
                            FileInputStream(fd.fileDescriptor).use { fis ->
                                val channel = fis.channel
                                val clampedOffset = safeOffset.coerceAtMost((size - 1L).coerceAtLeast(0L))
                                channel.position(clampedOffset)
                                val toRead = minOf(safeLen.toLong(), (size - clampedOffset).coerceAtLeast(0L)).toInt()
                                val buf = ByteArray(toRead)
                                var readTotal = 0
                                while (readTotal < toRead) {
                                    val r = fis.read(buf, readTotal, toRead - readTotal)
                                    if (r <= 0) break
                                    readTotal += r
                                }
                                return@runCatching HexWindow(
                                    offset = clampedOffset,
                                    bytes = if (readTotal == buf.size) buf else buf.copyOf(readTotal),
                                    totalBytes = size,
                                    isSeekable = true
                                )
                            }
                        }
                    }
                }
                // Non-seekable content:// fallback: read bounded prefix only
                val bounded = ByteArray(safeLen)
                var readTotal = 0
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    while (readTotal < bounded.size) {
                        val r = stream.read(bounded, readTotal, bounded.size - readTotal)
                        if (r <= 0) break
                        readTotal += r
                    }
                } ?: throw FileOperationException(FileOpError.NotFound)
                return@runCatching HexWindow(
                    offset = 0L,
                    bytes = if (readTotal == bounded.size) bounded else bounded.copyOf(readTotal),
                    totalBytes = readTotal.toLong(),
                    isSeekable = false,
                    notice = "Non-seekable content URI — showing initial bytes only"
                )
            }

            val file = File(sourcePath)
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            if (SafePathGuard.isRestrictedAndroidPath(file.path)) throw FileOperationException(FileOpError.RestrictedPath)

            val total = file.length().coerceAtLeast(0L)
            if (total == 0L) {
                return@runCatching HexWindow(0L, ByteArray(0), 0L, isSeekable = true)
            }
            val clampedOffset = safeOffset.coerceIn(0L, (total - 1L).coerceAtLeast(0L))
            val toRead = minOf(safeLen.toLong(), total - clampedOffset).toInt()
            val buf = ByteArray(toRead)
            var readTotal = 0
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(clampedOffset)
                while (readTotal < toRead) {
                    coroutineContext.ensureActive()
                    val r = raf.read(buf, readTotal, toRead - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
            }
            HexWindow(
                offset = clampedOffset,
                bytes = if (readTotal == buf.size) buf else buf.copyOf(readTotal),
                totalBytes = total,
                isSeekable = true
            )
        }
    }

    suspend fun searchBytesInFile(
        sourcePath: String,
        needle: ByteArray,
        startOffset: Long = 0L
    ): Result<Long?> = withContext(Dispatchers.IO) {
        runCatching {
            if (needle.isEmpty() || sourcePath.startsWith("content://")) return@runCatching null
            val file = File(sourcePath)
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            val total = file.length()
            if (needle.size > total) return@runCatching null

            val chunkSize = 64 * 1024
            val overlap = (needle.size - 1).coerceAtLeast(0)
            val buf = ByteArray(chunkSize + overlap)
            var filePos = startOffset.coerceAtLeast(0L)

            RandomAccessFile(file, "r").use { raf ->
                raf.seek(filePos)
                while (filePos < total) {
                    coroutineContext.ensureActive()
                    val read = raf.read(buf, 0, chunkSize)
                    if (read <= 0) break
                    val idx = HexViewerHelper.indexOfBytes(buf, read, needle, 0)
                    if (idx >= 0) {
                        return@runCatching filePos + idx
                    }
                    if (read < chunkSize) break
                    val nextPos = (filePos + read - overlap).coerceAtLeast(filePos + 1L)
                    filePos = nextPos
                    raf.seek(filePos)
                }
            }
            null
        }
    }

    // =========================================================================
    // P4 — Checksums & Integrity Verification
    // =========================================================================

    suspend fun computeChecksums(
        file: File,
        algorithms: List<ChecksumAlgorithm>,
        onProgress: (bytesProcessed: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<List<ChecksumResult>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            val total = file.length().coerceAtLeast(0L)
            val digests = algorithms.mapNotNull { alg ->
                alg.jcaName?.let { alg to MessageDigest.getInstance(it) }
            }
            val wantCrc = ChecksumAlgorithm.CRC32 in algorithms
            val crc = if (wantCrc) CRC32() else null
            val buffer = ByteArray(IO_BUFFER_SIZE)
            var processed = 0L
            var lastReported = 0L

            BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE).use { input ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    coroutineContext.ensureActive()
                    digests.forEach { (_, md) -> md.update(buffer, 0, read) }
                    crc?.update(buffer, 0, read)
                    processed += read
                    if (processed - lastReported >= 512L * 1024L || processed == total) {
                        lastReported = processed
                        onProgress(processed, total)
                    }
                }
            }

            buildList {
                algorithms.forEach { alg ->
                    if (alg == ChecksumAlgorithm.CRC32 && crc != null) {
                        add(ChecksumResult(alg, String.format(Locale.ROOT, "%08x", crc.value), processed))
                    } else {
                        val md = digests.firstOrNull { it.first == alg }?.second
                        if (md != null) {
                            val hex = md.digest().joinToString("") { "%02x".format(it) }
                            add(ChecksumResult(alg, hex, processed))
                        }
                    }
                }
            }
        }
    }

    suspend fun computeBatchChecksums(
        files: List<File>,
        algorithm: ChecksumAlgorithm = ChecksumAlgorithm.SHA256
    ): Map<String, ChecksumResult> = coroutineScope {
        val semaphore = Semaphore(2)
        files.filter { it.isFile }.map { file ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    coroutineContext.ensureActive()
                    computeChecksums(file, listOf(algorithm)).getOrNull()?.firstOrNull()?.let { res ->
                        file.absolutePath to res
                    }
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    suspend fun parseChecksumFile(file: File): Result<List<ChecksumFileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            if (file.length() > 1024L * 1024L) throw FileOperationException(FileOpError.FileTooLarge)
            val content = file.readText(Charsets.UTF_8)
            ChecksumFileParser.parse(content)
        }
    }

    // =========================================================================
    // P5 — File & Folder Comparison (Read-Only)
    // =========================================================================

    suspend fun compareFiles(left: File, right: File): Result<FileComparisonReport> = withContext(Dispatchers.IO) {
        runCatching {
            if (!left.exists() || !left.isFile || !right.exists() || !right.isFile) {
                throw FileOperationException(FileOpError.NotFound)
            }
            val leftSha = computeChecksums(left, listOf(ChecksumAlgorithm.SHA256)).getOrThrow().first().hexValue
            val rightSha = computeChecksums(right, listOf(ChecksumAlgorithm.SHA256)).getOrThrow().first().hexValue
            val identical = leftSha == rightSha

            if (identical) {
                return@runCatching FileComparisonReport(
                    leftPath = left.absolutePath,
                    rightPath = right.absolutePath,
                    leftSize = left.length(),
                    rightSize = right.length(),
                    leftModified = left.lastModified(),
                    rightModified = right.lastModified(),
                    leftSha256 = leftSha,
                    rightSha256 = rightSha,
                    areIdentical = true,
                    isTextComparison = false
                )
            }

            val leftCanText = left.length() <= MAX_COMPARE_TEXT_BYTES
            val rightCanText = right.length() <= MAX_COMPARE_TEXT_BYTES
            if (leftCanText && rightCanText) {
                val lBytes = left.readBytes()
                val rBytes = right.readBytes()
                if (!TextCodecHelper.isLikelyBinary(lBytes) && !TextCodecHelper.isLikelyBinary(rBytes)) {
                    val (lText, _, _) = TextCodecHelper.decodeBytes(lBytes)
                    val (rText, _, _) = TextCodecHelper.decodeBytes(rBytes)
                    val (lines, trunc) = CompareHelper.diffTextLines(lText, rText)
                    return@runCatching FileComparisonReport(
                        leftPath = left.absolutePath,
                        rightPath = right.absolutePath,
                        leftSize = left.length(),
                        rightSize = right.length(),
                        leftModified = left.lastModified(),
                        rightModified = right.lastModified(),
                        leftSha256 = leftSha,
                        rightSha256 = rightSha,
                        areIdentical = false,
                        isTextComparison = true,
                        textDiff = lines,
                        diffTruncated = trunc
                    )
                }
            }

            // Streaming binary offset diff capped at MAX_BINARY_DIFFS
            val diffs = mutableListOf<BinaryDiffOffset>()
            var truncated = false
            val maxLen = maxOf(left.length(), right.length())
            val bufL = ByteArray(IO_BUFFER_SIZE)
            val bufR = ByteArray(IO_BUFFER_SIZE)
            var offset = 0L
            FileInputStream(left).use { inL ->
                FileInputStream(right).use { inR ->
                    while (offset < maxLen && diffs.size < CompareHelper.MAX_BINARY_DIFFS) {
                        coroutineContext.ensureActive()
                        val rL = inL.read(bufL)
                        val rR = inR.read(bufR)
                        if (rL <= 0 && rR <= 0) break
                        val step = maxOf(rL.coerceAtLeast(0), rR.coerceAtLeast(0))
                        for (i in 0 until step) {
                            val bL = if (i < rL) (bufL[i].toInt() and 0xFF) else null
                            val bR = if (i < rR) (bufR[i].toInt() and 0xFF) else null
                            if (bL != bR) {
                                if (diffs.size < CompareHelper.MAX_BINARY_DIFFS) {
                                    diffs.add(BinaryDiffOffset(offset + i, bL, bR))
                                } else {
                                    truncated = true
                                    break
                                }
                            }
                        }
                        offset += step
                    }
                }
            }

            FileComparisonReport(
                leftPath = left.absolutePath,
                rightPath = right.absolutePath,
                leftSize = left.length(),
                rightSize = right.length(),
                leftModified = left.lastModified(),
                rightModified = right.lastModified(),
                leftSha256 = leftSha,
                rightSha256 = rightSha,
                areIdentical = false,
                isTextComparison = false,
                binaryDiffs = diffs,
                diffTruncated = truncated
            )
        }
    }

    /**
     * Incrementally reads the next chunk of binary byte differences starting from [startOffset].
     * Uses 64-bit offsets and seekable RandomAccessFile without loading full files in memory.
     */
    suspend fun compareBinaryDiffChunk(
        left: File,
        right: File,
        startOffset: Long,
        maxDiffs: Int = 200
    ): Result<Pair<List<BinaryDiffOffset>, Boolean>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!left.exists() || !left.isFile || !right.exists() || !right.isFile) {
                throw FileOperationException(FileOpError.NotFound)
            }
            val safeStart = startOffset.coerceAtLeast(0L)
            val maxLen = maxOf(left.length(), right.length())
            if (safeStart >= maxLen) return@runCatching emptyList<BinaryDiffOffset>() to false

            val diffs = mutableListOf<BinaryDiffOffset>()
            var hasMore = false
            val bufL = ByteArray(IO_BUFFER_SIZE)
            val bufR = ByteArray(IO_BUFFER_SIZE)
            var offset = safeStart

            RandomAccessFile(left, "r").use { rafL ->
                RandomAccessFile(right, "r").use { rafR ->
                    if (offset < rafL.length()) rafL.seek(offset)
                    if (offset < rafR.length()) rafR.seek(offset)
                    while (offset < maxLen) {
                        coroutineContext.ensureActive()
                        val rL = if (offset < rafL.length()) rafL.read(bufL) else -1
                        val rR = if (offset < rafR.length()) rafR.read(bufR) else -1
                        if (rL <= 0 && rR <= 0) break
                        val step = maxOf(rL.coerceAtLeast(0), rR.coerceAtLeast(0))
                        for (i in 0 until step) {
                            val bL = if (i < rL) (bufL[i].toInt() and 0xFF) else null
                            val bR = if (i < rR) (bufR[i].toInt() and 0xFF) else null
                            if (bL != bR) {
                                if (diffs.size < maxDiffs) {
                                    diffs.add(BinaryDiffOffset(offset + i, bL, bR))
                                } else {
                                    hasMore = true
                                    break
                                }
                            }
                        }
                        if (hasMore) break
                        offset += step
                    }
                }
            }
            diffs to hasMore
        }
    }

    suspend fun compareFolders(
        leftDir: File,
        rightDir: File,
        onProgress: (List<FolderDiffEntry>, Boolean) -> Unit = { _, _ -> }
    ): Result<List<FolderDiffEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!leftDir.isDirectory || !rightDir.isDirectory) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            val leftMap = collectRelativeTree(leftDir)
            val rightMap = collectRelativeTree(rightDir)
            val allKeys = (leftMap.keys + rightMap.keys).sorted()
            val results = mutableListOf<FolderDiffEntry>()
            for ((idx, rel) in allKeys.withIndex()) {
                coroutineContext.ensureActive()
                val l = leftMap[rel]
                val r = rightMap[rel]
                val entry = when {
                    l != null && r == null -> FolderDiffEntry(rel, FolderDiffStatus.LEFT_ONLY, l.size, null, l.isDir)
                    l == null && r != null -> FolderDiffEntry(rel, FolderDiffStatus.RIGHT_ONLY, null, r.size, r.isDir)
                    l != null && r != null && l.isDir != r.isDir -> FolderDiffEntry(rel, FolderDiffStatus.TYPE_CONFLICT, l.size, r.size, false)
                    l != null && r != null && l.isDir && r.isDir -> FolderDiffEntry(rel, FolderDiffStatus.EQUAL, null, null, true)
                    l != null && r != null -> {
                        val same = if (l.size != r.size) {
                            false
                        } else if (l.lastModified == r.lastModified && l.size == r.size) {
                            true
                        } else {
                            quickBytesEqual(File(leftDir, rel), File(rightDir, rel))
                        }
                        FolderDiffEntry(
                            rel,
                            if (same) FolderDiffStatus.EQUAL else FolderDiffStatus.MODIFIED,
                            l.size,
                            r.size,
                            false
                        )
                    }
                    else -> continue
                }
                results.add(entry)
                if (idx % 40 == 0 || idx == allKeys.lastIndex) {
                    onProgress(results.toList(), idx == allKeys.lastIndex)
                }
            }
            if (allKeys.isEmpty()) onProgress(emptyList(), true)
            results
        }
    }

    /**
     * Safe 1-way additive/updating folder synchronization:
     * Copies missing and modified files from source to destination atomically via temp file + fsync + replace,
     * never deleting extra files in destination.
     */
    suspend fun syncFoldersOneWay(
        leftDir: File,
        rightDir: File,
        diffEntries: List<FolderDiffEntry>,
        syncLeftToRight: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val srcRoot = if (syncLeftToRight) leftDir else rightDir
            val dstRoot = if (syncLeftToRight) rightDir else leftDir
            if (!srcRoot.isDirectory || !dstRoot.isDirectory) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            if (SafePathGuard.isRestrictedAndroidPath(srcRoot.path) ||
                SafePathGuard.isRestrictedAndroidPath(dstRoot.path)
            ) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            val missingStatus = if (syncLeftToRight) FolderDiffStatus.LEFT_ONLY else FolderDiffStatus.RIGHT_ONLY
            var syncedFiles = 0
            val copyBuf = ByteArray(IO_BUFFER_SIZE)

            for (entry in diffEntries) {
                coroutineContext.ensureActive()
                if (entry.status != missingStatus && entry.status != FolderDiffStatus.MODIFIED) continue
                val normRel = com.example.core.fs.BoundedZipIo.normalizeInternalPath(entry.relativePath)
                if (normRel.isEmpty()) continue
                val srcFile = File(srcRoot, normRel)
                val dstFile = File(dstRoot, normRel)
                if (!SafePathGuard.isWithinBase(srcRoot, srcFile) || !SafePathGuard.isWithinBase(dstRoot, dstFile)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                if (entry.isDirectory || srcFile.isDirectory) {
                    if (!dstFile.exists()) dstFile.mkdirs()
                    continue
                }
                if (!srcFile.isFile) continue
                val parent = dstFile.parentFile ?: continue
                if (!parent.exists() && !parent.mkdirs()) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
                val expectedBytes = srcFile.length()
                AtomicFileOps.checkFreeSpace(parent, expectedBytes + 4096L)
                val tmp = AtomicFileOps.tempFileFor(dstFile, uniqueNonce = true)
                try {
                    var written = 0L
                    FileInputStream(srcFile).use { input ->
                        java.io.FileOutputStream(tmp).use { output ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val r = input.read(copyBuf)
                                if (r <= 0) break
                                output.write(copyBuf, 0, r)
                                written += r
                            }
                            output.flush()
                        }
                    }
                    if (written != expectedBytes) {
                        throw FileOperationException(FileOpError.IoFailure)
                    }
                    AtomicFileOps.syncFile(tmp)
                    AtomicFileOps.replaceAtomically(tmp, dstFile)
                    runCatching { dstFile.setLastModified(srcFile.lastModified()) }
                    syncedFiles++
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(tmp)
                    throw t
                }
            }
            syncedFiles
        }
    }

    private data class TreeMeta(val isDir: Boolean, val size: Long, val lastModified: Long)

    private suspend fun collectRelativeTree(root: File): Map<String, TreeMeta> {
        val map = LinkedHashMap<String, TreeMeta>()
        val visited = HashSet<String>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(root to 0)
        val rootCanon = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)

        while (stack.isNotEmpty() && map.size < MAX_FOLDER_COMPARE_ENTRIES) {
            coroutineContext.ensureActive()
            val (dir, depth) = stack.removeLast()
            if (depth > MAX_FOLDER_COMPARE_DEPTH) continue
            if (SafePathGuard.isRestrictedAndroidPath(dir.path)) continue
            val canon = runCatching { dir.canonicalPath }.getOrNull() ?: continue
            if (!visited.add(canon)) continue
            dir.listFiles().orEmpty().forEach { child ->
                if (map.size >= MAX_FOLDER_COMPARE_ENTRIES) return@forEach
                if (SafePathGuard.isRestrictedAndroidPath(child.path)) return@forEach
                if (SafePathGuard.isSymlink(child)) return@forEach
                val childCanon = runCatching { child.canonicalPath }.getOrNull() ?: return@forEach
                val rel = childCanon.removePrefix(rootCanon).trimStart(File.separatorChar).replace(File.separatorChar, '/')
                if (rel.isEmpty()) return@forEach
                map[rel] = TreeMeta(
                    isDir = child.isDirectory,
                    size = if (child.isFile) child.length() else 0L,
                    lastModified = child.lastModified()
                )
                if (child.isDirectory) {
                    stack.addLast(child to (depth + 1))
                }
            }
        }
        return map
    }

    private fun quickBytesEqual(a: File, b: File): Boolean = runCatching {
        if (a.length() != b.length()) return@runCatching false
        val bufA = ByteArray(IO_BUFFER_SIZE)
        val bufB = ByteArray(IO_BUFFER_SIZE)
        FileInputStream(a).use { inA ->
            FileInputStream(b).use { inB ->
                while (true) {
                    val rA = inA.read(bufA)
                    val rB = inB.read(bufB)
                    if (rA != rB) return@runCatching false
                    if (rA <= 0) return@runCatching true
                    for (i in 0 until rA) {
                        if (bufA[i] != bufB[i]) return@runCatching false
                    }
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }.getOrDefault(false)

    // =========================================================================
    // P6 — Advanced Properties & Metadata Inspection
    // =========================================================================

    suspend fun inspectAdvancedMetadata(item: FileItem): List<MetadataEntry> = withContext(Dispatchers.IO) {
        if (item.isDirectory) return@withContext emptyList()
        val file = File(item.path)
        if (!file.exists() || !file.isFile) {
            return@withContext listOf(MetadataEntry("Status", "Unavailable", MetadataStatus.UNAVAILABLE))
        }
        val entries = mutableListOf<MetadataEntry>()

        // Header format detection
        val detectedArchive = ArchiveFormatSniffer.sniffFile(file)
        if (detectedArchive != ArchiveFormat.UNKNOWN) {
            entries.add(MetadataEntry("Format (header)", detectedArchive.displayLabel, MetadataStatus.VERIFIED, mono = true))
        } else {
            val headBuf = ByteArray(ImageFormatSniffer.HEADER_SNIFF_BYTES)
            val headRead = runCatching { FileInputStream(file).use { it.read(headBuf) } }.getOrDefault(0)
            if (headRead > 0) {
                val imgFmt = ImageFormatSniffer.sniffFormat(headBuf, headRead)
                if (imgFmt != ImageFormat.UNKNOWN) {
                    entries.add(MetadataEntry("Format (header)", imgFmt.name, MetadataStatus.VERIFIED, mono = true))
                }
            }
        }

        when (item.kind) {
            FileKind.IMAGE -> inspectImageMetadata(file, entries)
            FileKind.AUDIO, FileKind.VIDEO -> inspectMediaMetadata(file, item.kind == FileKind.VIDEO, entries)
            FileKind.PDF -> inspectPdfMetadata(file, entries)
            FileKind.ARCHIVE -> {
                entries.add(
                    MetadataEntry(
                        "Extract support",
                        if (detectedArchive.canExtract) "Supported (native)" else "Unsupported format",
                        if (detectedArchive.canExtract) MetadataStatus.VERIFIED else MetadataStatus.UNSUPPORTED
                    )
                )
            }
            else -> Unit
        }
        entries
    }

    private fun inspectImageMetadata(file: File, out: MutableList<MetadataEntry>) {
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                out.add(MetadataEntry("Dimensions", "${opts.outWidth} × ${opts.outHeight} px", MetadataStatus.VERIFIED, mono = true))
            } else {
                out.add(MetadataEntry("Dimensions", "Unavailable", MetadataStatus.UNAVAILABLE))
            }
            if (!opts.outMimeType.isNullOrBlank()) {
                out.add(MetadataEntry("Decoded MIME", opts.outMimeType, MetadataStatus.VERIFIED, mono = true))
            }
        }
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            val orient = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
            val orientLabel = when (orient) {
                ExifInterface.ORIENTATION_NORMAL -> "Normal (0°)"
                ExifInterface.ORIENTATION_ROTATE_90 -> "Rotate 90°"
                ExifInterface.ORIENTATION_ROTATE_180 -> "Rotate 180°"
                ExifInterface.ORIENTATION_ROTATE_270 -> "Rotate 270°"
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> "Flipped horizontal"
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> "Flipped vertical"
                else -> null
            }
            if (orientLabel != null) out.add(MetadataEntry("EXIF Orientation", orientLabel, MetadataStatus.VERIFIED))
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)
            val make = exif.getAttribute(ExifInterface.TAG_MAKE)
            if (!make.isNullOrBlank() || !model.isNullOrBlank()) {
                out.add(MetadataEntry("Camera", listOfNotNull(make, model).joinToString(" ").trim(), MetadataStatus.VERIFIED))
            }
            val dateTaken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            if (!dateTaken.isNullOrBlank()) {
                out.add(MetadataEntry("Captured", dateTaken, MetadataStatus.VERIFIED, mono = true))
            }
        }
    }

    private fun inspectMediaMetadata(file: File, isVideo: Boolean, out: MutableList<MetadataEntry>) {
        val mmr = MediaMetadataRetriever()
        runCatching {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { ms ->
                out.add(MetadataEntry("Duration", FileTypeClassifier.formatDuration(ms), MetadataStatus.VERIFIED, mono = true))
            }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { bps ->
                out.add(MetadataEntry("Bitrate", "${bps / 1000L} kbps", MetadataStatus.VERIFIED, mono = true))
            }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.let { mime ->
                out.add(MetadataEntry("Container MIME", mime, MetadataStatus.VERIFIED, mono = true))
            }
            if (isVideo) {
                val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                if (!w.isNullOrBlank() && !h.isNullOrBlank()) {
                    out.add(MetadataEntry("Resolution", "${w} × ${h} px", MetadataStatus.VERIFIED, mono = true))
                }
            } else {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let {
                    out.add(MetadataEntry("Title", it, MetadataStatus.VERIFIED))
                }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let {
                    out.add(MetadataEntry("Artist", it, MetadataStatus.VERIFIED))
                }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let {
                    out.add(MetadataEntry("Album", it, MetadataStatus.VERIFIED))
                }
            }
        }.onFailure {
            out.add(MetadataEntry("Media metadata", "Unavailable", MetadataStatus.UNAVAILABLE))
        }
        runCatching { mmr.release() }
    }

    private fun inspectPdfMetadata(file: File, out: MutableList<MetadataEntry>) {
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    out.add(MetadataEntry("Pages", renderer.pageCount.toString(), MetadataStatus.VERIFIED, mono = true))
                }
            }
        }.onFailure {
            out.add(MetadataEntry("PDF pages", "Unavailable", MetadataStatus.UNAVAILABLE))
        }
    }
}
