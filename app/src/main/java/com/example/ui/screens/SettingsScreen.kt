package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.DisplaySettings
import com.example.core.fs.ExternalAccessMode
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.StatusBarMode
import com.example.core.fs.ThemeMode
import com.example.core.fs.VideoAspectMode
import com.example.core.fs.ViewMode
import com.example.data.AppLanguage
import com.example.data.AppLocaleController
import com.example.data.FileAssociationKey
import com.example.data.FileOpenMode
import com.example.data.PrefsResetCategory
import com.example.data.ReaderTheme
import com.example.data.SafTreeStatus
import com.example.data.TempFileManager
import com.example.data.UserPrefs
import com.example.ui.components.DisplayCustomizationDialog
import com.example.ui.components.FileAssociationsDialog
import com.example.ui.components.PreferencesBackupDialog
import com.example.ui.components.SupportedFormatsDialog
import com.example.ui.components.ViewerDefaultsDialog
import com.example.ui.components.viewModeLabelRes
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.PaperThemeSwatchOptionRow
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperCardSurface
import com.example.ui.theme.paperSurface
import com.example.ui.theme.themePreviewSwatches

@Composable
fun SettingsScreen(
    userPrefs: UserPrefs,
    cacheBytes: Long,
    onBack: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onViewModeChange: (ViewMode) -> Unit,
    onUpdateDisplaySettings: (DisplaySettings, String?) -> Unit,
    onResetDisplaySettings: (String?) -> Unit,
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
    modifier: Modifier = Modifier,
    thumbnailCacheBytes: Long = 0L,
    cacheBreakdown: TempFileManager.CacheBreakdown = TempFileManager.CacheBreakdown(0L, 0L, 0L, 0L),
    onClearOrphanCache: () -> Unit = {},
    onClearRecoverableCache: () -> Unit = {},
    onClearThumbnailCacheOnly: () -> Unit = {},
    onSaveSlideshowDefaults: (Int, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onSaveVideoDefaultFit: (VideoAspectMode) -> Unit = {},
    onSaveReaderPrefs: (Int, Int, Int, ReaderTheme) -> Unit = { _, _, _, _ -> },
    onSaveHexDefaultBpr: (Int) -> Unit = {},
    onSetFileAssociation: (FileAssociationKey, FileOpenMode) -> Unit = { _, _ -> },
    onResetFileAssociations: () -> Unit = {},
    onAddSafTree: () -> Unit = {},
    onRemoveSafTree: (String) -> Unit = {},
    safTreeStatuses: List<SafTreeStatus> = emptyList(),
    onOpenSafTree: (String) -> Unit = {},
    onApplyBackupSnapshot: (UserPrefs) -> Unit = {},
    onResetPrefsCategory: (PrefsResetCategory) -> Unit = {},
    onChangeMediaEfficiencyMode: (MediaEfficiencyMode) -> Unit = {},
    onStatusBarModeChange: (StatusBarMode) -> Unit = {},
    onExternalAccessModeChange: (ExternalAccessMode) -> Unit = {},
    onOpenVault: () -> Unit = {},
    onAutoLockVaultChange: (Boolean) -> Unit = {},
    onNotify: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var currentLanguage by remember(context) { mutableStateOf(AppLocaleController.currentLanguage(context)) }
    var showViewDialog by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    var showStatusBarDialog by remember { mutableStateOf(false) }
    var showExternalAccessDialog by remember { mutableStateOf(false) }
    var showSizeUnitDialog by remember { mutableStateOf(false) }
    var showDateFormatDialog by remember { mutableStateOf(false) }
    var showViewerDefaultsDialog by remember { mutableStateOf(false) }
    var showAssociationsDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showFormatsDialog by remember { mutableStateOf(false) }
    var showMediaEfficiencyDialog by remember { mutableStateOf(false) }
    var pendingRevokeSafUri by remember { mutableStateOf<String?>(null) }
    val sampleDate = remember { System.currentTimeMillis() }

    val themeLabel = when (userPrefs.themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
        ThemeMode.DARK_AMOLED -> stringResource(R.string.theme_amoled)
        ThemeMode.PAPER_SEPIA -> stringResource(R.string.theme_paper_sepia)
        ThemeMode.PAPER_BOOK -> stringResource(R.string.theme_paper_book)
        ThemeMode.PAPER_KRAFT -> stringResource(R.string.theme_paper_kraft)
        ThemeMode.PAPER_LAID -> stringResource(R.string.theme_paper_laid)
        ThemeMode.PAPER_CHARCOAL -> stringResource(R.string.theme_paper_charcoal)
        ThemeMode.PAPER_IVORY -> stringResource(R.string.theme_paper_ivory)
        ThemeMode.PAPER_MINERAL -> stringResource(R.string.theme_paper_mineral)
        ThemeMode.PAPER_RECYCLED -> stringResource(R.string.theme_paper_recycled)
    }
    val languageLabel = when (currentLanguage) {
        AppLanguage.SYSTEM -> stringResource(R.string.settings_lang_system)
        AppLanguage.SPANISH -> stringResource(R.string.settings_lang_es)
        AppLanguage.ENGLISH -> stringResource(R.string.settings_lang_en)
    }
    val statusBarLabel = when (userPrefs.statusBarMode) {
        StatusBarMode.SHOW_ALWAYS -> stringResource(R.string.settings_status_bar_show_always)
        StatusBarMode.HIDE_IN_VIEWERS -> stringResource(R.string.settings_status_bar_hide_viewers)
        StatusBarMode.HIDE_ALWAYS -> stringResource(R.string.settings_status_bar_hide_always)
    }
    val externalAccessLabel = when (userPrefs.externalAccessMode) {
        ExternalAccessMode.ISOLATED -> stringResource(R.string.settings_external_mode_isolated)
        ExternalAccessMode.TODFILES_PICKER -> stringResource(R.string.settings_external_mode_picker)
        ExternalAccessMode.SAF_AND_PICKER -> stringResource(R.string.settings_external_mode_saf)
    }
    val viewLabel = stringResource(viewModeLabelRes(userPrefs.viewMode))
    val sizeUnitLabel = stringResource(
        if (userPrefs.sizeUnitBinary) R.string.settings_size_binary else R.string.settings_size_decimal
    )
    val dateSampleLabel = FileTypeClassifier.formatDateSample(sampleDate, userPrefs.dateFormatStyle)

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
                .background(if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surface)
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
                    title = stringResource(R.string.settings_language_title),
                    subtitle = languageLabel,
                    onClick = { showLanguageDialog = true },
                    modifier = Modifier.testTag("settings_language_row")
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
                SettingsValueRow(
                    title = stringResource(R.string.settings_customize_display),
                    subtitle = stringResource(R.string.settings_customize_display_sub),
                    onClick = { showCustomizeDialog = true },
                    modifier = Modifier.testTag("settings_customize_display_row")
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_status_bar_title),
                    subtitle = statusBarLabel,
                    onClick = { showStatusBarDialog = true },
                    modifier = Modifier.testTag("settings_status_bar_row")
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

            // Bóveda privada cifrada (AES-256-GCM)
            item { SettingsSectionHeader(stringResource(R.string.vault_section_title)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.vault_open_from_settings),
                    subtitle = stringResource(R.string.vault_settings_subtitle),
                    onClick = onOpenVault,
                    modifier = Modifier.testTag("settings_open_vault_row")
                )
            }
            item {
                SettingsCheckboxRow(
                    title = stringResource(R.string.vault_auto_lock_title),
                    subtitle = stringResource(R.string.vault_auto_lock_sub),
                    checked = userPrefs.autoLockVaultOnBackground,
                    onCheckedChange = onAutoLockVaultChange
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Archivos temporales (P1 CacheBreakdown + selective safe cleanup)
            item { SettingsSectionHeader(stringResource(R.string.settings_temp_files)) }
            item {
                val b = userPrefs.sizeUnitBinary
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_thumbnails),
                            FileTypeClassifier.formatBytes(thumbnailCacheBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_active_protected),
                            FileTypeClassifier.formatBytes(cacheBreakdown.activeBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_shared),
                            FileTypeClassifier.formatBytes(cacheBreakdown.sharedBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_recoverable),
                            FileTypeClassifier.formatBytes(cacheBreakdown.recoverableBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Text(
                        text = stringResource(
                            R.string.cache_breakdown_line,
                            stringResource(R.string.cache_label_orphans),
                            FileTypeClassifier.formatBytes(cacheBreakdown.orphanBytes, b)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = onClearOrphanCache,
                            label = { Text(stringResource(R.string.cache_clean_orphans)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = onClearRecoverableCache,
                            label = { Text(stringResource(R.string.cache_clean_recoverable)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = onClearThumbnailCacheOnly,
                            label = { Text(stringResource(R.string.cache_clean_thumbs)) }
                        )
                    }
                }
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_clear_cache),
                    subtitle = FileTypeClassifier.formatBytes(cacheBytes, userPrefs.sizeUnitBinary),
                    onClick = onClearCache
                )
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // P9 Viewer Defaults & P10 File Associations & P0 SAF Folders
            item { SettingsSectionHeader(stringResource(R.string.settings_media_and_docs)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_viewer_defaults),
                    subtitle = stringResource(R.string.settings_viewer_defaults_sub),
                    onClick = { showViewerDefaultsDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_file_associations),
                    subtitle = stringResource(R.string.settings_file_associations_sub),
                    onClick = { showAssociationsDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_saf_add),
                    subtitle = stringResource(R.string.settings_saf_count, userPrefs.safTreeUris.size),
                    onClick = onAddSafTree
                )
            }
            userPrefs.safTreeUris.forEach { uriStr ->
                item(key = "saf_$uriStr") {
                    val status = safTreeStatuses.firstOrNull { it.uriString == uriStr }
                    val label = status?.displayName?.takeIf { it.isNotBlank() }
                        ?: Uri.parse(uriStr).lastPathSegment?.substringAfterLast(':')
                        ?: uriStr
                    val statusRes = when {
                        status == null -> R.string.settings_saf_status_ro
                        !status.isPersisted || !status.isProviderAvailable -> R.string.settings_saf_status_revoked
                        status.canWrite -> R.string.settings_saf_status_rw
                        else -> R.string.settings_saf_status_ro
                    }
                    val statusColor = when {
                        status == null -> ext.mutedText
                        !status.isPersisted || !status.isProviderAvailable -> MaterialTheme.colorScheme.error
                        status.canWrite -> if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SuccessGreen
                        else -> TodFilesColors.FolderAmber
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(statusRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                maxLines = 1
                            )
                        }
                        if (status == null || (status.isPersisted && status.isProviderAvailable)) {
                            TextButton(onClick = { onOpenSafTree(uriStr) }) {
                                Text(
                                    stringResource(R.string.settings_saf_open),
                                    color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                                )
                            }
                        }
                        TextButton(onClick = { pendingRevokeSafUri = uriStr }) {
                            Text(stringResource(R.string.settings_saf_revoke), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item { HorizontalDivider(thickness = 1.dp, color = ext.border) }

            // Privacidad y acceso de otras aplicaciones (Gemini, navegador, selector externo y SAF)
            item { SettingsSectionHeader(stringResource(R.string.settings_privacy_external_section)) }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_external_access_title),
                    subtitle = externalAccessLabel,
                    onClick = { showExternalAccessDialog = true },
                    modifier = Modifier.testTag("settings_external_access_row")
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
                val effLabel = when (userPrefs.mediaEfficiencyMode) {
                    MediaEfficiencyMode.ORIGINAL -> stringResource(R.string.media_mode_original)
                    MediaEfficiencyMode.CUSTOM -> stringResource(R.string.media_mode_custom)
                    MediaEfficiencyMode.SAVING -> stringResource(R.string.media_mode_saving)
                }
                SettingsValueRow(
                    title = stringResource(R.string.media_efficiency_mode_label),
                    subtitle = effLabel,
                    onClick = { showMediaEfficiencyDialog = true },
                    modifier = Modifier.testTag("settings_media_efficiency_row")
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_date_format),
                    subtitle = dateSampleLabel,
                    onClick = { showDateFormatDialog = true }
                )
            }
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_backup_title),
                    subtitle = stringResource(R.string.settings_backup_sub),
                    onClick = { showBackupDialog = true },
                    modifier = Modifier.testTag("settings_backup_row")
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
                        tint = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SuccessGreen,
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
            item {
                SettingsValueRow(
                    title = stringResource(R.string.settings_formats_title),
                    subtitle = stringResource(R.string.settings_formats_sub),
                    onClick = { showFormatsDialog = true },
                    modifier = Modifier.testTag("settings_formats_row")
                )
            }
        }
    }

    if (showLanguageDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_language_title),
            options = listOf(
                AppLanguage.SYSTEM to stringResource(R.string.settings_lang_system),
                AppLanguage.SPANISH to stringResource(R.string.settings_lang_es),
                AppLanguage.ENGLISH to stringResource(R.string.settings_lang_en)
            ),
            selected = currentLanguage,
            onSelect = { chosen ->
                showLanguageDialog = false
                if (chosen != currentLanguage) {
                    currentLanguage = chosen
                    AppLocaleController.applyLanguage(context, chosen)
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        (context as? Activity)?.recreate()
                    }
                }
            },
            onDismiss = { showLanguageDialog = false }
        )
    }

    if (showThemeDialog) {
        val classicOptions = listOf(
            ThemeMode.SYSTEM to R.string.theme_system,
            ThemeMode.LIGHT to R.string.theme_light,
            ThemeMode.DARK_AMOLED to R.string.theme_amoled
        )
        val paperOptions = listOf(
            ThemeMode.PAPER_SEPIA to R.string.theme_paper_sepia,
            ThemeMode.PAPER_BOOK to R.string.theme_paper_book,
            ThemeMode.PAPER_KRAFT to R.string.theme_paper_kraft,
            ThemeMode.PAPER_LAID to R.string.theme_paper_laid,
            ThemeMode.PAPER_CHARCOAL to R.string.theme_paper_charcoal,
            ThemeMode.PAPER_IVORY to R.string.theme_paper_ivory,
            ThemeMode.PAPER_MINERAL to R.string.theme_paper_mineral,
            ThemeMode.PAPER_RECYCLED to R.string.theme_paper_recycled
        )
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "theme_dialog") else Modifier,
            shape = TodFilesRadius.OneUiCard,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleLarge) },
            text = {
                LazyColumn(modifier = Modifier.selectableGroup()) {
                    item {
                        Text(
                            text = stringResource(R.string.theme_section_classic),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                        )
                    }
                    items(classicOptions, key = { it.first.name }) { (mode, labelRes) ->
                        val (bgSwatch, accentSwatch) = themePreviewSwatches(mode)
                        ThemeSwatchOptionRow(
                            label = stringResource(labelRes),
                            bgColor = bgSwatch,
                            accentColor = accentSwatch,
                            selected = mode == userPrefs.themeMode,
                            onClick = { onThemeChange(mode); showThemeDialog = false }
                        )
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(thickness = 1.dp, color = ext.border)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.theme_section_paper),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    items(paperOptions, key = { it.first.name }) { (mode, labelRes) ->
                        PaperThemeSwatchOptionRow(
                            mode = mode,
                            label = stringResource(labelRes),
                            selected = mode == userPrefs.themeMode,
                            onSelect = { onThemeChange(mode); showThemeDialog = false }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(
                        stringResource(R.string.action_close),
                        color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                    )
                }
            }
        )
    }

    pendingRevokeSafUri?.let { uriToRevoke ->
        AlertDialog(
            onDismissRequest = { pendingRevokeSafUri = null },
            modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "saf_revoke_dialog") else Modifier,
            shape = TodFilesRadius.OneUiCard,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.settings_saf_revoke_title)) },
            text = { Text(stringResource(R.string.settings_saf_revoke_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRevokeSafUri = null
                        onRemoveSafTree(uriToRevoke)
                    }
                ) {
                    Text(stringResource(R.string.settings_saf_revoke), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRevokeSafUri = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showViewDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_default_view),
            options = ViewMode.entries.map { mode ->
                mode to stringResource(viewModeLabelRes(mode))
            },
            selected = userPrefs.viewMode,
            onSelect = { onViewModeChange(it); showViewDialog = false },
            onDismiss = { showViewDialog = false }
        )
    }

    if (showCustomizeDialog) {
        DisplayCustomizationDialog(
            globalSettings = userPrefs.displaySettings,
            onApply = onUpdateDisplaySettings,
            onReset = onResetDisplaySettings,
            onDismiss = { showCustomizeDialog = false }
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

    if (showViewerDefaultsDialog) {
        ViewerDefaultsDialog(
            userPrefs = userPrefs,
            onSaveSlideshow = onSaveSlideshowDefaults,
            onSaveVideoFit = onSaveVideoDefaultFit,
            onSaveReaderPrefs = onSaveReaderPrefs,
            onSaveHexBpr = onSaveHexDefaultBpr,
            onDismiss = { showViewerDefaultsDialog = false }
        )
    }

    if (showAssociationsDialog) {
        FileAssociationsDialog(
            associations = userPrefs.fileAssociations,
            onChange = onSetFileAssociation,
            onResetAll = onResetFileAssociations,
            onDismiss = { showAssociationsDialog = false }
        )
    }

    if (showBackupDialog) {
        PreferencesBackupDialog(
            userPrefs = userPrefs,
            onApplySnapshot = onApplyBackupSnapshot,
            onResetCategory = onResetPrefsCategory,
            onNotify = onNotify,
            onDismiss = { showBackupDialog = false }
        )
    }

    if (showFormatsDialog) {
        SupportedFormatsDialog(
            onDismiss = { showFormatsDialog = false }
        )
    }

    if (showMediaEfficiencyDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.media_efficiency_mode_label),
            options = listOf(
                MediaEfficiencyMode.ORIGINAL to stringResource(R.string.media_mode_original),
                MediaEfficiencyMode.CUSTOM to stringResource(R.string.media_mode_custom),
                MediaEfficiencyMode.SAVING to stringResource(R.string.media_mode_saving)
            ),
            selected = userPrefs.mediaEfficiencyMode,
            onSelect = {
                onChangeMediaEfficiencyMode(it)
                showMediaEfficiencyDialog = false
            },
            onDismiss = { showMediaEfficiencyDialog = false }
        )
    }

    if (showStatusBarDialog) {
        SingleChoiceSettingsDialog(
            title = stringResource(R.string.settings_status_bar_title),
            options = listOf(
                StatusBarMode.SHOW_ALWAYS to stringResource(R.string.settings_status_bar_show_always),
                StatusBarMode.HIDE_IN_VIEWERS to stringResource(R.string.settings_status_bar_hide_viewers),
                StatusBarMode.HIDE_ALWAYS to stringResource(R.string.settings_status_bar_hide_always)
            ),
            selected = userPrefs.statusBarMode,
            onSelect = {
                onStatusBarModeChange(it)
                showStatusBarDialog = false
            },
            onDismiss = { showStatusBarDialog = false }
        )
    }

    if (showExternalAccessDialog) {
        val accessOptions = listOf(
            Triple(
                ExternalAccessMode.ISOLATED,
                stringResource(R.string.settings_external_mode_isolated),
                stringResource(R.string.settings_external_mode_isolated_desc)
            ),
            Triple(
                ExternalAccessMode.TODFILES_PICKER,
                stringResource(R.string.settings_external_mode_picker),
                stringResource(R.string.settings_external_mode_picker_desc)
            ),
            Triple(
                ExternalAccessMode.SAF_AND_PICKER,
                stringResource(R.string.settings_external_mode_saf),
                stringResource(R.string.settings_external_mode_saf_desc)
            )
        )
        AlertDialog(
            onDismissRequest = { showExternalAccessDialog = false },
            modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "external_access_dialog") else Modifier,
            shape = TodFilesRadius.OneUiCard,
            containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = stringResource(R.string.settings_external_access_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.selectableGroup()
                ) {
                    accessOptions.forEach { (mode, label, desc) ->
                        val isSelected = mode == userPrefs.externalAccessMode
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onExternalAccessModeChange(mode)
                                    onNotify(context.getString(R.string.settings_external_access_updated, label))
                                    showExternalAccessDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onExternalAccessModeChange(mode)
                                    onNotify(context.getString(R.string.settings_external_access_updated, label))
                                    showExternalAccessDialog = false
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                                    unselectedColor = ext.mutedText
                                )
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f).padding(top = 2.dp)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.mutedText
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExternalAccessDialog = false }) {
                    Text(
                        stringResource(R.string.action_close),
                        color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                    )
                }
            }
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
        color = if (LocalTodFilesColors.current.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsValueRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null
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
                checkedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                checkmarkColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.onPrimary else Color.White,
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
    val ext = LocalTodFilesColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = if (ext.isPaperTheme) Modifier.paperCardSurface(26.dp, "single_choice_${title.hashCode()}") else Modifier,
        shape = TodFilesRadius.OneUiCard,
        containerColor = if (ext.isPaperTheme) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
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
                            onClick = { onSelect(value) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                                unselectedColor = ext.mutedText
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    stringResource(R.string.action_close),
                    color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                )
            }
        }
    )
}

@Composable
private fun ThemeSwatchOptionRow(
    label: String,
    bgColor: Color,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal,
                unselectedColor = ext.mutedText
            )
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(1.dp, ext.border, CircleShape)
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(accentColor)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
