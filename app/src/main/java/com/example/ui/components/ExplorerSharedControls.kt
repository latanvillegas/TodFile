package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors

data class ExplorerBreadcrumbItem(
    val label: String,
    val key: String
)

fun buildFilePathBreadcrumbs(path: String): List<ExplorerBreadcrumbItem> {
    val trimmed = path.trimEnd('/')
    if (trimmed.isEmpty()) {
        return listOf(ExplorerBreadcrumbItem("/", "/"))
    }
    val parts = trimmed.split('/').filter { it.isNotEmpty() }
    var acc = ""
    return parts.map { seg ->
        acc += "/$seg"
        ExplorerBreadcrumbItem(label = seg, key = acc)
    }
}

/**
 * Shared horizontal breadcrumb strip with optional Up-folder and New-folder buttons,
 * eliminating UI duplication across [UniversalPickerDialog], [com.example.ExternalPickerActivity],
 * and [com.example.ui.screens.SafBrowserScreen].
 */
@Composable
fun ExplorerBreadcrumbStrip(
    crumbs: List<ExplorerBreadcrumbItem>,
    onSelectCrumb: (index: Int, item: ExplorerBreadcrumbItem) -> Unit,
    modifier: Modifier = Modifier,
    canNavigateUp: Boolean = false,
    onNavigateUp: (() -> Unit)? = null,
    showNewFolderButton: Boolean = false,
    onToggleNewFolder: (() -> Unit)? = null,
    newFolderButtonTag: String? = null,
    activeCrumbColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val ext = LocalTodFilesColors.current
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        if (onNavigateUp != null) {
            IconButton(
                onClick = onNavigateUp,
                enabled = canNavigateUp
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowUpward,
                    contentDescription = stringResource(R.string.cd_parent_folder)
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = if (onNavigateUp == null) 10.dp else 0.dp)
        ) {
            crumbs.forEachIndexed { idx, item ->
                val isLast = idx == crumbs.lastIndex
                if (idx > 0) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = ext.mutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isLast) activeCrumbColor else ext.mutedText,
                    modifier = Modifier
                        .clickable(enabled = !isLast) { onSelectCrumb(idx, item) }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )
            }
        }
        if (showNewFolderButton && onToggleNewFolder != null) {
            IconButton(
                onClick = onToggleNewFolder,
                modifier = if (newFolderButtonTag != null) Modifier.testTag(newFolderButtonTag) else Modifier
            ) {
                Icon(
                    imageVector = Icons.Filled.CreateNewFolder,
                    contentDescription = stringResource(R.string.action_new_folder),
                    tint = accent
                )
            }
        }
    }
}

@Composable
fun InlineNewFolderBar(
    folderName: String,
    onFolderNameChange: (String) -> Unit,
    errorText: String?,
    onCreateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = folderName,
                onValueChange = onFolderNameChange,
                label = { Text(stringResource(R.string.action_new_folder)) },
                singleLine = true,
                isError = errorText != null,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = onCreateClick) {
                Text(stringResource(R.string.action_create))
            }
        }
        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
