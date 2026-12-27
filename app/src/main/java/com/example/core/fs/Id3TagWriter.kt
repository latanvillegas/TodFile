package com.example.core.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Locale

data class AudioTagData(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val year: String = "",
    val track: String = "",
    val disc: String = "",
    val composer: String = "",
    val artworkBytes: ByteArray? = null,
    val artworkMime: String = "image/jpeg",
    val canWrite: Boolean = false
)

/**
 * Pure-JVM ID3v2.3 / ID3v2.4 safe reader and writer for MP3 files, plus atomic
 * local sidecar cover art management for read-only containers (WAV, M4A, FLAC, OGG, OPUS, AAC).
 * - Preserves ALL unknown ID3 frames verbatim.
 * - Never touches MPEG audio payload bytes.
 * - Writes via AtomicFileOps temp file, verifies audio payload length matches original, then swaps.
 * - Non-MP3 formats keep container headers strictly untouched while supporting exact sidecar covers.
 */
object Id3TagWriter {
    private val KNOWN_TEXT_IDS = setOf("TIT2", "TPE1", "TALB", "TPE2", "TCON", "TYER", "TDRC", "TRCK", "TPOS", "TCOM")
    private const val MAX_HEADER_BYTES = 16 * 1024 * 1024
    private const val MAX_ARTWORK_BYTES = 8 * 1024 * 1024

    fun isWritableFormat(file: File): Boolean = file.extension.equals("mp3", ignoreCase = true)

    fun canWriteSidecarArtwork(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val parent = file.parentFile ?: return false
        return parent.exists() && parent.isDirectory && parent.canWrite() && file.nameWithoutExtension.isNotBlank()
    }

    fun sniffImageMime(bytes: ByteArray): String {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) return "image/png"
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return "image/webp"
        if (bytes.size >= 4 &&
            bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()
        ) return "image/gif"
        if (bytes.size >= 2 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
            return "image/bmp"
        }
        if (bytes.size >= 12 &&
            bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
        ) {
            val brand = String(bytes, 8, 4, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            if (brand == "avif" || brand == "avis") return "image/avif"
            if (brand == "heic" || brand == "heix" || brand == "mif1" || brand == "msf1") return "image/heic"
        }
        return "image/jpeg"
    }

    private fun extensionForMime(mime: String): String = when (mime.trim().lowercase(Locale.ROOT)) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/avif" -> "avif"
        "image/heic", "image/heif" -> "heic"
        "image/bmp" -> "bmp"
        else -> "jpg"
    }

    private fun findExactSidecars(audioFile: File): List<File> {
        val parent = audioFile.parentFile ?: return emptyList()
        if (!parent.exists() || !parent.isDirectory) return emptyList()
        val base = audioFile.nameWithoutExtension
        if (base.isBlank()) return emptyList()
        val found = LinkedHashSet<File>()
        for (ext in AudioArtworkRules.SIDECAR_EXTENSIONS) {
            for (variant in listOf(ext, ext.uppercase(Locale.ROOT))) {
                val candidate = File(parent, "$base.$variant")
                if (candidate.isFile) {
                    found.add(runCatching { candidate.canonicalFile }.getOrDefault(candidate))
                }
            }
        }
        val names = runCatching { parent.list() }.getOrNull()
        if (names != null && names.size <= 4096) {
            for (name in names) {
                val dot = name.lastIndexOf('.')
                if (dot <= 0 || dot >= name.length - 1) continue
                val stem = name.substring(0, dot)
                val ext = name.substring(dot + 1)
                if (AudioArtworkRules.matchesExactTrackSidecar(base, stem, ext)) {
                    val candidate = File(parent, name)
                    if (candidate.isFile) {
                        found.add(runCatching { candidate.canonicalFile }.getOrDefault(candidate))
                    }
                }
            }
        }
        return found.toList()
    }

    fun readSidecarArtwork(audioFile: File): Pair<String, ByteArray>? = runCatching {
        val match = findExactSidecars(audioFile)
            .firstOrNull { it.length() in 16L..MAX_ARTWORK_BYTES.toLong() }
            ?: return null
        val bytes = match.readBytes()
        if (bytes.isEmpty()) null else sniffImageMime(bytes) to bytes
    }.getOrNull()

    suspend fun writeSidecarArtwork(
        audioFile: File,
        artworkBytes: ByteArray,
        mime: String = sniffImageMime(artworkBytes)
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!audioFile.exists() || !audioFile.isFile) throw FileOperationException(FileOpError.NotFound)
            val parent = audioFile.parentFile ?: throw FileOperationException(FileOpError.DirectoryNotAccessible)
            if (!parent.exists() || !parent.isDirectory || !parent.canWrite()) {
                throw FileOperationException(FileOpError.PermissionDenied)
            }
            val base = audioFile.nameWithoutExtension
            if (base.isBlank()) throw FileOperationException(FileOpError.InvalidName)
            if (artworkBytes.isEmpty() || artworkBytes.size > MAX_ARTWORK_BYTES) {
                throw FileOperationException(FileOpError.FileTooLarge)
            }
            val ext = extensionForMime(mime)
            val target = File(parent, "$base.$ext")
            val priorSidecars = findExactSidecars(audioFile)
            val tmp = AtomicFileOps.tempFileFor(target)
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(artworkBytes)
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                AtomicFileOps.replaceAtomically(tmp, target)
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tmp)
                throw t
            }
            val targetCanonical = runCatching { target.canonicalFile }.getOrDefault(target)
            for (old in priorSidecars) {
                val oldCanonical = runCatching { old.canonicalFile }.getOrDefault(old)
                if (oldCanonical != targetCanonical) {
                    runCatching { old.delete() }
                }
            }
            target
        }
    }

    suspend fun removeSidecarArtwork(audioFile: File): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (!audioFile.exists() || !audioFile.isFile) throw FileOperationException(FileOpError.NotFound)
            val targets = findExactSidecars(audioFile)
            var removed = 0
            for (f in targets) {
                if (runCatching { f.delete() }.getOrDefault(false)) removed++
            }
            removed
        }
    }

    suspend fun readMp3Tags(file: File): Result<AudioTagData> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            val inspected = inspectId3HeaderForWrite(file)
            val parsed = when (inspected) {
                is HeaderInspection.None -> return@runCatching AudioTagData(canWrite = isWritableFormat(file))
                is HeaderInspection.Safe -> inspected.header
                is HeaderInspection.Unsafe -> throw FileOperationException(FileOpError.ArchiveCorrupted)
            }
            var title = ""; var artist = ""; var album = ""; var albumArtist = ""
            var genre = ""; var year = ""; var track = ""; var disc = ""; var composer = ""
            var artBytes: ByteArray? = null
            var artMime = "image/jpeg"

            for (frame in parsed.frames) {
                val id = frame.id
                val payload = frame.payload
                when (id) {
                    "TIT2" -> title = decodeTextFrame(payload)
                    "TPE1" -> artist = decodeTextFrame(payload)
                    "TALB" -> album = decodeTextFrame(payload)
                    "TPE2" -> albumArtist = decodeTextFrame(payload)
                    "TCON" -> genre = decodeTextFrame(payload)
                    "TYER", "TDRC" -> if (year.isEmpty()) year = decodeTextFrame(payload)
                    "TRCK" -> track = decodeTextFrame(payload)
                    "TPOS" -> disc = decodeTextFrame(payload)
                    "TCOM" -> composer = decodeTextFrame(payload)
                    "APIC" -> {
                        val pic = decodeApic(payload)
                        if (pic != null && artBytes == null) {
                            artMime = pic.first
                            artBytes = pic.second
                        }
                    }
                }
            }
            AudioTagData(
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                genre = genre,
                year = year,
                track = track,
                disc = disc,
                composer = composer,
                artworkBytes = artBytes,
                artworkMime = artMime,
                canWrite = isWritableFormat(file)
            )
        }
    }

    /**
     * Read-only bounded extractor for ID3v2 USLT (unsynchronized lyrics) frame.
     * Never writes to disk or mutates audio payload.
     */
    fun readMp3Lyrics(file: File): String? = runCatching {
        if (!isWritableFormat(file) || !file.exists() || !file.isFile) return null
        val parsed = parseId3Header(file) ?: return null
        val frame = parsed.frames.firstOrNull { it.id == "USLT" } ?: return null
        decodeUslt(frame.payload)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun decodeUslt(payload: ByteArray): String? {
        if (payload.size <= 4) return null
        val enc = payload[0].toInt() and 0xFF
        val charset = when (enc) {
            1, 2 -> Charsets.UTF_16
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        // Skip encoding (1 byte) + language (3 bytes) + null-terminated content descriptor
        val step = if (enc == 1 || enc == 2) 2 else 1
        var idx = 4
        while (idx + step <= payload.size) {
            val isNull = if (step == 2) payload[idx] == 0.toByte() && payload[idx + 1] == 0.toByte()
            else payload[idx] == 0.toByte()
            idx += step
            if (isNull) break
        }
        if (idx >= payload.size) return null
        val textBytes = payload.copyOfRange(idx, payload.size.coerceAtMost(idx + 512 * 1024))
        return String(textBytes, charset).trim('\u0000', ' ', '\r', '\n').takeIf { it.isNotBlank() }
    }

    suspend fun writeMp3Tags(
        file: File,
        updated: AudioTagData,
        keepArtworkAction: ArtworkEditAction = ArtworkEditAction.KEEP
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isWritableFormat(file)) throw FileOperationException(FileOpError.InvalidName)
            if (!file.exists() || !file.isFile) throw FileOperationException(FileOpError.NotFound)
            if (updated.artworkBytes != null && updated.artworkBytes.size > MAX_ARTWORK_BYTES) {
                throw FileOperationException(FileOpError.FileTooLarge)
            }

            val inspected = inspectId3HeaderForWrite(file)
            val parsed = when (inspected) {
                is HeaderInspection.None -> null
                is HeaderInspection.Safe -> inspected.header
                is HeaderInspection.Unsafe -> throw FileOperationException(FileOpError.ArchiveCorrupted)
            }
            val audioStart = parsed?.totalHeaderSize ?: 0L
            val originalAudioLength = (file.length() - audioStart).coerceAtLeast(0L)
            val version = parsed?.majorVersion?.takeIf { it == 3 || it == 4 } ?: 3

            val newFrames = mutableListOf<Id3Frame>()
            // Preserve unknown frames verbatim including their original 2-byte frame flags
            parsed?.frames?.forEach { frame ->
                if (frame.id !in KNOWN_TEXT_IDS && frame.id != "APIC") {
                    newFrames.add(frame)
                } else if (frame.id == "APIC" && keepArtworkAction == ArtworkEditAction.KEEP) {
                    newFrames.add(frame)
                }
            }

            fun addText(id: String, value: String) {
                val trimmed = value.trim()
                if (trimmed.isNotEmpty()) {
                    newFrames.add(Id3Frame(id, 0, 0, encodeTextFrame(trimmed, version)))
                }
            }
            addText("TIT2", updated.title)
            addText("TPE1", updated.artist)
            addText("TALB", updated.album)
            addText("TPE2", updated.albumArtist)
            addText("TCON", updated.genre)
            addText(if (version == 4) "TDRC" else "TYER", updated.year)
            addText("TRCK", updated.track)
            addText("TPOS", updated.disc)
            addText("TCOM", updated.composer)

            if (keepArtworkAction == ArtworkEditAction.REPLACE && updated.artworkBytes != null) {
                val effectiveMime = updated.artworkMime.ifBlank { sniffImageMime(updated.artworkBytes) }
                newFrames.add(Id3Frame("APIC", 0, 0, encodeApic(effectiveMime, updated.artworkBytes)))
            }

            val framesBytes = ByteArrayOutputStream().apply {
                newFrames.forEach { frame ->
                    val idBytes = frame.id.toByteArray(Charsets.ISO_8859_1)
                    if (idBytes.size == 4) {
                        write(idBytes)
                        if (version == 4) write(encodeSyncSafe(frame.payload.size))
                        else write(encodeInt32BE(frame.payload.size))
                        write(frame.flag1.toInt() and 0xFF)
                        write(frame.flag2.toInt() and 0xFF)
                        write(frame.payload)
                    }
                }
            }.toByteArray()

            val padding = ByteArray(1024)
            val bodySize = framesBytes.size + padding.size
            val header = ByteArray(10).apply {
                this[0] = 'I'.code.toByte()
                this[1] = 'D'.code.toByte()
                this[2] = '3'.code.toByte()
                this[3] = version.toByte()
                this[4] = 0
                this[5] = 0
                System.arraycopy(encodeSyncSafe(bodySize), 0, this, 6, 4)
            }

            val tmp = AtomicFileOps.tempFileFor(file)
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(header)
                    out.write(framesBytes)
                    out.write(padding)
                    RandomAccessFile(file, "r").use { raf ->
                        raf.seek(audioStart)
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val r = raf.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                        }
                    }
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                // Structural verification: MPEG audio byte length must match exactly
                val writtenAudioLen = tmp.length() - (header.size + bodySize)
                if (writtenAudioLen != originalAudioLength) {
                    throw IllegalStateException("Audio payload size mismatch after tag write")
                }
                AtomicFileOps.replaceAtomically(tmp, file)
                Unit
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(tmp)
                throw t
            }
        }
    }

    enum class ArtworkEditAction { KEEP, REPLACE, REMOVE }

    private data class Id3Frame(
        val id: String,
        val flag1: Byte,
        val flag2: Byte,
        val payload: ByteArray
    )

    private data class ParsedHeader(
        val majorVersion: Int,
        val totalHeaderSize: Long,
        val frames: List<Id3Frame>
    )

    private sealed interface HeaderInspection {
        data object None : HeaderInspection
        data class Safe(val header: ParsedHeader) : HeaderInspection
        data object Unsafe : HeaderInspection
    }

    private fun parseId3Header(file: File): ParsedHeader? =
        (inspectId3HeaderForWrite(file) as? HeaderInspection.Safe)?.header

    private fun inspectId3HeaderForWrite(file: File): HeaderInspection {
        FileInputStream(file).use { input ->
            val h = ByteArray(10)
            if (input.read(h) < 10) return HeaderInspection.None
            if (h[0] != 'I'.code.toByte() || h[1] != 'D'.code.toByte() || h[2] != '3'.code.toByte()) {
                return HeaderInspection.None
            }
            val ver = h[3].toInt() and 0xFF
            val headerFlags = h[5].toInt() and 0xFF
            // Reject ID3v2.2, unknown versions, unsynchronisation (0x80), extended header (0x40), or footer (0x10)
            // so we never duplicate a header or corrupt audio payload offsets.
            if (ver != 3 && ver != 4) return HeaderInspection.Unsafe
            if ((headerFlags and 0xD0) != 0) return HeaderInspection.Unsafe
            val size = decodeSyncSafeStrict(h, 6)
            if (size <= 0 || size > MAX_HEADER_BYTES || 10L + size > file.length()) {
                return HeaderInspection.Unsafe
            }
            val body = ByteArray(size)
            var readTotal = 0
            while (readTotal < size) {
                val r = input.read(body, readTotal, size - readTotal)
                if (r <= 0) return HeaderInspection.Unsafe
                readTotal += r
            }
            val frames = mutableListOf<Id3Frame>()
            var pos = 0
            while (pos + 10 <= readTotal) {
                if (body[pos] == 0.toByte()) break // padding starts
                val id = String(body, pos, 4, Charsets.ISO_8859_1)
                if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) return HeaderInspection.Unsafe
                val frameLen = if (ver == 4) resolveV24FrameLen(body, pos, readTotal) else decodeInt32BE(body, pos + 4)
                val f1 = body[pos + 8]
                val f2 = body[pos + 9]
                pos += 10
                if (frameLen < 0 || pos + frameLen > readTotal) return HeaderInspection.Unsafe
                frames.add(Id3Frame(id, f1, f2, body.copyOfRange(pos, pos + frameLen)))
                pos += frameLen
            }
            return HeaderInspection.Safe(ParsedHeader(ver, 10L + size, frames))
        }
    }

    private fun resolveV24FrameLen(body: ByteArray, headerPos: Int, bodyEnd: Int): Int {
        val payloadPos = headerPos + 10
        val max = bodyEnd - payloadPos
        val sync = decodeSyncSafeStrict(body, headerPos + 4)
        val raw = decodeInt32BE(body, headerPos + 4)
        if (sync == raw) return if (sync in 0..max) sync else -1
        val syncOk = sync in 0..max && isValidFrameBoundary(body, payloadPos + sync, bodyEnd)
        val rawOk = raw in 0..max && isValidFrameBoundary(body, payloadPos + raw, bodyEnd)
        if (syncOk && !rawOk) return sync
        if (rawOk && !syncOk) return raw
        if (sync in 0..max) return sync
        if (raw in 0..max) return raw
        return -1
    }

    private fun isValidFrameBoundary(body: ByteArray, offset: Int, bodyEnd: Int): Boolean {
        if (offset == bodyEnd) return true
        if (offset < 0 || offset > bodyEnd) return false
        if (body[offset] == 0.toByte()) return true
        if (offset + 10 > bodyEnd) return false
        for (i in 0..3) {
            val c = body[offset + i].toInt() and 0xFF
            if (!((c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code))) return false
        }
        return true
    }

    private fun decodeTextFrame(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val enc = payload[0].toInt() and 0xFF
        val data = payload.copyOfRange(1, payload.size)
        return when (enc) {
            1 -> String(data, Charsets.UTF_16)
            2 -> String(data, Charsets.UTF_16BE)
            3 -> String(data, Charsets.UTF_8)
            else -> String(data, Charsets.ISO_8859_1)
        }.trim('\u0000', ' ')
    }

    private fun encodeTextFrame(text: String, version: Int): ByteArray {
        val out = ByteArrayOutputStream()
        if (version == 4) {
            out.write(3) // UTF-8
            out.write(text.toByteArray(Charsets.UTF_8))
        } else {
            out.write(1) // UTF-16 with BOM for ID3v2.3 Unicode compatibility
            out.write(0xFF)
            out.write(0xFE)
            out.write(text.toByteArray(Charsets.UTF_16LE))
        }
        return out.toByteArray()
    }

    private fun decodeApic(payload: ByteArray): Pair<String, ByteArray>? {
        if (payload.size < 6) return null
        val enc = payload[0].toInt() and 0xFF
        var idx = 1
        while (idx < payload.size && payload[idx] != 0.toByte()) idx++
        val mime = String(payload, 1, (idx - 1).coerceAtLeast(0), Charsets.ISO_8859_1).ifBlank { "image/jpeg" }
        idx += 2 // skip null + pictureType
        if (enc == 1 || enc == 2) {
            while (idx + 1 < payload.size && !(payload[idx] == 0.toByte() && payload[idx + 1] == 0.toByte())) idx += 2
            idx += 2
        } else {
            while (idx < payload.size && payload[idx] != 0.toByte()) idx++
            idx += 1
        }
        if (idx >= payload.size) return null
        val img = payload.copyOfRange(idx, payload.size)
        return mime.ifBlank { sniffImageMime(img) } to img
    }

    private fun encodeApic(mime: String, imageBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0) // ISO-8859-1 encoding for mime/description
        out.write(mime.toByteArray(Charsets.ISO_8859_1))
        out.write(0) // null terminator
        out.write(3) // Cover (front)
        out.write(0) // empty description null terminator
        out.write(imageBytes)
        return out.toByteArray()
    }

    private fun encodeSyncSafe(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(),
        ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )

    private fun decodeSyncSafeStrict(b: ByteArray, off: Int): Int {
        var v = 0
        for (i in 0..3) {
            val n = b[off + i].toInt() and 0xFF
            if (n > 0x7F) return -1
            v = (v shl 7) or n
        }
        return v
    }

    private fun encodeInt32BE(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun decodeInt32BE(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)
}
