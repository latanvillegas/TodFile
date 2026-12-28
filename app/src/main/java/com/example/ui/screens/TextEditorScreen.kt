package com.example.ui.screens

import android.content.Intent
import android.graphics.Paint as AndroidPaint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.BoundedUndoStack
import com.example.core.fs.FileSnapshot
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.LineEnding
import com.example.core.fs.MarkdownDocumentParser
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.SyntaxLanguage
import com.example.core.fs.SyntaxTokenKind
import com.example.core.fs.TextCodecHelper
import com.example.core.fs.TextDocumentLoadResult
import com.example.core.fs.TextEncodingOption
import com.example.data.ExternalModificationException
import com.example.data.FileOpErrorMapper
import com.example.data.LargeTextChunk
import com.example.data.SparseLineEntry
import com.example.ui.components.PickerMode
import com.example.ui.components.StructuredDocumentView
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.paperSurface
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun TextEditorScreen(
    path: String,
    onRead: suspend (File) -> Result<String>,
    onSave: suspend (File, String) -> Result<Unit>,
    onNotify: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLoadDocument: (suspend (File, TextEncodingOption?) -> Result<TextDocumentLoadResult>)? = null,
    onSaveDocument: (suspend (File, String, TextEncodingOption, LineEnding, FileSnapshot?, Boolean) -> Result<FileSnapshot>)? = null,
    onOpenHexViewer: ((String) -> Unit)? = null,
    onReadTextChunk: (suspend (File, Long, Int, TextEncodingOption?, Long?) -> Result<LargeTextChunk>)? = null,
    onBuildSparseIndex: (suspend (File) -> Result<List<SparseLineEntry>>)? = null,
    onSearchLargeText: (suspend (File, String, Long, TextEncodingOption) -> Result<Long?>)? = null,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList()
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val file = remember(path) { File(path) }
    val scope = rememberCoroutineScope()
    val undoStack = remember(path) { BoundedUndoStack(maxSteps = 50) }
    val syntaxLanguage = remember(path) { TextCodecHelper.detectLanguage(file.name) }
    val vScroll = rememberScrollState()

    var original by remember(path) { mutableStateOf("") }
    var text by remember(path) { mutableStateOf("") }
    var encoding by remember(path) { mutableStateOf(TextEncodingOption.UTF_8) }
    var lineEnding by remember(path) { mutableStateOf(LineEnding.LF) }
    var snapshot by remember(path) { mutableStateOf<FileSnapshot?>(null) }
    var isReadOnly by remember(path) { mutableStateOf(false) }
    var isBinary by remember(path) { mutableStateOf(false) }
    var isTruncated by remember(path) { mutableStateOf(false) }
    var totalFileBytes by remember(path) { mutableLongStateOf(0L) }
    var isLoading by remember(path) { mutableStateOf(true) }
    var loadError by remember(path) { mutableStateOf<String?>(null) }

    // P3 large text streaming state
    var chunkOffset by remember(path) { mutableLongStateOf(0L) }
    var chunkNextOffset by remember(path) { mutableLongStateOf(0L) }
    var chunkPrevOffset by remember(path) { mutableLongStateOf(0L) }
    var chunkLineStart by remember(path) { mutableStateOf<Long?>(1L) }
    var sparseIndex by remember(path) { mutableStateOf<List<SparseLineEntry>>(emptyList()) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var largeSearchJob by remember { mutableStateOf<Job?>(null) }
    var isSearchingLarge by remember { mutableStateOf(false) }
    var lastSearchOffset by remember(path) { mutableLongStateOf(-1L) }
    var showSaveAsPicker by remember { mutableStateOf(false) }

    var showLineNumbers by remember { mutableStateOf(true) }
    var wordWrap by remember { mutableStateOf(true) }
    var fontSizeSp by remember { mutableIntStateOf(13) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var findCaseSensitive by remember { mutableStateOf(false) }
    var findUseRegex by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showEncodingDialog by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showGoToLineDialog by remember { mutableStateOf(false) }
    var showExternalModWarning by remember { mutableStateOf(false) }
    var saveAsPath by remember(path) { mutableStateOf(file.absolutePath) }
    var goToLineInput by remember { mutableStateOf("") }

    val isMarkdownFile = syntaxLanguage == SyntaxLanguage.MARKDOWN
    var markdownPreviewMode by rememberSaveable(path) { mutableStateOf(isMarkdownFile) }
    var editorLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    val monoTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()
            ?: android.graphics.Typeface.MONOSPACE
    }

    val isDirty = text != original && !isReadOnly

    DisposableEffect(path) {
        val key = ActiveFileTracker.acquire(path)
        onDispose {
            largeSearchJob?.cancel()
            ActiveFileTracker.release(key)
        }
    }

    BackHandler(enabled = isDirty) {
        confirmDiscard = true
    }

    fun loadChunkAt(targetOffset: Long, forced: TextEncodingOption? = encoding) {
        val reader = onReadTextChunk ?: return
        scope.launch {
            isLoading = true
            loadError = null
            val knownLine = sparseIndex.firstOrNull { it.byteOffset == targetOffset }?.lineNumber
            reader(file, targetOffset, 64 * 1024, forced, knownLine)
                .onSuccess { chunk ->
                    original = chunk.text
                    text = chunk.text
                    encoding = chunk.encoding
                    totalFileBytes = chunk.totalBytes
                    chunkOffset = chunk.byteOffset
                    chunkNextOffset = chunk.nextByteOffset
                    chunkPrevOffset = chunk.prevByteOffset
                    chunkLineStart = chunk.lineNumberStart
                    isTruncated = chunk.totalBytes > 64 * 1024L
                    isReadOnly = true
                    undoStack.clear()
                    vScroll.scrollTo(0)
                }
                .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
            isLoading = false
        }
    }

    fun reload(forced: TextEncodingOption? = null) {
        scope.launch {
            isLoading = true
            loadError = null
            if (onLoadDocument != null) {
                onLoadDocument(file, forced)
                    .onSuccess { doc ->
                        original = doc.text
                        text = doc.text
                        encoding = doc.encoding
                        lineEnding = doc.lineEnding
                        isBinary = doc.isBinary
                        isReadOnly = doc.isReadOnly
                        isTruncated = doc.isTruncated
                        totalFileBytes = doc.totalBytes
                        snapshot = doc.snapshot
                        chunkOffset = 0L
                        chunkNextOffset = doc.totalBytes
                        chunkPrevOffset = 0L
                        chunkLineStart = 1L
                        undoStack.clear()
                        if (doc.isTruncated && !doc.isBinary && onReadTextChunk != null) {
                            isLoading = false
                            loadChunkAt(0L, forced ?: doc.encoding)
                            if (sparseIndex.isEmpty() && onBuildSparseIndex != null) {
                                scope.launch {
                                    onBuildSparseIndex(file).onSuccess { sparseIndex = it }
                                }
                            }
                            return@launch
                        }
                    }
                    .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
            } else {
                onRead(file)
                    .onSuccess {
                        original = it
                        text = it
                        totalFileBytes = utf8ByteLength(it)
                        snapshot = FileSnapshot(file.lastModified(), file.length())
                        undoStack.clear()
                    }
                    .onFailure { loadError = FileOpErrorMapper.toMessage(context, it) }
            }
            isLoading = false
        }
    }

    LaunchedEffect(path) { reload() }

    val savedMessage = stringResource(R.string.editor_saved)
    val saveAction: (File, Boolean) -> Unit = { targetFile, force ->
        scope.launch {
            if (onSaveDocument != null) {
                onSaveDocument(targetFile, text, encoding, lineEnding, if (targetFile == file) snapshot else null, force)
                    .onSuccess { nextSnap ->
                        if (targetFile == file) {
                            original = text
                            snapshot = nextSnap
                        }
                        onNotify(savedMessage)
                    }
                    .onFailure { err ->
                        if (err is ExternalModificationException) {
                            showExternalModWarning = true
                        } else {
                            onNotify(FileOpErrorMapper.toMessage(context, err))
                        }
                    }
            } else {
                onSave(targetFile, text)
                    .onSuccess { original = text; onNotify(savedMessage) }
                    .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
            }
        }
    }

    val isDark = ext.isAmoledDark
    val syntaxTransform = remember(syntaxLanguage, isDark, text.length > 60_000) {
        if (syntaxLanguage == SyntaxLanguage.PLAIN || text.length > 60_000) {
            VisualTransformation.None
        } else {
            val kwColor = if (isDark) Color(0xFF7FD7FF) else Color(0xFF005FB8)
            val strColor = if (isDark) Color(0xFFA3E6A1) else Color(0xFF217A3C)
            val cmtColor = if (isDark) Color(0xFF7E8B99) else Color(0xFF6A737D)
            val numColor = if (isDark) Color(0xFFFFC66D) else Color(0xFFB35E00)
            val annColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF6F42C1)
            VisualTransformation { input ->
                val raw = input.text
                val tokens = TextCodecHelper.tokenize(raw, syntaxLanguage)
                val annotated = AnnotatedString.Builder(raw).apply {
                    tokens.forEach { t ->
                        val color = when (t.kind) {
                            SyntaxTokenKind.KEYWORD -> kwColor
                            SyntaxTokenKind.STRING -> strColor
                            SyntaxTokenKind.COMMENT -> cmtColor
                            SyntaxTokenKind.NUMBER -> numColor
                            SyntaxTokenKind.ANNOTATION -> annColor
                        }
                        if (t.start >= 0 && t.end <= raw.length && t.start < t.end) {
                            addStyle(SpanStyle(color = color), t.start, t.end)
                        }
                    }
                }.toAnnotatedString()
                TransformedText(annotated, OffsetMapping.Identity)
            }
        }
    }

    val canPreviewMarkdown = isMarkdownFile && !isBinary && !isTruncated
    val activeMarkdownPreview = canPreviewMarkdown && markdownPreviewMode

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .paperSurface()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = { if (isDirty) confirmDiscard = true else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name + if (isDirty) " •" else "",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    if (activeMarkdownPreview) {
                        append(stringResource(R.string.md_mode_reader)).append(" · ")
                    }
                    append(encoding.label).append(" · ").append(lineEnding.label).append(" · ")
                    append(FileTypeClassifier.formatBytes(if (totalFileBytes > 0L) totalFileBytes else utf8ByteLength(text)))
                    if (isReadOnly) append(" · ").append("RO")
                }
                Text(meta, style = MaterialTheme.typography.labelSmall, color = ext.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (canPreviewMarkdown) {
                IconButton(onClick = { markdownPreviewMode = !markdownPreviewMode }) {
                    Icon(
                        imageVector = if (activeMarkdownPreview) Icons.Filled.Edit else Icons.Filled.Visibility,
                        contentDescription = stringResource(
                            if (activeMarkdownPreview) R.string.md_switch_to_edit else R.string.md_switch_to_reader
                        ),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (!activeMarkdownPreview) {
                IconButton(
                    enabled = !isReadOnly && undoStack.canUndo(),
                    onClick = { undoStack.undo(text)?.let { text = it } }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.editor_undo))
                }
                IconButton(
                    enabled = !isReadOnly && undoStack.canRedo(),
                    onClick = { undoStack.redo(text)?.let { text = it } }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.editor_redo))
                }
            }
            IconButton(onClick = { saveAction(file, false) }, enabled = isDirty) {
                Icon(
                    Icons.Filled.Save,
                    contentDescription = stringResource(R.string.action_save),
                    tint = if (isDirty) MaterialTheme.colorScheme.primary else ext.mutedText
                )
            }
            Box {
                IconButton(onClick = { showOverflow = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
                }
                DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                    if (canPreviewMarkdown) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (activeMarkdownPreview) R.string.md_switch_to_edit else R.string.md_switch_to_reader
                                    )
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (activeMarkdownPreview) Icons.Filled.Edit else Icons.Filled.Visibility,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showOverflow = false
                                markdownPreviewMode = !markdownPreviewMode
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_find_replace)) },
                        leadingIcon = { Icon(Icons.Filled.FindReplace, contentDescription = null) },
                        onClick = { showOverflow = false; showFind = !showFind }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_encoding_eol)) },
                        onClick = { showOverflow = false; showEncodingDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_goto_line)) },
                        onClick = { showOverflow = false; showGoToLineDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_line_numbers)) },
                        leadingIcon = { Icon(Icons.Filled.FormatListNumbered, contentDescription = null) },
                        onClick = { showOverflow = false; showLineNumbers = !showLineNumbers }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_word_wrap)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.WrapText, contentDescription = null) },
                        onClick = { showOverflow = false; wordWrap = !wordWrap }
                    )
                    DropdownMenuItem(
                        text = { Text("${stringResource(R.string.editor_font_size)}: ${fontSizeSp}sp (+)") },
                        onClick = { fontSizeSp = (fontSizeSp + 2).coerceAtMost(24) }
                    )
                    DropdownMenuItem(
                        text = { Text("${stringResource(R.string.editor_font_size)}: ${fontSizeSp}sp (-)") },
                        onClick = { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(10) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_save_as)) },
                        enabled = !isBinary,
                        onClick = { showOverflow = false; showSaveAsDialog = true }
                    )
                    if (onOpenHexViewer != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_hex)) },
                            onClick = { showOverflow = false; onOpenHexViewer(path) }
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ext.border)

        if (isBinary || isTruncated) {
            val copiedMsg = stringResource(R.string.checksum_copied)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isBinary) stringResource(R.string.editor_binary_warning)
                        else String.format(
                            Locale.ROOT,
                            "%s · 0x%X–0x%X / %s",
                            stringResource(R.string.editor_large_readonly),
                            chunkOffset,
                            chunkNextOffset,
                            FileTypeClassifier.formatBytes(totalFileBytes)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = TodFilesColors.FolderAmber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isBinary) {
                        TextButton(onClick = {
                            copyToClipboard(context, file.name, text)
                            onNotify(copiedMsg)
                        }) {
                            Text(stringResource(R.string.action_copy))
                        }
                        TextButton(onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text.take(100_000))
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(share, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) {
                            Text(stringResource(R.string.action_share))
                        }
                    }
                    if (onOpenHexViewer != null) {
                        TextButton(onClick = { onOpenHexViewer(path) }) {
                            Text(stringResource(R.string.action_open_hex))
                        }
                    }
                }
                if (isTruncated && !isBinary && onReadTextChunk != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(enabled = chunkOffset > 0L, onClick = { loadChunkAt(0L) }) {
                                Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(R.string.hex_jump_start))
                            }
                            TextButton(enabled = chunkOffset > 0L, onClick = { loadChunkAt(chunkPrevOffset) }) {
                                Text(stringResource(R.string.cd_previous))
                            }
                        }
                        TextButton(onClick = { jumpInput = ""; showJumpDialog = true }) {
                            val pct = if (totalFileBytes > 0L) ((chunkOffset * 100L) / totalFileBytes).toInt() else 0
                            Text("$pct% · ${stringResource(R.string.editor_jump_offset)}")
                        }
                        TextButton(enabled = chunkNextOffset < totalFileBytes, onClick = { loadChunkAt(chunkNextOffset) }) {
                            Text(stringResource(R.string.cd_next))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        if (showFind) {
            val compiledRegexResult = remember(findQuery, findCaseSensitive, findUseRegex) {
                if (!findUseRegex || findQuery.isEmpty()) null
                else runCatching {
                    val opts = if (findCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                    Regex(findQuery, opts)
                }
            }
            val regexInvalid = findUseRegex && compiledRegexResult?.isFailure == true
            val matchCount = remember(text, findQuery, findCaseSensitive, findUseRegex, compiledRegexResult) {
                if (findQuery.isEmpty()) 0
                else if (findUseRegex) {
                    val rx = compiledRegexResult?.getOrNull() ?: return@remember 0
                    runCatching { rx.findAll(text).take(50_000).count() }.getOrDefault(0)
                } else {
                    countOccurrences(text, findQuery, ignoreCase = !findCaseSensitive)
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        placeholder = { Text(stringResource(R.string.editor_find)) },
                        isError = regexInvalid,
                        singleLine = true,
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = findCaseSensitive,
                        onClick = { findCaseSensitive = !findCaseSensitive },
                        label = { Text("Aa") }
                    )
                    FilterChip(
                        selected = findUseRegex,
                        onClick = { findUseRegex = !findUseRegex },
                        label = { Text(".*") }
                    )
                    Text(
                        text = if (regexInvalid) "!" else "$matchCount",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (regexInvalid) MaterialTheme.colorScheme.error else ext.mutedText
                    )
                }
                if (regexInvalid) {
                    Text(
                        text = stringResource(R.string.editor_regex_invalid),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (isTruncated && !isBinary && onSearchLargeText != null) {
                    val notFoundMsg = stringResource(R.string.hex_search_not_found)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isSearchingLarge) {
                            OutlinedButton(onClick = { largeSearchJob?.cancel(); isSearchingLarge = false }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        } else {
                            OutlinedButton(
                                enabled = findQuery.isNotEmpty(),
                                onClick = {
                                    val start = if (lastSearchOffset >= chunkOffset) lastSearchOffset + 1L else chunkOffset
                                    largeSearchJob?.cancel()
                                    isSearchingLarge = true
                                    largeSearchJob = scope.launch {
                                        onSearchLargeText(file, findQuery, start, encoding)
                                            .onSuccess { found ->
                                                if (found != null) {
                                                    lastSearchOffset = found
                                                    loadChunkAt((found - 256L).coerceAtLeast(0L))
                                                } else {
                                                    onNotify(notFoundMsg)
                                                }
                                            }
                                            .onFailure { onNotify(FileOpErrorMapper.toMessage(context, it)) }
                                        isSearchingLarge = false
                                    }
                                }
                            ) {
                                Text(stringResource(R.string.editor_search_next_file))
                            }
                        }
                    }
                }
                if (!isReadOnly) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            placeholder = { Text(stringResource(R.string.editor_replace_hint)) },
                            singleLine = true,
                            shape = TodFilesRadius.Pill,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = findQuery.isNotEmpty() && matchCount > 0 && !regexInvalid,
                            onClick = {
                                val nextText = if (findUseRegex) {
                                    val rx = compiledRegexResult?.getOrNull() ?: return@TextButton
                                    runCatching { rx.replace(text, replaceQuery) }.getOrElse { err ->
                                        onNotify(err.localizedMessage ?: "Invalid replacement")
                                        return@TextButton
                                    }
                                } else {
                                    text.replace(findQuery, replaceQuery, ignoreCase = !findCaseSensitive)
                                }
                                if (nextText != text) {
                                    undoStack.record(text)
                                    text = nextText
                                }
                            }
                        ) {
                            Text(stringResource(R.string.editor_replace_all))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                loadError != null -> Text(loadError!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                isBinary -> Text(
                    text = stringResource(R.string.editor_binary_warning),
                    color = ext.mutedText,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                activeMarkdownPreview -> {
                    val parsedMarkdown = remember(text) { MarkdownDocumentParser.parse(text) }
                    StructuredDocumentView(
                        document = parsedMarkdown,
                        fontSizeSp = (fontSizeSp + 2).coerceIn(13, 26),
                        searchQuery = if (showFind) findQuery else "",
                        onNotify = onNotify,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    val hScrollModifier = if (!wordWrap) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                    val lineHeightSp = (fontSizeSp + 7).sp
                    val startLine = chunkLineStart ?: 1L
                    val showGutter = showLineNumbers && (!isTruncated || chunkLineStart != null)
                    val maxLogicalLine = remember(text, startLine) {
                        startLine + text.count { it == '\n' }.toLong()
                    }
                    val gutterDigits = remember(maxLogicalLine) {
                        maxLogicalLine.toString().length.coerceIn(2, 7)
                    }
                    val gutterWidthDp = remember(showGutter, gutterDigits, fontSizeSp) {
                        if (!showGutter) 0.dp else ((gutterDigits * fontSizeSp * 0.64f) + 22f).dp
                    }
                    val mutedArgb = ext.mutedText.toArgb()
                    val borderColor = ext.border
                    val gutterPaint = remember(monoTypeface, mutedArgb, fontSizeSp, density.density, density.fontScale) {
                        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                            typeface = monoTypeface
                            color = mutedArgb
                            textAlign = AndroidPaint.Align.RIGHT
                            textSize = with(density) { fontSizeSp.sp.toPx() }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .then(hScrollModifier)
                            .padding(vertical = 12.dp, horizontal = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    val layout = editorLayoutResult
                                    if (showGutter && layout != null) {
                                        val gutterPx = gutterWidthDp.toPx()
                                        val dividerX = gutterPx - 9.dp.toPx()
                                        val numberRightX = dividerX - 7.dp.toPx()
                                        drawLine(
                                            color = borderColor,
                                            start = Offset(dividerX, 0f),
                                            end = Offset(dividerX, size.height),
                                            strokeWidth = 1.dp.toPx()
                                        )
                                        val renderedText = layout.layoutInput.text.text
                                        val rawLen = renderedText.length
                                        var logicalLine = startLine
                                        for (vLine in 0 until layout.lineCount) {
                                            val lineStart = layout.getLineStart(vLine)
                                            val isLogicalStart = vLine == 0 ||
                                                (lineStart in 1..rawLen && renderedText[lineStart - 1] == '\n')
                                            if (isLogicalStart) {
                                                drawContext.canvas.nativeCanvas.drawText(
                                                    logicalLine.toString(),
                                                    numberRightX,
                                                    layout.getLineBaseline(vLine),
                                                    gutterPaint
                                                )
                                                logicalLine++
                                            }
                                        }
                                    }
                                }
                                .padding(start = if (showGutter) gutterWidthDp else 6.dp, end = 6.dp)
                        ) {
                            BasicTextField(
                                value = text,
                                onValueChange = { updated ->
                                    if (!isReadOnly && updated != text) {
                                        undoStack.record(text)
                                        text = updated
                                    }
                                },
                                onTextLayout = { editorLayoutResult = it },
                                readOnly = isReadOnly,
                                visualTransformation = syntaxTransform,
                                textStyle = TextStyle(
                                    fontFamily = JetBrainsMono,
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = lineHeightSp,
                                    color = MaterialTheme.colorScheme.onBackground
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = if (wordWrap) Modifier.fillMaxWidth() else Modifier
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_unsaved_title)) },
            text = { Text(stringResource(R.string.editor_unsaved_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; saveAction(file, false); onBack() }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false; onBack() }) {
                    Text(stringResource(R.string.editor_discard), color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    if (showEncodingDialog) {
        AlertDialog(
            onDismissRequest = { showEncodingDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_encoding_eol)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.editor_encoding_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        TextEncodingOption.entries.forEach { enc ->
                            FilterChip(
                                selected = encoding == enc,
                                onClick = {
                                    encoding = enc
                                    if (!isDirty) reload(enc)
                                },
                                label = { Text(enc.label) }
                            )
                        }
                    }
                    Text(stringResource(R.string.editor_eol_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LineEnding.entries.forEach { eol ->
                            FilterChip(
                                selected = lineEnding == eol,
                                onClick = { lineEnding = eol },
                                label = { Text(eol.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEncodingDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showSaveAsPicker) {
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.editor_save_as),
            initialPath = File(saveAsPath.trim()).parent ?: file.parent ?: file.absolutePath,
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            requireWritable = true,
            onDismiss = { showSaveAsPicker = false },
            onConfirmPaths = { chosen ->
                chosen.firstOrNull()?.let { dir ->
                    val leaf = File(saveAsPath.trim()).name.ifBlank { file.name }
                    saveAsPath = File(dir, leaf).absolutePath
                }
            }
        )
    }

    if (showSaveAsDialog) {
        AlertDialog(
            onDismissRequest = { showSaveAsDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_save_as)) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = saveAsPath,
                        onValueChange = { saveAsPath = it },
                        singleLine = true,
                        shape = TodFilesRadius.FluentControl,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { showSaveAsPicker = true }) {
                        Text(stringResource(R.string.picker_browse_button))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = saveAsPath.isNotBlank(),
                    onClick = {
                        showSaveAsDialog = false
                        saveAction(File(saveAsPath.trim()), true)
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveAsDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showJumpDialog) {
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_jump_offset)) },
            text = {
                OutlinedTextField(
                    value = jumpInput,
                    onValueChange = { jumpInput = it },
                    placeholder = { Text("50% / 0x10000 / 65536") },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = jumpInput.trim()
                    val target = when {
                        trimmed.endsWith("%") -> {
                            val pct = trimmed.removeSuffix("%").toDoubleOrNull()?.coerceIn(0.0, 100.0)
                            if (pct != null) ((totalFileBytes * pct) / 100.0).toLong() else null
                        }
                        trimmed.startsWith("0x", ignoreCase = true) -> trimmed.substring(2).toLongOrNull(16)
                        else -> trimmed.toLongOrNull()
                    }
                    if (target != null) {
                        loadChunkAt(target.coerceIn(0L, (totalFileBytes - 1L).coerceAtLeast(0L)))
                    }
                    showJumpDialog = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showGoToLineDialog) {
        AlertDialog(
            onDismissRequest = { showGoToLineDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_goto_line)) },
            text = {
                OutlinedTextField(
                    value = goToLineInput,
                    onValueChange = { goToLineInput = it.filter { ch -> ch.isDigit() } },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targetLogical = goToLineInput.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                    val layout = editorLayoutResult
                    val startL = chunkLineStart ?: 1L
                    if (layout != null && !activeMarkdownPreview) {
                        val renderedText = layout.layoutInput.text.text
                        val rawLen = renderedText.length
                        var logical = startL
                        var targetTopPx: Int? = null
                        for (vLine in 0 until layout.lineCount) {
                            val ls = layout.getLineStart(vLine)
                            val isStart = vLine == 0 || (ls in 1..rawLen && renderedText[ls - 1] == '\n')
                            if (isStart) {
                                if (logical >= targetLogical) {
                                    targetTopPx = layout.getLineTop(vLine).toInt()
                                    break
                                }
                                logical++
                            }
                        }
                        val scrollY = (targetTopPx ?: vScroll.maxValue).coerceIn(0, vScroll.maxValue)
                        scope.launch { vScroll.animateScrollTo(scrollY) }
                    } else {
                        val totalLines = (text.count { it == '\n' } + 1).coerceAtLeast(1)
                        val frac = ((targetLogical - 1L).toFloat() / totalLines.toFloat()).coerceIn(0f, 1f)
                        scope.launch { vScroll.animateScrollTo((frac * vScroll.maxValue).toInt()) }
                    }
                    showGoToLineDialog = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showGoToLineDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showExternalModWarning) {
        AlertDialog(
            onDismissRequest = { showExternalModWarning = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.editor_ext_mod_title)) },
            text = { Text(stringResource(R.string.editor_ext_mod_body)) },
            confirmButton = {
                TextButton(onClick = { showExternalModWarning = false; saveAction(file, true) }) {
                    Text(stringResource(R.string.conflict_overwrite), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExternalModWarning = false; reload() }) {
                    Text(stringResource(R.string.action_refresh))
                }
            }
        )
    }
}

private fun utf8ByteLength(text: CharSequence): Long {
    var count = 0L
    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]
        when {
            ch.code <= 0x7F -> count += 1L
            ch.code <= 0x7FF -> count += 2L
            Character.isHighSurrogate(ch) && i + 1 < len && Character.isLowSurrogate(text[i + 1]) -> {
                count += 4L
                i++
            }
            else -> count += 3L
        }
        i++
    }
    return count
}

private fun countOccurrences(text: String, query: String, ignoreCase: Boolean): Int {
    if (query.isEmpty() || query.length > text.length) return 0
    var count = 0
    var idx = 0
    while (idx <= text.length - query.length) {
        val found = text.indexOf(query, startIndex = idx, ignoreCase = ignoreCase)
        if (found < 0) break
        count++
        idx = found + 1
    }
    return count
}
