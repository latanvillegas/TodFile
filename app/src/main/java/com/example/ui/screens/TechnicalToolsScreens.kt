package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.BinaryDiffOffset
import com.example.core.fs.DiffLineKind
import com.example.core.fs.FileComparisonReport
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.FolderDiffEntry
import com.example.core.fs.FolderDiffStatus
import com.example.core.fs.HexViewerHelper
import com.example.core.fs.HexWindow
import com.example.core.fs.StorageVolumeInfo
import com.example.data.FileOpErrorMapper
import com.example.data.TechnicalToolsRepository
import com.example.ui.components.PickerMode
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

// =============================================================================
// P3 — Read-Only Paged Hex Viewer Screen
// =============================================================================

@Composable
fun HexViewerScreen(
    sourcePath: String,
    techTools: TechnicalToolsRepository,
    onNotify: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    defaultBytesPerRow: Int = 16
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()
    val displayName = remember(sourcePath) {
        if (sourcePath.startsWith("content://")) sourcePath.substringAfterLast('/')
        else File(sourcePath).name
    }

    var offset by remember(sourcePath) { mutableLongStateOf(0L) }
    var bytesPerRow by remember { mutableIntStateOf(if (defaultBytesPerRow == 8 || defaultBytesPerRow == 32) defaultBytesPerRow else 16) }
    var window by remember(sourcePath) { mutableStateOf<HexWindow?>(null) }
    var isLoading by remember(sourcePath) { mutableStateOf(true) }
    var errorMsg by remember(sourcePath) { mutableStateOf<String?>(null) }
    var showJumpBar by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchInput by remember { mutableStateOf("") }
    var searchAsHex by remember { mutableStateOf(true) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    var matchOffsets by remember(sourcePath) { mutableStateOf<List<Long>>(emptyList()) }
    var activeMatchIdx by remember(sourcePath) { mutableIntStateOf(-1) }
    var selStartOff by remember(sourcePath, offset) { mutableStateOf<Long?>(null) }
    var selEndOff by remember(sourcePath, offset) { mutableStateOf<Long?>(null) }

    val pageSize = TechnicalToolsRepository.HEX_WINDOW_BYTES
    val pageCache = remember(sourcePath) {
        object : LinkedHashMap<Long, HexWindow>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, HexWindow>?): Boolean = size > 4
        }
    }

    DisposableEffect(sourcePath) {
        val key = if (!sourcePath.startsWith("content://")) ActiveFileTracker.acquire(sourcePath) else null
        onDispose {
            searchJob?.cancel()
            pageCache.clear()
            if (key != null) ActiveFileTracker.release(key)
        }
    }

    LaunchedEffect(sourcePath, offset) {
        val cached = pageCache[offset]
        if (cached != null) {
            window = cached
            isLoading = false
            errorMsg = null
            return@LaunchedEffect
        }
        isLoading = true
        errorMsg = null
        techTools.readHexWindow(sourcePath, offset, pageSize)
            .onSuccess {
                pageCache[offset] = it
                window = it
            }
            .onFailure { errorMsg = FileOpErrorMapper.toMessage(context, it) }
        isLoading = false
    }

    val copiedMsg = stringResource(R.string.checksum_copied)
    val notFoundMsg = stringResource(R.string.hex_search_not_found)
    val invalidPatternMsg = stringResource(R.string.hex_invalid_pattern)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sizeLabel = window?.let { FileTypeClassifier.formatBytes(it.totalBytes) } ?: "…"
                Text("HEX · $sizeLabel · ${bytesPerRow}B", style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
            }
            TextButton(
                onClick = {
                    bytesPerRow = when (bytesPerRow) {
                        8 -> 16
                        16 -> 32
                        else -> 8
                    }
                }
            ) {
                Text("${bytesPerRow}B")
            }
            IconButton(onClick = { showSearchBar = !showSearchBar; showJumpBar = false }) {
                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.editor_find))
            }
            TextButton(onClick = { showJumpBar = !showJumpBar; showSearchBar = false }) {
                Text("0x")
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        window?.notice?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = TodFilesColors.FolderAmber,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            )
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        if (showJumpBar) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                OutlinedTextField(
                    value = jumpInput,
                    onValueChange = { jumpInput = it },
                    placeholder = { Text(stringResource(R.string.hex_jump_hint)) },
                    singleLine = true,
                    shape = TodFilesRadius.Pill,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val parsed = HexViewerHelper.parseOffsetInput(jumpInput)
                        val maxOff = (window?.totalBytes ?: 0L).let { if (it > 0L) it - 1L else 0L }
                        if (parsed != null) offset = parsed.coerceIn(0L, maxOff)
                    },
                    shape = TodFilesRadius.Pill
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        if (showSearchBar) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = searchAsHex, onClick = { searchAsHex = true }, label = { Text("HEX") })
                    FilterChip(selected = !searchAsHex, onClick = { searchAsHex = false }, label = { Text("ASCII") })
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchInput,
                        onValueChange = { searchInput = it },
                        placeholder = { Text(if (searchAsHex) "DE AD BE EF" else "ASCII") },
                        singleLine = true,
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSearching) {
                        OutlinedButton(onClick = { searchJob?.cancel(); isSearching = false }, shape = TodFilesRadius.Pill) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    } else {
                        Button(
                            onClick = {
                                val needle = if (searchAsHex) {
                                    HexViewerHelper.parseHexPattern(searchInput)
                                } else {
                                    searchInput.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.ISO_8859_1)
                                }
                                if (needle == null) {
                                    onNotify(invalidPatternMsg)
                                    return@Button
                                }
                                searchJob?.cancel()
                                isSearching = true
                                val start = (offset + 1L).coerceAtMost((window?.totalBytes ?: 0L))
                                searchJob = scope.launch {
                                    techTools.searchBytesInFile(sourcePath, needle, start)
                                        .onSuccess { found ->
                                            if (found != null) {
                                                val updated = (matchOffsets + found).distinct().takeLast(64)
                                                matchOffsets = updated
                                                activeMatchIdx = updated.indexOf(found)
                                                offset = (found / bytesPerRow) * bytesPerRow
                                            } else {
                                                onNotify(notFoundMsg)
                                            }
                                        }
                                        .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                                    isSearching = false
                                }
                            },
                            shape = TodFilesRadius.Pill
                        ) {
                            Text(stringResource(R.string.editor_find))
                        }
                    }
                }
                if (matchOffsets.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        TextButton(
                            enabled = activeMatchIdx > 0,
                            onClick = {
                                val nextIdx = (activeMatchIdx - 1).coerceAtLeast(0)
                                activeMatchIdx = nextIdx
                                offset = (matchOffsets[nextIdx] / bytesPerRow) * bytesPerRow
                            }
                        ) {
                            Text(stringResource(R.string.cd_previous))
                        }
                        Text(
                            text = "${activeMatchIdx + 1}/${matchOffsets.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ext.mutedText
                        )
                        TextButton(
                            enabled = activeMatchIdx < matchOffsets.lastIndex,
                            onClick = {
                                val nextIdx = (activeMatchIdx + 1).coerceAtMost(matchOffsets.lastIndex)
                                activeMatchIdx = nextIdx
                                offset = (matchOffsets[nextIdx] / bytesPerRow) * bytesPerRow
                            }
                        ) {
                            Text(stringResource(R.string.cd_next))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                errorMsg != null -> Text(errorMsg!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                window == null || window!!.bytes.isEmpty() -> Text(stringResource(R.string.archive_empty), color = ext.mutedText, modifier = Modifier.align(Alignment.Center))
                else -> {
                    val rows = remember(window, bytesPerRow) { HexViewerHelper.formatRows(window!!, bytesPerRow) }
                    val rStart = selStartOff
                    val rEnd = selEndOff ?: rStart
                    val minSel = if (rStart != null && rEnd != null) minOf(rStart, rEnd) else null
                    val maxSel = if (rStart != null && rEnd != null) maxOf(rStart, rEnd) else null
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (minSel != null && maxSel != null) {
                            val selectedRows = rows.filter { it.offset in minSel..maxSel }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(TodFilesColors.SettingsTeal.copy(alpha = 0.12f))
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.hex_rows_selected, selectedRows.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    copyToClipboard(context, "hex_range", selectedRows.joinToString("\n") { it.hexText })
                                    onNotify(copiedMsg)
                                }) {
                                    Text(stringResource(R.string.hex_copy_hex))
                                }
                                TextButton(onClick = {
                                    copyToClipboard(context, "ascii_range", selectedRows.joinToString("\n") { it.asciiText })
                                    onNotify(copiedMsg)
                                }) {
                                    Text(stringResource(R.string.hex_copy_ascii))
                                }
                                TextButton(onClick = { selStartOff = null; selEndOff = null }) {
                                    Text(stringResource(R.string.action_clear))
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = ext.border)
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            items(rows, key = { it.offset }) { row ->
                                val isSel = minSel != null && maxSel != null && row.offset in minSel..maxSel
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .background(if (isSel) TodFilesColors.SettingsTeal.copy(alpha = 0.18f) else Color.Transparent)
                                        .clickable {
                                            when {
                                                selStartOff == null -> selStartOff = row.offset
                                                selEndOff == null && selStartOff != row.offset -> selEndOff = row.offset
                                                else -> {
                                                    selStartOff = null
                                                    selEndOff = null
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = row.offsetLabel,
                                        fontFamily = JetBrainsMono,
                                        fontSize = 11.5.sp,
                                        color = TodFilesColors.SettingsTeal
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = row.hexText,
                                        fontFamily = JetBrainsMono,
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        text = row.asciiText,
                                        fontFamily = JetBrainsMono,
                                        fontSize = 11.5.sp,
                                        color = ext.mutedText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom paging bar with Start / Prev / Offset / Next / End
        val win = window
        if (win != null && win.isSeekable) {
            HorizontalDivider(thickness = 1.dp, color = ext.border)
            val lastPageOffset = if (win.totalBytes > pageSize) {
                ((win.totalBytes - 1L) / pageSize) * pageSize
            } else 0L
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = offset > 0L, onClick = { offset = 0L }) {
                        Icon(Icons.Filled.FirstPage, contentDescription = stringResource(R.string.hex_jump_start))
                    }
                    IconButton(
                        enabled = offset > 0L,
                        onClick = { offset = (offset - pageSize).coerceAtLeast(0L) }
                    ) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(R.string.cd_previous))
                    }
                }
                Text(
                    text = String.format(Locale.ROOT, "0x%08X / 0x%08X", offset, win.totalBytes),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = ext.mutedText
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        enabled = offset + pageSize < win.totalBytes,
                        onClick = { offset = (offset + pageSize).coerceAtMost((win.totalBytes - 1L).coerceAtLeast(0L)) }
                    ) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(R.string.cd_next))
                    }
                    IconButton(
                        enabled = offset < lastPageOffset,
                        onClick = { offset = lastPageOffset }
                    ) {
                        Icon(Icons.Filled.LastPage, contentDescription = stringResource(R.string.hex_jump_end))
                    }
                }
            }
        }
    }
}

// =============================================================================
// P5 — Read-Only File & Folder Comparison Screen
// =============================================================================

@Composable
fun CompareScreen(
    leftPath: String,
    initialRightPath: String?,
    techTools: TechnicalToolsRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList()
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()
    val leftFile = remember(leftPath) { File(leftPath) }

    var rightInput by remember(initialRightPath) { mutableStateOf(initialRightPath.orEmpty()) }
    var isRunning by remember { mutableStateOf(false) }
    var compareJob by remember { mutableStateOf<Job?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var fileReport by remember { mutableStateOf<FileComparisonReport?>(null) }
    var extraBinaryDiffs by remember { mutableStateOf<List<BinaryDiffOffset>>(emptyList()) }
    var hasMoreBinaryDiffs by remember { mutableStateOf(false) }
    var isLoadingMoreDiffs by remember { mutableStateOf(false) }
    var folderEntries by remember { mutableStateOf<List<FolderDiffEntry>>(emptyList()) }
    var folderFilter by remember { mutableStateOf<FolderDiffStatus?>(null) }
    var showTargetPicker by remember { mutableStateOf(false) }

    if (showTargetPicker) {
        UniversalPickerDialog(
            mode = if (leftFile.isDirectory) PickerMode.FOLDER else PickerMode.SINGLE_FILE,
            title = stringResource(R.string.compare_target_hint),
            initialPath = leftFile.parentFile?.absolutePath ?: leftFile.absolutePath,
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            onDismiss = { showTargetPicker = false },
            onConfirmPaths = { chosen ->
                chosen.firstOrNull()?.let { rightInput = it }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { compareJob?.cancel() }
    }

    fun startCompare() {
        val rightFile = File(rightInput.trim())
        if (!rightFile.exists()) {
            errorMsg = resources.getString(R.string.err_not_found)
            return
        }
        compareJob?.cancel()
        errorMsg = null
        fileReport = null
        extraBinaryDiffs = emptyList()
        hasMoreBinaryDiffs = false
        folderEntries = emptyList()
        isRunning = true
        compareJob = scope.launch {
            if (leftFile.isDirectory && rightFile.isDirectory) {
                techTools.compareFolders(leftFile, rightFile) { partial, _ ->
                    folderEntries = partial
                }.onFailure {
                    errorMsg = FileOpErrorMapper.toMessage(context, it)
                }
            } else if (leftFile.isFile && rightFile.isFile) {
                techTools.compareFiles(leftFile, rightFile)
                    .onSuccess {
                        fileReport = it
                        hasMoreBinaryDiffs = !it.isTextComparison && it.diffTruncated
                    }
                    .onFailure { errorMsg = FileOpErrorMapper.toMessage(context, it) }
            } else {
                errorMsg = resources.getString(R.string.compare_type_mismatch)
            }
            isRunning = false
        }
    }

    LaunchedEffect(leftPath, initialRightPath) {
        if (!initialRightPath.isNullOrBlank()) {
            startCompare()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Icon(Icons.Filled.CompareArrows, contentDescription = null, tint = TodFilesColors.SettingsTeal, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.compare_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.compare_readonly_note), style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                text = "A: ${leftFile.absolutePath}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = ext.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = rightInput,
                    onValueChange = { rightInput = it },
                    label = { Text(stringResource(R.string.compare_target_hint)) },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { showTargetPicker = true }, shape = TodFilesRadius.Pill) {
                    Text(stringResource(R.string.picker_browse_button))
                }
                if (isRunning) {
                    OutlinedButton(onClick = { compareJob?.cancel(); isRunning = false }, shape = TodFilesRadius.Pill) {
                        Text(stringResource(R.string.action_cancel))
                    }
                } else {
                    Button(
                        enabled = rightInput.isNotBlank(),
                        onClick = { startCompare() },
                        shape = TodFilesRadius.Pill
                    ) {
                        Text(stringResource(R.string.compare_run))
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        errorMsg?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(14.dp))
        }

        if (isRunning && fileReport == null && folderEntries.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (fileReport != null) {
            val report = fileReport!!
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, ext.border, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = if (report.areIdentical) stringResource(R.string.compare_identical)
                            else stringResource(R.string.compare_different),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (report.areIdentical) TodFilesColors.ApkGreen else TodFilesColors.FolderAmber
                        )
                        Text(
                            text = "A: ${FileTypeClassifier.formatBytes(report.leftSize)} · SHA-256 ${report.leftSha256.take(16)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ext.mutedText
                        )
                        Text(
                            text = "B: ${FileTypeClassifier.formatBytes(report.rightSize)} · SHA-256 ${report.rightSha256.take(16)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ext.mutedText
                        )
                    }
                }
                if (report.isTextComparison && report.textDiff.isNotEmpty()) {
                    items(report.textDiff) { line ->
                        val bg = when (line.kind) {
                            DiffLineKind.ADDED -> TodFilesColors.ApkGreen.copy(alpha = 0.14f)
                            DiffLineKind.REMOVED -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                            DiffLineKind.EQUAL -> Color.Transparent
                        }
                        val prefix = when (line.kind) {
                            DiffLineKind.ADDED -> "+"
                            DiffLineKind.REMOVED -> "-"
                            DiffLineKind.EQUAL -> " "
                        }
                        Text(
                            text = "$prefix ${line.content}",
                            fontFamily = JetBrainsMono,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                } else if (report.binaryDiffs.isNotEmpty() || extraBinaryDiffs.isNotEmpty()) {
                    val allDiffs = report.binaryDiffs + extraBinaryDiffs
                    items(allDiffs, key = { it.offset }) { d ->
                        val lHex = d.leftByte?.let { String.format(Locale.ROOT, "%02X", it) } ?: "--"
                        val rHex = d.rightByte?.let { String.format(Locale.ROOT, "%02X", it) } ?: "--"
                        Text(
                            text = String.format(Locale.ROOT, "0x%08X   A:%s   B:%s", d.offset, lHex, rHex),
                            fontFamily = JetBrainsMono,
                            fontSize = 12.sp,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (hasMoreBinaryDiffs) {
                        item {
                            OutlinedButton(
                                enabled = !isLoadingMoreDiffs,
                                onClick = {
                                    val lastOff = allDiffs.lastOrNull()?.offset ?: 0L
                                    isLoadingMoreDiffs = true
                                    scope.launch {
                                        techTools.compareBinaryDiffChunk(leftFile, File(report.rightPath), lastOff + 1L)
                                            .onSuccess { (chunk, more) ->
                                                extraBinaryDiffs = extraBinaryDiffs + chunk
                                                hasMoreBinaryDiffs = more
                                            }
                                            .onFailure { errorMsg = FileOpErrorMapper.toMessage(context, it) }
                                        isLoadingMoreDiffs = false
                                    }
                                },
                                shape = TodFilesRadius.Pill,
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                            ) {
                                Text(
                                    if (isLoadingMoreDiffs) stringResource(R.string.compare_loading_more)
                                    else stringResource(R.string.compare_load_more_diffs)
                                )
                            }
                        }
                    }
                }
                if (report.diffTruncated && !hasMoreBinaryDiffs && extraBinaryDiffs.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.compare_truncated),
                            style = MaterialTheme.typography.labelSmall,
                            color = TodFilesColors.FolderAmber,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        } else if (folderEntries.isNotEmpty()) {
            var pendingSyncLeftToRight by remember { mutableStateOf<Boolean?>(null) }
            var syncNotice by remember { mutableStateOf<String?>(null) }
            val syncAtoBCount = remember(folderEntries) {
                folderEntries.count { !it.isDirectory && (it.status == FolderDiffStatus.LEFT_ONLY || it.status == FolderDiffStatus.MODIFIED) }
            }
            val syncBtoACount = remember(folderEntries) {
                folderEntries.count { !it.isDirectory && (it.status == FolderDiffStatus.RIGHT_ONLY || it.status == FolderDiffStatus.MODIFIED) }
            }
            val filtered = remember(folderEntries, folderFilter) {
                if (folderFilter == null) folderEntries else folderEntries.filter { it.status == folderFilter }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                FilterChip(selected = folderFilter == null, onClick = { folderFilter = null }, label = { Text("${stringResource(R.string.apps_tab_all)} (${folderEntries.size})") })
                listOf(
                    FolderDiffStatus.MODIFIED to "≠",
                    FolderDiffStatus.LEFT_ONLY to "A",
                    FolderDiffStatus.RIGHT_ONLY to "B",
                    FolderDiffStatus.EQUAL to "=",
                    FolderDiffStatus.TYPE_CONFLICT to "!"
                ).forEach { (st, sym) ->
                    val count = folderEntries.count { it.status == st }
                    if (count > 0) {
                        FilterChip(selected = folderFilter == st, onClick = { folderFilter = st }, label = { Text("$sym ($count)") })
                    }
                }
            }
            if (syncAtoBCount > 0 || syncBtoACount > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    OutlinedButton(
                        enabled = !isRunning && syncAtoBCount > 0,
                        onClick = { pendingSyncLeftToRight = true },
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.compare_sync_a_to_b, syncAtoBCount), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        enabled = !isRunning && syncBtoACount > 0,
                        onClick = { pendingSyncLeftToRight = false },
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.compare_sync_b_to_a, syncBtoACount), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            syncNotice?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = TodFilesColors.SuccessGreen, modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp))
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(filtered, key = { it.relativePath }) { entry ->
                    val statusColor = when (entry.status) {
                        FolderDiffStatus.EQUAL -> ext.mutedText
                        FolderDiffStatus.MODIFIED -> TodFilesColors.FolderAmber
                        FolderDiffStatus.LEFT_ONLY -> TodFilesColors.SettingsTeal
                        FolderDiffStatus.RIGHT_ONLY -> TodFilesColors.CategoryImages
                        FolderDiffStatus.TYPE_CONFLICT -> MaterialTheme.colorScheme.error
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = when (entry.status) {
                                FolderDiffStatus.EQUAL -> "="
                                FolderDiffStatus.MODIFIED -> "≠"
                                FolderDiffStatus.LEFT_ONLY -> "A"
                                FolderDiffStatus.RIGHT_ONLY -> "B"
                                FolderDiffStatus.TYPE_CONFLICT -> "!"
                            },
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            modifier = Modifier.width(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.relativePath, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!entry.isDirectory) {
                                val ls = entry.leftSize?.let { FileTypeClassifier.formatBytes(it) } ?: "—"
                                val rs = entry.rightSize?.let { FileTypeClassifier.formatBytes(it) } ?: "—"
                                Text("A: $ls  ·  B: $rs", style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                            }
                        }
                    }
                }
            }

            pendingSyncLeftToRight?.let { leftToRight ->
                val count = if (leftToRight) syncAtoBCount else syncBtoACount
                val dirLabel = if (leftToRight) "A → B" else "B → A"
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { pendingSyncLeftToRight = null },
                    shape = TodFilesRadius.OneUiCard,
                    title = { Text(stringResource(R.string.compare_sync_confirm_title, dirLabel)) },
                    text = { Text(stringResource(R.string.compare_sync_confirm_body, count, dirLabel)) },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            pendingSyncLeftToRight = null
                            val rightFile = File(rightInput.trim())
                            isRunning = true
                            errorMsg = null
                            syncNotice = null
                            compareJob = scope.launch {
                                techTools.syncFoldersOneWay(leftFile, rightFile, folderEntries, leftToRight)
                                    .onSuccess { n ->
                                        syncNotice = resources.getString(R.string.compare_sync_done, n)
                                        techTools.compareFolders(leftFile, rightFile) { partial, _ ->
                                            folderEntries = partial
                                        }
                                    }
                                    .onFailure { errorMsg = FileOpErrorMapper.toMessage(context, it) }
                                isRunning = false
                            }
                        }) {
                            Text(stringResource(R.string.action_ok))
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { pendingSyncLeftToRight = null }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                )
            }
        }
    }
}
