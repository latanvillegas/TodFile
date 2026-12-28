package com.example.core.fs;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure JVM offline cover & opening-page content extractor for Moon+ Reader Pro style
 * document thumbnails (EPUB, CBZ, DOCX, PPTX, XLSX, ODT, ODS, ODP, DOC, RTF, TXT, MD, CSV, HTML).
 *
 * Strictly bounded reads, zero network access, path-traversal safe, and zero Android framework deps.
 */
public final class DocumentCoverExtractor {

    public enum CoverStyle {
        BOOK,
        DOCUMENT,
        SPREADSHEET,
        PRESENTATION
    }

    public static final class ExtractedCoverData {
        public final String formatBadge;
        public final CoverStyle style;
        public final String title;
        public final String subtitle;
        public final byte[] embeddedImageBytes;
        public final List<String> previewLines;
        public final List<List<String>> tableRows;

        public ExtractedCoverData(
                String formatBadge,
                CoverStyle style,
                String title,
                String subtitle,
                byte[] embeddedImageBytes,
                List<String> previewLines,
                List<List<String>> tableRows
        ) {
            this.formatBadge = formatBadge != null ? formatBadge : "DOC";
            this.style = style != null ? style : CoverStyle.DOCUMENT;
            this.title = title != null ? title : "";
            this.subtitle = subtitle != null ? subtitle : "";
            this.embeddedImageBytes = embeddedImageBytes;
            this.previewLines = previewLines != null ? previewLines : Collections.emptyList();
            this.tableRows = tableRows != null ? tableRows : Collections.emptyList();
        }
    }

    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final int MAX_XML_BYTES = 512 * 1024;
    private static final int MAX_TEXT_SNIPPET_BYTES = 48 * 1024;
    private static final int MAX_ZIP_SCAN = 4096;

    private static final Set<String> SUPPORTED_DOC_EXTS = Set.of(
            "pdf", "epub", "cbz",
            "doc", "docx", "odt", "rtf",
            "xls", "xlsx", "ods", "csv",
            "ppt", "pptx", "odp",
            "txt", "md", "html", "htm", "markdown",
            "dot", "dotx", "dotm", "docm", "xlt", "xltx", "xltm", "xlsm",
            "pps", "pot", "pptm", "ppsm", "ppsx", "potx", "potm",
            "ott", "ots", "otp", "odg", "otg", "odm", "odf",
            "pages", "numbers", "keynote", "tsv", "xhtml", "rst", "adoc", "tex", "srt", "vtt"
    );

    private DocumentCoverExtractor() {}

    public static Set<String> supportedExtensions() { return SUPPORTED_DOC_EXTS; }

    public static String extensionOf(String name) {
        if (name == null) return "";
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int idx = base.lastIndexOf('.');
        return (idx > 0 && idx < base.length() - 1) ? base.substring(idx + 1).toLowerCase(Locale.ROOT) : "";
    }

    public static boolean supportsDocumentCover(String fileName) {
        String ext = extensionOf(fileName);
        return SUPPORTED_DOC_EXTS.contains(ext);
    }

    public static String cleanDisplayTitle(String fileName) {
        if (fileName == null || fileName.isBlank()) return "Documento";
        int slash = Math.max(fileName.lastIndexOf('/'), nameSafe(fileName).lastIndexOf('\\'));
        String base = slash >= 0 ? fileName.substring(slash + 1) : fileName;
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        String cleaned = stem.replace('_', ' ').replaceAll("\\s+", " ").trim();
        return cleaned.isEmpty() ? base : cleaned;
    }

    private static String nameSafe(String s) {
        return s != null ? s : "";
    }

    public static ExtractedCoverData extractFromFile(File file, Runnable checkActive) {
        if (file == null || !file.isFile() || file.length() <= 0L) return null;
        if (checkActive != null) checkActive.run();
        String name = file.getName();
        String ext = extensionOf(name);
        String fallbackTitle = cleanDisplayTitle(name);
        String badge = ext.isEmpty() ? "DOC" : ext.toUpperCase(Locale.ROOT);

        try {
            switch (ext) {
                case "pages":
                case "numbers":
                case "keynote":
                    try (ZipFile zip = new ZipFile(file)) {
                        for (String path : new String[]{"preview.jpg", "preview-web.jpg", "preview-micro.jpg", "QuickLook/Thumbnail.jpg"}) {
                            if (checkActive != null) checkActive.run();
                            byte[] image = readEntryBytes(zip, path, MAX_IMAGE_BYTES);
                            if (looksLikeRasterImage(image)) return new ExtractedCoverData(
                                    badge, styleForExt(ext), fallbackTitle, "", image, null, null);
                        }
                        return new ExtractedCoverData(badge, styleForExt(ext), fallbackTitle, "", null, null, null);
                    }
                case "epub":
                    return extractEpub(file, fallbackTitle, checkActive);
                case "cbz":
                    return extractCbz(file, fallbackTitle, checkActive);
                case "docx":
                case "docm":
                case "dotx":
                case "dotm":
                    return extractOoxmlWord(file, fallbackTitle, checkActive);
                case "pptx":
                case "pptm":
                case "potx":
                case "potm":
                case "ppsm":
                case "ppsx":
                    return extractOoxmlSlides(file, fallbackTitle, checkActive);
                case "xlsx":
                case "xlsm":
                case "xltx":
                case "xltm":
                    return extractOoxmlSheet(file, fallbackTitle, checkActive);
                case "odt":
                case "ott":
                case "odm":
                case "odg":
                case "otg":
                case "odf":
                case "ods":
                case "ots":
                case "odp":
                case "otp":
                    return extractOpenDocument(file, ext, badge, fallbackTitle, checkActive);
                case "rtf":
                    return extractRtf(file, fallbackTitle, checkActive);
                case "csv":
                case "tsv":
                    return extractCsv(file, fallbackTitle, checkActive);
                case "txt":
                case "rst":
                case "adoc":
                case "tex":
                case "srt":
                case "vtt":
                case "markdown":
                case "xhtml":
                case "md":
                case "html":
                case "htm":
                    return extractPlainOrMarkup(file, ext, badge, fallbackTitle, checkActive);
                case "doc":
                case "dot":
                case "ppt":
                case "pps":
                case "pot":
                case "xls":
                case "xlt":
                    return extractLegacyBinaryOffice(file, ext, badge, fallbackTitle, checkActive);
                default:
                    return new ExtractedCoverData(
                            badge, CoverStyle.DOCUMENT, fallbackTitle, "", null, Collections.emptyList(), Collections.emptyList()
                    );
            }
        } catch (RuntimeException ex) {
            if ("CancellationException".equals(ex.getClass().getSimpleName())) throw ex;
            return new ExtractedCoverData(
                    badge, styleForExt(ext), fallbackTitle, "", null, Collections.emptyList(), Collections.emptyList()
            );
        } catch (Throwable ignored) {
            return new ExtractedCoverData(
                    badge, styleForExt(ext), fallbackTitle, "", null, Collections.emptyList(), Collections.emptyList()
            );
        }
    }

    private static CoverStyle styleForExt(String ext) {
        switch (ext) {
            case "epub":
            case "cbz":
                return CoverStyle.BOOK;
            case "numbers":
            case "xls":
            case "xlt":
            case "xlsx":
            case "xlsm":
            case "xltx":
            case "xltm":
            case "ods":
            case "ots":
            case "csv":
            case "tsv":
                return CoverStyle.SPREADSHEET;
            case "keynote":
            case "ppt":
            case "pps":
            case "pot":
            case "pptx":
            case "pptm":
            case "potx":
            case "potm":
            case "ppsm":
            case "ppsx":
            case "odp":
            case "otp":
                return CoverStyle.PRESENTATION;
            default:
                return CoverStyle.DOCUMENT;
        }
    }

    // =========================================================================
    // EPUB & CBZ
    // =========================================================================

    private static ExtractedCoverData extractEpub(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (checkActive != null) checkActive.run();
            String containerXml = readEntryUtf8(zip, "META-INF/container.xml", 128 * 1024);
            String opfPath = containerXml != null ? matchAttr(containerXml, "rootfile", "full-path") : null;
            if (opfPath == null || opfPath.isBlank()) {
                opfPath = findFirstEntryEndingWith(zip, ".opf");
            }
            String title = "";
            String author = "";
            byte[] coverBytes = null;
            List<String> openingLines = new ArrayList<>();

            if (opfPath != null && !opfPath.isBlank()) {
                String normOpf = normalizeZipPath(opfPath);
                String opfDir = parentDirPrefix(normOpf);
                String opfXml = readEntryUtf8(zip, normOpf, MAX_XML_BYTES);
                if (opfXml != null) {
                    title = decodeEntities(firstTagText(opfXml, "title")).trim();
                    author = decodeEntities(firstTagText(opfXml, "creator")).trim();

                    Map<String, String> idToHref = new LinkedHashMap<>();
                    Map<String, String> idToMime = new LinkedHashMap<>();
                    String epub3CoverHref = null;
                    String heuristicCoverHref = null;

                    Matcher itemMatcher = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?item\\b([^>]*)/?>", Pattern.CASE_INSENSITIVE).matcher(opfXml);
                    while (itemMatcher.find()) {
                        String attrs = itemMatcher.group(1);
                        String id = attrValue(attrs, "id");
                        String href = attrValue(attrs, "href");
                        String mediaType = attrValue(attrs, "media-type");
                        String props = attrValue(attrs, "properties");
                        if (href == null || href.isBlank()) continue;
                        String resolved = resolveRelative(opfDir, decodeEntities(href));
                        if (resolved.isEmpty()) continue;
                        if (id != null && !id.isBlank()) {
                            idToHref.put(id, resolved);
                            idToMime.put(id, mediaType != null ? mediaType.toLowerCase(Locale.ROOT) : "");
                        }
                        boolean isImg = isImageMimeOrExt(mediaType, resolved);
                        if (isImg && props != null && props.toLowerCase(Locale.ROOT).contains("cover-image")) {
                            epub3CoverHref = resolved;
                        } else if (isImg && heuristicCoverHref == null) {
                            String idLow = id != null ? id.toLowerCase(Locale.ROOT) : "";
                            String hrefLow = resolved.toLowerCase(Locale.ROOT);
                            if (idLow.contains("cover") || hrefLow.contains("cover") || hrefLow.contains("portada")) {
                                heuristicCoverHref = resolved;
                            }
                        }
                    }

                    // EPUB 2 <meta name="cover" content="cover-id"/>
                    String metaCoverHref = null;
                    Matcher metaMatcher = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?meta\\b([^>]*)/?>", Pattern.CASE_INSENSITIVE).matcher(opfXml);
                    while (metaMatcher.find()) {
                        String attrs = metaMatcher.group(1);
                        String mName = attrValue(attrs, "name");
                        String mContent = attrValue(attrs, "content");
                        if ("cover".equalsIgnoreCase(mName) && mContent != null && !mContent.isBlank()) {
                            String candidate = idToHref.get(mContent);
                            if (candidate != null && isImageMimeOrExt(idToMime.get(mContent), candidate)) {
                                metaCoverHref = candidate;
                                break;
                            } else if (isImageMimeOrExt(null, mContent)) {
                                metaCoverHref = resolveRelative(opfDir, mContent);
                                break;
                            }
                        }
                    }

                    String chosenHref = epub3CoverHref != null ? epub3CoverHref
                            : (metaCoverHref != null ? metaCoverHref : heuristicCoverHref);

                    // Check first spine XHTML for <img> or SVG <image> cover wrapper, and opening text
                    String firstSpineHref = null;
                    Matcher spineMatcher = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?itemref\\b([^>]*)/?>", Pattern.CASE_INSENSITIVE).matcher(opfXml);
                    if (spineMatcher.find()) {
                        String idref = attrValue(spineMatcher.group(1), "idref");
                        if (idref != null) firstSpineHref = idToHref.get(idref);
                    }

                    if (chosenHref == null && firstSpineHref != null) {
                        String xhtml = readEntryUtf8(zip, firstSpineHref, 96 * 1024);
                        if (xhtml != null) {
                            String spineDir = parentDirPrefix(firstSpineHref);
                            String imgSrc = firstImageHrefInHtml(xhtml);
                            if (imgSrc != null) {
                                chosenHref = resolveRelative(spineDir, decodeEntities(imgSrc));
                            }
                            openingLines = extractCleanLinesFromHtml(xhtml, 12);
                        }
                    }

                    if (chosenHref != null) {
                        if (checkActive != null) checkActive.run();
                        coverBytes = readEntryBytes(zip, chosenHref, MAX_IMAGE_BYTES);
                    }

                    if (coverBytes == null && openingLines.isEmpty() && firstSpineHref != null) {
                        String xhtml = readEntryUtf8(zip, firstSpineHref, 96 * 1024);
                        if (xhtml != null) {
                            openingLines = extractCleanLinesFromHtml(xhtml, 12);
                        }
                    }
                }
            }

            if (coverBytes == null) {
                // Last-resort zip scan for cover.jpg / cover.png / cover.webp
                String fallbackImg = findCoverImageInZip(zip);
                if (fallbackImg != null) {
                    coverBytes = readEntryBytes(zip, fallbackImg, MAX_IMAGE_BYTES);
                }
            }

            String finalTitle = !title.isBlank() ? title : fallbackTitle;
            return new ExtractedCoverData("EPUB", CoverStyle.BOOK, finalTitle, author, coverBytes, openingLines, Collections.emptyList());
        }
    }

    private static ExtractedCoverData extractCbz(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (checkActive != null) checkActive.run();
            List<String> images = new ArrayList<>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            int seen = 0;
            while (en.hasMoreElements() && seen++ < MAX_ZIP_SCAN) {
                ZipEntry e = en.nextElement();
                if (!e.isDirectory() && isImageMimeOrExt(null, e.getName())) {
                    images.add(e.getName());
                }
            }
            Collections.sort(images, String.CASE_INSENSITIVE_ORDER);
            byte[] bytes = images.isEmpty() ? null : readEntryBytes(zip, images.get(0), MAX_IMAGE_BYTES);
            return new ExtractedCoverData("CBZ", CoverStyle.BOOK, fallbackTitle, "", bytes, Collections.emptyList(), Collections.emptyList());
        }
    }

    // =========================================================================
    // OOXML (DOCX, PPTX, XLSX) & OpenDocument (ODT, ODS, ODP)
    // =========================================================================

    private static byte[] extractPackageEmbeddedThumbnail(ZipFile zip) throws IOException {
        String[] candidates = {
                "docProps/thumbnail.jpeg",
                "docProps/thumbnail.jpg",
                "docProps/thumbnail.png",
                "docProps/thumbnail.webp",
                "Thumbnails/thumbnail.png",
                "Thumbnails/thumbnail.jpg"
        };
        for (String c : candidates) {
            byte[] b = readEntryBytes(zip, c, MAX_IMAGE_BYTES);
            if (b != null && looksLikeRasterImage(b)) {
                return b;
            }
        }
        return null;
    }

    private static boolean looksLikeRasterImage(byte[] b) {
        if (b == null || b.length < 16) return false;
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return true;
        // PNG: 89 50 4E 47
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return true;
        // GIF: GIF8
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return true;
        // WebP: RIFF....WEBP
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' &&
                b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return true;
        // BMP: BM
        return b[0] == 'B' && b[1] == 'M';
    }

    private static String[] extractCoreTitleAndAuthor(ZipFile zip, String entryName) throws IOException {
        String xml = readEntryUtf8(zip, entryName, 64 * 1024);
        if (xml == null) return new String[]{"", ""};
        String t = decodeEntities(firstTagText(xml, "title")).trim();
        String a = decodeEntities(firstTagText(xml, "creator")).trim();
        return new String[]{t, a};
    }

    private static ExtractedCoverData extractOoxmlWord(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (checkActive != null) checkActive.run();
            byte[] thumb = extractPackageEmbeddedThumbnail(zip);
            String[] meta = extractCoreTitleAndAuthor(zip, "docProps/core.xml");
            List<String> lines = Collections.emptyList();
            if (thumb == null) {
                String docXml = readEntryUtf8Prefix(zip, "word/document.xml", MAX_TEXT_SNIPPET_BYTES);
                if (docXml != null) {
                    lines = extractXmlParagraphs(docXml, Set.of("p", "br", "tr"), 14);
                }
            }
            String title = !meta[0].isBlank() ? meta[0] : pickHeadingOrFallback(lines, fallbackTitle);
            return new ExtractedCoverData(extensionOf(file.getName()).toUpperCase(Locale.ROOT), CoverStyle.DOCUMENT, title, meta[1], thumb, lines, Collections.emptyList());
        }
    }

    private static ExtractedCoverData extractOoxmlSlides(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (checkActive != null) checkActive.run();
            byte[] thumb = extractPackageEmbeddedThumbnail(zip);
            String[] meta = extractCoreTitleAndAuthor(zip, "docProps/core.xml");
            List<String> lines = new ArrayList<>();
            if (thumb == null) {
                for (int i = 1; i <= 3 && lines.size() < 10; i++) {
                    String slideXml = readEntryUtf8Prefix(zip, "ppt/slides/slide" + i + ".xml", MAX_TEXT_SNIPPET_BYTES);
                    if (slideXml != null) {
                        lines.addAll(extractXmlParagraphs(slideXml, Set.of("p", "br"), 8));
                    }
                }
            }
            String title = !meta[0].isBlank() ? meta[0] : pickHeadingOrFallback(lines, fallbackTitle);
            return new ExtractedCoverData(extensionOf(file.getName()).toUpperCase(Locale.ROOT), CoverStyle.PRESENTATION, title, meta[1], thumb, lines, Collections.emptyList());
        }
    }

    private static ExtractedCoverData extractOoxmlSheet(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (checkActive != null) checkActive.run();
            byte[] thumb = extractPackageEmbeddedThumbnail(zip);
            String[] meta = extractCoreTitleAndAuthor(zip, "docProps/core.xml");
            List<List<String>> rows = new ArrayList<>();
            if (thumb == null) {
                List<String> shared = new ArrayList<>();
                String sharedXml = readEntryUtf8Prefix(zip, "xl/sharedStrings.xml", MAX_TEXT_SNIPPET_BYTES);
                if (sharedXml != null) {
                    shared = extractXmlParagraphs(sharedXml, Set.of("si"), 36);
                }
                String sheetXml = readEntryUtf8Prefix(zip, "xl/worksheets/sheet1.xml", MAX_TEXT_SNIPPET_BYTES);
                if (sheetXml != null) {
                    rows = extractXlsxPreviewRows(sheetXml, shared, 8, 4);
                }
                if (rows.isEmpty() && !shared.isEmpty()) {
                    for (int i = 0; i < shared.size() && rows.size() < 7; i += 3) {
                        List<String> r = new ArrayList<>(3);
                        for (int c = 0; c < 3 && (i + c) < shared.size(); c++) {
                            r.add(shared.get(i + c));
                        }
                        rows.add(r);
                    }
                }
            }
            String title = !meta[0].isBlank() ? meta[0] : fallbackTitle;
            return new ExtractedCoverData(extensionOf(file.getName()).toUpperCase(Locale.ROOT), CoverStyle.SPREADSHEET, title, meta[1], thumb, Collections.emptyList(), rows);
        }
    }

    private static ExtractedCoverData extractOpenDocument(
            File file, String ext, String badge, String fallbackTitle, Runnable checkActive
    ) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (checkActive != null) checkActive.run();
            byte[] thumb = extractPackageEmbeddedThumbnail(zip);
            String[] meta = extractCoreTitleAndAuthor(zip, "meta.xml");
            CoverStyle style = styleForExt(ext);
            List<String> lines = Collections.emptyList();
            List<List<String>> rows = Collections.emptyList();
            if (thumb == null) {
                String contentXml = readEntryUtf8Prefix(zip, "content.xml", MAX_TEXT_SNIPPET_BYTES);
                if (contentXml != null) {
                    if (style == CoverStyle.SPREADSHEET) {
                        List<String> cells = extractXmlParagraphs(contentXml, Set.of("table-cell", "p"), 28);
                        rows = chunkIntoRows(cells, 3, 7);
                    } else {
                        lines = extractXmlParagraphs(contentXml, Set.of("h", "p", "line-break"), 14);
                    }
                }
            }
            String title = !meta[0].isBlank() ? meta[0] : pickHeadingOrFallback(lines, fallbackTitle);
            return new ExtractedCoverData(badge, style, title, meta[1], thumb, lines, rows);
        }
    }

    // =========================================================================
    // RTF, CSV, TXT, MD, HTML & Legacy Binary Office
    // =========================================================================

    private static ExtractedCoverData extractRtf(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        if (checkActive != null) checkActive.run();
        byte[] raw = readFilePrefix(file, MAX_TEXT_SNIPPET_BYTES);
        String stripped = stripRtfToPlainText(new String(raw, StandardCharsets.ISO_8859_1));
        List<String> lines = splitCleanLines(stripped, 14);
        String title = pickHeadingOrFallback(lines, fallbackTitle);
        return new ExtractedCoverData("RTF", CoverStyle.DOCUMENT, title, "", null, lines, Collections.emptyList());
    }

    private static ExtractedCoverData extractCsv(File file, String fallbackTitle, Runnable checkActive) throws IOException {
        if (checkActive != null) checkActive.run();
        String text = new String(readFilePrefix(file, 24 * 1024), StandardCharsets.UTF_8);
        List<List<String>> rows = new ArrayList<>();
        String[] rawLines = text.split("\\r?\\n");
        char sep = "tsv".equals(extensionOf(file.getName())) ? '\t' : text.indexOf(';') >= 0 && text.indexOf(',') < 0 ? ';' : (text.indexOf('\t') >= 0 && text.indexOf(',') < 0 ? '\t' : ',');
        for (String line : rawLines) {
            if (rows.size() >= 8) break;
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            List<String> cells = parseCsvLine(trimmed, sep, 4);
            if (!cells.isEmpty()) rows.add(cells);
        }
        return new ExtractedCoverData(extensionOf(file.getName()).toUpperCase(Locale.ROOT), CoverStyle.SPREADSHEET, fallbackTitle, "", null, Collections.emptyList(), rows);
    }

    private static ExtractedCoverData extractPlainOrMarkup(
            File file, String ext, String badge, String fallbackTitle, Runnable checkActive
    ) throws IOException {
        if (checkActive != null) checkActive.run();
        String raw = new String(readFilePrefix(file, 24 * 1024), StandardCharsets.UTF_8);
        List<String> lines;
        String detectedTitle = "";
        if ("html".equals(ext) || "htm".equals(ext) || "xhtml".equals(ext)) {
            detectedTitle = decodeEntities(firstTagText(raw, "title")).trim();
            lines = extractCleanLinesFromHtml(raw, 14);
        } else if ("md".equals(ext) || "markdown".equals(ext)) {
            List<String> mdLines = new ArrayList<>();
            for (String l : raw.split("\\r?\\n")) {
                String t = l.trim();
                if (t.isEmpty() || t.startsWith("```") || t.startsWith("---")) continue;
                if (t.startsWith("#")) {
                    String h = t.replaceFirst("^#+\\s*", "").trim();
                    if (detectedTitle.isEmpty() && !h.isEmpty()) detectedTitle = h;
                    if (!h.isEmpty()) mdLines.add(h);
                } else {
                    String clean = t.replaceAll("\\*\\*([^*]+)\\*\\*", "$1")
                            .replaceAll("`([^`]+)`", "$1")
                            .replaceAll("\\[([^\\]]+)]\\([^)]+\\)", "$1")
                            .trim();
                    if (!clean.isEmpty()) mdLines.add(clean);
                }
                if (mdLines.size() >= 14) break;
            }
            lines = mdLines;
        } else {
            lines = splitCleanLines(raw, 14);
        }
        String title = !detectedTitle.isBlank() ? detectedTitle : pickHeadingOrFallback(lines, fallbackTitle);
        return new ExtractedCoverData(badge, CoverStyle.DOCUMENT, title, "", null, lines, Collections.emptyList());
    }

    private static ExtractedCoverData extractLegacyBinaryOffice(
            File file, String ext, String badge, String fallbackTitle, Runnable checkActive
    ) throws IOException {
        if (checkActive != null) checkActive.run();
        byte[] prefix = readFilePrefix(file, 64 * 1024);
        List<String> runs = extractPrintableTextRuns(prefix, 12);
        CoverStyle style = styleForExt(ext);
        List<List<String>> rows = style == CoverStyle.SPREADSHEET ? chunkIntoRows(runs, 3, 7) : Collections.emptyList();
        return new ExtractedCoverData(badge, style, fallbackTitle, "", null, runs, rows);
    }

    // =========================================================================
    // Lightweight Safe Parsing Helpers (Zero XXE, Bounded Allocations)
    // =========================================================================

    public static String stripRtfToPlainText(String rtf) {
        if (rtf == null || rtf.isEmpty()) return "";
        StringBuilder out = new StringBuilder(Math.min(rtf.length(), 4096));
        int len = rtf.length();
        int depth = 0;
        int skipDepth = -1;
        int i = 0;
        while (i < len && out.length() < 4000) {
            char c = rtf.charAt(i);
            if (c == '{') {
                depth++;
                if (skipDepth < 0 && i + 2 < len && rtf.charAt(i + 1) == '\\') {
                    String rest = rtf.substring(i + 1, Math.min(len, i + 20)).toLowerCase(Locale.ROOT);
                    if (rest.startsWith("\\fonttbl") || rest.startsWith("\\colortbl") ||
                            rest.startsWith("\\stylesheet") || rest.startsWith("\\info") ||
                            rest.startsWith("\\*") || rest.startsWith("\\pict")) {
                        skipDepth = depth;
                    }
                }
                i++;
            } else if (c == '}') {
                if (depth == skipDepth) skipDepth = -1;
                depth = Math.max(0, depth - 1);
                i++;
            } else if (c == '\\') {
                i++;
                if (i >= len) break;
                char next = rtf.charAt(i);
                if (next == '\\' || next == '{' || next == '}') {
                    if (skipDepth < 0) out.append(next);
                    i++;
                } else if (next == '\'') {
                    if (i + 2 < len) {
                        String hex = rtf.substring(i + 1, i + 3);
                        try {
                            int code = Integer.parseInt(hex, 16);
                            if (skipDepth < 0 && code >= 32) out.append((char) code);
                        } catch (NumberFormatException ignored) {}
                        i += 3;
                    } else {
                        i++;
                    }
                } else if (Character.isLetter(next)) {
                    int start = i;
                    while (i < len && Character.isLetter(rtf.charAt(i))) i++;
                    String word = rtf.substring(start, i);
                    while (i < len && (rtf.charAt(i) == '-' || Character.isDigit(rtf.charAt(i)))) i++;
                    if (i < len && rtf.charAt(i) == ' ') i++;
                    if (skipDepth < 0) {
                        if ("par".equals(word) || "line".equals(word) || "row".equals(word)) {
                            out.append('\n');
                        } else if ("tab".equals(word) || "cell".equals(word)) {
                            out.append(' ');
                        }
                    }
                } else {
                    if (next == '~' && skipDepth < 0) out.append(' ');
                    i++;
                }
            } else if (c == '\r' || c == '\n') {
                i++;
            } else {
                if (skipDepth < 0) out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static List<String> extractXmlParagraphs(String xml, Set<String> breakTags, int maxLines) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int len = xml.length();
        int i = 0;
        while (i < len && lines.size() < maxLines) {
            int lt = xml.indexOf('<', i);
            if (lt < 0) {
                cur.append(decodeEntities(xml.substring(i)));
                break;
            }
            if (lt > i) {
                cur.append(decodeEntities(xml.substring(i, lt)));
            }
            int gt = xml.indexOf('>', lt + 1);
            if (gt < 0) break;
            String rawTag = xml.substring(lt + 1, gt).trim();
            boolean closing = rawTag.startsWith("/");
            String tagBody = closing ? rawTag.substring(1).trim() : rawTag;
            int spaceIdx = indexOfWhitespaceOrSlash(tagBody);
            String tagName = (spaceIdx >= 0 ? tagBody.substring(0, spaceIdx) : tagBody);
            int colon = tagName.indexOf(':');
            String local = (colon >= 0 ? tagName.substring(colon + 1) : tagName).toLowerCase(Locale.ROOT);
            if (breakTags.contains(local)) {
                String built = cur.toString().replaceAll("\\s+", " ").trim();
                if (!built.isEmpty()) {
                    lines.add(built);
                }
                cur.setLength(0);
            } else if ("tab".equals(local)) {
                cur.append("  ");
            }
            i = gt + 1;
        }
        if (lines.size() < maxLines) {
            String tail = cur.toString().replaceAll("\\s+", " ").trim();
            if (!tail.isEmpty()) lines.add(tail);
        }
        return lines;
    }

    private static List<List<String>> extractXlsxPreviewRows(
            String sheetXml, List<String> sharedStrings, int maxRows, int maxCols
    ) {
        List<List<String>> rows = new ArrayList<>();
        Matcher rowMatcher = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?row\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?row>", Pattern.DOTALL).matcher(sheetXml);
        Pattern cellPattern = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?c\\b([^>]*)>(.*?)</(?:[a-zA-Z0-9_]+:)?c>", Pattern.DOTALL);
        while (rowMatcher.find() && rows.size() < maxRows) {
            String rowBody = rowMatcher.group(1);
            Matcher cellMatcher = cellPattern.matcher(rowBody);
            List<String> cells = new ArrayList<>();
            while (cellMatcher.find() && cells.size() < maxCols) {
                String attrs = cellMatcher.group(1);
                String inner = cellMatcher.group(2);
                String type = attrValue(attrs, "t");
                String val = firstTagText(inner, "v").trim();
                String inline = firstTagText(inner, "t").trim();
                String resolved = "";
                if ("s".equals(type)) {
                    try {
                        int idx = Integer.parseInt(val);
                        if (idx >= 0 && idx < sharedStrings.size()) resolved = sharedStrings.get(idx);
                    } catch (NumberFormatException ignored) {}
                } else if (!inline.isEmpty()) {
                    resolved = decodeEntities(inline);
                } else if (!val.isEmpty()) {
                    resolved = decodeEntities(val);
                }
                if (!resolved.isBlank()) cells.add(resolved.trim());
            }
            if (!cells.isEmpty()) rows.add(cells);
        }
        return rows;
    }

    private static List<String> extractCleanLinesFromHtml(String html, int maxLines) {
        String cleaned = html
                .replaceAll("(?is)<(script|style|head)\\b[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<(br|p|div|h[1-6]|li|tr)\\b[^>]*>", "\n")
                .replaceAll("<[^>]+>", " ");
        return splitCleanLines(decodeEntities(cleaned), maxLines);
    }

    private static List<String> splitCleanLines(String text, int maxLines) {
        List<String> out = new ArrayList<>();
        for (String raw : text.split("\\r?\\n")) {
            String clean = raw.replaceAll("\\s+", " ").trim();
            if (clean.length() >= 2) {
                out.add(clean);
                if (out.size() >= maxLines) break;
            }
        }
        return out;
    }

    private static String pickHeadingOrFallback(List<String> lines, String fallback) {
        if (lines != null && !lines.isEmpty()) {
            String first = lines.get(0).trim();
            if (first.length() >= 4 && first.length() <= 72) {
                return first;
            }
        }
        return fallback;
    }

    private static List<List<String>> chunkIntoRows(List<String> items, int cols, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        if (items == null || items.isEmpty()) return rows;
        for (int i = 0; i < items.size() && rows.size() < maxRows; i += cols) {
            List<String> r = new ArrayList<>(cols);
            for (int c = 0; c < cols && (i + c) < items.size(); c++) {
                r.add(items.get(i + c));
            }
            rows.add(r);
        }
        return rows;
    }

    private static List<String> parseCsvLine(String line, char sep, int maxCols) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length() && out.size() < maxCols; i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
            } else if (ch == sep && !inQuotes) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        if (out.size() < maxCols) {
            String last = cur.toString().trim();
            if (!last.isEmpty() || !out.isEmpty()) out.add(last);
        }
        return out;
    }

    private static List<String> extractPrintableTextRuns(byte[] bytes, int maxLines) {
        List<String> runs = new ArrayList<>();
        // 1) Check UTF-16LE runs (common in MS Word .doc / .ppt)
        StringBuilder u16 = new StringBuilder();
        for (int i = 0; i + 1 < bytes.length && runs.size() < maxLines; i += 2) {
            int lo = bytes[i] & 0xFF;
            int hi = bytes[i + 1] & 0xFF;
            char ch = (char) ((hi << 8) | lo);
            if ((hi == 0 && lo >= 32 && lo <= 126) || (ch >= 0x00C0 && ch <= 0x00FF)) {
                u16.append(ch);
            } else {
                if (u16.length() >= 14) {
                    String candidate = u16.toString().replaceAll("\\s+", " ").trim();
                    if (looksLikeHumanProse(candidate)) runs.add(candidate);
                }
                u16.setLength(0);
            }
        }
        if (runs.size() >= 3) return runs;

        // 2) Check ASCII/Latin runs
        StringBuilder asc = new StringBuilder();
        for (int i = 0; i < bytes.length && runs.size() < maxLines; i++) {
            int b = bytes[i] & 0xFF;
            if (b >= 32 && b <= 126) {
                asc.append((char) b);
            } else {
                if (asc.length() >= 18) {
                    String candidate = asc.toString().replaceAll("\\s+", " ").trim();
                    if (looksLikeHumanProse(candidate)) runs.add(candidate);
                }
                asc.setLength(0);
            }
        }
        return runs;
    }

    private static boolean looksLikeHumanProse(String s) {
        if (s.length() < 10) return false;
        String low = s.toLowerCase(Locale.ROOT);
        if (low.contains(" root entry") || low.contains("word.document") || low.contains("summaryinformation") ||
                low.contains("normal.dot") || low.contains("microsoft") || low.contains("xml") || low.contains("bjbj")) {
            return false;
        }
        int letters = 0;
        int spaces = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) letters++;
            else if (c == ' ') spaces++;
        }
        return letters >= s.length() * 0.65 && spaces >= 1;
    }

    private static String firstImageHrefInHtml(String html) {
        Matcher m1 = Pattern.compile("<img\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        if (m1.find()) return m1.group(1);
        Matcher m2 = Pattern.compile("<image\\b[^>]*\\b(?:xlink:)?href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        if (m2.find()) return m2.group(1);
        return null;
    }

    private static String findFirstEntryEndingWith(ZipFile zip, String suffix) {
        Enumeration<? extends ZipEntry> en = zip.entries();
        int count = 0;
        while (en.hasMoreElements() && count++ < MAX_ZIP_SCAN) {
            ZipEntry e = en.nextElement();
            if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(suffix)) {
                return e.getName();
            }
        }
        return null;
    }

    private static String findCoverImageInZip(ZipFile zip) {
        Enumeration<? extends ZipEntry> en = zip.entries();
        String firstImage = null;
        int count = 0;
        while (en.hasMoreElements() && count++ < MAX_ZIP_SCAN) {
            ZipEntry e = en.nextElement();
            if (e.isDirectory()) continue;
            String n = e.getName();
            if (!isImageMimeOrExt(null, n)) continue;
            if (firstImage == null) firstImage = n;
            String low = n.toLowerCase(Locale.ROOT);
            if (low.contains("cover") || low.contains("portada") || low.contains("front")) {
                return n;
            }
        }
        return firstImage;
    }

    private static boolean isImageMimeOrExt(String mime, String path) {
        if (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/") && !mime.toLowerCase(Locale.ROOT).contains("svg")) {
            return true;
        }
        if (path == null) return false;
        String ext = extensionOf(path);
        return "jpg".equals(ext) || "jpeg".equals(ext) || "png".equals(ext) ||
                "webp".equals(ext) || "gif".equals(ext) || "bmp".equals(ext) ||
                "avif".equals(ext) || "heic".equals(ext) || "heif".equals(ext);
    }

    private static String parentDirPrefix(String normPath) {
        int slash = normPath.lastIndexOf('/');
        return slash >= 0 ? normPath.substring(0, slash + 1) : "";
    }

    public static String normalizeZipPath(String raw) {
        if (raw == null || raw.isEmpty() || raw.indexOf('\u0000') >= 0) return "";
        String[] parts = raw.replace('\\', '/').split("/");
        ArrayDeque<String> stack = new ArrayDeque<>();
        for (String p : parts) {
            if (p.isEmpty() || ".".equals(p)) continue;
            if ("..".equals(p)) {
                if (stack.isEmpty()) return "";
                stack.removeLast();
            } else {
                stack.addLast(p);
            }
        }
        return String.join("/", stack);
    }

    private static String resolveRelative(String baseDirPrefix, String relHref) {
        if (relHref == null) return "";
        String clean = relHref;
        int hash = clean.indexOf('#');
        if (hash >= 0) clean = clean.substring(0, hash);
        int q = clean.indexOf('?');
        if (q >= 0) clean = clean.substring(0, q);
        if (clean.isBlank()) return "";
        String combined = clean.startsWith("/") ? clean.substring(1) : (baseDirPrefix + clean);
        return normalizeZipPath(combined);
    }

    private static ZipEntry findZipEntryCaseInsensitive(ZipFile zip, String path) {
        String norm = normalizeZipPath(path);
        if (norm.isEmpty()) return null;
        ZipEntry direct = zip.getEntry(norm);
        if (direct != null) return direct;
        Enumeration<? extends ZipEntry> en = zip.entries();
        int count = 0;
        while (en.hasMoreElements() && count++ < MAX_ZIP_SCAN) {
            ZipEntry e = en.nextElement();
            if (!e.isDirectory() && normalizeZipPath(e.getName()).equalsIgnoreCase(norm)) {
                return e;
            }
        }
        return null;
    }

    private static byte[] readEntryBytes(ZipFile zip, String path, int maxBytes) throws IOException {
        ZipEntry entry = findZipEntryCaseInsensitive(zip, path);
        if (entry == null || entry.isDirectory()) return null;
        if (entry.getSize() > maxBytes) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int r;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > maxBytes) return null;
                out.write(buf, 0, r);
            }
            return out.toByteArray();
        }
    }

    private static String readEntryUtf8(ZipFile zip, String path, int maxBytes) throws IOException {
        byte[] b = readEntryBytes(zip, path, maxBytes);
        return b != null ? new String(b, StandardCharsets.UTF_8) : null;
    }

    private static String readEntryUtf8Prefix(ZipFile zip, String path, int maxPrefixBytes) throws IOException {
        ZipEntry entry = findZipEntryCaseInsensitive(zip, path);
        if (entry == null || entry.isDirectory()) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(maxPrefixBytes, 16384));
            byte[] buf = new byte[4096];
            int remaining = maxPrefixBytes;
            while (remaining > 0) {
                int r = in.read(buf, 0, Math.min(buf.length, remaining));
                if (r <= 0) break;
                out.write(buf, 0, r);
                remaining -= r;
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static byte[] readFilePrefix(File file, int maxBytes) throws IOException {
        int cap = (int) Math.min(file.length(), maxBytes);
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(cap, 256));
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[4096];
            int rem = maxBytes;
            while (rem > 0) {
                int r = in.read(buf, 0, Math.min(buf.length, rem));
                if (r <= 0) break;
                out.write(buf, 0, r);
                rem -= r;
            }
        }
        return out.toByteArray();
    }

    private static String firstTagText(String xml, String localTagName) {
        Matcher m = Pattern.compile(
                "<(?:[a-zA-Z0-9_]+:)?" + Pattern.quote(localTagName) + "\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?" + Pattern.quote(localTagName) + "\\s*>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL
        ).matcher(xml);
        return m.find() ? m.group(1).replaceAll("<[^>]+>", "") : "";
    }

    private static String matchAttr(String xml, String localTagName, String attrName) {
        Matcher m = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?" + Pattern.quote(localTagName) + "\\b([^>]*)/?>", Pattern.CASE_INSENSITIVE).matcher(xml);
        if (m.find()) {
            return attrValue(m.group(1), attrName);
        }
        return null;
    }

    private static String attrValue(String attrs, String name) {
        if (attrs == null) return null;
        Matcher m = Pattern.compile("\\b" + Pattern.quote(name) + "\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(attrs);
        return m.find() ? m.group(2) : null;
    }

    private static int indexOfWhitespaceOrSlash(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '/') return i;
        }
        return -1;
    }

    private static String decodeEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s != null ? s : "";
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ");
    }
}
