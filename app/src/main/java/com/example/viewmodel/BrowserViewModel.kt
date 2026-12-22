package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.fs.AnalysisReport
import com.example.core.fs.AppEntry
import com.example.core.fs.AppScreen
import com.example.core.fs.BackAction
import com.example.core.fs.BackNavigationResolver
import com.example.core.fs.CategorySummary
import com.example.core.fs.ClipboardOp
import com.example.core.fs.ClipboardState
import com.example.core.fs.ConflictAction
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.TrashEntry
import com.example.core.fs.ViewMode
import com.example.core.fs.ZipEntryItem
import com.example.core.fs.ZipUtils
import com.example.data.AppPreferences
import com.example.data.ExternalUriResolver
import com.example.data.FileOpErrorMapper
import com.example.data.FileOperationsRepository
import com.example.data.MediaCategoryRepository
import com.example.data.MediaThumbnailLoader
import com.example.data.StorageVolumesRepository
import com.example.data.TrashRepository
import com.example.data.UserPrefs
import com.example.media.AudioControllerBridge
import com.example.service.AudioPlaybackState
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

data class PendingConflict(
    val source: File,
    val destDir: File,
    val remaining: List<File>,
    val move: Boolean,
    val completedCount: Int,
    val skippedCount: Int = 0,
    val failedPaths: List<String> = emptyList(),
    val firstError: FileOpError? = null
)

data class BrowserUiState(
    val screen: AppScreen = AppScreen.Home,
    val hasStoragePermission: Boolean = false,
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val categorySummaries: Map<MediaCategory, CategorySummary> = emptyMap(),
    val recentFiles: List<FileItem> = emptyList(),
    val browserItems: List<FileItem> = emptyList(),
    val categoryItems: List<FileItem> = emptyList(),
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val searchResults: List<FileItem> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: ClipboardState? = null,
    val pendingConflict: PendingConflict? = null,
    val isLoading: Boolean = false,
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val trashEntries: List<TrashEntry> = emptyList(),
    val apps: List<AppEntry> = emptyList(),
    val appsLoaded: Boolean = false,
    val analysisReport: AnalysisReport? = null,
    val isAnalyzing: Boolean = false,
    val archiveEntries: List<ZipEntryItem> = emptyList(),
    val archiveError: String? = null,
    val cacheBytes: Long = 0L
) {
    val trashTotalBytes: Long get() = trashEntries.sumOf { it.size.coerceAtLeast(0L) }
}

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    val prefs = AppPreferences(application)
    val userPrefs: StateFlow<UserPrefs> = prefs.state
    private val audioBridge = AudioControllerBridge(application)
    val audioState: StateFlow<AudioPlaybackState> = audioBridge.state

    private val volumesRepo = StorageVolumesRepository(application)
    private val mediaRepo = MediaCategoryRepository(application)
    private val fileRepo = FileOperationsRepository(application)
    private val trashRepo = TrashRepository(application)

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var analysisJob: Job? = null
    private var activeOpJob: Job? = null
    private var returnScreenBeforeViewer: AppScreen? = null

    init {
        refreshPermissionAndHome()
    }

    fun checkStoragePermission(): Boolean {
        val ctx = getApplication<Application>()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    fun refreshPermissionAndHome() {
        val granted = checkStoragePermission()
        _uiState.value = _uiState.value.copy(
            hasStoragePermission = granted,
            cacheBytes = MediaThumbnailLoader.cacheSizeBytes()
        )
        viewModelScope.launch {
            val volumes = volumesRepo.loadVolumes()
            _uiState.value = _uiState.value.copy(volumes = volumes)
            if (granted) {
                val showHidden = userPrefs.value.showHidden
                val summaries = mediaRepo.loadCategorySummaries(showHidden = showHidden)
                val recent = mediaRepo.loadRecentFiles(limit = 10, showHidden = showHidden)
                val trash = trashRepo.listEntries()
                val apps = if (!_uiState.value.appsLoaded) {
                    fileRepo.loadInstalledApps()
                } else _uiState.value.apps
                _uiState.value = _uiState.value.copy(
                    categorySummaries = summaries,
                    recentFiles = recent,
                    trashEntries = trash,
                    apps = apps,
                    appsLoaded = true
                )
            }
        }
        val current = _uiState.value.screen
        if (current is AppScreen.Browser && granted) {
            loadDirectory(current.path)
        }
    }

    fun navigateTo(screen: AppScreen) {
        val prev = _uiState.value.screen
        if (screen is AppScreen.ImageViewer || screen is AppScreen.VideoPlayer ||
            screen is AppScreen.AudioPlayer || screen is AppScreen.TextEditor ||
            screen is AppScreen.ArchiveViewer || screen is AppScreen.PdfViewer
        ) {
            if (prev !is AppScreen.ImageViewer && prev !is AppScreen.VideoPlayer &&
                prev !is AppScreen.AudioPlayer && prev !is AppScreen.TextEditor &&
                prev !is AppScreen.ArchiveViewer && prev !is AppScreen.PdfViewer
            ) {
                returnScreenBeforeViewer = prev
            }
        }
        _uiState.value = _uiState.value.copy(
            screen = screen,
            selectedPaths = emptySet(),
            isSearchOpen = false,
            searchQuery = "",
            searchResults = emptyList(),
            errorMessage = null
        )
        when (screen) {
            is AppScreen.Home -> refreshPermissionAndHome()
            is AppScreen.Browser -> {
                prefs.recordRecentFolder(screen.path)
                loadDirectory(screen.path)
            }
            is AppScreen.Category -> loadCategory(screen.category)
            is AppScreen.Apps -> loadApps()
            is AppScreen.Trash -> loadTrash()
            is AppScreen.Analysis -> {
                if (_uiState.value.analysisReport == null && !_uiState.value.isAnalyzing) {
                    runStorageAnalysis()
                }
            }
            is AppScreen.ArchiveViewer -> loadArchive(screen.path)
            is AppScreen.Settings -> {
                _uiState.value = _uiState.value.copy(cacheBytes = MediaThumbnailLoader.cacheSizeBytes())
            }
            else -> Unit
        }
    }

    fun openStorage(volume: StorageVolumeInfo) {
        navigateTo(AppScreen.Browser(path = volume.path, rootPath = volume.path))
    }

    fun openFolderInBrowser(path: String) {
        val target = File(path)
        val matchingVolume = _uiState.value.volumes
            .filter { vol -> SafePathGuard.isWithinBase(File(vol.path), target) }
            .maxByOrNull { it.path.length }
        val current = _uiState.value.screen
        val root = matchingVolume?.path
            ?: if (current is AppScreen.Browser && SafePathGuard.isWithinBase(File(current.rootPath), target)) current.rootPath
            else Environment.getExternalStorageDirectory().absolutePath
        navigateTo(AppScreen.Browser(path = path, rootPath = root))
    }

    fun cancelActiveOperation() {
        activeOpJob?.cancel()
        activeOpJob = null
        _uiState.value = _uiState.value.copy(
            isBusy = false,
            busyMessage = "",
            pendingConflict = null
        )
        showToast(getApplication<Application>().getString(R.string.err_cancelled))
        refreshActiveList()
    }

    fun handleBack(): Boolean {
        val st = _uiState.value
        val screen = st.screen
        if (screen is AppScreen.ImageViewer || screen is AppScreen.VideoPlayer ||
            screen is AppScreen.AudioPlayer || screen is AppScreen.TextEditor ||
            screen is AppScreen.ArchiveViewer || screen is AppScreen.PdfViewer
        ) {
            val target = returnScreenBeforeViewer ?: AppScreen.Home
            returnScreenBeforeViewer = null
            navigateTo(target)
            return true
        }

        val canGoUpDir = if (screen is AppScreen.Browser) {
            val currentFile = File(screen.path)
            val rootFile = File(screen.rootPath)
            currentFile.absolutePath != rootFile.absolutePath && currentFile.parentFile != null
        } else false

        return when (
            BackNavigationResolver.resolve(
                isSelectionActive = st.selectedPaths.isNotEmpty(),
                isSearchOpen = st.isSearchOpen,
                isOnHome = screen is AppScreen.Home,
                canNavigateUpDirectory = canGoUpDir
            )
        ) {
            BackAction.ClearSelection -> {
                clearSelection()
                true
            }
            BackAction.CloseSearch -> {
                setSearchOpen(false)
                true
            }
            BackAction.NavigateUpDirectory -> {
                val b = screen as AppScreen.Browser
                val parent = File(b.path).parentFile?.absolutePath ?: b.rootPath
                navigateTo(AppScreen.Browser(path = parent, rootPath = b.rootPath))
                true
            }
            BackAction.ReturnToHome -> {
                navigateTo(AppScreen.Home)
                true
            }
            BackAction.ExitApp -> false
        }
    }

    fun loadDirectory(path: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            val p = userPrefs.value
            val result = fileRepo.listDirectory(path, p.showHidden, p.sortField, p.sortOrder)
            result.onSuccess { items ->
                _uiState.value = _uiState.value.copy(browserItems = items, isLoading = false)
            }.onFailure { err ->
                val ctx = getApplication<Application>()
                _uiState.value = _uiState.value.copy(
                    browserItems = emptyList(),
                    isLoading = false,
                    errorMessage = FileOpErrorMapper.toMessage(ctx, err)
                )
            }
        }
    }

    fun loadCategory(category: MediaCategory) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            val p = userPrefs.value
            val items = mediaRepo.loadCategoryItems(category, showHidden = p.showHidden)
            val sorted = fileRepo.sortItems(items, p.sortField, p.sortOrder)
            _uiState.value = _uiState.value.copy(categoryItems = sorted, isLoading = false)
        }
    }

    fun loadTrash() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val entries = trashRepo.listEntries()
            _uiState.value = _uiState.value.copy(trashEntries = entries, isLoading = false)
        }
    }

    fun loadApps(force: Boolean = false) {
        if (_uiState.value.appsLoaded && !force) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val list = fileRepo.loadInstalledApps()
            _uiState.value = _uiState.value.copy(apps = list, appsLoaded = true, isLoading = false)
        }
    }

    fun runStorageAnalysis() {
        analysisJob?.cancel()
        val root = _uiState.value.volumes.firstOrNull { it.isPrimary }?.path
            ?: Environment.getExternalStorageDirectory().absolutePath
        analysisJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isAnalyzing = true)
            val report = fileRepo.analyzeStorage(root)
            _uiState.value = _uiState.value.copy(analysisReport = report, isAnalyzing = false)
        }
    }

    fun cleanEmptyFolders(folders: List<FileItem>) {
        viewModelScope.launch {
            val files = folders.map { File(it.path) }.filter { it.isDirectory && it.list()?.isEmpty() == true }
            fileRepo.deletePermanently(files)
            val ctx = getApplication<Application>()
            showToast(ctx.resources.getQuantityString(R.plurals.cleaned_empty_count, files.size, files.size))
            runStorageAnalysis()
        }
    }

    fun loadArchive(path: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, archiveError = null)
            ZipUtils.listEntries(File(path))
                .onSuccess { list ->
                    _uiState.value = _uiState.value.copy(archiveEntries = list, isLoading = false)
                }
                .onFailure { err ->
                    val ctx = getApplication<Application>()
                    _uiState.value = _uiState.value.copy(
                        archiveEntries = emptyList(),
                        archiveError = FileOpErrorMapper.toMessage(ctx, err),
                        isLoading = false
                    )
                }
        }
    }

    fun extractArchive(archivePath: String, intoSubfolder: Boolean) {
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val archive = File(archivePath)
            val parent = archive.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dest = if (intoSubfolder) File(parent, archive.nameWithoutExtension) else parent
            val ctx = getApplication<Application>()
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_extracting))
            try {
                val lower = archive.name.lowercase()
                if (lower.endsWith(".gz") && !lower.endsWith(".tar.gz")) {
                    ZipUtils.extractGzip(archive, dest, checkActive = { coroutineContext.ensureActive() })
                        .onSuccess { out ->
                            showToast(ctx.getString(R.string.msg_created_item, out.name))
                            openFolderInBrowser(dest.absolutePath)
                        }
                        .onFailure { err ->
                            if (err is CancellationException) throw err
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                } else {
                    ZipUtils.extract(archive, dest, checkActive = { coroutineContext.ensureActive() })
                        .onSuccess { count ->
                            showToast(ctx.resources.getQuantityString(R.plurals.extracted_count, count, count))
                            openFolderInBrowser(dest.absolutePath)
                        }
                        .onFailure { err ->
                            if (err is CancellationException) throw err
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun setSearchOpen(open: Boolean) {
        _uiState.value = _uiState.value.copy(
            isSearchOpen = open,
            searchQuery = if (open) _uiState.value.searchQuery else "",
            searchResults = if (open) _uiState.value.searchResults else emptyList()
        )
    }

    fun updateSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.value = _uiState.value.copy(searchResults = emptyList())
            return
        }
        val screen = _uiState.value.screen
        if (screen is AppScreen.Browser) {
            searchJob = viewModelScope.launch {
                val results = fileRepo.searchFiles(screen.path, query, userPrefs.value.showHidden)
                _uiState.value = _uiState.value.copy(searchResults = results)
            }
        }
    }

    fun toggleSelection(path: String) {
        val current = _uiState.value.selectedPaths
        val updated = if (path in current) current - path else current + path
        _uiState.value = _uiState.value.copy(selectedPaths = updated)
    }

    fun selectAll(paths: List<String>) {
        _uiState.value = _uiState.value.copy(selectedPaths = paths.toSet())
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedPaths = emptySet())
    }

    fun setSort(field: SortField, order: SortOrder) {
        prefs.setSort(field, order)
        when (val s = _uiState.value.screen) {
            is AppScreen.Browser -> loadDirectory(s.path)
            is AppScreen.Category -> _uiState.value = _uiState.value.copy(
                categoryItems = fileRepo.sortItems(_uiState.value.categoryItems, field, order)
            )
            else -> Unit
        }
    }

    fun setViewMode(mode: ViewMode) {
        prefs.setViewMode(mode)
    }

    fun setShowHidden(show: Boolean) {
        prefs.setShowHidden(show)
        when (val s = _uiState.value.screen) {
            is AppScreen.Browser -> {
                loadDirectory(s.path)
                if (_uiState.value.isSearchOpen && _uiState.value.searchQuery.isNotBlank()) {
                    updateSearchQuery(_uiState.value.searchQuery)
                }
            }
            is AppScreen.Category -> loadCategory(s.category)
            else -> Unit
        }
    }

    fun toggleBookmark(path: String) {
        val added = prefs.toggleBookmark(path)
        val ctx = getApplication<Application>()
        showToast(ctx.getString(if (added) R.string.bookmark_added else R.string.bookmark_removed))
    }

    fun createFolder(parentPath: String, name: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            fileRepo.createFolder(parentPath, name)
                .onSuccess {
                    refreshActiveList()
                    showToast(ctx.getString(R.string.msg_folder_created))
                }
                .onFailure { showToast(FileOpErrorMapper.toMessage(ctx, it)) }
        }
    }

    fun createFile(parentPath: String, name: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            fileRepo.createTextFile(parentPath, name)
                .onSuccess {
                    refreshActiveList()
                    navigateTo(AppScreen.TextEditor(it.absolutePath))
                }
                .onFailure { showToast(FileOpErrorMapper.toMessage(ctx, it)) }
        }
    }

    fun renameItem(path: String, newName: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            fileRepo.rename(path, newName)
                .onSuccess {
                    clearSelection()
                    refreshActiveList()
                    showToast(ctx.getString(R.string.msg_renamed))
                }
                .onFailure { showToast(FileOpErrorMapper.toMessage(ctx, it)) }
        }
    }

    fun queueClipboard(paths: List<String>, op: ClipboardOp, sourceLabel: String) {
        if (paths.isEmpty()) return
        val ctx = getApplication<Application>()
        _uiState.value = _uiState.value.copy(
            clipboard = ClipboardState(paths, op, sourceLabel),
            selectedPaths = emptySet()
        )
        showToast(
            ctx.resources.getQuantityString(
                if (op == ClipboardOp.COPY) R.plurals.copied_count else R.plurals.cut_count,
                paths.size,
                paths.size
            )
        )
    }

    fun clearClipboard() {
        _uiState.value = _uiState.value.copy(clipboard = null)
    }

    fun pasteClipboard(destPath: String) {
        val cb = _uiState.value.clipboard ?: return
        val destDir = File(destPath)
        val sources = cb.paths.map { File(it) }
        val move = cb.operation == ClipboardOp.MOVE
        executeBatchCopyMove(
            remaining = sources,
            destDir = destDir,
            move = move,
            defaultAction = null,
            completedSoFar = 0,
            skippedSoFar = 0,
            failedSoFar = emptyList(),
            firstErrorSoFar = null
        )
    }

    fun resolveConflict(action: ConflictAction, applyToAll: Boolean) {
        val conflict = _uiState.value.pendingConflict ?: return
        _uiState.value = _uiState.value.copy(pendingConflict = null)
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            var added = 0
            var skipped = 0
            val failed = conflict.failedPaths.toMutableList()
            var firstErr = conflict.firstError
            if (action == ConflictAction.SKIP) {
                skipped = 1
            } else {
                val res = fileRepo.copyOrMoveSingle(conflict.source, conflict.destDir, conflict.move, action)
                res.onSuccess { out ->
                    if (out != null) added = 1 else skipped = 1
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    failed.add(conflict.source.absolutePath)
                    if (firstErr == null) firstErr = FileOpErrorMapper.toError(err)
                }
            }
            executeBatchCopyMove(
                remaining = conflict.remaining,
                destDir = conflict.destDir,
                move = conflict.move,
                defaultAction = if (applyToAll) action else null,
                completedSoFar = conflict.completedCount + added,
                skippedSoFar = conflict.skippedCount + skipped,
                failedSoFar = failed,
                firstErrorSoFar = firstErr
            )
        }
    }

    private fun executeBatchCopyMove(
        remaining: List<File>,
        destDir: File,
        move: Boolean,
        defaultAction: ConflictAction?,
        completedSoFar: Int,
        skippedSoFar: Int,
        failedSoFar: List<String>,
        firstErrorSoFar: FileOpError?
    ) {
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            _uiState.value = _uiState.value.copy(
                isBusy = true,
                busyMessage = ctx.getString(if (move) R.string.op_moving else R.string.op_copying)
            )
            var done = completedSoFar
            var skipped = skippedSoFar
            val failedPaths = failedSoFar.toMutableList()
            var firstError = firstErrorSoFar
            var pausedForConflict = false
            try {
                for (i in remaining.indices) {
                    coroutineContext.ensureActive()
                    val src = remaining[i]
                    val candidate = File(destDir, src.name)
                    if (candidate.exists() && defaultAction == null && src.canonicalPath != candidate.canonicalPath) {
                        pausedForConflict = true
                        _uiState.value = _uiState.value.copy(
                            isBusy = false,
                            busyMessage = "",
                            pendingConflict = PendingConflict(
                                source = src,
                                destDir = destDir,
                                remaining = remaining.drop(i + 1),
                                move = move,
                                completedCount = done,
                                skippedCount = skipped,
                                failedPaths = failedPaths,
                                firstError = firstError
                            )
                        )
                        return@launch
                    }
                    val action = defaultAction ?: ConflictAction.KEEP_BOTH
                    val res = fileRepo.copyOrMoveSingle(src, destDir, move, action)
                    res.onSuccess { out ->
                        if (out != null) done++ else skipped++
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        failedPaths.add(src.absolutePath)
                        if (firstError == null) firstError = FileOpErrorMapper.toError(err)
                    }
                }
                val baseMsg = ctx.resources.getQuantityString(
                    if (move) R.plurals.moved_count else R.plurals.copied_count,
                    done,
                    done
                )
                val summaryMsg = when {
                    failedPaths.isNotEmpty() -> {
                        val errText = FileOpErrorMapper.toMessage(ctx, firstError ?: FileOpError.IoFailure)
                        ctx.getString(R.string.msg_partial_result, baseMsg, failedPaths.size, errText)
                    }
                    skipped > 0 -> ctx.getString(R.string.msg_skipped_suffix, baseMsg, skipped)
                    else -> baseMsg
                }
                val nextClipboard = if (failedPaths.isNotEmpty()) {
                    _uiState.value.clipboard?.copy(paths = failedPaths)
                } else {
                    null
                }
                _uiState.value = _uiState.value.copy(clipboard = nextClipboard)
                showToast(summaryMsg)
                refreshActiveList()
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
                refreshActiveList()
            } finally {
                if (!pausedForConflict) {
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                activeOpJob = null
            }
        }
    }

    fun deleteItems(paths: List<String>, permanent: Boolean) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val files = paths.map { File(it) }
            val deletePermanently = permanent || !userPrefs.value.moveToTrashByDefault
            val result = if (deletePermanently) {
                fileRepo.deletePermanently(files)
            } else {
                trashRepo.moveToTrash(files)
            }
            result.onSuccess { count ->
                val pluralRes = if (deletePermanently) R.plurals.permanently_deleted_count else R.plurals.trashed_count
                showToast(ctx.resources.getQuantityString(pluralRes, count, count))
                clearSelection()
                refreshActiveList()
            }.onFailure { err ->
                showToast(FileOpErrorMapper.toMessage(ctx, err))
            }
        }
    }

    fun compressItems(paths: List<String>, archiveName: String) {
        if (paths.isEmpty()) return
        val firstParent = File(paths.first()).parentFile ?: return
        val cleanName = if (archiveName.lowercase().endsWith(".zip")) archiveName else "$archiveName.zip"
        val outZip = File(firstParent, cleanName)
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_compressing))
            try {
                ZipUtils.compress(
                    sources = paths.map { File(it) },
                    outputZip = outZip,
                    checkActive = { coroutineContext.ensureActive() }
                ).onSuccess {
                    clearSelection()
                    refreshActiveList()
                    showToast(ctx.getString(R.string.msg_created_item, it.name))
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    showToast(FileOpErrorMapper.toMessage(ctx, err))
                }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun restoreTrash(entry: TrashEntry) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            trashRepo.restore(entry)
                .onSuccess {
                    loadTrash()
                    showToast(ctx.getString(R.string.msg_restored_item, it.name))
                }
                .onFailure { showToast(FileOpErrorMapper.toMessage(ctx, it)) }
        }
    }

    fun deleteTrashPermanently(entry: TrashEntry) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            trashRepo.deletePermanently(entry)
                .onSuccess { loadTrash() }
                .onFailure { showToast(FileOpErrorMapper.toMessage(ctx, it)) }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            trashRepo.emptyTrash()
                .onSuccess {
                    loadTrash()
                    showToast(ctx.getString(R.string.trash_emptied))
                }
                .onFailure { showToast(FileOpErrorMapper.toMessage(ctx, it)) }
        }
    }

    fun backupAppApk(app: AppEntry) {
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_backing_up))
            try {
                fileRepo.backupApk(app)
                    .onSuccess { dest ->
                        showToast(ctx.getString(R.string.app_backup_done, dest.name))
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        showToast(FileOpErrorMapper.toMessage(ctx, err))
                    }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun launchApp(app: AppEntry) {
        val ctx = getApplication<Application>()
        val launch = ctx.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(launch)
        } else {
            showToast(ctx.getString(R.string.app_no_launcher))
        }
    }

    fun openAppInfo(app: AppEntry) {
        val ctx = getApplication<Application>()
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", app.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    fun uninstallApp(app: AppEntry) {
        val ctx = getApplication<Application>()
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", app.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    fun openItem(item: FileItem, siblingList: List<FileItem> = emptyList()) {
        if (item.isDirectory) {
            openFolderInBrowser(item.path)
            return
        }
        when (item.kind) {
            FileKind.IMAGE -> {
                val images = siblingList.filter { it.kind == FileKind.IMAGE }.map { it.path }
                    .ifEmpty { listOf(item.path) }
                val idx = images.indexOf(item.path).coerceAtLeast(0)
                navigateTo(AppScreen.ImageViewer(images, idx))
            }
            FileKind.VIDEO -> navigateTo(AppScreen.VideoPlayer(item.path))
            FileKind.AUDIO -> {
                val queue = siblingList.filter { it.kind == FileKind.AUDIO }.map { it.path }
                    .ifEmpty { listOf(item.path) }
                val idx = queue.indexOf(item.path).coerceAtLeast(0)
                playAudioQueue(queue, idx)
                navigateTo(AppScreen.AudioPlayer(queue, idx))
            }
            FileKind.TEXT -> navigateTo(AppScreen.TextEditor(item.path))
            FileKind.PDF -> navigateTo(AppScreen.PdfViewer(item.path))
            FileKind.ARCHIVE -> {
                if (FileTypeClassifier.isZipReadable(item.name)) {
                    navigateTo(AppScreen.ArchiveViewer(item.path))
                } else {
                    openExternally(item.path)
                }
            }
            else -> openExternally(item.path)
        }
    }

    fun openExternally(path: String) {
        val ctx = getApplication<Application>()
        runCatching {
            val isContentUri = path.startsWith("content://")
            val uri: Uri
            val mime: String
            val title: String
            if (isContentUri) {
                uri = Uri.parse(path)
                val meta = ExternalUriResolver.queryMeta(ctx, uri, null)
                mime = meta.mimeType
                title = meta.displayName
            } else {
                val file = File(path)
                uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                mime = FileTypeClassifier.mimeTypeFor(file.name)
                title = file.name
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showToast(ctx.getString(R.string.msg_no_app_to_open))
        }
    }

    fun shareItems(paths: List<String>) {
        if (paths.isEmpty()) return
        val ctx = getApplication<Application>()
        runCatching {
            val uris = ArrayList(
                paths.mapNotNull { p ->
                    val f = File(p)
                    if (f.isFile) FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f) else null
                }
            )
            if (uris.isEmpty()) {
                showToast(ctx.getString(R.string.msg_cannot_share_folders))
                return
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = FileTypeClassifier.mimeTypeFor(File(paths.first()).name)
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }.apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, ctx.getString(R.string.action_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showToast(ctx.getString(R.string.msg_share_failed))
        }
    }

    fun playAudioQueue(paths: List<String>, index: Int) {
        if (paths.isEmpty()) return
        if (!audioBridge.playQueue(paths, index)) {
            showToast(getApplication<Application>().getString(R.string.video_error_source))
        }
    }

    fun playAudioQueueItem(index: Int) = audioBridge.playQueueItem(index)
    fun toggleAudioPlayPause() = audioBridge.togglePlayPause()
    fun audioNext() = audioBridge.skipNext()
    fun audioPrevious() = audioBridge.skipPrevious()
    fun seekAudio(positionMs: Long) = audioBridge.seekTo(positionMs)
    fun toggleAudioShuffle() = audioBridge.toggleShuffle()
    fun cycleAudioRepeat() = audioBridge.cycleRepeatMode()
    fun setAudioSpeed(speed: Float) = audioBridge.setPlaybackSpeed(speed)
    fun pauseAudioIfActive() = audioBridge.pauseIfActive()
    fun stopAudio() = audioBridge.stopAndClear()
    fun registerAudioProgressConsumer() = audioBridge.registerProgressConsumer()
    fun unregisterAudioProgressConsumer() = audioBridge.unregisterProgressConsumer()

    override fun onCleared() {
        audioBridge.release()
        super.onCleared()
    }

    suspend fun computeSha256(file: File): String = fileRepo.computeSha256(file)
    suspend fun readTextFile(file: File): Result<String> = fileRepo.readTextSafe(file)
    suspend fun saveTextFile(file: File, content: String): Result<Unit> = fileRepo.saveTextAtomic(file, content)

    fun handleExternalViewUri(uri: Uri, hintMime: String?) {
        val ctx = getApplication<Application>()
        if (!ExternalUriResolver.isSupportedScheme(uri)) {
            showToast(ctx.getString(R.string.msg_provider_unavailable))
            return
        }
        if (uri.scheme?.lowercase() == "file") {
            val path = uri.path
            if (path.isNullOrBlank()) {
                showToast(ctx.getString(R.string.err_not_found))
                return
            }
            if (SafePathGuard.isRestrictedAndroidPath(path)) {
                showToast(ctx.getString(R.string.restricted_folder_notice))
                return
            }
            val file = File(path)
            if (!file.exists() || !file.isFile) {
                showToast(ctx.getString(R.string.err_not_found))
                return
            }
            openItem(
                FileItem(
                    path = file.absolutePath,
                    name = file.name,
                    isDirectory = false,
                    size = file.length(),
                    lastModified = file.lastModified(),
                    kind = FileTypeClassifier.classify(file),
                    canRead = file.canRead(),
                    canWrite = file.canWrite()
                ),
                emptyList()
            )
            return
        }

        // content:// URI — never convert arbitrarily to a filesystem path.
        viewModelScope.launch {
            val meta = ExternalUriResolver.queryMeta(ctx, uri, hintMime)
            val mime = meta.mimeType.lowercase()
            val kind = FileTypeClassifier.classify(meta.displayName, false)
            when {
                mime.startsWith("image/") || kind == FileKind.IMAGE -> {
                    navigateTo(AppScreen.ImageViewer(listOf(uri.toString()), 0))
                }
                mime.startsWith("video/") || kind == FileKind.VIDEO -> {
                    navigateTo(AppScreen.VideoPlayer(uri.toString()))
                }
                mime.startsWith("audio/") || kind == FileKind.AUDIO -> {
                    val uriStr = uri.toString()
                    playAudioQueue(listOf(uriStr), 0)
                    navigateTo(AppScreen.AudioPlayer(listOf(uriStr), 0))
                }
                mime.startsWith("text/") || mime == "application/json" || kind == FileKind.TEXT -> {
                    _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
                    ExternalUriResolver.stageToPrivateCache(
                        ctx, uri, hintMime, maxBytes = ExternalUriResolver.MAX_TEXT_STAGE_BYTES
                    ).onSuccess { (staged, _) ->
                        navigateTo(AppScreen.TextEditor(staged.absolutePath))
                    }.onFailure { err ->
                        showToast(FileOpErrorMapper.toMessage(ctx, err))
                    }
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                mime == "application/pdf" || kind == FileKind.PDF -> {
                    navigateTo(AppScreen.PdfViewer(uri.toString()))
                }
                mime == "application/zip" || mime == "application/java-archive" || FileTypeClassifier.isZipReadable(meta.displayName) -> {
                    _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
                    ExternalUriResolver.stageToPrivateCache(ctx, uri, hintMime)
                        .onSuccess { (staged, _) ->
                            navigateTo(AppScreen.ArchiveViewer(staged.absolutePath))
                        }.onFailure { err ->
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                else -> showToast(ctx.getString(R.string.msg_no_app_to_open))
            }
        }
    }

    fun handleIncomingSend(uris: List<Uri>, hintMime: String?) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        if (!checkStoragePermission()) {
            showToast(ctx.getString(R.string.perm_denied_notice))
            return
        }
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
            try {
                val (saved, firstErr) = ExternalUriResolver.receiveSharedUris(ctx, uris, hintMime)
                val destDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "TodFiles/Received"
                )
                if (saved > 0) {
                    if (firstErr != null) {
                        showToast(ctx.getString(R.string.msg_received_partial, saved, FileOpErrorMapper.toMessage(ctx, firstErr)))
                    } else {
                        showToast(ctx.resources.getQuantityString(R.plurals.copied_count, saved, saved))
                    }
                    openFolderInBrowser(destDir.absolutePath)
                } else {
                    showToast(
                        if (firstErr != null) FileOpErrorMapper.toMessage(ctx, firstErr)
                        else ctx.getString(R.string.msg_provider_unavailable)
                    )
                }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun clearThumbnailCache() {
        MediaThumbnailLoader.clear()
        ExternalUriResolver.clearStagedCache(getApplication())
        _uiState.value = _uiState.value.copy(cacheBytes = 0L)
        showToast(getApplication<Application>().getString(R.string.settings_cache_cleared))
    }

    fun showToast(message: String) {
        _uiState.value = _uiState.value.copy(toastMessage = message)
    }

    fun consumeToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    fun refreshActiveList() {
        when (val s = _uiState.value.screen) {
            is AppScreen.Browser -> {
                loadDirectory(s.path)
                if (_uiState.value.isSearchOpen && _uiState.value.searchQuery.isNotBlank()) {
                    updateSearchQuery(_uiState.value.searchQuery)
                }
            }
            is AppScreen.Category -> loadCategory(s.category)
            is AppScreen.Trash -> loadTrash()
            is AppScreen.Home -> refreshPermissionAndHome()
            else -> Unit
        }
    }
}
