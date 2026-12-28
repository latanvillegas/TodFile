package com.example.core.fs;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pure Java regression suite for DocumentCoverExtractor (EPUB2/EPUB3 covers, OOXML/ODF thumbnails
 * and text/spreadsheet/slide extraction, RTF stripping, Markdown/CSV extraction, and path safety).
 */
public final class DocumentCoverExtractorRegression {

    private static final byte[] FAKE_PNG = new byte[]{
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 13, 'I', 'H', 'D', 'R',
            0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    };

    private DocumentCoverExtractorRegression() {}

    public static void runAll() throws Exception {
        File dir = Files.createTempDirectory("todfiles_doc_covers").toFile();
        try {
            testEpub2MetaCoverAndEpub3CoverImage(dir);
            testDocxTextAndEmbeddedThumbnail(dir);
            testXlsxAndCsvRows(dir);
            testRtfAndMarkdown(dir);
            testPathTraversalRejection();
            testAdditionalDocuments(dir);
        } finally {
            deleteRecursively(dir);
        }
    }

    private static void testAdditionalDocuments(File dir) throws Exception {
        for (String ext : new String[]{"docm","dotx","xltm","xlsm","ppsx","potm","ott","ots","otp","odg","pages","numbers"}) {
            File sample = new File(dir,"preview."+ext);
            String path = ext.startsWith("o") ? "Thumbnails/thumbnail.png" :
                    (ext.equals("pages") || ext.equals("numbers")) ? "preview-web.jpg" : "docProps/thumbnail.png";
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(sample))) {
                putBytes(zip,path,FAKE_PNG);
            }
            check(DocumentCoverExtractor.supportsDocumentCover(sample.getName()),ext+" route");
            DocumentCoverExtractor.ExtractedCoverData data = DocumentCoverExtractor.extractFromFile(sample,null);
            check(data.formatBadge.equalsIgnoreCase(ext),ext+" badge");
            check(Arrays.equals(FAKE_PNG,data.embeddedImageBytes),ext+" thumbnail");
        }
        File tsv = new File(dir,"table.TSV");
        Files.writeString(tsv.toPath(),"A,B\tC\n1\t2");
        check(DocumentCoverExtractor.extractFromFile(tsv,null).tableRows.get(0).size()==2,"TSV cells");
        File md = new File(dir,"manual.markdown");
        Files.writeString(md.toPath(),"# Portada\nTexto");
        check("Portada".equals(DocumentCoverExtractor.extractFromFile(md,null).title),"Markdown title");
    }

    private static void testEpub2MetaCoverAndEpub3CoverImage(File dir) throws Exception {
        File epub2 = new File(dir, "cien_anos.epub");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(epub2))) {
            putUtf8(zos, "META-INF/container.xml",
                    "<container><rootfiles><rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>");
            putUtf8(zos, "OEBPS/content.opf",
                    "<package><metadata><dc:title>El Arte del Código</dc:title><dc:creator>Andy Jozada</dc:creator>" +
                    "<meta name=\"cover\" content=\"img_cover\"/></metadata>" +
                    "<manifest><item id=\"img_cover\" href=\"images/portada.png\" media-type=\"image/png\"/>" +
                    "<item id=\"c1\" href=\"text/ch1.xhtml\" media-type=\"application/xhtml+xml\"/></manifest>" +
                    "<spine><itemref idref=\"c1\"/></spine></package>");
            putBytes(zos, "OEBPS/images/portada.png", FAKE_PNG);
            putUtf8(zos, "OEBPS/text/ch1.xhtml", "<html><body><p>Capítulo primero.</p></body></html>");
        }
        DocumentCoverExtractor.ExtractedCoverData d2 = DocumentCoverExtractor.extractFromFile(epub2, null);
        check(d2 != null, "EPUB2 result null");
        check("El Arte del Código".equals(d2.title), "Unexpected EPUB2 title: " + d2.title);
        check("Andy Jozada".equals(d2.subtitle), "Unexpected EPUB2 author: " + d2.subtitle);
        check(Arrays.equals(FAKE_PNG, d2.embeddedImageBytes), "EPUB2 cover bytes mismatch");

        File epubNoImg = new File(dir, "sin_imagen.epub");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(epubNoImg))) {
            putUtf8(zos, "META-INF/container.xml",
                    "<container><rootfiles><rootfile full-path=\"content.opf\"/></rootfiles></container>");
            putUtf8(zos, "content.opf",
                    "<package><metadata><dc:title>Manual Offline</dc:title><dc:creator>TodFiles</dc:creator></metadata>" +
                    "<manifest><item id=\"c1\" href=\"ch1.xhtml\" media-type=\"application/xhtml+xml\"/></manifest>" +
                    "<spine><itemref idref=\"c1\"/></spine></package>");
            putUtf8(zos, "ch1.xhtml", "<html><body><h1>Introducción</h1><p>Lectura local rápida.</p></body></html>");
        }
        DocumentCoverExtractor.ExtractedCoverData dNoImg = DocumentCoverExtractor.extractFromFile(epubNoImg, null);
        check(dNoImg != null && dNoImg.embeddedImageBytes == null, "Expected synthesized EPUB fallback");
        check("Manual Offline".equals(dNoImg.title), "Expected OPF title");
        check(!dNoImg.previewLines.isEmpty(), "Expected opening chapter lines");
    }

    private static void testDocxTextAndEmbeddedThumbnail(File dir) throws Exception {
        File docx = new File(dir, "informe_anual.docx");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(docx))) {
            putUtf8(zos, "docProps/core.xml",
                    "<cp:coreProperties><dc:title>Informe Técnico 2026</dc:title><dc:creator>Equipo Android</dc:creator></cp:coreProperties>");
            putUtf8(zos, "word/document.xml",
                    "<w:document><w:body><w:p><w:r><w:t>Resumen ejecutivo de arquitectura.</w:t></w:r></w:p>" +
                    "<w:p><w:r><w:t>Todo funciona 100% sin red.</w:t></w:r></w:p></w:body></w:document>");
        }
        DocumentCoverExtractor.ExtractedCoverData d = DocumentCoverExtractor.extractFromFile(docx, null);
        check(d != null, "DOCX null");
        check("Informe Técnico 2026".equals(d.title), "DOCX title mismatch: " + d.title);
        check(d.previewLines.size() >= 2 && d.previewLines.get(0).contains("Resumen ejecutivo"), "DOCX lines mismatch");

        File odt = new File(dir, "con_miniatura.odt");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(odt))) {
            putBytes(zos, "Thumbnails/thumbnail.png", FAKE_PNG);
            putUtf8(zos, "content.xml", "<office:document-content><text:p>Texto</text:p></office:document-content>");
        }
        DocumentCoverExtractor.ExtractedCoverData odtData = DocumentCoverExtractor.extractFromFile(odt, null);
        check(odtData != null && Arrays.equals(FAKE_PNG, odtData.embeddedImageBytes), "ODT thumbnail not extracted");
    }

    private static void testXlsxAndCsvRows(File dir) throws Exception {
        File xlsx = new File(dir, "presupuesto.xlsx");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(xlsx))) {
            putUtf8(zos, "xl/sharedStrings.xml",
                    "<sst><si><t>Mes</t></si><si><t>Ingresos</t></si><si><t>Enero</t></si></sst>");
            putUtf8(zos, "xl/worksheets/sheet1.xml",
                    "<worksheet><sheetData>" +
                    "<row r=\"1\"><c t=\"s\"><v>0</v></c><c t=\"s\"><v>1</v></c></row>" +
                    "<row r=\"2\"><c t=\"s\"><v>2</v></c><c><v>4500</v></c></row>" +
                    "</sheetData></worksheet>");
        }
        DocumentCoverExtractor.ExtractedCoverData x = DocumentCoverExtractor.extractFromFile(xlsx, null);
        check(x != null && x.style == DocumentCoverExtractor.CoverStyle.SPREADSHEET, "XLSX style mismatch");
        check(x.tableRows.size() == 2 && "Mes".equals(x.tableRows.get(0).get(0)), "XLSX table rows mismatch");

        File csv = new File(dir, "datos.csv");
        Files.writeString(csv.toPath(), "Producto,Cantidad,Total\nTablet,2,980\n", StandardCharsets.UTF_8);
        DocumentCoverExtractor.ExtractedCoverData c = DocumentCoverExtractor.extractFromFile(csv, null);
        check(c != null && c.tableRows.size() == 2 && "Tablet".equals(c.tableRows.get(1).get(0)), "CSV rows mismatch");
    }

    private static void testRtfAndMarkdown(File dir) throws Exception {
        File rtf = new File(dir, "carta.rtf");
        Files.writeString(rtf.toPath(),
                "{\\rtf1\\ansi{\\fonttbl{\\f0 Arial;}}\\f0\\pard Estimado lector:\\par Bienvenido a TodFiles.\\par}",
                StandardCharsets.ISO_8859_1);
        DocumentCoverExtractor.ExtractedCoverData r = DocumentCoverExtractor.extractFromFile(rtf, null);
        check(r != null && !r.previewLines.isEmpty() && r.previewLines.get(0).contains("Estimado lector"),
                "RTF strip failed: " + (r != null ? r.previewLines : "null"));

        File md = new File(dir, "guia.md");
        Files.writeString(md.toPath(), "# Guía Rápida\n\nPrimer párrafo con **negrita** limpia.\n", StandardCharsets.UTF_8);
        DocumentCoverExtractor.ExtractedCoverData m = DocumentCoverExtractor.extractFromFile(md, null);
        check(m != null && "Guía Rápida".equals(m.title), "MD heading title mismatch: " + (m != null ? m.title : "null"));
    }

    private static void testPathTraversalRejection() {
        check("".equals(DocumentCoverExtractor.normalizeZipPath("../../etc/passwd")), "Must reject root escape");
        check("OEBPS/img/cover.jpg".equals(DocumentCoverExtractor.normalizeZipPath("OEBPS/text/../img/cover.jpg")),
                "Must normalize safe internal relative path");
    }

    private static void putUtf8(ZipOutputStream zos, String name, String text) throws Exception {
        putBytes(zos, name, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void putBytes(ZipOutputStream zos, String name, byte[] bytes) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(bytes);
        zos.closeEntry();
    }

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    public static void main(String[] args) throws Exception {
        runAll();
        System.out.println("DocumentCoverExtractorRegression PASS");
    }
}
