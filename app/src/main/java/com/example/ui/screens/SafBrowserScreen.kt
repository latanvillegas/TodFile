package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
 * SD cards, and external document trees — eliminating external ACTION_VIEW loops.
 */
@Composable
fun SafBrowserScreen(
    rootTreeUriString: String,
    safRepo: SafOperationsRepository,
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onBack: () -> Unit,
    onOpenSafFile: (Uri, String?) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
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

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showImportFilesPicker by remember { mutableStateOf(false) }
    var exportTargetEntry by remember { mutableStateOf<SafDocumentEntry?>(null) }
    var renameTargetEntry by remember { mutableStateOf<SafDocumentEntry?>(null) }
    var deleteTargetEntry by remember { mutableStateOf<SafDocumentEntry?>(null) }

    BackHandler(enabled = navStack.size > 1 || searchOpen) {
        if (searchOpen) {
            searchOpen = false
            searchQuery = ""
        } else if (navStack.size > 1) {
            navStack.removeAt(navStack.lastIndex)
        }
    }

    LaunchedEffect(currentCrumb.uri, reloadTick) {
        isLoading = true
        errorMessage = null
        safRepo.listTreeChildren(currentCrumb.uri)
            .onSuccess { raw ->
                entries = raw.sortedWith(
                    compareBy<SafDocumentEntry> { !it.isDirectory }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                )
            }
            .onFailure { err ->
                entries = emptyList()
                errorMessage = FileOpErrorMapper.toMessage(context, err)
            }
        isLoading = false
    }

    val visibleEntries = remember(entries, searchQuery) {
        if (searchQuery.isBlank()) entries
        else entries.filter { it.name.contains(searchQuery, ignoreCase = true) }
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

        // Breadcrumb bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            navStack.forEachIndexed { idx, crumb ->
                val isLast = idx == navStack.lastIndex
                Text(
                    text = crumb.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isLast) accent else ext.mutedText,
                    modifier = Modifier.clickable(enabled = !isLast) {
                        while (navStack.size > idx + 1) {
                            navStack.removeAt(navStack.lastIndex)
                        }
                    }
                )
                if (!isLast) {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = ext.mutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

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
                        val kind = remember(entry.name, entry.isDirectory) {
                            FileTypeClassifier.classify(entry.name, entry.isDirectory)
                        }
                        val (iconVec, iconColor) = remember(kind) { kindVisual(kind) }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (entry.isDirectory) {
                                        navStack.add(SafCrumb(entry.name, entry.uri))
                                    } else {
                                        onOpenSafFile(entry.uri, entry.mimeType)
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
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
                                    style = MaterialTheme.typography.titleSmall,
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
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    if (!entry.isDirectory) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.saf_export_to_local)) },
                                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                exportTargetEntry = entry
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
                                    if (entry.canDelete) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                menuOpen = false
                                                deleteTargetEntry = entry
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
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
            ?: android.os.Environment.getExternalStorageDirectory().absolutePath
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
                        for (p in pickedPaths) {
                            val f = File(p)
                            val mime = FileTypeClassifier.mimeTypeFor(f.name).let {
                                if (it == "*/*") "application/octet-stream" else it
                            }
                            safRepo.copyFsToSaf(f, currentCrumb.uri, mime, f.name)
                                .onSuccess { copied++ }
                                .onFailure { lastErr = it }
                        }
                        if (copied > 0) {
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

    exportTargetEntry?.let { entry ->
        val defaultLocal = uiState.volumes.firstOrNull { it.isPrimary }?.path
            ?: android.os.Environment.getExternalStorageDirectory().absolutePath
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.saf_export_to_local),
            initialPath = defaultLocal,
            volumes = uiState.volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            requireWritable = true,
            onDismiss = { exportTargetEntry = null },
            onConfirmPaths = { chosen ->
                val targetEntry = entry
                exportTargetEntry = null
                val destPath = chosen.firstOrNull() ?: return@UniversalPickerDialog
                scope.launch {
                    safRepo.copySafToFs(targetEntry.uri, File(destPath), targetEntry.name)
                        .onSuccess {
                            onNotify(context.resources.getQuantityString(R.plurals.copied_count, 1, 1))
                        }
                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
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

    deleteTargetEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTargetEntry = null },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(pluralStringResource(R.plurals.confirm_delete_permanently, 1, 1) + "\n\n" + entry.name) },
            confirmButton = {
                TextButton(onClick = {
                    val targetEntry = entry
                    deleteTargetEntry = null
                    scope.launch {
                        safRepo.deleteDocument(targetEntry.uri)
                            .onSuccess { reloadTick++ }
                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                    }
                }) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetEntry = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
