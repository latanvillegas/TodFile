package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.DocTextAlign
import com.example.core.fs.StructuredDocBlock
import com.example.core.fs.StructuredDocument
import com.example.core.fs.StyledTextRun
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperCardSurface
import java.util.Locale

/**
 * Shared editorial renderer for structured Office documents (DOCX, XLSX, PPTX, ODT, ODS, ODP, RTF)
 * and rendered Markdown (.md / .markdown) files.
 *
 * - Centers an adaptive reading sheet (`maxWidth = 880.dp`) on tablets.
 * - Renders real multi-column tables with header shading, column alignment, and horizontal scroll.
 * - Supports multi-sheet / multi-slide section tabs, search highlighting, and font scaling.
 */
@Composable
fun StructuredDocumentView(
    document: StructuredDocument,
    fontSizeSp: Int,
    searchQuery: String = "",
    onNotify: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.checksum_copied)
    var activeSectionIndex by rememberSaveable(document.sections.size) { mutableIntStateOf(0) }
    val safeSectionIdx = activeSectionIndex.coerceIn(0, (document.sections.size - 1).coerceAtLeast(0))
    val currentSection = document.sections.getOrNull(safeSectionIdx)

    val normNeedle = remember(searchQuery) { searchQuery.trim() }
    val filteredBlocks = remember(currentSection, normNeedle) {
        val base = currentSection?.blocks.orEmpty()
        if (normNeedle.isEmpty()) {
            base
        } else {
            base.filter { block -> blockMatchesQuery(block, normNeedle) }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (document.sections.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                document.sections.forEachIndexed { idx, sec ->
                    FilterChip(
                        selected = idx == safeSectionIdx,
                        onClick = { activeSectionIndex = idx },
                        label = {
                            Text(
                                text = sec.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize()
        ) {
            if (filteredBlocks.isEmpty()) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
                    Text(
                        text = if (normNeedle.isNotEmpty()) {
                            stringResource(R.string.pdf_search_no_results)
                        } else {
                            stringResource(R.string.office_preview_empty)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.mutedText
                    )
                }
            } else {
                SelectionContainer {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .widthIn(max = 900.dp)
                            .fillMaxSize()
                    ) {
                        itemsIndexed(
                            items = filteredBlocks,
                            key = { idx, blk -> "${safeSectionIdx}_${idx}_${blk::class.simpleName}" }
                        ) { idx, block ->
                            when (block) {
                                is StructuredDocBlock.MetadataCard -> {
                                    MetadataCardBlockView(
                                        entries = block.entries,
                                        fontSizeSp = fontSizeSp,
                                        cardKey = "doc_meta_$idx"
                                    )
                                }
                                is StructuredDocBlock.Heading -> {
                                    val hSize = when (block.level) {
                                        1 -> (fontSizeSp + 7).sp
                                        2 -> (fontSizeSp + 4).sp
                                        3 -> (fontSizeSp + 2).sp
                                        else -> (fontSizeSp + 1).sp
                                    }
                                    Column(modifier = Modifier.fillMaxWidth().padding(top = if (idx > 0) 6.dp else 0.dp)) {
                                        Text(
                                            text = buildStyledAnnotatedString(block.runs, normNeedle, ext.isAmoledDark),
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = hSize,
                                                lineHeight = (hSize.value * 1.32f).sp,
                                                fontWeight = if (block.level <= 2) FontWeight.Bold else FontWeight.SemiBold
                                            ),
                                            color = MaterialTheme.colorScheme.onBackground,
                                            textAlign = mapTextAlign(block.align),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        if (block.level == 1) {
                                            Spacer(Modifier.height(6.dp))
                                            HorizontalDivider(thickness = 1.dp, color = ext.border)
                                        }
                                    }
                                }
                                is StructuredDocBlock.Paragraph -> {
                                    ParagraphBlockView(
                                        block = block,
                                        fontSizeSp = fontSizeSp,
                                        highlightNeedle = normNeedle
                                    )
                                }
                                is StructuredDocBlock.CodeBlock -> {
                                    CodeBlockCardView(
                                        code = block.code,
                                        language = block.language,
                                        fontSizeSp = fontSizeSp,
                                        onCopy = {
                                            copyPlainClipboard(context, block.language.ifBlank { "code" }, block.code)
                                            onNotify?.invoke(copiedToast)
                                        }
                                    )
                                }
                                is StructuredDocBlock.Table -> {
                                    StructuredTableBlockView(
                                        table = block,
                                        fontSizeSp = fontSizeSp,
                                        highlightNeedle = normNeedle
                                    )
                                }
                                StructuredDocBlock.Divider -> {
                                    HorizontalDivider(
                                        thickness = 1.dp,
                                        color = ext.border,
                                        modifier = Modifier.padding(vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataCardBlockView(
    entries: List<Pair<String, String>>,
    fontSizeSp: Int,
    cardKey: String
) {
    val ext = LocalTodFilesColors.current
    val shape = RoundedCornerShape(14.dp)
    val mod = if (ext.isPaperTheme) {
        Modifier.fillMaxWidth().paperCardSurface(14.dp, cardKey)
    } else {
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ext.cardSurface)
            .border(1.dp, ext.border, shape)
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = mod.padding(14.dp)
    ) {
        entries.forEach { (k, v) ->
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "$k:",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = (fontSizeSp - 2).coerceAtLeast(11).sp
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.widthIn(min = 96.dp, max = 160.dp).padding(end = 10.dp)
                )
                Text(
                    text = v,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = (fontSizeSp - 1).coerceAtLeast(12).sp,
                        lineHeight = ((fontSizeSp - 1).coerceAtLeast(12) * 1.4f).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ParagraphBlockView(
    block: StructuredDocBlock.Paragraph,
    fontSizeSp: Int,
    highlightNeedle: String
) {
    val ext = LocalTodFilesColors.current
    val annotated = buildStyledAnnotatedString(block.runs, highlightNeedle, ext.isAmoledDark)
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * 1.52f).sp
    )
    if (block.isQuote) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(8.dp))
                .background(ext.cardSurface.copy(alpha = 0.65f))
                .padding(end = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
            Text(
                text = annotated,
                style = bodyStyle.copy(fontStyle = FontStyle.Italic),
                color = ext.mutedText,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).weight(1f)
            )
        }
    } else if (!block.bulletPrefix.isNullOrEmpty()) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (block.indentLevel * 16).dp)
        ) {
            Text(
                text = block.bulletPrefix,
                style = bodyStyle.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 10.dp)
            )
            Text(
                text = annotated,
                style = bodyStyle,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        Text(
            text = annotated,
            style = bodyStyle,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = mapTextAlign(block.align),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CodeBlockCardView(
    code: String,
    language: String,
    fontSizeSp: Int,
    onCopy: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val shape = RoundedCornerShape(12.dp)
    val bg = if (ext.isAmoledDark) Color(0xFF0E1014) else ext.cardSurface
    Surface(
        shape = shape,
        color = bg,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ext.border, shape)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.pressed.copy(alpha = 0.55f))
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Text(
                    text = language.ifBlank { "code" }.uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = ext.mutedText
                )
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = ext.mutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = code,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMono,
                        fontSize = (fontSizeSp - 2).coerceAtLeast(11).sp,
                        lineHeight = ((fontSizeSp - 2).coerceAtLeast(11) * 1.48f).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun StructuredTableBlockView(
    table: StructuredDocBlock.Table,
    fontSizeSp: Int,
    highlightNeedle: String
) {
    if (table.rows.isEmpty()) return
    val ext = LocalTodFilesColors.current
    val colCount = remember(table) { table.rows.maxOf { it.size }.coerceAtLeast(1) }
    val colWidths: List<Dp> = remember(table, fontSizeSp) {
        List(colCount) { colIdx ->
            var maxLen = 4
            for (r in table.rows.take(80)) {
                val cell = r.getOrElse(colIdx) { "" }
                val longestLine = cell.split('\n').maxOfOrNull { it.length } ?: 0
                if (longestLine > maxLen) maxLen = longestLine
            }
            val approxDp = (maxLen * (fontSizeSp * 0.56f) + 28f).coerceIn(76f, 300f)
            approxDp.dp
        }
    }

    val shape = RoundedCornerShape(12.dp)
    val headerBg = if (ext.isAmoledDark) Color(0xFF161920) else ext.pressed.copy(alpha = 0.72f)
    val zebraBg = if (ext.isAmoledDark) Color(0xFF0B0C0F) else ext.cardSurface.copy(alpha = 0.55f)
    val cellFontSp = (fontSizeSp - 2).coerceAtLeast(11)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, ext.border, shape)
            .horizontalScroll(rememberScrollState())
    ) {
        Column {
            table.rows.forEachIndexed { rowIdx, row ->
                val isHeader = table.hasHeaderRow && rowIdx == 0
                val rowBg = when {
                    isHeader -> headerBg
                    rowIdx % 2 == 1 -> zebraBg
                    else -> Color.Transparent
                }
                Row(
                    modifier = Modifier
                        .background(rowBg)
                        .height(IntrinsicSize.Min)
                ) {
                    for (colIdx in 0 until colCount) {
                        val cellText = row.getOrElse(colIdx) { "" }
                        val annotated = buildStyledAnnotatedString(
                            listOf(StyledTextRun(cellText, bold = isHeader)),
                            highlightNeedle,
                            ext.isAmoledDark
                        )
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .width(colWidths[colIdx])
                                .fillMaxHeight()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = cellFontSp.sp,
                                    lineHeight = (cellFontSp * 1.38f).sp,
                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (colIdx < colCount - 1) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(ext.border.copy(alpha = 0.75f))
                            )
                        }
                    }
                }
                if (rowIdx < table.rows.lastIndex) {
                    HorizontalDivider(
                        thickness = if (isHeader) 1.25.dp else 0.75.dp,
                        color = ext.border
                    )
                }
            }
        }
    }
}

@Composable
private fun buildStyledAnnotatedString(
    runs: List<StyledTextRun>,
    highlightNeedle: String,
    isDark: Boolean
): AnnotatedString {
    val ext = LocalTodFilesColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBg = if (isDark) Color(0xFF1A1D24) else ext.pressed
    val highlightBg = if (isDark) Color(0xFF6B5300) else Color(0xFFFFE58F)

    return AnnotatedString.Builder().apply {
        runs.forEach { r ->
            val start = length
            append(r.text)
            val end = length
            if (end > start) {
                val deco = when {
                    r.underline && r.strikethrough -> TextDecoration.combine(
                        listOf(TextDecoration.Underline, TextDecoration.LineThrough)
                    )
                    r.underline -> TextDecoration.Underline
                    r.strikethrough -> TextDecoration.LineThrough
                    else -> null
                }
                addStyle(
                    SpanStyle(
                        fontWeight = if (r.bold) FontWeight.Bold else null,
                        fontStyle = if (r.italic) FontStyle.Italic else null,
                        textDecoration = deco,
                        fontFamily = if (r.monospace) JetBrainsMono else null,
                        background = if (r.monospace) codeBg else Color.Unspecified,
                        color = if (r.linkUrl != null) primaryColor else Color.Unspecified
                    ),
                    start,
                    end
                )
            }
        }
        val full = toAnnotatedString().text
        if (highlightNeedle.isNotEmpty() && full.length >= highlightNeedle.length) {
            var idx = 0
            while (idx <= full.length - highlightNeedle.length) {
                val found = full.indexOf(highlightNeedle, idx, ignoreCase = true)
                if (found < 0) break
                addStyle(SpanStyle(background = highlightBg, fontWeight = FontWeight.SemiBold), found, found + highlightNeedle.length)
                idx = found + highlightNeedle.length.coerceAtLeast(1)
            }
        }
    }.toAnnotatedString()
}

private fun blockMatchesQuery(block: StructuredDocBlock, query: String): Boolean = when (block) {
    is StructuredDocBlock.MetadataCard -> block.entries.any {
        it.first.contains(query, ignoreCase = true) || it.second.contains(query, ignoreCase = true)
    }
    is StructuredDocBlock.Heading -> block.runs.any { it.text.contains(query, ignoreCase = true) }
    is StructuredDocBlock.Paragraph -> block.runs.any { it.text.contains(query, ignoreCase = true) }
    is StructuredDocBlock.CodeBlock -> block.code.contains(query, ignoreCase = true) || block.language.contains(query, ignoreCase = true)
    is StructuredDocBlock.Table -> block.rows.any { row -> row.any { it.contains(query, ignoreCase = true) } }
    StructuredDocBlock.Divider -> false
}

private fun mapTextAlign(align: DocTextAlign): TextAlign = when (align) {
    DocTextAlign.START -> TextAlign.Start
    DocTextAlign.CENTER -> TextAlign.Center
    DocTextAlign.END -> TextAlign.End
}

private fun copyPlainClipboard(context: Context, label: String, value: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
}
