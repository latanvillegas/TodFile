package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.FileItem
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.StorageVolumeInfo
import com.example.data.UserPrefs
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class BrowserTabEntry(
    val id: Long,
    val path: String,
    val rootPath: String
)

/**
 * Compact horizontal Folder Tabs strip allowing instant 1-tap switching between multiple open
 * directories without losing scroll/navigation context.
 */
@Composable
fun FolderTabsBar(
    tabs: List<BrowserTabEntry>,
    activeTabId: Long,
    volumes: List<StorageVolumeInfo>,
    onSelectTab: (BrowserTabEntry) -> Unit,
    onAddTab: () -> Unit,
    onCloseTab: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
    val mainStorageLabel = stringResource(R.string.main_storage)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        tabs.forEach { tab ->
            val isActive = tab.id == activeTabId
            val label = remember(tab.path, tab.rootPath, volumes, mainStorageLabel) {
                if (tab.path == tab.rootPath) {
                    volumes.firstOrNull { it.path == tab.rootPath }?.label ?: mainStorageLabel
                } else {
                    File(tab.path).name.ifBlank { mainStorageLabel }
                }
            }
            val shape = RoundedCornerShape(12.dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(shape)
                    .background(
                        if (isActive) accent.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                    .border(
                        width = 1.dp,
                        color = if (isActive) accent.copy(alpha = 0.65f) else ext.border,
                        shape = shape
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(start = 10.dp, end = if (tabs.size > 1) 4.dp else 10.dp, top = 5.dp, bottom = 5.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Folder,
                    contentDescription = null,
                    tint = if (isActive) accent else TodFilesColors.FolderAmber,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isActive) accent else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tabs.size > 1) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onCloseTab(tab.id) }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_tab),
                            tint = ext.mutedText,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        // "+" button to open a new folder tab
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                .clickable(onClick = onAddTab)
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.action_new_tab),
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Secondary side-by-side folder pane for Tablet Dual-Pane (`Doble Panel`) workflows.
 * Supports independent directory navigation, multi-select, New Folder, and 1-tap verified
 * Copy / Move in either direction between the Primary and Secondary panes.
 */
@Composable
fun SecondaryFolderPane(
    primaryPath: String,
    primarySelectedPaths: Set<String>,
    initialPath: String,
    volumes: List<StorageVolumeInfo>,
    userPrefs: UserPrefs,
    refreshTrigger: Int,
    onOpenFile: (FileItem, List<FileItem>) -> Unit,
    onCopyMoveBetweenPanes: (paths: List<String>, destDir: File, isMove: Boolean) -> Unit,
    onCreateFolderInDir: (parentPath: String, folderName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal

    var panePath by remember { mutableStateOf(initialPath) }
    var paneItems by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var localRefresh by remember { mutableIntStateOf(0) }
    var selectedInSecondary by remember(panePath) { mutableStateOf<Set<String>>(emptySet()) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }

    val matchingVol = remember(panePath, volumes) {
        volumes.filter { SafePathGuard.isWithinBase(File(it.path), File(panePath)) }
            .maxByOrNull { it.path.length }
            ?: volumes.firstOrNull { it.isPrimary }
    }
    val paneRoot = matchingVol?.path ?: initialPath

    LaunchedEffect(panePath, userPrefs.showHidden, userPrefs.sortField, userPrefs.sortOrder, refreshTrigger, localRefresh) {
        isLoading = true
        paneItems = withContext(Dispatchers.IO) {
            loadLocalPaneItems(
                dirPath = panePath,
                showHidden = userPrefs.showHidden,
                sortField = userPrefs.sortField,
                sortOrder = userPrefs.sortOrder
            )
        }
        selectedInSecondary = selectedInSecondary.filterTo(HashSet()) { sel -> paneItems.any { it.path == sel } }
        isLoading = false
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = if (ext.isPaperTheme) 0.35f else 0.65f))
    ) {
        // Secondary pane header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 6.dp)
        ) {
            val canGoUp = panePath != paneRoot && File(panePath).parentFile != null
            IconButton(
                enabled = canGoUp,
                onClick = {
                    File(panePath).parentFile?.absolutePath?.let { panePath = it }
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = if (canGoUp) MaterialTheme.colorScheme.onSurface else ext.mutedText,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showFolderPicker = true }
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = if (panePath == paneRoot) (matchingVol?.label ?: File(panePath).name) else File(panePath).name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = panePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showFolderPicker = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.FolderOpen, contentDescription = stringResource(R.string.dual_pane_choose_folder), modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { showNewFolderDialog = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.CreateNewFolder, contentDescription = stringResource(R.string.action_new_folder), modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { localRefresh++ }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh), modifier = Modifier.size(18.dp))
            }
        }

        // Cross-pane 1-tap transfer banner (Primary -> Secondary OR Secondary -> Primary)
        if (primarySelectedPaths.isNotEmpty() && primaryPath != panePath) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accent.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.dual_pane_transfer_here, primarySelectedPaths.size),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = {
                    onCopyMoveBetweenPanes(primarySelectedPaths.toList(), File(panePath), false)
                    localRefresh++
                }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_copy))
                }
                TextButton(onClick = {
                    onCopyMoveBetweenPanes(primarySelectedPaths.toList(), File(panePath), true)
                    localRefresh++
                }) {
                    Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_move))
                }
            }
        } else if (selectedInSecondary.isNotEmpty() && primaryPath != panePath) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accent.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.dual_pane_transfer_left, selectedInSecondary.size),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = {
                    val list = selectedInSecondary.toList()
                    selectedInSecondary = emptySet()
                    onCopyMoveBetweenPanes(list, File(primaryPath), false)
                }) {
                    Text("← ${stringResource(R.string.action_copy)}")
                }
                TextButton(onClick = {
                    val list = selectedInSecondary.toList()
                    selectedInSecondary = emptySet()
                    onCopyMoveBetweenPanes(list, File(primaryPath), true)
                }) {
                    Text("← ${stringResource(R.string.action_move)}")
                }
                IconButton(onClick = { selectedInSecondary = emptySet() }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel), modifier = Modifier.size(15.dp))
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = ext.border)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> CircularProgressIndicator(color = accent, modifier = Modifier.align(Alignment.Center))
                paneItems.isEmpty() -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize().padding(24.dp)
                ) {
                    Icon(Icons.Filled.FolderOff, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.empty_folder), style = MaterialTheme.typography.bodySmall, color = ext.mutedText)
                }
                else -> {
                    val secSelectionMode = selectedInSecondary.isNotEmpty()
                    LazyColumn(contentPadding = PaddingValues(bottom = 80.dp)) {
                        items(paneItems, key = { it.path }) { item ->
                            val isSel = item.path in selectedInSecondary
                            FileListRow(
                                item = item,
                                isSelected = isSel,
                                selectionMode = secSelectionMode,
                                showExtensions = userPrefs.showExtensions,
                                showDetailedMeta = false,
                                useBinaryUnits = userPrefs.sizeUnitBinary,
                                dateFormatStyle = userPrefs.dateFormatStyle,
                                displaySettings = userPrefs.displaySettings,
                                onClick = {
                                    if (secSelectionMode) {
                                        selectedInSecondary = if (isSel) selectedInSecondary - item.path else selectedInSecondary + item.path
                                    } else if (item.isDirectory) {
                                        panePath = item.path
                                    } else {
                                        onOpenFile(item, paneItems)
                                    }
                                },
                                onLongClick = {
                                    selectedInSecondary = if (isSel) selectedInSecondary - item.path else selectedInSecondary + item.path
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = ext.border)
                        }
                    }
                }
            }
        }
    }

    if (showFolderPicker) {
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.dual_pane_choose_folder),
            initialPath = panePath,
            volumes = volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            onDismiss = { showFolderPicker = false },
            onConfirmPaths = { picked ->
                showFolderPicker = false
                picked.firstOrNull()?.let { panePath = it }
            }
        )
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = stringResource(R.string.action_new_folder),
            initialValue = "",
            confirmLabel = stringResource(R.string.action_ok),
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                onCreateFolderInDir(panePath, name)
                localRefresh++
            }
        )
    }
}

private fun loadLocalPaneItems(
    dirPath: String,
    showHidden: Boolean,
    sortField: SortField,
    sortOrder: SortOrder
): List<FileItem> {
    if (SafePathGuard.isRestrictedAndroidPath(dirPath)) return emptyList()
    val dir = File(dirPath)
    if (!dir.exists() || !dir.isDirectory) return emptyList()
    val raw = dir.listFiles()?.mapNotNull { f ->
        if (!showHidden && (f.isHidden || f.name.startsWith("."))) return@mapNotNull null
        if (f.name.startsWith(".todfiles_")) return@mapNotNull null
        val isDir = f.isDirectory
        FileItem(
            path = f.absolutePath,
            name = f.name,
            isDirectory = isDir,
            size = if (isDir) 0L else f.length().coerceAtLeast(0L),
            lastModified = f.lastModified(),
            kind = FileTypeClassifier.classify(f.name, isDir),
            childCount = if (isDir) (f.list()?.size ?: 0) else 0,
            isHidden = f.isHidden || f.name.startsWith("."),
            canRead = f.canRead(),
            canWrite = f.canWrite(),
            canExecute = f.canExecute()
        )
    }.orEmpty()

    val comparator = Comparator<FileItem> { a, b ->
        if (a.isDirectory != b.isDirectory) {
            return@Comparator if (a.isDirectory) -1 else 1
        }
        val cmp = when (sortField) {
            SortField.NAME -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
            SortField.DATE -> a.lastModified.compareTo(b.lastModified)
            SortField.SIZE -> a.size.compareTo(b.size)
            SortField.TYPE -> FileTypeClassifier.extensionOf(a.name).compareTo(FileTypeClassifier.extensionOf(b.name))
        }
        if (sortOrder == SortOrder.ASC) cmp else -cmp
    }
    return raw.sortedWith(comparator)
}
