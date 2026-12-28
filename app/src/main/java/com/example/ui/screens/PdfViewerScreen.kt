package com.example.ui.screens

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

private const val PDF_MAX_RENDER_DIM_STANDARD = 2048
private const val PDF_MAX_RENDER_DIM_LOW_RAM = 1536

private enum class PdfReadingFilter {
    ORIGINAL,
    NIGHT,
    SEPIA
}

/**
 * Native offline PDF viewer backed by android.graphics.pdf.PdfRenderer (zero external deps).
 * - Supports 1-finger horizontal page swipe via HorizontalPager + pinch-zoom/pan + double-tap zoom.
 * - Includes Reading Mode filter (Original / Night Inverted / Warm Sepia) and direct Share action.
 * - Serializes PdfRenderer access with a Mutex (single open Page at a time) into a bounded LRU cache.
 */
@Composable
fun PdfViewerScreen(
    path: String,
    onBack: () -> Unit,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialPage: Int = 0,
    bookmarks: List<Int> = emptyList(),
    onSavePage: (Int) -> Unit = {},
    onToggleBookmark: (Int) -> Unit = {},
    onShare: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val ext = LocalTodFilesColors.current
    val isContentUri = path.startsWith("content://")
    val displayName = remember(path) {
        if (isContentUri) {
            Uri.parse(path).lastPathSegment?.substringAfterLast('/') ?: path
        } else {
            File(path).name
        }
    }

    var pageCount by remember(path) { mutableIntStateOf(0) }
    var currentPage by rememberSaveable(path) { mutableIntStateOf(initialPage.coerceAtLeast(0)) }
    var readingFilterOrdinal by rememberSaveable { mutableIntStateOf(0) }
    val readingFilter = PdfReadingFilter.entries.getOrElse(readingFilterOrdinal) { PdfReadingFilter.ORIGINAL }
    var isOpening by remember(path) { mutableStateOf(true) }
    var errorResId by remember(path) { mutableStateOf<Int?>(null) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showThumbs by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var searchResults by remember(path) { mutableStateOf<List<Int>>(emptyList()) }
    var searchMessage by remember(path) { mutableStateOf<String?>(null) }
    var chromeVisible by remember { mutableStateOf(true) }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(
        initialPage = currentPage.coerceAtLeast(0),
        pageCount = { pageCount.coerceAtLeast(1) }
    )

    LaunchedEffect(pagerState.currentPage, pageCount) {
        if (pageCount > 0 && pagerState.currentPage in 0 until pageCount) {
            currentPage = pagerState.currentPage
            isCurrentPageZoomed = false
            onSavePage(pagerState.currentPage)
        }
    }

    val isLowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val maxRenderDim = if (isLowRam) PDF_MAX_RENDER_DIM_LOW_RAM else PDF_MAX_RENDER_DIM_STANDARD
    val pdfCacheMaxKb = remember(isLowRam) {
        val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        if (isLowRam) (maxMemKb / 16).coerceIn(4 * 1024, 8 * 1024)
        else (maxMemKb / 12).coerceIn(8 * 1024, 24 * 1024)
    }

    val renderMutex = remember(path) { Mutex() }
    val pageCache = remember(path, pdfCacheMaxKb) {
        object : LruCache<Int, Bitmap>(pdfCacheMaxKb) {
            override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
        }
    }
    val thumbCache = remember(path) {
        object : LruCache<Int, Bitmap>(2 * 1024) {
            override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
        }
    }
    var rendererHolder by remember(path) { mutableStateOf<Pair<ParcelFileDescriptor, PdfRenderer>?>(null) }

    val activeColorFilter = remember(readingFilter) {
        when (readingFilter) {
            PdfReadingFilter.ORIGINAL -> null
            PdfReadingFilter.NIGHT -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -0.88f, 0f, 0f, 0f, 232f,
                        0f, -0.88f, 0f, 0f, 232f,
                        0f, 0f, -0.86f, 0f, 228f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            PdfReadingFilter.SEPIA -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        0.96f, 0f, 0f, 0f, 0f,
                        0f, 0.90f, 0f, 0f, 0f,
                        0f, 0f, 0.76f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }

    DisposableEffect(path) {
        val activeKey = if (!isContentUri) ActiveFileTracker.acquire(path) else null
        onDispose {
            activeKey?.let { ActiveFileTracker.release(it) }
            val holder = rendererHolder
            rendererHolder = null
            pageCache.evictAll()
            thumbCache.evictAll()
            if (holder != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    renderMutex.withLock {
                        runCatching { holder.second.close() }
                        runCatching { holder.first.close() }
                    }
                }
            }
        }
    }

    LaunchedEffect(path) {
        isOpening = true
        errorResId = null
        pageCount = 0
        var uncommittedPair: Pair<ParcelFileDescriptor, PdfRenderer>? = null
        try {
            val openResult = withContext(Dispatchers.IO) {
                runCatching {
                    val pfd = if (isContentUri) {
                        context.contentResolver.openFileDescriptor(Uri.parse(path), "r")
                    } else {
                        val file = File(path)
                        if (!file.exists() || !file.isFile) return@runCatching Result.failure(NoSuchElementException())
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    } ?: return@runCatching Result.failure(NoSuchElementException())

                    try {
                        val renderer = PdfRenderer(pfd)
                        Result.success(pfd to renderer)
                    } catch (t: Throwable) {
                        runCatching { pfd.close() }
                        Result.failure(t)
                    }
                }.getOrElse { Result.failure(it) }
            }

            openResult.onSuccess { pair ->
                uncommittedPair = pair
                val count = pair.second.pageCount
                if (count <= 0) {
                    runCatching { pair.second.close() }
                    runCatching { pair.first.close() }
                    uncommittedPair = null
                    errorResId = R.string.pdf_empty_error
                } else {
                    val clamped = currentPage.coerceIn(0, count - 1)
                    currentPage = clamped
                    rendererHolder = pair
                    uncommittedPair = null
                    pageCount = count
                }
            }.onFailure { err ->
                errorResId = when (err) {
                    is SecurityException -> R.string.pdf_protected_error
                    else -> R.string.pdf_corrupted_error
                }
            }
        } catch (ce: CancellationException) {
            uncommittedPair?.let {
                runCatching { it.second.close() }
                runCatching { it.first.close() }
            }
            throw ce
        } finally {
            isOpening = false
        }
    }

    // Scroll to initial/restored page only AFTER isOpening is false and HorizontalPager is composed
    LaunchedEffect(rendererHolder, pageCount, isOpening) {
        if (!isOpening && rendererHolder != null && pageCount > 0) {
            val target = currentPage.coerceIn(0, pageCount - 1)
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }
    }

    val backdrop = when (readingFilter) {
        PdfReadingFilter.NIGHT -> Color(0xFF0E0E10)
        PdfReadingFilter.SEPIA -> Color(0xFF2B241B)
        PdfReadingFilter.ORIGINAL -> if (ext.isAmoledDark) Color.Black else MaterialTheme.colorScheme.background
    }

    val useLightChrome = readingFilter == PdfReadingFilter.ORIGINAL && !ext.isAmoledDark
    val chromeBg = if (useLightChrome) ext.cardSurface.copy(alpha = 0.94f) else Color(0xFF121316).copy(alpha = 0.84f)
    val chromeBorder = if (useLightChrome) ext.border else Color.White.copy(alpha = 0.14f)
    val chromeContent = if (useLightChrome) MaterialTheme.colorScheme.onSurface else Color.White
    val chromeMuted = if (useLightChrome) ext.mutedText else Color.White.copy(alpha = 0.75f)
    val chromeDisabled = if (useLightChrome) ext.mutedText.copy(alpha = 0.42f) else Color.Gray

    fun jumpToPage(targetIdx: Int) {
        if (pageCount <= 0) return
        val safe = targetIdx.coerceIn(0, pageCount - 1)
        currentPage = safe
        scope.launch { pagerState.scrollToPage(safe) }
    }

    Box(modifier = modifier.fillMaxSize().background(backdrop)) {
        when {
            isOpening -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            errorResId != null -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Text(
                    text = stringResource(errorResId!!),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.size(12.dp))
                TextButton(onClick = { onOpenExternal(path) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_with))
                }
            }
            pageCount > 0 && rendererHolder != null -> {
                val holder = rendererHolder!!
                HorizontalPager(
                    state = pagerState,
                    key = { it },
                    userScrollEnabled = pageCount > 1 && !isCurrentPageZoomed,
                    beyondViewportPageCount = if (isLowRam) 0 else 1,
                    modifier = Modifier.fillMaxSize()
                ) { pageIdx ->
                    var pageBmp by remember(holder, pageIdx) { mutableStateOf(pageCache.get(pageIdx)) }
                    var pageScale by remember(path, pageIdx) { mutableFloatStateOf(1f) }
                    var pageOffsetX by remember(path, pageIdx) { mutableFloatStateOf(0f) }
                    var pageOffsetY by remember(path, pageIdx) { mutableFloatStateOf(0f) }

                    LaunchedEffect(pagerState.currentPage) {
                        if (pagerState.currentPage != pageIdx && pageScale != 1f) {
                            pageScale = 1f
                            pageOffsetX = 0f
                            pageOffsetY = 0f
                        }
                    }

                    LaunchedEffect(holder, pageIdx) {
                        if (pageBmp != null) return@LaunchedEffect
                        val rendered = withContext(Dispatchers.IO) {
                            renderMutex.withLock {
                                coroutineContext.ensureActive()
                                pageCache.get(pageIdx)?.let { return@withLock it }
                                try {
                                    holder.second.openPage(pageIdx).use { page ->
                                        val ratio = page.width.toFloat() / page.height.coerceAtLeast(1).toFloat()
                                        val targetW: Int
                                        val targetH: Int
                                        if (page.width >= page.height) {
                                            targetW = (page.width * 2).coerceIn(720, maxRenderDim)
                                            targetH = (targetW / ratio).toInt().coerceAtLeast(1)
                                        } else {
                                            targetH = (page.height * 2).coerceIn(960, maxRenderDim)
                                            targetW = (targetH * ratio).toInt().coerceAtLeast(1)
                                        }
                                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                        bmp.eraseColor(AndroidColor.WHITE)
                                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        bmp
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    null
                                }
                            }
                        }
                        if (rendered != null) {
                            pageCache.put(pageIdx, rendered)
                            pageBmp = rendered
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (pageBmp != null) {
                            val zoomGestureModifier = if (pageScale > 1.02f) {
                                Modifier.pointerInput(path, pageIdx, true) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        val next = (pageScale * zoom).coerceIn(1f, 5f)
                                        pageScale = next
                                        if (pageIdx == pagerState.currentPage) {
                                            isCurrentPageZoomed = next > 1.02f
                                        }
                                        if (next > 1.02f) {
                                            val maxX = ((size.width * (next - 1f)) * 0.5f).coerceAtLeast(0f)
                                            val maxY = ((size.height * (next - 1f)) * 0.5f).coerceAtLeast(0f)
                                            pageOffsetX = (pageOffsetX + pan.x).coerceIn(-maxX, maxX)
                                            pageOffsetY = (pageOffsetY + pan.y).coerceIn(-maxY, maxY)
                                        } else {
                                            pageOffsetX = 0f
                                            pageOffsetY = 0f
                                        }
                                    }
                                }
                            } else {
                                // When unzoomed, only intercept 2-finger pinch so 1-finger swipe turns pages cleanly!
                                Modifier.pointerInput(path, pageIdx, false) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (event.changes.count { it.pressed } >= 2) {
                                                var prevDist = 0f
                                                while (true) {
                                                    val ev = awaitPointerEvent()
                                                    val pressed = ev.changes.filter { it.pressed }
                                                    if (pressed.size < 2) break
                                                    val dx = pressed[0].position.x - pressed[1].position.x
                                                    val dy = pressed[0].position.y - pressed[1].position.y
                                                    val dist = kotlin.math.hypot(dx, dy)
                                                    if (prevDist > 0f && dist > 0f) {
                                                        val zoom = dist / prevDist
                                                        val next = (pageScale * zoom).coerceIn(1f, 5f)
                                                        pageScale = next
                                                        if (pageIdx == pagerState.currentPage) {
                                                            isCurrentPageZoomed = next > 1.02f
                                                        }
                                                    }
                                                    prevDist = dist
                                                    pressed.forEach { it.consume() }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Image(
                                bitmap = pageBmp!!.asImageBitmap(),
                                contentDescription = stringResource(R.string.pdf_page_indicator, pageIdx + 1, pageCount),
                                contentScale = ContentScale.Fit,
                                colorFilter = activeColorFilter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        vertical = if (chromeVisible) 68.dp else 8.dp,
                                        horizontal = 8.dp
                                    )
                                    .pointerInput(path, pageIdx) {
                                        detectTapGestures(
                                            onTap = { chromeVisible = !chromeVisible },
                                            onDoubleTap = {
                                                if (pageScale > 1.2f) {
                                                    pageScale = 1f
                                                    pageOffsetX = 0f
                                                    pageOffsetY = 0f
                                                    if (pageIdx == pagerState.currentPage) isCurrentPageZoomed = false
                                                } else {
                                                    pageScale = 2.4f
                                                    if (pageIdx == pagerState.currentPage) isCurrentPageZoomed = true
                                                }
                                            }
                                        )
                                    }
                                    .then(zoomGestureModifier)
                                    .graphicsLayer(
                                        scaleX = pageScale,
                                        scaleY = pageScale,
                                        translationX = pageOffsetX,
                                        translationY = pageOffsetY
                                    )
                            )
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
            else -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }

        if (chromeVisible) {
            // Top floating pill bar (theme-harmonized across Paper, Light, AMOLED, Night & Sepia)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(TodFilesRadius.Pill)
                    .background(chromeBg)
                    .border(1.dp, chromeBorder, TodFilesRadius.Pill)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .align(Alignment.TopCenter)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = chromeContent)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(displayName, color = chromeContent, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (pageCount > 0) {
                        val modeLabel = when (readingFilter) {
                            PdfReadingFilter.ORIGINAL -> ""
                            PdfReadingFilter.NIGHT -> " · ${stringResource(R.string.pdf_mode_night)}"
                            PdfReadingFilter.SEPIA -> " · ${stringResource(R.string.pdf_mode_sepia)}"
                        }
                        Text(
                            stringResource(R.string.pdf_page_indicator, currentPage + 1, pageCount) + modeLabel,
                            color = chromeMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (pageCount > 0 && errorResId == null) {
                    IconButton(onClick = {
                        readingFilterOrdinal = (readingFilterOrdinal + 1) % PdfReadingFilter.entries.size
                    }) {
                        Icon(
                            imageVector = when (readingFilter) {
                                PdfReadingFilter.ORIGINAL -> Icons.Filled.LightMode
                                PdfReadingFilter.NIGHT -> Icons.Filled.DarkMode
                                PdfReadingFilter.SEPIA -> Icons.Filled.Palette
                            },
                            contentDescription = stringResource(R.string.pdf_reading_mode_toggle),
                            tint = if (readingFilter != PdfReadingFilter.ORIGINAL) TodFilesColors.FolderAmber else chromeContent
                        )
                    }
                    val isMarked = currentPage in bookmarks
                    IconButton(onClick = { onToggleBookmark(currentPage) }) {
                        Icon(
                            imageVector = if (isMarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            contentDescription = stringResource(R.string.reader_bookmark_toggle),
                            tint = if (isMarked) TodFilesColors.FolderAmber else chromeContent
                        )
                    }
                    IconButton(onClick = { showThumbs = !showThumbs }) {
                        Icon(
                            imageVector = Icons.Filled.GridView,
                            contentDescription = stringResource(R.string.pdf_thumbnails_toggle),
                            tint = if (showThumbs) MaterialTheme.colorScheme.primary else chromeContent
                        )
                    }
                    IconButton(onClick = { showSearchDialog = true }) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(R.string.action_search),
                            tint = chromeContent
                        )
                    }
                }
                if (!isContentUri) {
                    IconButton(onClick = { onShare(path) }) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share), tint = chromeContent)
                    }
                }
                IconButton(onClick = { onOpenExternal(path) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.action_open_with), tint = chromeContent)
                }
            }

            if (showThumbs && pageCount > 1 && errorResId == null) {
                val holder = rendererHolder
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 78.dp)
                        .fillMaxWidth()
                        .background(chromeBg)
                ) {
                    items((0 until pageCount).toList(), key = { it }) { pageIdx ->
                        var thumb by remember(holder, pageIdx) { mutableStateOf(thumbCache.get(pageIdx)) }
                        LaunchedEffect(holder, pageIdx) {
                            if (thumb == null && holder != null) {
                                val bmp = withContext(Dispatchers.IO) {
                                    renderMutex.withLock {
                                        runCatching {
                                            holder.second.openPage(pageIdx).use { p ->
                                                val w = 96
                                                val h = ((p.height.toFloat() / p.width.coerceAtLeast(1)) * w).toInt().coerceIn(64, 150)
                                                Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565).also { out ->
                                                    out.eraseColor(AndroidColor.WHITE)
                                                    p.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                                }
                                            }
                                        }.getOrNull()
                                    }
                                }
                                if (bmp != null) {
                                    thumbCache.put(pageIdx, bmp)
                                    thumb = bmp
                                }
                            }
                        }
                        val selected = pageIdx == currentPage
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else chromeBorder,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable { jumpToPage(pageIdx) }
                                .padding(3.dp)
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb!!.asImageBitmap(),
                                    contentDescription = "${pageIdx + 1}",
                                    colorFilter = activeColorFilter,
                                    modifier = Modifier.width(52.dp).height(70.dp),
                                    contentScale = ContentScale.Fit
                                )
                            } else {
                                Box(modifier = Modifier.width(52.dp).height(70.dp).background(Color.DarkGray))
                            }
                            Text(
                                text = if (pageIdx in bookmarks) "★ ${pageIdx + 1}" else "${pageIdx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = chromeContent
                            )
                        }
                    }
                }
            }

            if (pageCount > 1 && errorResId == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp)
                        .clip(TodFilesRadius.Pill)
                        .background(chromeBg)
                        .border(1.dp, chromeBorder, TodFilesRadius.Pill)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        enabled = currentPage > 0,
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage((currentPage - 1).coerceAtLeast(0)) }
                        }
                    ) {
                        Icon(
                            Icons.Filled.ChevronLeft,
                            contentDescription = stringResource(R.string.cd_previous),
                            tint = if (currentPage > 0) chromeContent else chromeDisabled
                        )
                    }
                    Text(
                        text = "${currentPage + 1} / $pageCount",
                        color = chromeContent,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .clip(TodFilesRadius.Pill)
                            .clickable { showJumpDialog = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                    IconButton(
                        enabled = currentPage < pageCount - 1,
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage((currentPage + 1).coerceAtMost(pageCount - 1)) }
                        }
                    ) {
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = stringResource(R.string.cd_next),
                            tint = if (currentPage < pageCount - 1) chromeContent else chromeDisabled
                        )
                    }
                }
            }
        }
    }

    if (showJumpDialog && pageCount > 1) {
        var input by remember { mutableStateOf("${currentPage + 1}") }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.pdf_go_to_page)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { value -> input = value.filter { it.isDigit() } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text("1 – $pageCount") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = input.toIntOrNull()
                    if (target != null) {
                        jumpToPage(target - 1)
                    }
                    showJumpDialog = false
                }) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showSearchDialog) {
        var query by remember { mutableStateOf("") }
        var isSearchingPdf by remember { mutableStateOf(false) }
        var extractedPageText by remember { mutableStateOf<String?>(null) }
        val api35Supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_search)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!api35Supported) {
                        Text(
                            text = stringResource(R.string.pdf_search_api35_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.mutedText
                        )
                    } else {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            label = { Text(stringResource(R.string.pdf_search_hint)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isSearchingPdf) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                        searchMessage?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                        }
                        if (searchResults.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(searchResults) { pg ->
                                    TextButton(onClick = {
                                        jumpToPage(pg)
                                        showSearchDialog = false
                                    }) {
                                        Text("${pg + 1}")
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !isSearchingPdf && rendererHolder != null,
                                onClick = {
                                    val holder = rendererHolder ?: return@TextButton
                                    isSearchingPdf = true
                                    scope.launch {
                                        val txt = withContext(Dispatchers.IO) {
                                            renderMutex.withLock {
                                                PdfApi35TextHelper.extractPageText(holder.second, currentPage)
                                            }
                                        }
                                        extractedPageText = txt.ifBlank { resources.getString(R.string.pdf_page_text_empty) }
                                        isSearchingPdf = false
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.pdf_extract_page_text, currentPage + 1))
                            }
                            if (!extractedPageText.isNullOrBlank()) {
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = {
                                    copyToClipboard(context, displayName, extractedPageText!!)
                                }) {
                                    Text(stringResource(R.string.action_copy))
                                }
                            }
                        }
                        extractedPageText?.let { pageTxt ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp)
                            ) {
                                Text(pageTxt, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (api35Supported) {
                    TextButton(
                        enabled = query.isNotBlank() && rendererHolder != null && !isSearchingPdf,
                        onClick = {
                            val holder = rendererHolder ?: return@TextButton
                            val needle = query.trim()
                            isSearchingPdf = true
                            scope.launch {
                                val matches = withContext(Dispatchers.IO) {
                                    renderMutex.withLock {
                                        buildList {
                                            for (i in 0 until pageCount) {
                                                coroutineContext.ensureActive()
                                                if (PdfApi35TextHelper.pageContainsText(holder.second, i, needle)) {
                                                    add(i)
                                                }
                                            }
                                        }
                                    }
                                }
                                searchResults = matches
                                searchMessage = if (matches.isEmpty()) {
                                    resources.getString(R.string.pdf_search_no_results)
                                } else {
                                    resources.getQuantityString(R.plurals.pdf_search_matches, matches.size, matches.size)
                                }
                                isSearchingPdf = false
                            }
                        }
                    ) { Text(stringResource(R.string.action_search)) }
                } else {
                    TextButton(onClick = { showSearchDialog = false }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            },
            dismissButton = {
                if (api35Supported) {
                    TextButton(onClick = { showSearchDialog = false }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        )
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private object PdfApi35TextHelper {
    fun pageContainsText(renderer: PdfRenderer, pageIndex: Int, query: String): Boolean =
        runCatching {
            renderer.openPage(pageIndex).use { page ->
                page.searchText(query).isNotEmpty()
            }
        }.getOrDefault(false)

    fun extractPageText(renderer: PdfRenderer, pageIndex: Int): String =
        runCatching {
            renderer.openPage(pageIndex).use { page ->
                page.textContents.joinToString("\n") { it.text }.trim()
            }
        }.getOrDefault("")
}
