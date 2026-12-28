package com.example.ui.screens

import android.graphics.Bitmap
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.data.AppCacheStats
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.core.fs.AnalysisGroupBy
import com.example.core.fs.AnalysisPhase
import com.example.core.fs.AppEntry
import com.example.core.fs.DateFormatStyle
import java.io.File
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import com.example.core.fs.ExternalAccessMode
import com.example.core.fs.FileItem
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.PackageBadgeResolver
import com.example.core.fs.PackageInspectionSummary
import com.example.core.fs.StatusBarMode
import com.example.core.fs.ThemeMode
import com.example.core.fs.TrashEntry
import com.example.core.fs.VideoAspectMode
import com.example.core.fs.ViewMode
import com.example.data.FileAssociationKey
import com.example.data.FileOpenMode
import com.example.data.MediaThumbnailLoader
import com.example.data.PrefsResetCategory
import com.example.data.ReaderTheme
import com.example.data.TempFileManager
import com.example.data.UserPrefs
import com.example.ui.components.DisplayCustomizationDialog
import com.example.ui.components.FileAssociationsDialog
import com.example.ui.components.FileGalleryCard
import com.example.ui.components.FileGridTile
import com.example.ui.components.FileListRow
import com.example.ui.components.FileMosaicTile
import com.example.ui.components.PreferencesBackupDialog
import com.example.ui.components.SupportedFormatsDialog
import com.example.ui.components.ViewerDefaultsDialog
import com.example.ui.components.FluentDetailedTableHeader
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.components.PackageBadgeRow
import com.example.ui.components.viewModeIcon
import com.example.ui.components.viewModeLabelRes
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.collectAsState
import com.example.core.fs.AudioTrackMeta
import com.example.core.fs.DeletePolicyResolver
import com.example.core.fs.FileKind
import com.example.core.fs.LocalPlaylist
import com.example.core.fs.MetadataEntry
import com.example.core.fs.MusicLibraryTab
import com.example.core.fs.MusicSortOption
import com.example.core.fs.SmartPlaylistEngine
import com.example.core.fs.SmartPlaylistId
import com.example.data.AudioMetadataCache
import com.example.data.SafTreeStatus
import com.example.ui.components.AudioMetadataDialog
import com.example.ui.components.AudioVinylPlaceholder
import com.example.ui.components.FileIconOrThumbnail
import com.example.ui.components.PickerMode
import com.example.ui.components.PlaylistDialog
import com.example.ui.components.PropertiesDialog
import com.example.ui.components.TextInputDialog
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.pinchToZoomViewMode
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.PaperThemeSwatchOptionRow
import com.example.ui.theme.paperCardSurface
import com.example.ui.theme.paperSurface
import com.example.ui.theme.themePreviewSwatches
import com.example.viewmodel.BrowserUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Resolve real local artwork for the album, not just its first track. Lazy rows
 * cancel the search on scroll/disposal; loader concurrency and caches are shared.
 */
@Composable
private fun AudioAlbumArtwork(albumName: String, tracks: List<FileItem>) {
    val context = LocalContext.current
    val audioGen by MediaThumbnailLoader.audioGenerationFlow.collectAsState()
    var artwork by remember(albumName, tracks, audioGen) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(albumName, tracks, audioGen) {
        for (track in tracks) {
            currentCoroutineContext().ensureActive()
            val candidate = MediaThumbnailLoader.loadAudioArtwork(track.path, context, reqSizePx = 192)
            if (candidate != null && !candidate.isRecycled) {
                artwork = candidate
                break
            }
            yield()
        }
    }
    val cover = artwork?.takeIf { !it.isRecycled }
    if (cover != null) {
        Image(
            bitmap = cover.asImageBitmap(),
            contentDescription = albumName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
        )
    } else {
        AudioVinylPlaceholder(accentColor = TodFilesColors.EncoreTeal, size = 38.dp)
    }
}

@Composable
private fun SimpleTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {}
) {
    val ext = LocalTodFilesColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surface)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("screen_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            actions()
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)
    }
}

@Composable
fun CategoryScreen(
    category: MediaCategory,
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onBack: () -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onToggleViewMode: () -> Unit,
    onUpdateDisplaySettings: (DisplaySettings, String?) -> Unit,
    onResetDisplaySettings: (String?) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    favoriteAudioPaths: Set<String> = emptySet(),
    audioPlayHistory: List<String> = emptyList(),
    audioPlayCounts: Map<String, Int> = emptyMap(),
    hasSavedAudioQueue: Boolean = false,
    onRestoreLastQueue: () -> Unit = {},
    playlists: List<LocalPlaylist> = emptyList(),
    onSavePlaylists: (List<LocalPlaylist>) -> Unit = {},
    onPlayQueue: (List<String>, Int) -> Unit = { _, _ -> },
    onToggleFavoriteAudio: (String) -> Unit = {},
    onPlayNext: (String) -> Unit = {},
    onAddToQueue: (String) -> Unit = {},
    onAudioTagsSaved: (String) -> Unit = {},
    onNotify: (String) -> Unit = {},
    onShareItems: (List<String>) -> Unit = {},
    onRenameItem: (String, String) -> Unit = { _, _ -> },
    onDeleteItems: (List<String>, Boolean) -> Unit = { _, _ -> },
    onCopyMoveTo: ((List<String>, File, Boolean) -> Unit)? = null,
    onShowInFolder: (String) -> Unit = {},
    onComputeSha256: (suspend (File) -> String)? = null,
    onInspectMetadata: (suspend (FileItem) -> List<MetadataEntry>)? = null
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    var livePinchDisplay by remember { mutableStateOf<DisplaySettings?>(null) }
    val display = livePinchDisplay ?: userPrefs.displaySettings
    val spacingDp = DisplayLayoutMath.effectiveSpacingDp(display).dp

    // Multi-select & item management state across all categories
    var selectedCategoryPaths by remember(category) { mutableStateOf<Set<String>>(emptySet()) }
    val selectionMode = selectedCategoryPaths.isNotEmpty()
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var deleteConfirmPaths by remember { mutableStateOf<List<String>?>(null) }
    var copyMoveTarget by remember { mutableStateOf<Pair<List<String>, Boolean>?>(null) }
    var propertiesTarget by remember { mutableStateOf<FileItem?>(null) }
    var propertiesSha by remember { mutableStateOf<String?>(null) }
    var propertiesMeta by remember { mutableStateOf<List<MetadataEntry>>(emptyList()) }

    fun toggleCategorySelect(path: String) {
        selectedCategoryPaths = if (path in selectedCategoryPaths) {
            selectedCategoryPaths - path
        } else {
            selectedCategoryPaths + path
        }
    }

    BackHandler(enabled = selectionMode) {
        selectedCategoryPaths = emptySet()
    }

    LaunchedEffect(uiState.categoryItems) {
        if (selectedCategoryPaths.isNotEmpty()) {
            val valid = uiState.categoryItems.mapTo(HashSet()) { it.path }
            selectedCategoryPaths = selectedCategoryPaths.filterTo(HashSet()) { it in valid }
        }
    }

    LaunchedEffect(propertiesTarget) {
        propertiesSha = null
        propertiesMeta = emptyList()
        val target = propertiesTarget ?: return@LaunchedEffect
        if (!target.isDirectory && onComputeSha256 != null) {
            propertiesSha = onComputeSha256(File(target.path))
        }
        if (onInspectMetadata != null) {
            propertiesMeta = onInspectMetadata(target)
        }
    }

    // Audio Library state (used strictly when category == MediaCategory.AUDIO)
    var audioTab by remember(category) { mutableStateOf(MusicLibraryTab.SONGS) }
    var audioSort by remember(category) { mutableStateOf(MusicSortOption.TITLE) }
    var showAudioSortMenu by remember { mutableStateOf(false) }
    var selectedAudioGroup by remember(category, audioTab) { mutableStateOf<String?>(null) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var pendingPlaylistTrack by remember { mutableStateOf<String?>(null) }
    var editingAudioMetadataPath by remember { mutableStateOf<String?>(null) }
    var audioMetaMap by remember(category) { mutableStateOf<Map<String, AudioTrackMeta>>(emptyMap()) }
    var audioMetaLoading by remember(category) { mutableStateOf(false) }
    var audioMetaIndexedCount by remember(category) { mutableIntStateOf(0) }
    var audioMetaTotalCount by remember(category) { mutableIntStateOf(0) }

    val unknownGroupLabel = stringResource(R.string.audio_unknown_group)

    LaunchedEffect(category, audioTab, audioSort, searching, uiState.categoryItems) {
        val needsMetadata = category == MediaCategory.AUDIO && (
            searching ||
                audioTab == MusicLibraryTab.ALBUMS ||
                audioTab == MusicLibraryTab.ARTISTS ||
                audioTab == MusicLibraryTab.GENRES ||
                audioSort == MusicSortOption.ARTIST ||
                audioSort == MusicSortOption.ALBUM
            )
        if (!needsMetadata) return@LaunchedEffect

        val allAudio = uiState.categoryItems
        if (allAudio.isEmpty()) return@LaunchedEffect

        // Fast-path: hydrate already-cached entries immediately without blocking UI
        val cachedHits = LinkedHashMap<String, AudioTrackMeta>()
        val missing = ArrayList<FileItem>()
        for (item in allAudio) {
            val existing = audioMetaMap[item.path]
            if (existing != null && existing.sizeBytes == item.size && existing.lastModified == item.lastModified) {
                continue
            }
            val cached = AudioMetadataCache.get(item)
            if (cached != null) {
                cachedHits[item.path] = cached
            } else {
                missing.add(item)
            }
        }
        if (cachedHits.isNotEmpty()) {
            audioMetaMap = audioMetaMap + cachedHits
        }
        if (missing.isEmpty()) {
            audioMetaLoading = false
            audioMetaIndexedCount = allAudio.size
            audioMetaTotalCount = allAudio.size
            return@LaunchedEffect
        }

        // Incremental chunked loading across the full library (zero permanent 400-track exclusion)
        val batchSize = 64
        audioMetaLoading = true
        audioMetaTotalCount = allAudio.size
        audioMetaIndexedCount = allAudio.size - missing.size
        val ctx = currentCoroutineContext()
        try {
            var offset = 0
            while (offset < missing.size) {
                ctx.ensureActive()
                val end = minOf(offset + batchSize, missing.size)
                val chunk = missing.subList(offset, end)
                val chunkLoaded = withContext(Dispatchers.IO) {
                    val out = LinkedHashMap<String, AudioTrackMeta>(chunk.size)
                    val mmr = MediaMetadataRetriever()
                    try {
                        for (item in chunk) {
                            coroutineContext.ensureActive()
                            val f = File(item.path)
                            val meta = runCatching {
                                mmr.setDataSource(item.path)
                                AudioTrackMeta(
                                    path = item.path,
                                    title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                                        ?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension,
                                    artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim(),
                                    album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim(),
                                    genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty().trim(),
                                    folderPath = f.parent.orEmpty(),
                                    folderName = f.parentFile?.name.orEmpty(),
                                    sizeBytes = item.size,
                                    lastModified = item.lastModified
                                )
                            }.getOrElse {
                                AudioTrackMeta(
                                    path = item.path,
                                    title = f.nameWithoutExtension,
                                    folderPath = f.parent.orEmpty(),
                                    folderName = f.parentFile?.name.orEmpty(),
                                    sizeBytes = item.size,
                                    lastModified = item.lastModified
                                )
                            }
                            AudioMetadataCache.put(item, meta)
                            out[item.path] = meta
                        }
                    } finally {
                        runCatching { mmr.release() }
                    }
                    out
                }
                audioMetaMap = audioMetaMap + chunkLoaded
                offset = end
                audioMetaIndexedCount = allAudio.size - (missing.size - offset)
                yield()
            }
        } finally {
            audioMetaLoading = false
        }
    }

    val title = when (category) {
        MediaCategory.IMAGES -> stringResource(R.string.cat_images)
        MediaCategory.AUDIO -> selectedAudioGroup ?: stringResource(R.string.cat_audio)
        MediaCategory.VIDEOS -> stringResource(R.string.cat_videos)
        MediaCategory.DOCUMENTS -> stringResource(R.string.cat_documents)
        MediaCategory.DOWNLOADS -> stringResource(R.string.cat_downloads)
        MediaCategory.ARCHIVES -> stringResource(R.string.cat_archives)
        MediaCategory.NEW_FILES -> stringResource(R.string.cat_new_files)
    }

    val baseItems = remember(category, uiState.categoryItems, query, audioMetaMap) {
        if (query.isBlank()) uiState.categoryItems
        else uiState.categoryItems.filter { item ->
            if (item.name.contains(query, ignoreCase = true)) return@filter true
            if (category == MediaCategory.AUDIO) {
                val meta = audioMetaMap[item.path]
                meta != null && (
                    meta.title.contains(query, ignoreCase = true) ||
                        meta.artist.contains(query, ignoreCase = true) ||
                        meta.album.contains(query, ignoreCase = true) ||
                        meta.genre.contains(query, ignoreCase = true)
                    )
            } else {
                false
            }
        }
    }

    val audioFilteredSongs = remember(category, baseItems, audioTab, audioSort, favoriteAudioPaths, audioPlayHistory, selectedAudioGroup, audioMetaMap, unknownGroupLabel) {
        if (category != MediaCategory.AUDIO) return@remember baseItems
        val byPath = baseItems.associateBy { it.path }
        val pool = when (audioTab) {
            MusicLibraryTab.FAVORITES -> baseItems.filter { it.path in favoriteAudioPaths }
            MusicLibraryTab.RECENTS -> {
                val ordered = audioPlayHistory.mapNotNull { byPath[it] }
                if (ordered.isNotEmpty()) ordered else baseItems.sortedByDescending { it.lastModified }.take(50)
            }
            MusicLibraryTab.ALBUMS -> if (selectedAudioGroup != null) {
                baseItems.filter { (audioMetaMap[it.path]?.album?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel) == selectedAudioGroup }
            } else baseItems
            MusicLibraryTab.ARTISTS -> if (selectedAudioGroup != null) {
                baseItems.filter { (audioMetaMap[it.path]?.artist?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel) == selectedAudioGroup }
            } else baseItems
            MusicLibraryTab.GENRES -> if (selectedAudioGroup != null) {
                baseItems.filter { (audioMetaMap[it.path]?.genre?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel) == selectedAudioGroup }
            } else baseItems
            MusicLibraryTab.FOLDERS -> if (selectedAudioGroup != null) {
                baseItems.filter { (File(it.path).parentFile?.name?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel) == selectedAudioGroup }
            } else baseItems
            else -> baseItems
        }
        when (audioSort) {
            MusicSortOption.TITLE -> pool.sortedBy { it.name.lowercase() }
            MusicSortOption.ARTIST -> pool.sortedBy { (audioMetaMap[it.path]?.artist ?: "~").lowercase() }
            MusicSortOption.ALBUM -> pool.sortedBy { (audioMetaMap[it.path]?.album ?: "~").lowercase() }
            MusicSortOption.RECENT -> pool.sortedByDescending { it.lastModified }
            MusicSortOption.SIZE -> pool.sortedByDescending { it.size }
        }
    }

    val audioGroups = remember(category, baseItems, audioTab, audioMetaMap, unknownGroupLabel) {
        if (category != MediaCategory.AUDIO) return@remember emptyList<Pair<String, List<FileItem>>>()
        val keySelector: (FileItem) -> String = when (audioTab) {
            MusicLibraryTab.ALBUMS -> { it -> audioMetaMap[it.path]?.album?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel }
            MusicLibraryTab.ARTISTS -> { it -> audioMetaMap[it.path]?.artist?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel }
            MusicLibraryTab.GENRES -> { it -> audioMetaMap[it.path]?.genre?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel }
            MusicLibraryTab.FOLDERS -> { it -> File(it.path).parentFile?.name?.ifBlank { unknownGroupLabel } ?: unknownGroupLabel }
            else -> return@remember emptyList()
        }
        baseItems.groupBy(keySelector).entries
            .sortedBy { it.key.lowercase() }
            .map { it.key to it.value }
    }

    val filtered = if (category == MediaCategory.AUDIO) audioFilteredSongs else baseItems
    val showAudioGroupList = category == MediaCategory.AUDIO &&
        selectedAudioGroup == null &&
        audioTab in setOf(MusicLibraryTab.ALBUMS, MusicLibraryTab.ARTISTS, MusicLibraryTab.GENRES, MusicLibraryTab.FOLDERS)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (selectionMode) {
                val totalSelectedBytes = remember(filtered, selectedCategoryPaths) {
                    filtered.filter { it.path in selectedCategoryPaths }.sumOf { it.size.coerceAtLeast(0L) }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(horizontal = 4.dp)
                ) {
                    IconButton(onClick = { selectedCategoryPaths = emptySet() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pluralStringResource(R.plurals.selected_count, selectedCategoryPaths.size, selectedCategoryPaths.size),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        Text(
                            text = FileTypeClassifier.formatBytes(totalSelectedBytes, userPrefs.sizeUnitBinary),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.mutedText,
                            maxLines = 1
                        )
                    }
                    IconButton(onClick = {
                        selectedCategoryPaths = if (selectedCategoryPaths.size == filtered.size) {
                            emptySet()
                        } else {
                            filtered.mapTo(HashSet()) { it.path }
                        }
                    }) {
                        Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.action_select_all))
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = ext.border)
            } else {
                SimpleTopBar(
                    title = if (showAudioGroupList) "$title (${audioGroups.size})" else "$title (${filtered.size})",
                    onBack = {
                        if (category == MediaCategory.AUDIO && selectedAudioGroup != null) {
                            selectedAudioGroup = null
                        } else {
                            onBack()
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                        }
                        if (category == MediaCategory.AUDIO) {
                            Box {
                                IconButton(onClick = { showAudioSortMenu = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                                }
                                DropdownMenu(
                                    expanded = showAudioSortMenu,
                                    onDismissRequest = { showAudioSortMenu = false }
                                ) {
                                    listOf(
                                        MusicSortOption.TITLE to R.string.audio_sort_title,
                                        MusicSortOption.ARTIST to R.string.audio_sort_artist,
                                        MusicSortOption.ALBUM to R.string.audio_sort_album,
                                        MusicSortOption.RECENT to R.string.audio_sort_recent,
                                        MusicSortOption.SIZE to R.string.audio_sort_size
                                    ).forEach { (opt, labelRes) ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(labelRes)) },
                                            trailingIcon = {
                                                if (audioSort == opt) {
                                                    Text("✓", color = accent)
                                                }
                                            },
                                            onClick = {
                                                audioSort = opt
                                                showAudioSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(onClick = onToggleViewMode) {
                            Icon(
                                imageVector = viewModeIcon(display.viewMode),
                                contentDescription = stringResource(viewModeLabelRes(display.viewMode))
                            )
                        }
                        IconButton(onClick = { showCustomizeDialog = true }) {
                            Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.action_customize_view))
                        }
                        IconButton(onClick = {
                            if (category == MediaCategory.AUDIO) MediaThumbnailLoader.refreshAudioArtwork()
                            onRefresh()
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                        }
                    }
                )
            }

            if (category == MediaCategory.AUDIO && !selectionMode) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    listOf(
                        MusicLibraryTab.SONGS to R.string.audio_tab_songs,
                        MusicLibraryTab.ALBUMS to R.string.audio_tab_albums,
                        MusicLibraryTab.ARTISTS to R.string.audio_tab_artists,
                        MusicLibraryTab.GENRES to R.string.audio_tab_genres,
                        MusicLibraryTab.FOLDERS to R.string.audio_tab_folders,
                        MusicLibraryTab.FAVORITES to R.string.audio_tab_favorites,
                        MusicLibraryTab.RECENTS to R.string.audio_tab_recents,
                        MusicLibraryTab.PLAYLISTS to R.string.audio_tab_playlists
                    ).forEach { (tab, labelRes) ->
                        FilterChip(
                            selected = audioTab == tab,
                            onClick = {
                                if (tab == MusicLibraryTab.PLAYLISTS) {
                                    pendingPlaylistTrack = null
                                    showPlaylistDialog = true
                                } else {
                                    audioTab = tab
                                    selectedAudioGroup = null
                                }
                            },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
                    }
                }
                if (audioMetaLoading) {
                    LinearProgressIndicator(
                        progress = {
                            if (audioMetaTotalCount > 0) (audioMetaIndexedCount.toFloat() / audioMetaTotalCount.toFloat()).coerceIn(0f, 1f)
                            else 0f
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(R.string.audio_meta_indexing_progress, audioMetaIndexedCount, audioMetaTotalCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                    )
                }
                if (!searching && audioTab == MusicLibraryTab.SONGS && selectedAudioGroup == null && uiState.categoryItems.isNotEmpty()) {
                    val smartPlaylists = remember(uiState.categoryItems, favoriteAudioPaths, audioPlayHistory, audioPlayCounts) {
                        SmartPlaylistEngine.compute(
                            allAudio = uiState.categoryItems,
                            favoritePaths = favoriteAudioPaths,
                            playHistory = audioPlayHistory,
                            playCounts = audioPlayCounts
                        ).filter { it.items.isNotEmpty() }
                    }
                    if (smartPlaylists.isNotEmpty() || hasSavedAudioQueue) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            if (hasSavedAudioQueue) {
                                FilterChip(
                                    selected = false,
                                    onClick = onRestoreLastQueue,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Restore,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.audio_restore_last_queue), maxLines = 1) }
                                )
                            }
                            smartPlaylists.forEach { sp ->
                                val labelRes = when (sp.id) {
                                    SmartPlaylistId.FAVORITES -> R.string.audio_smart_favorites
                                    SmartPlaylistId.MOST_PLAYED -> R.string.audio_smart_most_played
                                    SmartPlaylistId.RECENTLY_PLAYED -> R.string.audio_smart_recently_played
                                    SmartPlaylistId.RECENTLY_ADDED -> R.string.audio_smart_recently_added
                                }
                                FilterChip(
                                    selected = false,
                                    onClick = { onPlayQueue(sp.items.map { it.path }, 0) },
                                    label = {
                                        Text("${stringResource(labelRes)} (${sp.items.size})", maxLines = 1)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (searching) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    shape = TodFilesRadius.Pill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            if (!showAudioGroupList && display.viewMode == ViewMode.DETAILED && filtered.isNotEmpty() && !uiState.isLoading) {
                FluentDetailedTableHeader()
                HorizontalDivider(thickness = 1.dp, color = ext.border)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pinchToZoomViewMode(
                        currentSettings = userPrefs.displaySettings,
                        enabled = !showAudioGroupList && !selectionMode && filtered.isNotEmpty(),
                        onLivePreview = { livePinchDisplay = it },
                        onCommitSettings = { committed ->
                            livePinchDisplay = null
                            onUpdateDisplaySettings(committed, null)
                        }
                    )
            ) {
                when {
                    uiState.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    showAudioGroupList -> {
                        if (audioGroups.isEmpty()) {
                            Text(
                                text = stringResource(if (searching) R.string.empty_search else R.string.empty_folder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ext.mutedText,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else {
                            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                                items(audioGroups, key = { it.first }) { (groupName, groupItems) ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedAudioGroup = groupName }
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    ) {
                                        if (audioTab == MusicLibraryTab.FOLDERS) {
                                            Icon(
                                                imageVector = Icons.Filled.Folder,
                                                contentDescription = null,
                                                tint = TodFilesColors.FolderAmber,
                                                modifier = Modifier.size(36.dp)
                                            )
                                        } else if (audioTab == MusicLibraryTab.ALBUMS && groupName != unknownGroupLabel) {
                                            AudioAlbumArtwork(groupName, groupItems)
                                        } else {
                                            AudioVinylPlaceholder(
                                                accentColor = TodFilesColors.EncoreTeal,
                                                size = 38.dp
                                            )
                                        }
                                        Spacer(Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = groupName,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${groupItems.size} · ${FileTypeClassifier.formatBytes(groupItems.sumOf { it.size }, userPrefs.sizeUnitBinary)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ext.mutedText
                                            )
                                        }
                                        IconButton(
                                            onClick = { onPlayQueue(groupItems.map { it.path }, 0) }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.MusicNote,
                                                contentDescription = stringResource(R.string.cd_play_pause),
                                                tint = TodFilesColors.EncoreTeal
                                            )
                                        }
                                    }
                                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                                }
                            }
                        }
                    }
                    filtered.isEmpty() -> Text(
                        text = stringResource(if (searching) R.string.empty_search else R.string.empty_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.mutedText,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    DisplayLayoutMath.isGridMode(display.viewMode) -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val cols = DisplayLayoutMath.resolveGridColumns(
                                mode = display.viewMode,
                                availableWidthDp = (maxWidth.value - 24f).coerceAtLeast(240f),
                                iconScalePercent = display.iconScalePercent,
                                spacingDp = display.itemSpacingDp,
                                manualColumns = display.manualColumns
                            )
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(cols),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (selectionMode) 96.dp else 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(spacingDp),
                                verticalArrangement = Arrangement.spacedBy(spacingDp)
                            ) {
                                items(filtered, key = { it.path }) { item ->
                                    val isSel = item.path in selectedCategoryPaths
                                    val onCardClick = {
                                        if (selectionMode) toggleCategorySelect(item.path)
                                        else onOpenItem(item, filtered)
                                    }
                                    when (display.viewMode) {
                                        ViewMode.GALLERY -> FileGalleryCard(
                                            item = item,
                                            isSelected = isSel,
                                            showExtensions = userPrefs.showExtensions,
                                            useBinaryUnits = userPrefs.sizeUnitBinary,
                                            displaySettings = display,
                                            onClick = onCardClick,
                                            onLongClick = { toggleCategorySelect(item.path) }
                                        )
                                        ViewMode.MOSAIC -> FileMosaicTile(
                                            item = item,
                                            isSelected = isSel,
                                            showExtensions = userPrefs.showExtensions,
                                            displaySettings = display,
                                            onClick = onCardClick,
                                            onLongClick = { toggleCategorySelect(item.path) }
                                        )
                                        else -> FileGridTile(
                                            item = item,
                                            isSelected = isSel,
                                            showExtensions = userPrefs.showExtensions,
                                            useBinaryUnits = userPrefs.sizeUnitBinary,
                                            displaySettings = display,
                                            onClick = onCardClick,
                                            onLongClick = { toggleCategorySelect(item.path) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = if (selectionMode) 96.dp else 16.dp),
                            verticalArrangement = Arrangement.spacedBy(
                                if (display.viewMode == ViewMode.COMPACT_LIST) (spacingDp * 0.25f) else (spacingDp * 0.5f)
                            )
                        ) {
                            items(filtered, key = { it.path }) { item ->
                                val isSel = item.path in selectedCategoryPaths
                                if (category == MediaCategory.AUDIO) {
                                    val isFav = item.path in favoriteAudioPaths
                                    var rowMenu by remember { mutableStateOf(false) }
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            FileListRow(
                                                item = item,
                                                isSelected = isSel,
                                                selectionMode = selectionMode,
                                                showExtensions = userPrefs.showExtensions,
                                                showDetailedMeta = display.viewMode == ViewMode.DETAILED,
                                                useBinaryUnits = userPrefs.sizeUnitBinary,
                                                dateFormatStyle = userPrefs.dateFormatStyle,
                                                displaySettings = display,
                                                onClick = {
                                                    if (selectionMode) toggleCategorySelect(item.path)
                                                    else onOpenItem(item, filtered)
                                                },
                                                onLongClick = { toggleCategorySelect(item.path) }
                                            )
                                        }
                                        if (!selectionMode) {
                                            IconButton(onClick = { onToggleFavoriteAudio(item.path) }) {
                                                Icon(
                                                    imageVector = if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                                    contentDescription = stringResource(R.string.audio_favorite_toggle),
                                                    tint = if (isFav) TodFilesColors.EncoreTeal else ext.mutedText,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Box {
                                                IconButton(onClick = { rowMenu = true }) {
                                                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more), modifier = Modifier.size(20.dp))
                                                }
                                                DropdownMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.audio_play_next_action)) },
                                                        onClick = { rowMenu = false; onPlayNext(item.path) }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.audio_add_to_queue_action)) },
                                                        onClick = { rowMenu = false; onAddToQueue(item.path) }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.playlist_add_track)) },
                                                        leadingIcon = { Icon(Icons.Filled.PlaylistAdd, contentDescription = null) },
                                                        onClick = {
                                                            rowMenu = false
                                                            pendingPlaylistTrack = item.path
                                                            showPlaylistDialog = true
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.audio_tags_title)) },
                                                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                                        onClick = {
                                                            rowMenu = false
                                                            editingAudioMetadataPath = item.path
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.audio_show_in_folder)) },
                                                        leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                                        onClick = { rowMenu = false; onShowInFolder(item.path) }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.action_share)) },
                                                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                                                        onClick = { rowMenu = false; onShareItems(listOf(item.path)) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    FileListRow(
                                        item = item,
                                        isSelected = isSel,
                                        selectionMode = selectionMode,
                                        showExtensions = userPrefs.showExtensions,
                                        showDetailedMeta = display.viewMode == ViewMode.DETAILED,
                                        useBinaryUnits = userPrefs.sizeUnitBinary,
                                        dateFormatStyle = userPrefs.dateFormatStyle,
                                        displaySettings = display,
                                        onClick = {
                                            if (selectionMode) toggleCategorySelect(item.path)
                                            else onOpenItem(item, filtered)
                                        },
                                        onLongClick = { toggleCategorySelect(item.path) }
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                            }
                        }
                    }
                }
                livePinchDisplay?.let { preview ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "${stringResource(viewModeLabelRes(preview.viewMode))} · ${preview.iconScalePercent}%",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Multi-Select Management Floating Pill Dock in CategoryScreen
        if (selectionMode) {
            val selectedList = selectedCategoryPaths.toList()
            val singleItem = if (selectedList.size == 1) filtered.firstOrNull { it.path == selectedList.first() } else null
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 14.dp)
                    .fillMaxWidth()
                    .then(
                        if (ext.isPaperTheme) Modifier.paperCardSurface(24.dp, "category_selection_bar")
                        else Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surface)
                    )
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                if (onCopyMoveTo != null) {
                    CategoryDockAction(Icons.Filled.ContentCopy, stringResource(R.string.action_copy_to)) {
                        copyMoveTarget = selectedList to false
                    }
                    CategoryDockAction(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.action_move_to)) {
                        copyMoveTarget = selectedList to true
                    }
                }
                if (singleItem != null) {
                    CategoryDockAction(Icons.Filled.DriveFileRenameOutline, stringResource(R.string.action_rename)) {
                        renameTarget = singleItem
                    }
                    CategoryDockAction(Icons.Filled.FolderOpen, stringResource(R.string.audio_show_in_folder)) {
                        val p = singleItem.path
                        selectedCategoryPaths = emptySet()
                        onShowInFolder(p)
                    }
                    CategoryDockAction(Icons.Filled.Info, stringResource(R.string.action_info_short)) {
                        propertiesTarget = singleItem
                    }
                }
                CategoryDockAction(Icons.Filled.Share, stringResource(R.string.action_share)) {
                    onShareItems(selectedList)
                }
                CategoryDockAction(
                    icon = Icons.Filled.Delete,
                    label = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error
                ) {
                    val decision = DeletePolicyResolver.resolve(
                        moveToTrashByDefault = userPrefs.moveToTrashByDefault,
                        confirmTrashDelete = userPrefs.confirmTrashDelete
                    )
                    if (!decision.shouldPrompt) {
                        selectedCategoryPaths = emptySet()
                        onDeleteItems(selectedList, decision.permanent)
                    } else {
                        deleteConfirmPaths = selectedList
                    }
                }
            }
        }
    }

    renameTarget?.let { item ->
        TextInputDialog(
            title = stringResource(R.string.action_rename),
            initialValue = item.name,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                selectedCategoryPaths = emptySet()
                onRenameItem(item.path, newName)
            }
        )
    }

    copyMoveTarget?.let { (paths, isMove) ->
        if (onCopyMoveTo != null) {
            val defaultDir = File(paths.first()).parent
                ?: uiState.volumes.firstOrNull { it.isPrimary }?.path
                ?: android.os.Environment.getExternalStorageDirectory().absolutePath
            UniversalPickerDialog(
                mode = PickerMode.FOLDER,
                title = stringResource(if (isMove) R.string.action_move_to else R.string.action_copy_to),
                initialPath = defaultDir,
                volumes = uiState.volumes,
                bookmarks = userPrefs.bookmarks,
                recentPaths = userPrefs.recentFolderPaths,
                requireWritable = true,
                onDismiss = { copyMoveTarget = null },
                onConfirmPaths = { chosen ->
                    copyMoveTarget = null
                    chosen.firstOrNull()?.let { dest ->
                        selectedCategoryPaths = emptySet()
                        onCopyMoveTo(paths, File(dest), isMove)
                    }
                }
            )
        }
    }

    deleteConfirmPaths?.let { paths ->
        AlertDialog(
            onDismissRequest = { deleteConfirmPaths = null },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete)) },
            text = {
                Text(
                    pluralStringResource(
                        if (userPrefs.moveToTrashByDefault) R.plurals.confirm_move_to_trash
                        else R.plurals.confirm_delete_permanently,
                        paths.size,
                        paths.size
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirmPaths = null
                    selectedCategoryPaths = emptySet()
                    onDeleteItems(paths, !userPrefs.moveToTrashByDefault)
                }) {
                    Text(
                        stringResource(
                            if (userPrefs.moveToTrashByDefault) R.string.action_move_to_trash
                            else R.string.action_delete_permanently
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmPaths = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    propertiesTarget?.let { item ->
        val copiedLabel = stringResource(R.string.checksum_copied)
        PropertiesDialog(
            item = item,
            sha256 = propertiesSha,
            onDismiss = { propertiesTarget = null },
            useBinaryUnits = userPrefs.sizeUnitBinary,
            dateFormatStyle = userPrefs.dateFormatStyle,
            isBookmarked = item.path in userPrefs.bookmarks,
            onToggleBookmark = {},
            metadataEntries = propertiesMeta,
            onCopied = { onNotify(copiedLabel) }
        )
    }

    if (showCustomizeDialog) {
        DisplayCustomizationDialog(
            globalSettings = userPrefs.displaySettings,
            previewItems = filtered,
            onApply = onUpdateDisplaySettings,
            onReset = onResetDisplaySettings,
            onDismiss = { showCustomizeDialog = false }
        )
    }

    if (showPlaylistDialog) {
        PlaylistDialog(
            playlists = playlists,
            pendingTrackToAdd = pendingPlaylistTrack,
            volumes = uiState.volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            onSavePlaylists = onSavePlaylists,
            onPlayQueue = onPlayQueue,
            onNotify = onNotify,
            onDismiss = {
                showPlaylistDialog = false
                pendingPlaylistTrack = null
            }
        )
    }

    editingAudioMetadataPath?.let { targetPath ->
        AudioMetadataDialog(
            filePath = targetPath,
            onSaved = { saved ->
                onAudioTagsSaved(saved)
            },
            onNotify = onNotify,
            onDismiss = { editingAudioMetadataPath = null }
        )
    }
}

@Composable
private fun CategoryDockAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
fun AppsScreen(
    uiState: BrowserUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadPackageFiles: (Boolean) -> Unit,
    onCancelPackageFiles: () -> Unit,
    onInspectInstalledApp: (AppEntry) -> Unit,
    onInspectPackageFile: (String) -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onBackup: (AppEntry) -> Unit,
    onInfo: (AppEntry) -> Unit,
    onUninstall: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    useBinaryUnits: Boolean = true,
    onShareApp: ((AppEntry) -> Unit)? = null
) {
    val ext = LocalTodFilesColors.current
    var tabIndex by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

    val isPackageTab = tabIndex == 3
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(isPackageTab, owner) {
        if (isPackageTab) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                onLoadPackageFiles(false)
                try {
                    awaitCancellation()
                } finally {
                    onCancelPackageFiles()
                }
            }
        }
    }
    val cacheReader = remember(context) { AppCacheStats(context.applicationContext) }
    val cacheSizes = remember { mutableStateMapOf<String, Long>() }
    var hasUsageAccess by remember { mutableStateOf(false) }
    var cacheReading by remember { mutableStateOf(false) }
    var cacheRefresh by remember { mutableIntStateOf(0) }
    var cacheActionMessage by remember { mutableStateOf<Int?>(null) }
    val accessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        cacheRefresh++
    }
    val cleanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        cacheActionMessage = if (result.resultCode == Activity.RESULT_OK) {
            R.string.apps_cache_system_completed
        } else if (result.resultCode == Activity.RESULT_CANCELED) {
            R.string.apps_cache_system_cancelled
        } else R.string.apps_cache_system_failed
        cacheRefresh++
    }
    // Query current values only while the installed-apps screen is resumed.
    // Returning from Settings or cleanup starts a fresh measurement without background polling.
    LaunchedEffect(tabIndex == 3, uiState.apps, cacheRefresh, owner) {
        if (tabIndex == 3) {
            cacheSizes.clear()
            cacheReading = false
            return@LaunchedEffect
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            cacheSizes.clear()
            hasUsageAccess = cacheReader.hasUsageAccess()
            if (hasUsageAccess) {
                cacheReading = true
                try {
                    for (app in uiState.apps) {
                        currentCoroutineContext().ensureActive()
                        if (!cacheReader.hasUsageAccess()) {
                            hasUsageAccess = false
                            cacheSizes.clear()
                            break
                        }
                        cacheReader.cacheBytes(app.packageName)?.let { cacheSizes[app.packageName] = it }
                    }
                } finally {
                    cacheReading = false
                }
            }
        }
    }

    val filtered = remember(uiState.apps, tabIndex, query) {
        uiState.apps.filter { app ->
            val tabMatch = when (tabIndex) {
                0 -> !app.isSystemApp
                1 -> app.isSystemApp
                else -> true
            }
            val qMatch = query.isBlank() || app.label.contains(query, true) || app.packageName.contains(query, true)
            tabMatch && qMatch
        }
    }

    val filteredPackages = remember(uiState.packageFiles, query) {
        uiState.packageFiles.filter { pkg ->
            query.isBlank() ||
                pkg.displayName.contains(query, true) ||
                pkg.appLabel.orEmpty().contains(query, true) ||
                pkg.packageName.orEmpty().contains(query, true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        SimpleTopBar(
            title = stringResource(R.string.cat_apps),
            onBack = onBack,
            actions = {
                IconButton(onClick = { showSearch = !showSearch; if (!showSearch) query = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                }
                IconButton(onClick = {
                    if (tabIndex == 3) onLoadPackageFiles(true) else { cacheRefresh++; onRefresh() }
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
            }
        )
        TabRow(
            selectedTabIndex = tabIndex,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            listOf(
                R.string.apps_tab_user,
                R.string.apps_tab_system,
                R.string.apps_tab_all,
                R.string.apps_tab_apks
            ).forEachIndexed { idx, resId ->
                Tab(
                    selected = tabIndex == idx,
                    onClick = { tabIndex = idx },
                    text = {
                        Text(
                            text = stringResource(resId),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
        if (tabIndex != 3) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                if (hasUsageAccess) {
                    Text(
                        stringResource(
                            R.string.apps_cache_known,
                            FileTypeClassifier.formatBytes(cacheSizes.values.sum(), useBinaryUnits),
                            cacheSizes.size, uiState.apps.size
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (cacheReading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.apps_cache_access_explanation), style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            try {
                                accessLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                            } catch (_: android.content.ActivityNotFoundException) {
                                cacheActionMessage = R.string.apps_cache_action_unavailable
                            } catch (_: SecurityException) {
                                cacheActionMessage = R.string.apps_cache_action_unavailable
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.apps_cache_usage_access)) }
                    TextButton(
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager(),
                        onClick = {
                            try {
                                // Android owns the confirmation and clears only the cache it supports.
                                cleanLauncher.launch(Intent(StorageManager.ACTION_CLEAR_APP_CACHE))
                            } catch (_: android.content.ActivityNotFoundException) {
                                cacheActionMessage = R.string.apps_cache_action_unavailable
                            } catch (_: SecurityException) {
                                cacheActionMessage = R.string.apps_cache_action_unavailable
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.apps_cache_clear_external)) }
                }
                Text(stringResource(R.string.apps_cache_clear_explanation), style = MaterialTheme.typography.labelSmall)
                cacheActionMessage?.let { Text(stringResource(it), style = MaterialTheme.typography.labelSmall) }
            }
        } else if (uiState.packageFilesLoading && uiState.packageFiles.isNotEmpty()) {
            val completed = uiState.packageFiles.count { !it.inspectionPending }
            LinearProgressIndicator(
                progress = { completed.toFloat() / uiState.packageFiles.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth()
            )
            Text(stringResource(R.string.pkg_scan_progress, completed, uiState.packageFiles.size),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall)
        }
        if (showSearch) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                shape = TodFilesRadius.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                tabIndex == 3 && uiState.packageFilesLoading && filteredPackages.isEmpty() -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                tabIndex == 3 && filteredPackages.isEmpty() -> {
                    Text(
                        text = stringResource(if (showSearch) R.string.empty_search else R.string.pkg_no_files_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.mutedText,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                tabIndex == 3 -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(filteredPackages, key = { it.sourcePath }) { pkg ->
                            PackageFileRow(
                                pkg = pkg,
                                useBinaryUnits = useBinaryUnits,
                                onClick = { onInspectPackageFile(pkg.sourcePath) }
                            )
                            HorizontalDivider(thickness = 1.dp, color = ext.border)
                        }
                    }
                }
                uiState.isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                else -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(filtered, key = { it.packageName }) { app ->
                            AppListRow(
                                app = app,
                                cacheBytes = cacheSizes[app.packageName],
                                showCache = hasUsageAccess,
                                useBinaryUnits = useBinaryUnits,
                                onInspect = { onInspectInstalledApp(app) },
                                onLaunch = { onLaunch(app) },
                                onBackup = { onBackup(app) },
                                onShare = onShareApp?.let { cb -> { cb(app) } },
                                onInfo = { onInfo(app) },
                                onUninstall = { onUninstall(app) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackageFileRow(
    pkg: PackageInspectionSummary,
    useBinaryUnits: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var iconBitmap by remember(pkg.sourcePath, pkg.packageName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pkg.sourcePath, pkg.packageName) {
        iconBitmap = MediaThumbnailLoader.loadPackageFileIcon(pkg.sourcePath, context, 192)
            ?: pkg.packageName?.takeIf { it.isNotBlank() }?.let {
                MediaThumbnailLoader.loadAppIcon(context, it, 192)
            }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("pkg_row_${pkg.displayName}")
    ) {
        if (iconBitmap != null && !iconBitmap!!.isRecycled) {
            Image(
                bitmap = iconBitmap!!.asImageBitmap(),
                contentDescription = pkg.appLabel ?: pkg.displayName,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
            )
        } else {
            HyperOsSquircleBadge(
                icon = Icons.Filled.Android,
                color = TodFilesColors.ApkGreen,
                contentDescription = null,
                size = 46.dp,
                solidFill = true
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = pkg.appLabel?.takeIf { it.isNotBlank() } ?: pkg.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            if (pkg.inspectionPending) {
                Text(stringResource(R.string.pkg_scan_pending), style = MaterialTheme.typography.labelSmall)
            } else if (pkg.badges.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                PackageBadgeRow(badges = pkg.badges, maxVisible = 2)
            }
            Spacer(Modifier.height(2.dp))
            val meta = buildString {
                pkg.versionName?.takeIf { it.isNotBlank() }?.let { append("v$it · ") }
                append(FileTypeClassifier.formatBytes(pkg.fileSizeBytes, useBinaryUnits))
                if (pkg.splits.isNotEmpty()) {
                    append(" · ${pkg.splits.size} splits")
                }
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = ext.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!pkg.packageName.isNullOrBlank()) {
                Text(
                    text = pkg.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AppListRow(
    app: AppEntry,
    cacheBytes: Long?,
    showCache: Boolean,
    useBinaryUnits: Boolean,
    onInspect: () -> Unit,
    onLaunch: () -> Unit,
    onBackup: () -> Unit,
    onShare: (() -> Unit)? = null,
    onInfo: () -> Unit,
    onUninstall: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var iconBitmap by remember(app.packageName) { mutableStateOf<Bitmap?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    val resolvedBadges = remember(app) {
        if (app.badges.isNotEmpty()) app.badges else PackageBadgeResolver.resolveForInstalledApp(app)
    }

    LaunchedEffect(app.packageName) {
        iconBitmap = MediaThumbnailLoader.loadAppIcon(context, app.packageName)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onInspect() }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("app_row_${app.packageName}")
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap!!.asImageBitmap(),
                contentDescription = app.label,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
            )
        } else {
            HyperOsSquircleBadge(
                icon = Icons.Filled.Android,
                color = TodFilesColors.ApkGreen,
                contentDescription = null,
                size = 46.dp,
                solidFill = true
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (resolvedBadges.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                PackageBadgeRow(badges = resolvedBadges, maxVisible = 2)
            }
            Spacer(Modifier.height(2.dp))
            val meta = buildString {
                append("v${app.versionName} · ${FileTypeClassifier.formatBytes(app.apkSize, useBinaryUnits)}")
                if (app.splitCount > 0) append(" · +${app.splitCount} split")
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = ext.mutedText,
                maxLines = 1
            )
            if (showCache) {
                Text(
                    stringResource(R.string.apps_cache_row, cacheBytes?.let {
                        FileTypeClassifier.formatBytes(it, useBinaryUnits)
                    } ?: stringResource(R.string.apps_cache_unknown)),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
            }
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = ext.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_properties)) },
                    leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    onClick = { menuExpanded = false; onInspect() }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.app_launch)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null) },
                    onClick = { menuExpanded = false; onLaunch() }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.app_backup)) },
                    leadingIcon = { Icon(Icons.Filled.Save, contentDescription = null) },
                    onClick = { menuExpanded = false; onBackup() }
                )
                if (onShare != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.app_share_apk)) },
                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                        onClick = { menuExpanded = false; onShare() }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.app_info)) },
                    leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    onClick = { menuExpanded = false; onInfo() }
                )
                if (!app.isSystemApp) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.app_uninstall)) },
                        leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                        onClick = { menuExpanded = false; onUninstall() }
                    )
                }
            }
        }
    }
}

@Composable
fun AnalysisScreen(
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onBack: () -> Unit,
    onRescan: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onOpenFolder: (String) -> Unit,
    onCleanEmpty: (List<FileItem>) -> Unit,
    modifier: Modifier = Modifier,
    onCancelAnalysis: () -> Unit = {},
    onDeleteItems: (List<String>, Boolean) -> Unit = { _, _ -> }
) {
    val ext = LocalTodFilesColors.current
    val report = uiState.analysisReport
    val progress = uiState.analysisProgress
    var activeTab by remember { mutableIntStateOf(0) }
    var groupBy by remember { mutableStateOf(AnalysisGroupBy.SIZE) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmPermanent by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { onCancelAnalysis() }
    }

    fun colorForKey(key: String): Color = when (key) {
        "images" -> TodFilesColors.CategoryImages
        "videos" -> TodFilesColors.CategoryVideos
        "audio" -> TodFilesColors.CategoryAudio
        "documents" -> TodFilesColors.CategoryDocuments
        "archives" -> TodFilesColors.CategoryArchives
        "apps" -> TodFilesColors.CategoryApps
        else -> TodFilesColors.UnknownGray
    }

    fun labelResForKey(key: String): Int = when (key) {
        "images" -> R.string.cat_images
        "videos" -> R.string.cat_videos
        "audio" -> R.string.cat_audio
        "documents" -> R.string.cat_documents
        "archives" -> R.string.cat_archives
        "apps" -> R.string.cat_apks
        else -> R.string.cat_other
    }

    fun toggleSelect(path: String) {
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }

    fun sortForAnalysis(list: List<FileItem>): List<FileItem> = when (groupBy) {
        AnalysisGroupBy.SIZE -> list.sortedByDescending { it.size }
        AnalysisGroupBy.CATEGORY -> list.sortedWith(compareBy({ it.kind.name }, { -it.size }))
        AnalysisGroupBy.LOCATION -> list.sortedWith(compareBy({ File(it.path).parent.orEmpty() }, { -it.size }))
    }

    val analysisAccent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        SimpleTopBar(
            title = stringResource(R.string.cat_analysis),
            onBack = {
                onCancelAnalysis()
                onBack()
            },
            actions = {
                if (selectedPaths.isNotEmpty()) {
                    TextButton(onClick = { selectedPaths = emptySet() }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
                IconButton(onClick = {
                    selectedPaths = emptySet()
                    onRescan()
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.analysis_rescan))
                }
            }
        )
        when {
            uiState.isAnalyzing -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize().padding(32.dp)
                ) {
                    CircularProgressIndicator(color = analysisAccent)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (progress.phase == AnalysisPhase.HASHING_DUPLICATES) {
                            stringResource(
                                R.string.analysis_hashing_progress,
                                progress.duplicateCandidatesChecked,
                                progress.duplicateCandidatesTotal
                            )
                        } else {
                            stringResource(
                                R.string.analysis_scan_progress,
                                progress.scannedFiles,
                                FileTypeClassifier.formatBytes(progress.scannedBytes, userPrefs.sizeUnitBinary)
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.mutedText
                    )
                    if (progress.phase == AnalysisPhase.HASHING_DUPLICATES && progress.duplicateCandidatesTotal > 0) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = {
                                (progress.duplicateCandidatesChecked.toFloat() / progress.duplicateCandidatesTotal.toFloat()).coerceIn(0f, 1f)
                            },
                            color = analysisAccent,
                            trackColor = if (ext.isPaperTheme) ext.progressTrack else ext.border,
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = onCancelAnalysis, modifier = Modifier.testTag("analysis_cancel_btn")) {
                        Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            report == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = onRescan, shape = TodFilesRadius.Pill) { Text(stringResource(R.string.analysis_rescan)) }
                }
            }
            else -> {
                TabRow(
                    selectedTabIndex = activeTab,
                    containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        text = { Text(stringResource(R.string.analysis_tab_overview), maxLines = 1) }
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        text = {
                            Text(
                                "${stringResource(R.string.analysis_tab_duplicates)} (${report.duplicateGroups.size})",
                                maxLines = 1
                            )
                        }
                    )
                    Tab(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        text = {
                            val totalEmpty = report.emptyFiles.size + report.emptyFolders.size
                            Text("${stringResource(R.string.analysis_tab_empty)} ($totalEmpty)", maxLines = 1)
                        }
                    )
                    Tab(
                        selected = activeTab == 3,
                        onClick = { activeTab = 3 },
                        text = { Text("${stringResource(R.string.analysis_tab_old)} (${report.oldFiles.size})", maxLines = 1) }
                    )
                }

                if (activeTab == 0 || activeTab == 3) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        listOf(
                            AnalysisGroupBy.SIZE to R.string.sort_size,
                            AnalysisGroupBy.CATEGORY to R.string.group_category,
                            AnalysisGroupBy.LOCATION to R.string.analysis_group_location
                        ).forEach { (mode, labelRes) ->
                            FilterChip(
                                selected = groupBy == mode,
                                onClick = { groupBy = mode },
                                label = { Text(stringResource(labelRes), maxLines = 1) }
                            )
                        }
                    }
                }

                when (activeTab) {
                    0 -> LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "analysis_breakdown")
                                        else Modifier.clip(TodFilesRadius.OneUiCard).border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                                    )
                                    .padding(18.dp)
                            ) {
                                Text(stringResource(R.string.analysis_breakdown), style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(
                                        R.string.analysis_summary,
                                        FileTypeClassifier.formatBytes(report.totalScannedBytes, userPrefs.sizeUnitBinary),
                                        report.totalFileCount,
                                        report.totalFolderCount
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.mutedText
                                )
                                if (report.scannedVolumeLabels.isNotEmpty()) {
                                    Text(
                                        text = report.scannedVolumeLabels.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = analysisAccent
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                                val total = report.totalScannedBytes.coerceAtLeast(1L).toFloat()
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(20.dp)
                                        .clip(TodFilesRadius.Pill)
                                        .background(ext.border)
                                ) {
                                    var startX = 0f
                                    report.categoryStats.forEach { stat ->
                                        val w = (stat.bytes.toFloat() / total) * size.width
                                        if (w > 1f) {
                                            drawRoundRect(
                                                color = colorForKey(stat.colorKey),
                                                topLeft = Offset(startX, 0f),
                                                size = Size(w, size.height),
                                                cornerRadius = CornerRadius(4f, 4f)
                                            )
                                            startX += w
                                        }
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                report.categoryStats.forEach { stat ->
                                    val pct = ((stat.bytes.toFloat() / total) * 100f).toInt()
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                                    ) {
                                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(colorForKey(stat.colorKey)))
                                        Spacer(Modifier.width(10.dp))
                                        Text(stringResource(labelResForKey(stat.colorKey)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        Text(
                                            text = "${stat.fileCount} · ${FileTypeClassifier.formatBytes(stat.bytes, userPrefs.sizeUnitBinary)} ($pct%)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.mutedText
                                        )
                                    }
                                }
                            }
                        }

                        item { Text(stringResource(R.string.analysis_largest_folders), style = MaterialTheme.typography.titleMedium) }
                        items(report.largestFolders, key = { it.path }) { folder ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onOpenFolder(folder.path) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                HyperOsSquircleBadge(
                                    icon = Icons.Filled.Folder,
                                    color = TodFilesColors.FolderAmber,
                                    contentDescription = null,
                                    size = 40.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(folder.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        pluralStringResource(R.plurals.file_count, folder.fileCount, folder.fileCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.mutedText
                                    )
                                }
                                Text(FileTypeClassifier.formatBytes(folder.size, userPrefs.sizeUnitBinary), style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        item { Text(stringResource(R.string.analysis_largest_files), style = MaterialTheme.typography.titleMedium) }
                        items(sortForAnalysis(report.largestFiles), key = { it.path }) { fileItem ->
                            FileListRow(
                                item = fileItem,
                                isSelected = fileItem.path in selectedPaths,
                                selectionMode = selectedPaths.isNotEmpty(),
                                showExtensions = true,
                                useBinaryUnits = userPrefs.sizeUnitBinary,
                                dateFormatStyle = userPrefs.dateFormatStyle,
                                onClick = {
                                    if (selectedPaths.isNotEmpty()) toggleSelect(fileItem.path) else onOpenFile(fileItem)
                                },
                                onLongClick = { toggleSelect(fileItem.path) }
                            )
                        }
                    }

                    1 -> if (report.duplicateGroups.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.analysis_no_duplicates), color = ext.mutedText)
                        }
                    } else {
                        val totalReclaimable = remember(report.duplicateGroups) {
                            report.duplicateGroups.sumOf { it.reclaimableBytes }
                        }
                        val extraDuplicatePaths = remember(report.duplicateGroups) {
                            report.duplicateGroups.flatMap { group ->
                                group.files
                                    .sortedWith(
                                        compareBy<FileItem> { it.lastModified }
                                            .thenBy { it.path.length }
                                            .thenBy { it.path }
                                    )
                                    .drop(1)
                                    .map { it.path }
                            }
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            item(key = "dup_smart_header") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "analysis_dup_summary")
                                            else Modifier.clip(TodFilesRadius.OneUiCard).border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                                        )
                                        .padding(14.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(
                                                R.string.analysis_duplicates_summary,
                                                report.duplicateGroups.size,
                                                FileTypeClassifier.formatBytes(totalReclaimable, userPrefs.sizeUnitBinary)
                                            ),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(
                                        onClick = {
                                            val extrasSet = extraDuplicatePaths.toSet()
                                            selectedPaths = if (extrasSet.isNotEmpty() && selectedPaths.containsAll(extrasSet)) {
                                                selectedPaths - extrasSet
                                            } else {
                                                selectedPaths + extrasSet
                                            }
                                        }
                                    ) {
                                        Text(
                                            text = stringResource(R.string.analysis_select_extra_duplicates),
                                            color = analysisAccent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            items(report.duplicateGroups, key = { it.sha256 }) { group ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "dup_${group.sha256}")
                                            else Modifier.clip(TodFilesRadius.OneUiCard).border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                                        )
                                        .padding(12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(
                                                R.string.analysis_dup_group_title,
                                                group.files.size,
                                                FileTypeClassifier.formatBytes(group.fileSize, userPrefs.sizeUnitBinary)
                                            ),
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.analysis_reclaimable,
                                                FileTypeClassifier.formatBytes(group.reclaimableBytes, userPrefs.sizeUnitBinary)
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = analysisAccent
                                        )
                                    }
                                    Text(
                                        text = "SHA-256: ${group.sha256.take(16)}…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.mutedText
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    group.files.forEach { file ->
                                        FileListRow(
                                            item = file,
                                            isSelected = file.path in selectedPaths,
                                            selectionMode = true,
                                            showExtensions = true,
                                            useBinaryUnits = userPrefs.sizeUnitBinary,
                                            dateFormatStyle = userPrefs.dateFormatStyle,
                                            onClick = { toggleSelect(file.path) },
                                            onLongClick = { onOpenFile(file) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        if (report.emptyFolders.isNotEmpty()) {
                            item {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "analysis_empty_folders")
                                            else Modifier.clip(TodFilesRadius.OneUiCard).border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                                        )
                                        .padding(14.dp)
                                ) {
                                    HyperOsSquircleBadge(
                                        icon = Icons.Filled.CleaningServices,
                                        color = TodFilesColors.CategoryAnalysis,
                                        contentDescription = null,
                                        size = 40.dp,
                                        solidFill = true
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.analysis_empty_folders), style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            pluralStringResource(R.plurals.item_count, report.emptyFolders.size, report.emptyFolders.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.mutedText
                                        )
                                    }
                                    TextButton(onClick = { onCleanEmpty(report.emptyFolders) }) {
                                        Text(stringResource(R.string.analysis_clean_empty))
                                    }
                                }
                            }
                            items(report.emptyFolders, key = { it.path }) { folder ->
                                FileListRow(
                                    item = folder,
                                    isSelected = folder.path in selectedPaths,
                                    selectionMode = selectedPaths.isNotEmpty(),
                                    showExtensions = true,
                                    useBinaryUnits = userPrefs.sizeUnitBinary,
                                    dateFormatStyle = userPrefs.dateFormatStyle,
                                    onClick = {
                                        if (selectedPaths.isNotEmpty()) toggleSelect(folder.path) else onOpenFolder(folder.path)
                                    },
                                    onLongClick = { toggleSelect(folder.path) }
                                )
                            }
                        }
                        if (report.emptyFiles.isNotEmpty()) {
                            item {
                                Text(stringResource(R.string.analysis_empty_files), style = MaterialTheme.typography.titleMedium)
                            }
                            items(report.emptyFiles, key = { it.path }) { file ->
                                FileListRow(
                                    item = file,
                                    isSelected = file.path in selectedPaths,
                                    selectionMode = true,
                                    showExtensions = true,
                                    useBinaryUnits = userPrefs.sizeUnitBinary,
                                    dateFormatStyle = userPrefs.dateFormatStyle,
                                    onClick = { toggleSelect(file.path) },
                                    onLongClick = { onOpenFile(file) }
                                )
                            }
                        }
                        if (report.emptyFolders.isEmpty() && report.emptyFiles.isEmpty()) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(R.string.analysis_no_empty), color = ext.mutedText)
                                }
                            }
                        }
                    }

                    else -> if (report.oldFiles.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.analysis_no_old), color = ext.mutedText)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            items(sortForAnalysis(report.oldFiles), key = { it.path }) { file ->
                                FileListRow(
                                    item = file,
                                    isSelected = file.path in selectedPaths,
                                    selectionMode = true,
                                    showExtensions = true,
                                    useBinaryUnits = userPrefs.sizeUnitBinary,
                                    dateFormatStyle = userPrefs.dateFormatStyle,
                                    onClick = { toggleSelect(file.path) },
                                    onLongClick = { onOpenFile(file) }
                                )
                            }
                        }
                    }
                }

                // Explicit review bar — never auto-deletes any file.
                if (selectedPaths.isNotEmpty()) {
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = pluralStringResource(R.plurals.selected_count, selectedPaths.size, selectedPaths.size),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            val list = selectedPaths.toList()
                            selectedPaths = emptySet()
                            onDeleteItems(list, false)
                        }) {
                            Text(stringResource(R.string.action_move_to_trash), color = analysisAccent)
                        }
                        TextButton(onClick = { confirmPermanent = true }) {
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (confirmPermanent && selectedPaths.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmPermanent = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete_permanently)) },
            text = {
                Text(pluralStringResource(R.plurals.confirm_delete_permanently, selectedPaths.size, selectedPaths.size))
            },
            confirmButton = {
                TextButton(onClick = {
                    val list = selectedPaths.toList()
                    confirmPermanent = false
                    selectedPaths = emptySet()
                    onDeleteItems(list, true)
                }) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPermanent = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun TrashScreen(
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onBack: () -> Unit,
    onRestore: (TrashEntry) -> Unit,
    onDeletePermanently: (TrashEntry) -> Unit,
    onEmptyTrash: () -> Unit,
    modifier: Modifier = Modifier,
    onRestoreSelected: (List<TrashEntry>) -> Unit = { list -> list.forEach(onRestore) },
    onDeleteSelectedPermanently: (List<TrashEntry>) -> Unit = { list -> list.forEach(onDeletePermanently) },
    resolvePreviewPath: (TrashEntry) -> String? = { null }
) {
    val ext = LocalTodFilesColors.current
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }

    val validIds = remember(uiState.trashEntries) { uiState.trashEntries.map { it.id }.toSet() }
    LaunchedEffect(validIds) {
        val filtered = selectedIds.intersect(validIds)
        if (filtered.size != selectedIds.size) {
            selectedIds = filtered
        }
    }

    val selectedEntries = remember(uiState.trashEntries, selectedIds) {
        uiState.trashEntries.filter { it.id in selectedIds }
    }

    BackHandler(enabled = selectedIds.isNotEmpty()) {
        selectedIds = emptySet()
    }

    fun toggleSelect(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        SimpleTopBar(
            title = if (selectedIds.isNotEmpty()) {
                pluralStringResource(R.plurals.selected_count, selectedIds.size, selectedIds.size)
            } else {
                stringResource(R.string.cat_trash)
            },
            onBack = {
                if (selectedIds.isNotEmpty()) selectedIds = emptySet() else onBack()
            },
            actions = {
                if (uiState.trashEntries.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == uiState.trashEntries.size) {
                                emptySet()
                            } else {
                                validIds
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SelectAll,
                            contentDescription = stringResource(R.string.action_select_all)
                        )
                    }
                    if (selectedIds.isEmpty()) {
                        TextButton(onClick = { confirmEmpty = true }) {
                            Text(stringResource(R.string.action_empty_trash), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_cancel)
                            )
                        }
                    }
                }
            }
        )
        if (uiState.trashEntries.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize().padding(32.dp)
            ) {
                HyperOsSquircleBadge(
                    icon = Icons.Filled.DeleteOutline,
                    color = TodFilesColors.CategoryTrash,
                    contentDescription = null,
                    size = 64.dp
                )
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.trash_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.trash_empty_body), style = MaterialTheme.typography.bodyMedium, color = ext.mutedText)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                items(uiState.trashEntries, key = { it.id }) { entry ->
                    val isSelected = entry.id in selectedIds
                    val previewItem = remember(entry.id, entry.storedName, entry.deletedAt) {
                        val previewPath = resolvePreviewPath(entry) ?: entry.originalPath
                        FileItem(
                            path = previewPath,
                            name = entry.name,
                            isDirectory = entry.isDirectory,
                            size = entry.size,
                            lastModified = entry.deletedAt,
                            kind = entry.kind
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(TodFilesRadius.OneUiCard)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                else Color.Transparent
                            )
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else ext.border,
                                shape = TodFilesRadius.OneUiCard
                            )
                            .clickable { toggleSelect(entry.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { toggleSelect(entry.id) }
                        )
                        Spacer(Modifier.width(6.dp))
                        FileIconOrThumbnail(
                            item = previewItem,
                            size = 46.dp,
                            reqThumbnailPx = 192
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${FileTypeClassifier.formatBytes(entry.size, userPrefs.sizeUnitBinary)} · ${FileTypeClassifier.formatDate(entry.deletedAt, userPrefs.dateFormatStyle)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.mutedText
                            )
                            Text(entry.originalPath, style = MaterialTheme.typography.bodySmall, color = ext.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (selectedIds.isEmpty()) {
                            IconButton(onClick = { onRestore(entry) }) {
                                Icon(Icons.Filled.Restore, contentDescription = stringResource(R.string.action_restore), tint = TodFilesColors.SuccessGreen)
                            }
                            IconButton(onClick = { onDeletePermanently(entry) }) {
                                Icon(Icons.Filled.DeleteForever, contentDescription = stringResource(R.string.action_delete_permanently), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            if (selectedEntries.isNotEmpty()) {
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.selected_count, selectedEntries.size, selectedEntries.size),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val list = selectedEntries
                            selectedIds = emptySet()
                            onRestoreSelected(list)
                        }
                    ) {
                        Text(stringResource(R.string.action_restore), color = TodFilesColors.SuccessGreen, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { confirmBatchDelete = true }) {
                        Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_empty_trash)) },
            text = { Text(stringResource(R.string.trash_confirm_empty)) },
            confirmButton = {
                TextButton(onClick = { confirmEmpty = false; selectedIds = emptySet(); onEmptyTrash() }) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (confirmBatchDelete && selectedEntries.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete_permanently)) },
            text = {
                Text(pluralStringResource(R.plurals.confirm_delete_permanently, selectedEntries.size, selectedEntries.size))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val list = selectedEntries
                        confirmBatchDelete = false
                        selectedIds = emptySet()
                        onDeleteSelectedPermanently(list)
                    }
                ) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun SettingsScreen(
    userPrefs: UserPrefs,
    cacheBytes: Long,
    onBack: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onViewModeChange: (ViewMode) -> Unit,
    onUpdateDisplaySettings: (DisplaySettings, String?) -> Unit,
    onResetDisplaySettings: (String?) -> Unit,
    onShowHiddenChange: (Boolean) -> Unit,
    onShowExtensionsChange: (Boolean) -> Unit,
    onMoveToTrashChange: (Boolean) -> Unit,
    onConfirmTrashChange: (Boolean) -> Unit,
    onWarnStorageFullChange: (Boolean) -> Unit,
    onAlwaysShowDrawerChange: (Boolean) -> Unit,
    onSizeUnitBinaryChange: (Boolean) -> Unit,
    onDateFormatChange: (DateFormatStyle) -> Unit,
    onShowBookmarkMenuChange: (Boolean) -> Unit,
    onShowQuickBarChange: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnailCacheBytes: Long = 0L,
    cacheBreakdown: TempFileManager.CacheBreakdown = TempFileManager.CacheBreakdown(0L, 0L, 0L, 0L),
    onClearOrphanCache: () -> Unit = {},
    onClearRecoverableCache: () -> Unit = {},
    onClearThumbnailCacheOnly: () -> Unit = {},
    onSaveSlideshowDefaults: (Int, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onSaveVideoDefaultFit: (VideoAspectMode) -> Unit = {},
    onSaveReaderPrefs: (Int, Int, Int, ReaderTheme) -> Unit = { _, _, _, _ -> },
    onSaveHexDefaultBpr: (Int) -> Unit = {},
    onSetFileAssociation: (FileAssociationKey, FileOpenMode) -> Unit = { _, _ -> },
    onResetFileAssociations: () -> Unit = {},
    onAddSafTree: () -> Unit = {},
    onRemoveSafTree: (String) -> Unit = {},
    safTreeStatuses: List<SafTreeStatus> = emptyList(),
    onOpenSafTree: (String) -> Unit = {},
    onApplyBackupSnapshot: (UserPrefs) -> Unit = {},
    onResetPrefsCategory: (PrefsResetCategory) -> Unit = {},
    onChangeMediaEfficiencyMode: (MediaEfficiencyMode) -> Unit = {},
    onStatusBarModeChange: (StatusBarMode) -> Unit = {},
    onExternalAccessModeChange: (ExternalAccessMode) -> Unit = {},
    onNotify: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var showThemeDialog by remember { mutableStateOf(false) }
    var showViewDialog by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    var showStatusBarDialog by remember { mutableStateOf(false) }
    var showExternalAccessDialog by remember { mutableStateOf(false) }
    var showSizeUnitDialog by remember { mutableStateOf(false) }
    var showDateFormatDialog by remember { mutableStateOf(false) }
    var showViewerDefaultsDialog by remember { mutableStateOf(false) }
    var showAssociationsDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showFormatsDialog by remember { mutableStateOf(false) }
    var showMediaEfficiencyDialog by remember { mutableStateOf(false) }
    var pendingRevokeSafUri by remember { mutableStateOf<String?>(null) }
    val sampleDate = remember { System.currentTimeMillis() }

    val themeLabel = when (userPrefs.themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
        ThemeMode.DARK_AMOLED -> stringResource(R.string.theme_amoled)
        ThemeMode.PAPER_SEPIA -> stringResource(R.string.theme_paper_sepia)
        ThemeMode.PAPER_BOOK -> stringResource(R.string.theme_paper_book)
        ThemeMode.PAPER_KRAFT -> stringResource(R.string.theme_paper_kraft)
        ThemeMode.PAPER_LAID -> stringResource(R.string.theme_paper_laid)
        ThemeMode.PAPER_CHARCOAL -> stringResource(R.string.theme_paper_charcoal)
        ThemeMode.PAPER_IVORY -> stringResource(R.string.theme_paper_ivory)
        ThemeMode.PAPER_MINERAL -> stringResource(R.string.theme_paper_mineral)
        ThemeMode.PAPER_RECYCLED -> stringResource(R.string.theme_paper_recycled)
    }
    val statusBarLabel = when (userPrefs.statusBarMode) {
        StatusBarMode.SHOW_ALWAYS -> stringResource(R.string.settings_status_bar_show_always)
        StatusBarMode.HIDE_IN_VIEWERS -> stringResource(R.string.settings_status_bar_hide_viewers)
        StatusBarMode.HIDE_ALWAYS -> stringResource(R.string.settings_status_bar_hide_always)
    }
    val externalAccessLabel = when (userPrefs.externalAccessMode) {
        ExternalAccessMode.ISOLATED -> stringResource(R.string.settings_external_mode_isolated)
        ExternalAccessMode.TODFILES_PICKER -> stringResource(R.string.settings_external_mode_picker)
        ExternalAccessMode.SAF_AND_PICKER -> stringResource(R.string.settings_external_mode_saf)
    }
    val viewLabel = stringResource(viewModeLabelRes(userPrefs.viewMode))
    val sizeUnitLabel = stringResource(
        if (userPrefs.sizeUnitBinary) R.string.settings_size_binary else R.string.settings_size_decimal
    )
    val dateSampleLabel = FileTypeClassifier.formatDateSample(sampleDate, userPrefs.dateFormatStyle)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        // Minimal clean top bar matching Screenshot 5
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("screen_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium, fontSize = 19.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 32.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Ajustes generales
            item { SettingsSectionHeader(stringResource(R.string.settings_general)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_theme),
                    subtitle = themeLabel,
                    onClick = { showThemeDialog = true },
                    modifier = Modifier.testTag("settings_theme_row")
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_default_view),
                    subtitle = viewLabel,
                    onClick = { showViewDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_customize_display),
                    subtitle = stringResource(R.string.settings_customize_display_sub),
                    onClick = { showCustomizeDialog = true },
                    modifier = Modifier.testTag("settings_customize_display_row")
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_status_bar_title),
                    subtitle = statusBarLabel,
                    onClick = { showStatusBarDialog = true },
                    modifier = Modifier.testTag("settings_status_bar_row")
                )
            }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_show_hidden),
                    checked = userPrefs.showHidden,
                    onCheckedChange = onShowHiddenChange
                )
            }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_show_extensions),
                    checked = userPrefs.showExtensions,
                    onCheckedChange = onShowExtensionsChange
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Archivos temporales (P1 CacheBreakdown + selective safe cleanup)
            item { SettingsSectionHeader(stringResource(R.string.settings_temp_files)) }
            item {
                val b = userPrefs.sizeUnitBinary
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_thumbnails),
                            FileTypeClassifier.formatBytes(thumbnailCacheBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_active_protected),
                            FileTypeClassifier.formatBytes(cacheBreakdown.activeBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_shared),
                            FileTypeClassifier.formatBytes(cacheBreakdown.sharedBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_recoverable),
                            FileTypeClassifier.formatBytes(cacheBreakdown.recoverableBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_orphans),
                            FileTypeClassifier.formatBytes(cacheBreakdown.orphanBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = onClearOrphanCache,
                            label = { Text(stringResource(R.string.cache_clean_orphans)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = onClearRecoverableCache,
                            label = { Text(stringResource(R.string.cache_clean_recoverable)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = onClearThumbnailCacheOnly,
                            label = { Text(stringResource(R.string.cache_clean_thumbs)) }
                        )
                    }
                }
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_clear_cache),
                    subtitle = FileTypeClassifier.formatBytes(cacheBytes, userPrefs.sizeUnitBinary),
                    onClick = onClearCache
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // P9 Viewer Defaults & P10 File Associations & P0 SAF Folders
            item { SettingsSectionHeader(stringResource(R.string.settings_media_and_docs)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_viewer_defaults),
                    subtitle = stringResource(R.string.settings_viewer_defaults_sub),
                    onClick = { showViewerDefaultsDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_file_associations),
                    subtitle = stringResource(R.string.settings_file_associations_sub),
                    onClick = { showAssociationsDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_saf_add),
                    subtitle = stringResource(R.string.settings_saf_count, userPrefs.safTreeUris.size),
                    onClick = onAddSafTree
                )
            }
            userPrefs.safTreeUris.forEach { uriStr ->
                item(key = "saf_$uriStr") {
                    val status = safTreeStatuses.firstOrNull { it.uriString == uriStr }
                    val label = status?.displayName?.takeIf { it.isNotBlank() }
                        ?: android.net.Uri.parse(uriStr).lastPathSegment?.substringAfterLast(':')
                        ?: uriStr
                    val statusRes = when {
                        status == null -> R.string.settings_saf_status_ro
                        !status.isPersisted || !status.isProviderAvailable -> R.string.settings_saf_status_revoked
                        status.canWrite -> R.string.settings_saf_status_rw
                        else -> R.string.settings_saf_status_ro
                    }
                    val statusColor = when {
                        status == null -> ext.mutedText
                        !status.isPersisted || !status.isProviderAvailable -> MaterialTheme.colorScheme.error
                        status.canWrite -> if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SuccessGreen
                        else -> TodFilesColors.FolderAmber
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(statusRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                maxLines = 1
                            )
                        }
                        if (status == null || (status.isPersisted && status.isProviderAvailable)) {
                            TextButton(onClick = { onOpenSafTree(uriStr) }) {
                                Text(stringResource(R.string.settings_saf_open), color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal)
                            }
                        }
                        TextButton(onClick = { pendingRevokeSafUri = uriStr }) {
                            Text(stringResource(R.string.settings_saf_revoke), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Privacidad y acceso de otras aplicaciones (Gemini, navegador, selector externo y SAF)
            item { SettingsSectionHeader(stringResource(R.string.settings_privacy_external_section)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_external_access_title),
                    subtitle = externalAccessLabel,
                    onClick = { showExternalAccessDialog = true },
                    modifier = Modifier.testTag("settings_external_access_row")
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Configuración de la papelera de reciclaje
            item { SettingsSectionHeader(stringResource(R.string.settings_trash_section)) }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_use_trash),
                    checked = userPrefs.moveToTrashByDefault,
                    onCheckedChange = onMoveToTrashChange
                )
            }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_confirm_trash),
                    checked = userPrefs.confirmTrashDelete,
                    onCheckedChange = onConfirmTrashChange
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Configuración de notificaciones
            item { SettingsSectionHeader(stringResource(R.string.settings_notifications)) }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_storage_full_title),
                    subtitle = stringResource(R.string.settings_storage_full_sub),
                    checked = userPrefs.warnStorageFull,
                    onCheckedChange = onWarnStorageFullChange
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Configuración avanzada
            item { SettingsSectionHeader(stringResource(R.string.settings_advanced)) }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_always_drawer),
                    checked = userPrefs.alwaysShowDrawerIcon,
                    onCheckedChange = onAlwaysShowDrawerChange
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_size_unit),
                    subtitle = sizeUnitLabel,
                    onClick = { showSizeUnitDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_audio_engine),
                    subtitle = stringResource(R.string.settings_audio_builtin),
                    onClick = null
                )
            }
            item {
                val effLabel = when (userPrefs.mediaEfficiencyMode) {
                    MediaEfficiencyMode.ORIGINAL -> stringResource(R.string.media_mode_original)
                    MediaEfficiencyMode.CUSTOM -> stringResource(R.string.media_mode_custom)
                    MediaEfficiencyMode.SAVING -> stringResource(R.string.media_mode_saving)
                }
                SettingsValueRow(
                    title = stringResource(R.string.media_efficiency_mode_label),
                    subtitle = effLabel,
                    onClick = { showMediaEfficiencyDialog = true },
                    modifier = Modifier.testTag("settings_media_efficiency_row")
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_date_format),
                    subtitle = dateSampleLabel,
                    onClick = { showDateFormatDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_backup_title),
                    subtitle = stringResource(R.string.settings_backup_sub),
                    onClick = { showBackupDialog = true },
                    modifier = Modifier.testTag("settings_backup_row")
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Mostrar menús avanzados
            item { SettingsSectionHeader(stringResource(R.string.settings_advanced_menus)) }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_show_bookmark_menu),
                    checked = userPrefs.showBookmarkMenu,
                    onCheckedChange = onShowBookmarkMenuChange
                )
            }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.settings_show_quick_bar),
                    checked = userPrefs.showQuickCommandsBar,
                    onCheckedChange = onShowQuickBarChange
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Acerca de TodFiles (100% offline privacy guarantee)
            item { SettingsSectionHeader(stringResource(R.string.settings_about)) }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SuccessGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.settings_offline_badge),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.mutedText
                        )
                    }
                }
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_formats_title),
                    subtitle = stringResource(R.string.settings_formats_sub),
                    onClick = { showFormatsDialog = true },
                    modifier = Modifier.testTag("settings_formats_row")
                )
            }
        }
    }

    if (showThemeDialog) {
        val classicOptions = listOf(
            ThemeMode.SYSTEM to R.string.theme_system,
            ThemeMode.LIGHT to R.string.theme_light,
            ThemeMode.DARK_AMOLED to R.string.theme_amoled
        )
        val paperOptions = listOf(
            ThemeMode.PAPER_SEPIA to R.string.theme_paper_sepia,
            ThemeMode.PAPER_BOOK to R.string.theme_paper_book,
            ThemeMode.PAPER_KRAFT to R.string.theme_paper_kraft,
            ThemeMode.PAPER_LAID to R.string.theme_paper_laid,
            ThemeMode.PAPER_CHARCOAL to R.string.theme_paper_charcoal,
            ThemeMode.PAPER_IVORY to R.string.theme_paper_ivory,
            ThemeMode.PAPER_MINERAL to R.string.theme_paper_mineral,
            ThemeMode.PAPER_RECYCLED to R.string.theme_paper_recycled
        )
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "theme_dialog") else Modifier,
            shape = TodFilesRadius.OneUiCard,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleLarge) },
            text = {
                LazyColumn(modifier = Modifier.selectableGroup()) {
                    item {
                        Text(
                            text = stringResource(R.string.theme_section_classic),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                        )
                    }
                    items(classicOptions, key = { it.first.name }) { (mode, labelRes) ->
                        val (bgSwatch, accentSwatch) = themePreviewSwatches(mode)
                        ThemeSwatchOptionRow(
                            label = stringResource(labelRes),
                            bgColor = bgSwatch,
                            accentColor = accentSwatch,
                            selected = mode == userPrefs.themeMode,
                            onClick = { onThemeChange(mode); showThemeDialog = false }
                        )
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.theme_section_paper),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    items(paperOptions, key = { it.first.name }) { (mode, labelRes) ->
                        PaperThemeSwatchOptionRow(
                            mode = mode,
                            label = stringResource(labelRes),
                            selected = mode == userPrefs.themeMode,
                            onSelect = { onThemeChange(mode); showThemeDialog = false }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(
                        stringResource(R.string.action_close),
                        color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                    )
                }
            }
        )
    }

    pendingRevokeSafUri?.let { uriToRevoke ->
        AlertDialog(
            onDismissRequest = { pendingRevokeSafUri = null },
            modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "saf_revoke_dialog") else Modifier,
            shape = TodFilesRadius.OneUiCard,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.settings_saf_revoke_title)) },
            text = { Text(stringResource(R.string.settings_saf_revoke_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRevokeSafUri = null
                        onRemoveSafTree(uriToRevoke)
                    }
                ) {
                    Text(stringResource(R.string.settings_saf_revoke), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRevokeSafUri = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showViewDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_default_view),
            options = ViewMode.entries.map { mode ->
                mode to stringResource(viewModeLabelRes(mode))
            },
            selected = userPrefs.viewMode,
            onSelect = { onViewModeChange(it); showViewDialog = false },
            onDismiss = { showViewDialog = false }
        )
    }

    if (showCustomizeDialog) {
        DisplayCustomizationDialog(
            globalSettings = userPrefs.displaySettings,
            onApply = onUpdateDisplaySettings,
            onReset = onResetDisplaySettings,
            onDismiss = { showCustomizeDialog = false }
        )
    }

    if (showSizeUnitDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_size_unit),
            options = listOf(
                true to stringResource(R.string.settings_size_binary),
                false to stringResource(R.string.settings_size_decimal)
            ),
            selected = userPrefs.sizeUnitBinary,
            onSelect = { onSizeUnitBinaryChange(it); showSizeUnitDialog = false },
            onDismiss = { showSizeUnitDialog = false }
        )
    }

    if (showDateFormatDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_date_format),
            options = DateFormatStyle.entries.map { style ->
                style to FileTypeClassifier.formatDateSample(sampleDate, style)
            },
            selected = userPrefs.dateFormatStyle,
            onSelect = { onDateFormatChange(it); showDateFormatDialog = false },
            onDismiss = { showDateFormatDialog = false }
        )
    }

    if (showViewerDefaultsDialog) {
        ViewerDefaultsDialog(
            userPrefs = userPrefs,
            onSaveSlideshow = onSaveSlideshowDefaults,
            onSaveVideoFit = onSaveVideoDefaultFit,
            onSaveReaderPrefs = onSaveReaderPrefs,
            onSaveHexBpr = onSaveHexDefaultBpr,
            onDismiss = { showViewerDefaultsDialog = false }
        )
    }

    if (showAssociationsDialog) {
        FileAssociationsDialog(
            associations = userPrefs.fileAssociations,
            onChange = onSetFileAssociation,
            onResetAll = onResetFileAssociations,
            onDismiss = { showAssociationsDialog = false }
        )
    }

    if (showBackupDialog) {
        PreferencesBackupDialog(
            userPrefs = userPrefs,
            onApplySnapshot = onApplyBackupSnapshot,
            onResetCategory = onResetPrefsCategory,
            onNotify = onNotify,
            onDismiss = { showBackupDialog = false }
        )
    }

    if (showFormatsDialog) {
        SupportedFormatsDialog(
            onDismiss = { showFormatsDialog = false }
        )
    }

    if (showMediaEfficiencyDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.media_efficiency_mode_label),
            options = listOf(
                MediaEfficiencyMode.ORIGINAL to stringResource(R.string.media_mode_original),
                MediaEfficiencyMode.CUSTOM to stringResource(R.string.media_mode_custom),
                MediaEfficiencyMode.SAVING to stringResource(R.string.media_mode_saving)
            ),
            selected = userPrefs.mediaEfficiencyMode,
            onSelect = {
                onChangeMediaEfficiencyMode(it)
                showMediaEfficiencyDialog = false
            },
            onDismiss = { showMediaEfficiencyDialog = false }
        )
    }

    if (showStatusBarDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_status_bar_title),
            options = listOf(
                StatusBarMode.SHOW_ALWAYS to stringResource(R.string.settings_status_bar_show_always),
                StatusBarMode.HIDE_IN_VIEWERS to stringResource(R.string.settings_status_bar_hide_viewers),
                StatusBarMode.HIDE_ALWAYS to stringResource(R.string.settings_status_bar_hide_always)
            ),
            selected = userPrefs.statusBarMode,
            onSelect = {
                onStatusBarModeChange(it)
                showStatusBarDialog = false
            },
            onDismiss = { showStatusBarDialog = false }
        )
    }

    if (showExternalAccessDialog) {
        val accessOptions = listOf(
            Triple(
                ExternalAccessMode.ISOLATED,
                stringResource(R.string.settings_external_mode_isolated),
                stringResource(R.string.settings_external_mode_isolated_desc)
            ),
            Triple(
                ExternalAccessMode.TODFILES_PICKER,
                stringResource(R.string.settings_external_mode_picker),
                stringResource(R.string.settings_external_mode_picker_desc)
            ),
            Triple(
                ExternalAccessMode.SAF_AND_PICKER,
                stringResource(R.string.settings_external_mode_saf),
                stringResource(R.string.settings_external_mode_saf_desc)
            )
        )
        AlertDialog(
            onDismissRequest = { showExternalAccessDialog = false },
            modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "external_access_dialog") else Modifier,
            shape = TodFilesRadius.OneUiCard,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = stringResource(R.string.settings_external_access_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.selectableGroup()
                ) {
                    accessOptions.forEach { (mode, label, desc) ->
                        val isSelected = mode == userPrefs.externalAccessMode
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onExternalAccessModeChange(mode)
                                    onNotify(context.getString(R.string.settings_external_access_updated, label))
                                    showExternalAccessDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onExternalAccessModeChange(mode)
                                    onNotify(context.getString(R.string.settings_external_access_updated, label))
                                    showExternalAccessDialog = false
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                                    unselectedColor = ext.mutedText
                                )
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f).padding(top = 2.dp)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.mutedText
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExternalAccessDialog = false }) {
                    Text(
                        stringResource(R.string.action_close),
                        color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                    )
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        ),
        color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsValueRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null
) {
    val ext = LocalTodFilesColors.current
    val clickableMod = if (onClick != null) modifier.fillMaxWidth().clickable(onClick = onClick) else modifier.fillMaxWidth()
    Column(
        modifier = clickableMod
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = ext.mutedText
            )
        }
    }
}

@Composable
private fun SettingsCheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    val ext = LocalTodFilesColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = ext.mutedText
                )
            }
        }
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                checkmarkColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.onPrimary else Color.White,
                uncheckedColor = ext.mutedText
            )
        )
    }
}

@Composable
private fun <T> SingleChoiceSettingsDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "single_choice_${title.hashCode()}") else Modifier,
        shape = TodFilesRadius.OneUiCard,
        containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(
                            selected = value == selected,
                            onClick = { onSelect(value) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                                unselectedColor = ext.mutedText
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    stringResource(R.string.action_close),
                    color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                )
            }
        }
    )
}

@Composable
private fun ThemeSwatchOptionRow(
    label: String,
    bgColor: Color,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                unselectedColor = ext.mutedText
            )
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(1.dp, ext.border, CircleShape)
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(accentColor)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
