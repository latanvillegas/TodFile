package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.example.core.fs.AppEntry
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.FileItem
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import com.example.core.fs.ThemeMode
import com.example.core.fs.TrashEntry
import com.example.core.fs.ViewMode
import com.example.data.MediaThumbnailLoader
import com.example.data.UserPrefs
import com.example.ui.components.FileGridTile
import com.example.ui.components.FileListRow
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.viewmodel.BrowserUiState

@Composable
private fun SimpleTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {}
) {
    val ext = LocalTodFilesColors.current
    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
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
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }

    val title = when (category) {
        MediaCategory.IMAGES -> stringResource(R.string.cat_images)
        MediaCategory.AUDIO -> stringResource(R.string.cat_audio)
        MediaCategory.VIDEOS -> stringResource(R.string.cat_videos)
        MediaCategory.DOCUMENTS -> stringResource(R.string.cat_documents)
        MediaCategory.DOWNLOADS -> stringResource(R.string.cat_downloads)
        MediaCategory.ARCHIVES -> stringResource(R.string.cat_archives)
        MediaCategory.NEW_FILES -> stringResource(R.string.cat_new_files)
    }

    val filtered = remember(uiState.categoryItems, query) {
        if (query.isBlank()) uiState.categoryItems
        else uiState.categoryItems.filter { it.name.contains(query, ignoreCase = true) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        SimpleTopBar(
            title = "$title (${filtered.size})",
            onBack = onBack,
            actions = {
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                }
                IconButton(onClick = onToggleViewMode) {
                    Icon(
                        imageVector = if (userPrefs.viewMode == ViewMode.GRID) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                        contentDescription = stringResource(R.string.settings_default_view)
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
            }
        )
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
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                uiState.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                filtered.isEmpty() -> Text(
                    text = stringResource(if (searching) R.string.empty_search else R.string.empty_folder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.mutedText,
                    modifier = Modifier.align(Alignment.Center)
                )
                userPrefs.viewMode == ViewMode.GRID -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 114.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filtered, key = { it.path }) { item ->
                            FileGridTile(
                                item = item,
                                isSelected = false,
                                showExtensions = userPrefs.showExtensions,
                                useBinaryUnits = userPrefs.sizeUnitBinary,
                                onClick = { onOpenItem(item, filtered) },
                                onLongClick = { onOpenItem(item, filtered) }
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(filtered, key = { it.path }) { item ->
                            FileListRow(
                                item = item,
                                isSelected = false,
                                selectionMode = false,
                                showExtensions = userPrefs.showExtensions,
                                useBinaryUnits = userPrefs.sizeUnitBinary,
                                dateFormatStyle = userPrefs.dateFormatStyle,
                                onClick = { onOpenItem(item, filtered) },
                                onLongClick = { onOpenItem(item, filtered) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppsScreen(
    uiState: BrowserUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onBackup: (AppEntry) -> Unit,
    onInfo: (AppEntry) -> Unit,
    onUninstall: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    useBinaryUnits: Boolean = true
) {
    val ext = LocalTodFilesColors.current
    var tabIndex by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        SimpleTopBar(
            title = stringResource(R.string.cat_apps),
            onBack = onBack,
            actions = {
                IconButton(onClick = { showSearch = !showSearch; if (!showSearch) query = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
            }
        )
        TabRow(
            selectedTabIndex = tabIndex,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            listOf(R.string.apps_tab_user, R.string.apps_tab_system, R.string.apps_tab_all).forEachIndexed { idx, resId ->
                Tab(
                    selected = tabIndex == idx,
                    onClick = { tabIndex = idx },
                    text = { Text(stringResource(resId), style = MaterialTheme.typography.labelLarge) }
                )
            }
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
            if (uiState.isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        AppListRow(
                            app = app,
                            useBinaryUnits = useBinaryUnits,
                            onLaunch = { onLaunch(app) },
                            onBackup = { onBackup(app) },
                            onInfo = { onInfo(app) },
                            onUninstall = { onUninstall(app) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppListRow(
    app: AppEntry,
    useBinaryUnits: Boolean,
    onLaunch: () -> Unit,
    onBackup: () -> Unit,
    onInfo: () -> Unit,
    onUninstall: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var iconBitmap by remember(app.packageName) { mutableStateOf<Bitmap?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(app.packageName) {
        iconBitmap = MediaThumbnailLoader.loadAppIcon(context, app.packageName)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { menuExpanded = true }
            .padding(horizontal = 16.dp, vertical = 10.dp)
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
            Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = "v${app.versionName} · ${FileTypeClassifier.formatBytes(app.apkSize, useBinaryUnits)}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.mutedText,
                maxLines = 1
            )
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
                    text = { Text(stringResource(R.string.app_launch)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null) },
                    onClick = { menuExpanded = false; onLaunch() }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.app_backup)) },
                    leadingIcon = { Icon(Icons.Filled.Save, contentDescription = null) },
                    onClick = { menuExpanded = false; onBackup() }
                )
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
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val report = uiState.analysisReport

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        SimpleTopBar(
            title = stringResource(R.string.cat_analysis),
            onBack = onBack,
            actions = {
                IconButton(onClick = onRescan) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.analysis_rescan))
                }
            }
        )
        when {
            uiState.isAnalyzing -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.analysis_scanning), style = MaterialTheme.typography.bodyMedium, color = ext.mutedText)
                }
            }
            report == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = onRescan, shape = TodFilesRadius.Pill) { Text(stringResource(R.string.analysis_rescan)) }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(TodFilesRadius.OneUiCard)
                                .border(1.dp, ext.border, TodFilesRadius.OneUiCard)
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
                            Spacer(Modifier.height(16.dp))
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
                            Spacer(Modifier.height(16.dp))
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

                    if (report.emptyFolders.isNotEmpty()) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(TodFilesRadius.OneUiCard)
                                    .border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                                    .padding(16.dp)
                            ) {
                                HyperOsSquircleBadge(
                                    icon = Icons.Filled.CleaningServices,
                                    color = TodFilesColors.CategoryAnalysis,
                                    contentDescription = null,
                                    size = 42.dp,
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
                    items(report.largestFiles, key = { it.path }) { fileItem ->
                        FileListRow(
                            item = fileItem,
                            isSelected = false,
                            selectionMode = false,
                            showExtensions = true,
                            useBinaryUnits = userPrefs.sizeUnitBinary,
                            dateFormatStyle = userPrefs.dateFormatStyle,
                            onClick = { onOpenFile(fileItem) },
                            onLongClick = { onOpenFile(fileItem) }
                        )
                    }
                }
            }
        }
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
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var confirmEmpty by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        SimpleTopBar(
            title = stringResource(R.string.cat_trash),
            onBack = onBack,
            actions = {
                if (uiState.trashEntries.isNotEmpty()) {
                    TextButton(onClick = { confirmEmpty = true }) {
                        Text(stringResource(R.string.action_empty_trash), color = MaterialTheme.colorScheme.error)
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
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(uiState.trashEntries, key = { it.id }) { entry ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(TodFilesRadius.OneUiCard)
                            .border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${FileTypeClassifier.formatBytes(entry.size, userPrefs.sizeUnitBinary)} · ${FileTypeClassifier.formatDate(entry.deletedAt, userPrefs.dateFormatStyle)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.mutedText
                            )
                            Text(entry.originalPath, style = MaterialTheme.typography.bodySmall, color = ext.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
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
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_empty_trash)) },
            text = { Text(stringResource(R.string.trash_confirm_empty)) },
            confirmButton = {
                TextButton(onClick = { confirmEmpty = false; onEmptyTrash() }) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.action_cancel)) }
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
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var showThemeDialog by remember { mutableStateOf(false) }
    var showViewDialog by remember { mutableStateOf(false) }
    var showSizeUnitDialog by remember { mutableStateOf(false) }
    var showDateFormatDialog by remember { mutableStateOf(false) }
    val sampleDate = remember { System.currentTimeMillis() }

    val themeLabel = when (userPrefs.themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
        ThemeMode.DARK_AMOLED -> stringResource(R.string.theme_amoled)
    }
    val viewLabel = when (userPrefs.viewMode) {
        ViewMode.LIST -> stringResource(R.string.action_view_list)
        ViewMode.GRID -> stringResource(R.string.action_view_grid)
        ViewMode.DETAILED -> stringResource(R.string.action_view_detailed)
    }
    val sizeUnitLabel = stringResource(
        if (userPrefs.sizeUnitBinary) R.string.settings_size_binary else R.string.settings_size_decimal
    )
    val dateSampleLabel = FileTypeClassifier.formatDateSample(sampleDate, userPrefs.dateFormatStyle)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Minimal clean top bar matching Screenshot 5
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(MaterialTheme.colorScheme.surface)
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

            // Archivos temporales
            item { SettingsSectionHeader(stringResource(R.string.settings_temp_files)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_clear_cache),
                    subtitle = FileTypeClassifier.formatBytes(cacheBytes, userPrefs.sizeUnitBinary),
                    onClick = onClearCache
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
                SettingsValueRow(
                    title = stringResource(R.string.settings_date_format),
                    subtitle = dateSampleLabel,
                    onClick = { showDateFormatDialog = true }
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
                        tint = TodFilesColors.SuccessGreen,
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
        }
    }

    if (showThemeDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_theme),
            options = listOf(
                ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                ThemeMode.LIGHT to stringResource(R.string.theme_light),
                ThemeMode.DARK_AMOLED to stringResource(R.string.theme_amoled)
            ),
            selected = userPrefs.themeMode,
            onSelect = { onThemeChange(it); showThemeDialog = false },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showViewDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_default_view),
            options = listOf(
                ViewMode.LIST to stringResource(R.string.action_view_list),
                ViewMode.GRID to stringResource(R.string.action_view_grid),
                ViewMode.DETAILED to stringResource(R.string.action_view_detailed)
            ),
            selected = userPrefs.viewMode,
            onSelect = { onViewModeChange(it); showViewDialog = false },
            onDismiss = { showViewDialog = false }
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
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        ),
        color = TodFilesColors.SettingsTeal,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsValueRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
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
                checkedColor = TodFilesColors.SettingsTeal,
                checkmarkColor = Color.White,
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
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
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
                            onClick = { onSelect(value) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}
