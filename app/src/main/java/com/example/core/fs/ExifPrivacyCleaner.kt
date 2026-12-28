package com.example.core.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ImageMetadataSummary(
    val format: ImageFormat,
    val supportsLosslessClean: Boolean,
    val hasExif: Boolean = false,
    val hasGpsHint: Boolean = false,
    val hasXmp: Boolean = false,
    val hasIptcOrComments: Boolean = false,
    val removableMetadataBytes: Long = 0L
) {
    val hasAnyRemovableMetadata: Boolean
        get() = hasExif || hasXmp || hasIptcOrComments || removableMetadataBytes > 0L
}

data class ExifCleanResult(
    val outputFile: File,
    val removedBytes: Long,
    val format: ImageFormat
)

/**
 * Pure-JVM 100% lossless privacy metadata inspector & stripper for JPEG, PNG, and WebP images.
 *
 * Strips camera EXIF, GPS coordinates, XMP packets, IPTC/Photoshop blocks, and text comments
 * directly at the container/chunk level WITHOUT decoding or recompressing pixel bitstreams
 * (zero generation loss, preserves ICC color profiles, bounded memory).
 */
object ExifPrivacyCleaner {

    private val PNG_SIG = byteArrayOf(
        0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(),
        0x0D, 0x0A, 0x1A, 0x0A
    )

    private val STRIPPED_PNG_CHUNKS = setOf("eXIf", "tEXt", "zTXt", "iTXt", "tIME")

    fun inspectFile(file: File): ImageMetadataSummary {
        if (!file.exists() || !file.isFile || file.length() < 12L) {
            return ImageMetadataSummary(ImageFormat.UNKNOWN, supportsLosslessClean = false)
        }
        val header = ByteArray(ImageFormatSniffer.HEADER_SNIFF_BYTES)
        val headerLen = runCatching { FileInputStream(file).use { it.read(header) } }.getOrDefault(0)
        val fmt = ImageFormatSniffer.sniffFormat(header, headerLen)
        return when (fmt) {
            ImageFormat.JPEG -> inspectJpeg(file)
            ImageFormat.PNG -> inspectPng(file)
            ImageFormat.WEBP -> inspectWebp(file)
            else -> ImageMetadataSummary(fmt, supportsLosslessClean = false)
        }
    }

    /**
     * Losslessly strips privacy metadata from [sourceFile] and writes the cleaned image atomically
     * to [destinationFile] (which may equal [sourceFile] for safe in-place replacement).
     */
    fun cleanImageLossless(
        sourceFile: File,
        destinationFile: File,
        checkActive: () -> Unit = {}
    ): Result<ExifCleanResult> = runCatching {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw FileOperationException(FileOpError.NotFound)
        }
        if (SafePathGuard.isRestrictedAndroidPath(sourceFile.path) ||
            SafePathGuard.isRestrictedAndroidPath(destinationFile.path)
        ) {
            throw FileOperationException(FileOpError.RestrictedPath)
        }
        val header = ByteArray(ImageFormatSniffer.HEADER_SNIFF_BYTES)
        val headerLen = FileInputStream(sourceFile).use { it.read(header) }
        val fmt = ImageFormatSniffer.sniffFormat(header, headerLen)
        if (fmt != ImageFormat.JPEG && fmt != ImageFormat.PNG && fmt != ImageFormat.WEBP) {
            throw FileOperationException(FileOpError.TypeMismatch)
        }

        val parent = destinationFile.parentFile
            ?: throw FileOperationException(FileOpError.DirectoryNotAccessible)
        if (!parent.exists() && !parent.mkdirs()) {
            throw FileOperationException(FileOpError.DirectoryNotAccessible)
        }
        AtomicFileOps.checkFreeSpace(parent, sourceFile.length().coerceAtLeast(4096L))

        val beforeSize = sourceFile.length()
        val tmp = AtomicFileOps.tempFileFor(destinationFile, uniqueNonce = true)
        try {
            BufferedInputStream(FileInputStream(sourceFile), 32 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 32 * 1024).use { output ->
                    when (fmt) {
                        ImageFormat.JPEG -> stripJpegStream(input, output, checkActive)
                        ImageFormat.PNG -> stripPngStream(input, output, checkActive)
                        ImageFormat.WEBP -> stripWebpFile(sourceFile, output, checkActive)
                        else -> throw FileOperationException(FileOpError.TypeMismatch)
                    }
                    output.flush()
                }
            }
            AtomicFileOps.syncFile(tmp)
            AtomicFileOps.replaceAtomically(tmp, destinationFile)
            val afterSize = destinationFile.length()
            ExifCleanResult(
                outputFile = destinationFile,
                removedBytes = (beforeSize - afterSize).coerceAtLeast(0L),
                format = fmt
            )
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }

    private fun inspectJpeg(file: File): ImageMetadataSummary {
        var hasExif = false
        var hasGps = false
        var hasXmp = false
        var hasIptcOrCom = false
        var removable = 0L

        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { din ->
                if (din.readUnsignedByte() != 0xFF || din.readUnsignedByte() != 0xD8) return@use
                while (true) {
                    var b = din.read()
                    if (b < 0) break
                    while (b != 0xFF) {
                        b = din.read()
                        if (b < 0) return@use
                    }
                    while (b == 0xFF) {
                        b = din.read()
                        if (b < 0) return@use
                    }
                    val marker = b
                    if (marker == 0xD9 || marker == 0xDA) break // EOI or SOS (compressed pixels start)
                    if (marker == 0x01 || marker in 0xD0..0xD8) continue

                    val segLen = din.readUnsignedShort()
                    if (segLen < 2) break
                    val payloadLen = segLen - 2
                    if (marker == 0xE1 || marker == 0xED || marker == 0xFE) {
                        val probeLen = minOf(payloadLen, 8192)
                        val probe = ByteArray(probeLen)
                        din.readFully(probe)
                        val rem = payloadLen - probeLen
                        if (rem > 0) skipExact(din, rem.toLong())

                        when (marker) {
                            0xE1 -> {
                                if (startsWithAscii(probe, "Exif\u0000\u0000")) {
                                    hasExif = true
                                    removable += (segLen + 2)
                                    if (containsGpsIfdTag(probe)) hasGps = true
                                } else if (startsWithAscii(probe, "http://ns.adobe.com/xap/") ||
                                    startsWithAscii(probe, "http://ns.adobe.com/xmp/")
                                ) {
                                    hasXmp = true
                                    removable += (segLen + 2)
                                }
                            }
                            0xED, 0xFE -> {
                                hasIptcOrCom = true
                                removable += (segLen + 2)
                            }
                        }
                    } else {
                        skipExact(din, payloadLen.toLong())
                    }
                }
            }
        }
        return ImageMetadataSummary(
            format = ImageFormat.JPEG,
            supportsLosslessClean = true,
            hasExif = hasExif,
            hasGpsHint = hasGps,
            hasXmp = hasXmp,
            hasIptcOrComments = hasIptcOrCom,
            removableMetadataBytes = removable
        )
    }

    private fun stripJpegStream(input: InputStream, output: OutputStream, checkActive: () -> Unit) {
        val din = DataInputStream(input)
        val dout = DataOutputStream(output)
        if (din.readUnsignedByte() != 0xFF || din.readUnsignedByte() != 0xD8) {
            throw FileOperationException(FileOpError.IoFailure)
        }
        dout.writeByte(0xFF)
        dout.writeByte(0xD8)

        val copyBuf = ByteArray(32 * 1024)
        while (true) {
            checkActive()
            val first = din.read()
            if (first < 0) break
            if (first != 0xFF) {
                dout.write(first)
                continue
            }
            var marker = din.read()
            while (marker == 0xFF) {
                marker = din.read()
            }
            if (marker < 0) break

            if (marker == 0xD9) {
                dout.writeByte(0xFF)
                dout.writeByte(0xD9)
                break
            }
            if (marker == 0xDA) {
                // Start of Scan: copy SOS header and entire entropy-coded image stream untouched
                dout.writeByte(0xFF)
                dout.writeByte(0xDA)
                while (true) {
                    checkActive()
                    val r = din.read(copyBuf)
                    if (r <= 0) break
                    dout.write(copyBuf, 0, r)
                }
                break
            }
            if (marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD8) {
                dout.writeByte(0xFF)
                dout.writeByte(marker)
                continue
            }

            val segLen = din.readUnsignedShort()
            if (segLen < 2) throw FileOperationException(FileOpError.IoFailure)
            val payloadLen = segLen - 2
            val payload = ByteArray(payloadLen)
            din.readFully(payload)

            val shouldStrip = when (marker) {
                0xFE -> true // JPEG Comment
                0xED -> true // APP13 Photoshop / IPTC
                0xE1 -> {
                    startsWithAscii(payload, "Exif\u0000\u0000") ||
                        startsWithAscii(payload, "http://ns.adobe.com/xap/") ||
                        startsWithAscii(payload, "http://ns.adobe.com/xmp/")
                }
                else -> false // Keep APP0 (JFIF), APP2 (ICC color profile), APP14 (Adobe color), DQT, DHT, SOF, etc.
            }

            if (shouldStrip) {
                // If stripping EXIF that carried a non-1 Orientation tag, emit a minimal 1-tag Orientation EXIF
                // segment (zero camera/GPS/timestamp info) so portrait photos keep their visual upright orientation!
                if (marker == 0xE1 && startsWithAscii(payload, "Exif\u0000\u0000")) {
                    val orientation = readExifOrientation(payload)
                    if (orientation in 2..8) {
                        val minimalExif = buildMinimalOrientationExifApp1(orientation)
                        dout.writeByte(0xFF)
                        dout.writeByte(0xE1)
                        dout.writeShort(minimalExif.size + 2)
                        dout.write(minimalExif)
                    }
                }
            } else {
                dout.writeByte(0xFF)
                dout.writeByte(marker)
                dout.writeShort(segLen)
                dout.write(payload)
            }
        }
    }

    private fun inspectPng(file: File): ImageMetadataSummary {
        var hasExif = false
        var hasXmp = false
        var hasText = false
        var removable = 0L

        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { din ->
                val sig = ByteArray(8)
                din.readFully(sig)
                if (!sig.contentEquals(PNG_SIG)) return@use
                while (true) {
                    val len = try {
                        din.readInt()
                    } catch (_: EOFException) {
                        break
                    }
                    if (len < 0 || len > 128 * 1024 * 1024) break
                    val typeBytes = ByteArray(4).also { din.readFully(it) }
                    val type = String(typeBytes, Charsets.US_ASCII)
                    if (type in STRIPPED_PNG_CHUNKS) {
                        val probeLen = minOf(len, 256)
                        val probe = ByteArray(probeLen).also { din.readFully(it) }
                        if (len > probeLen) skipExact(din, (len - probeLen).toLong())
                        skipExact(din, 4L) // CRC
                        removable += (12L + len)
                        when {
                            type == "eXIf" -> hasExif = true
                            String(probe, Charsets.ISO_8859_1).contains("XML:com.adobe.xmp") -> hasXmp = true
                            else -> hasText = true
                        }
                    } else {
                        skipExact(din, len.toLong() + 4L)
                    }
                    if (type == "IEND") break
                }
            }
        }
        return ImageMetadataSummary(
            format = ImageFormat.PNG,
            supportsLosslessClean = true,
            hasExif = hasExif,
            hasXmp = hasXmp,
            hasIptcOrComments = hasText,
            removableMetadataBytes = removable
        )
    }

    private fun stripPngStream(input: InputStream, output: OutputStream, checkActive: () -> Unit) {
        val din = DataInputStream(input)
        val dout = DataOutputStream(output)
        val sig = ByteArray(8)
        din.readFully(sig)
        if (!sig.contentEquals(PNG_SIG)) throw FileOperationException(FileOpError.IoFailure)
        dout.write(sig)

        val buf = ByteArray(32 * 1024)
        while (true) {
            checkActive()
            val len = try {
                din.readInt()
            } catch (_: EOFException) {
                break
            }
            if (len < 0 || len > 256 * 1024 * 1024) throw FileOperationException(FileOpError.IoFailure)
            val typeBytes = ByteArray(4).also { din.readFully(it) }
            val type = String(typeBytes, Charsets.US_ASCII)
            if (type in STRIPPED_PNG_CHUNKS) {
                skipExact(din, len.toLong() + 4L)
            } else {
                dout.writeInt(len)
                dout.write(typeBytes)
                var rem = len + 4 // data + 4-byte CRC
                while (rem > 0) {
                    checkActive()
                    val r = din.read(buf, 0, minOf(buf.size, rem))
                    if (r <= 0) throw FileOperationException(FileOpError.IoFailure)
                    dout.write(buf, 0, r)
                    rem -= r
                }
            }
            if (type == "IEND") break
        }
    }

    private fun inspectWebp(file: File): ImageMetadataSummary {
        var hasExif = false
        var hasXmp = false
        var hasGps = false
        var removable = 0L

        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { din ->
                val hdr = ByteArray(12).also { din.readFully(it) }
                if (!startsWithAscii(hdr, "RIFF") || String(hdr, 8, 4, Charsets.US_ASCII) != "WEBP") return@use
                while (true) {
                    val fourCcBytes = ByteArray(4)
                    val r = din.read(fourCcBytes)
                    if (r < 4) break
                    val fourCc = String(fourCcBytes, Charsets.US_ASCII)
                    val sizeBytes = ByteArray(4).also { din.readFully(it) }
                    val chunkSize = ByteBuffer.wrap(sizeBytes).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val padded = chunkSize + (chunkSize and 1L)
                    if (fourCc == "EXIF" || fourCc == "XMP ") {
                        val probeLen = minOf(chunkSize, 8192L).toInt()
                        val probe = ByteArray(probeLen).also { din.readFully(it) }
                        if (padded > probeLen) skipExact(din, padded - probeLen)
                        removable += (8L + padded)
                        if (fourCc == "EXIF") {
                            hasExif = true
                            if (containsGpsIfdTag(probe)) hasGps = true
                        } else {
                            hasXmp = true
                        }
                    } else {
                        skipExact(din, padded)
                    }
                }
            }
        }
        return ImageMetadataSummary(
            format = ImageFormat.WEBP,
            supportsLosslessClean = true,
            hasExif = hasExif,
            hasGpsHint = hasGps,
            hasXmp = hasXmp,
            removableMetadataBytes = removable
        )
    }

    private fun stripWebpFile(sourceFile: File, output: OutputStream, checkActive: () -> Unit) {
        if (sourceFile.length() > 128L * 1024L * 1024L) {
            throw FileOperationException(FileOpError.FileTooLarge)
        }
        val keptChunks = ByteArrayOutputStream()
        DataInputStream(BufferedInputStream(FileInputStream(sourceFile), 32 * 1024)).use { din ->
            val hdr = ByteArray(12).also { din.readFully(it) }
            if (!startsWithAscii(hdr, "RIFF") || String(hdr, 8, 4, Charsets.US_ASCII) != "WEBP") {
                throw FileOperationException(FileOpError.IoFailure)
            }
            while (true) {
                checkActive()
                val fourCcBytes = ByteArray(4)
                val r = din.read(fourCcBytes)
                if (r < 4) break
                val fourCc = String(fourCcBytes, Charsets.US_ASCII)
                val sizeBytes = ByteArray(4).also { din.readFully(it) }
                val chunkSize = ByteBuffer.wrap(sizeBytes).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                if (chunkSize > 128L * 1024L * 1024L) throw FileOperationException(FileOpError.FileTooLarge)
                val padded = (chunkSize + (chunkSize and 1L)).toInt()
                if (fourCc == "EXIF" || fourCc == "XMP ") {
                    skipExact(din, padded.toLong())
                } else {
                    val payload = ByteArray(padded).also { din.readFully(it) }
                    if (fourCc == "VP8X" && payload.isNotEmpty()) {
                        // Clear EXIF (0x08) and XMP (0x04) feature flags in VP8X header byte 0
                        payload[0] = (payload[0].toInt() and (0x08 or 0x04).inv()).toByte()
                    }
                    keptChunks.write(fourCcBytes)
                    keptChunks.write(sizeBytes)
                    keptChunks.write(payload)
                }
            }
        }
        val chunksBytes = keptChunks.toByteArray()
        val riffPayloadSize = 4 + chunksBytes.size
        output.write("RIFF".toByteArray(Charsets.US_ASCII))
        output.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(riffPayloadSize).array())
        output.write("WEBP".toByteArray(Charsets.US_ASCII))
        output.write(chunksBytes)
    }

    private fun startsWithAscii(bytes: ByteArray, prefix: String): Boolean {
        if (bytes.size < prefix.length) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i].code.toByte()) return false
        }
        return true
    }

    /**
     * Checks TIFF IFD0 inside an EXIF payload for GPSInfoIFDPointer tag `0x8825` and/or
     * Orientation tag `0x0112`.
     */
    private fun containsGpsIfdTag(probe: ByteArray): Boolean {
        val tiffStart = if (startsWithAscii(probe, "Exif\u0000\u0000")) 6 else 0
        if (probe.size < tiffStart + 14) return false
        val order = when {
            probe[tiffStart] == 'I'.code.toByte() && probe[tiffStart + 1] == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            probe[tiffStart] == 'M'.code.toByte() && probe[tiffStart + 1] == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> return false
        }
        val bb = ByteBuffer.wrap(probe, tiffStart, probe.size - tiffStart).order(order)
        if ((bb.getShort(2).toInt() and 0xFFFF) != 0x002A) return false
        val ifdOffset = bb.getInt(4)
        if (ifdOffset < 8 || ifdOffset + 2 > bb.limit()) return false
        val count = bb.getShort(ifdOffset).toInt() and 0xFFFF
        var pos = ifdOffset + 2
        for (i in 0 until minOf(count, 128)) {
            if (pos + 12 > bb.limit()) break
            val tag = bb.getShort(pos).toInt() and 0xFFFF
            if (tag == 0x8825) return true // GPSInfoIFDPointer
            pos += 12
        }
        return false
    }

    private fun readExifOrientation(exifPayload: ByteArray): Int {
        if (exifPayload.size < 20 || !startsWithAscii(exifPayload, "Exif\u0000\u0000")) return 1
        val tiffStart = 6
        val order = when {
            exifPayload[tiffStart] == 'I'.code.toByte() && exifPayload[tiffStart + 1] == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            exifPayload[tiffStart] == 'M'.code.toByte() && exifPayload[tiffStart + 1] == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> return 1
        }
        return runCatching {
            val bb = ByteBuffer.wrap(exifPayload, tiffStart, exifPayload.size - tiffStart).order(order)
            if ((bb.getShort(2).toInt() and 0xFFFF) != 0x002A) return 1
            val ifdOffset = bb.getInt(4)
            if (ifdOffset < 8 || ifdOffset + 2 > bb.limit()) return 1
            val count = bb.getShort(ifdOffset).toInt() and 0xFFFF
            var pos = ifdOffset + 2
            for (i in 0 until minOf(count, 128)) {
                if (pos + 12 > bb.limit()) break
                val tag = bb.getShort(pos).toInt() and 0xFFFF
                if (tag == 0x0112) {
                    return (bb.getShort(pos + 8).toInt() and 0xFFFF).coerceIn(1, 8)
                }
                pos += 12
            }
            1
        }.getOrDefault(1)
    }

    private fun buildMinimalOrientationExifApp1(orientation: Int): ByteArray {
        // Exif\0\0 (6B) + Big-endian TIFF header "MM\0*\0\0\0\8" (8B) + 1 IFD entry (2 + 12 + 4 = 18B) = 32 bytes
        val bb = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        bb.put("Exif\u0000\u0000".toByteArray(Charsets.US_ASCII))
        bb.put('M'.code.toByte()).put('M'.code.toByte())
        bb.putShort(0x002A)
        bb.putInt(8) // IFD0 offset
        bb.putShort(1) // 1 entry
        bb.putShort(0x0112) // Orientation tag
        bb.putShort(3) // SHORT type
        bb.putInt(1) // count = 1
        bb.putShort(orientation.toShort())
        bb.putShort(0) // padding
        bb.putInt(0) // next IFD offset = 0
        return bb.array()
    }

    private fun skipExact(din: DataInputStream, bytes: Long) {
        var rem = bytes
        val sink = ByteArray(8192)
        while (rem > 0L) {
            val skipped = din.skip(rem)
            if (skipped > 0L) {
                rem -= skipped
            } else {
                val r = din.read(sink, 0, minOf(rem, sink.size.toLong()).toInt())
                if (r <= 0) throw EOFException("Unexpected EOF while skipping metadata")
                rem -= r
            }
        }
    }
}
