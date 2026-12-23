package com.example.core.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

data class EpubChapter(
    val id: String,
    val title: String,
    val href: String, // resolved internal ZIP entry path
    val mediaType: String
)

data class EpubBook(
    val title: String,
    val author: String,
    val language: String,
    val chapters: List<EpubChapter>,
    val resources: Set<String> // normalized internal ZIP paths allowed to load
)

sealed interface EpubLoadResult {
    data class Success(val book: EpubBook) : EpubLoadResult
    data object DrmProtected : EpubLoadResult
    data object Corrupted : EpubLoadResult
    data object Unsupported : EpubLoadResult
}

/**
 * Safe offline EPUB parser built on java.util.zip.ZipFile with strict path normalization.
 * - Parses META-INF/container.xml, OPF metadata/manifest/spine, and EPUB2 NCX / EPUB3 nav titles.
 * - Detects DRM via META-INF/encryption.xml without attempting to bypass or remove DRM.
 * - Also includes a lightweight read-only XML text previewer for DOCX/PPTX/XLSX.
 */
object EpubParser {
    private const val MAX_XML_BYTES = 2 * 1024 * 1024
    private const val MAX_RESOURCE_BYTES = 16 * 1024 * 1024
    private const val MAX_EPUB_ENTRIES = 10_000

    suspend fun parse(epubFile: File): EpubLoadResult = withContext(Dispatchers.IO) {
        if (!epubFile.exists() || !epubFile.isFile) return@withContext EpubLoadResult.Corrupted
        runCatching {
            ZipFile(epubFile).use { zip ->
                // Check for DRM encryption metadata (never bypass DRM)
                zip.getEntry("META-INF/encryption.xml")?.let { encEntry ->
                    val encText = readEntryUtf8Bounded(zip, encEntry.name, 64 * 1024).orEmpty()
                    if (encText.contains("EncryptedData", ignoreCase = true) &&
                        !encText.contains("font-obfuscation", ignoreCase = true) &&
                        (encText.contains("adept", ignoreCase = true) ||
                            encText.contains("AES", ignoreCase = true) ||
                            encText.contains("DRM", ignoreCase = true))
                    ) {
                        return@withContext EpubLoadResult.DrmProtected
                    }
                }

                val containerXml = readEntryUtf8Bounded(zip, "META-INF/container.xml", MAX_XML_BYTES)
                    ?: return@withContext EpubLoadResult.Unsupported
                val opfPath = extractOpfPath(containerXml)
                    ?: return@withContext EpubLoadResult.Corrupted
                val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                val opfXml = readEntryUtf8Bounded(zip, opfPath, MAX_XML_BYTES)
                    ?: return@withContext EpubLoadResult.Corrupted

                val parsed = parseOpf(opfXml, opfDir)
                    ?: return@withContext EpubLoadResult.Corrupted

                // Enrich chapter titles from NCX if present
                val ncxTitles = parsed.ncxPath?.let { path ->
                    readEntryUtf8Bounded(zip, path, MAX_XML_BYTES)?.let { parseNcxTitles(it, path.substringBeforeLast('/', "")) }
                }.orEmpty()

                val allEntries = buildSet {
                    val en = zip.entries()
                    var count = 0
                    while (en.hasMoreElements() && count < MAX_EPUB_ENTRIES) {
                        val e = en.nextElement()
                        count++
                        if (!e.isDirectory && !e.name.contains('\u0000')) {
                            add(normalizeInternalPath(e.name))
                        }
                    }
                }
                val chapters = parsed.spineIds.mapIndexedNotNull { idx, id ->
                    val item = parsed.manifest[id] ?: return@mapIndexedNotNull null
                    if (item.href !in allEntries) return@mapIndexedNotNull null
                    val title = ncxTitles[item.href]
                        ?: item.href.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Chapter ${idx + 1}" }
                    EpubChapter(
                        id = id,
                        title = title,
                        href = item.href,
                        mediaType = item.mediaType
                    )
                }
                if (chapters.isEmpty()) return@withContext EpubLoadResult.Corrupted

                EpubLoadResult.Success(
                    EpubBook(
                        title = parsed.title.ifBlank { epubFile.nameWithoutExtension },
                        author = parsed.author,
                        language = parsed.language,
                        chapters = chapters,
                        resources = allEntries
                    )
                )
            }
        }.getOrElse { EpubLoadResult.Corrupted }
    }

    fun readResourceBytes(epubFile: File, internalPath: String): Pair<ByteArray, String>? = runCatching {
        if (internalPath.isBlank() || internalPath.contains('\u0000')) return null
        val norm = normalizeInternalPath(internalPath)
        if (norm.isBlank() || norm.contains("..")) return null
        ZipFile(epubFile).use { zip ->
            val entry = zip.getEntry(norm) ?: return null
            if (entry.isDirectory || entry.size > MAX_RESOURCE_BYTES) return null
            val bytes = zip.getInputStream(entry).use { readBounded(it, MAX_RESOURCE_BYTES) } ?: return null
            bytes to guessMime(norm)
        }
    }.getOrNull()

    fun resolveRelativePath(baseChapterPath: String, relativeHref: String): String {
        val cleanHref = relativeHref.substringBefore('#').substringBefore('?')
        if (cleanHref.isBlank()) return baseChapterPath
        val baseDir = baseChapterPath.substringBeforeLast('/', "")
        val combined = if (cleanHref.startsWith("/") || baseDir.isEmpty()) cleanHref.trimStart('/') else "$baseDir/$cleanHref"
        return normalizeInternalPath(combined)
    }

    private fun normalizeInternalPath(raw: String): String {
        val parts = raw.replace('\\', '/').split('/')
        val out = ArrayDeque<String>()
        for (p in parts) {
            when (p) {
                "", "." -> continue
                ".." -> {
                    if (out.isEmpty()) return ""
                    out.removeLast()
                }
                else -> out.addLast(p)
            }
        }
        return out.joinToString("/")
    }

    private fun readEntryUtf8Bounded(zip: ZipFile, path: String, maxBytes: Int): String? {
        val entry = zip.getEntry(path) ?: return null
        if (entry.isDirectory || entry.size > maxBytes) return null
        return zip.getInputStream(entry).use { readBounded(it, maxBytes) }?.toString(Charsets.UTF_8)
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val r = stream.read(buf)
            if (r <= 0) break
            total += r
            if (total > maxBytes) return null
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    private fun extractOpfPath(containerXml: String): String? = runCatching {
        val parser = newSafeParser(containerXml)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("rootfile", ignoreCase = true)) {
                val full = parser.getAttributeValue(null, "full-path")
                if (!full.isNullOrBlank()) return@runCatching normalizeInternalPath(full)
            }
            event = parser.next()
        }
        null
    }.getOrNull()

    private data class ManifestItem(val href: String, val mediaType: String)
    private data class OpfParsed(
        val title: String,
        val author: String,
        val language: String,
        val manifest: Map<String, ManifestItem>,
        val spineIds: List<String>,
        val ncxPath: String?
    )

    private fun parseOpf(opfXml: String, opfDir: String): OpfParsed? = runCatching {
        val parser = newSafeParser(opfXml)
        var title = ""
        var author = ""
        var language = ""
        val manifest = LinkedHashMap<String, ManifestItem>()
        val spine = mutableListOf<String>()
        var ncxId: String? = null
        var currentTag = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    currentTag = name
                    when (name) {
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val href = parser.getAttributeValue(null, "href")
                            val type = parser.getAttributeValue(null, "media-type").orEmpty()
                            if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                                manifest[id] = ManifestItem(normalizeInternalPath("$opfDir$href"), type)
                            }
                        }
                        "spine" -> ncxId = parser.getAttributeValue(null, "toc")
                        "itemref" -> {
                            val idref = parser.getAttributeValue(null, "idref")
                            if (!idref.isNullOrBlank()) spine.add(idref)
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val txt = parser.text.trim()
                    if (txt.isNotEmpty()) {
                        when (currentTag) {
                            "title" -> if (title.isEmpty()) title = txt
                            "creator" -> if (author.isEmpty()) author = txt
                            "language" -> if (language.isEmpty()) language = txt
                        }
                    }
                }
                XmlPullParser.END_TAG -> currentTag = ""
            }
            event = parser.next()
        }
        OpfParsed(
            title = title,
            author = author,
            language = language,
            manifest = manifest,
            spineIds = spine,
            ncxPath = ncxId?.let { manifest[it]?.href }
        )
    }.getOrNull()

    private fun parseNcxTitles(ncxXml: String, ncxDir: String): Map<String, String> = runCatching {
        val map = LinkedHashMap<String, String>()
        val parser = newSafeParser(ncxXml)
        var inLabel = false
        var lastLabel = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    if (name == "navlabel") {
                        inLabel = true
                        lastLabel = ""
                    } else if (name == "content") {
                        val src = parser.getAttributeValue(null, "src")?.substringBefore('#')
                        if (!src.isNullOrBlank() && lastLabel.isNotBlank()) {
                            val resolved = normalizeInternalPath(if (ncxDir.isEmpty()) src else "$ncxDir/$src")
                            map.putIfAbsent(resolved, lastLabel.trim())
                        }
                    }
                }
                XmlPullParser.TEXT -> if (inLabel) lastLabel += parser.text
                XmlPullParser.END_TAG -> if (parser.name.substringAfter(':').equals("navlabel", ignoreCase = true)) {
                    inLabel = false
                }
            }
            event = parser.next()
        }
        map
    }.getOrDefault(emptyMap())

    private fun newSafeParser(xml: String): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
            runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#validation", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)), "UTF-8")
        }
    }

    private fun guessMime(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "xhtml", "html", "htm" -> "application/xhtml+xml"
        "css" -> "text/css"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        else -> "application/octet-stream"
    }
}

/**
 * Lightweight read-only plain-text previewer for OOXML documents (DOCX, PPTX, XLSX).
 * Clearly labelled as text preview only — does NOT claim full Microsoft Office rendering fidelity.
 */
object OfficePreviewHelper {
    private const val MAX_PREVIEW_CHARS = 250_000
    private const val MAX_XML_ENTRY_BYTES = 8 * 1024 * 1024

    suspend fun extractTextPreview(file: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = file.extension.lowercase()
            ZipFile(file).use { zip ->
                val sb = StringBuilder()
                when (ext) {
                    "docx" -> {
                        val entry = zip.getEntry("word/document.xml") ?: error("Invalid DOCX")
                        zip.getInputStream(entry).use { appendXmlText(it, sb, setOf("p", "br", "tab")) }
                    }
                    "pptx" -> {
                        val slides = buildList {
                            val en = zip.entries()
                            var seen = 0
                            while (en.hasMoreElements() && seen < 500) {
                                val e = en.nextElement()
                                seen++
                                if (e.name.startsWith("ppt/slides/slide") && e.name.endsWith(".xml")) add(e.name)
                            }
                        }.sorted()
                        slides.forEachIndexed { idx, name ->
                            if (sb.length >= MAX_PREVIEW_CHARS) return@forEachIndexed
                            sb.append("\n--- Slide ").append(idx + 1).append(" ---\n")
                            zip.getEntry(name)?.let { e ->
                                zip.getInputStream(e).use { appendXmlText(it, sb, setOf("p", "br")) }
                            }
                        }
                    }
                    "xlsx" -> {
                        val shared = zip.getEntry("xl/sharedStrings.xml")
                        if (shared != null) {
                            zip.getInputStream(shared).use { appendXmlText(it, sb, setOf("si")) }
                        } else {
                            val sheet = zip.getEntry("xl/worksheets/sheet1.xml") ?: error("Invalid XLSX")
                            zip.getInputStream(sheet).use { appendXmlText(it, sb, setOf("row", "c")) }
                        }
                    }
                    else -> error("Unsupported Office format")
                }
                sb.toString().trim().take(MAX_PREVIEW_CHARS)
            }
        }
    }

    private fun appendXmlText(stream: InputStream, out: StringBuilder, breakTags: Set<String>) {
        val limited = BoundedInputStream(stream, MAX_XML_ENTRY_BYTES.toLong())
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
            runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#validation", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val parser = factory.newPullParser()
        parser.setInput(limited, "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && out.length < MAX_PREVIEW_CHARS) {
            when (event) {
                XmlPullParser.TEXT -> out.append(parser.text)
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':').lowercase()
                    if (tag in breakTags) out.append('\n')
                }
            }
            event = parser.next()
        }
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long
    ) : InputStream() {
        private var readCount = 0L
        override fun read(): Int {
            if (readCount >= maxBytes) return -1
            val b = delegate.read()
            if (b >= 0) readCount++
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val remaining = (maxBytes - readCount).coerceAtLeast(0L)
            if (remaining <= 0L) return -1
            val r = delegate.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (r > 0) readCount += r
            return r
        }
    }
}
