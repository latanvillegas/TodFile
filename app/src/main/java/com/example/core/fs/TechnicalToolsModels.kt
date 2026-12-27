package com.example.core.fs

import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale

// =============================================================================
// P0 & P1 — Archive Format Detection, Compression Levels, Hierarchical Browser
// =============================================================================

enum class ArchiveFormat(
    val displayLabel: String,
    val canList: Boolean,
    val canExtract: Boolean,
    val canCreate: Boolean = false,
    val supportsEncryption: Boolean = false
) {
    ZIP("ZIP", canList = true, canExtract = true, canCreate = true, supportsEncryption = false),
    GZIP("GZIP", canList = false, canExtract = true),
    TAR_GZ("TAR.GZ", canList = true, canExtract = true, canCreate = true),
    TAR_BZ2("TAR.BZ2", canList = true, canExtract = true, canCreate = true),
    TAR_XZ("TAR.XZ", canList = true, canExtract = true, canCreate = true),
    JAR_APK_CONTAINER("ZIP / APK / JAR", canList = true, canExtract = true),
    RAR("RAR", canList = true, canExtract = true, canCreate = false, supportsEncryption = true),
    SEVEN_ZIP("7-Zip (7z)", canList = true, canExtract = true, canCreate = true, supportsEncryption = true),
    TAR("TAR", canList = true, canExtract = true, canCreate = true),
    BZIP2("BZIP2", canList = false, canExtract = true),
    XZ("XZ", canList = false, canExtract = true),
    UNKNOWN("Unknown", canList = false, canExtract = false)
}

object ArchiveFormatSniffer {
    const val HEADER_BYTES = 512

    fun sniffBytes(header: ByteArray, length: Int = header.size, fileName: String = ""): ArchiveFormat {
        val len = length.coerceAtMost(header.size)
        val lower = fileName.lowercase(Locale.ROOT)
        if (len >= 4) {
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            val b3 = header[3].toInt() and 0xFF
            // ZIP local file header, empty archive, or spanned archive
            if (b0 == 0x50 && b1 == 0x4B &&
                ((b2 == 0x03 && b3 == 0x04) || (b2 == 0x05 && b3 == 0x06) || (b2 == 0x07 && b3 == 0x08))
            ) {
                return if (lower.endsWith(".apk") || lower.endsWith(".apks") ||
                    lower.endsWith(".apkm") || lower.endsWith(".xapk") ||
                    lower.endsWith(".jar") || lower.endsWith(".aab")
                ) {
                    ArchiveFormat.JAR_APK_CONTAINER
                } else {
                    ArchiveFormat.ZIP
                }
            }
            // RAR 4.x / 5.x
            if (b0 == 0x52 && b1 == 0x61 && b2 == 0x72 && b3 == 0x21) {
                return ArchiveFormat.RAR
            }
            // 7z
            if (len >= 6 &&
                b0 == 0x37 && b1 == 0x7A && b2 == 0xBC && b3 == 0xAF &&
                (header[4].toInt() and 0xFF) == 0x27 && (header[5].toInt() and 0xFF) == 0x1C
            ) {
                return ArchiveFormat.SEVEN_ZIP
            }
            // XZ
            if (len >= 6 &&
                b0 == 0xFD && b1 == 0x37 && b2 == 0x7A && b3 == 0x58 &&
                (header[4].toInt() and 0xFF) == 0x5A && (header[5].toInt() and 0xFF) == 0x00
            ) {
                return if (lower.endsWith(".tar.xz") || lower.endsWith(".txz")) {
                    ArchiveFormat.TAR_XZ
                } else {
                    ArchiveFormat.XZ
                }
            }
        }
        if (len >= 3) {
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            if (b0 == 0x42 && b1 == 0x5A && b2 == 0x68) {
                return if (lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") || lower.endsWith(".tbz")) {
                    ArchiveFormat.TAR_BZ2
                } else {
                    ArchiveFormat.BZIP2
                }
            }
        }
        if (len >= 2) {
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            if (b0 == 0x1F && b1 == 0x8B) {
                return if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) ArchiveFormat.TAR_GZ else ArchiveFormat.GZIP
            }
        }
        // POSIX ustar TAR magic at offset 257
        if (len >= 262) {
            val isUstar = header[257] == 'u'.code.toByte() &&
                header[258] == 's'.code.toByte() &&
                header[259] == 't'.code.toByte() &&
                header[260] == 'a'.code.toByte() &&
                header[261] == 'r'.code.toByte()
            if (isUstar) return ArchiveFormat.TAR
        }
        return ArchiveFormat.UNKNOWN
    }

    fun sniffFile(file: File): ArchiveFormat = runCatching {
        if (!file.exists() || !file.isFile) return ArchiveFormat.UNKNOWN
        val buf = ByteArray(HEADER_BYTES)
        val read = FileInputStream(file).use { it.read(buf) }
        if (read <= 0) return ArchiveFormat.UNKNOWN
        val initial = sniffBytes(buf, read, file.name)
        when {
            initial == ArchiveFormat.GZIP && TarUtils.isTarInsideGzip(file) -> ArchiveFormat.TAR_GZ
            initial == ArchiveFormat.UNKNOWN && TarUtils.isValidTarFile(file) -> ArchiveFormat.TAR
            else -> initial
        }
    }.getOrDefault(ArchiveFormat.UNKNOWN)
}

enum class ZipCompressionLevel(val deflateLevel: Int) {
    STORE(0),
    FAST(1),
    BALANCED(6),
    MAXIMUM(9)
}

enum class ZipSortField {
    NAME,
    SIZE,
    COMPRESSED_SIZE,
    DATE,
    RATIO
}

data class ZipBrowserNode(
    val fullPath: String,
    val displayName: String,
    val extension: String,
    val isDirectory: Boolean,
    val size: Long,
    val compressedSize: Long,
    val lastModified: Long
) {
    val compressionRatioPercent: Int
        get() = if (!isDirectory && size > 0L) {
            (((size - compressedSize).toDouble() / size.toDouble()) * 100.0)
                .toInt()
                .coerceIn(-999, 100)
        } else 0
}

data class ZipProgressState(
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val bytesProcessed: Long = 0L,
    val totalBytes: Long = 0L,
    val currentName: String = ""
)

object ZipBrowserHelper {
    /**
     * Builds direct children for a virtual folder path inside a flat ZIP entry list,
     * synthesizing implicit parent directories if entries skip explicit dir records.
     */
    fun listVirtualFolder(
        entries: List<ZipEntryItem>,
        currentFolder: String,
        query: String = "",
        sortField: ZipSortField = ZipSortField.NAME,
        sortOrder: SortOrder = SortOrder.ASC
    ): List<ZipBrowserNode> {
        val prefix = normalizeDirPrefix(currentFolder)
        val trimmedQuery = query.trim()

        val nodes = if (trimmedQuery.isNotEmpty()) {
            entries.asSequence()
                .filter { e ->
                    val norm = e.name.replace('\\', '/').trim('/')
                    norm.isNotEmpty() && norm.contains(trimmedQuery, ignoreCase = true)
                }
                .map { e ->
                    val norm = e.name.replace('\\', '/').trimEnd('/')
                    val display = norm.substringAfterLast('/')
                    ZipBrowserNode(
                        fullPath = if (e.isDirectory) "$norm/" else norm,
                        displayName = if (prefix.isNotEmpty() && norm.startsWith(prefix)) norm.removePrefix(prefix) else norm,
                        extension = if (e.isDirectory) "" else display.substringAfterLast('.', "").lowercase(Locale.ROOT),
                        isDirectory = e.isDirectory,
                        size = e.size,
                        compressedSize = e.compressedSize,
                        lastModified = e.lastModified
                    )
                }
                .toList()
        } else {
            val map = LinkedHashMap<String, ZipBrowserNode>()
            entries.forEach { e ->
                val norm = e.name.replace('\\', '/')
                if (prefix.isNotEmpty() && !norm.startsWith(prefix)) return@forEach
                val remainder = norm.removePrefix(prefix).trimStart('/')
                if (remainder.isEmpty()) return@forEach
                val slashIdx = remainder.indexOf('/')
                if (slashIdx >= 0) {
                    val childDirName = remainder.substring(0, slashIdx)
                    val dirFullPath = "$prefix$childDirName/"
                    val prev = map[dirFullPath]
                    val childSize = (prev?.size ?: 0L) + if (!e.isDirectory) e.size else 0L
                    val childComp = (prev?.compressedSize ?: 0L) + if (!e.isDirectory) e.compressedSize else 0L
                    val newest = maxOf(prev?.lastModified ?: 0L, e.lastModified)
                    map[dirFullPath] = ZipBrowserNode(
                        fullPath = dirFullPath,
                        displayName = childDirName,
                        extension = "",
                        isDirectory = true,
                        size = childSize,
                        compressedSize = childComp,
                        lastModified = newest
                    )
                } else {
                    val fileName = remainder
                    val fullPath = "$prefix$fileName"
                    map[fullPath] = ZipBrowserNode(
                        fullPath = fullPath,
                        displayName = fileName,
                        extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT),
                        isDirectory = e.isDirectory,
                        size = e.size,
                        compressedSize = e.compressedSize,
                        lastModified = e.lastModified
                    )
                }
            }
            map.values.toList()
        }

        val baseComparator: Comparator<ZipBrowserNode> = when (sortField) {
            ZipSortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }
            ZipSortField.SIZE -> compareBy { it.size }
            ZipSortField.COMPRESSED_SIZE -> compareBy { it.compressedSize }
            ZipSortField.DATE -> compareBy { it.lastModified }
            ZipSortField.RATIO -> compareBy { it.compressionRatioPercent }
        }
        val finalComparator = compareBy<ZipBrowserNode> { !it.isDirectory }
            .then(if (sortOrder == SortOrder.ASC) baseComparator else baseComparator.reversed())
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }

        return nodes.sortedWith(finalComparator)
    }

    fun normalizeDirPrefix(path: String): String {
        val cleaned = path.replace('\\', '/').trim('/')
        return if (cleaned.isEmpty()) "" else "$cleaned/"
    }

    fun parentFolder(path: String): String {
        val cleaned = path.replace('\\', '/').trim('/')
        val idx = cleaned.lastIndexOf('/')
        return if (idx < 0) "" else cleaned.substring(0, idx)
    }

    fun breadcrumbs(path: String): List<Pair<String, String>> {
        val cleaned = path.replace('\\', '/').trim('/')
        if (cleaned.isEmpty()) return emptyList()
        val parts = cleaned.split('/').filter { it.isNotEmpty() }
        val result = mutableListOf<Pair<String, String>>()
        var acc = ""
        parts.forEach { part ->
            acc = if (acc.isEmpty()) part else "$acc/$part"
            result.add(part to acc)
        }
        return result
    }
}

// =============================================================================
// P2 — Native Text & Source Code Editor Models & Helpers
// =============================================================================

enum class TextEncodingOption(val charsetName: String, val label: String, val writeBom: Boolean = false) {
    UTF_8("UTF-8", "UTF-8"),
    UTF_8_BOM("UTF-8", "UTF-8 BOM", writeBom = true),
    UTF_16LE("UTF-16LE", "UTF-16 LE", writeBom = true),
    UTF_16BE("UTF-16BE", "UTF-16 BE", writeBom = true),
    ISO_8859_1("ISO-8859-1", "ISO-8859-1"),
    WINDOWS_1252("windows-1252", "Windows-1252");

    fun charset(): Charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
}

enum class LineEnding(val label: String, val token: String) {
    LF("LF", "\n"),
    CRLF("CRLF", "\r\n"),
    CR("CR", "\r")
}

data class FileSnapshot(
    val lastModified: Long,
    val sizeBytes: Long
)

data class TextDocumentLoadResult(
    val text: String,
    val encoding: TextEncodingOption,
    val lineEnding: LineEnding,
    val isBinary: Boolean,
    val isReadOnly: Boolean,
    val isTruncated: Boolean,
    val totalBytes: Long,
    val snapshot: FileSnapshot
)

enum class SyntaxLanguage {
    PLAIN, KOTLIN, JAVA, PYTHON, JAVASCRIPT, JSON, XML_HTML, CSS, SHELL, YAML, SQL, MARKDOWN
}

enum class SyntaxTokenKind {
    KEYWORD, STRING, COMMENT, NUMBER, ANNOTATION
}

data class SyntaxToken(
    val start: Int,
    val end: Int,
    val kind: SyntaxTokenKind
)

object TextCodecHelper {
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16_LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16_BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    fun detectEncodingFromBom(bytes: ByteArray): Pair<TextEncodingOption?, Int> {
        if (bytes.size >= 3 && bytes[0] == UTF8_BOM[0] && bytes[1] == UTF8_BOM[1] && bytes[2] == UTF8_BOM[2]) {
            return TextEncodingOption.UTF_8_BOM to 3
        }
        if (bytes.size >= 2 && bytes[0] == UTF16_LE_BOM[0] && bytes[1] == UTF16_LE_BOM[1]) {
            return TextEncodingOption.UTF_16LE to 2
        }
        if (bytes.size >= 2 && bytes[0] == UTF16_BE_BOM[0] && bytes[1] == UTF16_BE_BOM[1]) {
            return TextEncodingOption.UTF_16BE to 2
        }
        return null to 0
    }

    fun isLikelyBinary(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val (bomEnc, bomLen) = detectEncodingFromBom(bytes)
        if (bomEnc == TextEncodingOption.UTF_16LE || bomEnc == TextEncodingOption.UTF_16BE) {
            return false
        }
        val sampleLen = bytes.size.coerceAtMost(8192)
        var suspicious = 0
        for (i in bomLen until sampleLen) {
            val v = bytes[i].toInt() and 0xFF
            if (v == 0) return true
            if (v < 0x09 || (v in 0x0E..0x1F && v != 0x1B)) suspicious++
        }
        val checked = (sampleLen - bomLen).coerceAtLeast(1)
        return suspicious.toFloat() / checked.toFloat() > 0.08f
    }

    fun decodeBytes(raw: ByteArray, forcedEncoding: TextEncodingOption? = null): Triple<String, TextEncodingOption, LineEnding> {
        val (bomEnc, bomLen) = detectEncodingFromBom(raw)
        val effectiveEnc: TextEncodingOption
        val startOffset: Int
        if (forcedEncoding != null) {
            effectiveEnc = forcedEncoding
            startOffset = if (bomEnc == forcedEncoding || (bomEnc == TextEncodingOption.UTF_8_BOM && forcedEncoding == TextEncodingOption.UTF_8)) bomLen else 0
        } else if (bomEnc != null) {
            effectiveEnc = bomEnc
            startOffset = bomLen
        } else {
            effectiveEnc = if (isValidUtf8(raw)) TextEncodingOption.UTF_8 else TextEncodingOption.WINDOWS_1252
            startOffset = 0
        }

        val payload = if (startOffset > 0) raw.copyOfRange(startOffset, raw.size) else raw
        val decoded = String(payload, effectiveEnc.charset())
        val eol = detectLineEnding(decoded)
        val normalized = decoded.replace("\r\n", "\n").replace("\r", "\n")
        return Triple(normalized, effectiveEnc, eol)
    }

    fun encodeText(normalizedLfText: String, encoding: TextEncodingOption, lineEnding: LineEnding): ByteArray {
        val applied = when (lineEnding) {
            LineEnding.LF -> normalizedLfText
            LineEnding.CRLF -> normalizedLfText.replace("\n", "\r\n")
            LineEnding.CR -> normalizedLfText.replace("\n", "\r")
        }
        val body = applied.toByteArray(encoding.charset())
        if (!encoding.writeBom) return body
        val bom = when (encoding) {
            TextEncodingOption.UTF_8_BOM -> UTF8_BOM
            TextEncodingOption.UTF_16LE -> UTF16_LE_BOM
            TextEncodingOption.UTF_16BE -> UTF16_BE_BOM
            else -> return body
        }
        return ByteArray(bom.size + body.size).also { out ->
            System.arraycopy(bom, 0, out, 0, bom.size)
            System.arraycopy(body, 0, out, bom.size, body.size)
        }
    }

    fun detectLineEnding(rawText: String): LineEnding {
        var crlf = 0
        var lf = 0
        var cr = 0
        var i = 0
        while (i < rawText.length) {
            val ch = rawText[i]
            if (ch == '\r') {
                if (i + 1 < rawText.length && rawText[i + 1] == '\n') {
                    crlf++
                    i++
                } else {
                    cr++
                }
            } else if (ch == '\n') {
                lf++
            }
            i++
        }
        return when {
            crlf >= lf && crlf >= cr && crlf > 0 -> LineEnding.CRLF
            cr > lf && cr > crlf -> LineEnding.CR
            else -> LineEnding.LF
        }
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean = runCatching {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes))
        true
    }.getOrDefault(false)

    fun detectLanguage(fileName: String): SyntaxLanguage = when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "kt", "kts" -> SyntaxLanguage.KOTLIN
        "java" -> SyntaxLanguage.JAVA
        "py" -> SyntaxLanguage.PYTHON
        "js", "mjs", "cjs", "ts", "tsx", "jsx" -> SyntaxLanguage.JAVASCRIPT
        "json" -> SyntaxLanguage.JSON
        "xml", "html", "htm", "svg" -> SyntaxLanguage.XML_HTML
        "css", "scss" -> SyntaxLanguage.CSS
        "sh", "bash", "zsh" -> SyntaxLanguage.SHELL
        "yaml", "yml", "toml", "ini", "cfg", "conf", "properties" -> SyntaxLanguage.YAML
        "sql" -> SyntaxLanguage.SQL
        "md", "markdown" -> SyntaxLanguage.MARKDOWN
        else -> SyntaxLanguage.PLAIN
    }

    private val C_LIKE_KEYWORDS = setOf(
        "fun", "val", "var", "class", "interface", "object", "enum", "sealed", "data",
        "if", "else", "when", "for", "while", "do", "return", "break", "continue",
        "import", "package", "private", "public", "protected", "internal", "override",
        "suspend", "null", "true", "false", "this", "super", "try", "catch", "finally",
        "throw", "new", "void", "int", "long", "double", "float", "boolean", "static",
        "final", "const", "let", "function", "async", "await", "export", "extends", "implements"
    )
    private val PY_KEYWORDS = setOf(
        "def", "class", "import", "from", "as", "if", "elif", "else", "for", "while",
        "return", "try", "except", "finally", "with", "None", "True", "False", "and",
        "or", "not", "in", "is", "lambda", "pass", "break", "continue", "yield", "async", "await"
    )
    private val SQL_KEYWORDS = setOf(
        "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
        "CREATE", "TABLE", "INDEX", "DROP", "ALTER", "JOIN", "LEFT", "RIGHT", "INNER",
        "ON", "GROUP", "BY", "ORDER", "ASC", "DESC", "LIMIT", "AND", "OR", "NOT", "NULL", "AS"
    )

    fun tokenize(text: String, language: SyntaxLanguage, maxLength: Int = 60_000): List<SyntaxToken> {
        if (language == SyntaxLanguage.PLAIN || text.isEmpty() || text.length > maxLength) return emptyList()
        if (language == SyntaxLanguage.MARKDOWN) {
            return MarkdownDocumentParser.tokenizeMarkdown(text, maxLength)
        }
        val tokens = mutableListOf<SyntaxToken>()
        val len = text.length
        var i = 0
        while (i < len) {
            val ch = text[i]
            // Comments
            if ((language == SyntaxLanguage.KOTLIN || language == SyntaxLanguage.JAVA ||
                    language == SyntaxLanguage.JAVASCRIPT || language == SyntaxLanguage.CSS) &&
                ch == '/' && i + 1 < len && text[i + 1] == '/'
            ) {
                val end = text.indexOf('\n', i).let { if (it < 0) len else it }
                tokens.add(SyntaxToken(i, end, SyntaxTokenKind.COMMENT))
                i = end
                continue
            }
            if ((language == SyntaxLanguage.KOTLIN || language == SyntaxLanguage.JAVA ||
                    language == SyntaxLanguage.JAVASCRIPT || language == SyntaxLanguage.CSS) &&
                ch == '/' && i + 1 < len && text[i + 1] == '*'
            ) {
                val end = text.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                tokens.add(SyntaxToken(i, end, SyntaxTokenKind.COMMENT))
                i = end
                continue
            }
            if ((language == SyntaxLanguage.PYTHON || language == SyntaxLanguage.SHELL || language == SyntaxLanguage.YAML) && ch == '#') {
                val end = text.indexOf('\n', i).let { if (it < 0) len else it }
                tokens.add(SyntaxToken(i, end, SyntaxTokenKind.COMMENT))
                i = end
                continue
            }
            if (language == SyntaxLanguage.SQL && ch == '-' && i + 1 < len && text[i + 1] == '-') {
                val end = text.indexOf('\n', i).let { if (it < 0) len else it }
                tokens.add(SyntaxToken(i, end, SyntaxTokenKind.COMMENT))
                i = end
                continue
            }
            if (language == SyntaxLanguage.XML_HTML && ch == '<' && text.startsWith("<!--", i)) {
                val end = text.indexOf("-->", i + 4).let { if (it < 0) len else it + 3 }
                tokens.add(SyntaxToken(i, end, SyntaxTokenKind.COMMENT))
                i = end
                continue
            }
            if (language == SyntaxLanguage.MARKDOWN && ch == '#' && (i == 0 || text[i - 1] == '\n')) {
                val end = text.indexOf('\n', i).let { if (it < 0) len else it }
                tokens.add(SyntaxToken(i, end, SyntaxTokenKind.KEYWORD))
                i = end
                continue
            }
            // Strings
            if (ch == '"' || ch == '\'') {
                var j = i + 1
                while (j < len) {
                    if (text[j] == '\\' && j + 1 < len) {
                        j += 2
                        continue
                    }
                    if (text[j] == ch) {
                        j++
                        break
                    }
                    if (text[j] == '\n') break
                    j++
                }
                tokens.add(SyntaxToken(i, j.coerceAtMost(len), SyntaxTokenKind.STRING))
                i = j
                continue
            }
            // Annotations
            if (ch == '@' && (language == SyntaxLanguage.KOTLIN || language == SyntaxLanguage.JAVA || language == SyntaxLanguage.PYTHON)) {
                var j = i + 1
                while (j < len && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                if (j > i + 1) {
                    tokens.add(SyntaxToken(i, j, SyntaxTokenKind.ANNOTATION))
                    i = j
                    continue
                }
            }
            // XML tags
            if (language == SyntaxLanguage.XML_HTML && ch == '<') {
                var j = i + 1
                if (j < len && text[j] == '/') j++
                while (j < len && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == ':' || text[j] == '-')) j++
                if (j > i + 1) {
                    tokens.add(SyntaxToken(i, j, SyntaxTokenKind.KEYWORD))
                    i = j
                    continue
                }
            }
            // Numbers
            if (ch.isDigit() && (i == 0 || !text[i - 1].isLetterOrDigit())) {
                var j = i + 1
                while (j < len && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
                tokens.add(SyntaxToken(i, j, SyntaxTokenKind.NUMBER))
                i = j
                continue
            }
            // Identifiers / Keywords
            if (ch.isLetter() || ch == '_') {
                var j = i + 1
                while (j < len && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                val word = text.substring(i, j)
                val isKeyword = when (language) {
                    SyntaxLanguage.PYTHON -> word in PY_KEYWORDS
                    SyntaxLanguage.SQL -> word.uppercase(Locale.ROOT) in SQL_KEYWORDS
                    SyntaxLanguage.JSON -> word == "true" || word == "false" || word == "null"
                    SyntaxLanguage.YAML -> word == "true" || word == "false" || word == "null"
                    else -> word in C_LIKE_KEYWORDS
                }
                if (isKeyword) tokens.add(SyntaxToken(i, j, SyntaxTokenKind.KEYWORD))
                i = j
                continue
            }
            i++
        }
        return tokens
    }
}

class BoundedUndoStack(private val maxSteps: Int = 50) {
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    fun record(previous: String) {
        if (undoStack.lastOrNull() == previous) return
        undoStack.addLast(previous)
        while (undoStack.size > maxSteps) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(current: String): String? {
        val prev = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        while (redoStack.size > maxSteps) redoStack.removeFirst()
        return prev
    }

    fun redo(current: String): String? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        while (undoStack.size > maxSteps) undoStack.removeFirst()
        return next
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

// =============================================================================
// P3 — Hex Viewer Formatting, Offset & Pattern Parsing
// =============================================================================

data class HexWindow(
    val offset: Long,
    val bytes: ByteArray,
    val totalBytes: Long,
    val isSeekable: Boolean,
    val notice: String? = null
)

data class HexRow(
    val offset: Long,
    val offsetLabel: String,
    val hexText: String,
    val asciiText: String
)

object HexViewerHelper {
    fun formatRows(window: HexWindow, bytesPerRow: Int = 16): List<HexRow> {
        val bpr = if (bytesPerRow == 8) 8 else 16
        val rows = mutableListOf<HexRow>()
        val data = window.bytes
        var idx = 0
        while (idx < data.size) {
            val end = (idx + bpr).coerceAtMost(data.size)
            val rowOffset = window.offset + idx
            val hexSb = StringBuilder(bpr * 3)
            val asciiSb = StringBuilder(bpr)
            for (j in idx until end) {
                val b = data[j].toInt() and 0xFF
                hexSb.append(String.format(Locale.ROOT, "%02X", b))
                if (j + 1 < idx + bpr) {
                    hexSb.append(if (bpr == 16 && j - idx == 7) "  " else " ")
                }
                asciiSb.append(if (b in 0x20..0x7E) b.toChar() else '.')
            }
            rows.add(
                HexRow(
                    offset = rowOffset,
                    offsetLabel = String.format(Locale.ROOT, "%08X", rowOffset),
                    hexText = hexSb.toString(),
                    asciiText = asciiSb.toString()
                )
            )
            idx += bpr
        }
        return rows
    }

    fun parseOffsetInput(raw: String): Long? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.startsWith("0x", ignoreCase = true)) {
            cleaned.substring(2).toLongOrNull(16)?.coerceAtLeast(0L)
        } else {
            cleaned.toLongOrNull(10)?.coerceAtLeast(0L)
        }
    }

    fun parseHexPattern(raw: String): ByteArray? {
        val stripped = raw.replace(" ", "").replace(":", "").replace("-", "").trim()
        if (stripped.isEmpty() || stripped.length % 2 != 0) return null
        val out = ByteArray(stripped.length / 2)
        for (i in out.indices) {
            val byteVal = stripped.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null
            out[i] = byteVal.toByte()
        }
        return out
    }

    fun formatByteRangeHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { b -> String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF) }

    fun indexOfBytes(haystack: ByteArray, haystackLen: Int, needle: ByteArray, startIndex: Int = 0): Int {
        if (needle.isEmpty() || needle.size > haystackLen) return -1
        val limit = haystackLen - needle.size
        var i = startIndex.coerceAtLeast(0)
        while (i <= limit) {
            var matched = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
            i++
        }
        return -1
    }
}

// =============================================================================
// P4 — Checksums & Integrity Verification
// =============================================================================

enum class ChecksumAlgorithm(
    val displayName: String,
    val jcaName: String?,
    val isLegacy: Boolean
) {
    SHA256("SHA-256", "SHA-256", isLegacy = false),
    SHA512("SHA-512", "SHA-512", isLegacy = false),
    MD5("MD5", "MD5", isLegacy = true),
    SHA1("SHA-1", "SHA-1", isLegacy = true),
    CRC32("CRC32", null, isLegacy = true)
}

data class ChecksumResult(
    val algorithm: ChecksumAlgorithm,
    val hexValue: String,
    val bytesProcessed: Long
)

data class ChecksumFileEntry(
    val expectedHex: String,
    val relativeName: String
)

object ChecksumFileParser {
    private val LINE_REGEX = Regex("^([0-9a-fA-F]{8,128})\\s+[* ]?(.+)$")

    fun parse(content: String): List<ChecksumFileEntry> {
        val entries = mutableListOf<ChecksumFileEntry>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val match = LINE_REGEX.matchEntire(line)
            if (match != null) {
                entries.add(
                    ChecksumFileEntry(
                        expectedHex = match.groupValues[1].lowercase(Locale.ROOT),
                        relativeName = match.groupValues[2].trim()
                    )
                )
            }
        }
        return entries
    }

    fun constantTimeEqualsHex(a: String, b: String): Boolean {
        val normA = a.trim().replace(" ", "").lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII)
        val normB = b.trim().replace(" ", "").lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII)
        return MessageDigest.isEqual(normA, normB)
    }
}

// =============================================================================
// P5 — File & Folder Comparison Models & Pure Diff Logic
// =============================================================================

enum class DiffLineKind { EQUAL, ADDED, REMOVED }

data class TextDiffLine(
    val kind: DiffLineKind,
    val leftLineNumber: Int?,
    val rightLineNumber: Int?,
    val content: String
)

data class BinaryDiffOffset(
    val offset: Long,
    val leftByte: Int?,
    val rightByte: Int?
)

data class FileComparisonReport(
    val leftPath: String,
    val rightPath: String,
    val leftSize: Long,
    val rightSize: Long,
    val leftModified: Long,
    val rightModified: Long,
    val leftSha256: String,
    val rightSha256: String,
    val areIdentical: Boolean,
    val isTextComparison: Boolean,
    val textDiff: List<TextDiffLine> = emptyList(),
    val binaryDiffs: List<BinaryDiffOffset> = emptyList(),
    val diffTruncated: Boolean = false
)

enum class FolderDiffStatus {
    EQUAL, MODIFIED, LEFT_ONLY, RIGHT_ONLY, TYPE_CONFLICT
}

data class FolderDiffEntry(
    val relativePath: String,
    val status: FolderDiffStatus,
    val leftSize: Long?,
    val rightSize: Long?,
    val isDirectory: Boolean
)

object CompareHelper {
    const val MAX_DIFF_LINES = 600
    const val MAX_BINARY_DIFFS = 200

    /**
     * Produces a bounded LCS line diff for moderately sized text files, falling back to a
     * linear index-aligned diff when the matrix would exceed memory budget.
     */
    fun diffTextLines(leftText: String, rightText: String): Pair<List<TextDiffLine>, Boolean> {
        val left = leftText.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val right = rightText.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        if (left == right) {
            val truncated = left.size > MAX_DIFF_LINES
            return left.take(MAX_DIFF_LINES).mapIndexed { i, line ->
                TextDiffLine(DiffLineKind.EQUAL, i + 1, i + 1, line)
            } to truncated
        }
        val n = left.size
        val m = right.size
        val result = mutableListOf<TextDiffLine>()
        var truncated = false
        if (n.toLong() * m.toLong() <= 160_000L) {
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) {
                for (j in m - 1 downTo 0) {
                    dp[i][j] = if (left[i] == right[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
            var i = 0
            var j = 0
            while ((i < n || j < m) && result.size < MAX_DIFF_LINES) {
                when {
                    i < n && j < m && left[i] == right[j] -> {
                        result.add(TextDiffLine(DiffLineKind.EQUAL, i + 1, j + 1, left[i]))
                        i++; j++
                    }
                    j < m && (i == n || dp[i][j + 1] >= dp[i + 1][j]) -> {
                        result.add(TextDiffLine(DiffLineKind.ADDED, null, j + 1, right[j]))
                        j++
                    }
                    else -> {
                        result.add(TextDiffLine(DiffLineKind.REMOVED, i + 1, null, left[i]))
                        i++
                    }
                }
            }
            if (i < n || j < m) truncated = true
        } else {
            val maxIdx = maxOf(n, m)
            var i = 0
            while (i < maxIdx && result.size < MAX_DIFF_LINES) {
                val l = left.getOrNull(i)
                val r = right.getOrNull(i)
                when {
                    l != null && r != null && l == r -> result.add(TextDiffLine(DiffLineKind.EQUAL, i + 1, i + 1, l))
                    l != null && r == null -> result.add(TextDiffLine(DiffLineKind.REMOVED, i + 1, null, l))
                    l == null && r != null -> result.add(TextDiffLine(DiffLineKind.ADDED, null, i + 1, r))
                    else -> {
                        result.add(TextDiffLine(DiffLineKind.REMOVED, i + 1, null, l.orEmpty()))
                        if (result.size < MAX_DIFF_LINES) {
                            result.add(TextDiffLine(DiffLineKind.ADDED, null, i + 1, r.orEmpty()))
                        }
                    }
                }
                i++
            }
            if (i < maxIdx) truncated = true
        }
        return result to truncated
    }
}

// =============================================================================
// P6 — Advanced Properties & Metadata Status Model
// =============================================================================

enum class MetadataStatus {
    VERIFIED,
    UNAVAILABLE,
    UNSUPPORTED
}

data class MetadataEntry(
    val label: String,
    val value: String,
    val status: MetadataStatus = MetadataStatus.VERIFIED,
    val mono: Boolean = false
)
