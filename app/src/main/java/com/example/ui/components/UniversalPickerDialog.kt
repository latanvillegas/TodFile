package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafePathGuard
import com.example.core.fs.StorageVolumeInfo
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class PickerMode {
    FOLDER,
    SINGLE_FILE,
    MULTIPLE_FILES
}

private enum class PickerSort {
    NAME, DATE, SIZE
}

private data class PickerEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val isRestricted: Boolean,
    val fileItem: com.example.core.fs.FileItem
)

/**
 * Reusable Material 3 universal file and folder picker aligned with pure AMOLED (#000000) /
 * light (#FFFFFF) and paper themes. Respects storage volumes, bookmarks, recents, breadcrumbs,
 * search, sort, real thumbnails/icons, MIME filters, save-as filename, and restricted paths.
 */
@Composable
fun UniversalPickerDialog(
    mode: PickerMode,
    title: String,
    initialPath: String,
    volumes: List<StorageVolumeInfo>,
    bookmarks: List<String>,
    recentPaths: List<String>,
    onDismiss: () -> Unit,
    onConfirmPaths: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    requireWritable: Boolean = false,
    allowedExtensions: Set<String>? = null,
    allowedMimePatterns: List<String>? = null,
    saveFileNameInitial: String? = null,
    onConfirmSaveInFolder: ((folderPath: String, fileName: String) -> Unit)? = null,
    onLaunchSaf: (() -> Unit)? = null
) {
    val ext = LocalTodFilesColors.current
    val fallbackRoot = volumes.firstOrNull()?.path ?: initialPath
    var currentDir by remember(initialPath) {
        val f = File(initialPath)
        mutableStateOf(
            when {
                f.exists() && f.isDirectory -> f.absolutePath
                f.parentFile?.isDirectory == true -> f.parentFile!!.absolutePath
                else -> fallbackRoot
            }
        )
    }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Browse, 1=Favorites, 2=Recents
    var query by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(PickerSort.NAME) }
    var entries by remember { mutableStateOf<List<PickerEntry>>(emptyList()) }
    var dirError by remember { mutableStateOf<String?>(null) }
    var dirWritable by remember { mutableStateOf(false) }
    var dirRestricted by remember { mutableStateOf(false) }
    var showNewFolderPrompt by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var newFolderError by remember { mutableStateOf<String?>(null) }
    var showAdvancedPath by remember { mutableStateOf(false) }
    var manualPath by remember(currentDir) { mutableStateOf(currentDir) }
    var saveFileName by remember(saveFileNameInitial) { mutableStateOf(saveFileNameInitial.orEmpty()) }
    var reloadTick by remember { mutableIntStateOf(0) }
    val selectedPaths = remember { mutableStateListOf<String>() }

    val errMissing = stringResource(R.string.picker_dir_missing)
    val errUnreadable = stringResource(R.string.picker_dir_unreadable)
    val errRestricted = stringResource(R.string.picker_dir_restricted)
    val errInvalidFolder = stringResource(R.string.picker_folder_invalid)
    val errFolderExists = stringResource(R.string.picker_folder_exists)
    val errFolderFailed = stringResource(R.string.picker_folder_create_failed)

    val isSaveMode = mode == PickerMode.FOLDER && onConfirmSaveInFolder != null

    LaunchedEffect(currentDir, query, sortMode, allowedExtensions, allowedMimePatterns, reloadTick) {
        withContext(Dispatchers.IO) {
            val f = File(currentDir)
            if (SafePathGuard.isRestrictedAndroidPath(currentDir)) {
                withContext(Dispatchers.Main) {
                    entries = emptyList()
                    dirWritable = false
                    dirRestricted = true
                    dirError = errRestricted
                }
                return@withContext
            }
            if (!f.exists() || !f.isDirectory) {
                withContext(Dispatchers.Main) {
                    entries = emptyList()
                    dirWritable = false
                    dirRestricted = false
                    dirError = errMissing
                }
                return@withContext
            }
            val rawChildren = runCatching { f.listFiles() }.getOrNull()
            if (rawChildren == null) {
                withContext(Dispatchers.Main) {
                    entries = emptyList()
                    dirWritable = false
                    dirRestricted = false
                    dirError = errUnreadable
                }
                return@withContext
            }
            val writable = runCatching { f.canWrite() }.getOrDefault(false)
            val normQuery = query.trim().lowercase(Locale.ROOT)
            val mapped = rawChildren.mapNotNull { child ->
                if (child.name.startsWith(".")) return@mapNotNull null
                if (mode == PickerMode.FOLDER && !child.isDirectory) return@mapNotNull null
                if (child.isFile && allowedExtensions != null) {
                    val extLower = child.extension.lowercase(Locale.ROOT)
                    if (extLower !in allowedExtensions) return@mapNotNull null
                }
                if (child.isFile && !allowedMimePatterns.isNullOrEmpty()) {
                    if (!FileTypeClassifier.matchesMimeFilter(child.name, allowedMimePatterns)) {
                        return@mapNotNull null
                    }
                }
                if (normQuery.isNotEmpty() && !child.name.lowercase(Locale.ROOT).contains(normQuery)) {
                    return@mapNotNull null
                }
                val isDir = child.isDirectory
                val sizeB = if (child.isFile) child.length() else 0L
                val lm = child.lastModified()
                PickerEntry(
                    path = child.absolutePath,
                    name = child.name,
                    isDirectory = isDir,
                    sizeBytes = sizeB,
                    lastModified = lm,
                    isRestricted = SafePathGuard.isRestrictedAndroidPath(child.absolutePath),
                    fileItem = com.example.core.fs.FileItem(
                        path = child.absolutePath,
                        name = child.name,
                        isDirectory = isDir,
                        size = sizeB,
                        lastModified = lm,
                        kind = FileTypeClassifier.classify(child.name, isDir)
                    )
                )
            }
            val sorted = when (sortMode) {
                PickerSort.NAME -> mapped.sortedWith(
                    compareByDescending<PickerEntry> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                )
                PickerSort.DATE -> mapped.sortedWith(
                    compareByDescending<PickerEntry> { it.isDirectory }.thenByDescending { it.lastModified }
                )
                PickerSort.SIZE -> mapped.sortedWith(
                    compareByDescending<PickerEntry> { it.isDirectory }.thenByDescending { it.sizeBytes }
                )
            }
            withContext(Dispatchers.Main) {
                entries = sorted
                dirWritable = writable
                dirRestricted = false
                dirError = null
            }
        }
    }

    val saveNameValid = !isSaveMode || saveFileNameInitial == null ||
        SafePathGuard.isValidEntryName(saveFileName.trim())
    val confirmEnabled = when (mode) {
        PickerMode.FOLDER -> !dirRestricted && dirError == null && (!requireWritable || dirWritable) && saveNameValid
        PickerMode.SINGLE_FILE -> selectedPaths.size == 1
        PickerMode.MULTIPLE_FILES -> selectedPaths.isNotEmpty()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ext.border),
            modifier = modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp)
                .testTag("universal_picker_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (onLaunchSaf != null) {
                        TextButton(onClick = { onLaunchSaf(); onDismiss() }) {
                            Text(stringResource(R.string.picker_use_saf))
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }
                }

                // Tabs: Browse / Favorites / Recents
                TabRow(
                    selectedTabIndex = activeTab,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        text = { Text(stringResource(R.string.picker_tab_browse), maxLines = 1) },
                        modifier = Modifier.testTag("picker_tab_browse")
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        text = { Text(stringResource(R.string.picker_tab_favorites), maxLines = 1) },
                        modifier = Modifier.testTag("picker_tab_favorites")
                    )
                    Tab(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        text = { Text(stringResource(R.string.picker_tab_recents), maxLines = 1) },
                        modifier = Modifier.testTag("picker_tab_recents")
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                if (activeTab == 0) {
                    // Volume chips
                    if (volumes.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            volumes.forEach { vol ->
                                val active = currentDir == vol.path || currentDir.startsWith(vol.path + File.separator)
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        currentDir = vol.path
                                        if (mode != PickerMode.MULTIPLE_FILES) selectedPaths.clear()
                                    },
                                    label = { Text(vol.label, maxLines = 1) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Storage,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    // Breadcrumbs + Up + Create Folder
                    val crumbSegments = remember(currentDir) {
                        val trimmed = currentDir.trimEnd('/')
                        if (trimmed.isEmpty()) listOf("/" to "/")
                        else {
                            val parts = trimmed.split('/').filter { it.isNotEmpty() }
                            var acc = ""
                            parts.map { seg ->
                                acc += "/$seg"
                                seg to acc
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val parent = File(currentDir).parentFile
                                if (parent != null && parent.absolutePath != currentDir) {
                                    currentDir = parent.absolutePath
                                }
                            },
                            enabled = File(currentDir).parentFile != null
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ArrowUpward,
                                contentDescription = stringResource(R.string.cd_parent_folder)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState())
                        ) {
                            crumbSegments.forEachIndexed { idx, (label, path) ->
                                if (idx > 0) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = ext.mutedText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (idx == crumbSegments.lastIndex) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (idx == crumbSegments.lastIndex) MaterialTheme.colorScheme.onSurface else ext.mutedText,
                                    modifier = Modifier
                                        .clickable { currentDir = path }
                                        .padding(horizontal = 4.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (mode == PickerMode.FOLDER && !dirRestricted && dirWritable) {
                            IconButton(
                                onClick = {
                                    newFolderName = ""
                                    newFolderError = null
                                    showNewFolderPrompt = !showNewFolderPrompt
                                },
                                modifier = Modifier.testTag("picker_new_folder_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CreateNewFolder,
                                    contentDescription = stringResource(R.string.action_new_folder),
                                    tint = TodFilesColors.SettingsTeal
                                )
                            }
                        }
                    }

                    // Inline Create Folder row
                    if (showNewFolderPrompt) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = newFolderName,
                                    onValueChange = {
                                        newFolderName = it
                                        newFolderError = null
                                    },
                                    label = { Text(stringResource(R.string.action_new_folder)) },
                                    singleLine = true,
                                    isError = newFolderError != null,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val clean = newFolderName.trim()
                                        if (clean.isEmpty() || !SafePathGuard.isValidEntryName(clean)) {
                                            newFolderError = errInvalidFolder
                                            return@Button
                                        }
                                        val target = SafePathGuard.resolveSafeChild(File(currentDir), clean).getOrNull()
                                        if (target == null) {
                                            newFolderError = errInvalidFolder
                                            return@Button
                                        }
                                        if (target.exists()) {
                                            newFolderError = errFolderExists
                                            return@Button
                                        }
                                        if (target.mkdirs()) {
                                            showNewFolderPrompt = false
                                            currentDir = target.absolutePath
                                            reloadTick++
                                        } else {
                                            newFolderError = errFolderFailed
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.action_create))
                                }
                            }
                            if (newFolderError != null) {
                                Text(
                                    text = newFolderError!!,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    // Search & Sort row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.picker_filter_hint)) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear))
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = {
                                sortMode = when (sortMode) {
                                    PickerSort.NAME -> PickerSort.DATE
                                    PickerSort.DATE -> PickerSort.SIZE
                                    PickerSort.SIZE -> PickerSort.NAME
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SwapVert,
                                contentDescription = stringResource(R.string.cd_sort_mode)
                            )
                        }
                    }

                    // Access status line
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                    ) {
                        val badgeColor = when {
                            dirRestricted || dirError != null -> MaterialTheme.colorScheme.error
                            dirWritable -> TodFilesColors.SettingsTeal
                            else -> ext.mutedText
                        }
                        val badgeText = when {
                            dirRestricted -> stringResource(R.string.picker_status_restricted)
                            dirError != null -> dirError!!
                            dirWritable -> stringResource(R.string.picker_status_writable)
                            else -> stringResource(R.string.picker_status_readonly)
                        }
                        Icon(
                            imageVector = if (dirWritable && !dirRestricted) Icons.Filled.CheckCircle else Icons.Filled.Lock,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = ext.border)

                    // Directory list
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 180.dp, max = 300.dp)
                    ) {
                        if (dirError != null) {
                            item {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp)
                                ) {
                                    Text(dirError!!, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        } else if (entries.isEmpty()) {
                            item {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.picker_empty_dir),
                                        color = ext.mutedText
                                    )
                                }
                            }
                        } else {
                            items(entries, key = { it.path }) { entry ->
                                val isSelected = entry.path in selectedPaths
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !entry.isRestricted) {
                                            if (entry.isDirectory) {
                                                currentDir = entry.path
                                                if (mode == PickerMode.SINGLE_FILE) selectedPaths.clear()
                                            } else {
                                                when (mode) {
                                                    PickerMode.SINGLE_FILE -> {
                                                        selectedPaths.clear()
                                                        selectedPaths.add(entry.path)
                                                    }
                                                    PickerMode.MULTIPLE_FILES -> {
                                                        if (entry.path in selectedPaths) selectedPaths.remove(entry.path)
                                                        else selectedPaths.add(entry.path)
                                                    }
                                                    PickerMode.FOLDER -> Unit
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    if (!entry.isDirectory && mode == PickerMode.MULTIPLE_FILES) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                if (checked && entry.path !in selectedPaths) selectedPaths.add(entry.path)
                                                if (!checked) selectedPaths.remove(entry.path)
                                            }
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    if (entry.isRestricted) {
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                                            contentDescription = null,
                                            tint = ext.mutedText,
                                            modifier = Modifier.size(38.dp)
                                        )
                                    } else {
                                        FileIconOrThumbnail(
                                            item = entry.fileItem,
                                            size = 38.dp,
                                            reqThumbnailPx = 160
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (entry.isRestricted) ext.mutedText else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!entry.isDirectory) {
                                            Text(
                                                text = FileTypeClassifier.formatBytes(entry.sizeBytes),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                color = ext.mutedText
                                            )
                                        }
                                    }
                                    if (entry.isDirectory) {
                                        Icon(
                                            imageVector = if (entry.isRestricted) Icons.Filled.Lock else Icons.Filled.ChevronRight,
                                            contentDescription = null,
                                            tint = ext.mutedText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = ext.border.copy(alpha = 0.5f))
                            }
                        }
                    }
                } else {
                    val list = if (activeTab == 1) bookmarks else recentPaths
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 180.dp, max = 320.dp)
                    ) {
                        if (list.isEmpty()) {
                            item {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (activeTab == 1) R.string.drawer_no_bookmarks else R.string.drawer_no_history
                                        ),
                                        color = ext.mutedText
                                    )
                                }
                            }
                        } else {
                            items(list, key = { it }) { path ->
                                val f = File(path)
                                val available = f.exists() && !SafePathGuard.isRestrictedAndroidPath(path)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = available) {
                                            if (f.isDirectory) {
                                                currentDir = f.absolutePath
                                                activeTab = 0
                                            } else if (mode != PickerMode.FOLDER) {
                                                if (mode == PickerMode.SINGLE_FILE) selectedPaths.clear()
                                                if (path !in selectedPaths) selectedPaths.add(path)
                                                activeTab = 0
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Icon(
                                        imageVector = if (activeTab == 1) Icons.Filled.Star else Icons.Filled.History,
                                        contentDescription = null,
                                        tint = if (available) TodFilesColors.SettingsTeal else ext.mutedText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = f.name.ifBlank { path },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (available) MaterialTheme.colorScheme.onSurface else ext.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (available) path else "$path (${stringResource(R.string.picker_status_unavailable)})",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = if (available) ext.mutedText else MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = ext.border.copy(alpha = 0.5f))
                            }
                        }
                    }
                }

                // Collapsed Advanced manual path section
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvancedPath = !showAdvancedPath }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("picker_advanced_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = null,
                        tint = ext.mutedText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.picker_advanced_manual_path),
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.mutedText,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (showAdvancedPath) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = ext.mutedText
                    )
                }
                if (showAdvancedPath) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        OutlinedTextField(
                            value = manualPath,
                            onValueChange = { manualPath = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                val candidate = File(manualPath.trim())
                                if (candidate.isDirectory) {
                                    currentDir = candidate.absolutePath
                                    activeTab = 0
                                } else if (candidate.isFile && mode != PickerMode.FOLDER) {
                                    if (mode == PickerMode.SINGLE_FILE) selectedPaths.clear()
                                    if (candidate.absolutePath !in selectedPaths) selectedPaths.add(candidate.absolutePath)
                                }
                            }
                        ) {
                            Text(stringResource(R.string.picker_go))
                        }
                    }
                }

                if (isSaveMode && saveFileNameInitial != null) {
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                    OutlinedTextField(
                        value = saveFileName,
                        onValueChange = { saveFileName = it },
                        label = { Text(stringResource(R.string.label_name)) },
                        singleLine = true,
                        isError = !saveNameValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                // Footer actions
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (mode == PickerMode.MULTIPLE_FILES && selectedPaths.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.picker_selected_count, selectedPaths.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = TodFilesColors.SettingsTeal,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = confirmEnabled,
                        onClick = {
                            if (isSaveMode) {
                                onConfirmSaveInFolder?.invoke(currentDir, saveFileName.trim())
                            } else if (mode == PickerMode.FOLDER) {
                                onConfirmPaths(listOf(currentDir))
                            } else {
                                onConfirmPaths(selectedPaths.toList())
                            }
                            onDismiss()
                        },
                        modifier = Modifier.testTag("picker_confirm_button")
                    ) {
                        Text(
                            stringResource(
                                when {
                                    isSaveMode -> R.string.action_save
                                    mode == PickerMode.FOLDER -> R.string.picker_select_this_folder
                                    else -> R.string.action_select
                                }
                            )
                        )
                    }
                }
            }
        }
    }
}
