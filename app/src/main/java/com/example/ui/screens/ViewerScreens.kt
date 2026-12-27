package com.example.ui.screens

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.AudioDspProfile
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.AudioDspScope
import com.example.core.fs.CustomAudioPreset
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.RepeatMode
import com.example.core.fs.SleepTimerMode
import com.example.ui.components.AudioDspDialog
import com.example.ui.components.SleepTimerDialog
import com.example.data.ExternalUriResolver
import com.example.data.FileOpErrorMapper
import com.example.data.MediaThumbnailLoader
import com.example.service.AudioPlaybackState
import com.example.ui.components.EncoreEqualizerBars
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.components.extractVibrantAccent
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.example.core.fs.AudioPitchMath
import com.example.ui.components.AudioLyricsView
import com.example.ui.components.AudioMetadataDialog
import com.example.ui.components.AudioSpeedPitchDialog
import com.example.ui.components.AudioTechInfoDialog
import com.example.ui.components.AudioVinylPlaceholder
import com.example.ui.components.TextInputDialog
import com.example.ui.theme.paperSurface
import kotlinx.coroutines.delay
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.core.fs.ArchiveFormat
import com.example.core.fs.BoundedUndoStack
import com.example.core.fs.ConflictAction
import com.example.core.fs.FileSnapshot
import com.example.core.fs.LineEnding
import com.example.core.fs.SortOrder
import android.graphics.Paint as AndroidPaint
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.content.res.ResourcesCompat
import com.example.core.fs.MarkdownDocumentParser
import com.example.core.fs.SyntaxLanguage
import com.example.core.fs.SyntaxTokenKind
import com.example.core.fs.TextCodecHelper
import com.example.core.fs.TextDocumentLoadResult
import com.example.core.fs.TextEncodingOption
import com.example.core.fs.ZipBrowserHelper
import com.example.core.fs.ZipSortField
import com.example.core.fs.StorageVolumeInfo
import com.example.data.ExternalModificationException
import com.example.data.LargeTextChunk
import com.example.data.SparseLineEntry
import com.example.ui.components.ArchiveExtractDestinationDialog
import com.example.ui.components.PickerMode
import com.example.ui.components.StructuredDocumentView
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import com.example.viewmodel.BrowserUiState
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun ArchiveViewerScreen(
    archivePath: String,
    uiState: BrowserUiState,
    onBack: () -> Unit,
    onExtract: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onExtractTo: (destinationDir: File, selectedPaths: Set<String>, conflictAction: ConflictAction) -> Unit = { dest, _, _ ->
        val parent = File(archivePath).parentFile
        onExtract(parent != null && dest.absolutePath != parent.absolutePath)
    },
    onOpenEntry: (String) -> Unit = {},
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList()
) {
    val ext = LocalTodFilesColors.current
    val archiveFile = remember(archivePath) { File(archivePath) }
    val format = uiState.archiveFormat
    var currentFolder by remember(archivePath) { mutableStateOf("") }
    var searchOpen by remember(archivePath) { mutableStateOf(false) }
    var searchQuery by remember(archivePath) { mutableStateOf("") }
    var sortField by remember { mutableStateOf(ZipSortField.NAME) }
    var sortOrder by remember { mutableStateOf(SortOrder.ASC) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var selectedEntries by remember(archivePath) { mutableStateOf<Set<String>>(emptySet()) }
    var showExtractDialog by remember { mutableStateOf(false) }

    DisposableEffect(archivePath) {
        val key = ActiveFileTracker.acquire(archivePath)
        onDispose { ActiveFileTracker.release(key) }
    }

    BackHandler(enabled = selectedEntries.isNotEmpty() || currentFolder.isNotEmpty() || searchOpen) {
        when {
            selectedEntries.isNotEmpty() -> selectedEntries = emptySet()
            searchOpen -> { searchOpen = false; searchQuery = "" }
            currentFolder.isNotEmpty() -> currentFolder = ZipBrowserHelper.parentFolder(currentFolder)
        }
    }

    val nodes = remember(uiState.archiveEntries, currentFolder, searchQuery, sortField, sortOrder) {
        ZipBrowserHelper.listVirtualFolder(uiState.archiveEntries, currentFolder, searchQuery, sortField, sortOrder)
    }
    val breadcrumbs = remember(currentFolder) { ZipBrowserHelper.breadcrumbs(currentFolder) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = {
                if (selectedEntries.isNotEmpty()) selectedEntries = emptySet()
                else if (currentFolder.isNotEmpty()) currentFolder = ZipBrowserHelper.parentFolder(currentFolder)
                else onBack()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(archiveFile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = buildString {
                    if (format != ArchiveFormat.UNKNOWN) append(format.displayLabel).append(" · ")
                    if (format.canList) {
                        append(pluralStringResource(R.plurals.entry_count, uiState.archiveEntries.size, uiState.archiveEntries.size))
                    } else {
                        append(FileTypeClassifier.formatBytes(archiveFile.length()))
                    }
                }
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
            }
            if (format.canList) {
                IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = "" }) {
                    Icon(if (searchOpen) Icons.Filled.Close else Icons.Filled.Search, contentDescription = stringResource(R.string.editor_find))
                }
                Box {
                    IconButton(onClick = { sortMenuExpanded = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                    }
                    DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                        listOf(
                            ZipSortField.NAME to R.string.sort_name,
                            ZipSortField.SIZE to R.string.sort_size,
                            ZipSortField.COMPRESSED_SIZE to R.string.archive_sort_compressed,
                            ZipSortField.DATE to R.string.sort_date,
                            ZipSortField.RATIO to R.string.archive_sort_ratio
                        ).forEach { (field, labelRes) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(labelRes) + if (sortField == field) (if (sortOrder == SortOrder.ASC) " ↑" else " ↓") else ""
                                    )
                                },
                                onClick = {
                                    if (sortField == field) sortOrder = if (sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
                                    else { sortField = field; sortOrder = SortOrder.ASC }
                                    sortMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        if (searchOpen && format.canList) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.archive_search_hint)) },
                singleLine = true,
                shape = TodFilesRadius.Pill,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        if (format.canList && !searchOpen) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "/",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (breadcrumbs.isEmpty()) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (breadcrumbs.isEmpty()) TodFilesColors.SettingsTeal else ext.mutedText,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { currentFolder = "" }.padding(horizontal = 6.dp, vertical = 4.dp)
                )
                breadcrumbs.forEachIndexed { idx, (label, full) ->
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(16.dp))
                    val isLast = idx == breadcrumbs.lastIndex
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal),
                        color = if (isLast) TodFilesColors.SettingsTeal else ext.mutedText,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { currentFolder = full }.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        if (format.canExtract) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(12.dp)
            ) {
                Button(
                    onClick = { showExtractDialog = true },
                    shape = TodFilesRadius.Pill,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (selectedEntries.isNotEmpty()) stringResource(R.string.archive_extract_selected, selectedEntries.size)
                        else stringResource(R.string.archive_extract_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (format.canList && selectedEntries.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { selectedEntries = emptySet() },
                        shape = TodFilesRadius.Pill
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                } else {
                    OutlinedButton(
                        onClick = { onExtract(true) },
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.action_extract_folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                uiState.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                uiState.archiveError != null -> Text(uiState.archiveError, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                !format.canExtract && format != ArchiveFormat.UNKNOWN -> Text(
                    text = stringResource(R.string.archive_unsupported_format, format.displayLabel),
                    color = TodFilesColors.FolderAmber,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                format == ArchiveFormat.GZIP -> Text(
                    text = stringResource(R.string.archive_gzip_notice),
                    color = ext.mutedText,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                nodes.isEmpty() -> Text(stringResource(R.string.archive_empty), color = ext.mutedText, modifier = Modifier.align(Alignment.Center))
                else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(nodes, key = { it.fullPath }) { node ->
                        val isSelected = node.fullPath in selectedEntries
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable {
                                    if (selectedEntries.isNotEmpty()) {
                                        selectedEntries = if (isSelected) selectedEntries - node.fullPath else selectedEntries + node.fullPath
                                    } else if (node.isDirectory) {
                                        currentFolder = node.fullPath.trimEnd('/')
                                    } else {
                                        onOpenEntry(node.fullPath)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            HyperOsSquircleBadge(
                                icon = if (node.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                color = if (node.isDirectory) TodFilesColors.FolderAmber else TodFilesColors.CategoryArchives,
                                contentDescription = null,
                                size = 40.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(node.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val metaText = buildString {
                                    if (!node.isDirectory) {
                                        if (node.extension.isNotEmpty()) append(node.extension.uppercase()).append(" · ")
                                        append(FileTypeClassifier.formatBytes(node.size))
                                        append(" → ")
                                        append(FileTypeClassifier.formatBytes(node.compressedSize))
                                        if (node.size > 0L) append(" (").append(node.compressionRatioPercent).append("%)")
                                    } else if (node.size > 0L) {
                                        append(FileTypeClassifier.formatBytes(node.size))
                                    }
                                    if (node.lastModified > 0L) {
                                        if (isNotEmpty()) append(" · ")
                                        append(FileTypeClassifier.formatDate(node.lastModified))
                                    }
                                }
                                if (metaText.isNotEmpty()) {
                                    Text(metaText, style = MaterialTheme.typography.labelSmall, color = ext.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(
                                onClick = {
                                    selectedEntries = if (isSelected) selectedEntries - node.fullPath else selectedEntries + node.fullPath
                                }
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                                    contentDescription = stringResource(if (isSelected) R.string.cd_selected else R.string.cd_not_selected),
                                    tint = if (isSelected) TodFilesColors.SettingsTeal else ext.mutedText,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExtractDialog) {
        ArchiveExtractDestinationDialog(
            defaultParentDir = archiveFile.parent ?: archiveFile.absolutePath,
            subfolderName = archiveFile.nameWithoutExtension
                .removeSuffix(".tar")
                .ifBlank { "extracted" },
            selectedCount = selectedEntries.size,
            volumes = uiState.volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            onDismiss = { showExtractDialog = false },
            onConfirm = { dest, conflict ->
                showExtractDialog = false
                val picked = selectedEntries
                selectedEntries = emptySet()
                onExtractTo(dest, picked, conflict)
            }
        )
    }
}

@Composable
fun ImageViewerScreen(
    paths: List<String>,
    initialIndex: Int,
    onBack: () -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenExternal: (String) -> Unit = {},
    onSaveRotation: (String, Int) -> Unit = { _, _ -> },
    onDeleteImage: ((String) -> Unit)? = null,
    slideshowIntervalSec: Int = 4,
    slideshowShuffle: Boolean = false,
    slideshowRepeat: Boolean = true
) {
    if (paths.isEmpty()) return
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, paths.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { paths.size })
    val isLowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var isSlideshowPlaying by remember { mutableStateOf(false) }
    var visualRotationDeg by remember(pagerState.currentPage) { mutableIntStateOf(0) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var confirmDeleteCurrent by remember { mutableStateOf(false) }
    var infoDimensions by remember { mutableStateOf<String?>(null) }

    val currentIndex = pagerState.currentPage.coerceIn(0, paths.lastIndex)
    val currentPath = paths[currentIndex]
    val currentSource = remember(currentPath) { ImageFormatSniffer.classifySource(currentPath) }
    val isContentUri = currentSource.isContentUri
    val isTempComicPage = remember(currentPath) { currentPath.contains("/cbz_view/") }
    val canMutateLocalImage = !isContentUri && !isTempComicPage
    val fallbackDisplayName = remember(currentSource) {
        if (currentSource.isContentUri) {
            Uri.parse(currentSource.normalizedSource).lastPathSegment?.substringAfterLast('/') ?: currentPath
        } else {
            File(currentSource.localFilePath ?: currentPath).name
        }
    }
    var displayName by remember(currentPath) { mutableStateOf(fallbackDisplayName) }
    LaunchedEffect(currentPath) {
        if (currentSource.isContentUri) {
            val resolved = withContext(Dispatchers.IO) {
                ExternalUriResolver.queryMeta(context, Uri.parse(currentSource.normalizedSource), null).displayName
            }
            if (resolved.isNotBlank()) displayName = resolved
        } else {
            displayName = fallbackDisplayName
        }
    }

    LaunchedEffect(currentIndex) {
        isCurrentPageZoomed = false
    }

    // Stop slideshow automatically when screen pauses or disposes (energy discipline)
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE ||
                event == androidx.lifecycle.Lifecycle.Event.ON_STOP
            ) {
                isSlideshowPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            isSlideshowPlaying = false
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isSlideshowPlaying, paths.size, slideshowIntervalSec, slideshowShuffle, slideshowRepeat) {
        if (!isSlideshowPlaying || paths.size <= 1) return@LaunchedEffect
        val delayMs = slideshowIntervalSec.coerceIn(2, 15) * 1000L
        while (isSlideshowPlaying) {
            kotlinx.coroutines.delay(delayMs)
            if (!isSlideshowPlaying) break
            val cur = pagerState.currentPage
            val next = if (slideshowShuffle) {
                val candidates = paths.indices.filter { it != cur }
                if (candidates.isEmpty()) cur else candidates.random()
            } else if (cur < paths.lastIndex) {
                cur + 1
            } else if (slideshowRepeat) {
                0
            } else {
                isSlideshowPlaying = false
                break
            }
            pagerState.animateScrollToPage(next)
        }
    }

    var chromeVisible by remember { mutableStateOf(true) }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            key = { idx -> "${idx}:${reloadNonce}:${paths[idx]}" },
            userScrollEnabled = paths.size > 1 && !isCurrentPageZoomed,
            beyondViewportPageCount = if (isLowRam) 0 else 1,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val pagePath = paths[pageIdx]
            val pageSource = remember(pagePath) { ImageFormatSniffer.classifySource(pagePath) }
            val pageName = remember(pageSource, displayName, pageIdx, currentIndex) {
                if (pageIdx == currentIndex) displayName
                else if (pageSource.isContentUri) {
                    Uri.parse(pageSource.normalizedSource).lastPathSegment?.substringAfterLast('/') ?: pagePath
                } else {
                    File(pageSource.localFilePath ?: pagePath).name
                }
            }
            HighResImagePage(
                path = pagePath,
                displayName = pageName,
                isCurrentPage = pageIdx == pagerState.currentPage,
                onZoomStateChanged = { zoomed ->
                    if (pageIdx == pagerState.currentPage) {
                        isCurrentPageZoomed = zoomed
                    }
                },
                onOpenExternal = onOpenExternal,
                onSingleTap = { chromeVisible = !chromeVisible },
                onSwipeDismiss = onBack,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (pageIdx == pagerState.currentPage) {
                            rotationZ = visualRotationDeg.toFloat()
                        }
                    }
            )
        }

        if (chromeVisible) {
            // Spotify Encore style floating pill top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(TodFilesRadius.Pill)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.Pill)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .align(Alignment.TopCenter)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(displayName, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (paths.size > 1) {
                        Text("${currentIndex + 1} / ${paths.size}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = { visualRotationDeg = (visualRotationDeg + 90) % 360 }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                        contentDescription = stringResource(R.string.image_rotate_visual),
                        tint = if (visualRotationDeg != 0) TodFilesColors.SettingsTeal else Color.White
                    )
                }
                if (canMutateLocalImage && visualRotationDeg != 0) {
                    IconButton(onClick = {
                        val deg = visualRotationDeg
                        visualRotationDeg = 0
                        onSaveRotation(currentSource.localFilePath ?: currentPath, deg)
                        reloadNonce++
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = stringResource(R.string.image_save_rotation),
                            tint = TodFilesColors.FolderAmber
                        )
                    }
                }
                IconButton(onClick = {
                    showInfoDialog = true
                    scope.launch {
                        infoDimensions = withContext(Dispatchers.IO) {
                            runCatching {
                                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                if (currentSource.isContentUri) {
                                    context.contentResolver.openInputStream(Uri.parse(currentSource.normalizedSource))?.use {
                                        android.graphics.BitmapFactory.decodeStream(it, null, opts)
                                    }
                                } else {
                                    android.graphics.BitmapFactory.decodeFile(currentSource.localFilePath ?: currentPath, opts)
                                }
                                if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight} px" else null
                            }.getOrNull()
                        }
                    }
                }) {
                    Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.action_properties), tint = Color.White)
                }
                if (canMutateLocalImage && onDeleteImage != null) {
                    IconButton(onClick = { confirmDeleteCurrent = true }) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = Color.White
                        )
                    }
                }
                if (!isTempComicPage) {
                    IconButton(onClick = { onOpenExternal(currentPath) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.action_open_with), tint = Color.White)
                    }
                }
                if (!isContentUri && !isTempComicPage) {
                    IconButton(onClick = { onShare(currentPath) }) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share), tint = Color.White)
                    }
                }
            }

            if (paths.size > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 22.dp)
                        .clip(TodFilesRadius.Pill)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.Pill)
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        enabled = currentIndex > 0,
                        onClick = { scope.launch { pagerState.animateScrollToPage((currentIndex - 1).coerceAtLeast(0)) } }
                    ) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(R.string.cd_previous), tint = if (currentIndex > 0) Color.White else Color.Gray, modifier = Modifier.size(30.dp))
                    }
                    IconButton(onClick = { isSlideshowPlaying = !isSlideshowPlaying }) {
                        Icon(
                            imageVector = if (isSlideshowPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.slideshow_toggle),
                            tint = if (isSlideshowPlaying) TodFilesColors.SettingsTeal else Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    IconButton(
                        enabled = currentIndex < paths.lastIndex,
                        onClick = { scope.launch { pagerState.animateScrollToPage((currentIndex + 1).coerceAtMost(paths.lastIndex)) } }
                    ) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(R.string.cd_next), tint = if (currentIndex < paths.lastIndex) Color.White else Color.Gray, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
    }

    if (confirmDeleteCurrent && onDeleteImage != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteCurrent = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(displayName) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteCurrent = false
                    onDeleteImage(currentSource.localFilePath ?: currentPath)
                }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteCurrent = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showInfoDialog) {
        val localFile = remember(currentSource) {
            if (currentSource.isContentUri) null else File(currentSource.localFilePath ?: currentPath)
        }
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_properties)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(displayName, style = MaterialTheme.typography.titleSmall)
                    infoDimensions?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    if (localFile != null && localFile.exists()) {
                        Text(
                            FileTypeClassifier.formatBytes(localFile.length()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        currentPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalTodFilesColors.current.mutedText,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (visualRotationDeg != 0) {
                        Text(
                            stringResource(R.string.image_rotation_temp_note, visualRotationDeg),
                            style = MaterialTheme.typography.labelSmall,
                            color = TodFilesColors.FolderAmber
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}

/**
 * Spotify Encore-inspired full-screen Audio Player with dynamic offline
 * album-art accent glow on pure AMOLED black, bold Plus Jakarta Sans typography,
 * animated equalizer bars, and expressive pill Play/Pause button.
 */
@Composable
fun AudioPlayerScreen(
    audio: AudioPlaybackState,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onPlayQueueItem: (Int) -> Unit,
    onRegisterProgressConsumer: () -> Unit,
    onUnregisterProgressConsumer: () -> Unit,
    modifier: Modifier = Modifier,
    efficiencyMode: MediaEfficiencyMode = MediaEfficiencyMode.ORIGINAL,
    musicDspProfile: AudioDspProfile = AudioDspProfile(enabled = false),
    dspStatus: AudioDspRuntimeStatus = AudioDspRuntimeStatus(),
    customMusicPresets: List<CustomAudioPreset> = emptyList(),
    onChangeEfficiencyMode: (MediaEfficiencyMode) -> Unit = {},
    onSaveMusicDspProfile: (AudioDspProfile) -> Unit = {},
    onResetMusicDspProfile: () -> Unit = {},
    onSaveCustomMusicPreset: (String, AudioDspProfile) -> Unit = { _, _ -> },
    onRenameCustomMusicPreset: (String, String) -> Unit = { _, _ -> },
    onDeleteCustomMusicPreset: (String) -> Unit = {},
    onSetSleepTimer: (SleepTimerMode, Int) -> Unit = { _, _ -> },
    onCancelSleepTimer: () -> Unit = {},
    onNotify: (String) -> Unit = {},
    showRemainingTime: Boolean = false,
    favoriteAudioPaths: Set<String> = emptySet(),
    useBinaryUnits: Boolean = true,
    onToggleRemainingTime: (Boolean) -> Unit = {},
    onSelectSpeedAndPitch: (Float, Float) -> Unit = { spd, _ -> onSelectSpeed(spd) },
    onSetAbLoop: (Long?, Long?, Boolean) -> Unit = { _, _, _ -> },
    onClearAbLoop: () -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveQueueItem: (Int) -> Unit = {},
    onClearQueue: () -> Unit = {},
    onToggleFavorite: (String) -> Unit = {},
    onSaveQueueAsPlaylist: (String) -> Unit = {},
    onShowInFolder: (String) -> Unit = {},
    onShareTrack: (String) -> Unit = {},
    onAudioTagsSaved: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val audioGen by MediaThumbnailLoader.audioGenerationFlow.collectAsState()
    var artwork by remember(audio.currentPath, audio.artworkKey, audioGen) { mutableStateOf<Bitmap?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showDspDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showTechInfoDialog by remember { mutableStateOf(false) }
    var showMetadataDialog by remember { mutableStateOf(false) }
    var showSavePlaylistDialog by remember { mutableStateOf(false) }
    var seekHudText by remember { mutableStateOf<String?>(null) }
    var seekHudToken by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    val currentPath = audio.currentPath
    val isFavorite = currentPath != null && currentPath in favoriteAudioPaths

    DisposableEffect(Unit) {
        onRegisterProgressConsumer()
        onDispose { onUnregisterProgressConsumer() }
    }

    LaunchedEffect(seekHudToken) {
        if (seekHudToken > 0) {
            delay(750L)
            seekHudText = null
        }
    }

    LaunchedEffect(audio.currentPath, audio.artworkKey, audioGen) {
        val targetPath = audio.currentPath
        val targetKey = audio.artworkKey
        val bytes = audio.artworkBytes
        val loaded = if (bytes != null && bytes.isNotEmpty()) {
            MediaThumbnailLoader.decodeArtworkBytes(bytes, targetKey ?: targetPath, reqSizePx = 512)
        } else null
        val resolved = loaded ?: targetPath?.let { MediaThumbnailLoader.loadAudioArtwork(it, context, reqSizePx = 512) }
        if (audio.currentPath == targetPath && audio.artworkKey == targetKey) {
            artwork = resolved
        }
    }

    val fallbackAccent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.EncoreTeal
    val rawAccent = remember(artwork, fallbackAccent) { extractVibrantAccent(artwork, fallbackAccent) }
    val accent by animateColorAsState(
        targetValue = rawAccent,
        animationSpec = TodFilesMotion.expressiveSpring(),
        label = "encoreAccent"
    )
    val onAccent = if (accent.luminance() > 0.42f) Color(0xFF14110E) else Color(0xFFFFFDF8)
    val baseBg = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .paperSurface()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to accent.copy(alpha = if (ext.isPaperTheme) 0.14f else if (ext.isAmoledDark) 0.28f else 0.16f),
                        0.55f to if (ext.isPaperTheme) Color.Transparent else baseBg,
                        1.0f to if (ext.isPaperTheme) Color.Transparent else baseBg
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.audio_now_playing).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText
                    )
                    if (audio.isPlaying) {
                        Spacer(Modifier.height(2.dp))
                        EncoreEqualizerBars(color = accent, isPlaying = true, barHeight = 10.dp)
                    }
                }
                IconButton(onClick = { showDspDialog = true }) {
                    Icon(
                        imageVector = Icons.Filled.Equalizer,
                        contentDescription = stringResource(R.string.dsp_title_music),
                        tint = if (dspStatus.effectiveEnabled) accent else MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = { showSleepDialog = true }) {
                    Icon(
                        imageVector = Icons.Filled.Bedtime,
                        contentDescription = stringResource(R.string.sleep_timer_title),
                        tint = if (audio.sleepTimerMode != SleepTimerMode.OFF) accent else MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = { showSpeedDialog = true }) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = stringResource(R.string.audio_speed),
                        tint = if (audio.playbackSpeed != 1.0f || audio.pitchSemitones != 0f) accent else MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = { showQueue = !showQueue }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = stringResource(R.string.audio_queue),
                        tint = if (showQueue) accent else MaterialTheme.colorScheme.onBackground
                    )
                }
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more)
                        )
                    }
                    DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                        if (currentPath != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.audio_favorite_toggle)) },
                                leadingIcon = {
                                    Icon(
                                        if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isFavorite) accent else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = { showMoreMenu = false; onToggleFavorite(currentPath) }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.audio_lyrics_title)) },
                            leadingIcon = { Icon(Icons.Filled.Lyrics, contentDescription = null) },
                            trailingIcon = { if (showLyrics) Text("✓", color = accent) },
                            onClick = {
                                showMoreMenu = false
                                showQueue = false
                                showLyrics = !showLyrics
                            }
                        )
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_ab_set_a)) },
                            onClick = {
                                showMoreMenu = false
                                val a = audio.positionMs
                                val keepB = audio.abPointBMs?.takeIf { it > a + 250L }
                                onSetAbLoop(a, keepB, keepB != null)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_ab_set_b)) },
                            enabled = audio.abPointAMs != null && audio.positionMs > (audio.abPointAMs ?: 0L) + 250L,
                            onClick = {
                                showMoreMenu = false
                                onSetAbLoop(audio.abPointAMs, audio.positionMs, true)
                            }
                        )
                        if (audio.abPointAMs != null || audio.abPointBMs != null || audio.abLoopActive) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.video_ab_clear)) },
                                onClick = { showMoreMenu = false; onClearAbLoop() }
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
                        if (audio.queue.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.audio_save_queue_playlist)) },
                                leadingIcon = { Icon(Icons.Filled.PlaylistAdd, contentDescription = null) },
                                onClick = { showMoreMenu = false; showSavePlaylistDialog = true }
                            )
                        }
                        if (currentPath != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.audio_tags_title)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = { showMoreMenu = false; showMetadataDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.video_tech_info_title)) },
                                leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                                onClick = { showMoreMenu = false; showTechInfoDialog = true }
                            )
                            if (!currentPath.startsWith("content://", ignoreCase = true)) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.audio_show_in_folder)) },
                                    leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                    onClick = { showMoreMenu = false; onShowInFolder(currentPath) }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share)) },
                                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                                onClick = { showMoreMenu = false; onShareTrack(currentPath) }
                            )
                        }
                    }
                }
            }

            if (audio.errorMessage != null) {
                Text(
                    text = audio.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            if (showQueue) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${stringResource(R.string.audio_queue)} (${audio.queue.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (audio.queue.isNotEmpty()) {
                        IconButton(onClick = { showSavePlaylistDialog = true }) {
                            Icon(Icons.Filled.PlaylistAdd, contentDescription = stringResource(R.string.audio_save_queue_playlist))
                        }
                        IconButton(onClick = onClearQueue) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.audio_clear_queue))
                        }
                    }
                }
                val density = LocalDensity.current
                val rowHeightPx = with(density) { 56.dp.toPx() }
                var draggedIndex by remember(audio.queue) { mutableStateOf<Int?>(null) }
                var dragOffsetY by remember(audio.queue) { mutableFloatStateOf(0f) }
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(audio.queue, key = { idx, path -> "$idx:$path" }) { idx, path ->
                        val current = idx == audio.currentIndex
                        val isDragging = draggedIndex == idx
                        QueueTrackRow(
                            path = path,
                            isCurrent = current,
                            isPlaying = audio.isPlaying,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < audio.queue.lastIndex,
                            accent = accent,
                            isDragging = isDragging,
                            dragTranslationY = if (isDragging) dragOffsetY else 0f,
                            onDragStart = {
                                draggedIndex = idx
                                dragOffsetY = 0f
                            },
                            onDragDelta = { deltaY ->
                                dragOffsetY += deltaY
                            },
                            onDragEnd = {
                                val steps = kotlin.math.round(dragOffsetY / rowHeightPx).toInt()
                                val target = (idx + steps).coerceIn(0, audio.queue.lastIndex)
                                draggedIndex = null
                                dragOffsetY = 0f
                                if (target != idx) {
                                    onMoveQueueItem(idx, target)
                                }
                            },
                            onDragCancel = {
                                draggedIndex = null
                                dragOffsetY = 0f
                            },
                            onClick = { onPlayQueueItem(idx) },
                            onMoveUp = { onMoveQueueItem(idx, idx - 1) },
                            onMoveDown = { onMoveQueueItem(idx, idx + 1) },
                            onRemove = { onRemoveQueueItem(idx) }
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    var dragAccum by remember { mutableFloatStateOf(0f) }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .then(
                                if (showLyrics) Modifier.fillMaxWidth().weight(1f, fill = true).padding(vertical = 8.dp)
                                else Modifier.size(256.dp)
                            )
                            .pointerInput(audio.currentPath, showLyrics) {
                                if (!showLyrics) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { dragAccum = 0f },
                                        onDragCancel = { dragAccum = 0f },
                                        onDragEnd = {
                                            if (dragAccum <= -72f) onNext()
                                            else if (dragAccum >= 72f) onPrevious()
                                            dragAccum = 0f
                                        },
                                        onHorizontalDrag = { _, delta -> dragAccum += delta }
                                    )
                                }
                            }
                            .pointerInput(audio.positionMs, audio.durationMs) {
                                detectTapGestures(
                                    onTap = { if (!showLyrics) showLyrics = true },
                                    onDoubleTap = { offset ->
                                        val isRight = offset.x > size.width / 2f
                                        val delta = if (isRight) 10_000L else -10_000L
                                        val target = (audio.positionMs + delta).coerceIn(0L, audio.durationMs.coerceAtLeast(0L))
                                        onSeek(target)
                                        seekHudText = if (isRight) "+10s" else "-10s"
                                        seekHudToken++
                                    }
                                )
                            }
                    ) {
                        if (showLyrics) {
                            AudioLyricsView(
                                trackPath = audio.currentPath,
                                positionMs = audio.positionMs,
                                accentColor = accent,
                                onSeek = onSeek
                            )
                        } else {
                            val artShape = RoundedCornerShape(28.dp)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(artShape)
                                    .border(1.dp, accent.copy(alpha = 0.35f), artShape)
                                    .background(accent.copy(alpha = 0.14f))
                            ) {
                                if (artwork != null) {
                                    Image(
                                        bitmap = artwork!!.asImageBitmap(),
                                        contentDescription = audio.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    AudioVinylPlaceholder(accentColor = accent, size = 180.dp)
                                }
                            }
                        }
                        seekHudText?.let { hud ->
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(hud, style = MaterialTheme.typography.titleMedium, color = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.height(if (showLyrics) 12.dp else 34.dp))
                    Text(
                        text = audio.title.ifBlank { audio.currentPath?.let { audioDisplayTitle(it) }.orEmpty() },
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (audio.album.isNotBlank()) "${audio.artist} · ${audio.album}" else audio.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = ext.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val sliderFrac = if (isScrubbing) {
                scrubFraction
            } else if (audio.durationMs > 0) {
                (audio.positionMs.toFloat() / audio.durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f

            Box(modifier = Modifier.fillMaxWidth()) {
                if (isScrubbing && audio.durationMs > 0L) {
                    val previewMs = (scrubFraction * audio.durationMs).toLong()
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(bottom = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent)
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = FileTypeClassifier.formatDuration(previewMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = onAccent
                        )
                    }
                }
                Slider(
                    value = sliderFrac,
                    onValueChange = { frac ->
                        isScrubbing = true
                        scrubFraction = frac
                    },
                    onValueChangeFinished = {
                        if (isScrubbing) {
                            isScrubbing = false
                            onSeek((scrubFraction * audio.durationMs).toLong())
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = ext.border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (isScrubbing) 20.dp else 0.dp)
                        .drawWithContent {
                            drawContent()
                            if (audio.durationMs > 0L) {
                                val aFrac = audio.abPointAMs?.let { (it.toFloat() / audio.durationMs).coerceIn(0f, 1f) }
                                val bFrac = audio.abPointBMs?.let { (it.toFloat() / audio.durationMs).coerceIn(0f, 1f) }
                                val padPx = 10.dp.toPx()
                                val trackW = (size.width - padPx * 2f).coerceAtLeast(1f)
                                aFrac?.let { f ->
                                    val x = padPx + trackW * f
                                    drawLine(Color(0xFF00E676), Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), strokeWidth = 4f)
                                }
                                bFrac?.let { f ->
                                    val x = padPx + trackW * f
                                    drawLine(Color(0xFFFF9100), Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), strokeWidth = 4f)
                                }
                            }
                        }
                )
            }
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val displayPos = if (isScrubbing && audio.durationMs > 0) (scrubFraction * audio.durationMs).toLong() else audio.positionMs
                Text(FileTypeClassifier.formatDuration(displayPos), style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                val statusBits = buildList {
                    if (audio.playbackSpeed != 1.0f) add("${audio.playbackSpeed}×")
                    if (audio.pitchSemitones != 0f) add(AudioPitchMath.formatSemitones(audio.pitchSemitones))
                    if (audio.abLoopActive) add("A–B")
                }
                if (statusBits.isNotEmpty()) {
                    Text(statusBits.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = accent)
                }
                val endLabel = if (showRemainingTime && audio.durationMs > 0L) {
                    "-${FileTypeClassifier.formatDuration((audio.durationMs - displayPos).coerceAtLeast(0L))}"
                } else {
                    FileTypeClassifier.formatDuration(audio.durationMs)
                }
                Text(
                    text = endLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText,
                    modifier = Modifier.clickable { onToggleRemainingTime(!showRemainingTime) }
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = stringResource(R.string.cd_shuffle),
                        tint = if (audio.shuffle) accent else ext.mutedText
                    )
                }
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.cd_previous), modifier = Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = accent,
                        contentColor = onAccent
                    ),
                    modifier = Modifier.size(72.dp).clip(CircleShape)
                ) {
                    Icon(
                        imageVector = if (audio.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        modifier = Modifier.size(36.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.cd_next), modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        imageVector = if (audio.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = stringResource(R.string.cd_repeat),
                        tint = if (audio.repeatMode != RepeatMode.OFF) accent else ext.mutedText
                    )
                }
            }
        }
    }

    if (showSpeedDialog) {
        AudioSpeedPitchDialog(
            currentSpeed = audio.playbackSpeed,
            currentPitchSemitones = audio.pitchSemitones,
            accentColor = accent,
            onApply = { spd, pitch -> onSelectSpeedAndPitch(spd, pitch) },
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showDspDialog) {
        AudioDspDialog(
            scope = AudioDspScope.MUSIC,
            profile = musicDspProfile,
            efficiencyMode = efficiencyMode,
            runtimeStatus = dspStatus,
            customPresets = customMusicPresets,
            accentColor = accent,
            audioSessionId = audio.audioSessionId,
            onChangeEfficiencyMode = onChangeEfficiencyMode,
            onLivePreview = { /* Music DSP commits directly to service on release to avoid IPC spam */ },
            onCommitProfile = onSaveMusicDspProfile,
            onResetProfile = onResetMusicDspProfile,
            onSaveCustomPreset = onSaveCustomMusicPreset,
            onRenameCustomPreset = onRenameCustomMusicPreset,
            onDeleteCustomPreset = onDeleteCustomMusicPreset,
            onNotify = onNotify,
            onDismiss = { showDspDialog = false }
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            currentMode = audio.sleepTimerMode,
            remainingMs = audio.sleepTimerRemainingMs,
            accentColor = accent,
            onSelectMinutes = { mins -> onSetSleepTimer(SleepTimerMode.DURATION, mins) },
            onSelectEndOfItem = { onSetSleepTimer(SleepTimerMode.END_OF_ITEM, 0) },
            onCancel = onCancelSleepTimer,
            onDismiss = { showSleepDialog = false }
        )
    }

    if (showTechInfoDialog) {
        AudioTechInfoDialog(
            audio = audio,
            useBinaryUnits = useBinaryUnits,
            onDismiss = { showTechInfoDialog = false }
        )
    }

    if (showMetadataDialog && currentPath != null) {
        AudioMetadataDialog(
            filePath = currentPath,
            onSaved = onAudioTagsSaved,
            onNotify = onNotify,
            onDismiss = { showMetadataDialog = false }
        )
    }

    if (showSavePlaylistDialog) {
        TextInputDialog(
            title = stringResource(R.string.audio_save_queue_playlist),
            initialValue = "",
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { showSavePlaylistDialog = false },
            onConfirm = { name ->
                showSavePlaylistDialog = false
                onSaveQueueAsPlaylist(name)
            }
        )
    }
}

@Composable
private fun QueueTrackRow(
    path: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    accent: Color,
    isDragging: Boolean = false,
    dragTranslationY: Float = 0f,
    onDragStart: () -> Unit = {},
    onDragDelta: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val audioGen by MediaThumbnailLoader.audioGenerationFlow.collectAsState()
    var thumb by remember(path, audioGen) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(path, audioGen) {
        val targetPath = path
        val loaded = MediaThumbnailLoader.loadAudioArtwork(targetPath, context, reqSizePx = 128)
        if (path == targetPath) {
            thumb = loaded
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 10f else 0f)
            .graphicsLayer {
                translationY = dragTranslationY
                shadowElevation = if (isDragging) 8f else 0f
                alpha = if (isDragging) 0.94f else 1f
            }
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    isDragging -> MaterialTheme.colorScheme.surfaceVariant
                    isCurrent -> accent.copy(alpha = 0.14f)
                    else -> Color.Transparent
                }
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 32.dp, height = 40.dp)
                .pointerInput(path, canMoveUp, canMoveDown) {
                    if (canMoveUp || canMoveDown) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragCancel() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDragDelta(dragAmount.y)
                            }
                        )
                    }
                }
        ) {
            Icon(
                imageVector = Icons.Filled.DragHandle,
                contentDescription = stringResource(R.string.audio_queue_drag_handle),
                tint = if (isDragging) accent else ext.mutedText,
                modifier = Modifier.size(18.dp)
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isCurrent) accent.copy(alpha = 0.2f) else ext.border.copy(alpha = 0.4f))
        ) {
            val active = thumb?.takeIf { !it.isRecycled }
            if (active != null) {
                Image(
                    bitmap = active.asImageBitmap(),
                    contentDescription = audioDisplayTitle(path),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (isCurrent) {
                EncoreEqualizerBars(color = accent, isPlaying = isPlaying, barHeight = 14.dp)
            } else {
                AudioVinylPlaceholder(accentColor = ext.mutedText, size = 34.dp)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = audioDisplayTitle(path),
            style = MaterialTheme.typography.titleSmall,
            color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isCurrent && thumb != null) {
            Spacer(Modifier.width(4.dp))
            EncoreEqualizerBars(color = accent, isPlaying = isPlaying, barHeight = 12.dp)
        }
        if (canMoveUp) {
            IconButton(onClick = onMoveUp) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.audio_queue_move_up), modifier = Modifier.size(18.dp))
            }
        }
        if (canMoveDown) {
            IconButton(onClick = onMoveDown) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.audio_queue_move_down), modifier = Modifier.size(18.dp))
            }
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.RemoveCircleOutline, contentDescription = stringResource(R.string.audio_queue_remove), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun TextEditorScreen(
    path: String,
    onRead: suspend (File) -> Result<String>,
    onSave: suspend (File, String) -> Result<Unit>,
    onNotify: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLoadDocument: (suspend (File, TextEncodingOption?) -> Result<TextDocumentLoadResult>)? = null,
    onSaveDocument: (suspend (File, String, TextEncodingOption, LineEnding, FileSnapshot?, Boolean) -> Result<FileSnapshot>)? = null,
    onOpenHexViewer: ((String) -> Unit)? = null,
    onReadTextChunk: (suspend (File, Long, Int, TextEncodingOption?, Long?) -> Result<LargeTextChunk>)? = null,
    onBuildSparseIndex: (suspend (File) -> Result<List<SparseLineEntry>>)? = null,
    onSearchLargeText: (suspend (File, String, Long, TextEncodingOption) -> Result<Long?>)? = null,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList()
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val file = remember(path) { File(path) }
    val scope = rememberCoroutineScope()
    val undoStack = remember(path) { BoundedUndoStack(maxSteps = 50) }
    val syntaxLanguage = remember(path) { TextCodecHelper.detectLanguage(file.name) }
    val vScroll = rememberScrollState()

    var original by remember(path) { mutableStateOf("") }
    var text by remember(path) { mutableStateOf("") }
    var encoding by remember(path) { mutableStateOf(TextEncodingOption.UTF_8) }
    var lineEnding by remember(path) { mutableStateOf(LineEnding.LF) }
    var snapshot by remember(path) { mutableStateOf<FileSnapshot?>(null) }
    var isReadOnly by remember(path) { mutableStateOf(false) }
    var isBinary by remember(path) { mutableStateOf(false) }
    var isTruncated by remember(path) { mutableStateOf(false) }
    var totalFileBytes by remember(path) { mutableLongStateOf(0L) }
    var isLoading by remember(path) { mutableStateOf(true) }
    var loadError by remember(path) { mutableStateOf<String?>(null) }

    // P3 large text streaming state
    var chunkOffset by remember(path) { mutableLongStateOf(0L) }
    var chunkNextOffset by remember(path) { mutableLongStateOf(0L) }
    var chunkPrevOffset by remember(path) { mutableLongStateOf(0L) }
    var chunkLineStart by remember(path) { mutableStateOf<Long?>(1L) }
    var sparseIndex by remember(path) { mutableStateOf<List<SparseLineEntry>>(emptyList()) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var largeSearchJob by remember { mutableStateOf<Job?>(null) }
    var isSearchingLarge by remember { mutableStateOf(false) }
    var lastSearchOffset by remember(path) { mutableLongStateOf(-1L) }
    var showSaveAsPicker by remember { mutableStateOf(false) }

    var showLineNumbers by remember { mutableStateOf(true) }
    var wordWrap by remember { mutableStateOf(true) }
    var fontSizeSp by remember { mutableIntStateOf(13) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showEncodingDialog by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showGoToLineDialog by remember { mutableStateOf(false) }
    var showExternalModWarning by remember { mutableStateOf(false) }
    var saveAsPath by remember(path) { mutableStateOf(file.absolutePath) }
    var goToLineInput by remember { mutableStateOf("") }

    val isMarkdownFile = syntaxLanguage == SyntaxLanguage.MARKDOWN
    var markdownPreviewMode by rememberSaveable(path) { mutableStateOf(isMarkdownFile) }
    var editorLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    val monoTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()
            ?: android.graphics.Typeface.MONOSPACE
    }

    val isDirty = text != original && !isReadOnly

    DisposableEffect(path) {
        val key = ActiveFileTracker.acquire(path)
        onDispose {
            largeSearchJob?.cancel()
            ActiveFileTracker.release(key)
        }
    }

    BackHandler(enabled = isDirty) {
        confirmDiscard = true
    }

    fun loadChunkAt(targetOffset: Long, forced: TextEncodingOption? = encoding) {
        val reader = onReadTextChunk ?: return
        scope.launch {
            isLoading = true
            loadError = null
            val knownLine = sparseIndex.firstOrNull { it.byteOffset == targetOffset }?.lineNumber
            reader(file, targetOffset, 64 * 1024, forced, knownLine)
                .onSuccess { chunk ->
                    original = chunk.text
                    text = chunk.text
                    encoding = chunk.encoding
                    totalFileBytes = chunk.totalBytes
                    chunkOffset = chunk.byteOffset
                    chunkNextOffset = chunk.nextByteOffset
                    chunkPrevOffset = chunk.prevByteOffset
                    chunkLineStart = chunk.lineNumberStart
                    isTruncated = chunk.totalBytes > 64 * 1024L
                    isReadOnly = true
                    undoStack.clear()
                    vScroll.scrollTo(0)
                }
                .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
            isLoading = false
        }
    }

    fun reload(forced: TextEncodingOption? = null) {
        scope.launch {
            isLoading = true
            loadError = null
            if (onLoadDocument != null) {
                onLoadDocument(file, forced)
                    .onSuccess { doc ->
                        original = doc.text
                        text = doc.text
                        encoding = doc.encoding
                        lineEnding = doc.lineEnding
                        isBinary = doc.isBinary
                        isReadOnly = doc.isReadOnly
                        isTruncated = doc.isTruncated
                        totalFileBytes = doc.totalBytes
                        snapshot = doc.snapshot
                        chunkOffset = 0L
                        chunkNextOffset = doc.totalBytes
                        chunkPrevOffset = 0L
                        chunkLineStart = 1L
                        undoStack.clear()
                        if (doc.isTruncated && !doc.isBinary && onReadTextChunk != null) {
                            isLoading = false
                            loadChunkAt(0L, forced ?: doc.encoding)
                            if (sparseIndex.isEmpty() && onBuildSparseIndex != null) {
                                scope.launch {
                                    onBuildSparseIndex(file).onSuccess { sparseIndex = it }
                                }
                            }
                            return@launch
                        }
                    }
                    .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
            } else {
                onRead(file)
                    .onSuccess {
                        original = it
                        text = it
                        totalFileBytes = utf8ByteLength(it)
                        snapshot = FileSnapshot(file.lastModified(), file.length())
                        undoStack.clear()
                    }
                    .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
            }
            isLoading = false
        }
    }

    LaunchedEffect(path) { reload() }

    val savedMessage = stringResource(R.string.editor_saved)
    val saveAction: (File, Boolean) -> Unit = { targetFile, force ->
        scope.launch {
            if (onSaveDocument != null) {
                onSaveDocument(targetFile, text, encoding, lineEnding, if (targetFile == file) snapshot else null, force)
                    .onSuccess { nextSnap ->
                        if (targetFile == file) {
                            original = text
                            snapshot = nextSnap
                        }
                        onNotify(savedMessage)
                    }
                    .onFailure { err ->
                        if (err is ExternalModificationException) {
                            showExternalModWarning = true
                        } else {
                            onNotify(FileOpErrorMapper.toMessage(context, err))
                        }
                    }
            } else {
                onSave(targetFile, text)
                    .onSuccess { original = text; onNotify(savedMessage) }
                    .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
            }
        }
    }

    val isDark = ext.isAmoledDark
    val syntaxTransform = remember(syntaxLanguage, isDark, text.length > 60_000) {
        if (syntaxLanguage == com.example.core.fs.SyntaxLanguage.PLAIN || text.length > 60_000) {
            VisualTransformation.None
        } else {
            val kwColor = if (isDark) Color(0xFF7FD7FF) else Color(0xFF005FB8)
            val strColor = if (isDark) Color(0xFFA3E6A1) else Color(0xFF217A3C)
            val cmtColor = if (isDark) Color(0xFF7E8B99) else Color(0xFF6A737D)
            val numColor = if (isDark) Color(0xFFFFC66D) else Color(0xFFB35E00)
            val annColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF6F42C1)
            VisualTransformation { input ->
                val raw = input.text
                val tokens = TextCodecHelper.tokenize(raw, syntaxLanguage)
                val annotated = AnnotatedString.Builder(raw).apply {
                    tokens.forEach { t ->
                        val color = when (t.kind) {
                            SyntaxTokenKind.KEYWORD -> kwColor
                            SyntaxTokenKind.STRING -> strColor
                            SyntaxTokenKind.COMMENT -> cmtColor
                            SyntaxTokenKind.NUMBER -> numColor
                            SyntaxTokenKind.ANNOTATION -> annColor
                        }
                        if (t.start >= 0 && t.end <= raw.length && t.start < t.end) {
                            addStyle(SpanStyle(color = color), t.start, t.end)
                        }
                    }
                }.toAnnotatedString()
                TransformedText(annotated, OffsetMapping.Identity)
            }
        }
    }

    val canPreviewMarkdown = isMarkdownFile && !isBinary && !isTruncated
    val activeMarkdownPreview = canPreviewMarkdown && markdownPreviewMode

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = { if (isDirty) confirmDiscard = true else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name + if (isDirty) " •" else "",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    if (activeMarkdownPreview) {
                        append(stringResource(R.string.md_mode_reader)).append(" · ")
                    }
                    append(encoding.label).append(" · ").append(lineEnding.label).append(" · ")
                    append(FileTypeClassifier.formatBytes(if (totalFileBytes > 0L) totalFileBytes else utf8ByteLength(text)))
                    if (isReadOnly) append(" · ").append("RO")
                }
                Text(meta, style = MaterialTheme.typography.labelSmall, color = ext.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (canPreviewMarkdown) {
                IconButton(onClick = { markdownPreviewMode = !markdownPreviewMode }) {
                    Icon(
                        imageVector = if (activeMarkdownPreview) Icons.Filled.Edit else Icons.Filled.Visibility,
                        contentDescription = stringResource(
                            if (activeMarkdownPreview) R.string.md_switch_to_edit else R.string.md_switch_to_reader
                        ),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (!activeMarkdownPreview) {
                IconButton(
                    enabled = !isReadOnly && undoStack.canUndo(),
                    onClick = { undoStack.undo(text)?.let { text = it } }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.editor_undo))
                }
                IconButton(
                    enabled = !isReadOnly && undoStack.canRedo(),
                    onClick = { undoStack.redo(text)?.let { text = it } }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.editor_redo))
                }
            }
            IconButton(onClick = { saveAction(file, false) }, enabled = isDirty) {
                Icon(
                    Icons.Filled.Save,
                    contentDescription = stringResource(R.string.action_save),
                    tint = if (isDirty) MaterialTheme.colorScheme.primary else ext.mutedText
                )
            }
            Box {
                IconButton(onClick = { showOverflow = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
                }
                DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                    if (canPreviewMarkdown) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (activeMarkdownPreview) R.string.md_switch_to_edit else R.string.md_switch_to_reader
                                    )
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (activeMarkdownPreview) Icons.Filled.Edit else Icons.Filled.Visibility,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showOverflow = false
                                markdownPreviewMode = !markdownPreviewMode
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_find_replace)) },
                        leadingIcon = { Icon(Icons.Filled.FindReplace, contentDescription = null) },
                        onClick = { showOverflow = false; showFind = !showFind }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_encoding_eol)) },
                        onClick = { showOverflow = false; showEncodingDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_goto_line)) },
                        onClick = { showOverflow = false; showGoToLineDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_line_numbers)) },
                        leadingIcon = { Icon(Icons.Filled.FormatListNumbered, contentDescription = null) },
                        onClick = { showOverflow = false; showLineNumbers = !showLineNumbers }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_word_wrap)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.WrapText, contentDescription = null) },
                        onClick = { showOverflow = false; wordWrap = !wordWrap }
                    )
                    DropdownMenuItem(
                        text = { Text("${stringResource(R.string.editor_font_size)}: ${fontSizeSp}sp (+)") },
                        onClick = { fontSizeSp = (fontSizeSp + 2).coerceAtMost(24) }
                    )
                    DropdownMenuItem(
                        text = { Text("${stringResource(R.string.editor_font_size)}: ${fontSizeSp}sp (-)") },
                        onClick = { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(10) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_save_as)) },
                        enabled = !isBinary,
                        onClick = { showOverflow = false; showSaveAsDialog = true }
                    )
                    if (onOpenHexViewer != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_hex)) },
                            onClick = { showOverflow = false; onOpenHexViewer(path) }
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        if (isBinary || isTruncated) {
            val copiedMsg = stringResource(R.string.checksum_copied)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isBinary) stringResource(R.string.editor_binary_warning)
                        else String.format(
                            Locale.ROOT,
                            "%s · 0x%X–0x%X / %s",
                            stringResource(R.string.editor_large_readonly),
                            chunkOffset,
                            chunkNextOffset,
                            FileTypeClassifier.formatBytes(totalFileBytes)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = TodFilesColors.FolderAmber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isBinary) {
                        TextButton(onClick = {
                            copyToClipboard(context, file.name, text)
                            onNotify(copiedMsg)
                        }) {
                            Text(stringResource(R.string.action_copy))
                        }
                        TextButton(onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text.take(100_000))
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(share, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) {
                            Text(stringResource(R.string.action_share))
                        }
                    }
                    if (onOpenHexViewer != null) {
                        TextButton(onClick = { onOpenHexViewer(path) }) {
                            Text(stringResource(R.string.action_open_hex))
                        }
                    }
                }
                if (isTruncated && !isBinary && onReadTextChunk != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(enabled = chunkOffset > 0L, onClick = { loadChunkAt(0L) }) {
                                Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(R.string.hex_jump_start))
                            }
                            TextButton(enabled = chunkOffset > 0L, onClick = { loadChunkAt(chunkPrevOffset) }) {
                                Text(stringResource(R.string.cd_previous))
                            }
                        }
                        TextButton(onClick = { jumpInput = ""; showJumpDialog = true }) {
                            val pct = if (totalFileBytes > 0L) ((chunkOffset * 100L) / totalFileBytes).toInt() else 0
                            Text("$pct% · ${stringResource(R.string.editor_jump_offset)}")
                        }
                        TextButton(enabled = chunkNextOffset < totalFileBytes, onClick = { loadChunkAt(chunkNextOffset) }) {
                            Text(stringResource(R.string.cd_next))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        if (showFind) {
            val matchCount = remember(text, findQuery) {
                countOccurrencesIgnoreCase(text, findQuery)
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        placeholder = { Text(stringResource(R.string.editor_find)) },
                        singleLine = true,
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("$matchCount", style = MaterialTheme.typography.labelLarge, color = ext.mutedText)
                }
                if (isTruncated && !isBinary && onSearchLargeText != null) {
                    val notFoundMsg = stringResource(R.string.hex_search_not_found)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isSearchingLarge) {
                            OutlinedButton(onClick = { largeSearchJob?.cancel(); isSearchingLarge = false }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        } else {
                            OutlinedButton(
                                enabled = findQuery.isNotEmpty(),
                                onClick = {
                                    val start = if (lastSearchOffset >= chunkOffset) lastSearchOffset + 1L else chunkOffset
                                    largeSearchJob?.cancel()
                                    isSearchingLarge = true
                                    largeSearchJob = scope.launch {
                                        onSearchLargeText(file, findQuery, start, encoding)
                                            .onSuccess { found ->
                                                if (found != null) {
                                                    lastSearchOffset = found
                                                    loadChunkAt((found - 256L).coerceAtLeast(0L))
                                                } else {
                                                    onNotify(notFoundMsg)
                                                }
                                            }
                                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                                        isSearchingLarge = false
                                    }
                                }
                            ) {
                                Text(stringResource(R.string.editor_search_next_file))
                            }
                        }
                    }
                }
                if (!isReadOnly) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            placeholder = { Text(stringResource(R.string.editor_replace_hint)) },
                            singleLine = true,
                            shape = TodFilesRadius.Pill,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = findQuery.isNotEmpty() && matchCount > 0,
                            onClick = {
                                undoStack.record(text)
                                text = text.replace(findQuery, replaceQuery, ignoreCase = true)
                            }
                        ) {
                            Text(stringResource(R.string.editor_replace_all))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                loadError != null -> Text(loadError!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                isBinary -> Text(
                    text = stringResource(R.string.editor_binary_warning),
                    color = ext.mutedText,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                activeMarkdownPreview -> {
                    val parsedMarkdown = remember(text) { MarkdownDocumentParser.parse(text) }
                    StructuredDocumentView(
                        document = parsedMarkdown,
                        fontSizeSp = (fontSizeSp + 2).coerceIn(13, 26),
                        searchQuery = if (showFind) findQuery else "",
                        onNotify = onNotify,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    val hScrollModifier = if (!wordWrap) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                    val lineHeightSp = (fontSizeSp + 7).sp
                    val startLine = chunkLineStart ?: 1L
                    val showGutter = showLineNumbers && (!isTruncated || chunkLineStart != null)
                    val maxLogicalLine = remember(text, startLine) {
                        startLine + text.count { it == '\n' }.toLong()
                    }
                    val gutterDigits = remember(maxLogicalLine) {
                        maxLogicalLine.toString().length.coerceIn(2, 7)
                    }
                    val gutterWidthDp = remember(showGutter, gutterDigits, fontSizeSp) {
                        if (!showGutter) 0.dp else ((gutterDigits * fontSizeSp * 0.64f) + 22f).dp
                    }
                    val mutedArgb = ext.mutedText.toArgb()
                    val borderColor = ext.border
                    val gutterPaint = remember(monoTypeface, mutedArgb, fontSizeSp, density.density, density.fontScale) {
                        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                            typeface = monoTypeface
                            color = mutedArgb
                            textAlign = AndroidPaint.Align.RIGHT
                            textSize = with(density) { fontSizeSp.sp.toPx() }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .then(hScrollModifier)
                            .padding(vertical = 12.dp, horizontal = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    val layout = editorLayoutResult
                                    if (showGutter && layout != null) {
                                        val gutterPx = gutterWidthDp.toPx()
                                        val dividerX = gutterPx - 9.dp.toPx()
                                        val numberRightX = dividerX - 7.dp.toPx()
                                        drawLine(
                                            color = borderColor,
                                            start = Offset(dividerX, 0f),
                                            end = Offset(dividerX, size.height),
                                            strokeWidth = 1.dp.toPx()
                                        )
                                        val renderedText = layout.layoutInput.text.text
                                        val rawLen = renderedText.length
                                        var logicalLine = startLine
                                        for (vLine in 0 until layout.lineCount) {
                                            val lineStart = layout.getLineStart(vLine)
                                            val isLogicalStart = vLine == 0 ||
                                                (lineStart in 1..rawLen && renderedText[lineStart - 1] == '\n')
                                            if (isLogicalStart) {
                                                drawContext.canvas.nativeCanvas.drawText(
                                                    logicalLine.toString(),
                                                    numberRightX,
                                                    layout.getLineBaseline(vLine),
                                                    gutterPaint
                                                )
                                                logicalLine++
                                            }
                                        }
                                    }
                                }
                                .padding(start = if (showGutter) gutterWidthDp else 6.dp, end = 6.dp)
                        ) {
                            BasicTextField(
                                value = text,
                                onValueChange = { updated ->
                                    if (!isReadOnly && updated != text) {
                                        undoStack.record(text)
                                        text = updated
                                    }
                                },
                                onTextLayout = { editorLayoutResult = it },
                                readOnly = isReadOnly,
                                visualTransformation = syntaxTransform,
                                textStyle = TextStyle(
                                    fontFamily = JetBrainsMono,
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = lineHeightSp,
                                    color = MaterialTheme.colorScheme.onBackground
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = if (wordWrap) Modifier.fillMaxWidth() else Modifier
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_unsaved_title)) },
            text = { Text(stringResource(R.string.editor_unsaved_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; saveAction(file, false); onBack() }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false; onBack() }) {
                    Text(stringResource(R.string.editor_discard), color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    if (showEncodingDialog) {
        AlertDialog(
            onDismissRequest = { showEncodingDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_encoding_eol)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.editor_encoding_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        TextEncodingOption.entries.forEach { enc ->
                            FilterChip(
                                selected = encoding == enc,
                                onClick = {
                                    encoding = enc
                                    if (!isDirty) reload(enc)
                                },
                                label = { Text(enc.label) }
                            )
                        }
                    }
                    Text(stringResource(R.string.editor_eol_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LineEnding.entries.forEach { eol ->
                            FilterChip(
                                selected = lineEnding == eol,
                                onClick = { lineEnding = eol },
                                label = { Text(eol.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEncodingDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showSaveAsPicker) {
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.editor_save_as),
            initialPath = File(saveAsPath.trim()).parent ?: file.parent ?: file.absolutePath,
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            requireWritable = true,
            onDismiss = { showSaveAsPicker = false },
            onConfirmPaths = { chosen ->
                chosen.firstOrNull()?.let { dir ->
                    val leaf = File(saveAsPath.trim()).name.ifBlank { file.name }
                    saveAsPath = File(dir, leaf).absolutePath
                }
            }
        )
    }

    if (showSaveAsDialog) {
        AlertDialog(
            onDismissRequest = { showSaveAsDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_save_as)) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = saveAsPath,
                        onValueChange = { saveAsPath = it },
                        singleLine = true,
                        shape = TodFilesRadius.FluentControl,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { showSaveAsPicker = true }) {
                        Text(stringResource(R.string.picker_browse_button))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = saveAsPath.isNotBlank(),
                    onClick = {
                        showSaveAsDialog = false
                        saveAction(File(saveAsPath.trim()), true)
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveAsDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showJumpDialog) {
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_jump_offset)) },
            text = {
                OutlinedTextField(
                    value = jumpInput,
                    onValueChange = { jumpInput = it },
                    placeholder = { Text("50% / 0x10000 / 65536") },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = jumpInput.trim()
                    val target = when {
                        trimmed.endsWith("%") -> {
                            val pct = trimmed.removeSuffix("%").toDoubleOrNull()?.coerceIn(0.0, 100.0)
                            if (pct != null) ((totalFileBytes * pct) / 100.0).toLong() else null
                        }
                        trimmed.startsWith("0x", ignoreCase = true) -> trimmed.substring(2).toLongOrNull(16)
                        else -> trimmed.toLongOrNull()
                    }
                    if (target != null) {
                        loadChunkAt(target.coerceIn(0L, (totalFileBytes - 1L).coerceAtLeast(0L)))
                    }
                    showJumpDialog = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showGoToLineDialog) {
        AlertDialog(
            onDismissRequest = { showGoToLineDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_goto_line)) },
            text = {
                OutlinedTextField(
                    value = goToLineInput,
                    onValueChange = { goToLineInput = it.filter { ch -> ch.isDigit() } },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targetLogical = goToLineInput.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                    val layout = editorLayoutResult
                    val startL = chunkLineStart ?: 1L
                    if (layout != null && !activeMarkdownPreview) {
                        val renderedText = layout.layoutInput.text.text
                        val rawLen = renderedText.length
                        var logical = startL
                        var targetTopPx: Int? = null
                        for (vLine in 0 until layout.lineCount) {
                            val ls = layout.getLineStart(vLine)
                            val isStart = vLine == 0 || (ls in 1..rawLen && renderedText[ls - 1] == '\n')
                            if (isStart) {
                                if (logical >= targetLogical) {
                                    targetTopPx = layout.getLineTop(vLine).toInt()
                                    break
                                }
                                logical++
                            }
                        }
                        val scrollY = (targetTopPx ?: vScroll.maxValue).coerceIn(0, vScroll.maxValue)
                        scope.launch { vScroll.animateScrollTo(scrollY) }
                    } else {
                        val totalLines = (text.count { it == '\n' } + 1).coerceAtLeast(1)
                        val frac = ((targetLogical - 1L).toFloat() / totalLines.toFloat()).coerceIn(0f, 1f)
                        scope.launch { vScroll.animateScrollTo((frac * vScroll.maxValue).toInt()) }
                    }
                    showGoToLineDialog = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showGoToLineDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showExternalModWarning) {
        AlertDialog(
            onDismissRequest = { showExternalModWarning = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_ext_mod_title)) },
            text = { Text(stringResource(R.string.editor_ext_mod_body)) },
            confirmButton = {
                TextButton(onClick = { showExternalModWarning = false; saveAction(file, true) }) {
                    Text(stringResource(R.string.conflict_overwrite), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExternalModWarning = false; reload() }) {
                    Text(stringResource(R.string.action_refresh))
                }
            }
        )
    }
}

private fun audioDisplayTitle(path: String): String =
    if (path.startsWith("content://")) {
        Uri.parse(path).lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() } ?: path
    } else {
        File(path).nameWithoutExtension
    }

private fun utf8ByteLength(text: CharSequence): Long {
    var count = 0L
    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]
        when {
            ch.code <= 0x7F -> count += 1L
            ch.code <= 0x7FF -> count += 2L
            Character.isHighSurrogate(ch) && i + 1 < len && Character.isLowSurrogate(text[i + 1]) -> {
                count += 4L
                i++
            }
            else -> count += 3L
        }
        i++
    }
    return count
}

private fun countOccurrencesIgnoreCase(text: String, query: String): Int {
    if (query.isBlank() || query.length > text.length) return 0
    var count = 0
    var idx = 0
    while (idx <= text.length - query.length) {
        val found = text.indexOf(query, startIndex = idx, ignoreCase = true)
        if (found < 0) break
        count++
        idx = found + 1
    }
    return count
}
