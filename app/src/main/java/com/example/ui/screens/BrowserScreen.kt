package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.BatchRenameSpec
import com.example.core.fs.ClipboardOp
import com.example.core.fs.DateGroupBucket
import com.example.core.fs.DeletePolicyResolver
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import com.example.core.fs.FileGroupMode
import com.example.core.fs.FileGroupingHelper
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.ui.components.pinchToZoomViewMode
import com.example.ui.theme.paperCardSurface
import com.example.ui.theme.paperSurface
import com.example.core.fs.SearchFilter
import com.example.core.fs.SelectionHelper
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.ViewMode
import com.example.data.UserPrefs
import com.example.ui.components.AdvancedSearchPanel
import com.example.ui.components.BatchRenameDialog
import com.example.ui.components.DisplayCustomizationDialog
import com.example.ui.components.FileGalleryCard
import com.example.ui.components.FileGridTile
import com.example.ui.components.FileListRow
import com.example.ui.components.FileMosaicTile
import com.example.ui.components.FluentDetailedTableHeader
import com.example.ui.components.HomeHouseIcon
import com.example.ui.components.PropertiesDialog
import com.example.ui.components.SelectByFilterDialog
import com.example.ui.components.StorageDriveIcon
import com.example.ui.components.StorageUsagePillBadge
import com.example.ui.components.TextInputDialog
import com.example.ui.components.viewModeIcon
import com.example.ui.components.viewModeLabelRes
import com.example.core.fs.ChecksumAlgorithm
import com.example.core.fs.ChecksumFileEntry
import com.example.core.fs.ChecksumResult
import com.example.core.fs.MetadataEntry
import com.example.core.fs.TarUtils
import com.example.core.fs.ZipCompressionLevel
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import com.example.core.fs.LocalPlaylist
import com.example.ui.components.AdvancedCompressDialog
import com.example.ui.components.ArchiveOutputFormat
import com.example.ui.components.AudioMetadataDialog
import com.example.ui.components.BrowserTabEntry
import com.example.ui.components.FolderTabsBar
import com.example.ui.components.PlaylistDialog
import com.example.ui.components.ChecksumsDialog
import com.example.ui.components.PickerMode
import com.example.ui.components.SecondaryFolderPane
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import com.example.viewmodel.BrowserUiState
import java.io.File

@Composable
fun BrowserScreen(
    path: String,
    rootPath: String,
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onOpenDrawer: () -> Unit,
    onNavigateHome: () -> Unit,
    onBack: () -> Unit,
    onNavigatePath: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: (List<String>) -> Unit,
    onClearSelection: () -> Unit,
    onSetSearchOpen: (Boolean) -> Unit,
    onSearchQuery: (String) -> Unit,
    onSetSort: (SortField, SortOrder) -> Unit,
    onSetViewMode: (ViewMode, String?) -> Unit,
    onUpdateDisplaySettings: (DisplaySettings, String?) -> Unit,
    onResetDisplaySettings: (String?) -> Unit,
    onSetShowHidden: (Boolean) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onQueueClipboard: (List<String>, ClipboardOp) -> Unit,
    onPaste: () -> Unit,
    onClearClipboard: () -> Unit,
    onDelete: (List<String>, Boolean) -> Unit,
    onCompress: (List<String>, String) -> Unit,
    onShare: (List<String>) -> Unit,
    onComputeSha256: suspend (File) -> String,
    modifier: Modifier = Modifier,
    onSearchFilterChange: (SearchFilter) -> Unit = {},
    onSearchSubmit: (String) -> Unit = onSearchQuery,
    onCancelSearch: () -> Unit = {},
    onRemoveSearchHistory: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    onInvertSelection: (List<String>) -> Unit = {},
    onSelectByExtension: (List<FileItem>, String) -> Unit = { _, _ -> },
    onSelectByCategory: (List<FileItem>, FileKind) -> Unit = { _, _ -> },
    onBatchRename: (List<FileItem>, BatchRenameSpec) -> Unit = { _, _ -> },
    onResetFolderSort: (String) -> Unit = {},
    onSetGroupMode: (FileGroupMode) -> Unit = {},
    onSaveScrollPosition: (String, Int, Int) -> Unit = { _, _, _ -> },
    onGetScrollPosition: (String) -> Pair<Int, Int> = { 0 to 0 },
    onCompressAdvanced: (List<String>, String, String, ZipCompressionLevel, TarUtils.OutputContainer?) -> Unit = { list, _, name, _, _ -> onCompress(list, name) },
    onCompressAdvancedWithPassword: ((List<String>, String, String, ZipCompressionLevel, TarUtils.OutputContainer?, CharArray?) -> Unit)? = null,
    onCreateFolderInDir: (String, String) -> Unit = { _, name -> onCreateFolder(name) },
    onCopyMoveTo: ((List<String>, File, Boolean) -> Unit)? = null,
    onComputeChecksums: (suspend (File, List<ChecksumAlgorithm>, (Long, Long) -> Unit) -> Result<List<ChecksumResult>>)? = null,
    onParseChecksumFile: (suspend (File) -> Result<List<ChecksumFileEntry>>)? = null,
    onInspectMetadata: (suspend (FileItem) -> List<MetadataEntry>)? = null,
    onOpenHexViewer: ((String) -> Unit)? = null,
    onOpenCompare: ((String, String?) -> Unit)? = null,
    onCompressExtended: ((List<String>, String, String, ArchiveOutputFormat) -> Unit)? = null,
    onAudioTagsSaved: (String) -> Unit = {},
    onSavePlaylists: (List<LocalPlaylist>) -> Unit = {},
    onPlayQueue: (List<String>, Int) -> Unit = { _, _ -> },
    onMoveToVault: ((List<String>) -> Unit)? = null,
    onNotify: (String) -> Unit = {}
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
    val selectionMode = uiState.selectedPaths.isNotEmpty()
    val searchActive = uiState.isSearchOpen && uiState.searchFilter.hasActiveCriteria()
    val items = if (searchActive) {
        uiState.searchResults
    } else {
        uiState.browserItems
    }
    val selectionStats = remember(items, uiState.selectedPaths) {
        SelectionHelper.computeStats(items, uiState.selectedPaths)
    }
    val currentVol = uiState.volumes.firstOrNull { rootPath == it.path }
        ?: uiState.volumes.firstOrNull { it.isPrimary }
    val isBookmarked = path in userPrefs.bookmarks
    val folderKey = remember(path) { DisplayLayoutMath.normalizeFolderKey(path) }
    val folderOverride = userPrefs.folderDisplayOverrides[folderKey]
    val effectiveDisplay = remember(userPrefs.displaySettings, userPrefs.folderDisplayOverrides, path) {
        userPrefs.effectiveDisplayFor(path)
    }
    val effectiveSort = remember(userPrefs.sortField, userPrefs.sortOrder, userPrefs.folderSortOverrides, path) {
        userPrefs.effectiveSortFor(path)
    }
    val hasSortOverride = remember(userPrefs.folderSortOverrides, path) {
        userPrefs.hasFolderSortOverride(path)
    }
    val effectiveMode = effectiveDisplay.viewMode
    val activeScopePath = if (folderOverride != null) path else null
    val groupedSections = remember(items, userPrefs.groupMode, searchActive) {
        if (searchActive || userPrefs.groupMode == FileGroupMode.NONE) emptyList()
        else FileGroupingHelper.groupItems(items, userPrefs.groupMode)
    }

    // Folder Tabs & Dual-Pane state
    val tabs = remember { mutableStateListOf(BrowserTabEntry(1L, path, rootPath)) }
    var activeTabId by remember { mutableLongStateOf(1L) }
    var nextTabId by remember { mutableLongStateOf(2L) }
    var dualPaneEnabled by remember { mutableStateOf(false) }
    var dualPaneSyncTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(path, rootPath) {
        val idx = tabs.indexOfFirst { it.id == activeTabId }
        if (idx >= 0) {
            val cur = tabs[idx]
            if (cur.path != path || cur.rootPath != rootPath) {
                tabs[idx] = cur.copy(path = path, rootPath = rootPath)
            }
        }
    }

    LaunchedEffect(uiState.browserItems) {
        dualPaneSyncTick++
    }

    var viewSortMenuExpanded by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var batchRenameTargets by remember { mutableStateOf<List<FileItem>?>(null) }
    var showSelectByFilterDialog by remember { mutableStateOf(false) }
    var deleteConfirmPaths by remember { mutableStateOf<List<String>?>(null) }
    var compressTargetPaths by remember { mutableStateOf<List<String>?>(null) }
    var propertiesTarget by remember { mutableStateOf<FileItem?>(null) }
    var propertiesSha by remember { mutableStateOf<String?>(null) }
    var propertiesMetadata by remember { mutableStateOf<List<MetadataEntry>>(emptyList()) }
    var checksumTarget by remember { mutableStateOf<FileItem?>(null) }
    var audioTagsTarget by remember { mutableStateOf<FileItem?>(null) }
    var showPlaylistsDialog by remember { mutableStateOf(false) }
    var pendingPlaylistTrack by remember { mutableStateOf<String?>(null) }
    var copyMoveTarget by remember { mutableStateOf<Pair<List<String>, Boolean>?>(null) }

    LaunchedEffect(propertiesTarget) {
        propertiesSha = null
        propertiesMetadata = emptyList()
        val target = propertiesTarget
        if (target != null) {
            if (!target.isDirectory) {
                propertiesSha = onComputeSha256(File(target.path))
            }
            if (onInspectMetadata != null) {
                propertiesMetadata = onInspectMetadata(target)
            }
        }
    }

    var livePinchDisplay by remember { mutableStateOf<DisplaySettings?>(null) }
    val renderDisplay = livePinchDisplay ?: effectiveDisplay
    var anchorPath by remember(path) { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.Escape -> {
                        when {
                            selectionMode -> { onClearSelection(); true }
                            uiState.isSearchOpen -> { onSetSearchOpen(false); true }
                            else -> { onBack(); true }
                        }
                    }
                    event.key == Key.A && event.isCtrlPressed && !uiState.isSearchOpen -> {
                        if (items.isNotEmpty()) {
                            onSelectAll(items.map { it.path })
                            true
                        } else {
                            false
                        }
                    }
                    event.key == Key.C && event.isCtrlPressed && selectionMode && !uiState.isSearchOpen -> {
                        onQueueClipboard(uiState.selectedPaths.toList(), ClipboardOp.COPY)
                        true
                    }
                    event.key == Key.X && event.isCtrlPressed && selectionMode && !uiState.isSearchOpen -> {
                        onQueueClipboard(uiState.selectedPaths.toList(), ClipboardOp.MOVE)
                        true
                    }
                    event.key == Key.V && event.isCtrlPressed && uiState.clipboard != null && !uiState.isSearchOpen -> {
                        onPaste()
                        true
                    }
                    event.key == Key.F && event.isCtrlPressed -> {
                        onSetSearchOpen(true)
                        true
                    }
                    event.key == Key.N && event.isCtrlPressed && !uiState.isSearchOpen -> {
                        showNewFolderDialog = true
                        true
                    }
                    event.key == Key.F2 && uiState.selectedPaths.size == 1 && !uiState.isSearchOpen -> {
                        val firstPath = uiState.selectedPaths.first()
                        val target = items.firstOrNull { it.path == firstPath }
                        if (target != null) {
                            renameTarget = target
                            true
                        } else {
                            false
                        }
                    }
                    (event.key == Key.Delete || event.key == Key.ForwardDelete) && selectionMode && !uiState.isSearchOpen -> {
                        val selectedList = uiState.selectedPaths.toList()
                        val decision = DeletePolicyResolver.resolve(
                            moveToTrashByDefault = userPrefs.moveToTrashByDefault,
                            confirmTrashDelete = userPrefs.confirmTrashDelete
                        )
                        if (!decision.shouldPrompt) {
                            onDelete(selectedList, decision.permanent)
                        } else {
                            deleteConfirmPaths = selectedList
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar matching Screenshot 4: ≡ | Almacenamiento principal | DualPane | Search | Tune | ⋮
            when {
                selectionMode -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pluralStringResource(R.plurals.selected_count, uiState.selectedPaths.size, uiState.selectedPaths.size),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = FileTypeClassifier.formatBytes(selectionStats.totalBytes, userPrefs.sizeUnitBinary),
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.mutedText,
                                maxLines = 1
                            )
                        }
                        IconButton(onClick = { showSelectByFilterDialog = true }, modifier = Modifier.testTag("selection_filter_btn")) {
                            Icon(Icons.Filled.FilterList, contentDescription = stringResource(R.string.action_select_by_filter))
                        }
                        IconButton(onClick = { onInvertSelection(items.map { it.path }) }, modifier = Modifier.testTag("selection_invert_btn")) {
                            Icon(Icons.Filled.Flip, contentDescription = stringResource(R.string.action_invert_selection))
                        }
                        IconButton(onClick = { onSelectAll(items.map { it.path }) }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.action_select_all))
                        }
                    }
                }
                uiState.isSearchOpen -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        IconButton(onClick = { onSetSearchOpen(false) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                        }
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchQuery,
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            singleLine = true,
                            shape = TodFilesRadius.Pill,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit(uiState.searchQuery) }),
                            trailingIcon = {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { onSearchQuery("") }) {
                                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_search_input")
                        )
                    }
                    AdvancedSearchPanel(
                        filter = uiState.searchFilter,
                        progress = uiState.searchProgress,
                        history = userPrefs.searchHistory,
                        onFilterChange = onSearchFilterChange,
                        onCancelSearch = onCancelSearch,
                        onApplyHistory = { term -> onSearchSubmit(term) },
                        onRemoveHistory = onRemoveSearchHistory,
                        onClearHistory = onClearSearchHistory
                    )
                }
                else -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        if (userPrefs.alwaysShowDrawerIcon || path == rootPath) {
                            IconButton(
                                onClick = onOpenDrawer,
                                modifier = Modifier.testTag("browser_drawer_button")
                            ) {
                                Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                            }
                        } else {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("browser_back")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (path == rootPath) (currentVol?.label ?: stringResource(R.string.main_storage)) else File(path).name,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 19.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { dualPaneEnabled = !dualPaneEnabled },
                            modifier = Modifier.testTag("browser_dual_pane_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerticalSplit,
                                contentDescription = stringResource(R.string.dual_pane_toggle),
                                tint = if (dualPaneEnabled) accent else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { onSetSearchOpen(true) },
                            modifier = Modifier.testTag("browser_search_btn")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                        }
                        Box {
                            IconButton(
                                onClick = { viewSortMenuExpanded = true },
                                modifier = Modifier.testTag("browser_view_sort_btn")
                            ) {
                                Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.cd_view_sort))
                            }
                            DropdownMenu(
                                expanded = viewSortMenuExpanded,
                                onDismissRequest = { viewSortMenuExpanded = false }
                            ) {
                                ViewMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(viewModeLabelRes(mode))) },
                                        leadingIcon = { Icon(viewModeIcon(mode), contentDescription = null) },
                                        trailingIcon = {
                                            if (effectiveMode == mode) {
                                                Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
                                            }
                                        },
                                        onClick = {
                                            onSetViewMode(mode, activeScopePath)
                                            viewSortMenuExpanded = false
                                        }
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_customize_view)) },
                                    leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null, tint = accent) },
                                    onClick = {
                                        viewSortMenuExpanded = false
                                        showCustomizeDialog = true
                                    }
                                )
                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                                listOf(
                                    SortField.NAME to R.string.sort_name,
                                    SortField.DATE to R.string.sort_date,
                                    SortField.SIZE to R.string.sort_size,
                                    SortField.TYPE to R.string.sort_type
                                ).forEach { (field, resId) ->
                                    val selected = effectiveSort.field == field
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(resId) + if (selected) {
                                                    if (effectiveSort.order == SortOrder.ASC) " ↑" else " ↓"
                                                } else ""
                                            )
                                        },
                                        onClick = {
                                            val nextOrder = if (selected && effectiveSort.order == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
                                            onSetSort(field, nextOrder)
                                            viewSortMenuExpanded = false
                                        }
                                    )
                                }
                                if (hasSortOverride) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sort_reset_folder), color = accent) },
                                        onClick = {
                                            onResetFolderSort(path)
                                            viewSortMenuExpanded = false
                                        }
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                                listOf(
                                    FileGroupMode.NONE to R.string.group_none,
                                    FileGroupMode.CATEGORY to R.string.group_category,
                                    FileGroupMode.DATE to R.string.group_date
                                ).forEach { (gMode, resId) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(resId)) },
                                        trailingIcon = {
                                            if (userPrefs.groupMode == gMode) {
                                                Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
                                            }
                                        },
                                        onClick = {
                                            onSetGroupMode(gMode)
                                            viewSortMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton(
                                onClick = { overflowMenuExpanded = true },
                                modifier = Modifier.testTag("browser_more_btn")
                            ) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
                            }
                            DropdownMenu(
                                expanded = overflowMenuExpanded,
                                onDismissRequest = { overflowMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_new_folder)) },
                                    leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                                    onClick = { overflowMenuExpanded = false; showNewFolderDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_new_file)) },
                                    leadingIcon = { Icon(Icons.Filled.NoteAdd, contentDescription = null) },
                                    onClick = { overflowMenuExpanded = false; showNewFileDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.dual_pane_toggle)) },
                                    leadingIcon = { Icon(Icons.Filled.VerticalSplit, contentDescription = null) },
                                    trailingIcon = {
                                        if (dualPaneEnabled) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
                                        }
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        dualPaneEnabled = !dualPaneEnabled
                                    }
                                )
                                if (userPrefs.showBookmarkMenu) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    if (isBookmarked) R.string.action_remove_bookmark
                                                    else R.string.action_add_bookmark
                                                )
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                if (isBookmarked) Icons.Filled.BookmarkRemove else Icons.Filled.BookmarkAdd,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = { overflowMenuExpanded = false; onToggleBookmark(path) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.settings_show_hidden)) },
                                    trailingIcon = {
                                        if (userPrefs.showHidden) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
                                        }
                                    },
                                    onClick = { overflowMenuExpanded = false; onSetShowHidden(!userPrefs.showHidden) }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_refresh)) },
                                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                    onClick = { overflowMenuExpanded = false; onRefresh() }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.playlist_title)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        pendingPlaylistTrack = null
                                        showPlaylistsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.settings_title)) },
                                    leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                    onClick = { overflowMenuExpanded = false; onOpenSettings() }
                                )
                            }
                        }
                    }
                }
            }

            // Screenshot 4 Slim Breadcrumb Strip: 🏠 > 💾 > folder  |  [◔ 64% UTILIZADO]
            ScreenshotBreadcrumbBar(
                currentPath = path,
                rootPath = rootPath,
                usedFraction = currentVol?.usedFraction ?: 0f,
                onNavigateHome = onNavigateHome,
                onNavigatePath = onNavigatePath
            )

            // Folder Tabs Bar (+)
            if (!selectionMode && !uiState.isSearchOpen) {
                FolderTabsBar(
                    tabs = tabs,
                    activeTabId = activeTabId,
                    volumes = uiState.volumes,
                    onSelectTab = { selectedTab ->
                        activeTabId = selectedTab.id
                        if (selectedTab.path != path) {
                            onNavigatePath(selectedTab.path)
                        }
                    },
                    onAddTab = {
                        val defaultNewPath = uiState.volumes.firstOrNull { it.isPrimary }?.path ?: rootPath
                        val newEntry = BrowserTabEntry(nextTabId++, defaultNewPath, rootPath)
                        tabs.add(newEntry)
                        activeTabId = newEntry.id
                        if (newEntry.path != path) {
                            onNavigatePath(newEntry.path)
                        }
                    },
                    onCloseTab = { closeId ->
                        if (tabs.size <= 1) return@FolderTabsBar
                        val closeIdx = tabs.indexOfFirst { it.id == closeId }
                        if (closeIdx < 0) return@FolderTabsBar
                        val wasActive = closeId == activeTabId
                        tabs.removeAt(closeIdx)
                        if (wasActive) {
                            val fallback = tabs[closeIdx.coerceAtMost(tabs.lastIndex)]
                            activeTabId = fallback.id
                            if (fallback.path != path) {
                                onNavigatePath(fallback.path)
                            }
                        }
                    }
                )
            }

            // Optional Fluent 2 quick command chips (controlled from Settings -> Show advanced menus)
            if (userPrefs.showQuickCommandsBar && !selectionMode && !uiState.isSearchOpen) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    FluentCommandChip(
                        icon = Icons.Filled.CreateNewFolder,
                        label = stringResource(R.string.action_new_folder),
                        onClick = { showNewFolderDialog = true }
                    )
                    Box {
                        FluentCommandChip(
                            icon = Icons.AutoMirrored.Filled.Sort,
                            label = stringResource(R.string.action_sort) + if (userPrefs.sortOrder == SortOrder.ASC) " ↑" else " ↓",
                            onClick = { sortMenuExpanded = true }
                        )
                        DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                            listOf(
                                SortField.NAME to R.string.sort_name,
                                SortField.DATE to R.string.sort_date,
                                SortField.SIZE to R.string.sort_size,
                                SortField.TYPE to R.string.sort_type
                            ).forEach { (field, resId) ->
                                val selected = userPrefs.sortField == field
                                DropdownMenuItem(
                                    text = { Text(stringResource(resId)) },
                                    onClick = {
                                        val nextOrder = if (selected && userPrefs.sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
                                        onSetSort(field, nextOrder)
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    FluentCommandChip(
                        icon = Icons.Filled.Refresh,
                        label = stringResource(R.string.action_refresh),
                        onClick = onRefresh
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = ext.border)

            // Paste banner
            val cb = uiState.clipboard
            AnimatedVisibility(visible = cb != null && !selectionMode) {
                if (cb != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(accent.copy(alpha = 0.10f))
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentPaste,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.paste_pending,
                                stringResource(if (cb.operation == ClipboardOp.COPY) R.string.action_copy else R.string.action_move),
                                cb.paths.size
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearClipboard) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        TextButton(onClick = onPaste, modifier = Modifier.testTag("paste_button")) {
                            Text(stringResource(R.string.action_paste), color = accent)
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                }
            }

            // Fluent 2 Detailed Table header when in DETAILED view (single pane)
            if (!dualPaneEnabled && effectiveMode == ViewMode.DETAILED && items.isNotEmpty() && !uiState.isLoading) {
                FluentDetailedTableHeader()
                HorizontalDivider(thickness = 1.dp, color = ext.border)
            }

            // Content area (Primary Pane + optional Side-by-Side Secondary Pane)
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pinchToZoomViewMode(
                        currentSettings = effectiveDisplay,
                        enabled = !selectionMode && items.isNotEmpty(),
                        onLivePreview = { livePinchDisplay = it },
                        onCommitSettings = { committed ->
                            livePinchDisplay = null
                            onUpdateDisplaySettings(committed, activeScopePath)
                        }
                    )
            ) {
                when {
                    uiState.isLoading -> {
                        CircularProgressIndicator(
                            color = accent,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    uiState.errorMessage != null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize().padding(32.dp)
                        ) {
                            Icon(Icons.Filled.FolderOff, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(uiState.errorMessage, style = MaterialTheme.typography.bodyMedium, color = ext.mutedText)
                        }
                    }
                    items.isEmpty() -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize().padding(32.dp)
                        ) {
                            Icon(Icons.Filled.FolderOff, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(if (uiState.isSearchOpen) R.string.empty_search else R.string.empty_folder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ext.mutedText
                            )
                        }
                    }
                    else -> {
                        val spacingDp = DisplayLayoutMath.effectiveSpacingDp(renderDisplay).dp
                        val savedPos = remember(path) { onGetScrollPosition(path) }
                        val flattenedAnchorPaths = remember(items, groupedSections) {
                            if (groupedSections.isEmpty()) {
                                items.map { it.path }
                            } else {
                                buildList<String?> {
                                    groupedSections.forEach { section ->
                                        add(section.items.firstOrNull()?.path)
                                        section.items.forEach { add(it.path) }
                                    }
                                }
                            }
                        }
                        AnimatedContent(
                            targetState = renderDisplay,
                            transitionSpec = {
                                fadeIn(TodFilesMotion.snappySpring()) togetherWith fadeOut(TodFilesMotion.snappySpring())
                            },
                            label = "browserViewMode"
                        ) { settings ->
                            val mode = settings.viewMode
                            if (DisplayLayoutMath.isGridMode(mode)) {
                                val initialIdx = remember(path, anchorPath, flattenedAnchorPaths) {
                                    anchorPath?.let { ap ->
                                        if (groupedSections.isEmpty()) items.indexOfFirst { it.path == ap }.takeIf { it >= 0 }
                                        else flattenedAnchorPaths.indexOfFirst { it == ap }.takeIf { it >= 0 }
                                    } ?: savedPos.first
                                }
                                val gridState = rememberLazyGridState(
                                    initialFirstVisibleItemIndex = initialIdx,
                                    initialFirstVisibleItemScrollOffset = if (anchorPath != null) 0 else savedPos.second
                                )
                                val firstGridIdx by remember(gridState) { derivedStateOf { gridState.firstVisibleItemIndex } }
                                LaunchedEffect(firstGridIdx, flattenedAnchorPaths) {
                                    flattenedAnchorPaths.getOrNull(firstGridIdx)?.let { anchorPath = it }
                                }
                                DisposableEffect(path, gridState, flattenedAnchorPaths) {
                                    onDispose {
                                        val firstIdx = gridState.firstVisibleItemIndex
                                        anchorPath = flattenedAnchorPaths.getOrNull(firstIdx)
                                        onSaveScrollPosition(path, firstIdx, gridState.firstVisibleItemScrollOffset)
                                    }
                                }
                                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                    val columnsCount = DisplayLayoutMath.resolveGridColumns(
                                        mode = mode,
                                        availableWidthDp = (maxWidth.value - 24f).coerceAtLeast(240f),
                                        iconScalePercent = settings.iconScalePercent,
                                        spacingDp = settings.itemSpacingDp,
                                        manualColumns = settings.manualColumns
                                    )
                                    LazyVerticalGrid(
                                        state = gridState,
                                        columns = GridCells.Fixed(columnsCount),
                                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 96.dp),
                                        horizontalArrangement = Arrangement.spacedBy(spacingDp),
                                        verticalArrangement = Arrangement.spacedBy(spacingDp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        if (groupedSections.isNotEmpty()) {
                                            groupedSections.forEach { section ->
                                                item(key = section.key, span = { GridItemSpan(maxLineSpan) }) {
                                                    GroupSectionHeader(
                                                        label = groupSectionLabel(section.kind, section.dateBucket),
                                                        count = section.items.size
                                                    )
                                                }
                                                items(section.items, key = { it.path }) { item ->
                                                    val selected = item.path in uiState.selectedPaths
                                                    val onItemClick = {
                                                        if (selectionMode) onToggleSelect(item.path)
                                                        else onOpenItem(item, items)
                                                    }
                                                    when (mode) {
                                                        ViewMode.GALLERY -> FileGalleryCard(
                                                            item = item, isSelected = selected, showExtensions = userPrefs.showExtensions,
                                                            useBinaryUnits = userPrefs.sizeUnitBinary, displaySettings = settings,
                                                            onClick = onItemClick, onLongClick = { onToggleSelect(item.path) }
                                                        )
                                                        ViewMode.MOSAIC -> FileMosaicTile(
                                                            item = item, isSelected = selected, showExtensions = userPrefs.showExtensions,
                                                            displaySettings = settings, onClick = onItemClick, onLongClick = { onToggleSelect(item.path) }
                                                        )
                                                        else -> FileGridTile(
                                                            item = item, isSelected = selected, showExtensions = userPrefs.showExtensions,
                                                            useBinaryUnits = userPrefs.sizeUnitBinary, displaySettings = settings,
                                                            onClick = onItemClick, onLongClick = { onToggleSelect(item.path) }
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            items(items, key = { it.path }) { item ->
                                                val selected = item.path in uiState.selectedPaths
                                                val onItemClick = {
                                                    if (selectionMode) onToggleSelect(item.path)
                                                    else onOpenItem(item, items)
                                                }
                                                when (mode) {
                                                    ViewMode.GALLERY -> FileGalleryCard(
                                                        item = item,
                                                        isSelected = selected,
                                                        showExtensions = userPrefs.showExtensions,
                                                        useBinaryUnits = userPrefs.sizeUnitBinary,
                                                        displaySettings = settings,
                                                        onClick = onItemClick,
                                                        onLongClick = { onToggleSelect(item.path) }
                                                    )
                                                    ViewMode.MOSAIC -> FileMosaicTile(
                                                        item = item,
                                                        isSelected = selected,
                                                        showExtensions = userPrefs.showExtensions,
                                                        displaySettings = settings,
                                                        onClick = onItemClick,
                                                        onLongClick = { onToggleSelect(item.path) }
                                                    )
                                                    else -> FileGridTile(
                                                        item = item,
                                                        isSelected = selected,
                                                        showExtensions = userPrefs.showExtensions,
                                                        useBinaryUnits = userPrefs.sizeUnitBinary,
                                                        displaySettings = settings,
                                                        onClick = onItemClick,
                                                        onLongClick = { onToggleSelect(item.path) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                val initialIdx = remember(path, anchorPath, flattenedAnchorPaths) {
                                    anchorPath?.let { ap ->
                                        if (groupedSections.isEmpty()) items.indexOfFirst { it.path == ap }.takeIf { it >= 0 }
                                        else flattenedAnchorPaths.indexOfFirst { it == ap }.takeIf { it >= 0 }
                                    } ?: savedPos.first
                                }
                                val listState = rememberLazyListState(
                                    initialFirstVisibleItemIndex = initialIdx,
                                    initialFirstVisibleItemScrollOffset = if (anchorPath != null) 0 else savedPos.second
                                )
                                val firstListIdx by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex } }
                                LaunchedEffect(firstListIdx, flattenedAnchorPaths) {
                                    flattenedAnchorPaths.getOrNull(firstListIdx)?.let { anchorPath = it }
                                }
                                DisposableEffect(path, listState, flattenedAnchorPaths) {
                                    onDispose {
                                        val firstIdx = listState.firstVisibleItemIndex
                                        anchorPath = flattenedAnchorPaths.getOrNull(firstIdx)
                                        onSaveScrollPosition(path, firstIdx, listState.firstVisibleItemScrollOffset)
                                    }
                                }
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(bottom = 96.dp),
                                    verticalArrangement = Arrangement.spacedBy(
                                        if (mode == ViewMode.COMPACT_LIST) (spacingDp * 0.25f) else (spacingDp * 0.5f)
                                    ),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    if (groupedSections.isNotEmpty()) {
                                        groupedSections.forEach { section ->
                                            item(key = section.key) {
                                                GroupSectionHeader(
                                                    label = groupSectionLabel(section.kind, section.dateBucket),
                                                    count = section.items.size
                                                )
                                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                                            }
                                            items(section.items, key = { it.path }) { item ->
                                                val selected = item.path in uiState.selectedPaths
                                                FileListRow(
                                                    item = item,
                                                    isSelected = selected,
                                                    selectionMode = selectionMode,
                                                    showExtensions = userPrefs.showExtensions,
                                                    showDetailedMeta = mode == ViewMode.DETAILED,
                                                    useBinaryUnits = userPrefs.sizeUnitBinary,
                                                    dateFormatStyle = userPrefs.dateFormatStyle,
                                                    displaySettings = settings,
                                                    onClick = {
                                                        if (selectionMode) onToggleSelect(item.path)
                                                        else onOpenItem(item, items)
                                                    },
                                                    onLongClick = { onToggleSelect(item.path) }
                                                )
                                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                                            }
                                        }
                                    } else {
                                        items(items, key = { it.path }) { item ->
                                            val selected = item.path in uiState.selectedPaths
                                            FileListRow(
                                                item = item,
                                                isSelected = selected,
                                                selectionMode = selectionMode,
                                                showExtensions = userPrefs.showExtensions,
                                                showDetailedMeta = mode == ViewMode.DETAILED,
                                                useBinaryUnits = userPrefs.sizeUnitBinary,
                                                dateFormatStyle = userPrefs.dateFormatStyle,
                                                displaySettings = settings,
                                                onClick = {
                                                    if (selectionMode) onToggleSelect(item.path)
                                                    else onOpenItem(item, items)
                                                },
                                                onLongClick = { onToggleSelect(item.path) }
                                            )
                                            // Full-width crisp 1.dp hairline divider matching Screenshot 4
                                            HorizontalDivider(thickness = 1.dp, color = ext.border)
                                        }
                                    }
                                }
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
            if (dualPaneEnabled) {
                VerticalDivider(thickness = 1.dp, color = ext.border)
                val initialSecondary = remember(rootPath, uiState.volumes) {
                    val dl = android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS
                    )
                    if (dl.isDirectory && dl.absolutePath != path) dl.absolutePath else rootPath
                }
                SecondaryFolderPane(
                    primaryPath = path,
                    primarySelectedPaths = uiState.selectedPaths,
                    initialPath = initialSecondary,
                    volumes = uiState.volumes,
                    userPrefs = userPrefs,
                    refreshTrigger = dualPaneSyncTick,
                    onOpenFile = onOpenItem,
                    onCopyMoveBetweenPanes = { srcPaths, destDir, isMove ->
                        onCopyMoveTo?.invoke(srcPaths, destDir, isMove)
                    },
                    onCreateFolderInDir = onCreateFolderInDir,
                    modifier = Modifier.weight(1f)
                )
            }
            }
        }

        // Fluent 2 Floating Pill Multi-Select Dock
        AnimatedVisibility(
            visible = selectionMode,
            enter = slideInVertically(TodFilesMotion.spatialOffsetSpring()) { it } + fadeIn(),
            exit = slideOutVertically(TodFilesMotion.spatialOffsetSpring()) { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            val selectedList = uiState.selectedPaths.toList()
            val singleItem = if (selectedList.size == 1) items.firstOrNull { it.path == selectedList.first() } else null
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (ext.isPaperTheme) Modifier.paperCardSurface(24.dp, "browser_selection_bar")
                        else Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surface)
                    )
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                ActionBarButton(Icons.Filled.ContentCopy, stringResource(R.string.action_copy)) {
                    onQueueClipboard(selectedList, ClipboardOp.COPY)
                }
                ActionBarButton(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.action_move)) {
                    onQueueClipboard(selectedList, ClipboardOp.MOVE)
                }
                if (onCopyMoveTo != null) {
                    ActionBarButton(Icons.Filled.ContentCopy, stringResource(R.string.action_copy_to)) {
                        copyMoveTarget = selectedList to false
                    }
                    ActionBarButton(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.action_move_to)) {
                        copyMoveTarget = selectedList to true
                    }
                }
                if (singleItem != null) {
                    ActionBarButton(Icons.Filled.DriveFileRenameOutline, stringResource(R.string.action_rename)) {
                        renameTarget = singleItem
                    }
                } else {
                    ActionBarButton(Icons.Filled.DriveFileRenameOutline, stringResource(R.string.action_rename)) {
                        batchRenameTargets = items.filter { it.path in uiState.selectedPaths }
                    }
                }
                ActionBarButton(Icons.Filled.FolderZip, stringResource(R.string.action_compress_short)) {
                    compressTargetPaths = selectedList
                }
                if (onMoveToVault != null && items.any { it.path in uiState.selectedPaths && !it.isDirectory }) {
                    ActionBarButton(Icons.Filled.Lock, stringResource(R.string.vault_move_here)) {
                        val fileOnlyPaths = items.filter { it.path in uiState.selectedPaths && !it.isDirectory }.map { it.path }
                        if (fileOnlyPaths.isNotEmpty()) {
                            onMoveToVault(fileOnlyPaths)
                        }
                    }
                }
                ActionBarButton(Icons.Filled.Share, stringResource(R.string.action_share)) {
                    onShare(selectedList)
                }
                if (singleItem != null) {
                    ActionBarButton(Icons.Filled.Info, stringResource(R.string.action_info_short)) {
                        propertiesTarget = singleItem
                    }
                }
                ActionBarButton(Icons.Filled.Delete, stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error) {
                    val decision = DeletePolicyResolver.resolve(
                        moveToTrashByDefault = userPrefs.moveToTrashByDefault,
                        confirmTrashDelete = userPrefs.confirmTrashDelete
                    )
                    if (!decision.shouldPrompt) {
                        onDelete(selectedList, decision.permanent)
                    } else {
                        deleteConfirmPaths = selectedList
                    }
                }
            }
        }

        // Expressive FAB
        if (!selectionMode && !uiState.isSearchOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp)
            ) {
                FloatingActionButton(
                    onClick = { showCreateMenu = true },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = accent,
                    contentColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier.testTag("browser_fab_new")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_new))
                }
                DropdownMenu(expanded = showCreateMenu, onDismissRequest = { showCreateMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_new_folder)) },
                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                        onClick = { showCreateMenu = false; showNewFolderDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_new_file)) },
                        leadingIcon = { Icon(Icons.Filled.NoteAdd, contentDescription = null) },
                        onClick = { showCreateMenu = false; showNewFileDialog = true }
                    )
                }
            }
        }
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = stringResource(R.string.action_new_folder),
            initialValue = "",
            confirmLabel = stringResource(R.string.action_ok),
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name -> showNewFolderDialog = false; onCreateFolder(name) }
        )
    }

    if (showNewFileDialog) {
        TextInputDialog(
            title = stringResource(R.string.action_new_file),
            initialValue = "notes.txt",
            confirmLabel = stringResource(R.string.action_ok),
            onDismiss = { showNewFileDialog = false },
            onConfirm = { name -> showNewFileDialog = false; onCreateFile(name) }
        )
    }

    renameTarget?.let { item ->
        TextInputDialog(
            title = stringResource(R.string.action_rename),
            initialValue = item.name,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { renameTarget = null },
            onConfirm = { newName -> renameTarget = null; onRename(item.path, newName) }
        )
    }

    copyMoveTarget?.let { (paths, isMove) ->
        if (onCopyMoveTo != null) {
            UniversalPickerDialog(
                mode = PickerMode.FOLDER,
                title = stringResource(if (isMove) R.string.action_move_to else R.string.action_copy_to),
                initialPath = path,
                volumes = uiState.volumes,
                bookmarks = userPrefs.bookmarks,
                recentPaths = userPrefs.recentFolderPaths,
                requireWritable = true,
                onDismiss = { copyMoveTarget = null },
                onConfirmPaths = { chosen ->
                    copyMoveTarget = null
                    chosen.firstOrNull()?.let { dest ->
                        onCopyMoveTo(paths, File(dest), isMove)
                    }
                }
            )
        }
    }

    compressTargetPaths?.let { paths ->
        AdvancedCompressDialog(
            initialName = if (paths.size == 1) "${File(paths.first()).nameWithoutExtension}.zip" else "archive.zip",
            initialDestinationDir = File(paths.first()).parent ?: path,
            volumes = uiState.volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            onDismiss = { compressTargetPaths = null },
            onConfirm = { name, destDir, level, fmt ->
                compressTargetPaths = null
                if (fmt == ArchiveOutputFormat.SEVEN_ZIP || fmt == ArchiveOutputFormat.TAR_BZ2 || fmt == ArchiveOutputFormat.TAR_XZ) {
                    onCompressExtended?.invoke(paths, destDir, name, fmt)
                        ?: onCompressAdvanced(paths, destDir, name, level, fmt.toTarContainer())
                } else {
                    onCompressAdvanced(paths, destDir, name, level, fmt.toTarContainer())
                }
            },
            onConfirmWithPassword = { name, destDir, level, fmt, password ->
                compressTargetPaths = null
                if (fmt == ArchiveOutputFormat.SEVEN_ZIP || fmt == ArchiveOutputFormat.TAR_BZ2 || fmt == ArchiveOutputFormat.TAR_XZ) {
                    password?.fill('\u0000')
                    onCompressExtended?.invoke(paths, destDir, name, fmt)
                        ?: onCompressAdvanced(paths, destDir, name, level, fmt.toTarContainer())
                } else if (onCompressAdvancedWithPassword != null) {
                    onCompressAdvancedWithPassword(paths, destDir, name, level, fmt.toTarContainer(), password)
                } else {
                    password?.fill('\u0000')
                    onCompressAdvanced(paths, destDir, name, level, fmt.toTarContainer())
                }
            }
        )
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
                    onDelete(paths, !userPrefs.moveToTrashByDefault)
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
                TextButton(onClick = { deleteConfirmPaths = null }) { Text(stringResource(R.string.action_cancel)) }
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
            onToggleBookmark = { onToggleBookmark(item.path) },
            metadataEntries = propertiesMetadata,
            onOpenChecksums = if (!item.isDirectory && onComputeChecksums != null && onParseChecksumFile != null) {
                {
                    val target = item
                    propertiesTarget = null
                    checksumTarget = target
                }
            } else null,
            onOpenHexViewer = if (!item.isDirectory && onOpenHexViewer != null) {
                {
                    val targetPath = item.path
                    propertiesTarget = null
                    onOpenHexViewer(targetPath)
                }
            } else null,
            onOpenCompare = if (onOpenCompare != null) {
                {
                    val targetPath = item.path
                    propertiesTarget = null
                    onOpenCompare(targetPath, null)
                }
            } else null,
            onEditAudioTags = if (!item.isDirectory && item.kind == FileKind.AUDIO) {
                {
                    val target = item
                    propertiesTarget = null
                    audioTagsTarget = target
                }
            } else null,
            onAddToPlaylist = if (!item.isDirectory && item.kind == FileKind.AUDIO) {
                {
                    val targetPath = item.path
                    propertiesTarget = null
                    pendingPlaylistTrack = targetPath
                    showPlaylistsDialog = true
                }
            } else null,
            onCopied = { onNotify(copiedLabel) }
        )
    }

    audioTagsTarget?.let { target ->
        AudioMetadataDialog(
            filePath = target.path,
            onSaved = { savedPath -> onAudioTagsSaved(savedPath) },
            onNotify = onNotify,
            onDismiss = { audioTagsTarget = null }
        )
    }

    if (showPlaylistsDialog) {
        PlaylistDialog(
            playlists = userPrefs.playlists,
            pendingTrackToAdd = pendingPlaylistTrack,
            volumes = uiState.volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            onSavePlaylists = onSavePlaylists,
            onPlayQueue = onPlayQueue,
            onNotify = onNotify,
            onDismiss = {
                showPlaylistsDialog = false
                pendingPlaylistTrack = null
            }
        )
    }

    checksumTarget?.let { target ->
        if (onComputeChecksums != null && onParseChecksumFile != null) {
            ChecksumsDialog(
                file = File(target.path),
                onCompute = onComputeChecksums,
                onParseChecksumFile = onParseChecksumFile,
                onNotify = onNotify,
                volumes = uiState.volumes,
                bookmarks = userPrefs.bookmarks,
                recentPaths = userPrefs.recentFolderPaths,
                onDismiss = { checksumTarget = null }
            )
        }
    }

    batchRenameTargets?.let { targets ->
        BatchRenameDialog(
            items = targets,
            onDismiss = { batchRenameTargets = null },
            onApply = { spec ->
                batchRenameTargets = null
                onBatchRename(targets, spec)
            }
        )
    }

    if (showSelectByFilterDialog) {
        SelectByFilterDialog(
            onSelectByExtension = { extFilter -> onSelectByExtension(items, extFilter) },
            onSelectByCategory = { kind -> onSelectByCategory(items, kind) },
            onDismiss = { showSelectByFilterDialog = false }
        )
    }

    if (showCustomizeDialog) {
        DisplayCustomizationDialog(
            globalSettings = userPrefs.displaySettings,
            folderPath = path,
            folderOverride = folderOverride,
            previewItems = items,
            onApply = onUpdateDisplaySettings,
            onReset = onResetDisplaySettings,
            onDismiss = { showCustomizeDialog = false }
        )
    }
}

@Composable
private fun groupSectionLabel(kind: FileKind?, dateBucket: DateGroupBucket?): String {
    return when {
        kind != null -> when (kind) {
            FileKind.FOLDER -> stringResource(R.string.drawer_tab_folders)
            FileKind.IMAGE -> stringResource(R.string.cat_images)
            FileKind.VIDEO -> stringResource(R.string.cat_videos)
            FileKind.AUDIO -> stringResource(R.string.cat_audio)
            FileKind.DOCUMENT -> stringResource(R.string.cat_documents)
            FileKind.PDF -> "PDF"
            FileKind.TEXT -> stringResource(R.string.group_text)
            FileKind.ARCHIVE -> stringResource(R.string.cat_archives)
            FileKind.APK -> stringResource(R.string.cat_apks)
            FileKind.UNKNOWN -> stringResource(R.string.cat_other)
        }
        dateBucket != null -> when (dateBucket) {
            DateGroupBucket.TODAY -> stringResource(R.string.search_date_today)
            DateGroupBucket.THIS_WEEK -> stringResource(R.string.search_date_7d)
            DateGroupBucket.THIS_MONTH -> stringResource(R.string.search_date_30d)
            DateGroupBucket.OLDER -> stringResource(R.string.search_date_old)
        }
        else -> ""
    }
}

@Composable
private fun GroupSectionHeader(label: String, count: Int) {
    val ext = LocalTodFilesColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = ext.mutedText
        )
    }
}

@Composable
private fun ScreenshotBreadcrumbBar(
    currentPath: String,
    rootPath: String,
    usedFraction: Float,
    onNavigateHome: () -> Unit,
    onNavigatePath: (String) -> Unit
) {
    val ext = LocalTodFilesColors.current
    val segments = remember(currentPath, rootPath) {
        val list = mutableListOf<Pair<String, String>>()
        if (currentPath.startsWith(rootPath) && currentPath != rootPath) {
            val rel = currentPath.removePrefix(rootPath).trim('/')
            var acc = rootPath
            if (rel.isNotEmpty()) {
                rel.split('/').forEach { part ->
                    acc = if (acc.endsWith('/')) "$acc$part" else "$acc/$part"
                    list.add(part to acc)
                }
            }
        }
        list
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onNavigateHome)
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                HomeHouseIcon(size = 22.dp)
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = ext.mutedText,
                modifier = Modifier.size(16.dp)
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onNavigatePath(rootPath) }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                StorageDriveIcon(size = 20.dp)
            }
            segments.forEachIndexed { idx, (label, targetPath) ->
                val isLast = idx == segments.lastIndex
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = ext.mutedText,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 13.sp
                    ),
                    color = if (isLast) MaterialTheme.colorScheme.onSurface else ext.mutedText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onNavigatePath(targetPath) }
                        .padding(horizontal = 5.dp, vertical = 3.dp)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        StorageUsagePillBadge(usedFraction = usedFraction)
    }
}

@Composable
private fun FluentCommandChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(TodFilesRadius.Pill)
            .border(1.dp, ext.border, TodFilesRadius.Pill)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

@Composable
private fun ActionBarButton(
    icon: ImageVector,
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
