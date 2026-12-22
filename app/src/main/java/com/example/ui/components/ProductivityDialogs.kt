package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.BatchRenameError
import com.example.core.fs.BatchRenamePlanner
import com.example.core.fs.BatchRenameSpec
import com.example.core.fs.CaseTransform
import com.example.core.fs.DateFilterPreset
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.SearchFilter
import com.example.core.fs.SearchProgressState
import com.example.core.fs.SearchScope
import com.example.core.fs.SizeFilterPreset
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AdvancedSearchPanel(
    filter: SearchFilter,
    progress: SearchProgressState,
    history: List<String>,
    onFilterChange: (SearchFilter) -> Unit,
    onCancelSearch: () -> Unit,
    onApplyHistory: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var showFilters by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        // Scope & toggle filters row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            listOf(
                SearchScope.CURRENT_FOLDER to R.string.search_scope_current,
                SearchScope.SUBFOLDERS to R.string.search_scope_subfolders,
                SearchScope.ALL_ACCESSIBLE_STORAGE to R.string.search_scope_all
            ).forEach { (scope, labelRes) ->
                FilterChip(
                    selected = filter.scope == scope,
                    onClick = { onFilterChange(filter.copy(scope = scope)) },
                    label = { Text(stringResource(labelRes), maxLines = 1) },
                    modifier = Modifier.testTag("search_scope_${scope.name.lowercase()}")
                )
            }
            FilterChip(
                selected = showFilters,
                onClick = { showFilters = !showFilters },
                label = { Text(stringResource(R.string.search_filters_toggle), maxLines = 1) },
                modifier = Modifier.testTag("search_filters_toggle")
            )
            FilterChip(
                selected = filter.exactName,
                onClick = { onFilterChange(filter.copy(exactName = !filter.exactName)) },
                label = { Text(stringResource(R.string.search_exact_name), maxLines = 1) }
            )
            FilterChip(
                selected = filter.includeHidden,
                onClick = { onFilterChange(filter.copy(includeHidden = !filter.includeHidden)) },
                label = { Text(stringResource(R.string.search_include_hidden), maxLines = 1) }
            )
        }

        if (showFilters) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, ext.border, RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                // Extension filter
                OutlinedTextField(
                    value = filter.extension,
                    onValueChange = { onFilterChange(filter.copy(extension = it)) },
                    label = { Text(stringResource(R.string.search_extension_hint)) },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth().testTag("search_ext_input")
                )

                // Category chips
                Text(
                    text = stringResource(R.string.search_category_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    val cats = listOf(
                        null to R.string.search_filter_any,
                        FileKind.IMAGE to R.string.cat_images,
                        FileKind.VIDEO to R.string.cat_videos,
                        FileKind.AUDIO to R.string.cat_audio,
                        FileKind.DOCUMENT to R.string.cat_documents,
                        FileKind.ARCHIVE to R.string.cat_archives,
                        FileKind.APK to R.string.cat_apks,
                        FileKind.FOLDER to R.string.drawer_tab_folders
                    )
                    cats.forEach { (kind, labelRes) ->
                        FilterChip(
                            selected = filter.category == kind,
                            onClick = { onFilterChange(filter.copy(category = kind)) },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
                    }
                }

                // Size chips
                Text(
                    text = stringResource(R.string.search_size_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(
                        SizeFilterPreset.ANY to R.string.search_filter_any,
                        SizeFilterPreset.EMPTY to R.string.search_size_empty,
                        SizeFilterPreset.SMALL to R.string.search_size_small,
                        SizeFilterPreset.MEDIUM to R.string.search_size_medium,
                        SizeFilterPreset.LARGE to R.string.search_size_large,
                        SizeFilterPreset.HUGE to R.string.search_size_huge
                    ).forEach { (preset, labelRes) ->
                        FilterChip(
                            selected = filter.sizePreset == preset,
                            onClick = { onFilterChange(filter.copy(sizePreset = preset)) },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
                    }
                }

                // Date chips
                Text(
                    text = stringResource(R.string.search_date_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(
                        DateFilterPreset.ANY to R.string.search_filter_any,
                        DateFilterPreset.TODAY to R.string.search_date_today,
                        DateFilterPreset.LAST_7_DAYS to R.string.search_date_7d,
                        DateFilterPreset.LAST_30_DAYS to R.string.search_date_30d,
                        DateFilterPreset.OLDER_THAN_180_DAYS to R.string.search_date_old
                    ).forEach { (preset, labelRes) ->
                        FilterChip(
                            selected = filter.datePreset == preset,
                            onClick = { onFilterChange(filter.copy(datePreset = preset)) },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
                    }
                }

                // Sort chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(
                        SortField.NAME to R.string.sort_name,
                        SortField.DATE to R.string.sort_date,
                        SortField.SIZE to R.string.sort_size,
                        SortField.TYPE to R.string.sort_type
                    ).forEach { (field, labelRes) ->
                        val selected = filter.sortField == field
                        val arrow = if (selected) { if (filter.sortOrder == SortOrder.ASC) " ↑" else " ↓" } else ""
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val nextOrder = if (selected && filter.sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
                                onFilterChange(filter.copy(sortField = field, sortOrder = nextOrder))
                            },
                            label = { Text(stringResource(labelRes) + arrow, maxLines = 1) }
                        )
                    }
                    if (filter.hasActiveCriteria()) {
                        TextButton(
                            onClick = {
                                onFilterChange(
                                    SearchFilter(
                                        includeHidden = filter.includeHidden,
                                        scope = filter.scope
                                    )
                                )
                            }
                        ) {
                            Text(stringResource(R.string.action_reset))
                        }
                    }
                }
            }
        }

        // Progressive search status bar
        if (progress.isSearching || (filter.hasActiveCriteria() && progress.scannedEntries > 0)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp)
            ) {
                if (progress.isSearching) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = TodFilesColors.SettingsTeal,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (progress.truncated) {
                        stringResource(R.string.search_status_truncated, progress.results.size, progress.scannedEntries)
                    } else if (progress.isSearching) {
                        stringResource(R.string.search_status_scanning, progress.results.size, progress.scannedEntries)
                    } else {
                        stringResource(R.string.search_status_done, progress.results.size, progress.scannedEntries)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText,
                    modifier = Modifier.weight(1f)
                )
                if (progress.isSearching) {
                    TextButton(onClick = onCancelSearch, modifier = Modifier.testTag("search_cancel_btn")) {
                        Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // Local search history when query is empty
        if (!filter.hasActiveCriteria() && history.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            ) {
                Icon(Icons.Filled.History, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.search_history_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.mutedText,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClearHistory, modifier = Modifier.testTag("search_history_clear")) {
                    Icon(
                        Icons.Filled.DeleteSweep,
                        contentDescription = stringResource(R.string.search_history_clear),
                        tint = TodFilesColors.SettingsTeal,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                history.forEach { term ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(TodFilesRadius.Pill)
                            .border(1.dp, ext.border, TodFilesRadius.Pill)
                            .clickable { onApplyHistory(term) }
                            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
                    ) {
                        Text(
                            text = term,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = { onRemoveHistory(term) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = ext.mutedText,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BatchRenameDialog(
    items: List<FileItem>,
    onDismiss: () -> Unit,
    onApply: (BatchRenameSpec) -> Unit
) {
    val ext = LocalTodFilesColors.current
    var prefix by remember { mutableStateOf("") }
    var suffix by remember { mutableStateOf("") }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var useNumbering by remember { mutableStateOf(false) }
    var startNumberText by remember { mutableStateOf("1") }
    var paddingText by remember { mutableStateOf("2") }
    var separator by remember { mutableStateOf("_") }
    var caseTransform by remember { mutableStateOf(CaseTransform.NONE) }
    var preserveExt by remember { mutableStateOf(true) }
    var existingByParent by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }

    LaunchedEffect(items) {
        existingByParent = withContext(Dispatchers.IO) {
            items.mapNotNull { File(it.path).parent }.distinct().associateWith { parent ->
                File(parent).list().orEmpty().toSet()
            }
        }
    }

    val spec = remember(
        prefix, suffix, findText, replaceText, useNumbering, startNumberText, paddingText, separator, caseTransform, preserveExt
    ) {
        BatchRenameSpec(
            prefix = prefix,
            suffix = suffix,
            findText = findText,
            replaceText = replaceText,
            useNumbering = useNumbering,
            startNumber = startNumberText.toIntOrNull()?.coerceAtLeast(0) ?: 1,
            numberPadding = paddingText.toIntOrNull()?.coerceIn(1, 6) ?: 2,
            numberSeparator = separator,
            caseTransform = caseTransform,
            preserveExtension = preserveExt
        )
    }

    val previews = remember(items, spec, existingByParent) {
        BatchRenamePlanner.buildPreview(items, spec, existingByParent)
    }
    val hasErrors = remember(previews) { BatchRenamePlanner.hasBlockingErrors(previews) }
    val changedCount = remember(previews) { previews.count { it.isChanged } }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Text(
                text = pluralStringResource(R.plurals.batch_rename_title, items.size, items.size),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        label = { Text(stringResource(R.string.batch_rename_prefix)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_rename_prefix")
                    )
                    OutlinedTextField(
                        value = suffix,
                        onValueChange = { suffix = it },
                        label = { Text(stringResource(R.string.batch_rename_suffix)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_rename_suffix")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it },
                        label = { Text(stringResource(R.string.batch_rename_find)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = replaceText,
                        onValueChange = { replaceText = it },
                        label = { Text(stringResource(R.string.batch_rename_replace)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Case transforms
                Text(
                    text = stringResource(R.string.batch_rename_case),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(
                        CaseTransform.NONE to R.string.batch_case_none,
                        CaseTransform.LOWER to R.string.batch_case_lower,
                        CaseTransform.UPPER to R.string.batch_case_upper,
                        CaseTransform.TITLE to R.string.batch_case_title
                    ).forEach { (ct, labelRes) ->
                        FilterChip(
                            selected = caseTransform == ct,
                            onClick = { caseTransform = ct },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
                    }
                }

                // Toggles
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { preserveExt = !preserveExt }
                ) {
                    Checkbox(checked = preserveExt, onCheckedChange = { preserveExt = it })
                    Text(stringResource(R.string.batch_rename_preserve_ext), style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { useNumbering = !useNumbering }
                ) {
                    Checkbox(checked = useNumbering, onCheckedChange = { useNumbering = it })
                    Text(stringResource(R.string.batch_rename_numbering), style = MaterialTheme.typography.bodySmall)
                }
                if (useNumbering) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startNumberText,
                            onValueChange = { startNumberText = it.filter { c -> c.isDigit() } },
                            label = { Text(stringResource(R.string.batch_rename_start)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = paddingText,
                            onValueChange = { paddingText = it.filter { c -> c.isDigit() } },
                            label = { Text(stringResource(R.string.batch_rename_padding)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = separator,
                            onValueChange = { separator = it.take(3) },
                            label = { Text(stringResource(R.string.batch_rename_sep)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(
                    text = stringResource(R.string.batch_rename_preview),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                ) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                        items(previews, key = { it.sourcePath }) { p ->
                            val errText = when (p.error) {
                                BatchRenameError.EMPTY_NAME -> stringResource(R.string.batch_err_empty)
                                BatchRenameError.INVALID_NAME -> stringResource(R.string.invalid_name)
                                BatchRenameError.DUPLICATE_TARGET -> stringResource(R.string.batch_err_duplicate)
                                BatchRenameError.COLLISION_EXISTING -> stringResource(R.string.batch_err_collision)
                                BatchRenameError.RESTRICTED_PATH -> stringResource(R.string.restricted_folder_notice)
                                null -> null
                            }
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = p.originalName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = ext.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = if (errText != null) MaterialTheme.colorScheme.error else TodFilesColors.SettingsTeal,
                                        modifier = Modifier.padding(horizontal = 4.dp).size(12.dp)
                                    )
                                    Text(
                                        text = p.proposedName.ifBlank { "—" },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMono,
                                            fontWeight = if (p.isChanged) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = if (errText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (errText != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Filled.Warning,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = errText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onApply(spec) },
                enabled = !hasErrors && changedCount > 0,
                modifier = Modifier.testTag("batch_rename_apply")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun SelectByFilterDialog(
    onSelectByExtension: (String) -> Unit,
    onSelectByCategory: (FileKind) -> Unit,
    onDismiss: () -> Unit
) {
    var extInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.action_select_by_filter), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = extInput,
                        onValueChange = { extInput = it },
                        label = { Text(stringResource(R.string.search_extension_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            if (extInput.isNotBlank()) {
                                onSelectByExtension(extInput)
                                onDismiss()
                            }
                        },
                        enabled = extInput.isNotBlank()
                    ) {
                        Text(stringResource(R.string.action_ok))
                    }
                }
                Text(
                    text = stringResource(R.string.search_category_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalTodFilesColors.current.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(
                        FileKind.IMAGE to R.string.cat_images,
                        FileKind.VIDEO to R.string.cat_videos,
                        FileKind.AUDIO to R.string.cat_audio,
                        FileKind.DOCUMENT to R.string.cat_documents,
                        FileKind.ARCHIVE to R.string.cat_archives,
                        FileKind.APK to R.string.cat_apks,
                        FileKind.FOLDER to R.string.drawer_tab_folders
                    ).forEach { (kind, labelRes) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                onSelectByCategory(kind)
                                onDismiss()
                            },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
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
