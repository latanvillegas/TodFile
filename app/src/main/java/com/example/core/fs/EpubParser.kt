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

    private fun normalizeInternalPath(raw: String): String =
        BoundedZipIo.normalizeInternalPath(raw)

    private fun readEntryUtf8Bounded(zip: ZipFile, path: String, maxBytes: Int): String? =
        BoundedZipIo.readEntryText(zip, path, maxBytes, Charsets.UTF_8, caseInsensitiveFallback = false)

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray? =
        BoundedZipIo.readStreamBounded(stream, maxBytes)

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
 * Read-only structured preview facade for Office / OpenDocument / RTF / CSV / Markdown / HTML files.
 * Delegates to [StructuredOfficeParser] (single source of truth).
 */
object OfficePreviewHelper {
    suspend fun extractStructuredPreview(
        file: File,
        explicitExtension: String? = null
    ): Result<StructuredDocument> = withContext(Dispatchers.IO) {
        StructuredOfficeParser.parseFile(file, explicitExtension)
    }
}

/**
 * Offline .cbz comic page extractor with Zip-Slip protection, natural numeric page ordering
 * (e.g., page_2.jpg before page_10.jpg), bounded cache footprint, and session eviction.
 */
object ComicArchiveHelper {
    private val PAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic", "heif")
    private const val MAX_COMIC_PAGES = 600
    private const val MAX_PAGE_BYTES = 24L * 1024L * 1024L
    private const val MAX_TOTAL_COMIC_BYTES = 512L * 1024L * 1024L

    suspend fun extractComicPages(cbzFile: File, cacheBaseDir: File): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            require(cbzFile.exists() && cbzFile.isFile) { "CBZ file not found" }
            val cbzRoot = File(cacheBaseDir, "cbz_view").apply { mkdirs() }
            // Keep at most 2 recent comic sessions in cache
            cbzRoot.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(1)
                ?.forEach { AtomicFileOps.deleteQuietly(it) }

            val sessionKey = "${cbzFile.absolutePath.hashCode().toUInt()}_${cbzFile.lastModified()}_${cbzFile.length()}"
            val sessionDir = File(cbzRoot, sessionKey)
            if (sessionDir.isDirectory) {
                val cachedPages = sessionDir.listFiles()
                    ?.filter { it.isFile && it.length() > 0L }
                    ?.sortedBy { it.name }
                    ?.map { it.absolutePath }
                    .orEmpty()
                if (cachedPages.isNotEmpty()) {
                    sessionDir.setLastModified(System.currentTimeMillis())
                    return@runCatching cachedPages
                }
            }
            sessionDir.mkdirs()

            ZipFile(cbzFile).use { zip ->
                val imageEntries = mutableListOf<java.util.zip.ZipEntry>()
                val en = zip.entries()
                var scanned = 0
                while (en.hasMoreElements() && scanned < 4000) {
                    val e = en.nextElement()
                    scanned++
                    if (e.isDirectory) continue
                    val norm = e.name.replace('\\', '/')
                    val leaf = norm.substringAfterLast('/')
                    if (leaf.startsWith(".") || norm.startsWith("__MACOSX/")) continue
                    val ext = leaf.substringAfterLast('.', "").lowercase()
                    if (ext in PAGE_EXTS) {
                        imageEntries.add(e)
                    }
                }
                if (imageEntries.isEmpty()) error("No image pages found in CBZ")
                val sorted = imageEntries.sortedWith { a, b -> compareNatural(a.name, b.name) }
                    .take(MAX_COMIC_PAGES)

                val outPaths = ArrayList<String>(sorted.size)
                val buf = ByteArray(32 * 1024)
                var totalWritten = 0L

                sorted.forEachIndexed { idx, entry ->
                    val ext = entry.name.substringAfterLast('.', "jpg").lowercase()
                    val safeOut = File(sessionDir, String.format(java.util.Locale.US, "page_%04d.%s", idx + 1, ext))
                    var pageWritten = 0L
                    zip.getInputStream(entry).use { input ->
                        java.io.BufferedOutputStream(java.io.FileOutputStream(safeOut), 32 * 1024).use { out ->
                            var r: Int
                            while (input.read(buf).also { r = it } != -1) {
                                pageWritten += r
                                totalWritten += r
                                if (pageWritten > MAX_PAGE_BYTES || totalWritten > MAX_TOTAL_COMIC_BYTES) {
                                    throw FileOperationException(FileOpError.ArchiveLimitExceeded)
                                }
                                out.write(buf, 0, r)
                            }
                            out.flush()
                        }
                    }
                    if (safeOut.length() > 0L) {
                        outPaths.add(safeOut.absolutePath)
                    }
                }
                if (outPaths.isEmpty()) error("Unable to decode CBZ pages")
                outPaths
            }
        }
    }

    private fun compareNatural(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val na = a.length
        val nb = b.length
        while (ia < na && ib < nb) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var za = ia
                while (za < na && a[za] == '0') za++
                var zb = ib
                while (zb < nb && b[zb] == '0') zb++
                var ea = za
                while (ea < na && a[ea].isDigit()) ea++
                var eb = zb
                while (eb < nb && b[eb].isDigit()) eb++
                val lenDiff = (ea - za) - (eb - zb)
                if (lenDiff != 0) return lenDiff
                for (k in 0 until (ea - za)) {
                    val d = a[za + k].compareTo(b[zb + k])
                    if (d != 0) return d
                }
                val rawLenDiff = (ea - ia) - (eb - ib)
                if (rawLenDiff != 0) return rawLenDiff
                ia = ea
                ib = eb
            } else {
                val d = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (d != 0) return d
                ia++
                ib++
            }
        }
        return na - nb
    }
}
