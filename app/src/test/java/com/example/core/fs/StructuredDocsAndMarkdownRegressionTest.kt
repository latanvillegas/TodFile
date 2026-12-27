package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StructuredDocsAndMarkdownRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun markdownTokenizer_ignoresProseKeywordsAndApostrophes_highlightsFrontmatterAndHeadings() {
        val sample = """
            ---
            name: android-resource-discovery
            version: "9.0.0"
            ---
            # Android Resource Discovery

            Locate CORE in this installed package. Read CORE's policies/multi-skill-contract.md.
            1. Identify the real task for Android creation; continue implementation if needed.
            See [Guide](references/guide.md) and `inline_code()`.
        """.trimIndent()

        val tokens = TextCodecHelper.tokenize(sample, SyntaxLanguage.MARKDOWN)
        val highlightedWords = tokens.map { sample.substring(it.start, it.end) }

        // Prose C/Python words must NOT be tokenized as keywords
        assertFalse(highlightedWords.contains("in"))
        assertFalse(highlightedWords.contains("this"))
        assertFalse(highlightedWords.contains("package"))
        assertFalse(highlightedWords.contains("for"))
        assertFalse(highlightedWords.contains("continue"))
        assertFalse(highlightedWords.contains("if"))

        // English possessive apostrophe must NOT swallow the rest of the line as a string token
        assertFalse(tokens.any {
            it.kind == SyntaxTokenKind.STRING && sample.substring(it.start, it.end).startsWith("'s policies")
        })

        // Headings, inline code, and links ARE highlighted cleanly
        assertTrue(highlightedWords.any { it == "# Android Resource Discovery" })
        assertTrue(highlightedWords.any { it == "`inline_code()`" })
        assertTrue(highlightedWords.any { it == "[Guide]" })
    }

    @Test
    fun markdownAstParser_extractsFrontmatterTablesListsAndCodeBlocks() {
        val md = """
            ---
            name: sample-skill
            description: Structured reader test
            ---
            # Main Title

            Paragraph with **bold** and `mono`.

            | Col A | Col B |
            | --- | --- |
            | 10 | 20 |

            ```kotlin
            val x = 42
            ```
        """.trimIndent()

        val doc = MarkdownDocumentParser.parse(md)
        val blocks = doc.sections.single().blocks
        assertTrue(blocks.any { it is StructuredDocBlock.MetadataCard })
        assertTrue(blocks.any { it is StructuredDocBlock.Heading && it.level == 1 })
        val table = blocks.filterIsInstance<StructuredDocBlock.Table>().single()
        assertEquals(listOf("Col A", "Col B"), table.rows[0])
        assertEquals(listOf("10", "20"), table.rows[1])
        val code = blocks.filterIsInstance<StructuredDocBlock.CodeBlock>().single()
        assertEquals("kotlin", code.language)
        assertEquals("val x = 42", code.code)
    }

    @Test
    fun structuredDocxParser_preservesMultiColumnTableRowsAndHeadingRuns() {
        val docx = File(tempFolder.root, "schedule.docx")
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:b/><w:t>CARGA ACADÉMICA DEFINITIVA</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:trPr><w:tblHeader/></w:trPr>
                    <w:tc><w:p><w:r><w:t>Curso</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Nombre Curso</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Créditos</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>101</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>REDACCIÓN</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>3,00</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        ZipOutputStream(FileOutputStream(docx)).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(documentXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val parsed = StructuredOfficeParser.parseFile(docx).getOrThrow()
        val blocks = parsed.sections.single().blocks
        assertEquals(2, blocks.size)
        val heading = blocks[0] as StructuredDocBlock.Heading
        assertEquals("CARGA ACADÉMICA DEFINITIVA", heading.runs.joinToString("") { it.text })
        val table = blocks[1] as StructuredDocBlock.Table
        assertTrue(table.hasHeaderRow)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("Curso", "Nombre Curso", "Créditos"), table.rows[0])
        assertEquals(listOf("101", "REDACCIÓN", "3,00"), table.rows[1])
    }

    @Test
    fun structuredXlsxParser_resolvesSharedStringsAndSparseColumnCoordinates() {
        val xlsx = File(tempFolder.root, "metrics.xlsx")
        val sharedStrings = """
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>Métrica</t></si>
              <si><t>Estado</t></si>
              <si><t>Aprobado</t></si>
            </sst>
        """.trimIndent()
        val workbook = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets><sheet name="Resumen" sheetId="1" r:id="rId1"/></sheets>
            </workbook>
        """.trimIndent()
        val sheet1 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="C1" t="s"><v>1</v></c>
                </row>
                <row r="2">
                  <c r="A2"><v>99</v></c>
                  <c r="C2" t="s"><v>2</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        ZipOutputStream(FileOutputStream(xlsx)).use { zos ->
            fun putXml(name: String, body: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(body.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            putXml("xl/sharedStrings.xml", sharedStrings)
            putXml("xl/workbook.xml", workbook)
            putXml("xl/worksheets/sheet1.xml", sheet1)
        }

        val parsed = StructuredOfficeParser.parseFile(xlsx).getOrThrow()
        assertEquals("Resumen", parsed.sections.single().title)
        val table = parsed.sections.single().blocks.single() as StructuredDocBlock.Table
        assertEquals(listOf("Métrica", "", "Estado"), table.rows[0])
        assertEquals(listOf("99", "", "Aprobado"), table.rows[1])
    }

    @Test
    fun statusBarModeAndMarkdownMimes_behaveDeterministically() {
        assertEquals("text/markdown", FileTypeClassifier.mimeTypeFor("README.md"))
        assertTrue(FileTypeClassifier.matchesMimeFilter("README.md", listOf("text/markdown")))
        assertTrue(FileTypeClassifier.matchesMimeFilter("README.md", listOf("text/plain")))
        assertTrue(FileTypeClassifier.matchesMimeFilter("firmware.bin", listOf("application/octet-stream")))

        assertFalse(StatusBarMode.SHOW_ALWAYS.shouldHideOn(AppScreen.PdfViewer("/a.pdf")))
        assertTrue(StatusBarMode.HIDE_IN_VIEWERS.shouldHideOn(AppScreen.PdfViewer("/a.pdf")))
        assertTrue(StatusBarMode.HIDE_IN_VIEWERS.shouldHideOn(AppScreen.OfficePreview("/b.docx")))
        assertTrue(StatusBarMode.HIDE_IN_VIEWERS.shouldHideOn(AppScreen.TextEditor("/c.md")))
        assertFalse(StatusBarMode.HIDE_IN_VIEWERS.shouldHideOn(AppScreen.Home))
        assertTrue(StatusBarMode.HIDE_ALWAYS.shouldHideOn(AppScreen.Home))
    }
}
