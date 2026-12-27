package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.EpubBook
import com.example.core.fs.EpubLoadResult
import com.example.core.fs.EpubParser
import com.example.core.fs.OfficePreviewHelper
import com.example.core.fs.StructuredDocument
import com.example.data.ExternalUriResolver
import com.example.data.ReaderTheme
import com.example.ui.components.StructuredDocumentView
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperSurface
import android.net.Uri
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

private const val EPUB_VIRTUAL_ORIGIN = "https://epub.todfiles.local/"

/**
 * Offline sandboxed EPUB viewer.
 * - JavaScript disabled, file/content/universal access disabled, network loads blocked.
 * - Serves ONLY verified internal ZIP entries through shouldInterceptRequest.
 * - Supports TOC navigation, bookmarks, last-chapter resume, font size, line spacing, margins, and theme.
 * - Detects DRM without attempting to bypass it.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EpubViewerScreen(
    path: String,
    initialChapterIndex: Int,
    bookmarks: List<Int>,
    fontSizeSp: Int,
    lineSpacingPct: Int,
    marginDp: Int,
    readerTheme: ReaderTheme,
    onSaveChapter: (Int) -> Unit,
    onToggleBookmark: (Int) -> Unit,
    onUpdateReaderPrefs: (fontSizeSp: Int, lineSpacingPct: Int, marginDp: Int, theme: ReaderTheme) -> Unit,
    onBack: () -> Unit,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val epubFile = remember(path) { File(path) }
    var loadResult by remember(path) { mutableStateOf<EpubLoadResult?>(null) }
    var chapterIndex by remember(path) { mutableIntStateOf(initialChapterIndex.coerceAtLeast(0)) }
    var showToc by remember { mutableStateOf(false) }
    var showStyleDialog by remember { mutableStateOf(false) }
    var chapterHtml by remember(path) { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.removeAllViews()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    val effectiveDark = when (readerTheme) {
        ReaderTheme.AMOLED -> true
        ReaderTheme.LIGHT, ReaderTheme.SEPIA -> false
        ReaderTheme.SYSTEM -> ext.isAmoledDark
    }
    val bgHex = when (readerTheme) {
        ReaderTheme.AMOLED -> "#000000"
        ReaderTheme.LIGHT -> "#FFFFFF"
        ReaderTheme.SEPIA -> "#F6F0E4"
        ReaderTheme.SYSTEM -> if (ext.isAmoledDark) "#000000" else "#FFFFFF"
    }
    val fgHex = when (readerTheme) {
        ReaderTheme.AMOLED -> "#EDEDED"
        ReaderTheme.LIGHT -> "#111111"
        ReaderTheme.SEPIA -> "#3B2F20"
        ReaderTheme.SYSTEM -> if (ext.isAmoledDark) "#EDEDED" else "#111111"
    }
    val bgColor = when (readerTheme) {
        ReaderTheme.AMOLED -> Color.Black
        ReaderTheme.LIGHT -> Color.White
        ReaderTheme.SEPIA -> Color(0xFFF6F0E4)
        ReaderTheme.SYSTEM -> MaterialTheme.colorScheme.background
    }

    DisposableEffect(path) {
        val key = ActiveFileTracker.acquire(path)
        onDispose { ActiveFileTracker.release(key) }
    }

    LaunchedEffect(path) {
        loadResult = EpubParser.parse(epubFile)
    }

    val book: EpubBook? = (loadResult as? EpubLoadResult.Success)?.book

    LaunchedEffect(book, chapterIndex, fontSizeSp, lineSpacingPct, marginDp, bgHex, fgHex) {
        val b = book ?: return@LaunchedEffect
        if (b.chapters.isEmpty()) return@LaunchedEffect
        val safeIdx = chapterIndex.coerceIn(0, b.chapters.lastIndex)
        if (safeIdx != chapterIndex) chapterIndex = safeIdx
        onSaveChapter(safeIdx)
        val chapter = b.chapters[safeIdx]
        val raw = withContext(Dispatchers.IO) {
            EpubParser.readResourceBytes(epubFile, chapter.href)?.first?.toString(Charsets.UTF_8).orEmpty()
        }
        val injectedStyle = """
            <style>
              body {
                background-color: $bgHex !important;
                color: $fgHex !important;
                font-size: ${fontSizeSp}px !important;
                line-height: ${lineSpacingPct / 100.0} !important;
                padding: 12px ${marginDp}px 72px ${marginDp}px !important;
                margin: 0 !important;
                word-wrap: break-word !important;
                overflow-wrap: break-word !important;
              }
              img, svg { max-width: 100% !important; height: auto !important; }
              a { color: ${if (effectiveDark) "#7CC0FF" else "#1565C0"} !important; }
              pre, code { white-space: pre-wrap !important; }
            </style>
        """.trimIndent()
        chapterHtml = if (raw.contains("</head>", ignoreCase = true)) {
            raw.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$injectedStyle</head>")
        } else {
            "<html><head><meta charset=\"utf-8\">$injectedStyle</head><body>$raw</body></html>"
        }
    }

    val isBookmarked = chapterIndex in bookmarks

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book?.title?.ifBlank { epubFile.name } ?: epubFile.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book != null && book.chapters.isNotEmpty()) {
                    val safeIdx = chapterIndex.coerceIn(0, book.chapters.lastIndex)
                    Text(
                        text = "${safeIdx + 1} / ${book.chapters.size} · ${book.chapters[safeIdx].title}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (book != null && book.chapters.isNotEmpty()) {
                IconButton(onClick = { onToggleBookmark(chapterIndex) }) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = stringResource(R.string.reader_bookmark_toggle),
                        tint = if (isBookmarked) TodFilesColors.FolderAmber else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { showToc = true }) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = stringResource(R.string.reader_toc_title))
                }
                IconButton(onClick = { showStyleDialog = true }) {
                    Icon(Icons.Filled.FormatSize, contentDescription = stringResource(R.string.reader_appearance))
                }
            }
            IconButton(onClick = { onOpenExternal(path) }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.action_open_with))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (val res = loadResult) {
                null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                is EpubLoadResult.DrmProtected -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = TodFilesColors.FolderAmber, modifier = Modifier.size(40.dp))
                    Text(
                        text = stringResource(R.string.epub_drm_protected),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.epub_drm_protected_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    TextButton(onClick = { onOpenExternal(path) }) {
                        Text(stringResource(R.string.action_open_with))
                    }
                }
                is EpubLoadResult.Corrupted, is EpubLoadResult.Unsupported -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (res is EpubLoadResult.Corrupted) R.string.epub_corrupted_error
                            else R.string.epub_unsupported_error
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    TextButton(onClick = { onOpenExternal(path) }) {
                        Text(stringResource(R.string.action_open_with))
                    }
                }
                is EpubLoadResult.Success -> {
                    val html = chapterHtml
                    if (html != null && res.book.chapters.isNotEmpty()) {
                        val currentChapter = res.book.chapters[chapterIndex.coerceIn(0, res.book.chapters.lastIndex)]
                        val baseUrl = EPUB_VIRTUAL_ORIGIN + currentChapter.href
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.apply {
                                        javaScriptEnabled = false
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        @Suppress("DEPRECATION")
                                        allowFileAccessFromFileURLs = false
                                        @Suppress("DEPRECATION")
                                        allowUniversalAccessFromFileURLs = false
                                        blockNetworkLoads = true
                                        blockNetworkImage = true
                                        cacheMode = WebSettings.LOAD_NO_CACHE
                                        loadsImagesAutomatically = true
                                        setSupportZoom(true)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                    }
                                            webViewRef = this
                                            webViewClient = object : WebViewClient() {
                                                override fun shouldOverrideUrlLoading(
                                                    view: WebView?,
                                                    request: WebResourceRequest?
                                                ): Boolean {
                                                    val url = request?.url?.toString().orEmpty()
                                                    if (url.startsWith(EPUB_VIRTUAL_ORIGIN)) {
                                                        val rawRel = url.removePrefix(EPUB_VIRTUAL_ORIGIN)
                                                            .substringBefore('#')
                                                            .substringBefore('?')
                                                        val targetRel = runCatching {
                                                            java.net.URLDecoder.decode(rawRel, "UTF-8")
                                                        }.getOrNull()
                                                        if (targetRel != null &&
                                                            !targetRel.contains("..") &&
                                                            !targetRel.contains('\\') &&
                                                            !targetRel.contains('%') &&
                                                            !targetRel.contains('\u0000')
                                                        ) {
                                                            val resolvedIdx = res.book.chapters.indexOfFirst { it.href == targetRel }
                                                            if (resolvedIdx >= 0) {
                                                                chapterIndex = resolvedIdx
                                                            }
                                                        }
                                                    }
                                                    // Always block external, file://, content://, data:, and network navigation.
                                                    return true
                                                }

                                                override fun shouldInterceptRequest(
                                                    view: WebView?,
                                                    request: WebResourceRequest?
                                                ): WebResourceResponse? {
                                                    val url = request?.url?.toString().orEmpty()
                                                    if (!url.startsWith(EPUB_VIRTUAL_ORIGIN)) {
                                                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                                                    }
                                                    val rawPath = url.removePrefix(EPUB_VIRTUAL_ORIGIN)
                                                        .substringBefore('#')
                                                        .substringBefore('?')
                                                    val internalPath = runCatching {
                                                        java.net.URLDecoder.decode(rawPath, "UTF-8")
                                                    }.getOrNull()
                                                    if (internalPath == null ||
                                                        internalPath.contains("..") ||
                                                        internalPath.contains('\\') ||
                                                        internalPath.contains('%') ||
                                                        internalPath.contains('\u0000') ||
                                                        internalPath !in res.book.resources
                                                    ) {
                                                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                                                    }
                                                    val pair = EpubParser.readResourceBytes(epubFile, internalPath)
                                                        ?: return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                                                    val mime = pair.second
                                                    val encoding = if (mime.startsWith("text/") || mime == "application/xhtml+xml" || mime == "image/svg+xml") "UTF-8" else null
                                                    return WebResourceResponse(mime, encoding, ByteArrayInputStream(pair.first))
                                                }
                                            }
                                        }
                                    },
                                    update = { webView ->
                                        val tag = "${currentChapter.href}|$fontSizeSp|$lineSpacingPct|$marginDp|$bgHex"
                                        if (webView.tag != tag) {
                                            webView.tag = tag
                                            webView.loadDataWithBaseURL(baseUrl, html, "application/xhtml+xml", "UTF-8", null)
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                        )
                    } else if (res.book.chapters.isEmpty()) {
                        Text(
                            text = stringResource(R.string.epub_unsupported_error),
                            modifier = Modifier.align(Alignment.Center),
                            color = ext.mutedText
                        )
                    } else {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                }
            }

            if (book != null && book.chapters.size > 1) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                        .clip(TodFilesRadius.Pill)
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.Pill)
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                ) {
                    IconButton(enabled = chapterIndex > 0, onClick = { chapterIndex-- }) {
                        Icon(
                            Icons.Filled.ChevronLeft,
                            contentDescription = stringResource(R.string.cd_previous),
                            tint = if (chapterIndex > 0) Color.White else Color.Gray
                        )
                    }
                    Text(
                        text = "${chapterIndex + 1} / ${book.chapters.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge
                    )
                    IconButton(enabled = chapterIndex < book.chapters.lastIndex, onClick = { chapterIndex++ }) {
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = stringResource(R.string.cd_next),
                            tint = if (chapterIndex < book.chapters.lastIndex) Color.White else Color.Gray
                        )
                    }
                }
            }
        }
    }

    if (showToc && book != null) {
        AlertDialog(
            onDismissRequest = { showToc = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.reader_toc_title)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    itemsIndexed(book.chapters) { idx, ch ->
                        val active = idx == chapterIndex
                        val marked = idx in bookmarks
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    chapterIndex = idx
                                    showToc = false
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "${idx + 1}. ${ch.title}",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (active) TodFilesColors.SettingsTeal else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (marked) {
                                Icon(
                                    Icons.Filled.Bookmark,
                                    contentDescription = null,
                                    tint = TodFilesColors.FolderAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showToc = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showStyleDialog) {
        var fs by remember { mutableIntStateOf(fontSizeSp) }
        var ls by remember { mutableIntStateOf(lineSpacingPct) }
        var mg by remember { mutableIntStateOf(marginDp) }
        var th by remember { mutableStateOf(readerTheme) }
        AlertDialog(
            onDismissRequest = { showStyleDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.reader_appearance)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.reader_font_size, fs), style = MaterialTheme.typography.labelMedium)
                    Slider(value = fs.toFloat(), onValueChange = { fs = it.toInt() }, valueRange = 12f..30f)
                    Text(stringResource(R.string.reader_line_spacing, ls), style = MaterialTheme.typography.labelMedium)
                    Slider(value = ls.toFloat(), onValueChange = { ls = it.toInt() }, valueRange = 110f..220f)
                    Text(stringResource(R.string.reader_margins, mg), style = MaterialTheme.typography.labelMedium)
                    Slider(value = mg.toFloat(), onValueChange = { mg = it.toInt() }, valueRange = 8f..40f)
                    Text(stringResource(R.string.reader_theme_label), style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReaderTheme.entries.forEach { option ->
                            val label = when (option) {
                                ReaderTheme.SYSTEM -> stringResource(R.string.theme_system)
                                ReaderTheme.LIGHT -> stringResource(R.string.theme_light)
                                ReaderTheme.AMOLED -> stringResource(R.string.theme_amoled)
                                ReaderTheme.SEPIA -> stringResource(R.string.reader_theme_sepia)
                            }
                            FilterChip(
                                selected = th == option,
                                onClick = { th = option },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateReaderPrefs(fs, ls, mg, th)
                    showStyleDialog = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showStyleDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

/**
 * Structured offline document viewer for DOCX, XLSX, PPTX, ODT, ODS, ODP, and RTF files.
 * Preserves tables, multi-sheet workbooks, slide sections, headings, inline styles, search, and font zoom.
 */
@Composable
fun OfficePreviewScreen(
    path: String,
    onBack: () -> Unit,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier,
    onShare: ((String) -> Unit)? = null,
    onNotify: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val isContentUri = remember(path) { path.startsWith("content://", ignoreCase = true) }
    val displayName = remember(path) {
        if (isContentUri) {
            ExternalUriResolver.queryMeta(context, Uri.parse(path), null).displayName
        } else {
            File(path).name
        }
    }
    var structuredDoc by remember(path) { mutableStateOf<StructuredDocument?>(null) }
    var errorMsg by remember(path) { mutableStateOf<String?>(null) }
    var fontSizeSp by rememberSaveable { mutableIntStateOf(16) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    DisposableEffect(path) {
        val activeKey = if (!isContentUri) ActiveFileTracker.acquire(path) else null
        onDispose {
            activeKey?.let { ActiveFileTracker.release(it) }
        }
    }

    LaunchedEffect(path) {
        structuredDoc = null
        errorMsg = null
        var stagedTmp: File? = null
        try {
            val res = withContext(Dispatchers.IO) {
                if (isContentUri) {
                    val uri = Uri.parse(path)
                    val meta = ExternalUriResolver.queryMeta(context, uri, null)
                    val staged = ExternalUriResolver.stageToPrivateCache(
                        context = context,
                        uri = uri,
                        hintMime = meta.mimeType,
                        maxBytes = 96L * 1024L * 1024L
                    ).getOrThrow()
                    stagedTmp = staged.first
                    val inferredExt = meta.displayName.substringAfterLast('.', "")
                        .ifBlank { staged.first.extension }
                    OfficePreviewHelper.extractStructuredPreview(staged.first, inferredExt)
                } else {
                    OfficePreviewHelper.extractStructuredPreview(File(path))
                }
            }
            res.onSuccess { structuredDoc = it }
                .onFailure { errorMsg = it.message ?: "Error" }
        } catch (t: Throwable) {
            errorMsg = t.message ?: "Error"
        } finally {
            stagedTmp?.let { tmp -> withContext(Dispatchers.IO) { runCatching { tmp.delete() } } }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .background(if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = structuredDoc?.formatLabel?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.office_structured_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(12) }) {
                Icon(Icons.Filled.TextDecrease, contentDescription = stringResource(R.string.cd_font_decrease))
            }
            IconButton(onClick = { fontSizeSp = (fontSizeSp + 2).coerceAtMost(26) }) {
                Icon(Icons.Filled.TextIncrease, contentDescription = stringResource(R.string.cd_font_increase))
            }
            IconButton(onClick = {
                searchOpen = !searchOpen
                if (!searchOpen) searchQuery = ""
            }) {
                Icon(
                    imageVector = if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = stringResource(R.string.action_search)
                )
            }
            if (!isContentUri && onShare != null) {
                IconButton(onClick = { onShare(path) }) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share))
                }
            }
            IconButton(onClick = { onOpenExternal(path) }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.action_open_with))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        if (searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.pdf_search_hint)) },
                singleLine = true,
                shape = TodFilesRadius.Pill,
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                errorMsg != null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                ) {
                    Text(stringResource(R.string.office_preview_error), color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { onOpenExternal(path) }) {
                        Text(stringResource(R.string.action_open_with))
                    }
                }
                structuredDoc == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                else -> StructuredDocumentView(
                    document = structuredDoc!!,
                    fontSizeSp = fontSizeSp,
                    searchQuery = searchQuery,
                    onNotify = onNotify,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
