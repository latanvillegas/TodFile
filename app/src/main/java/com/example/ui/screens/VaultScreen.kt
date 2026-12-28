package com.example.ui.screens

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.VaultWrongSecretException
import com.example.data.FileOpErrorMapper
import com.example.data.UserPrefs
import com.example.data.VaultEntry
import com.example.data.VaultRepository
import com.example.data.VaultUiState
import com.example.ui.components.HyperOsSquircleBadge
import com.example.ui.components.PickerMode
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.kindVisual
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperCardSurface
import com.example.ui.theme.paperSurface
import kotlinx.coroutines.launch
import java.io.File

/**
 * 100% Offline Private Encrypted Vault screen (`AES-256-GCM` + `PBKDF2-HMAC-SHA256`).
 * Stored strictly inside `filesDir/todfiles_vault`, never exposed to external apps or providers.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultScreen(
    vaultState: VaultUiState,
    vaultRepo: VaultRepository,
    volumes: List<StorageVolumeInfo>,
    userPrefs: UserPrefs,
    onBack: () -> Unit,
    onOpenPreviewFile: (File) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()
    val accent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal

    var isBusy by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }

    var showImportPicker by remember { mutableStateOf(false) }
    var moveOriginalWhenImporting by remember { mutableStateOf(true) }
    var showExportFolderPicker by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var confirmPermanentDelete by remember { mutableStateOf(false) }

    BackHandler(enabled = selectedIds.isNotEmpty() || searchOpen) {
        if (selectedIds.isNotEmpty()) {
            selectedIds.clear()
        } else if (searchOpen) {
            searchOpen = false
            searchQuery = ""
        }
    }

    val visibleEntries = remember(vaultState.entries, searchQuery) {
        if (searchQuery.isBlank()) vaultState.entries
        else vaultState.entries.filter { it.originalName.contains(searchQuery, ignoreCase = true) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        // Top Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 4.dp)
        ) {
            if (selectedIds.isNotEmpty()) {
                IconButton(onClick = { selectedIds.clear() }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                }
                Text(
                    text = pluralStringResource(R.plurals.selected_count, selectedIds.size, selectedIds.size),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    val all = visibleEntries.map { it.id }
                    if (selectedIds.containsAll(all) && all.isNotEmpty()) selectedIds.clear()
                    else all.forEach { if (it !in selectedIds) selectedIds.add(it) }
                }) {
                    Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.action_select_all))
                }
            } else {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.vault_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = if (vaultState.isUnlocked) {
                        "${vaultState.entries.size} · ${FileTypeClassifier.formatBytes(vaultState.totalPlainBytes, userPrefs.sizeUnitBinary)} · AES-256-GCM"
                    } else {
                        stringResource(R.string.vault_crypto_badge)
                    }
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (vaultState.isUnlocked) {
                    IconButton(onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) searchQuery = ""
                    }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                    }
                    IconButton(onClick = { showImportPicker = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.vault_import_files))
                    }
                    IconButton(onClick = { showChangePinDialog = true }) {
                        Icon(Icons.Filled.Key, contentDescription = stringResource(R.string.vault_change_pin))
                    }
                    IconButton(onClick = {
                        selectedIds.clear()
                        vaultRepo.lock()
                        onNotify(context.getString(R.string.vault_locked_toast))
                    }) {
                        Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.vault_lock_now), tint = accent)
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = ext.border)

        if (!vaultState.isInitialized) {
            VaultSetupCard(
                isBusy = isBusy,
                accent = accent,
                onCreateVault = { pinChars ->
                    isBusy = true
                    scope.launch {
                        vaultRepo.initializeVault(pinChars)
                            .onSuccess { onNotify(context.getString(R.string.vault_created_toast)) }
                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                        isBusy = false
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else if (!vaultState.isUnlocked) {
            VaultUnlockCard(
                isBusy = isBusy,
                accent = accent,
                onUnlock = { pinChars, onWrongPin ->
                    isBusy = true
                    scope.launch {
                        vaultRepo.unlock(pinChars)
                            .onFailure { err ->
                                if (err is VaultWrongSecretException) {
                                    onWrongPin()
                                } else {
                                    onNotify(FileOpErrorMapper.toMessage(context, err))
                                }
                            }
                        isBusy = false
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else {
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

            // Import mode chip bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                FilterChip(
                    selected = moveOriginalWhenImporting,
                    onClick = { moveOriginalWhenImporting = !moveOriginalWhenImporting },
                    leadingIcon = { Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = {
                        Text(
                            stringResource(
                                if (moveOriginalWhenImporting) R.string.vault_import_mode_move
                                else R.string.vault_import_mode_copy
                            )
                        )
                    }
                )
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = { showImportPicker = true },
                    shape = TodFilesRadius.Pill
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.vault_import_files))
                }
            }

            HorizontalDivider(thickness = 1.dp, color = ext.border)

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    isBusy -> CircularProgressIndicator(color = accent, modifier = Modifier.align(Alignment.Center))
                    visibleEntries.isEmpty() -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize().padding(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = ext.mutedText,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(if (searchOpen) R.string.empty_search else R.string.vault_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ext.mutedText,
                            textAlign = TextAlign.Center
                        )
                    }
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(visibleEntries, key = { it.id }) { entry ->
                            val isSelected = entry.id in selectedIds
                            val (iconVec, iconColor) = remember(entry.kind) { kindVisual(entry.kind) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelected) accent.copy(alpha = 0.12f) else Color.Transparent)
                                    .combinedClickable(
                                        onClick = {
                                            if (selectedIds.isNotEmpty()) {
                                                if (isSelected) selectedIds.remove(entry.id) else selectedIds.add(entry.id)
                                            } else {
                                                isBusy = true
                                                scope.launch {
                                                    vaultRepo.decryptToPreviewTemp(entry)
                                                        .onSuccess { tempFile -> onOpenPreviewFile(tempFile) }
                                                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                                                    isBusy = false
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            if (isSelected) selectedIds.remove(entry.id) else selectedIds.add(entry.id)
                                        }
                                    )
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                if (selectedIds.isNotEmpty()) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = {
                                            if (isSelected) selectedIds.remove(entry.id) else selectedIds.add(entry.id)
                                        }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                HyperOsSquircleBadge(
                                    icon = iconVec,
                                    color = iconColor,
                                    contentDescription = null,
                                    size = 42.dp,
                                    solidFill = entry.kind == FileKind.APK
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.originalName,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FileTypeClassifier.formatBytes(entry.plainSizeBytes, userPrefs.sizeUnitBinary)} · ${FileTypeClassifier.formatDate(entry.addedAtMs, userPrefs.dateFormatStyle)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.mutedText,
                                        maxLines = 1
                                    )
                                    if (entry.originalParentPath.isNotBlank()) {
                                        Text(
                                            text = entry.originalParentPath,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.mutedText.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = ext.border)
                        }
                    }
                }
            }

            // Selection Dock
            if (selectedIds.isNotEmpty()) {
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Surface(
                    color = if (ext.isPaperTheme) ext.cardSurface else MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        TextButton(
                            enabled = !isBusy,
                            onClick = {
                                val ids = selectedIds.toSet()
                                selectedIds.clear()
                                isBusy = true
                                scope.launch {
                                    vaultRepo.restoreEntries(ids, overrideDestDir = null, keepCopyInVault = false)
                                        .onSuccess { n -> onNotify(context.getString(R.string.vault_restored_count, n)) }
                                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                                    isBusy = false
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_restore))
                        }
                        TextButton(
                            enabled = !isBusy,
                            onClick = { showExportFolderPicker = true }
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.vault_export_to_folder))
                        }
                        TextButton(
                            enabled = !isBusy,
                            onClick = { confirmPermanentDelete = true }
                        ) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showImportPicker) {
        val defaultLocal = volumes.firstOrNull { it.isPrimary }?.path
            ?: Environment.getExternalStorageDirectory().absolutePath
        UniversalPickerDialog(
            mode = PickerMode.MULTIPLE_FILES,
            title = stringResource(R.string.vault_import_files),
            initialPath = defaultLocal,
            volumes = volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            onDismiss = { showImportPicker = false },
            onConfirmPaths = { paths ->
                showImportPicker = false
                if (paths.isNotEmpty()) {
                    isBusy = true
                    scope.launch {
                        vaultRepo.importFiles(paths.map { File(it) }, moveAndDeleteOriginals = moveOriginalWhenImporting)
                            .onSuccess { n -> onNotify(context.getString(R.string.vault_imported_count, n)) }
                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                        isBusy = false
                    }
                }
            }
        )
    }

    if (showExportFolderPicker) {
        val defaultLocal = volumes.firstOrNull { it.isPrimary }?.path
            ?: Environment.getExternalStorageDirectory().absolutePath
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.vault_export_to_folder),
            initialPath = defaultLocal,
            volumes = volumes,
            bookmarks = userPrefs.bookmarks,
            recentPaths = userPrefs.recentFolderPaths,
            requireWritable = true,
            onDismiss = { showExportFolderPicker = false },
            onConfirmPaths = { chosen ->
                showExportFolderPicker = false
                val dest = chosen.firstOrNull() ?: return@UniversalPickerDialog
                val ids = selectedIds.toSet()
                selectedIds.clear()
                isBusy = true
                scope.launch {
                    vaultRepo.restoreEntries(ids, overrideDestDir = File(dest), keepCopyInVault = true)
                        .onSuccess { n -> onNotify(context.getString(R.string.vault_exported_count, n)) }
                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                    isBusy = false
                }
            }
        )
    }

    if (confirmPermanentDelete) {
        val ids = selectedIds.toSet()
        AlertDialog(
            onDismissRequest = { confirmPermanentDelete = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_delete_permanently)) },
            text = { Text(pluralStringResource(R.plurals.confirm_delete_permanently, ids.size, ids.size)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmPermanentDelete = false
                    selectedIds.clear()
                    isBusy = true
                    scope.launch {
                        vaultRepo.deletePermanentlyFromVault(ids)
                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                        isBusy = false
                    }
                }) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPermanentDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showChangePinDialog) {
        var curPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var errText by remember { mutableStateOf<String?>(null) }
        val minErr = stringResource(R.string.vault_pin_min_error)
        val mismatchErr = stringResource(R.string.vault_pin_mismatch_error)
        val wrongErr = stringResource(R.string.vault_wrong_pin)

        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.vault_change_pin)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = curPin,
                        onValueChange = { curPin = it; errText = null },
                        label = { Text(stringResource(R.string.vault_current_pin_hint)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it; errText = null },
                        label = { Text(stringResource(R.string.vault_new_pin_hint)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it; errText = null },
                        label = { Text(stringResource(R.string.vault_confirm_pin_hint)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errText != null) {
                        Text(errText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        if (newPin.length < 4) {
                            errText = minErr
                            return@TextButton
                        }
                        if (newPin != confirmPin) {
                            errText = mismatchErr
                            return@TextButton
                        }
                        val cChars = curPin.toCharArray()
                        val nChars = newPin.toCharArray()
                        isBusy = true
                        scope.launch {
                            vaultRepo.changeSecret(cChars, nChars)
                                .onSuccess {
                                    curPin = ""
                                    newPin = ""
                                    confirmPin = ""
                                    showChangePinDialog = false
                                    onNotify(context.getString(R.string.vault_pin_changed_toast))
                                }
                                .onFailure { err ->
                                    errText = if (err is VaultWrongSecretException) wrongErr
                                    else FileOpErrorMapper.toMessage(context, err)
                                }
                            isBusy = false
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun VaultSetupCard(
    isBusy: Boolean,
    accent: Color,
    onCreateVault: (CharArray) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var errText by remember { mutableStateOf<String?>(null) }
    val minErr = stringResource(R.string.vault_pin_min_error)
    val mismatchErr = stringResource(R.string.vault_pin_mismatch_error)

    Box(contentAlignment = Alignment.Center, modifier = modifier.padding(24.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .then(
                    if (ext.isPaperTheme) Modifier.paperCardSurface(24.dp, "vault_setup_card")
                    else Modifier.background(MaterialTheme.colorScheme.surface, TodFilesRadius.OneUiCard)
                )
                .padding(24.dp)
        ) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = accent, modifier = Modifier.size(44.dp))
            Text(
                text = stringResource(R.string.vault_setup_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.vault_setup_desc),
                style = MaterialTheme.typography.bodySmall,
                color = ext.mutedText,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = pin,
                onValueChange = { pin = it; errText = null },
                label = { Text(stringResource(R.string.vault_new_pin_hint)) },
                singleLine = true,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = null)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = confirmPin,
                onValueChange = { confirmPin = it; errText = null },
                label = { Text(stringResource(R.string.vault_confirm_pin_hint)) },
                singleLine = true,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            if (errText != null) {
                Text(errText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
            Button(
                enabled = !isBusy && pin.isNotEmpty(),
                onClick = {
                    if (pin.length < 4) {
                        errText = minErr
                        return@Button
                    }
                    if (pin != confirmPin) {
                        errText = mismatchErr
                        return@Button
                    }
                    val chars = pin.toCharArray()
                    pin = ""
                    confirmPin = ""
                    onCreateVault(chars)
                },
                shape = TodFilesRadius.Pill,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.vault_create_btn))
                }
            }
        }
    }
}

@Composable
private fun VaultUnlockCard(
    isBusy: Boolean,
    accent: Color,
    onUnlock: (CharArray, onWrongPin: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var pin by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var wrongPinError by remember { mutableStateOf(false) }

    Box(contentAlignment = Alignment.Center, modifier = modifier.padding(24.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .then(
                    if (ext.isPaperTheme) Modifier.paperCardSurface(24.dp, "vault_unlock_card")
                    else Modifier.background(MaterialTheme.colorScheme.surface, TodFilesRadius.OneUiCard)
                )
                .padding(24.dp)
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = accent, modifier = Modifier.size(44.dp))
            Text(
                text = stringResource(R.string.vault_unlock_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.vault_crypto_badge),
                style = MaterialTheme.typography.bodySmall,
                color = ext.mutedText,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = pin,
                onValueChange = { pin = it; wrongPinError = false },
                label = { Text(stringResource(R.string.vault_enter_pin_hint)) },
                singleLine = true,
                isError = wrongPinError,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = null)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (wrongPinError) {
                Text(
                    text = stringResource(R.string.vault_wrong_pin),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Button(
                enabled = !isBusy && pin.isNotEmpty(),
                onClick = {
                    val chars = pin.toCharArray()
                    pin = ""
                    onUnlock(chars) { wrongPinError = true }
                },
                shape = TodFilesRadius.Pill,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.vault_unlock_btn))
                }
            }
        }
    }
}
