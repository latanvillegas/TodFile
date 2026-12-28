package com.example.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.example.R

internal data class ReaderAction(val title: Int, val icon: ImageVector, val invoke: () -> Unit)

@Composable
internal fun DocumentActionsMenu(
    path: String,
    onOpenExternal: (String) -> Unit,
    onShare: ((String) -> Unit)?,
    tint: Color = LocalContentColor.current,
    readerActions: List<ReaderAction> = emptyList()
) {
    var expanded by remember(path) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.cd_more), tint = tint)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            readerActions.forEach { action ->
                DropdownMenuItem(text = { Text(stringResource(action.title)) },
                    leadingIcon = { Icon(action.icon, null) },
                    onClick = { expanded = false; action.invoke() })
            }
            if (onShare != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.action_share)) },
                    leadingIcon = { Icon(Icons.Filled.Share, null) },
                    onClick = { expanded = false; onShare(path) })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.action_open_with)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                onClick = { expanded = false; onOpenExternal(path) })
        }
    }
}
