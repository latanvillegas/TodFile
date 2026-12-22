package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.AppScreen
import com.example.core.fs.CategorySummary
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.ThemeMode
import com.example.data.StartLocation
import com.example.data.UserPrefs
import com.example.ui.components.FramedCategoryIcon
import com.example.ui.components.HomeCustomizationDialog
import com.example.ui.components.HomeDownloadsFolderIcon
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.components.PieAnalysisIcon
import com.example.ui.components.RecycleBinIcon
import com.example.ui.components.StorageDriveIcon
import com.example.ui.components.TodFilesCategoryGlyphs
import com.example.ui.components.hyperOsPressScale
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.viewmodel.BrowserUiState
import java.io.File

private data class HomeTileItem(
    val key: String,
    val title: String,
    val subtitle: String?,
    val tag: String,
    val onClick: () -> Unit,
    val iconContent: @Composable () -> Unit
)

@Composable
fun HomeScreen(
    uiState: BrowserUiState,
    userPrefs: UserPrefs,
    onOpenDrawer: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenVolume: (StorageVolumeInfo) -> Unit,
    onNavigate: (AppScreen) -> Unit,
    onQuickSearch: () -> Unit,
    onRefresh: () -> Unit,
    onToggleTheme: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPinnedPath: (String) -> Unit = {},
    onSaveHomeCustomization: (
        hiddenKeys: Set<String>,
        tileOrder: List<String>,
        columns: Int,
        itemScalePct: Int,
        pinnedPaths: List<String>,
        startLocation: StartLocation,
        startFavoritePath: String?
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onResetHomeCustomization: () -> Unit = {}
) {
    val ext = LocalTodFilesColors.current
    val binary = userPrefs.sizeUnitBinary
    val primaryVol = uiState.volumes.firstOrNull { it.isPrimary } ?: uiState.volumes.firstOrNull()
    val primaryFraction = primaryVol?.usedFraction ?: 0f
    val primaryPct = (primaryFraction * 100f).toInt().coerceIn(0, 100)
    var menuExpanded by remember { mutableStateOf(false) }
    var showCustomizeHomeDialog by remember { mutableStateOf(false) }
    val scaleFactor = userPrefs.homeItemScalePct.coerceIn(80, 130) / 100f
    val iconSize = (60f * scaleFactor).dp
    val boxSize = (66f * scaleFactor).dp

    fun formatSummary(summary: CategorySummary?): String? {
        if (summary == null || (summary.count == 0 && summary.totalBytes == 0L)) return null
        return "${FileTypeClassifier.formatBytes(summary.totalBytes, binary)} (${summary.count})"
    }

    val baseHomeTiles = buildList {
        // Storage drives (Almacenamiento principal + SD/USB if mounted)
        uiState.volumes.forEachIndexed { idx, vol ->
            val usedStr = FileTypeClassifier.formatBytes(vol.usedBytes, binary)
            val totalStr = FileTypeClassifier.formatBytes(vol.totalBytes, binary)
            val led = if (vol.isPrimary) TodFilesColors.DriveLedGreen else TodFilesColors.DriveLedTeal
            add(
                HomeTileItem(
                    key = "vol_${vol.path}",
                    title = vol.label,
                    subtitle = "$usedStr / $totalStr",
                    tag = if (idx == 0) "volume_primary" else "volume_secondary_$idx",
                    onClick = { onOpenVolume(vol) },
                    iconContent = { StorageDriveIcon(size = iconSize, ledColor = led) }
                )
            )
        }

        // Descargas
        add(
            HomeTileItem(
                key = "cat_downloads",
                title = stringResource(R.string.cat_downloads),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.DOWNLOADS]),
                tag = "cat_downloads",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.DOWNLOADS)) },
                iconContent = { HomeDownloadsFolderIcon(size = iconSize) }
            )
        )

        // Análisis de almacenamiento
        add(
            HomeTileItem(
                key = "cat_analysis",
                title = stringResource(R.string.cat_analysis),
                subtitle = stringResource(R.string.used_percent_short, primaryPct),
                tag = "cat_analysis",
                onClick = { onNavigate(AppScreen.Analysis) },
                iconContent = { PieAnalysisIcon(usedFraction = primaryFraction, size = iconSize) }
            )
        )

        // Imágenes
        add(
            HomeTileItem(
                key = "cat_images",
                title = stringResource(R.string.cat_images),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.IMAGES]),
                tag = "cat_images",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.IMAGES)) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.Images
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Audio
        add(
            HomeTileItem(
                key = "cat_audio",
                title = stringResource(R.string.cat_audio),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.AUDIO]),
                tag = "cat_audio",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.AUDIO)) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.Audio
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Videos
        add(
            HomeTileItem(
                key = "cat_videos",
                title = stringResource(R.string.cat_videos),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.VIDEOS]),
                tag = "cat_videos",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.VIDEOS)) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.Videos
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Documentos
        add(
            HomeTileItem(
                key = "cat_documents",
                title = stringResource(R.string.cat_documents),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.DOCUMENTS]),
                tag = "cat_documents",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.DOCUMENTS)) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.Documents
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Aplicaciones
        val appsSubtitle = if (uiState.appsLoaded && uiState.apps.isNotEmpty()) {
            val totalApk = uiState.apps.sumOf { it.apkSize }
            "${FileTypeClassifier.formatBytes(totalApk, binary)} (${uiState.apps.size})"
        } else null
        add(
            HomeTileItem(
                key = "cat_apps",
                title = stringResource(R.string.cat_apps),
                subtitle = appsSubtitle,
                tag = "cat_apps",
                onClick = { onNavigate(AppScreen.Apps) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.Apps
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Nuevos archivos
        add(
            HomeTileItem(
                key = "cat_new_files",
                title = stringResource(R.string.cat_new_files),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.NEW_FILES]),
                tag = "cat_new_files",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.NEW_FILES)) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.NewFiles
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Archivos ZIP (100% offline replacement slot alongside omitted cloud/remote/PC entries)
        add(
            HomeTileItem(
                key = "cat_archives",
                title = stringResource(R.string.cat_archives),
                subtitle = formatSummary(uiState.categorySummaries[MediaCategory.ARCHIVES]),
                tag = "cat_archives",
                onClick = { onNavigate(AppScreen.Category(MediaCategory.ARCHIVES)) },
                iconContent = {
                    val (g, c) = TodFilesCategoryGlyphs.Archives
                    FramedCategoryIcon(icon = g, tint = c, contentDescription = null, size = iconSize)
                }
            )
        )

        // Papelera de reciclaje
        add(
            HomeTileItem(
                key = "cat_trash",
                title = stringResource(R.string.cat_trash),
                subtitle = uiState.trashTotalBytes.takeIf { it > 0L }
                    ?.let { FileTypeClassifier.formatBytes(it, binary) },
                tag = "cat_trash",
                onClick = { onNavigate(AppScreen.Trash) },
                iconContent = { RecycleBinIcon(size = iconSize) }
            )
        )
    }

    val availableTileLabels = baseHomeTiles.map { it.key to it.title }
    val pinnedHomeTiles = userPrefs.homePinnedPaths.mapIndexed { idx, pinnedPath ->
        val displayName = File(pinnedPath).name.ifBlank { pinnedPath }
        HomeTileItem(
            key = "pin_$pinnedPath",
            title = displayName,
            subtitle = stringResource(R.string.picker_tab_favorites),
            tag = "home_pinned_$idx",
            onClick = { onOpenPinnedPath(pinnedPath) },
            iconContent = {
                FramedCategoryIcon(
                    icon = Icons.Filled.Bookmark,
                    tint = TodFilesColors.ElectricBlue,
                    contentDescription = null,
                    size = iconSize
                )
            }
        )
    }
    val homeTiles = remember(baseHomeTiles, pinnedHomeTiles, userPrefs.homeTileOrder, userPrefs.homeHiddenTileKeys) {
        val byKey = baseHomeTiles.associateBy { it.key }
        val ordered = userPrefs.homeTileOrder.mapNotNull { byKey[it] }
        val remaining = baseHomeTiles.filter { it.key !in userPrefs.homeTileOrder }
        val visible = (ordered + remaining).filter { it.key !in userPrefs.homeHiddenTileKeys }
        visible + pinnedHomeTiles
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Screenshot 1 Minimal Flat Top Bar: ≡ | TodFiles | ⋮
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.testTag("home_drawer_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Menu,
                    contentDescription = stringResource(R.string.cd_menu),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 19.sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("home_more_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.cd_more),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cd_search)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        onClick = { menuExpanded = false; onQuickSearch() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_refresh)) },
                        leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                        onClick = { menuExpanded = false; onRefresh() }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (ext.isAmoledDark) R.string.theme_light else R.string.theme_amoled
                                )
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleTheme(if (ext.isAmoledDark) ThemeMode.LIGHT else ThemeMode.DARK_AMOLED)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_customize_title)) },
                        leadingIcon = { Icon(Icons.Filled.DashboardCustomize, contentDescription = null) },
                        onClick = { menuExpanded = false; showCustomizeHomeDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.settings_title)) },
                        leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        onClick = { menuExpanded = false; onNavigate(AppScreen.Settings) }
                    )
                }
            }
        }

        // Responsive Open Icon Grid (manual 2..5 or adaptive 3/4/5)
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val cols = if (userPrefs.homeColumns in 2..5) {
                userPrefs.homeColumns
            } else when {
                maxWidth >= 700.dp -> 5
                maxWidth >= 520.dp -> 4
                else -> 3
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (!uiState.hasStoragePermission) {
                    item(span = { GridItemSpan(cols) }) {
                        PermissionBanner(
                            onRequestPermission = onRequestPermission,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (userPrefs.warnStorageFull && primaryVol != null && primaryPct >= 98) {
                    item(span = { GridItemSpan(cols) }) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                                .clip(TodFilesRadius.FluentControl)
                                .border(1.dp, TodFilesColors.WarningAmber.copy(alpha = 0.5f), TodFilesRadius.FluentControl)
                                .background(TodFilesColors.WarningAmber.copy(alpha = 0.12f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = TodFilesColors.WarningAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.settings_storage_full_title) + " ($primaryPct%)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                items(homeTiles, key = { it.key }) { item ->
                    OpenHomeGridTile(item = item, boxSize = boxSize)
                }
            }
        }
    }

    if (showCustomizeHomeDialog) {
        HomeCustomizationDialog(
            userPrefs = userPrefs,
            availableTiles = availableTileLabels,
            onSave = onSaveHomeCustomization,
            onReset = onResetHomeCustomization,
            onDismiss = { showCustomizeHomeDialog = false }
        )
    }
}

@Composable
private fun OpenHomeGridTile(
    item: HomeTileItem,
    modifier: Modifier = Modifier,
    boxSize: Dp = 66.dp
) {
    val ext = LocalTodFilesColors.current
    val interaction = remember { MutableInteractionSource() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .hyperOsPressScale(interaction, pressedScale = 0.94f)
            .clip(TodFilesRadius.FluentControl)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                onClick = item.onClick
            )
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag(item.tag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(boxSize)
        ) {
            item.iconContent()
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (!item.subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = ext.mutedText,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PermissionBanner(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(TodFilesRadius.OneUiCard)
            .border(1.dp, TodFilesColors.ElectricBlue.copy(alpha = 0.55f), TodFilesRadius.OneUiCard)
            .background(
                Brush.linearGradient(
                    listOf(
                        TodFilesColors.ElectricBlue.copy(alpha = 0.12f),
                        TodFilesColors.CyanAccent.copy(alpha = 0.05f)
                    )
                )
            )
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HyperOsSquircleBadge(
                    icon = Icons.Filled.Shield,
                    color = TodFilesColors.ElectricBlue,
                    contentDescription = null,
                    size = 38.dp,
                    solidFill = true
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.perm_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Text(
                text = stringResource(R.string.perm_body),
                style = MaterialTheme.typography.bodyMedium,
                color = ext.mutedText
            )
            Button(
                onClick = onRequestPermission,
                shape = TodFilesRadius.Pill,
                colors = ButtonDefaults.buttonColors(containerColor = TodFilesColors.ElectricBlue),
                modifier = Modifier.testTag("grant_permission_button")
            ) {
                Text(stringResource(R.string.perm_grant))
            }
        }
    }
}
