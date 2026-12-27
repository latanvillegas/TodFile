package com.example.core.fs

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

enum class DocTextAlign {
    START,
    CENTER,
    END
}

data class StyledTextRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val monospace: Boolean = false,
    val linkUrl: String? = null
)

sealed interface StructuredDocBlock {
    data class MetadataCard(val entries: List<Pair<String, String>>) : StructuredDocBlock
    data class Heading(
        val level: Int,
        val runs: List<StyledTextRun>,
        val align: DocTextAlign = DocTextAlign.START
    ) : StructuredDocBlock

    data class Paragraph(
        val runs: List<StyledTextRun>,
        val align: DocTextAlign = DocTextAlign.START,
        val bulletPrefix: String? = null,
        val indentLevel: Int = 0,
        val isQuote: Boolean = false
    ) : StructuredDocBlock

    data class CodeBlock(
        val code: String,
        val language: String = ""
    ) : StructuredDocBlock

    data class Table(
        val rows: List<List<String>>,
        val hasHeaderRow: Boolean = true
    ) : StructuredDocBlock

    data object Divider : StructuredDocBlock
}

data class StructuredDocSection(
    val title: String,
    val blocks: List<StructuredDocBlock>
)

data class StructuredDocument(
    val title: String? = null,
    val formatLabel: String = "",
    val sections: List<StructuredDocSection>
) {
    fun toPlainText(maxChars: Int = 250_000): String {
        val sb = StringBuilder()
        sections.forEachIndexed { sIdx, sec ->
            if (sections.size > 1 && sec.title.isNotBlank()) {
                if (sIdx > 0) sb.append("\n\n")
                sb.append("=== ").append(sec.title).append(" ===\n")
            }
            sec.blocks.forEach { block ->
                if (sb.length >= maxChars) return sb.toString().take(maxChars)
                when (block) {
                    is StructuredDocBlock.MetadataCard -> {
                        block.entries.forEach { (k, v) ->
                            sb.append(k).append(": ").append(v).append('\n')
                        }
                        sb.append('\n')
                    }
                    is StructuredDocBlock.Heading -> {
                        sb.append(block.runs.joinToString("") { it.text }).append("\n\n")
                    }
                    is StructuredDocBlock.Paragraph -> {
                        if (!block.bulletPrefix.isNullOrEmpty()) {
                            sb.append("  ".repeat(block.indentLevel)).append(block.bulletPrefix).append(' ')
                        }
                        sb.append(block.runs.joinToString("") { it.text }).append('\n')
                    }
                    is StructuredDocBlock.CodeBlock -> {
                        sb.append(block.code).append("\n\n")
                    }
                    is StructuredDocBlock.Table -> {
                        block.rows.forEach { row ->
                            sb.append(row.joinToString(" | ") { it.replace('\n', ' ').trim() }).append('\n')
                        }
                        sb.append('\n')
                    }
                    StructuredDocBlock.Divider -> sb.append("---\n")
                }
            }
        }
        return sb.toString().trim().take(maxChars)
    }
}

/**
 * 100% offline, zero-dependency Markdown AST parser & Markdown syntax highlighter.
 * Eliminates C-like keyword and English apostrophe false-positives on narrative .md files.
 */
object MarkdownDocumentParser {

    private const val MAX_MD_PARSE_CHARS = 300_000

    fun tokenizeMarkdown(text: String, maxLength: Int = 80_000): List<SyntaxToken> {
        if (text.isEmpty() || text.length > maxLength) return emptyList()
        val tokens = ArrayList<SyntaxToken>(128)
        val len = text.length
        var lineStart = 0
        var inFence = false
        var fenceMarker = "```"
        var inFrontmatter = false

        // Detect YAML frontmatter at byte 0 (`---\n ... \n---`)
        if (text.startsWith("---\n") || text.startsWith("---\r\n")) {
            inFrontmatter = true
        }

        var lineIndex = 0
        while (lineStart <= len) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) len else it }
            val line = text.substring(lineStart, lineEnd)
            val trimmed = line.trimStart()
            val leadSpaces = line.length - trimmed.length

            if (inFrontmatter) {
                if (lineIndex == 0) {
                    tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.COMMENT))
                } else if (trimmed == "---" || trimmed == "...") {
                    tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.COMMENT))
                    inFrontmatter = false
                } else {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        tokens.add(SyntaxToken(lineStart, lineStart + colon, SyntaxTokenKind.KEYWORD))
                        if (colon + 1 < line.length) {
                            tokens.add(SyntaxToken(lineStart + colon + 1, lineEnd, SyntaxTokenKind.STRING))
                        }
                    } else if (trimmed.startsWith("#")) {
                        tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.COMMENT))
                    }
                }
            } else if (inFence) {
                tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.STRING))
                if (trimmed.startsWith(fenceMarker)) {
                    inFence = false
                }
            } else if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = true
                fenceMarker = trimmed.take(3)
                tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.ANNOTATION))
            } else if (trimmed.startsWith("#")) {
                var hashes = 0
                while (hashes < trimmed.length && hashes < 6 && trimmed[hashes] == '#') hashes++
                if (hashes in 1..6 && (hashes == trimmed.length || trimmed[hashes] == ' ')) {
                    tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.KEYWORD))
                } else {
                    tokenizeInlineMarkdown(line, lineStart, tokens)
                }
            } else if (trimmed.startsWith(">")) {
                tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.COMMENT))
            } else if (isHorizontalRule(trimmed)) {
                tokens.add(SyntaxToken(lineStart, lineEnd, SyntaxTokenKind.COMMENT))
            } else {
                var inlineOffset = 0
                // Highlight bullet or numbered list prefix only at start of line
                val listMarkerLen = matchListMarkerLength(trimmed)
                if (listMarkerLen > 0) {
                    val absMarkerStart = lineStart + leadSpaces
                    val absMarkerEnd = absMarkerStart + listMarkerLen
                    tokens.add(SyntaxToken(absMarkerStart, absMarkerEnd, SyntaxTokenKind.NUMBER))
                    inlineOffset = leadSpaces + listMarkerLen
                }
                if (inlineOffset < line.length) {
                    tokenizeInlineMarkdown(line.substring(inlineOffset), lineStart + inlineOffset, tokens)
                }
            }

            if (lineEnd >= len) break
            lineStart = lineEnd + 1
            lineIndex++
        }
        return tokens
    }

    private fun tokenizeInlineMarkdown(segment: String, baseOffset: Int, out: MutableList<SyntaxToken>) {
        var i = 0
        val n = segment.length
        while (i < n) {
            val ch = segment[i]
            // Inline code `...`
            if (ch == '`') {
                var ticks = 1
                while (i + ticks < n && segment[i + ticks] == '`') ticks++
                val delim = "`".repeat(ticks)
                val close = segment.indexOf(delim, i + ticks)
                if (close >= 0) {
                    out.add(SyntaxToken(baseOffset + i, baseOffset + close + ticks, SyntaxTokenKind.STRING))
                    i = close + ticks
                    continue
                }
            }
            // Bold **...** or __...__
            if ((ch == '*' || ch == '_') && i + 1 < n && segment[i + 1] == ch) {
                val delim = "$ch$ch"
                val close = segment.indexOf(delim, i + 2)
                if (close > i + 2) {
                    out.add(SyntaxToken(baseOffset + i, baseOffset + close + 2, SyntaxTokenKind.ANNOTATION))
                    i = close + 2
                    continue
                }
            }
            // Markdown link [label](url)
            if (ch == '[') {
                val closeBracket = segment.indexOf(']', i + 1)
                if (closeBracket > i && closeBracket + 1 < n && segment[closeBracket + 1] == '(') {
                    val closeParen = segment.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 1) {
                        out.add(SyntaxToken(baseOffset + i, baseOffset + closeBracket + 1, SyntaxTokenKind.KEYWORD))
                        out.add(SyntaxToken(baseOffset + closeBracket + 1, baseOffset + closeParen + 1, SyntaxTokenKind.STRING))
                        i = closeParen + 1
                        continue
                    }
                }
            }
            i++
        }
    }

    fun parse(rawMarkdown: String): StructuredDocument {
        val text = rawMarkdown.replace("\r\n", "\n").replace('\r', '\n').take(MAX_MD_PARSE_CHARS)
        val lines = text.split('\n')
        val blocks = ArrayList<StructuredDocBlock>()
        var idx = 0
        var docTitle: String? = null

        // 1. Optional YAML frontmatter
        if (lines.isNotEmpty() && lines[0].trim() == "---") {
            var endFm = -1
            for (k in 1 until minOf(lines.size, 80)) {
                val t = lines[k].trim()
                if (t == "---" || t == "...") {
                    endFm = k
                    break
                }
            }
            if (endFm > 0) {
                val meta = ArrayList<Pair<String, String>>()
                var currentKey: String? = null
                val currentVal = StringBuilder()
                fun flushMeta() {
                    val k = currentKey
                    if (!k.isNullOrBlank()) {
                        val v = currentVal.toString().trim().trim('"', '\'')
                        if (v.isNotEmpty()) meta.add(k to v)
                    }
                    currentKey = null
                    currentVal.setLength(0)
                }
                for (k in 1 until endFm) {
                    val ln = lines[k]
                    val trimmed = ln.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                    if (!ln.startsWith(" ") && !ln.startsWith("\t") && ln.contains(':')) {
                        flushMeta()
                        val c = ln.indexOf(':')
                        currentKey = ln.substring(0, c).trim()
                        val rest = ln.substring(c + 1).trim()
                        if (rest != ">" && rest != "|" && rest != ">-" && rest != "|-") {
                            currentVal.append(rest)
                        }
                    } else if (currentKey != null) {
                        if (currentVal.isNotEmpty()) currentVal.append(' ')
                        currentVal.append(trimmed)
                    }
                }
                flushMeta()
                if (meta.isNotEmpty()) {
                    docTitle = meta.firstOrNull { it.first.equals("title", true) || it.first.equals("name", true) }?.second
                    blocks.add(StructuredDocBlock.MetadataCard(meta))
                }
                idx = endFm + 1
            }
        }

        val paragraphBuf = ArrayList<String>()
        fun flushParagraph() {
            if (paragraphBuf.isEmpty()) return
            val joined = paragraphBuf.joinToString(" ").trim()
            paragraphBuf.clear()
            if (joined.isNotEmpty()) {
                blocks.add(StructuredDocBlock.Paragraph(runs = parseInlineRuns(joined)))
            }
        }

        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                flushParagraph()
                idx++
                continue
            }

            // Fenced code block
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flushParagraph()
                val fence = trimmed.take(3)
                val lang = trimmed.substring(3).trim()
                val codeLines = ArrayList<String>()
                idx++
                while (idx < lines.size && !lines[idx].trimStart().startsWith(fence)) {
                    codeLines.add(lines[idx])
                    idx++
                }
                if (idx < lines.size) idx++ // consume closing fence
                blocks.add(StructuredDocBlock.CodeBlock(code = codeLines.joinToString("\n"), language = lang))
                continue
            }

            // Pipe Table (`| A | B |` followed by `| --- | --- |`)
            if (trimmed.contains('|') && idx + 1 < lines.size && isMarkdownTableSeparator(lines[idx + 1])) {
                flushParagraph()
                val tableRows = ArrayList<List<String>>()
                val headerCells = splitPipeRow(trimmed)
                val colCount = headerCells.size.coerceAtLeast(1)
                tableRows.add(headerCells)
                idx += 2 // skip header + separator
                while (idx < lines.size && lines[idx].trim().contains('|') && lines[idx].trim().isNotEmpty()) {
                    val cells = splitPipeRow(lines[idx].trim())
                    val normalized = List(colCount) { c -> cells.getOrElse(c) { "" } }
                    tableRows.add(normalized)
                    idx++
                }
                blocks.add(StructuredDocBlock.Table(rows = tableRows, hasHeaderRow = true))
                continue
            }

            // Horizontal rule
            if (isHorizontalRule(trimmed)) {
                flushParagraph()
                blocks.add(StructuredDocBlock.Divider)
                idx++
                continue
            }

            // ATX Heading
            if (trimmed.startsWith("#")) {
                var level = 0
                while (level < trimmed.length && level < 6 && trimmed[level] == '#') level++
                if (level in 1..6 && (level == trimmed.length || trimmed[level] == ' ')) {
                    flushParagraph()
                    val headingText = trimmed.substring(level).trim().trimEnd('#').trim()
                    if (docTitle == null && level == 1 && headingText.isNotEmpty()) docTitle = headingText
                    blocks.add(StructuredDocBlock.Heading(level = level, runs = parseInlineRuns(headingText)))
                    idx++
                    continue
                }
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = ArrayList<String>()
                while (idx < lines.size && lines[idx].trimStart().startsWith(">")) {
                    quoteLines.add(lines[idx].trimStart().removePrefix(">").trimStart())
                    idx++
                }
                val joined = quoteLines.joinToString(" ").trim()
                if (joined.isNotEmpty()) {
                    blocks.add(StructuredDocBlock.Paragraph(runs = parseInlineRuns(joined), isQuote = true))
                }
                continue
            }

            // Bullet or numbered list item
            val leadSpaces = line.length - line.trimStart().length
            val markerLen = matchListMarkerLength(trimmed)
            if (markerLen > 0) {
                flushParagraph()
                val rawMarker = trimmed.substring(0, markerLen).trim()
                var body = trimmed.substring(markerLen).trim()
                val bullet = when {
                    body.startsWith("[x] ", ignoreCase = true) -> {
                        body = body.substring(4).trimStart()
                        "☑"
                    }
                    body.startsWith("[ ] ") -> {
                        body = body.substring(4).trimStart()
                        "☐"
                    }
                    rawMarker == "-" || rawMarker == "*" || rawMarker == "+" -> "•"
                    else -> rawMarker
                }
                // Continuation indented lines belonging to same list item
                idx++
                while (idx < lines.size) {
                    val nextLine = lines[idx]
                    val nextTrim = nextLine.trim()
                    if (nextTrim.isEmpty()) break
                    val nextLead = nextLine.length - nextLine.trimStart().length
                    if (matchListMarkerLength(nextTrim) > 0 || nextTrim.startsWith("#") ||
                        nextTrim.startsWith("```") || nextTrim.startsWith(">") || nextLead < 2
                    ) {
                        break
                    }
                    body = "$body $nextTrim"
                    idx++
                }
                blocks.add(
                    StructuredDocBlock.Paragraph(
                        runs = parseInlineRuns(body),
                        bulletPrefix = bullet,
                        indentLevel = (leadSpaces / 2).coerceIn(0, 4)
                    )
                )
                continue
            }

            paragraphBuf.add(trimmed)
            idx++
        }
        flushParagraph()

        return StructuredDocument(
            title = docTitle,
            formatLabel = "Markdown",
            sections = listOf(StructuredDocSection(title = docTitle ?: "Markdown", blocks = blocks))
        )
    }

    fun parseInlineRuns(text: String): List<StyledTextRun> {
        if (text.isEmpty()) return emptyList()
        val runs = ArrayList<StyledTextRun>()
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) {
                runs.add(StyledTextRun(plain.toString()))
                plain.setLength(0)
            }
        }
        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < n) {
                plain.append(text[i + 1])
                i += 2
                continue
            }
            if (ch == '`') {
                var ticks = 1
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val delim = "`".repeat(ticks)
                val close = text.indexOf(delim, i + ticks)
                if (close >= 0) {
                    flushPlain()
                    runs.add(StyledTextRun(text.substring(i + ticks, close), monospace = true))
                    i = close + ticks
                    continue
                }
            }
            if ((ch == '*' || ch == '_') && i + 2 < n && text[i + 1] == ch && text[i + 2] == ch) {
                val delim = "$ch$ch$ch"
                val close = text.indexOf(delim, i + 3)
                if (close > i + 3) {
                    flushPlain()
                    runs.add(StyledTextRun(text.substring(i + 3, close), bold = true, italic = true))
                    i = close + 3
                    continue
                }
            }
            if ((ch == '*' || ch == '_') && i + 1 < n && text[i + 1] == ch) {
                val delim = "$ch$ch"
                val close = text.indexOf(delim, i + 2)
                if (close > i + 2) {
                    flushPlain()
                    runs.add(StyledTextRun(text.substring(i + 2, close), bold = true))
                    i = close + 2
                    continue
                }
            }
            if (ch == '~' && i + 1 < n && text[i + 1] == '~') {
                val close = text.indexOf("~~", i + 2)
                if (close > i + 2) {
                    flushPlain()
                    runs.add(StyledTextRun(text.substring(i + 2, close), strikethrough = true))
                    i = close + 2
                    continue
                }
            }
            if ((ch == '*' || ch == '_') && (i == 0 || !text[i - 1].isLetterOrDigit())) {
                val close = text.indexOf(ch, i + 1)
                if (close > i + 1 && (close + 1 == n || !text[close + 1].isLetterOrDigit())) {
                    flushPlain()
                    runs.add(StyledTextRun(text.substring(i + 1, close), italic = true))
                    i = close + 1
                    continue
                }
            }
            if (ch == '[') {
                val closeBracket = text.indexOf(']', i + 1)
                if (closeBracket > i && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 1) {
                        flushPlain()
                        val label = text.substring(i + 1, closeBracket)
                        val url = text.substring(closeBracket + 2, closeParen).trim()
                        runs.add(StyledTextRun(label.ifBlank { url }, underline = true, linkUrl = url))
                        i = closeParen + 1
                        continue
                    }
                }
            }
            plain.append(ch)
            i++
        }
        flushPlain()
        return runs
    }

    private fun isHorizontalRule(trimmed: String): Boolean {
        if (trimmed.length < 3) return false
        val first = trimmed[0]
        if (first != '-' && first != '*' && first != '_') return false
        var count = 0
        for (c in trimmed) {
            if (c == first) count++
            else if (c != ' ') return false
        }
        return count >= 3
    }

    private fun matchListMarkerLength(trimmed: String): Int {
        if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) return 2
        var d = 0
        while (d < trimmed.length && d < 6 && trimmed[d].isDigit()) d++
        if (d > 0 && d + 1 < trimmed.length && (trimmed[d] == '.' || trimmed[d] == ')') && trimmed[d + 1] == ' ') {
            return d + 2
        }
        return 0
    }

    private fun isMarkdownTableSeparator(line: String): Boolean {
        val t = line.trim()
        if (!t.contains('|') || !t.contains('-')) return false
        val cells = splitPipeRow(t)
        if (cells.isEmpty()) return false
        return cells.all { cell ->
            val c = cell.trim()
            c.isNotEmpty() && c.all { it == '-' || it == ':' } && c.count { it == '-' } >= 2
        }
    }

    private fun splitPipeRow(trimmed: String): List<String> {
        val stripped = trimmed.removePrefix("|").removeSuffix("|")
        return stripped.split('|').map { it.trim() }
    }
}

/**
 * 100% offline structured parser for OOXML (DOCX, XLSX, PPTX), OpenDocument (ODT, ODS, ODP), and RTF.
 * Preserves tables (<w:tbl>, <table:table>, XLSX worksheets, RTF \row/\cell), headings, bold/italic/underline runs,
 * alignments, and multi-sheet workbooks without external Office dependencies.
 */
object StructuredOfficeParser {

    private const val MAX_XML_ENTRY_BYTES = 10 * 1024 * 1024
    private const val MAX_BLOCKS_PER_SECTION = 2_500
    private const val MAX_TABLE_ROWS = 600
    private const val MAX_TABLE_COLS = 40

    fun parseFile(file: File, explicitExt: String? = null): Result<StructuredDocument> = runCatching {
        require(file.exists() && file.isFile) { "Office file not found" }
        val ext = (explicitExt ?: file.extension).lowercase(Locale.ROOT)
        when (ext) {
            "rtf" -> parseRtf(file)
            "docx" -> ZipFile(file).use { parseDocx(it) }
            "xlsx" -> ZipFile(file).use { parseXlsx(it) }
            "pptx" -> ZipFile(file).use { parsePptx(it) }
            "odt", "ods", "odp" -> ZipFile(file).use { parseOpenDocument(it, ext) }
            else -> error("Unsupported Office format: $ext")
        }
    }

    private fun newSafeSaxParser() = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    }.newSAXParser()

    private fun readZipBytesBounded(zip: ZipFile, entryName: String, maxBytes: Int = MAX_XML_ENTRY_BYTES): ByteArray? {
        val entry = zip.getEntry(entryName) ?: return null
        return zip.getInputStream(entry).use { readBounded(it, maxBytes) }
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val r = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (r <= 0) break
            bos.write(buf, 0, r)
            total += r
        }
        return bos.toByteArray()
    }

    private fun parseXmlBytes(bytes: ByteArray, handler: DefaultHandler) {
        val parser = newSafeSaxParser()
        val reader = parser.xmlReader
        reader.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        reader.contentHandler = handler
        reader.parse(InputSource(ByteArrayInputStream(bytes)))
    }

    // -------------------------------------------------------------------------
    // DOCX (WordprocessingML: headings, styled runs, lists, real <w:tbl> tables)
    // -------------------------------------------------------------------------
    private fun parseDocx(zip: ZipFile): StructuredDocument {
        val headingStyles = HashMap<String, Int>()
        readZipBytesBounded(zip, "word/styles.xml", 2 * 1024 * 1024)?.let { styleBytes ->
            runCatching {
                parseXmlBytes(styleBytes, object : DefaultHandler() {
                    var currentStyleId: String? = null
                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        val tag = localTag(localName, qName)
                        if (tag == "style") {
                            currentStyleId = attrVal(attrs, "styleId")
                        } else if (tag == "name" && currentStyleId != null) {
                            val nameVal = attrVal(attrs, "val")?.lowercase(Locale.ROOT).orEmpty()
                            val lvl = when {
                                nameVal == "title" || nameVal.startsWith("heading 1") || nameVal.startsWith("título 1") || nameVal.startsWith("titulo 1") -> 1
                                nameVal.startsWith("subtitle") || nameVal.startsWith("heading 2") || nameVal.startsWith("título 2") || nameVal.startsWith("titulo 2") -> 2
                                nameVal.startsWith("heading 3") || nameVal.startsWith("título 3") || nameVal.startsWith("titulo 3") -> 3
                                nameVal.startsWith("heading 4") -> 4
                                else -> 0
                            }
                            if (lvl > 0) headingStyles[currentStyleId!!] = lvl
                        } else if (tag == "outlineLvl" && currentStyleId != null) {
                            val v = attrVal(attrs, "val")?.toIntOrNull()
                            if (v != null && v in 0..5) {
                                headingStyles.putIfAbsent(currentStyleId!!, v + 1)
                            }
                        }
                    }
                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        if (localTag(localName, qName) == "style") currentStyleId = null
                    }
                })
            }
        }

        val docBytes = readZipBytesBounded(zip, "word/document.xml") ?: error("Invalid DOCX: missing word/document.xml")
        val blocks = ArrayList<StructuredDocBlock>()

        parseXmlBytes(docBytes, object : DefaultHandler() {
            var tableDepth = 0
            val tableRows = ArrayList<List<String>>()
            var tableHasExplicitHeader = false
            var currentRowCells = ArrayList<String>()
            var currentRowIsHeader = false
            var inCell = false
            val cellParagraphs = ArrayList<String>()
            var cellGridSpan = 1

            var inParagraph = false
            var pHeadingLevel = 0
            var pAlign = DocTextAlign.START
            var pIsList = false
            var pListIndent = 0
            val pRuns = ArrayList<StyledTextRun>()

            var inRun = false
            var rBold = false
            var rItalic = false
            var rUnderline = false
            var rStrike = false
            val rText = StringBuilder()
            var inTextNode = false

            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                if (blocks.size >= MAX_BLOCKS_PER_SECTION) return
                when (localTag(localName, qName)) {
                    "tbl" -> {
                        tableDepth++
                        if (tableDepth == 1) {
                            tableRows.clear()
                            tableHasExplicitHeader = false
                        }
                    }
                    "tr" -> if (tableDepth == 1) {
                        currentRowCells = ArrayList()
                        currentRowIsHeader = false
                    }
                    "tblHeader" -> if (tableDepth == 1) {
                        currentRowIsHeader = true
                    }
                    "tc" -> if (tableDepth == 1) {
                        inCell = true
                        cellParagraphs.clear()
                        cellGridSpan = 1
                    }
                    "gridSpan" -> if (tableDepth == 1 && inCell) {
                        cellGridSpan = (attrVal(attrs, "val")?.toIntOrNull() ?: 1).coerceIn(1, 12)
                    }
                    "p" -> {
                        inParagraph = true
                        pHeadingLevel = 0
                        pAlign = DocTextAlign.START
                        pIsList = false
                        pListIndent = 0
                        pRuns.clear()
                    }
                    "pStyle" -> if (inParagraph) {
                        val sid = attrVal(attrs, "val").orEmpty()
                        val mapped = headingStyles[sid] ?: when {
                            sid.equals("Title", true) || sid.startsWith("Heading1", true) || sid.startsWith("Ttulo1", true) -> 1
                            sid.startsWith("Heading2", true) || sid.startsWith("Subtitle", true) || sid.startsWith("Ttulo2", true) -> 2
                            sid.startsWith("Heading3", true) || sid.startsWith("Ttulo3", true) -> 3
                            else -> 0
                        }
                        if (mapped > 0) pHeadingLevel = mapped
                    }
                    "jc" -> if (inParagraph && !inCell) {
                        pAlign = when (attrVal(attrs, "val")?.lowercase(Locale.ROOT)) {
                            "center" -> DocTextAlign.CENTER
                            "right", "end" -> DocTextAlign.END
                            else -> DocTextAlign.START
                        }
                    }
                    "numPr" -> if (inParagraph) pIsList = true
                    "ilvl" -> if (inParagraph) {
                        pListIndent = (attrVal(attrs, "val")?.toIntOrNull() ?: 0).coerceIn(0, 4)
                    }
                    "r" -> if (inParagraph) {
                        inRun = true
                        rBold = false
                        rItalic = false
                        rUnderline = false
                        rStrike = false
                        rText.setLength(0)
                    }
                    "b" -> if (inRun) {
                        val v = attrVal(attrs, "val")
                        rBold = v == null || (!v.equals("false", true) && v != "0")
                    }
                    "i" -> if (inRun) {
                        val v = attrVal(attrs, "val")
                        rItalic = v == null || (!v.equals("false", true) && v != "0")
                    }
                    "u" -> if (inRun) {
                        val v = attrVal(attrs, "val")
                        rUnderline = v != null && !v.equals("none", true) && !v.equals("false", true)
                    }
                    "strike" -> if (inRun) {
                        val v = attrVal(attrs, "val")
                        rStrike = v == null || (!v.equals("false", true) && v != "0")
                    }
                    "t", "delText", "instrText" -> {
                        if (localTag(localName, qName) == "t" && inParagraph) inTextNode = true
                    }
                    "tab" -> if (inRun) rText.append("    ")
                    "br", "cr" -> if (inRun) {
                        val brType = attrVal(attrs, "type")
                        if (brType.equals("page", true) && tableDepth == 0) {
                            rText.append('\n')
                        } else {
                            rText.append('\n')
                        }
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inTextNode && inRun) {
                    rText.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (localTag(localName, qName)) {
                    "t" -> inTextNode = false
                    "r" -> if (inRun) {
                        if (rText.isNotEmpty()) {
                            pRuns.add(
                                StyledTextRun(
                                    text = rText.toString(),
                                    bold = rBold,
                                    italic = rItalic,
                                    underline = rUnderline,
                                    strikethrough = rStrike
                                )
                            )
                        }
                        inRun = false
                    }
                    "p" -> if (inParagraph) {
                        val merged = mergeAdjacentRuns(pRuns)
                        val plainText = merged.joinToString("") { it.text }.trim()
                        if (tableDepth == 1 && inCell) {
                            if (plainText.isNotEmpty()) cellParagraphs.add(plainText)
                        } else if (tableDepth == 0 && plainText.isNotEmpty() && blocks.size < MAX_BLOCKS_PER_SECTION) {
                            if (pHeadingLevel > 0) {
                                blocks.add(StructuredDocBlock.Heading(pHeadingLevel, merged, pAlign))
                            } else {
                                blocks.add(
                                    StructuredDocBlock.Paragraph(
                                        runs = merged,
                                        align = pAlign,
                                        bulletPrefix = if (pIsList) "•" else null,
                                        indentLevel = pListIndent
                                    )
                                )
                            }
                        }
                        inParagraph = false
                    }
                    "tc" -> if (tableDepth == 1 && inCell) {
                        val cellText = cellParagraphs.joinToString("\n").trim()
                        if (currentRowCells.size < MAX_TABLE_COLS) {
                            currentRowCells.add(cellText)
                            for (spanIdx in 1 until cellGridSpan) {
                                if (currentRowCells.size < MAX_TABLE_COLS) currentRowCells.add("")
                            }
                        }
                        inCell = false
                    }
                    "tr" -> if (tableDepth == 1) {
                        if (currentRowCells.any { it.isNotBlank() } && tableRows.size < MAX_TABLE_ROWS) {
                            if (tableRows.isEmpty() && currentRowIsHeader) {
                                tableHasExplicitHeader = true
                            }
                            tableRows.add(currentRowCells.toList())
                        }
                    }
                    "tbl" -> {
                        if (tableDepth == 1 && tableRows.isNotEmpty() && blocks.size < MAX_BLOCKS_PER_SECTION) {
                            val maxCols = tableRows.maxOf { it.size }.coerceIn(1, MAX_TABLE_COLS)
                            val rect = tableRows.map { r -> List(maxCols) { idx -> r.getOrElse(idx) { "" } } }
                            blocks.add(
                                StructuredDocBlock.Table(
                                    rows = rect,
                                    hasHeaderRow = tableHasExplicitHeader || rect.size > 1
                                )
                            )
                            tableRows.clear()
                        }
                        tableDepth = (tableDepth - 1).coerceAtLeast(0)
                    }
                }
            }
        })

        return StructuredDocument(
            formatLabel = "Word (DOCX)",
            sections = listOf(StructuredDocSection(title = "Documento", blocks = blocks))
        )
    }

    // -------------------------------------------------------------------------
    // XLSX (SpreadsheetML: sharedStrings + workbook sheet names + coordinate grid)
    // -------------------------------------------------------------------------
    private fun parseXlsx(zip: ZipFile): StructuredDocument {
        val sharedStrings = ArrayList<String>()
        readZipBytesBounded(zip, "xl/sharedStrings.xml")?.let { ssBytes ->
            runCatching {
                parseXmlBytes(ssBytes, object : DefaultHandler() {
                    var inSi = false
                    var inT = false
                    val sb = StringBuilder()
                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        when (localTag(localName, qName)) {
                            "si" -> { inSi = true; sb.setLength(0) }
                            "t" -> if (inSi) inT = true
                        }
                    }
                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (inSi && inT) sb.append(ch, start, length)
                    }
                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        when (localTag(localName, qName)) {
                            "t" -> inT = false
                            "si" -> {
                                sharedStrings.add(sb.toString())
                                inSi = false
                            }
                        }
                    }
                })
            }
        }

        val relMap = HashMap<String, String>()
        readZipBytesBounded(zip, "xl/_rels/workbook.xml.rels", 512 * 1024)?.let { relBytes ->
            runCatching {
                parseXmlBytes(relBytes, object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        if (localTag(localName, qName) == "Relationship") {
                            val id = attrVal(attrs, "Id")
                            val target = attrVal(attrs, "Target")
                            if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                                val normalized = if (target.startsWith("/")) target.removePrefix("/")
                                else if (target.startsWith("xl/")) target
                                else "xl/${target.removePrefix("./")}"
                                relMap[id] = normalized
                            }
                        }
                    }
                })
            }
        }

        val sheetTargets = ArrayList<Pair<String, String>>()
        readZipBytesBounded(zip, "xl/workbook.xml", 512 * 1024)?.let { wbBytes ->
            runCatching {
                parseXmlBytes(wbBytes, object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        if (localTag(localName, qName) == "sheet") {
                            val name = attrVal(attrs, "name")?.ifBlank { null } ?: "Sheet ${sheetTargets.size + 1}"
                            val rId = attrVal(attrs, "id")
                            val target = (rId?.let { relMap[it] })
                                ?: "xl/worksheets/sheet${sheetTargets.size + 1}.xml"
                            if (zip.getEntry(target) != null) {
                                sheetTargets.add(name to target)
                            }
                        }
                    }
                })
            }
        }

        if (sheetTargets.isEmpty()) {
            val en = zip.entries()
            val discovered = ArrayList<String>()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                if (e.name.startsWith("xl/worksheets/sheet") && e.name.endsWith(".xml")) {
                    discovered.add(e.name)
                }
            }
            discovered.sortedWith { a, b -> compareNaturalStrings(a, b) }.forEachIndexed { idx, entryName ->
                sheetTargets.add("Hoja ${idx + 1}" to entryName)
            }
        }

        val sections = ArrayList<StructuredDocSection>()
        for ((sheetName, entryPath) in sheetTargets.take(24)) {
            val sheetBytes = readZipBytesBounded(zip, entryPath) ?: continue
            val rows = ArrayList<List<String>>()
            runCatching {
                parseXmlBytes(sheetBytes, object : DefaultHandler() {
                    var currentRow = ArrayList<String>()
                    var inCell = false
                    var cellColIdx = -1
                    var cellType = ""
                    var inV = false
                    var inIsT = false
                    val valBuf = StringBuilder()

                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        if (rows.size >= MAX_TABLE_ROWS) return
                        when (localTag(localName, qName)) {
                            "row" -> currentRow = ArrayList()
                            "c" -> {
                                inCell = true
                                cellType = attrVal(attrs, "t").orEmpty()
                                val ref = attrVal(attrs, "r").orEmpty()
                                cellColIdx = parseExcelColumnIndex(ref)
                                valBuf.setLength(0)
                            }
                            "v" -> if (inCell) inV = true
                            "t" -> if (inCell && cellType == "inlineStr") inIsT = true
                        }
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (inCell && (inV || inIsT)) {
                            valBuf.append(ch, start, length)
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        when (localTag(localName, qName)) {
                            "v" -> inV = false
                            "t" -> inIsT = false
                            "c" -> if (inCell) {
                                val raw = valBuf.toString().trim()
                                val resolved = when (cellType) {
                                    "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                    "b" -> if (raw == "1") "TRUE" else if (raw == "0") "FALSE" else raw
                                    else -> raw
                                }
                                val targetCol = if (cellColIdx >= 0) cellColIdx else currentRow.size
                                if (targetCol < MAX_TABLE_COLS) {
                                    while (currentRow.size < targetCol) currentRow.add("")
                                    if (currentRow.size == targetCol) currentRow.add(resolved)
                                    else currentRow[targetCol] = resolved
                                }
                                inCell = false
                            }
                            "row" -> {
                                while (currentRow.isNotEmpty() && currentRow.last().isBlank()) {
                                    currentRow.removeAt(currentRow.lastIndex)
                                }
                                if (currentRow.isNotEmpty() && rows.size < MAX_TABLE_ROWS) {
                                    rows.add(currentRow.toList())
                                }
                            }
                        }
                    }
                })
            }
            val blocks = if (rows.isNotEmpty()) {
                val maxCols = rows.maxOf { it.size }.coerceIn(1, MAX_TABLE_COLS)
                val normalized = rows.map { r -> List(maxCols) { idx -> r.getOrElse(idx) { "" } } }
                listOf(StructuredDocBlock.Table(rows = normalized, hasHeaderRow = true))
            } else {
                emptyList()
            }
            sections.add(StructuredDocSection(title = sheetName, blocks = blocks))
        }

        return StructuredDocument(
            formatLabel = "Excel (XLSX)",
            sections = sections.ifEmpty { listOf(StructuredDocSection("Hoja 1", emptyList())) }
        )
    }

    // -------------------------------------------------------------------------
    // PPTX (PresentationML: natural slide order + slide headings, bullets & tables)
    // -------------------------------------------------------------------------
    private fun parsePptx(zip: ZipFile): StructuredDocument {
        val slideEntries = ArrayList<String>()
        val en = zip.entries()
        var scanned = 0
        while (en.hasMoreElements() && scanned < 1000) {
            val e = en.nextElement()
            scanned++
            if (e.name.startsWith("ppt/slides/slide") && e.name.endsWith(".xml")) {
                slideEntries.add(e.name)
            }
        }
        slideEntries.sortWith { a, b -> compareNaturalStrings(a, b) }

        val sections = ArrayList<StructuredDocSection>()
        slideEntries.take(120).forEachIndexed { idx, entryName ->
            val bytes = readZipBytesBounded(zip, entryName) ?: return@forEachIndexed
            val slideBlocks = ArrayList<StructuredDocBlock>()
            runCatching {
                parseXmlBytes(bytes, object : DefaultHandler() {
                    var inPhTitle = false
                    var inShape = false
                    var inTable = false
                    val tableRows = ArrayList<List<String>>()
                    var rowCells = ArrayList<String>()
                    var inCell = false
                    val cellParts = ArrayList<String>()
                    var inP = false
                    val pBuf = StringBuilder()
                    var inAT = false

                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        when (localTag(localName, qName)) {
                            "sp" -> { inShape = true; inPhTitle = false }
                            "ph" -> if (inShape) {
                                val t = attrVal(attrs, "type").orEmpty()
                                if (t == "title" || t == "ctrTitle" || t == "subTitle") inPhTitle = true
                            }
                            "tbl" -> { inTable = true; tableRows.clear() }
                            "tr" -> if (inTable) rowCells = ArrayList()
                            "tc" -> if (inTable) { inCell = true; cellParts.clear() }
                            "p" -> { inP = true; pBuf.setLength(0) }
                            "t" -> if (inP) inAT = true
                            "br" -> if (inP) pBuf.append('\n')
                        }
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (inP && inAT) pBuf.append(ch, start, length)
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        when (localTag(localName, qName)) {
                            "t" -> inAT = false
                            "p" -> if (inP) {
                                val txt = pBuf.toString().trim()
                                if (txt.isNotEmpty()) {
                                    if (inTable && inCell) {
                                        cellParts.add(txt)
                                    } else if (!inTable) {
                                        if (inPhTitle || slideBlocks.isEmpty()) {
                                            slideBlocks.add(StructuredDocBlock.Heading(2, listOf(StyledTextRun(txt, bold = true))))
                                        } else {
                                            slideBlocks.add(
                                                StructuredDocBlock.Paragraph(
                                                    runs = listOf(StyledTextRun(txt)),
                                                    bulletPrefix = "•"
                                                )
                                            )
                                        }
                                    }
                                }
                                inP = false
                            }
                            "tc" -> if (inTable && inCell) {
                                if (rowCells.size < MAX_TABLE_COLS) rowCells.add(cellParts.joinToString("\n"))
                                inCell = false
                            }
                            "tr" -> if (inTable && rowCells.any { it.isNotBlank() } && tableRows.size < MAX_TABLE_ROWS) {
                                tableRows.add(rowCells.toList())
                            }
                            "tbl" -> if (inTable) {
                                if (tableRows.isNotEmpty()) {
                                    val cols = tableRows.maxOf { it.size }.coerceIn(1, MAX_TABLE_COLS)
                                    slideBlocks.add(
                                        StructuredDocBlock.Table(
                                            rows = tableRows.map { r -> List(cols) { c -> r.getOrElse(c) { "" } } },
                                            hasHeaderRow = true
                                        )
                                    )
                                }
                                inTable = false
                            }
                            "sp" -> { inShape = false; inPhTitle = false }
                        }
                    }
                })
            }
            sections.add(StructuredDocSection(title = "Diapositiva ${idx + 1}", blocks = slideBlocks))
        }

        return StructuredDocument(
            formatLabel = "PowerPoint (PPTX)",
            sections = sections.ifEmpty { listOf(StructuredDocSection("Presentación", emptyList())) }
        )
    }

    // -------------------------------------------------------------------------
    // OpenDocument (ODT, ODS, ODP: content.xml headings, lists, and tables)
    // -------------------------------------------------------------------------
    private fun parseOpenDocument(zip: ZipFile, ext: String): StructuredDocument {
        val contentBytes = readZipBytesBounded(zip, "content.xml") ?: error("Invalid OpenDocument: missing content.xml")
        val sections = ArrayList<StructuredDocSection>()
        val rootBlocks = ArrayList<StructuredDocBlock>()

        parseXmlBytes(contentBytes, object : DefaultHandler() {
            var inTable = false
            var currentTableName = ""
            val tableRows = ArrayList<List<String>>()
            var rowCells = ArrayList<String>()
            var inCell = false
            var cellRepeat = 1
            val cellParts = ArrayList<String>()

            var inTextBlock = false
            var headingLvl = 0
            var listDepth = 0
            val textBuf = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                when (localTag(localName, qName)) {
                    "table" -> {
                        inTable = true
                        currentTableName = attrVal(attrs, "name").orEmpty()
                        tableRows.clear()
                    }
                    "table-row" -> if (inTable) rowCells = ArrayList()
                    "table-cell" -> if (inTable) {
                        inCell = true
                        cellParts.clear()
                        cellRepeat = (attrVal(attrs, "number-columns-repeated")?.toIntOrNull() ?: 1).coerceIn(1, 16)
                    }
                    "list" -> listDepth++
                    "h" -> {
                        inTextBlock = true
                        headingLvl = (attrVal(attrs, "outline-level")?.toIntOrNull() ?: 2).coerceIn(1, 4)
                        textBuf.setLength(0)
                    }
                    "p" -> {
                        inTextBlock = true
                        headingLvl = 0
                        textBuf.setLength(0)
                    }
                    "s" -> if (inTextBlock) {
                        val c = (attrVal(attrs, "c")?.toIntOrNull() ?: 1).coerceIn(1, 16)
                        repeat(c) { textBuf.append(' ') }
                    }
                    "tab" -> if (inTextBlock) textBuf.append("    ")
                    "line-break" -> if (inTextBlock) textBuf.append('\n')
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inTextBlock) textBuf.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (localTag(localName, qName)) {
                    "list" -> listDepth = (listDepth - 1).coerceAtLeast(0)
                    "h", "p" -> if (inTextBlock) {
                        val txt = textBuf.toString().trim()
                        if (inTable && inCell) {
                            if (txt.isNotEmpty()) cellParts.add(txt)
                        } else if (txt.isNotEmpty() && rootBlocks.size < MAX_BLOCKS_PER_SECTION) {
                            if (headingLvl > 0) {
                                rootBlocks.add(StructuredDocBlock.Heading(headingLvl, listOf(StyledTextRun(txt, bold = true))))
                            } else {
                                rootBlocks.add(
                                    StructuredDocBlock.Paragraph(
                                        runs = listOf(StyledTextRun(txt)),
                                        bulletPrefix = if (listDepth > 0) "•" else null,
                                        indentLevel = (listDepth - 1).coerceIn(0, 4)
                                    )
                                )
                            }
                        }
                        inTextBlock = false
                    }
                    "table-cell" -> if (inTable && inCell) {
                        val txt = cellParts.joinToString("\n").trim()
                        val reps = if (txt.isEmpty()) cellRepeat.coerceAtMost(8) else cellRepeat
                        repeat(reps) {
                            if (rowCells.size < MAX_TABLE_COLS) rowCells.add(txt)
                        }
                        inCell = false
                    }
                    "table-row" -> if (inTable) {
                        while (rowCells.isNotEmpty() && rowCells.last().isBlank()) rowCells.removeAt(rowCells.lastIndex)
                        if (rowCells.isNotEmpty() && tableRows.size < MAX_TABLE_ROWS) {
                            tableRows.add(rowCells.toList())
                        }
                    }
                    "table" -> if (inTable) {
                        if (tableRows.isNotEmpty()) {
                            val cols = tableRows.maxOf { it.size }.coerceIn(1, MAX_TABLE_COLS)
                            val tblBlock = StructuredDocBlock.Table(
                                rows = tableRows.map { r -> List(cols) { c -> r.getOrElse(c) { "" } } },
                                hasHeaderRow = true
                            )
                            if (ext == "ods") {
                                sections.add(
                                    StructuredDocSection(
                                        title = currentTableName.ifBlank { "Hoja ${sections.size + 1}" },
                                        blocks = listOf(tblBlock)
                                    )
                                )
                            } else {
                                rootBlocks.add(tblBlock)
                            }
                        }
                        inTable = false
                    }
                }
            }
        })

        val finalSections = if (ext == "ods" && sections.isNotEmpty()) {
            sections
        } else {
            listOf(StructuredDocSection(title = ext.uppercase(Locale.ROOT), blocks = rootBlocks))
        }
        return StructuredDocument(formatLabel = ext.uppercase(Locale.ROOT), sections = finalSections)
    }

    // -------------------------------------------------------------------------
    // RTF (Rich Text Format: paragraphs, bold/italic/underline runs & \cell/\row tables)
    // -------------------------------------------------------------------------
    private fun parseRtf(file: File): StructuredDocument {
        val bytes = file.inputStream().use { readBounded(it, 4 * 1024 * 1024) }
        val raw = String(bytes, Charsets.ISO_8859_1)
        val ignoredGroups = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer")

        data class RtfState(var bold: Boolean = false, var italic: Boolean = false, var underline: Boolean = false)

        val stateStack = ArrayDeque<RtfState>()
        var state = RtfState()
        var depth = 0
        var skipDepth = -1

        val blocks = ArrayList<StructuredDocBlock>()
        val pRuns = ArrayList<StyledTextRun>()
        val runBuf = StringBuilder()
        val tableRows = ArrayList<List<String>>()
        var currentCells = ArrayList<String>()

        fun flushRun() {
            if (runBuf.isNotEmpty()) {
                pRuns.add(StyledTextRun(runBuf.toString(), bold = state.bold, italic = state.italic, underline = state.underline))
                runBuf.setLength(0)
            }
        }

        fun flushTableIfAny() {
            if (tableRows.isNotEmpty() && blocks.size < MAX_BLOCKS_PER_SECTION) {
                val cols = tableRows.maxOf { it.size }.coerceIn(1, MAX_TABLE_COLS)
                blocks.add(
                    StructuredDocBlock.Table(
                        rows = tableRows.map { r -> List(cols) { c -> r.getOrElse(c) { "" } } },
                        hasHeaderRow = tableRows.size > 1
                    )
                )
                tableRows.clear()
            }
        }

        fun flushParagraph() {
            flushRun()
            flushTableIfAny()
            val merged = mergeAdjacentRuns(pRuns)
            pRuns.clear()
            val plain = merged.joinToString("") { it.text }.trim()
            if (plain.isNotEmpty() && blocks.size < MAX_BLOCKS_PER_SECTION) {
                blocks.add(StructuredDocBlock.Paragraph(runs = merged))
            }
        }

        var i = 0
        val len = raw.length
        while (i < len && blocks.size < MAX_BLOCKS_PER_SECTION) {
            when (val c = raw[i]) {
                '{' -> {
                    flushRun()
                    stateStack.addLast(state.copy())
                    depth++
                    if (skipDepth < 0 && i + 2 < len && raw[i + 1] == '\\') {
                        var j = i + 2
                        if (j < len && raw[j] == '*') {
                            skipDepth = depth
                        } else {
                            val kwStart = j
                            while (j < len && raw[j].isLetter()) j++
                            if (raw.substring(kwStart, j).lowercase(Locale.ROOT) in ignoredGroups) {
                                skipDepth = depth
                            }
                        }
                    }
                    i++
                }
                '}' -> {
                    flushRun()
                    if (depth == skipDepth) skipDepth = -1
                    depth = (depth - 1).coerceAtLeast(0)
                    state = stateStack.removeLastOrNull() ?: RtfState()
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= len) break
                    val next = raw[i]
                    if (next == '\\' || next == '{' || next == '}') {
                        if (skipDepth < 0) runBuf.append(next)
                        i++
                    } else if (next == '\'') {
                        if (i + 2 < len) {
                            val b = raw.substring(i + 1, i + 3).toIntOrNull(16)
                            if (b != null && skipDepth < 0) runBuf.append(b.toChar())
                            i += 3
                        } else i++
                    } else if (next == '~') {
                        if (skipDepth < 0) runBuf.append(' ')
                        i++
                    } else if (next == '\n' || next == '\r') {
                        if (skipDepth < 0) flushParagraph()
                        i++
                    } else if (next.isLetter()) {
                        val start = i
                        while (i < len && raw[i].isLetter()) i++
                        val word = raw.substring(start, i)
                        var sign = 1
                        if (i < len && raw[i] == '-') { sign = -1; i++ }
                        val numStart = i
                        while (i < len && raw[i].isDigit()) i++
                        val numStr = raw.substring(numStart, i)
                        if (i < len && raw[i] == ' ') i++
                        if (skipDepth < 0) {
                            when (word) {
                                "b" -> { flushRun(); state.bold = numStr != "0" }
                                "i" -> { flushRun(); state.italic = numStr != "0" }
                                "ul" -> { flushRun(); state.underline = numStr != "0" }
                                "ulnone", "plain" -> {
                                    flushRun()
                                    if (word == "plain") state = RtfState() else state.underline = false
                                }
                                "par", "sect", "page" -> flushParagraph()
                                "line" -> runBuf.append('\n')
                                "tab" -> runBuf.append("    ")
                                "cell" -> {
                                    flushRun()
                                    val cellTxt = pRuns.joinToString("") { it.text }.trim()
                                    pRuns.clear()
                                    if (currentCells.size < MAX_TABLE_COLS) currentCells.add(cellTxt)
                                }
                                "row" -> {
                                    flushRun()
                                    if (pRuns.isNotEmpty()) {
                                        currentCells.add(pRuns.joinToString("") { it.text }.trim())
                                        pRuns.clear()
                                    }
                                    if (currentCells.any { it.isNotBlank() } && tableRows.size < MAX_TABLE_ROWS) {
                                        tableRows.add(currentCells.toList())
                                    }
                                    currentCells = ArrayList()
                                }
                                "u" -> {
                                    val code = numStr.toIntOrNull()?.times(sign)
                                    if (code != null) {
                                        val ch = if (code < 0) code + 65536 else code
                                        runBuf.append(ch.toChar())
                                        if (i < len && raw[i] == '?') i++
                                    }
                                }
                            }
                        }
                    } else i++
                }
                '\r', '\n' -> i++
                else -> {
                    if (skipDepth < 0) runBuf.append(c)
                    i++
                }
            }
        }
        flushParagraph()
        return StructuredDocument(
            formatLabel = "RTF",
            sections = listOf(StructuredDocSection("Documento", blocks))
        )
    }

    private fun localTag(localName: String?, qName: String?): String {
        val raw = if (!localName.isNullOrBlank()) localName else qName.orEmpty()
        return raw.substringAfter(':').lowercase(Locale.ROOT)
    }

    private fun attrVal(attrs: Attributes, targetLocalName: String): String? {
        for (i in 0 until attrs.length) {
            val ln = attrs.getLocalName(i).ifBlank { attrs.getQName(i).substringAfter(':') }
            if (ln.equals(targetLocalName, ignoreCase = true)) return attrs.getValue(i)
        }
        return null
    }

    private fun parseExcelColumnIndex(cellRef: String): Int {
        if (cellRef.isEmpty()) return -1
        var col = 0
        var letters = 0
        for (c in cellRef) {
            if (c in 'A'..'Z') {
                col = col * 26 + (c - 'A' + 1)
                letters++
            } else if (c in 'a'..'z') {
                col = col * 26 + (c - 'a' + 1)
                letters++
            } else break
        }
        return if (letters > 0) col - 1 else -1
    }

    private fun mergeAdjacentRuns(runs: List<StyledTextRun>): List<StyledTextRun> {
        if (runs.size <= 1) return runs
        val out = ArrayList<StyledTextRun>(runs.size)
        for (r in runs) {
            if (r.text.isEmpty()) continue
            val prev = out.lastOrNull()
            if (prev != null &&
                prev.bold == r.bold &&
                prev.italic == r.italic &&
                prev.underline == r.underline &&
                prev.strikethrough == r.strikethrough &&
                prev.monospace == r.monospace &&
                prev.linkUrl == r.linkUrl
            ) {
                out[out.lastIndex] = prev.copy(text = prev.text + r.text)
            } else {
                out.add(r)
            }
        }
        return out
    }

    private fun compareNaturalStrings(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var ea = ia
                while (ea < a.length && a[ea].isDigit()) ea++
                var eb = ib
                while (eb < b.length && b[eb].isDigit()) eb++
                val na = a.substring(ia, ea).toLongOrNull() ?: 0L
                val nb = b.substring(ib, eb).toLongOrNull() ?: 0L
                if (na != nb) return na.compareTo(nb)
                ia = ea
                ib = eb
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                ia++
                ib++
            }
        }
        return a.length.compareTo(b.length)
    }
}
