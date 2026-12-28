package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.core.fs.DocumentCoverExtractor
import com.example.core.fs.DocumentCoverExtractor.CoverStyle
import com.example.core.fs.DocumentCoverExtractor.ExtractedCoverData
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.ImageSourceDescriptor
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Offline native renderer for Moon+ Reader Pro style document and book covers:
 * - PDF: real Page 1 rendered via android.graphics.pdf.PdfRenderer onto a crisp paper sheet
 *   (with lock/title hardcover fallback for password-protected PDFs).
 * - EPUB / CBZ / OOXML / ODF with embedded cover/thumbnail: decoded and framed with subtle book spine.
 * - DOCX / DOC / ODT / RTF / TXT / MD / HTML / XLSX / CSV / PPTX: crisp miniature Page 1 / Book cover
 *   rendered on Canvas using the document's real title, author, paragraphs, cells, or Slide 1 bullets.
 */
object DocumentCoverRenderer {

    fun renderCover(
        src: ImageSourceDescriptor,
        bucketPx: Int,
        context: Context?,
        checkActive: Runnable
    ): Bitmap? {
        checkActive.run()
        val uri = if (src.isContentUri) Uri.parse(src.normalizedSource) else null
        val displayName = if (uri != null && context != null) {
            runCatching { ExternalUriResolver.queryMeta(context, uri, null).displayName }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: resolveName(src)
        } else resolveName(src)
        val ext = FileTypeClassifier.extensionOf(displayName)
        if (ext == "pdf") {
            return renderPdfFirstPageOrFallback(src, displayName, bucketPx, context, checkActive)
        }

        val localFile = src.localFilePath?.let { File(it) }
        if (localFile == null || !localFile.isFile) {
            if (src.isContentUri) {
                if (uri != null && context != null) {
                    checkActive.run()
                    val size = bucketPx.coerceIn(128, 1024)
                    val thumbnail = runCatching {
                        context.contentResolver.loadThumbnail(uri, android.util.Size(size, size), null)
                    }.getOrNull()
                    checkActive.run()
                    if (thumbnail != null) return thumbnail
                }
                val badge = ext.ifEmpty { "DOC" }.uppercase(Locale.ROOT)
                val fallback = ExtractedCoverData(
                    badge,
                    CoverStyle.DOCUMENT,
                    DocumentCoverExtractor.cleanDisplayTitle(displayName),
                    "",
                    null,
                    emptyList(),
                    emptyList()
                )
                return drawSynthesizedCover(fallback, bucketPx)
            }
            return null
        }

        val extracted = DocumentCoverExtractor.extractFromFile(localFile, checkActive) ?: return null
        checkActive.run()
        val imgBytes = extracted.embeddedImageBytes
        if (imgBytes != null && imgBytes.isNotEmpty()) {
            decodeEmbeddedCoverBitmap(imgBytes, bucketPx)?.let { decoded ->
                return applyBookSpinePolish(decoded)
            }
        }
        return drawSynthesizedCover(extracted, bucketPx)
    }

    private fun resolveName(src: ImageSourceDescriptor): String =
        if (src.isContentUri) {
            Uri.parse(src.normalizedSource).lastPathSegment?.substringAfterLast('/') ?: "documento.pdf"
        } else {
            File(src.localFilePath ?: src.normalizedSource).name
        }

    private fun renderPdfFirstPageOrFallback(
        src: ImageSourceDescriptor,
        displayName: String,
        bucketPx: Int,
        context: Context?,
        checkActive: Runnable
    ): Bitmap? {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        var locked = false
        try {
            pfd = if (src.isContentUri) {
                context?.contentResolver?.openFileDescriptor(Uri.parse(src.normalizedSource), "r")
            } else {
                val f = File(src.localFilePath ?: return null)
                if (!f.isFile || f.length() < 8L) return null
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            } ?: return null

            checkActive.run()
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount <= 0) return null
            page = renderer.openPage(0)
            val pw = page.width.coerceAtLeast(1)
            val ph = page.height.coerceAtLeast(1)
            val maxSide = bucketPx.coerceIn(160, 1024)
            val scale = maxSide.toFloat() / maxOf(pw, ph).toFloat()
            val bmpW = (pw * scale).toInt().coerceIn(96, maxSide)
            val bmpH = (ph * scale).toInt().coerceIn(96, maxSide)

            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, Rect(0, 0, bmpW, bmpH), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            drawSubtlePageEdges(canvas, bmpW.toFloat(), bmpH.toFloat(), isBook = false)
            return bitmap
        } catch (_: SecurityException) {
            locked = true
        } catch (_: OutOfMemoryError) {
            return null
        } catch (_: Throwable) {
            // Fall through to clean PDF title cover fallback
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }

        val fallback = ExtractedCoverData(
            if (locked) "PDF 🔒" else "PDF",
            CoverStyle.BOOK,
            DocumentCoverExtractor.cleanDisplayTitle(displayName),
            "",
            null,
            emptyList(),
            emptyList()
        )
        return drawSynthesizedCover(fallback, bucketPx)
    }

    private fun decodeEmbeddedCoverBitmap(bytes: ByteArray, bucketPx: Int): Bitmap? = runCatching {
        val maxDim = bucketPx.coerceIn(160, 1024)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val bf = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            val sample = ImageFormatSniffer.computeSafeSampleSize(bounds.outWidth, bounds.outHeight, maxDim * 2)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } else null
        val raw = bf ?: runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                val ratio = minOf(1f, (maxDim * 2).toFloat() / maxOf(info.size.width, info.size.height).coerceAtLeast(1))
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1)
                )
            }
        }.getOrNull() ?: return null

        val ratio = minOf(1f, maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1))
        val targetW = (raw.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (raw.height * ratio).toInt().coerceAtLeast(1)
        val mutable = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        Canvas(mutable).drawBitmap(raw, null, Rect(0, 0, targetW, targetH), Paint(Paint.FILTER_BITMAP_FLAG))
        if (raw !== mutable) raw.recycle()
        mutable
    }.getOrNull()

    private fun applyBookSpinePolish(bitmap: Bitmap): Bitmap {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        drawSubtlePageEdges(Canvas(bitmap), w, h, isBook = true)
        return bitmap
    }

    private fun drawSubtlePageEdges(canvas: Canvas, w: Float, h: Float, isBook: Boolean) {
        val spineW = (w * 0.055f).coerceIn(4f, 18f)
        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, spineW, 0f,
                intArrayOf(
                    Color.argb(if (isBook) 92 else 48, 0, 0, 0),
                    Color.argb(if (isBook) 42 else 18, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, spineW, h, spinePaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (w * 0.008f).coerceIn(1f, 3f)
            color = Color.argb(46, 30, 24, 18)
        }
        canvas.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, borderPaint)
    }

    private fun accentColorForBadge(badge: String): Int = when {
        badge.startsWith("PDF") -> Color.rgb(185, 28, 28)
        badge == "DOCX" || badge == "DOC" -> Color.rgb(24, 90, 189)
        badge == "ODT" -> Color.rgb(2, 132, 199)
        badge == "XLSX" || badge == "XLS" -> Color.rgb(16, 124, 65)
        badge == "ODS" || badge == "CSV" -> Color.rgb(15, 118, 110)
        badge == "PPTX" || badge == "PPT" || badge == "ODP" -> Color.rgb(196, 62, 28)
        badge == "EPUB" -> Color.rgb(124, 58, 24)
        badge == "CBZ" -> Color.rgb(109, 40, 217)
        badge == "RTF" -> Color.rgb(67, 56, 202)
        badge == "MD" -> Color.rgb(30, 41, 59)
        badge == "HTML" || badge == "HTM" -> Color.rgb(194, 65, 12)
        else -> Color.rgb(71, 85, 105)
    }

    private fun drawSynthesizedCover(data: ExtractedCoverData, bucketPx: Int): Bitmap {
        val h = bucketPx.coerceIn(192, 1024)
        val w = (h * 0.74f).toInt().coerceAtLeast(142)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val accent = accentColorForBadge(data.formatBadge)

        if (data.style == CoverStyle.BOOK && data.previewLines.isEmpty()) {
            drawHardcoverBook(canvas, wf, hf, data, accent)
            return bitmap
        }

        // Crisp Moon+ Reader / realistic ivory document page background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, wf, hf,
                Color.rgb(253, 251, 246),
                Color.rgb(244, 239, 229),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, wf, hf, bgPaint)

        // Right-side stacked paper thickness cue
        val stackW = (wf * 0.026f).coerceIn(3f, 9f)
        val stackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(223, 216, 203) }
        canvas.drawRect(wf - stackW, 0f, wf, hf, stackPaint)
        val stackLinePaint = Paint().apply {
            color = Color.argb(90, 140, 128, 110)
            strokeWidth = 1f
        }
        canvas.drawLine(wf - stackW, 0f, wf - stackW, hf, stackLinePaint)

        // Top color header bar + format badge
        val headerH = hf * 0.135f
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRect(0f, 0f, wf - stackW, headerH, headerPaint)

        val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = (hf * 0.052f).coerceIn(10f, 36f)
        }
        val padX = wf * 0.085f
        val fm = badgePaint.fontMetrics
        val badgeBaseline = (headerH - (fm.descent - fm.ascent)) / 2f - fm.ascent
        canvas.drawText(data.formatBadge, padX, badgeBaseline, badgePaint)

        // Title block
        val contentWidth = (wf - stackW - padX * 2f).toInt().coerceAtLeast(40)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 24, 27)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = (hf * 0.056f).coerceIn(11f, 40f)
        }
        val titleLayout = StaticLayout.Builder
            .obtain(data.title.ifBlank { "Documento" }, 0, data.title.ifBlank { "Documento" }.length, titlePaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()

        var cursorY = headerH + hf * 0.045f
        canvas.save()
        canvas.translate(padX, cursorY)
        titleLayout.draw(canvas)
        canvas.restore()
        cursorY += titleLayout.height + hf * 0.022f

        if (data.subtitle.isNotBlank()) {
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
                textSize = (hf * 0.036f).coerceIn(8f, 24f)
            }
            val subEllip = TextUtils.ellipsize(data.subtitle, subPaint, contentWidth.toFloat(), TextUtils.TruncateAt.END).toString()
            canvas.drawText(subEllip, padX, cursorY - subPaint.fontMetrics.ascent, subPaint)
            cursorY += (subPaint.fontMetrics.descent - subPaint.fontMetrics.ascent) + hf * 0.018f
        }

        // Accent rule line
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, Color.red(accent), Color.green(accent), Color.blue(accent))
            strokeWidth = (hf * 0.004f).coerceAtLeast(1f)
        }
        canvas.drawLine(padX, cursorY, wf - stackW - padX, cursorY, rulePaint)
        cursorY += hf * 0.032f

        when (data.style) {
            CoverStyle.SPREADSHEET -> drawSpreadsheetPreview(canvas, padX, cursorY, wf - stackW - padX, hf - hf * 0.05f, data, accent)
            CoverStyle.PRESENTATION -> drawPresentationPreview(canvas, padX, cursorY, wf - stackW - padX, hf - hf * 0.05f, data, accent)
            else -> drawProsePreview(canvas, padX, cursorY, contentWidth, hf - hf * 0.045f, data)
        }

        drawSubtlePageEdges(canvas, wf, hf, isBook = data.style == CoverStyle.BOOK)
        return bitmap
    }

    private fun drawHardcoverBook(
        canvas: Canvas,
        wf: Float,
        hf: Float,
        data: ExtractedCoverData,
        accent: Int
    ) {
        val darkR = (Color.red(accent) * 0.58f).toInt()
        val darkG = (Color.green(accent) * 0.58f).toInt()
        val darkB = (Color.blue(accent) * 0.58f).toInt()
        val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, wf, hf,
                accent,
                Color.rgb(darkR, darkG, darkB),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, wf, hf, coverPaint)

        // Framed inner gold/ivory book plate
        val insetX = wf * 0.12f
        val insetY = hf * 0.10f
        val frameRect = RectF(insetX, insetY, wf - insetX * 0.8f, hf - insetY)
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (wf * 0.009f).coerceAtLeast(1.5f)
            color = Color.argb(135, 255, 248, 225)
        }
        canvas.drawRoundRect(frameRect, wf * 0.03f, wf * 0.03f, framePaint)

        val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 255, 248, 225)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = (hf * 0.045f).coerceIn(9f, 30f)
        }
        canvas.drawText(data.formatBadge, frameRect.left + wf * 0.05f, frameRect.top + hf * 0.08f, badgePaint)

        val titleWidth = (frameRect.width() - wf * 0.10f).toInt().coerceAtLeast(36)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 252, 245)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = (hf * 0.064f).coerceIn(12f, 44f)
        }
        val titleText = data.title.ifBlank { "Libro" }
        val layout = StaticLayout.Builder
            .obtain(titleText, 0, titleText.length, titlePaint, titleWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(5)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(frameRect.left + wf * 0.05f, frameRect.top + hf * 0.16f)
        layout.draw(canvas)
        canvas.restore()

        if (data.subtitle.isNotBlank()) {
            val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 255, 243, 214)
                typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                textSize = (hf * 0.042f).coerceIn(9f, 28f)
            }
            val ellip = TextUtils.ellipsize(data.subtitle, authorPaint, titleWidth.toFloat(), TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellip, frameRect.left + wf * 0.05f, frameRect.bottom - hf * 0.06f, authorPaint)
        }

        drawSubtlePageEdges(canvas, wf, hf, isBook = true)
    }

    private fun drawProsePreview(
        canvas: Canvas,
        left: Float,
        top: Float,
        contentWidth: Int,
        bottomLimit: Float,
        data: ExtractedCoverData
    ) {
        val availH = (bottomLimit - top).toInt()
        if (availH <= 16) return
        if (data.previewLines.isNotEmpty()) {
            val joined = data.previewLines.joinToString("\n")
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(58, 55, 50)
                typeface = Typeface.SERIF
                textSize = (contentWidth * 0.055f).coerceIn(7.5f, 22f)
            }
            val maxLines = (availH / (bodyPaint.textSize * 1.32f)).toInt().coerceIn(2, 16)
            val bodyLayout = StaticLayout.Builder
                .obtain(joined, 0, joined.length, bodyPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.18f)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false)
                .build()
            canvas.save()
            canvas.translate(left, top)
            bodyLayout.draw(canvas)
            canvas.restore()
        } else {
            // Clean abstract typeset lines when binary document has no extracted prose
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(48, 60, 56, 50) }
            val step = (availH / 9f).coerceIn(8f, 28f)
            val barH = (step * 0.36f).coerceAtLeast(3f)
            val widths = floatArrayOf(0.96f, 0.88f, 0.92f, 0.64f, 0.95f, 0.84f, 0.72f)
            var y = top
            var idx = 0
            while (y + barH < bottomLimit && idx < widths.size) {
                val r = RectF(left, y, left + contentWidth * widths[idx], y + barH)
                canvas.drawRoundRect(r, barH / 2f, barH / 2f, barPaint)
                y += step
                idx++
            }
        }
    }

    private fun drawSpreadsheetPreview(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        data: ExtractedCoverData,
        accent: Int
    ) {
        val w = right - left
        val h = bottom - top
        if (w <= 20f || h <= 20f) return
        val cols = 3
        val rows = 6
        val cellW = w / cols
        val cellH = h / rows

        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        canvas.drawRect(left, top, right, top + cellH, headerBg)

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = Color.argb(70, 100, 116, 139)
        }
        for (r in 0..rows) {
            val y = top + r * cellH
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        for (c in 0..cols) {
            val x = left + c * cellW
            canvas.drawLine(x, top, x, bottom, gridPaint)
        }

        val cellTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            typeface = Typeface.MONOSPACE
            textSize = (cellH * 0.42f).coerceIn(6.5f, 18f)
        }
        for (r in 0 until rows) {
            val srcRow = data.tableRows.getOrNull(r)
            for (c in 0 until cols) {
                val txt = srcRow?.getOrNull(c)
                    ?: if (r == 0) ('A' + c).toString() else ""
                if (txt.isNotEmpty()) {
                    val clipped = TextUtils.ellipsize(txt, cellTextPaint, cellW - 6f, TextUtils.TruncateAt.END).toString()
                    val x = left + c * cellW + 3f
                    val y = top + r * cellH + cellH * 0.68f
                    canvas.drawText(clipped, x, y, cellTextPaint)
                }
            }
        }
    }

    private fun drawPresentationPreview(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        data: ExtractedCoverData,
        accent: Int
    ) {
        val w = right - left
        val slideH = (w * 9f / 16f).coerceAtMost((bottom - top) * 0.58f)
        if (w <= 20f || slideH <= 16f) return
        val slideRect = RectF(left, top, right, top + slideH)
        val slideBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        val slideBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        canvas.drawRoundRect(slideRect, 8f, 8f, slideBg)
        canvas.drawRoundRect(slideRect, 8f, 8f, slideBorder)

        val slideText = data.previewLines.firstOrNull()?.takeIf { it != data.title }
            ?: data.previewLines.getOrNull(1)
            ?: data.title
        val slidePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 27, 24)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = (slideH * 0.19f).coerceIn(7.5f, 20f)
        }
        val innerW = (w - 16f).toInt().coerceAtLeast(24)
        val sl = StaticLayout.Builder
            .obtain(slideText, 0, slideText.length, slidePaint, innerW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(left + 8f, top + (slideH - sl.height) / 2f)
        sl.draw(canvas)
        canvas.restore()

        // Remaining bullet lines underneath the slide card
        val bullets = data.previewLines.drop(1).take(4)
        if (bullets.isNotEmpty() && top + slideH + 12f < bottom) {
            val bPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(68, 64, 60)
                textSize = (w * 0.052f).coerceIn(7f, 18f)
            }
            var by = top + slideH + bPaint.textSize * 1.4f
            for (b in bullets) {
                if (by > bottom) break
                val line = "• " + TextUtils.ellipsize(b, bPaint, w - 8f, TextUtils.TruncateAt.END)
                canvas.drawText(line, left, by, bPaint)
                by += bPaint.textSize * 1.45f
            }
        }
    }
}
