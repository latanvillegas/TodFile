package com.example.ui.screens

import android.app.ActivityManager
import android.graphics.Bitmap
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatListNumbered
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.RepeatMode
import com.example.data.FileOpErrorMapper
import com.example.data.MediaThumbnailLoader
import com.example.service.AudioPlaybackState
import com.example.ui.components.EncoreEqualizerBars
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.components.extractVibrantAccent
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import com.example.viewmodel.BrowserUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ArchiveViewerScreen(
    archivePath: String,
    uiState: BrowserUiState,
    onBack: () -> Unit,
    onExtract: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val archiveFile = File(archivePath)
    DisposableEffect(archivePath) {
        val key = ActiveFileTracker.acquire(archivePath)
        onDispose { ActiveFileTracker.release(key) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(archiveFile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(R.plurals.entry_count, uiState.archiveEntries.size, uiState.archiveEntries.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().padding(14.dp)
        ) {
            Button(
                onClick = { onExtract(false) },
                shape = TodFilesRadius.Pill,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_extract_here))
            }
            OutlinedButton(
                onClick = { onExtract(true) },
                shape = TodFilesRadius.Pill,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.action_extract_folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                uiState.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                uiState.archiveError != null -> Text(uiState.archiveError, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                uiState.archiveEntries.isEmpty() -> Text(stringResource(R.string.archive_empty), color = ext.mutedText, modifier = Modifier.align(Alignment.Center))
                else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(uiState.archiveEntries, key = { it.name }) { entry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            HyperOsSquircleBadge(
                                icon = if (entry.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                color = if (entry.isDirectory) TodFilesColors.FolderAmber else TodFilesColors.CategoryArchives,
                                contentDescription = null,
                                size = 40.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!entry.isDirectory) {
                                    Text(
                                        text = "${FileTypeClassifier.formatBytes(entry.size)}  →  ${FileTypeClassifier.formatBytes(entry.compressedSize)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.mutedText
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
fun ImageViewerScreen(
    paths: List<String>,
    initialIndex: Int,
    onBack: () -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenExternal: (String) -> Unit = {}
) {
    if (paths.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, paths.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { paths.size })
    val isLowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }

    val currentIndex = pagerState.currentPage.coerceIn(0, paths.lastIndex)
    val currentPath = paths[currentIndex]
    val isContentUri = currentPath.startsWith("content://")
    val displayName = remember(currentPath) {
        if (isContentUri) {
            Uri.parse(currentPath).lastPathSegment?.substringAfterLast('/') ?: currentPath
        } else {
            File(currentPath).name
        }
    }

    LaunchedEffect(currentIndex) {
        isCurrentPageZoomed = false
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            key = { idx -> "${idx}:${paths[idx]}" },
            userScrollEnabled = !isCurrentPageZoomed && paths.size > 1,
            beyondViewportPageCount = if (isLowRam) 0 else 1,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val pagePath = paths[pageIdx]
            val pageName = remember(pagePath) {
                if (pagePath.startsWith("content://")) {
                    Uri.parse(pagePath).lastPathSegment?.substringAfterLast('/') ?: pagePath
                } else {
                    File(pagePath).name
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
                modifier = Modifier.fillMaxSize()
            )
        }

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
            IconButton(onClick = { onOpenExternal(currentPath) }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.action_open_with), tint = Color.White)
            }
            if (!isContentUri) {
                IconButton(onClick = { onShare(currentPath) }) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share), tint = Color.White)
                }
            }
        }

        if (paths.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var artwork by remember(audio.currentPath) { mutableStateOf<Bitmap?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onRegisterProgressConsumer()
        onDispose { onUnregisterProgressConsumer() }
    }

    LaunchedEffect(audio.currentPath) {
        val p = audio.currentPath
        artwork = if (p != null) MediaThumbnailLoader.loadAudioArtwork(p, context) else null
    }

    val rawAccent = remember(artwork) { extractVibrantAccent(artwork, TodFilesColors.EncoreTeal) }
    val accent by animateColorAsState(
        targetValue = rawAccent,
        animationSpec = TodFilesMotion.expressiveSpring(),
        label = "encoreAccent"
    )
    val baseBg = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to accent.copy(alpha = if (ext.isAmoledDark) 0.28f else 0.16f),
                        0.55f to baseBg,
                        1.0f to baseBg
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
                IconButton(onClick = { showSpeedDialog = true }) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = stringResource(R.string.audio_speed),
                        tint = if (audio.playbackSpeed != 1.0f) accent else MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = { showQueue = !showQueue }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = stringResource(R.string.audio_queue),
                        tint = if (showQueue) accent else MaterialTheme.colorScheme.onBackground
                    )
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
                Text(
                    text = "${stringResource(R.string.audio_queue)} (${audio.queue.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(audio.queue) { idx, path ->
                        val current = idx == audio.currentIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (current) accent.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable { onPlayQueueItem(idx) }
                                .padding(vertical = 12.dp, horizontal = 12.dp)
                        ) {
                            if (current) {
                                EncoreEqualizerBars(color = accent, isPlaying = audio.isPlaying, barHeight = 14.dp)
                            } else {
                                Icon(Icons.Filled.AudioFile, contentDescription = null, tint = ext.mutedText)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = audioDisplayTitle(path),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (current) accent else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    val artShape = RoundedCornerShape(28.dp)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(256.dp)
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
                            Icon(
                                Icons.Filled.AudioFile,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(96.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(34.dp))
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

            Slider(
                value = if (audio.durationMs > 0) (audio.positionMs.toFloat() / audio.durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                onValueChange = { frac ->
                    onSeek((frac * audio.durationMs).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = ext.border
                )
            )
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(FileTypeClassifier.formatDuration(audio.positionMs), style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                if (audio.playbackSpeed != 1.0f) {
                    Text("${audio.playbackSpeed}×", style = MaterialTheme.typography.labelSmall, color = accent)
                }
                Text(FileTypeClassifier.formatDuration(audio.durationMs), style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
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
                        contentColor = Color.Black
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
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text(stringResource(R.string.audio_speed)) },
            text = {
                Column {
                    MediaSourceGuard.PLAYBACK_SPEEDS.forEach { spd ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectSpeed(spd)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            RadioButton(selected = spd == audio.playbackSpeed, onClick = null)
                            Spacer(Modifier.width(10.dp))
                            Text("${spd}×", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
fun TextEditorScreen(
    path: String,
    onRead: suspend (File) -> Result<String>,
    onSave: suspend (File, String) -> Result<Unit>,
    onNotify: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val file = remember(path) { File(path) }
    val scope = rememberCoroutineScope()

    var original by remember(path) { mutableStateOf("") }
    var text by remember(path) { mutableStateOf("") }
    var isLoading by remember(path) { mutableStateOf(true) }
    var loadError by remember(path) { mutableStateOf<String?>(null) }
    var showLineNumbers by remember { mutableStateOf(true) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }

    val isDirty = text != original

    DisposableEffect(path) {
        val key = ActiveFileTracker.acquire(path)
        onDispose { ActiveFileTracker.release(key) }
    }

    BackHandler(enabled = isDirty) {
        confirmDiscard = true
    }

    LaunchedEffect(path) {
        isLoading = true
        onRead(file)
            .onSuccess { original = it; text = it; loadError = null }
            .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
        isLoading = false
    }

    val savedMessage = stringResource(R.string.editor_saved)
    val saveAction: () -> Unit = {
        scope.launch {
            onSave(file, text)
                .onSuccess { original = text; onNotify(savedMessage) }
                .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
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
                val byteCount = remember(text) { utf8ByteLength(text) }
                Text(FileTypeClassifier.formatBytes(byteCount), style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
            }
            IconButton(onClick = { showFind = !showFind }) {
                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.editor_find))
            }
            IconButton(onClick = { showLineNumbers = !showLineNumbers }) {
                Icon(
                    Icons.Filled.FormatListNumbered,
                    contentDescription = stringResource(R.string.editor_line_numbers),
                    tint = if (showLineNumbers) MaterialTheme.colorScheme.primary else ext.mutedText
                )
            }
            IconButton(onClick = saveAction, enabled = isDirty) {
                Icon(
                    Icons.Filled.Save,
                    contentDescription = stringResource(R.string.action_save),
                    tint = if (isDirty) MaterialTheme.colorScheme.primary else ext.mutedText
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        if (showFind) {
            val matchCount = remember(text, findQuery) {
                countOccurrencesIgnoreCase(text, findQuery)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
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
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                loadError != null -> Text(loadError!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                else -> {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp)
                    ) {
                        if (showLineNumbers) {
                            val lineNumbersText = remember(text) {
                                val lineCount = text.count { it == '\n' } + 1
                                (1..lineCount).joinToString("\n")
                            }
                            Text(
                                text = lineNumbersText,
                                style = TextStyle(
                                    fontFamily = JetBrainsMono,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    color = ext.mutedText
                                ),
                                modifier = Modifier.padding(end = 12.dp)
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it },
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMono,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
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
                TextButton(onClick = { confirmDiscard = false; saveAction(); onBack() }) {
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
