package com.example.ui.components

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.AppScreen
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import com.example.core.fs.StorageVolumeInfo
import com.example.data.UserPrefs
import com.example.ui.theme.todFilesWindowInsets
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.paperSurface
import com.example.viewmodel.BrowserUiState
import java.io.File

@Composable
fun TodFilesDrawerSheet(
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onNavigateHome: () -> Unit,
    onOpenVolume: (StorageVolumeInfo) -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenDownloads: () -> Unit,
    onToggleBookmark: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBookmark: (String) -> Unit = onOpenFolder,
    onRemoveHistoryItem: (String) -> Unit = {},
    onOpenVault: (() -> Unit)? = null,
    hideStatusBar: Boolean = false
) {
    val ext = LocalTodFilesColors.current
    var activeTab by remember { mutableIntStateOf(0) }
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.background,
        drawerContentColor = MaterialTheme.colorScheme.onBackground,
        drawerTonalElevation = 0.dp,
        windowInsets = WindowInsets(0, 0, 0, 0),
        modifier = modifier
            .width(304.dp)
            .fillMaxHeight()
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.background)
                .paperSurface()
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .todFilesWindowInsets(hideStatusBar)
            ) {
            // 3 Top Icon Tabs matching Screenshot 2 (Folder active w/ accent underline, Star, History)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                DrawerIconTab(
                    icon = Icons.Filled.Folder,
                    contentDescription = stringResource(R.string.drawer_tab_folders),
                    selected = activeTab == 0,
                    activeColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = accent,
                    onClick = { activeTab = 0 },
                    modifier = Modifier.weight(1f).testTag("drawer_tab_folders")
                )
                DrawerIconTab(
                    icon = Icons.Filled.Star,
                    contentDescription = stringResource(R.string.drawer_tab_bookmarks),
                    selected = activeTab == 1,
                    activeColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = accent,
                    onClick = { activeTab = 1 },
                    modifier = Modifier.weight(1f).testTag("drawer_tab_bookmarks")
                )
                DrawerIconTab(
                    icon = Icons.Filled.History,
                    contentDescription = stringResource(R.string.drawer_tab_history),
                    selected = activeTab == 2,
                    activeColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = accent,
                    onClick = { activeTab = 2 },
                    modifier = Modifier.weight(1f).testTag("drawer_tab_history")
                )
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)

            when (activeTab) {
                0 -> FoldersDrawerTab(
                    uiState = uiState,
                    userPrefs = userPrefs,
                    onNavigateHome = onNavigateHome,
                    onOpenVolume = onOpenVolume,
                    onOpenTrash = onOpenTrash,
                    onOpenVault = onOpenVault,
                    onOpenDownloads = onOpenDownloads,
                    onToggleBookmark = onToggleBookmark
                )
                1 -> BookmarksDrawerTab(
                    bookmarks = userPrefs.bookmarks,
                    onOpenBookmark = onOpenBookmark,
                    onRemoveBookmark = onToggleBookmark
                )
                else -> HistoryDrawerTab(
                    recentPaths = userPrefs.recentFolderPaths,
                    onOpenFolder = onOpenFolder,
                    onRemoveItem = onRemoveHistoryItem,
                    onClearHistory = onClearHistory
                )
            }
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(ext.border)
            )
        }
    }
}

@Composable
private fun DrawerIconTab(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    activeColor: Color,
    indicatorColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val muted = LocalTodFilesColors.current.mutedText.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) activeColor else muted,
            modifier = Modifier
                .align(Alignment.Center)
                .size(22.dp)
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(indicatorColor)
            )
        }
    }
}

@Composable
private fun FoldersDrawerTab(
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onNavigateHome: () -> Unit,
    onOpenVolume: (StorageVolumeInfo) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: (() -> Unit)?,
    onOpenDownloads: () -> Unit,
    onToggleBookmark: (String) -> Unit
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
    var downloadsMenuExpanded by remember { mutableStateOf(false) }
    val downloadsPath = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
    }

    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        // Inicio
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clickable(onClick = onNavigateHome)
                    .padding(horizontal = 16.dp)
                    .testTag("drawer_home")
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                    HomeHouseIcon(size = 26.dp)
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = stringResource(R.string.drawer_home),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (uiState.screen is AppScreen.Home) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        // Volumes (Almacenamiento principal w/ right % and thin blue bar underneath)
        items(uiState.volumes, key = { it.path }) { volume ->
            val pct = (volume.usedFraction * 100f).toInt().coerceIn(0, 100)
            val led = if (volume.isPrimary) TodFilesColors.DriveLedGreen else TodFilesColors.DriveLedTeal
            val isActive = uiState.screen is AppScreen.Browser && uiState.screen.path == volume.path

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenVolume(volume) }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                    StorageDriveIcon(size = 26.dp, ledColor = led)
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = volume.label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMono,
                                fontSize = 13.sp
                            ),
                            color = ext.mutedText
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { volume.usedFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.ElectricBlue,
                        trackColor = if (ext.isPaperTheme) ext.progressTrack else ext.border,
                        strokeCap = StrokeCap.Round
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        // Papelera de reciclaje w/ right-aligned size (e.g., 69 MB)
        item {
            val trashLabel = if (uiState.trashTotalBytes > 0L) {
                FileTypeClassifier.formatBytes(uiState.trashTotalBytes, userPrefs.sizeUnitBinary)
            } else {
                ""
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clickable(onClick = onOpenTrash)
                    .padding(horizontal = 16.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                    RecycleBinIcon(size = 26.dp)
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = stringResource(R.string.cat_trash),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (trashLabel.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = trashLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMono,
                            fontSize = 13.sp
                        ),
                        color = ext.mutedText
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        // Bóveda privada cifrada AES-256-GCM
        if (onOpenVault != null) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clickable(onClick = onOpenVault)
                        .padding(horizontal = 16.dp)
                        .testTag("drawer_vault")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = stringResource(R.string.vault_title),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (uiState.screen is AppScreen.Vault) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = ext.border)
            }
        }

        // Descargas w/ overflow menu icon (matching Screenshot 2)
        item {
            val dlBookmarked = downloadsPath in userPrefs.bookmarks
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clickable(onClick = onOpenDownloads)
                    .padding(start = 16.dp, end = 4.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                    HomeDownloadsFolderIcon(size = 28.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cat_downloads),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val summary = uiState.categorySummaries[MediaCategory.DOWNLOADS]
                    if (summary != null && summary.count > 0) {
                        Text(
                            text = "${FileTypeClassifier.formatBytes(summary.totalBytes, userPrefs.sizeUnitBinary)} (${summary.count})",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.mutedText,
                            maxLines = 1
                        )
                    }
                }
                Box {
                    IconButton(onClick = { downloadsMenuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = downloadsMenuExpanded,
                        onDismissRequest = { downloadsMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (dlBookmarked) R.string.action_remove_bookmark
                                        else R.string.action_add_bookmark
                                    )
                                )
                            },
                            onClick = {
                                downloadsMenuExpanded = false
                                onToggleBookmark(downloadsPath)
                            }
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }
    }
}

@Composable
private fun BookmarksDrawerTab(
    bookmarks: List<String>,
    onOpenBookmark: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    val ext = LocalTodFilesColors.current
    if (bookmarks.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().padding(24.dp)
        ) {
            Text(
                text = stringResource(R.string.drawer_no_bookmarks),
                style = MaterialTheme.typography.bodyMedium,
                color = ext.mutedText
            )
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            items(bookmarks, key = { it }) { path ->
                val f = File(path)
                val isDir = f.isDirectory || !f.exists()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenBookmark(path) }
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                        if (isDir) {
                            BadgedFolderIcon(folderName = f.name, size = 28.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.InsertDriveFile,
                                contentDescription = null,
                                tint = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = f.name.ifBlank { path },
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = path,
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onRemoveBookmark(path) }) {
                        Icon(
                            imageVector = Icons.Filled.BookmarkRemove,
                            contentDescription = stringResource(R.string.action_remove_bookmark),
                            tint = ext.mutedText
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = ext.border)
            }
        }
    }
}

@Composable
private fun HistoryDrawerTab(
    recentPaths: List<String>,
    onOpenFolder: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
    if (recentPaths.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().padding(24.dp)
        ) {
            Text(
                text = stringResource(R.string.drawer_no_history),
                style = MaterialTheme.typography.bodyMedium,
                color = ext.mutedText
            )
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                TextButton(onClick = onClearHistory) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = accent
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.drawer_clear_history),
                        color = accent,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(recentPaths, key = { it }) { path ->
                    val f = File(path)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFolder(path) }
                            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                            BadgedFolderIcon(folderName = f.name, size = 28.dp)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = f.name.ifBlank { path },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = path,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onRemoveItem(path) },
                            modifier = Modifier.testTag("history_remove_${path.hashCode()}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_remove_recent),
                                tint = ext.mutedText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                }
            }
        }
    }
}
