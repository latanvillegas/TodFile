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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.ClipboardOp
import com.example.core.fs.DeletePolicyResolver
import com.example.core.fs.FileItem
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.ViewMode
import com.example.data.UserPrefs
import com.example.ui.components.FileGridTile
import com.example.ui.components.FileListRow
import com.example.ui.components.FluentDetailedTableHeader
import com.example.ui.components.HomeHouseIcon
import com.example.ui.components.PropertiesDialog
import com.example.ui.components.StorageDriveIcon
import com.example.ui.components.StorageUsagePillBadge
import com.example.ui.components.TextInputDialog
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
    onSetViewMode: (ViewMode) -> Unit,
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
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val selectionMode = uiState.selectedPaths.isNotEmpty()
    val items = if (uiState.isSearchOpen && uiState.searchQuery.isNotBlank()) {
        uiState.searchResults
    } else {
        uiState.browserItems
    }
    val currentVol = uiState.volumes.firstOrNull { rootPath == it.path }
        ?: uiState.volumes.firstOrNull { it.isPrimary }
    val isBookmarked = path in userPrefs.bookmarks

    var viewSortMenuExpanded by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var deleteConfirmPaths by remember { mutableStateOf<List<String>?>(null) }
    var compressTargetPaths by remember { mutableStateOf<List<String>?>(null) }
    var propertiesTarget by remember { mutableStateOf<FileItem?>(null) }
    var propertiesSha by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(propertiesTarget) {
        propertiesSha = null
        val target = propertiesTarget
        if (target != null && !target.isDirectory) {
            propertiesSha = onComputeSha256(File(target.path))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar matching Screenshot 4: ≡ | Almacenamiento principal | Search | Tune | ⋮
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
                        Text(
                            text = pluralStringResource(R.plurals.selected_count, uiState.selectedPaths.size, uiState.selectedPaths.size),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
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
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_search_input")
                        )
                    }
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
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_view_list)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ViewList, contentDescription = null) },
                                    trailingIcon = {
                                        if (userPrefs.viewMode == ViewMode.LIST) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.SettingsTeal)
                                        }
                                    },
                                    onClick = { onSetViewMode(ViewMode.LIST); viewSortMenuExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_view_grid)) },
                                    leadingIcon = { Icon(Icons.Filled.GridView, contentDescription = null) },
                                    trailingIcon = {
                                        if (userPrefs.viewMode == ViewMode.GRID) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.SettingsTeal)
                                        }
                                    },
                                    onClick = { onSetViewMode(ViewMode.GRID); viewSortMenuExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_view_detailed)) },
                                    leadingIcon = { Icon(Icons.Filled.ViewAgenda, contentDescription = null) },
                                    trailingIcon = {
                                        if (userPrefs.viewMode == ViewMode.DETAILED) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.SettingsTeal)
                                        }
                                    },
                                    onClick = { onSetViewMode(ViewMode.DETAILED); viewSortMenuExpanded = false }
                                )
                                HorizontalDivider(thickness = 1.dp, color = ext.border)
                                listOf(
                                    SortField.NAME to R.string.sort_name,
                                    SortField.DATE to R.string.sort_date,
                                    SortField.SIZE to R.string.sort_size,
                                    SortField.TYPE to R.string.sort_type
                                ).forEach { (field, resId) ->
                                    val selected = userPrefs.sortField == field
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(resId) + if (selected) {
                                                    if (userPrefs.sortOrder == SortOrder.ASC) " ↑" else " ↓"
                                                } else ""
                                            )
                                        },
                                        onClick = {
                                            val nextOrder = if (selected && userPrefs.sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
                                            onSetSort(field, nextOrder)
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
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.SettingsTeal)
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
                            .background(TodFilesColors.SettingsTeal.copy(alpha = 0.10f))
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentPaste,
                            contentDescription = null,
                            tint = TodFilesColors.SettingsTeal,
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
                            Text(stringResource(R.string.action_paste), color = TodFilesColors.SettingsTeal)
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                }
            }

            // Fluent 2 Detailed Table header when in DETAILED view
            if (userPrefs.viewMode == ViewMode.DETAILED && items.isNotEmpty() && !uiState.isLoading) {
                FluentDetailedTableHeader()
                HorizontalDivider(thickness = 1.dp, color = ext.border)
            }

            // Content area
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    uiState.isLoading -> {
                        CircularProgressIndicator(
                            color = TodFilesColors.SettingsTeal,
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
                        AnimatedContent(
                            targetState = userPrefs.viewMode,
                            transitionSpec = {
                                fadeIn(TodFilesMotion.snappySpring()) togetherWith fadeOut(TodFilesMotion.snappySpring())
                            },
                            label = "browserViewMode"
                        ) { mode ->
                            if (mode == ViewMode.GRID) {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 114.dp),
                                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 96.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(items, key = { it.path }) { item ->
                                        val selected = item.path in uiState.selectedPaths
                                        FileGridTile(
                                            item = item,
                                            isSelected = selected,
                                            showExtensions = userPrefs.showExtensions,
                                            useBinaryUnits = userPrefs.sizeUnitBinary,
                                            onClick = {
                                                if (selectionMode) onToggleSelect(item.path)
                                                else onOpenItem(item, items)
                                            },
                                            onLongClick = { onToggleSelect(item.path) }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    contentPadding = PaddingValues(bottom = 96.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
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
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, TodFilesColors.SettingsTeal.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                ActionBarButton(Icons.Filled.ContentCopy, stringResource(R.string.action_copy)) {
                    onQueueClipboard(selectedList, ClipboardOp.COPY)
                }
                ActionBarButton(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.action_move)) {
                    onQueueClipboard(selectedList, ClipboardOp.MOVE)
                }
                if (singleItem != null) {
                    ActionBarButton(Icons.Filled.DriveFileRenameOutline, stringResource(R.string.action_rename)) {
                        renameTarget = singleItem
                    }
                }
                ActionBarButton(Icons.Filled.FolderZip, stringResource(R.string.action_compress_short)) {
                    compressTargetPaths = selectedList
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
                    containerColor = TodFilesColors.SettingsTeal,
                    contentColor = Color.White,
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

    compressTargetPaths?.let { paths ->
        TextInputDialog(
            title = stringResource(R.string.action_compress),
            initialValue = if (paths.size == 1) "${File(paths.first()).nameWithoutExtension}.zip" else "archive.zip",
            confirmLabel = stringResource(R.string.action_ok),
            onDismiss = { compressTargetPaths = null },
            onConfirm = { name -> compressTargetPaths = null; onCompress(paths, name) }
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
        PropertiesDialog(
            item = item,
            sha256 = propertiesSha,
            onDismiss = { propertiesTarget = null },
            useBinaryUnits = userPrefs.sizeUnitBinary,
            dateFormatStyle = userPrefs.dateFormatStyle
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
