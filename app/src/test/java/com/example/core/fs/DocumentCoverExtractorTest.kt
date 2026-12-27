package com.example.core.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentCoverExtractorTest {

    @Test
    fun documentCoverExtractor_allFormatsAndSecurityRegressionsPass() {
        DocumentCoverExtractorRegression.runAll()
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("manual.pdf"))
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("contrato.docx"))
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("novela.epub"))
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("notas.md"))
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("resumen.txt"))
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("tabla.xlsx"))
        assertTrue(DocumentCoverExtractor.supportsDocumentCover("presentacion.pptx"))
        assertFalse(DocumentCoverExtractor.supportsDocumentCover("MainActivity.kt"))
        assertFalse(DocumentCoverExtractor.supportsDocumentCover("backup.zip"))
    }
}
