package com.example.ui.screens

import android.net.Uri
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.data.FileOpErrorMapper
import com.example.data.SafDocumentEntry
import com.example.data.SafOperationsRepository
import com.example.data.UserPrefs
import com.example.ui.components.ExplorerBreadcrumbItem
import com.example.ui.components.ExplorerBreadcrumbStrip
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.components.PickerMode
import com.example.ui.components.TextInputDialog
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.kindVisual
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperSurface
import com.example.viewmodel.BrowserUiState
import kotlinx.coroutines.launch
import java.io.File

private data class SafCrumb(
    val label: String,
    val uri: Uri
)

/**
 * Built-in offline Storage Access Framework (SAF) folder explorer for authorized USB OTG drives,
 * SD cards, and external document trees — with multi-selection, batch local export, and verified
 * Move-to-Local-Trash support.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SafBrowserScreen(
    rootTreeUriString: String,
    safRepo: SafOperationsRepository,
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onBack: () -> Unit,
    onOpenSafFile: (Uri, String?) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
    onMoveSafToTrash: (suspend (List<SafDocumentEntry>) -> Result<Int>)? = null
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal

    val rootUri = remember(rootTreeUriString) { Uri.parse(rootTreeUriString) }
    val rootName = remember(rootTreeUriString) { safRepo.resolveTreeDisplayName(rootUri) }
    val navStack = remember(rootTreeUriString) {
        mutableStateListOf(SafCrumb(rootName, rootUri))
    }
    val currentCrumb = navStack.last()

    var entries by remember { mutableStateOf<List<SafDocumentEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val selectedUriStrings = remember { mutableStateListOf<String>() }
    val selectionActive = selectedUriStrings.isNotEmpty()

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showImportFilesPicker by remember { mutableStateOf(false) }
    var exportTargets by remember { mutableStateOf<List<SafDocumentEntry>>(emptyList()) }
    var renameTargetEntry by remember { mutableStateOf<SafDocumentEntry?>(null) }
    var deleteTargets by remember { mutableStateOf<List<SafDocumentEntry>>(emptyList()) }

    BackHandler(enabled = selectionActive || navStack.size > 1 || searchOpen) {
        when {
            selectionActive -> selectedUriStrings.clear()
            searchOpen -> {
                searchOpen = false
                searchQuery = ""
            }
            navStack.size > 1 -> {
                selectedUriStrings.clear()
                navStack.removeAt(navStack.lastIndex)
            }
        }
    }

    LaunchedEffect(currentCrumb.uri, reloadTick) {
        isLoading = true
        errorMessage = null
        val result = safRepo.listTreeChildren(currentCrumb.uri)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        result.onSuccess { raw ->
                entries = raw.sortedWith(
                    compareBy<SafDocumentEntry> { !it.isDirectory }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                )
                val validUris = raw.map { it.uri.toString() }.toSet()
                selectedUriStrings.removeAll { it !in validUris }
            }
            .onFailure { err ->
                entries = emptyList()
                selectedUriStrings.clear()
                errorMessage = FileOpErrorMapper.toMessage(context, err)
            }
        isLoading = false
    }

    val visibleEntries = remember(entries, searchQuery) {
        if (searchQuery.isBlank()) entries
        else entries.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    fun toggleSelection(entry: SafDocumentEntry) {
        val key = entry.uri.toString()
        if (key in selectedUriStrings) selectedUriStrings.remove(key)
        else selectedUriStrings.add(key)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        if (selectionActive) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp)
            ) {
                IconButton(onClick = { selectedUriStrings.clear() }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                }
                Text(
                    text = pluralStringResource(
                        R.plurals.selected_count,
                        selectedUriStrings.size,
                        selectedUriStrings.size
                    ),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    val allFiles = visibleEntries.filter { !it.isDirectory }.map { it.uri.toString() }
                    if (selectedUriStrings.containsAll(allFiles) && allFiles.isNotEmpty()) {
                        selectedUriStrings.clear()
                    } else {
                        allFiles.forEach { if (it !in selectedUriStrings) selectedUriStrings.add(it) }
                    }
                }) {
                    Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.action_select_all))
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp)
            ) {
                IconButton(onClick = {
                    if (navStack.size > 1) {
                        navStack.removeAt(navStack.lastIndex)
                    } else {
                        onBack()
                    }
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentCrumb.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.saf_browser_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText,
                        maxLines = 1
                    )
                }
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                }
                IconButton(onClick = { showImportFilesPicker = true }) {
                    Icon(Icons.Filled.UploadFile, contentDescription = stringResource(R.string.saf_import_from_local))
                }
                IconButton(onClick = { showNewFolderDialog = true }) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = stringResource(R.string.action_new_folder))
                }
                IconButton(onClick = { reloadTick++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
            }
        }

        // Shared Breadcrumb Strip
        val crumbItems = navStack.map { ExplorerBreadcrumbItem(it.label, it.uri.toString()) }
        ExplorerBreadcrumbStrip(
            crumbs = crumbItems,
            onSelectCrumb = { idx, _ ->
                selectedUriStrings.clear()
                while (navStack.size > idx + 1) {
                    navStack.removeAt(navStack.lastIndex)
                }
            },
            activeCrumbColor = accent
        )

        if (searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                shape = TodFilesRadius.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        HorizontalDivider(thickness = 1.dp, color = ext.border)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> CircularProgressIndicator(color = accent, modifier = Modifier.align(Alignment.Center))
                errorMessage != null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize().padding(32.dp)
                ) {
                    Icon(Icons.Filled.FolderOff, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(errorMessage!!, style = MaterialTheme.typography.bodyMedium, color = ext.mutedText)
                }
                visibleEntries.isEmpty() -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize().padding(32.dp)
                ) {
                    Icon(Icons.Filled.FolderOff, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(if (searchOpen) R.string.empty_search else R.string.empty_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.mutedText
                    )
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(visibleEntries, key = { it.uri.toString() }) { entry ->
                        var menuOpen by remember { mutableStateOf(false) }
                        val isSelected = entry.uri.toString() in selectedUriStrings
                        val kind = remember(entry.name, entry.isDirectory) {
                            FileTypeClassifier.classify(entry.name, entry.isDirectory)
                        }
                        val (iconVec, iconColor) = remember(kind) { kindVisual(kind) }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isSelected) accent.copy(alpha = 0.12f)
                                    else androidx.compose.ui.graphics.Color.Transparent
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selectionActive) {
                                            if (!entry.isDirectory) toggleSelection(entry)
                                        } else if (entry.isDirectory) {
                                            navStack.add(SafCrumb(entry.name, entry.uri))
                                        } else {
                                            onOpenSafFile(entry.uri, entry.mimeType)
                                        }
                                    },
                                    onLongClick = {
                                        if (!entry.isDirectory) toggleSelection(entry)
                                    }
                                )
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            if (selectionActive && !entry.isDirectory) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { toggleSelection(entry) }
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            HyperOsSquircleBadge(
                                icon = iconVec,
                                color = iconColor,
                                contentDescription = null,
                                size = 42.dp,
                                solidFill = kind == FileKind.FOLDER || kind == FileKind.APK
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = if (entry.isDirectory) {
                                    FileTypeClassifier.formatDate(entry.lastModified, userPrefs.dateFormatStyle)
                                } else {
                                    "${FileTypeClassifier.formatBytes(entry.sizeBytes, userPrefs.sizeUnitBinary)} · ${FileTypeClassifier.formatDate(entry.lastModified, userPrefs.dateFormatStyle)}"
                                }
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.mutedText,
                                    maxLines = 1
                                )
                            }
                            if (!selectionActive) {
                                Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        if (!entry.isDirectory) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_select)) },
                                                leadingIcon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                                                onClick = {
                                                    menuOpen = false
                                                    toggleSelection(entry)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.saf_export_to_local)) },
                                                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                                onClick = {
                                                    menuOpen = false
                                                    exportTargets = listOf(entry)
                                                }
                                            )
                                        }
                                        if (entry.canRename) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_rename)) },
                                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null) },
                                                onClick = {
                                                    menuOpen = false
                                                    renameTargetEntry = entry
                                                }
                                            )
                                        }
                                        if (!entry.isDirectory && entry.canDelete && onMoveSafToTrash != null) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.saf_move_to_local_trash)) },
                                                leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                                                onClick = {
                                                    menuOpen = false
                                                    scope.launch {
                                                        onMoveSafToTrash(listOf(entry))
                                                            .onSuccess { count ->
                                                                onNotify(context.resources.getQuantityString(R.plurals.moved_to_trash_count, count, count))
                                                                reloadTick++
                                                            }
                                                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                                                    }
                                                }
                                            )
                                        }
                                        if (entry.canDelete) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                                onClick = {
                                                    menuOpen = false
                                                    deleteTargets = listOf(entry)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
                    }
                }
            }
        }

        // Bottom Multi-Selection Dock
        if (selectionActive) {
            val selectedDocs = remember(entries, selectedUriStrings.toList()) {
                val set = selectedUriStrings.toSet()
                entries.filter { it.uri.toString() in set && !it.isDirectory }
            }
            val canDeleteAll = selectedDocs.isNotEmpty() && selectedDocs.all { it.canDelete }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
            Surface(
                color = if (ext.isPaperTheme) ext.cardSurface else MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    TextButton(
                        enabled = selectedDocs.isNotEmpty(),
                        onClick = { exportTargets = selectedDocs }
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.saf_export_to_local), maxLines = 1)
                    }
                    if (onMoveSafToTrash != null) {
                        TextButton(
                            enabled = canDeleteAll && selectedDocs.all { !it.isDirectory && it.canRead },
                            onClick = {
                                val batch = selectedDocs
                                selectedUriStrings.clear()
                                scope.launch {
                                    onMoveSafToTrash(batch)
                                        .onSuccess { count ->
                                            if (count < batch.size) {
                                                onNotify(context.getString(R.string.batch_partial, count, batch.size - count))
                                            } else {
                                                onNotify(context.resources.getQuantityString(R.plurals.moved_to_trash_count, count, count))
                                            }
                                            reloadTick++
                                        }
                                        .onFailure {
                                            reloadTick++
                                            onNotify(FileOpErrorMapper.toMessage(context, it))
                                        }
                                }
                            }
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.saf_move_to_local_trash), maxLines = 1)
                        }
                    }
                    TextButton(
                        enabled = canDeleteAll,
                        onClick = { deleteTargets = selectedDocs }
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error, maxLines = 1)
                    }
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
            onConfirm = { folderName ->
                showNewFolderDialog = false
                scope.launch {
                    safRepo.createFolder(currentCrumb.uri, folderName)
                        .onSuccess {
                            onNotify(context.getString(R.string.msg_folder_created))
                            reloadTick++
                        }
                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                }
            }
        )
    }

    if (showImportFilesPicker) {
        val defaultLocal = uiState.volumes.firstOrNull { it.isPrimary }?.path
            ?: Environment.getExternalStorageDirectory().absolutePath
        UniversalPickerDialog(
            mode = PickerMode.MULTIPLE_FILES,
            title = stringResource(R.string.saf_import_from_local),
            initialPath = defaultLocal,
            volumes = uiState.volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            onDismiss = { showImportFilesPicker = false },
            onConfirmPaths = { pickedPaths ->
                showImportFilesPicker = false
                if (pickedPaths.isNotEmpty()) {
                    scope.launch {
                        var copied = 0
                        var lastErr: Throwable? = null
                        val destination = currentCrumb.uri
                        for (p in pickedPaths) {
                            val f = File(p)
                            val mime = FileTypeClassifier.mimeTypeFor(f.name).let {
                                if (it == "*/*") "application/octet-stream" else it
                            }
                            safRepo.copyFsToSaf(f, destination, mime, f.name)
                                .onSuccess { copied++ }
                                .onFailure { lastErr = it }
                        }
                        if (copied in 1 until pickedPaths.size) {
                            onNotify(context.getString(R.string.batch_partial, copied, pickedPaths.size - copied))
                            reloadTick++
                        } else if (copied > 0) {
                            onNotify(context.resources.getQuantityString(R.plurals.copied_count, copied, copied))
                            reloadTick++
                        } else if (lastErr != null) {
                            onNotify(FileOpErrorMapper.toMessage(context, lastErr!!))
                        }
                    }
                }
            }
        )
    }

    if (exportTargets.isNotEmpty()) {
        val defaultLocal = uiState.volumes.firstOrNull { it.isPrimary }?.path
            ?: Environment.getExternalStorageDirectory().absolutePath
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.saf_export_to_local),
            initialPath = defaultLocal,
            volumes = uiState.volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            requireWritable = true,
            onDismiss = { exportTargets = emptyList() },
            onConfirmPaths = { chosen ->
                val batch = exportTargets
                exportTargets = emptyList()
                selectedUriStrings.clear()
                val destPath = chosen.firstOrNull() ?: return@UniversalPickerDialog
                scope.launch {
                    var ok = 0
                    var lastErr: Throwable? = null
                    val destDir = File(destPath)
                    for (doc in batch) {
                        safRepo.copySafToFs(doc.uri, destDir, doc.name)
                            .onSuccess { ok++ }
                            .onFailure { lastErr = it }
                    }
                    if (ok in 1 until batch.size) {
                        onNotify(context.getString(R.string.batch_partial, ok, batch.size - ok))
                    } else if (ok > 0) {
                        onNotify(context.resources.getQuantityString(R.plurals.copied_count, ok, ok))
                    } else if (lastErr != null) {
                        onNotify(FileOpErrorMapper.toMessage(context, lastErr!!))
                    }
                }
            }
        )
    }

    renameTargetEntry?.let { entry ->
        TextInputDialog(
            title = stringResource(R.string.action_rename),
            initialValue = entry.name,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { renameTargetEntry = null },
            onConfirm = { newName ->
                val targetEntry = entry
                renameTargetEntry = null
                scope.launch {
                    safRepo.renameDocument(targetEntry.uri, newName)
                        .onSuccess {
                            onNotify(context.getString(R.string.msg_renamed))
                            reloadTick++
                        }
                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                }
            }
        )
    }

    if (deleteTargets.isNotEmpty()) {
        val batch = deleteTargets
        AlertDialog(
            onDismissRequest = { deleteTargets = emptyList() },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete)) },
            text = {
                val names = batch.take(5).joinToString("\n") { "• ${it.name}" }
                Text(pluralStringResource(R.plurals.confirm_delete_permanently, batch.size, batch.size) + "\n\n" + names)
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTargets = emptyList()
                    selectedUriStrings.clear()
                    scope.launch {
                        var deleted = 0
                        var lastErr: Throwable? = null
                        for (doc in batch) {
                            safRepo.deleteDocument(doc.uri)
                                .onSuccess { deleted++ }
                                .onFailure { lastErr = it }
                        }
                        if (deleted > 0) reloadTick++
                        if (deleted in 1 until batch.size) {
                            onNotify(context.getString(R.string.batch_partial, deleted, batch.size - deleted))
                        } else if (lastErr != null && deleted == 0) {
                            onNotify(FileOpErrorMapper.toMessage(context, lastErr!!))
                        }
                    }
                }) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargets = emptyList() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
