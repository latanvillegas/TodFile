package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.ui.components.HomeCategoryCard
import com.example.ui.components.HomeCustomizationDialog
import com.example.ui.components.HomePermissionBanner
import com.example.ui.components.HomeStorageHeroCard
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperSurface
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
    onResetHomeCustomization: () -> Unit = {},
    selectionOnly: Boolean = false
) {
    val ext = LocalTodFilesColors.current
    val binary = userPrefs.sizeUnitBinary
    val primaryVol = remember(uiState.volumes) {
        uiState.volumes.firstOrNull { it.isPrimary } ?: uiState.volumes.firstOrNull()
    }
    val primaryFraction = primaryVol?.usedFraction ?: 0f
    val primaryPct = (primaryFraction * 100f).toInt().coerceIn(0, 100)
    val showPrimaryCard = primaryVol != null && "vol_${primaryVol.path}" !in userPrefs.homeHiddenTileKeys
    val showAnalyzeAction = !selectionOnly && "cat_analysis" !in userPrefs.homeHiddenTileKeys
    val secondaryVolumes = remember(uiState.volumes, primaryVol, userPrefs.homeHiddenTileKeys) {
        uiState.volumes.filter {
            it.path != primaryVol?.path && "vol_${it.path}" !in userPrefs.homeHiddenTileKeys
        }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var showCustomizeHomeDialog by remember { mutableStateOf(false) }
    val scaleFactor = userPrefs.homeItemScalePct.coerceIn(80, 220) / 100f
    val iconSize = (54f * scaleFactor).dp
    val cardMinHeight = (132f * scaleFactor).dp
    val useDeepInkTints = !ext.isAmoledDark

    fun categoryColorFilter(
        lightInkHex: Long,
        paperLightInk: Color,
        paperCharcoalInk: Color
    ): ColorFilter? = when {
        ext.themeMode == ThemeMode.PAPER_CHARCOAL -> ColorFilter.tint(paperCharcoalInk)
        ext.isPaperTheme -> ColorFilter.tint(paperLightInk)
        useDeepInkTints -> ColorFilter.tint(Color(lightInkHex))
        else -> null
    }

    val multiColorPaperFilter = remember(ext.themeMode) {
        when {
            ext.themeMode == ThemeMode.PAPER_CHARCOAL -> {
                val sat = ColorMatrix().apply { setToSaturation(0.55f) }
                val warm = ColorMatrix(
                    floatArrayOf(
                        1.04f, 0f, 0f, 0f, 12f,
                        0f, 1.00f, 0f, 0f, 8f,
                        0f, 0f, 0.90f, 0f, 2f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                sat.timesAssign(warm)
                ColorFilter.colorMatrix(sat)
            }
            ext.isPaperTheme -> {
                // Transforms bright digital cyan/blue accents in multi-color vectors (Downloads, Trash)
                // into matte lithographic charcoal-ochre & warm slate-indigo print inks.
                val sat = ColorMatrix().apply { setToSaturation(0.46f) }
                val archival = ColorMatrix(
                    floatArrayOf(
                        0.88f, 0.06f, 0f, 0f, -6f,
                        0.03f, 0.84f, 0f, 0f, -8f,
                        0f, 0.04f, 0.74f, 0f, -14f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                sat.timesAssign(archival)
                ColorFilter.colorMatrix(sat)
            }
            else -> null
        }
    }

    val appsSubtitle = remember(uiState.appsLoaded, uiState.apps, binary) {
        if (uiState.appsLoaded) {
            val totalApk = uiState.apps.sumOf { it.apkSize }
            "${FileTypeClassifier.formatBytes(totalApk, binary)} (${uiState.apps.size})"
        } else {
            null
        }
    }

    val labelTrashEmpty = stringResource(R.string.home_trash_empty)
    val trashSubtitle = remember(uiState.trashLoaded, uiState.trashEntries, uiState.trashTotalBytes, binary, labelTrashEmpty) {
        when {
            !uiState.trashLoaded -> null
            uiState.trashEntries.isEmpty() && uiState.trashTotalBytes == 0L -> labelTrashEmpty
            else -> "${FileTypeClassifier.formatBytes(uiState.trashTotalBytes, binary)} (${uiState.trashEntries.size})"
        }
    }

    fun formatCategorySubtitle(summary: CategorySummary?): String? {
        if (summary == null) return null
        val prefix = if (summary.partial) "≥ " else ""
        return "$prefix${FileTypeClassifier.formatBytes(summary.totalBytes, binary)} ($prefix${summary.count})"
    }

    val labelDownloads = stringResource(R.string.cat_downloads)
    val labelImages = stringResource(R.string.cat_images)
    val labelAudio = stringResource(R.string.cat_audio)
    val labelVideos = stringResource(R.string.cat_videos)
    val labelDocuments = stringResource(R.string.cat_documents)
    val labelApps = stringResource(R.string.cat_apps)
    val labelNew = stringResource(R.string.home_cat_new)
    val labelArchives = stringResource(R.string.home_cat_archives)
    val labelTrash = stringResource(R.string.home_cat_trash)
    val labelVault = stringResource(R.string.vault_title_short)
    val labelVaultSub = stringResource(R.string.vault_home_subtitle)
    val labelAnalysis = stringResource(R.string.cat_analysis)
    val labelFavorites = stringResource(R.string.picker_tab_favorites)
    val newSummary = uiState.categorySummaries[MediaCategory.NEW_FILES]
    val newSubtitle = newSummary?.let {
        (if (it.partial) "≥ " else "") + pluralStringResource(R.plurals.file_count, it.count, it.count)
    }
    val analysisSubtitle = stringResource(R.string.used_percent_short, primaryPct)

    val baseCategoryTiles = remember(
        uiState.categorySummaries,
        appsSubtitle,
        trashSubtitle,
        newSubtitle,
        analysisSubtitle,
        binary,
        iconSize,
        ext.themeMode,
        useDeepInkTints,
        multiColorPaperFilter,
        showPrimaryCard,
        labelDownloads,
        labelImages,
        labelAudio,
        labelVideos,
        labelDocuments,
        labelApps,
        labelNew,
        labelArchives,
        labelTrash,
        labelVault,
        labelVaultSub,
        labelAnalysis
    ) {
        buildList {
            // Default 3x3 reference order
            add(
                HomeTileItem(
                    key = "cat_downloads",
                    title = labelDownloads,
                    subtitle = formatCategorySubtitle(uiState.categorySummaries[MediaCategory.DOWNLOADS]),
                    tag = "cat_downloads",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.DOWNLOADS)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_downloads),
                            contentDescription = null,
                            colorFilter = multiColorPaperFilter,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_images",
                    title = labelImages,
                    subtitle = formatCategorySubtitle(uiState.categorySummaries[MediaCategory.IMAGES]),
                    tag = "cat_images",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.IMAGES)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_images),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFF7E129D,
                                TodFilesColors.PaperInkImages,
                                TodFilesColors.PaperCharcoalInkImages
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_audio",
                    title = labelAudio,
                    subtitle = formatCategorySubtitle(uiState.categorySummaries[MediaCategory.AUDIO]),
                    tag = "cat_audio",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.AUDIO)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_audio),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFF006B5E,
                                TodFilesColors.PaperInkAudio,
                                TodFilesColors.PaperCharcoalInkAudio
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_videos",
                    title = labelVideos,
                    subtitle = formatCategorySubtitle(uiState.categorySummaries[MediaCategory.VIDEOS]),
                    tag = "cat_videos",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.VIDEOS)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_videos),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFFB91C1C,
                                TodFilesColors.PaperInkVideos,
                                TodFilesColors.PaperCharcoalInkVideos
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_documents",
                    title = labelDocuments,
                    subtitle = formatCategorySubtitle(uiState.categorySummaries[MediaCategory.DOCUMENTS]),
                    tag = "cat_documents",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.DOCUMENTS)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_documents),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFF1557B0,
                                TodFilesColors.PaperInkDocuments,
                                TodFilesColors.PaperCharcoalInkDocuments
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_apps",
                    title = labelApps,
                    subtitle = appsSubtitle,
                    tag = "cat_apps",
                    onClick = { onNavigate(AppScreen.Apps) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_apps),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFF2B6E00,
                                TodFilesColors.PaperInkApps,
                                TodFilesColors.PaperCharcoalInkApps
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_new_files",
                    title = labelNew,
                    subtitle = newSubtitle,
                    tag = "cat_new_files",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.NEW_FILES)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_new_files),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFF9A4B00,
                                TodFilesColors.PaperInkNewFiles,
                                TodFilesColors.PaperCharcoalInkNewFiles
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_archives",
                    title = labelArchives,
                    subtitle = formatCategorySubtitle(uiState.categorySummaries[MediaCategory.ARCHIVES]),
                    tag = "cat_archives",
                    onClick = { onNavigate(AppScreen.Category(MediaCategory.ARCHIVES)) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_archives),
                            contentDescription = null,
                            colorFilter = categoryColorFilter(
                                0xFFB34400,
                                TodFilesColors.PaperInkArchives,
                                TodFilesColors.PaperCharcoalInkArchives
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_trash",
                    title = labelTrash,
                    subtitle = trashSubtitle,
                    tag = "cat_trash",
                    onClick = { onNavigate(AppScreen.Trash) },
                    iconContent = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_home_trash),
                            contentDescription = null,
                            colorFilter = multiColorPaperFilter,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                )
            )
            add(
                HomeTileItem(
                    key = "cat_vault",
                    title = labelVault,
                    subtitle = labelVaultSub,
                    tag = "cat_vault",
                    onClick = { onNavigate(AppScreen.Vault) },
                    iconContent = {
                        val vaultTint = when {
                            ext.themeMode == ThemeMode.PAPER_CHARCOAL -> TodFilesColors.PaperCharcoalInkAudio
                            ext.isPaperTheme -> TodFilesColors.PaperInkAudio
                            useDeepInkTints -> Color(0xFF006B5E)
                            else -> TodFilesColors.SettingsTeal
                        }
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = vaultTint,
                            modifier = Modifier.size(iconSize * 0.78f)
                        )
                    }
                )
            )
            // Keep Storage Analysis accessible in the grid if the user hides the primary storage hero card
            if (!showPrimaryCard) {
                add(
                    HomeTileItem(
                        key = "cat_analysis",
                        title = labelAnalysis,
                        subtitle = if (primaryVol != null && primaryVol.totalBytes > 0L) analysisSubtitle else null,
                        tag = "cat_analysis",
                        onClick = { onNavigate(AppScreen.Analysis) },
                        iconContent = {
                            Image(
                                painter = painterResource(id = R.drawable.ic_home_analyze),
                                contentDescription = null,
                                colorFilter = multiColorPaperFilter,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(iconSize * 0.88f)
                            )
                        }
                    )
                )
            }
        }
    }

    val pinnedBookmarkTint = when {
        ext.isPaperTheme -> MaterialTheme.colorScheme.primary
        useDeepInkTints -> Color(0xFF1557B0)
        else -> TodFilesColors.ElectricBlue
    }

    val pinnedHomeTiles = remember(
        userPrefs.homePinnedPaths,
        iconSize,
        ext.themeMode,
        pinnedBookmarkTint,
        labelFavorites,
        selectionOnly
    ) {
        if (selectionOnly) emptyList() else userPrefs.homePinnedPaths.mapIndexed { idx, pinnedPath ->
            val displayName = File(pinnedPath).name.ifBlank { pinnedPath }
            HomeTileItem(
                key = "pin_$pinnedPath",
                title = displayName,
                subtitle = labelFavorites,
                tag = "home_pinned_$idx",
                onClick = { onOpenPinnedPath(pinnedPath) },
                iconContent = {
                    Icon(
                        imageVector = Icons.Filled.Bookmark,
                        contentDescription = null,
                        tint = pinnedBookmarkTint,
                        modifier = Modifier.size(iconSize * 0.78f)
                    )
                }
            )
        }
    }

    val availableTileLabels = remember(
        uiState.volumes,
        labelDownloads,
        labelAnalysis,
        labelImages,
        labelAudio,
        labelVideos,
        labelDocuments,
        labelApps,
        labelNew,
        labelArchives,
        labelTrash,
        labelVault
    ) {
        buildList {
            uiState.volumes.forEach { add("vol_${it.path}" to it.label) }
            add("cat_analysis" to labelAnalysis)
            add("cat_downloads" to labelDownloads)
            add("cat_images" to labelImages)
            add("cat_audio" to labelAudio)
            add("cat_videos" to labelVideos)
            add("cat_documents" to labelDocuments)
            add("cat_apps" to labelApps)
            add("cat_new_files" to labelNew)
            add("cat_archives" to labelArchives)
            add("cat_trash" to labelTrash)
            add("cat_vault" to labelVault)
        }
    }

    val homeTiles = remember(
        baseCategoryTiles,
        pinnedHomeTiles,
        userPrefs.homeTileOrder,
        userPrefs.homeHiddenTileKeys,
        selectionOnly
    ) {
        val byKey = baseCategoryTiles.associateBy { it.key }
        val ordered = userPrefs.homeTileOrder.mapNotNull { byKey[it] }
        val remaining = baseCategoryTiles.filter { it.key !in userPrefs.homeTileOrder }
        val visible = (ordered + remaining).filter { it.key !in userPrefs.homeHiddenTileKeys }
        if (selectionOnly) {
            visible.filterNot { it.key == "cat_apps" || it.key == "cat_trash" || it.key == "cat_vault" || it.key == "cat_analysis" }
        } else {
            visible + pinnedHomeTiles
        }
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
                .height(58.dp)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.testTag("home_drawer_button")
            ) {
                Icon(
                    imageVector = if (selectionOnly) Icons.Filled.Close else Icons.Filled.Menu,
                    contentDescription = stringResource(if (selectionOnly) R.string.action_cancel else R.string.cd_menu),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 21.sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onQuickSearch,
                modifier = Modifier.testTag("home_search_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.cd_search),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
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
                    if (!selectionOnly) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (ext.isAmoledDark && !ext.isPaperTheme) R.string.theme_light
                                        else R.string.theme_amoled
                                    )
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                val next = when {
                                    ext.isPaperTheme -> if (ext.isAmoledDark) ThemeMode.LIGHT else ThemeMode.DARK_AMOLED
                                    ext.isAmoledDark -> ThemeMode.LIGHT
                                    else -> ThemeMode.DARK_AMOLED
                                }
                                onToggleTheme(next)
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
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val cols = if (userPrefs.homeColumns in 2..6) {
                userPrefs.homeColumns
            } else when {
                maxWidth >= 900.dp -> when {
                    scaleFactor >= 1.55f -> 3
                    scaleFactor >= 1.25f -> 4
                    else -> 5
                }
                maxWidth >= 600.dp -> if (scaleFactor >= 1.40f) 3 else 4
                else -> if (scaleFactor >= 1.45f) 2 else 3
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (!uiState.hasStoragePermission) {
                    item(span = { GridItemSpan(cols) }, key = "perm_banner") {
                        HomePermissionBanner(
                            onRequestPermission = onRequestPermission,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                }

                if (userPrefs.warnStorageFull && primaryVol != null && primaryPct >= 98) {
                    item(span = { GridItemSpan(cols) }, key = "storage_full_warning") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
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
                                text = "${stringResource(R.string.settings_storage_full_title)} ($primaryPct%)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (showPrimaryCard && primaryVol != null) {
                    item(span = { GridItemSpan(cols) }, key = "hero_${primaryVol.path}") {
                        val metaLine = if (primaryVol.totalBytes > 0L) {
                            val usedStr = FileTypeClassifier.formatBytes(primaryVol.usedBytes, binary)
                            val totalStr = FileTypeClassifier.formatBytes(primaryVol.totalBytes, binary)
                            stringResource(R.string.home_storage_meta, usedStr, totalStr, primaryPct)
                        } else {
                            ""
                        }
                        HomeStorageHeroCard(
                            title = primaryVol.label,
                            metaLine = metaLine,
                            usedFraction = if (primaryVol.totalBytes > 0L) primaryFraction else 0f,
                            isPrimary = true,
                            showAnalyzeAction = showAnalyzeAction,
                            scaleFactor = scaleFactor,
                            tag = "volume_primary",
                            onOpenVolume = { onOpenVolume(primaryVol) },
                            onAnalyze = { onNavigate(AppScreen.Analysis) },
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                }

                secondaryVolumes.forEachIndexed { idx, vol ->
                    item(span = { GridItemSpan(cols) }, key = "sec_${vol.path}") {
                        val metaLine = if (vol.totalBytes > 0L) {
                            val usedStr = FileTypeClassifier.formatBytes(vol.usedBytes, binary)
                            val totalStr = FileTypeClassifier.formatBytes(vol.totalBytes, binary)
                            val pct = (vol.usedFraction * 100f).toInt().coerceIn(0, 100)
                            stringResource(R.string.home_storage_meta, usedStr, totalStr, pct)
                        } else {
                            ""
                        }
                        HomeStorageHeroCard(
                            title = vol.label,
                            metaLine = metaLine,
                            usedFraction = if (vol.totalBytes > 0L) vol.usedFraction else 0f,
                            isPrimary = false,
                            showAnalyzeAction = false,
                            scaleFactor = scaleFactor * 0.92f,
                            tag = "volume_secondary_${idx + 1}",
                            onOpenVolume = { onOpenVolume(vol) }
                        )
                    }
                }

                items(homeTiles, key = { it.key }) { item ->
                    HomeCategoryCard(
                        title = item.title,
                        subtitle = item.subtitle,
                        iconSize = iconSize,
                        minHeight = cardMinHeight,
                        tag = item.tag,
                        onClick = item.onClick,
                        iconContent = item.iconContent
                    )
                }
            }
        }
    }

    if (!selectionOnly && showCustomizeHomeDialog) {
        HomeCustomizationDialog(
            userPrefs = userPrefs,
            availableTiles = availableTileLabels,
            onSave = onSaveHomeCustomization,
            onReset = onResetHomeCustomization,
            onDismiss = { showCustomizeHomeDialog = false }
        )
    }
}
