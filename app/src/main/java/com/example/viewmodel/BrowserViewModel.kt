package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AudioMetadataCache
import com.example.core.fs.AnalysisProgressState
import com.example.core.fs.AnalysisReport
import com.example.core.fs.AppEntry
import com.example.core.fs.AppScreen
import com.example.core.fs.BackAction
import com.example.core.fs.BackNavigationResolver
import com.example.core.fs.BatchOperationSummary
import com.example.core.fs.BatchRenamePlanner
import com.example.core.fs.BatchRenameSpec
import com.example.core.fs.CategorySummary
import com.example.core.fs.ClipboardOp
import com.example.core.fs.ClipboardState
import com.example.core.fs.ConflictAction
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import com.example.core.fs.FileGroupMode
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.ImageFormatSniffer
import com.example.core.fs.MediaCategory
import com.example.core.fs.PackageInspectionSummary
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SearchFilter
import com.example.core.fs.SearchProgressState
import com.example.core.fs.SearchScope
import com.example.core.fs.SelectionHelper
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.SleepTimerMode
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.TrashEntry
import com.example.core.fs.ViewMode
import com.example.core.fs.ArchiveCompressionRunner
import com.example.core.fs.ArchiveFormat
import com.example.core.fs.ArchiveFormatSniffer
import com.example.core.fs.ArchivePasswordRequiredException
import com.example.core.fs.ArchiveWrongPasswordException
import com.example.core.fs.ChecksumAlgorithm
import com.example.core.fs.ChecksumFileEntry
import com.example.core.fs.ChecksumResult
import com.example.core.fs.ExtendedArchiveUtils
import com.example.core.fs.ExtendedTarCompression
import com.example.core.fs.FileSnapshot
import com.example.core.fs.LineEnding
import com.example.core.fs.LocalPlaylist
import com.example.core.fs.MetadataEntry
import com.example.core.fs.TarUtils
import com.example.core.fs.ZipProgressState
import com.example.core.fs.TextDocumentLoadResult
import com.example.core.fs.TextEncodingOption
import com.example.core.fs.ZipCompressionLevel
import com.example.core.fs.ZipEntryItem
import com.example.core.fs.ZipUtils
import com.example.data.AppPreferences
import com.example.data.ExternalUriResolver
import com.example.data.FileAssociationKey
import com.example.data.FileOpErrorMapper
import com.example.data.FileOpenMode
import com.example.data.FileOperationsRepository
import com.example.data.MediaCategoryRepository
import com.example.data.MediaThumbnailLoader
import com.example.data.PackageInspectorRepository
import com.example.core.fs.ExifPrivacyCleaner
import com.example.core.fs.FileConflictResolver
import com.example.data.SafDocumentEntry
import com.example.data.SafOperationsRepository
import com.example.data.SafTreeStatus
import com.example.data.SplitPackageInstaller
import com.example.data.StorageVolumesRepository
import com.example.data.TechnicalToolsRepository
import com.example.data.TempFileManager
import com.example.data.TrashRepository
import com.example.data.UserPrefs
import com.example.data.VaultRepository
import com.example.data.VaultUiState
import com.example.media.AudioControllerBridge
import com.example.service.AudioPlaybackState
import com.example.service.InstallSessionState
import com.example.service.PackageInstallReceiver
import com.example.ui.components.ArchiveOutputFormat
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

enum class ArchivePasswordAction {
    LIST,
    EXTRACT,
    OPEN_ENTRY
}

data class ArchivePasswordPrompt(
    val archivePath: String,
    val archiveName: String,
    val action: ArchivePasswordAction,
    val destinationDir: File? = null,
    val selectedPaths: Set<String> = emptySet(),
    val conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
    val entryName: String? = null,
    val isWrongPassword: Boolean = false
)

data class PendingOpenChoice(
    val item: FileItem,
    val siblings: List<FileItem>
)

data class PendingSharedSend(
    val uris: List<Uri>,
    val hintMime: String?,
    val initialSingleName: String? = null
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
    val searchFilter: SearchFilter = SearchFilter(),
    val searchProgress: SearchProgressState = SearchProgressState(),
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
    val trashLoaded: Boolean = false,
    val apps: List<AppEntry> = emptyList(),
    val appsLoaded: Boolean = false,
    val backupStatusMessage: String? = null,
    val packageFiles: List<PackageInspectionSummary> = emptyList(),
    val packageFilesLoaded: Boolean = false,
    val packageFilesLoading: Boolean = false,
    val inspectingPackage: PackageInspectionSummary? = null,
    val analysisReport: AnalysisReport? = null,
    val analysisProgress: AnalysisProgressState = AnalysisProgressState(),
    val isAnalyzing: Boolean = false,
    val archiveEntries: List<ZipEntryItem> = emptyList(),
    val archiveFormat: ArchiveFormat = ArchiveFormat.UNKNOWN,
    val archiveError: String? = null,
    val archivePasswordPrompt: ArchivePasswordPrompt? = null,
    val pendingOpenChoice: PendingOpenChoice? = null,
    val pendingSharedSend: PendingSharedSend? = null,
    val categoryHasMore: Boolean = false,
    val packageHasMore: Boolean = false,
    val thumbnailCacheBytes: Long = 0L,
    val cacheBreakdown: TempFileManager.CacheBreakdown = TempFileManager.CacheBreakdown(0L, 0L, 0L, 0L),
    val safTreeStatuses: List<SafTreeStatus> = emptyList(),
    val pendingVaultImportPaths: List<String> = emptyList()
) {
    val trashTotalBytes: Long get() = trashEntries.sumOf { it.size.coerceAtLeast(0L) }
}

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    val prefs = AppPreferences(application)
    val userPrefs: StateFlow<UserPrefs> = prefs.state
    private val audioBridge = AudioControllerBridge(application)
    val audioState: StateFlow<AudioPlaybackState> = audioBridge.state
    val audioDspStatus: StateFlow<AudioDspRuntimeStatus> = audioBridge.dspStatus
    val installState: StateFlow<InstallSessionState> = PackageInstallReceiver.state

    private val volumesRepo = StorageVolumesRepository(application)
    private val mediaRepo = MediaCategoryRepository(application)
    private val fileRepo = FileOperationsRepository(application)
    private val trashRepo = TrashRepository(application)
    private val packageInspector = PackageInspectorRepository(application)
    private val splitInstaller = SplitPackageInstaller(application)
    val safRepo = SafOperationsRepository(application)
    val techTools = TechnicalToolsRepository(application)
    val vaultRepo = VaultRepository(application)
    val vaultState: StateFlow<VaultUiState> = vaultRepo.state

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private var contentJob: Job? = null
    private var homeJob: Job? = null
    private var appsJob: Job? = null
    private var trashJob: Job? = null
    private val cacheMutex = Mutex()
    private var categoryLimit = 0
    private var packageLimit = 250
    private var searchJob: Job? = null
    private var packageFilesJob: Job? = null
    private var packageScanGeneration = 0
    private var analysisJob: Job? = null
    private var activeOpJob: Job? = null
    // Serialize compression through cancellation/cleanup, including rapid restarts.
    private val compressionMutex = Mutex()
    private var installJob: Job? = null
    private var returnScreenBeforeViewer: AppScreen? = null
    private var activePreviewTempFile: File? = null
    private val scrollPositions = object : LinkedHashMap<String, Pair<Int, Int>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, Int>>?): Boolean = size > 64
    }

    fun saveScrollPosition(folderPath: String, index: Int, offset: Int) {
        val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
        scrollPositions[key] = index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    fun getScrollPosition(folderPath: String): Pair<Int, Int> {
        val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
        return scrollPositions[key] ?: (0 to 0)
    }

    init {
        // Cold-start navigation reads permission before the first onResume.
        _uiState.update { it.copy(hasStoragePermission = checkStoragePermission()) }
        viewModelScope.launch {
            vaultRepo.state.collect { vs ->
                val pending = _uiState.value.pendingVaultImportPaths
                if (vs.isUnlocked && pending.isNotEmpty()) {
                    _uiState.update { it.copy(pendingVaultImportPaths = emptyList()) }
                    importFilesToVaultInternal(pending, moveAndDeleteOriginals = true)
                }
            }
        }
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
        val permissionChanged = granted != _uiState.value.hasStoragePermission
        _uiState.update { it.copy(hasStoragePermission = granted) }
        if (permissionChanged) {
            homeJob?.cancel()
            if (!granted) {
                contentJob?.cancel()
                searchJob?.cancel()
                cancelPackageFilesScan()
                _uiState.update { it.copy(browserItems = emptyList(), categoryItems = emptyList(),
                    searchResults = emptyList(), selectedPaths = emptySet(), isLoading = false,
                    recentFiles = emptyList(), categorySummaries = emptyMap(), packageFiles = emptyList(),
                    categoryHasMore = false, packageHasMore = false, packageFilesLoaded = false) }
            }
        }
        when (val current = _uiState.value.screen) {
            is AppScreen.Browser -> if (granted) refreshActiveList()
            is AppScreen.Apps -> loadApps(force = true)
            is AppScreen.Settings -> {
                refreshCacheMetrics()
                refreshSafTreeStatuses()
            }
            is AppScreen.Category -> if (granted && permissionChanged) loadCategory(current.category)
            else -> Unit
        }
        if (_uiState.value.screen !is AppScreen.Home && !permissionChanged && _uiState.value.volumes.isNotEmpty()) return
        if (homeJob?.isActive == true) return
        homeJob = viewModelScope.launch {
            val volumes = volumesRepo.loadVolumes()
            val safStatuses = withContext(Dispatchers.IO) {
                userPrefs.value.safTreeUris.map { safRepo.inspectTreeStatus(it) }
            }
            ensureActive()
            _uiState.update { it.copy(volumes = volumes, safTreeStatuses = safStatuses) }
            if (!granted || _uiState.value.screen !is AppScreen.Home) return@launch
            loadApps()
            loadTrash()
            val showHidden = userPrefs.value.showHidden
            val summaries = mediaRepo.loadCategorySummaries(showHidden = showHidden)
            val recent = mediaRepo.loadRecentFiles(limit = 10, showHidden = showHidden)
            ensureActive()
            _uiState.update { it.copy(categorySummaries = summaries, recentFiles = recent) }
        }
    }

    fun navigateTo(screen: AppScreen) {
        val prev = _uiState.value.screen
        if (screen is AppScreen.ImageViewer || screen is AppScreen.VideoPlayer ||
            screen is AppScreen.AudioPlayer || screen is AppScreen.TextEditor ||
            screen is AppScreen.ArchiveViewer || screen is AppScreen.PdfViewer ||
            screen is AppScreen.HexViewer || screen is AppScreen.Compare ||
            screen is AppScreen.EpubViewer || screen is AppScreen.OfficePreview
        ) {
            if (prev !is AppScreen.ImageViewer && prev !is AppScreen.VideoPlayer &&
                prev !is AppScreen.AudioPlayer && prev !is AppScreen.TextEditor &&
                prev !is AppScreen.ArchiveViewer && prev !is AppScreen.PdfViewer &&
                prev !is AppScreen.HexViewer && prev !is AppScreen.Compare &&
                prev !is AppScreen.EpubViewer && prev !is AppScreen.OfficePreview
            ) {
                returnScreenBeforeViewer = prev
            }
        }
        if (prev is AppScreen.Apps && screen !is AppScreen.Apps) cancelPackageFilesScan()
        if (prev is AppScreen.Analysis && screen !is AppScreen.Analysis) {
            cancelAnalysis()
        }
        if (screen != prev) {
            contentJob?.cancel()
            if (prev is AppScreen.Home && _uiState.value.volumes.isNotEmpty()) homeJob?.cancel()
            categoryLimit = 0
        }
        if (screen != prev && searchJob?.isActive == true) {
            searchJob?.cancel()
            searchJob = null
        }
        _uiState.value = _uiState.value.copy(
            screen = screen,
            isLoading = false,
            categoryHasMore = false,
            browserItems = if (screen != prev && screen is AppScreen.Browser) emptyList() else _uiState.value.browserItems,
            categoryItems = if (screen != prev && screen is AppScreen.Category) emptyList() else _uiState.value.categoryItems,
            selectedPaths = emptySet(),
            isSearchOpen = false,
            searchQuery = "",
            searchFilter = SearchFilter(includeHidden = userPrefs.value.showHidden),
            searchProgress = SearchProgressState(),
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
            is AppScreen.Vault -> vaultRepo.refreshInitializedFlag()
            is AppScreen.Analysis -> {
                if (_uiState.value.analysisReport == null && !_uiState.value.isAnalyzing) {
                    runStorageAnalysis()
                }
            }
            is AppScreen.ArchiveViewer -> loadArchive(screen.path)
            is AppScreen.Settings -> refreshCacheMetrics()
            else -> Unit
        }
    }

    fun openStorage(volume: StorageVolumeInfo) {
        navigateTo(AppScreen.Browser(path = volume.path, rootPath = volume.path))
    }

    fun openBookmark(path: String) {
        val target = File(path)
        if (target.exists() && target.isFile) {
            openItem(
                FileItem(
                    path = target.absolutePath,
                    name = target.name,
                    isDirectory = false,
                    size = target.length().coerceAtLeast(0L),
                    lastModified = target.lastModified(),
                    kind = FileTypeClassifier.classify(target),
                    isHidden = target.isHidden || target.name.startsWith("."),
                    canRead = target.canRead(),
                    canWrite = target.canWrite(),
                    canExecute = target.canExecute()
                ),
                emptyList()
            )
        } else {
            openFolderInBrowser(path)
        }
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
            screen is AppScreen.ArchiveViewer || screen is AppScreen.PdfViewer ||
            screen is AppScreen.HexViewer || screen is AppScreen.Compare ||
            screen is AppScreen.EpubViewer || screen is AppScreen.OfficePreview
        ) {
            activePreviewTempFile?.let { tmp ->
                TempFileManager.releaseTempFile(getApplication(), tmp)
                activePreviewTempFile = null
            }
            val target = returnScreenBeforeViewer ?: AppScreen.Home
            if (target is AppScreen.Vault) {
                vaultRepo.wipePreviewTempFiles()
            }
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

    // All screen transitions and publications run on Main. A canceled IO request
    // must not publish even if a repository caught its CancellationException.
    private fun <T> loadContent(read: suspend () -> T, publish: (BrowserUiState, T) -> BrowserUiState) {
        contentJob?.cancel()
        val owner = _uiState.value.screen
        contentJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val result = read()
                ensureActive()
                if (_uiState.value.screen == owner) _uiState.update { publish(it, result).copy(isLoading = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                if (_uiState.value.screen == owner) {
                    val message = FileOpErrorMapper.toMessage(getApplication(), error)
                    _uiState.update { it.copy(isLoading = false, errorMessage = message, toastMessage = message,
                        browserItems = if (owner is AppScreen.Browser) emptyList() else it.browserItems,
                        categoryItems = if (owner is AppScreen.Category) emptyList() else it.categoryItems) }
                }
            }
        }
    }

    fun loadDirectory(path: String) {
        if ((_uiState.value.screen as? AppScreen.Browser)?.path != path) return
        val p = userPrefs.value
        val sort = p.effectiveSortFor(path)
        loadContent({
            fileRepo.listDirectory(path, p.showHidden, sort.field, sort.order).getOrThrow()
        }) { state, items -> state.copy(browserItems = items) }
    }

    fun loadCategory(category: MediaCategory, more: Boolean = false) {
        if ((_uiState.value.screen as? AppScreen.Category)?.category != category) return
        val page = when (category) {
            MediaCategory.NEW_FILES -> 400
            MediaCategory.DOWNLOADS -> 600
            else -> 0
        }
        if (more && (_uiState.value.isLoading || !_uiState.value.categoryHasMore)) return
        val limit = if (more) categoryLimit + page else maxOf(categoryLimit, page)
        val p = userPrefs.value
        loadContent({
            val items = mediaRepo.loadCategoryItems(category, p.showHidden, if (page > 0) limit + 1 else null)
            val window = if (page > 0) items.take(limit) else items
            val sorted = withContext(Dispatchers.Default) { fileRepo.sortItems(window, p.sortField, p.sortOrder) }
            sorted to (page > 0 && items.size > limit)
        }) { state, result ->
            state.copy(categoryItems = result.first, categoryHasMore = result.second)
        }
        categoryLimit = limit
    }

    fun loadTrash() {
        trashJob?.cancel()
        trashJob = viewModelScope.launch {
            val entries = trashRepo.listEntries()
            ensureActive()
            _uiState.update { it.copy(trashEntries = entries, trashLoaded = true) }
        }
    }

    fun loadApps(force: Boolean = false) {
        if (appsJob?.isActive == true && !force) return
        if (!force && _uiState.value.appsLoaded) return
        appsJob?.cancel()
        appsJob = viewModelScope.launch {
            try {
                val list = fileRepo.loadInstalledApps()
                ensureActive()
                _uiState.update { it.copy(apps = list, appsLoaded = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                _uiState.update { it.copy(appsLoaded = true, toastMessage = FileOpErrorMapper.toMessage(getApplication(), error)) }
            }
        }
    }

    fun loadPackageFiles(force: Boolean = false, more: Boolean = false) {
        if (packageFilesJob?.isActive == true || (_uiState.value.packageFilesLoaded && !force && !more)) return
        if (more && !_uiState.value.packageHasMore) return
        if (force) packageLimit = 250
        if (more) packageLimit += 250
        val limit = packageLimit
        val previous = if (more) _uiState.value.packageFiles else emptyList()
        val generation = ++packageScanGeneration
        _uiState.update { it.copy(packageFilesLoading = true, packageFilesLoaded = false) }
        packageFilesJob = viewModelScope.launch {
            try {
                var hasMore = false
                val list = packageInspector.discoverPackageFiles(limit, previous, { hasMore = it }) { partial ->
                    withContext(Dispatchers.Main.immediate) {
                        if (generation == packageScanGeneration) _uiState.update { it.copy(packageFiles = partial) }
                    }
                }
                if (generation == packageScanGeneration) {
                    _uiState.update { it.copy(packageFiles = list, packageFilesLoaded = true, packageHasMore = hasMore) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showToast(getApplication<Application>().getString(R.string.pkg_scan_failed))
            } finally {
                if (generation == packageScanGeneration) _uiState.update { it.copy(packageFilesLoading = false) }
            }
        }
    }

    fun cancelPackageFilesScan() {
        if (packageFilesJob?.isActive != true) return
        packageScanGeneration++
        packageFilesJob?.cancel()
        packageFilesJob = null
        _uiState.update { it.copy(packageFilesLoading = false) }
    }

    fun inspectPackageFile(path: String) {
        PackageInstallReceiver.resetToIdle()
        viewModelScope.launch {
            val summary = packageInspector.inspectPackageFile(path)
            _uiState.value = _uiState.value.copy(inspectingPackage = summary)
        }
    }

    fun inspectInstalledApp(app: AppEntry) {
        PackageInstallReceiver.resetToIdle()
        viewModelScope.launch {
            val summary = packageInspector.inspectInstalledApp(app)
            _uiState.value = _uiState.value.copy(inspectingPackage = summary)
        }
    }

    fun dismissPackageInspector() {
        _uiState.value = _uiState.value.copy(inspectingPackage = null)
        if (installState.value !is InstallSessionState.Preparing &&
            installState.value !is InstallSessionState.WaitingUserConfirmation
        ) {
            PackageInstallReceiver.resetToIdle()
        }
    }

    fun canRequestPackageInstalls(): Boolean = splitInstaller.canRequestPackageInstalls()

    fun installLegacyApk(path: String) {
        val ctx = getApplication<Application>()
        if (!splitInstaller.canRequestPackageInstalls()) {
            requestUnknownSourcesPermission()
            return
        }
        splitInstaller.launchLegacySingleApkInstall(path)
            .onSuccess {
                _uiState.value = _uiState.value.copy(
                    inspectingPackage = null,
                    appsLoaded = false,
                    packageFilesLoaded = false
                )
            }
            .onFailure {
                showToast(ctx.getString(R.string.msg_no_app_to_open))
            }
    }

    fun installSplitContainer(summary: PackageInspectionSummary) {
        if (!splitInstaller.canRequestPackageInstalls()) {
            requestUnknownSourcesPermission()
            return
        }
        installJob?.cancel()
        installJob = viewModelScope.launch {
            splitInstaller.installSplitContainer(summary, packageInspector)
        }
    }

    fun cancelSplitInstall() {
        val label = _uiState.value.inspectingPackage?.displayName.orEmpty()
        installJob?.cancel()
        installJob = null
        splitInstaller.cancelActiveSession(label)
    }

    fun requestUnknownSourcesPermission() {
        val ctx = getApplication<Application>()
        runCatching {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.fromParts("package", ctx.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }.onFailure {
            showToast(ctx.getString(R.string.pkg_allow_unknown_sources))
        }
    }

    fun runStorageAnalysis() {
        analysisJob?.cancel()
        val roots = _uiState.value.volumes
            .map { it.path to it.label }
            .ifEmpty {
                val primary = Environment.getExternalStorageDirectory().absolutePath
                listOf(primary to getApplication<Application>().getString(R.string.main_storage))
            }
        analysisJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isAnalyzing = true,
                analysisProgress = AnalysisProgressState(phase = com.example.core.fs.AnalysisPhase.SCANNING_FILES)
            )
            try {
                val report = fileRepo.analyzeStorage(roots = roots, oldThresholdDays = 180) { progress ->
                    _uiState.value = _uiState.value.copy(analysisProgress = progress)
                }
                _uiState.value = _uiState.value.copy(
                    analysisReport = report,
                    isAnalyzing = false
                )
            } catch (_: CancellationException) {
                _uiState.value = _uiState.value.copy(
                    isAnalyzing = false,
                    analysisProgress = AnalysisProgressState()
                )
            } finally {
                analysisJob = null
            }
        }
    }

    fun cancelAnalysis() {
        if (analysisJob?.isActive == true) {
            analysisJob?.cancel()
            analysisJob = null
        }
        _uiState.value = _uiState.value.copy(
            isAnalyzing = false,
            analysisProgress = AnalysisProgressState()
        )
    }

    fun deleteAnalysisItems(paths: List<String>, permanent: Boolean) {
        if (paths.isEmpty()) return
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
                val removed = paths.toSet()
                val current = _uiState.value.analysisReport
                if (current != null) {
                    val updatedDupes = current.duplicateGroups.mapNotNull { g ->
                        val left = g.files.filterNot { it.path in removed }
                        if (left.size >= 2) g.copy(files = left) else null
                    }
                    _uiState.value = _uiState.value.copy(
                        analysisReport = current.copy(
                            largestFiles = current.largestFiles.filterNot { it.path in removed },
                            emptyFolders = current.emptyFolders.filterNot { it.path in removed },
                            emptyFiles = current.emptyFiles.filterNot { it.path in removed },
                            oldFiles = current.oldFiles.filterNot { it.path in removed },
                            duplicateGroups = updatedDupes
                        )
                    )
                }
                val pluralRes = if (deletePermanently) R.plurals.permanently_deleted_count else R.plurals.trashed_count
                showToast(ctx.resources.getQuantityString(pluralRes, count, count))
                refreshPermissionAndHome()
            }.onFailure { err ->
                showToast(FileOpErrorMapper.toMessage(ctx, err))
            }
        }
    }

    fun cleanEmptyFolders(folders: List<FileItem>) {
        viewModelScope.launch {
            val files = folders.map { File(it.path) }.filter { it.isDirectory && it.list()?.isEmpty() == true }
            fileRepo.deletePermanently(files)
            val removed = files.map { it.absolutePath }.toSet()
            val current = _uiState.value.analysisReport
            if (current != null) {
                _uiState.value = _uiState.value.copy(
                    analysisReport = current.copy(emptyFolders = current.emptyFolders.filterNot { it.path in removed })
                )
            }
            val ctx = getApplication<Application>()
            showToast(ctx.resources.getQuantityString(R.plurals.cleaned_empty_count, files.size, files.size))
        }
    }

    fun loadArchive(path: String, password: CharArray? = null) {
        val pwCopy = password?.copyOf()
        password?.fill('\u0000')
        if ((_uiState.value.screen as? AppScreen.ArchiveViewer)?.path != path) {
            pwCopy?.fill('\u0000')
            return
        }
        contentJob?.cancel()
        contentJob = viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(
                    isLoading = true,
                    archiveError = null,
                    archiveEntries = emptyList(),
                    archiveFormat = ArchiveFormat.UNKNOWN
                )
                val file = File(path)
                val ctx = getApplication<Application>()
                val format = withContext(Dispatchers.IO) { ArchiveFormatSniffer.sniffFile(file) }
                if (format.canList) {
                    val listResult = when (format) {
                        ArchiveFormat.TAR -> TarUtils.listEntries(file, isGzipCompressed = false)
                        ArchiveFormat.TAR_GZ -> TarUtils.listEntries(file, isGzipCompressed = true)
                        ArchiveFormat.TAR_BZ2 -> ExtendedArchiveUtils.listCompressedTar(
                            file, ExtendedTarCompression.BZIP2, ctx.cacheDir
                        )
                        ArchiveFormat.TAR_XZ -> ExtendedArchiveUtils.listCompressedTar(
                            file, ExtendedTarCompression.XZ, ctx.cacheDir
                        )
                        ArchiveFormat.SEVEN_ZIP -> ExtendedArchiveUtils.list7z(file, pwCopy)
                        ArchiveFormat.RAR -> ExtendedArchiveUtils.listRar(file, pwCopy)
                        else -> ZipUtils.listEntries(file)
                    }
                    ensureActive()
                    listResult
                        .onSuccess { list ->
                            _uiState.value = _uiState.value.copy(
                                archiveEntries = list,
                                archiveFormat = format,
                                isLoading = false,
                                archivePasswordPrompt = null
                            )
                        }
                        .onFailure { err ->
                            when (err) {
                                is ArchivePasswordRequiredException, is ArchiveWrongPasswordException -> {
                                    _uiState.value = _uiState.value.copy(
                                        archiveEntries = emptyList(),
                                        archiveFormat = format,
                                        isLoading = false,
                                        archivePasswordPrompt = ArchivePasswordPrompt(
                                            archivePath = path,
                                            archiveName = file.name,
                                            action = ArchivePasswordAction.LIST,
                                            isWrongPassword = err is ArchiveWrongPasswordException
                                        )
                                    )
                                }
                                else -> {
                                    _uiState.value = _uiState.value.copy(
                                        archiveEntries = emptyList(),
                                        archiveFormat = format,
                                        archiveError = FileOpErrorMapper.toMessage(ctx, err),
                                        isLoading = false
                                    )
                                }
                            }
                        }
                } else {
                    _uiState.value = _uiState.value.copy(
                        archiveEntries = emptyList(),
                        archiveFormat = format,
                        archiveError = null,
                        isLoading = false
                    )
                }
            } finally {
                pwCopy?.fill('\u0000')
            }
        }
    }

    fun submitArchivePassword(password: CharArray) {
        val prompt = _uiState.value.archivePasswordPrompt ?: run {
            password.fill('\u0000')
            return
        }
        _uiState.value = _uiState.value.copy(archivePasswordPrompt = null)
        when (prompt.action) {
            ArchivePasswordAction.LIST -> loadArchive(prompt.archivePath, password)
            ArchivePasswordAction.EXTRACT -> {
                val dest = prompt.destinationDir ?: run {
                    password.fill('\u0000')
                    return
                }
                extractArchiveTo(prompt.archivePath, dest, prompt.selectedPaths, prompt.conflictAction, password)
            }
            ArchivePasswordAction.OPEN_ENTRY -> {
                val entry = prompt.entryName ?: run {
                    password.fill('\u0000')
                    return
                }
                openArchiveEntry(prompt.archivePath, entry, password)
            }
        }
    }

    fun dismissArchivePassword() {
        _uiState.value = _uiState.value.copy(archivePasswordPrompt = null)
    }

    fun extractArchive(archivePath: String, intoSubfolder: Boolean) {
        val archive = File(archivePath)
        val parent = archive.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dest = if (intoSubfolder) File(parent, archive.nameWithoutExtension) else parent
        extractArchiveTo(
            archivePath = archivePath,
            destinationDir = dest,
            selectedPaths = emptySet(),
            conflictAction = ConflictAction.KEEP_BOTH
        )
    }

    fun extractArchiveTo(
        archivePath: String,
        destinationDir: File,
        selectedPaths: Set<String> = emptySet(),
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH,
        password: CharArray? = null
    ) {
        val pwCopy = password?.copyOf()
        password?.fill('\u0000')
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val archive = File(archivePath)
            val ctx = getApplication<Application>()
            val detected = withContext(Dispatchers.IO) { ArchiveFormatSniffer.sniffFile(archive) }
            if (detected != ArchiveFormat.UNKNOWN && !detected.canExtract) {
                pwCopy?.fill('\u0000')
                showToast(ctx.getString(R.string.archive_unsupported_format, detected.displayLabel))
                return@launch
            }
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_extracting))
            try {
                val lower = archive.name.lowercase()
                val onProgress: (ZipProgressState) -> Unit = { p ->
                    val bytesLabel = FileTypeClassifier.formatBytes(p.bytesProcessed)
                    _uiState.value = _uiState.value.copy(
                        busyMessage = "${ctx.getString(R.string.msg_extracting)} (${p.completedItems} · $bytesLabel)"
                    )
                }
                val handleExtractFailure: (Throwable) -> Unit = { err ->
                    if (err is CancellationException) throw err
                    when (err) {
                        is ArchivePasswordRequiredException, is ArchiveWrongPasswordException -> {
                            _uiState.value = _uiState.value.copy(
                                archivePasswordPrompt = ArchivePasswordPrompt(
                                    archivePath = archivePath,
                                    archiveName = archive.name,
                                    action = ArchivePasswordAction.EXTRACT,
                                    destinationDir = destinationDir,
                                    selectedPaths = selectedPaths,
                                    conflictAction = conflictAction,
                                    isWrongPassword = err is ArchiveWrongPasswordException
                                )
                            )
                        }
                        else -> showToast(FileOpErrorMapper.toMessage(ctx, err))
                    }
                }

                when {
                    detected == ArchiveFormat.SEVEN_ZIP -> {
                        ExtendedArchiveUtils.extract7z(
                            file = archive,
                            destinationDir = destinationDir,
                            selectedPaths = selectedPaths,
                            conflictAction = conflictAction,
                            password = pwCopy,
                            onProgress = onProgress,
                            checkActive = { coroutineContext.ensureActive() }
                        ).onSuccess { count ->
                            showToast(ctx.resources.getQuantityString(R.plurals.extracted_count, count, count))
                            openFolderInBrowser(destinationDir.absolutePath)
                        }.onFailure(handleExtractFailure)
                    }
                    detected == ArchiveFormat.RAR -> {
                        ExtendedArchiveUtils.extractRar(
                            file = archive,
                            destinationDir = destinationDir,
                            selectedPaths = selectedPaths,
                            conflictAction = conflictAction,
                            password = pwCopy,
                            onProgress = onProgress,
                            checkActive = { coroutineContext.ensureActive() }
                        ).onSuccess { count ->
                            showToast(ctx.resources.getQuantityString(R.plurals.extracted_count, count, count))
                            openFolderInBrowser(destinationDir.absolutePath)
                        }.onFailure(handleExtractFailure)
                    }
                    detected == ArchiveFormat.TAR_BZ2 || detected == ArchiveFormat.TAR_XZ -> {
                        val comp = if (detected == ArchiveFormat.TAR_BZ2) ExtendedTarCompression.BZIP2 else ExtendedTarCompression.XZ
                        ExtendedArchiveUtils.extractCompressedTar(
                            archiveFile = archive,
                            compression = comp,
                            destinationDir = destinationDir,
                            tempCacheDir = ctx.cacheDir,
                            selectedPaths = selectedPaths,
                            conflictAction = conflictAction,
                            onProgress = onProgress,
                            checkActive = { coroutineContext.ensureActive() }
                        ).onSuccess { count ->
                            showToast(ctx.resources.getQuantityString(R.plurals.extracted_count, count, count))
                            openFolderInBrowser(destinationDir.absolutePath)
                        }.onFailure(handleExtractFailure)
                    }
                    detected == ArchiveFormat.BZIP2 || detected == ArchiveFormat.XZ -> {
                        val comp = if (detected == ArchiveFormat.BZIP2) ExtendedTarCompression.BZIP2 else ExtendedTarCompression.XZ
                        ExtendedArchiveUtils.extractCompressedStream(
                            archiveFile = archive,
                            destinationDir = destinationDir,
                            compression = comp,
                            checkActive = { coroutineContext.ensureActive() }
                        ).onSuccess { out ->
                            showToast(ctx.getString(R.string.msg_created_item, out.name))
                            openFolderInBrowser(destinationDir.absolutePath)
                        }.onFailure(handleExtractFailure)
                    }
                    detected == ArchiveFormat.TAR || detected == ArchiveFormat.TAR_GZ -> {
                        val isGzip = detected == ArchiveFormat.TAR_GZ
                        TarUtils.extractEntries(
                            archiveFile = archive,
                            selectedPaths = selectedPaths,
                            destinationDir = destinationDir,
                            isGzipCompressed = isGzip,
                            conflictAction = conflictAction,
                            onProgress = onProgress,
                            checkActive = { coroutineContext.ensureActive() }
                        ).onSuccess { count ->
                            showToast(ctx.resources.getQuantityString(R.plurals.extracted_count, count, count))
                            openFolderInBrowser(destinationDir.absolutePath)
                        }.onFailure(handleExtractFailure)
                    }
                    detected == ArchiveFormat.GZIP || (lower.endsWith(".gz") && !lower.endsWith(".tar.gz") && !lower.endsWith(".tgz")) -> {
                        ZipUtils.extractGzip(archive, destinationDir, checkActive = { coroutineContext.ensureActive() })
                            .onSuccess { out ->
                                showToast(ctx.getString(R.string.msg_created_item, out.name))
                                openFolderInBrowser(destinationDir.absolutePath)
                            }
                            .onFailure(handleExtractFailure)
                    }
                    else -> {
                        ZipUtils.extractEntries(
                            archiveFile = archive,
                            selectedPaths = selectedPaths,
                            destinationDir = destinationDir,
                            conflictAction = conflictAction,
                            onProgress = onProgress,
                            checkActive = { coroutineContext.ensureActive() },
                            password = pwCopy
                        ).onSuccess { count ->
                            showToast(ctx.resources.getQuantityString(R.plurals.extracted_count, count, count))
                            openFolderInBrowser(destinationDir.absolutePath)
                        }.onFailure(handleExtractFailure)
                    }
                }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
            } finally {
                pwCopy?.fill('\u0000')
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun openArchiveEntry(archivePath: String, entryName: String, password: CharArray? = null) {
        val pwCopy = password?.copyOf()
        password?.fill('\u0000')
        val ctx = getApplication<Application>()
        val entryLeaf = entryName.replace('\\', '/').trimEnd('/').substringAfterLast('/')
        if (entryLeaf.isBlank()) {
            pwCopy?.fill('\u0000')
            return
        }
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_extracting))
            try {
                val targetTemp = TempFileManager.allocateTempFile(ctx, TempFileManager.DIR_ARCHIVE_PREVIEW, entryLeaf)
                val archiveFile = File(archivePath)
                val detected = withContext(Dispatchers.IO) { ArchiveFormatSniffer.sniffFile(archiveFile) }
                val extractRes = when (detected) {
                    ArchiveFormat.SEVEN_ZIP -> ExtendedArchiveUtils.extractSingle7zToTemp(
                        file = archiveFile,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        password = pwCopy,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    ArchiveFormat.RAR -> ExtendedArchiveUtils.extractSingleRarToTemp(
                        file = archiveFile,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        password = pwCopy,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    ArchiveFormat.TAR -> TarUtils.extractSingleToTemp(
                        archiveFile = archiveFile,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        isGzipCompressed = false,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    ArchiveFormat.TAR_GZ -> TarUtils.extractSingleToTemp(
                        archiveFile = archiveFile,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        isGzipCompressed = true,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    ArchiveFormat.TAR_BZ2 -> ExtendedArchiveUtils.extractSingleCompressedTarToTemp(
                        archiveFile = archiveFile,
                        compression = ExtendedTarCompression.BZIP2,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    ArchiveFormat.TAR_XZ -> ExtendedArchiveUtils.extractSingleCompressedTarToTemp(
                        archiveFile = archiveFile,
                        compression = ExtendedTarCompression.XZ,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    else -> ZipUtils.extractSingleToTemp(
                        archiveFile = archiveFile,
                        entryName = entryName,
                        targetTempFile = targetTemp,
                        checkActive = { coroutineContext.ensureActive() },
                        password = pwCopy
                    )
                }
                extractRes.onSuccess { extracted ->
                    activePreviewTempFile = extracted
                    val kind = FileTypeClassifier.classify(entryLeaf, false)
                    val item = FileItem(
                        path = extracted.absolutePath,
                        name = entryLeaf,
                        isDirectory = false,
                        size = extracted.length(),
                        lastModified = extracted.lastModified(),
                        kind = kind,
                        canRead = true,
                        canWrite = false
                    )
                    openItem(item, listOf(item))
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    when (err) {
                        is ArchivePasswordRequiredException, is ArchiveWrongPasswordException -> {
                            _uiState.value = _uiState.value.copy(
                                archivePasswordPrompt = ArchivePasswordPrompt(
                                    archivePath = archivePath,
                                    archiveName = archiveFile.name,
                                    action = ArchivePasswordAction.OPEN_ENTRY,
                                    entryName = entryName,
                                    isWrongPassword = err is ArchiveWrongPasswordException
                                )
                            )
                        }
                        else -> showToast(FileOpErrorMapper.toMessage(ctx, err))
                    }
                }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
            } finally {
                pwCopy?.fill('\u0000')
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun addFilesToZipArchive(archivePath: String, targetFolderPrefix: String, files: List<File>) {
        if (files.isEmpty()) return
        val ctx = getApplication<Application>()
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_compressing))
            try {
                val res = withContext(Dispatchers.IO) {
                    ZipUtils.addFilesToArchive(
                        archiveFile = File(archivePath),
                        sources = files,
                        targetDirInZip = targetFolderPrefix,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                }
                res.onSuccess { added ->
                    showToast(ctx.getString(R.string.archive_updated_toast, added))
                    loadArchive(archivePath)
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

    fun removeEntriesFromZipArchive(archivePath: String, selectedPaths: Set<String>) {
        if (selectedPaths.isEmpty()) return
        val ctx = getApplication<Application>()
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_compressing))
            try {
                val res = withContext(Dispatchers.IO) {
                    ZipUtils.removeEntriesFromArchive(
                        archiveFile = File(archivePath),
                        selectedPaths = selectedPaths,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                }
                res.onSuccess { removed ->
                    showToast(ctx.getString(R.string.archive_updated_toast, removed))
                    loadArchive(archivePath)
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

    fun setSearchOpen(open: Boolean) {
        if (!open) {
            searchJob?.cancel()
            searchJob = null
        }
        _uiState.value = _uiState.value.copy(
            isSearchOpen = open,
            searchQuery = if (open) _uiState.value.searchQuery else "",
            searchFilter = if (open) _uiState.value.searchFilter.copy(includeHidden = userPrefs.value.showHidden)
            else SearchFilter(includeHidden = userPrefs.value.showHidden),
            searchProgress = SearchProgressState(),
            searchResults = if (open) _uiState.value.searchResults else emptyList()
        )
    }

    fun updateSearchQuery(query: String) {
        val nextFilter = _uiState.value.searchFilter.copy(query = query)
        updateSearchFilter(nextFilter)
    }

    fun updateSearchFilter(filter: SearchFilter) {
        _uiState.value = _uiState.value.copy(
            searchQuery = filter.query,
            searchFilter = filter
        )
        runSearch(filter)
    }

    fun submitSearchQuery(query: String) {
        if (query.trim().length >= 2) {
            prefs.recordSearchQuery(query)
        }
        updateSearchQuery(query)
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        _uiState.value = _uiState.value.copy(
            searchProgress = _uiState.value.searchProgress.copy(isSearching = false)
        )
    }

    fun removeSearchHistoryItem(query: String) = prefs.removeSearchHistoryItem(query)
    fun clearSearchHistory() = prefs.clearSearchHistory()

    private fun runSearch(filter: SearchFilter) {
        searchJob?.cancel()
        searchJob = null
        if (!filter.hasActiveCriteria()) {
            _uiState.value = _uiState.value.copy(
                searchResults = emptyList(),
                searchProgress = SearchProgressState()
            )
            return
        }
        val screen = _uiState.value.screen
        if (screen !is AppScreen.Browser) return
        val roots = when (filter.scope) {
            SearchScope.ALL_ACCESSIBLE_STORAGE -> _uiState.value.volumes.map { it.path }.ifEmpty { listOf(screen.rootPath) }
            else -> listOf(screen.path)
        }
        searchJob = viewModelScope.launch {
            fileRepo.searchFilesProgressive(roots = roots, filter = filter).collect { progress ->
                _uiState.value = _uiState.value.copy(
                    searchResults = progress.results,
                    searchProgress = progress
                )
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

    fun invertSelection(visiblePaths: List<String>) {
        _uiState.value = _uiState.value.copy(
            selectedPaths = SelectionHelper.invert(visiblePaths, _uiState.value.selectedPaths)
        )
    }

    fun selectByExtension(visibleItems: List<FileItem>, extension: String) {
        val matched = SelectionHelper.selectByExtension(visibleItems, extension)
        _uiState.value = _uiState.value.copy(selectedPaths = matched)
        val ctx = getApplication<Application>()
        showToast(ctx.resources.getQuantityString(R.plurals.selected_count, matched.size, matched.size))
    }

    fun selectByCategory(visibleItems: List<FileItem>, kind: FileKind) {
        val matched = SelectionHelper.selectByCategory(visibleItems, kind)
        _uiState.value = _uiState.value.copy(selectedPaths = matched)
        val ctx = getApplication<Application>()
        showToast(ctx.resources.getQuantityString(R.plurals.selected_count, matched.size, matched.size))
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedPaths = emptySet())
    }

    fun setSort(field: SortField, order: SortOrder, folderPath: String? = null) {
        prefs.setSort(field, order, folderPath)
        when (val s = _uiState.value.screen) {
            is AppScreen.Browser -> {
                loadDirectory(s.path)
                if (_uiState.value.isSearchOpen && _uiState.value.searchFilter.hasActiveCriteria()) {
                    val nextFilter = _uiState.value.searchFilter.copy(sortField = field, sortOrder = order)
                    _uiState.value = _uiState.value.copy(
                        searchFilter = nextFilter,
                        searchResults = fileRepo.sortItems(_uiState.value.searchResults, field, order)
                    )
                }
            }
            is AppScreen.Category -> _uiState.value = _uiState.value.copy(
                categoryItems = fileRepo.sortItems(_uiState.value.categoryItems, field, order)
            )
            else -> Unit
        }
    }

    fun resetFolderSort(folderPath: String) {
        prefs.resetFolderSort(folderPath)
        loadDirectory(folderPath)
    }

    fun setGroupMode(mode: FileGroupMode) {
        prefs.setGroupMode(mode)
    }

    fun setViewMode(mode: ViewMode, folderPath: String? = null) {
        prefs.setViewMode(mode, folderPath)
    }

    fun updateDisplaySettings(settings: DisplaySettings, folderPath: String? = null) {
        prefs.updateDisplaySettings(settings, folderPath)
    }

    fun resetDisplaySettings(folderPath: String? = null) {
        prefs.resetDisplaySettings(folderPath)
    }

    fun setShowHidden(show: Boolean) {
        prefs.setShowHidden(show)
        when (val s = _uiState.value.screen) {
            is AppScreen.Browser -> {
                loadDirectory(s.path)
                if (_uiState.value.isSearchOpen && _uiState.value.searchFilter.hasActiveCriteria()) {
                    updateSearchFilter(_uiState.value.searchFilter.copy(includeHidden = show))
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

    fun executeBatchRename(items: List<FileItem>, spec: BatchRenameSpec) {
        if (items.isEmpty()) return
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.batch_rename_running))
            try {
                val existingByParent = withContext(Dispatchers.IO) {
                    items.mapNotNull { File(it.path).parent }.distinct().associateWith { parentPath ->
                        File(parentPath).list().orEmpty().toSet()
                    }
                }
                val previews = BatchRenamePlanner.buildPreview(items, spec, existingByParent)
                if (BatchRenamePlanner.hasBlockingErrors(previews)) {
                    showToast(ctx.getString(R.string.batch_rename_err_blocking))
                    return@launch
                }
                val steps = BatchRenamePlanner.buildExecutionPlan(previews)
                val unchanged = previews.count { !it.isChanged }
                val res = fileRepo.executeBatchRename(steps, unchanged)
                if (res.firstError != null) {
                    val errText = FileOpErrorMapper.toMessage(ctx, res.firstError)
                    showToast(ctx.getString(R.string.batch_rename_rolled_back, res.rolledBackCount, errText))
                } else {
                    clearSelection()
                    refreshActiveList()
                    showToast(ctx.resources.getQuantityString(R.plurals.batch_renamed_count, res.renamedCount, res.renamedCount))
                }
            } catch (_: CancellationException) {
                showToast(ctx.getString(R.string.err_cancelled))
                refreshActiveList()
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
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

    fun copyOrMoveItemsTo(paths: List<String>, destDir: File, move: Boolean) {
        if (paths.isEmpty()) return
        clearSelection()
        executeBatchCopyMove(
            remaining = paths.map { File(it) },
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
                val summary = BatchOperationSummary(
                    total = done + skipped + failedPaths.size,
                    succeeded = done,
                    skipped = skipped,
                    failedPaths = failedPaths,
                    firstError = firstError
                )
                val baseMsg = ctx.resources.getQuantityString(
                    if (move) R.plurals.moved_count else R.plurals.copied_count,
                    summary.succeeded,
                    summary.succeeded
                )
                val summaryMsg = when {
                    summary.hasFailures -> {
                        val errText = FileOpErrorMapper.toMessage(ctx, summary.firstError ?: FileOpError.IoFailure)
                        ctx.getString(R.string.msg_partial_result, baseMsg, summary.failedCount, errText)
                    }
                    summary.skipped > 0 -> ctx.getString(R.string.msg_skipped_suffix, baseMsg, summary.skipped)
                    else -> baseMsg
                }
                val nextClipboard = if (summary.hasFailures) {
                    _uiState.value.clipboard?.copy(paths = summary.failedPaths)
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
        compressItemsAdvanced(paths, firstParent.absolutePath, archiveName, ZipCompressionLevel.BALANCED)
    }

    fun compressItemsAdvanced(
        paths: List<String>,
        destinationDirPath: String,
        archiveName: String,
        level: ZipCompressionLevel = ZipCompressionLevel.BALANCED,
        tarContainer: TarUtils.OutputContainer? = null,
        password: CharArray? = null
    ) {
        if (paths.isEmpty()) {
            password?.fill('\u0000')
            return
        }
        val pwCopy = password?.takeIf { it.isNotEmpty() }?.copyOf()
        password?.fill('\u0000')
        val destDir = File(destinationDirPath)
        val cleanName = when (tarContainer) {
            TarUtils.OutputContainer.TAR -> if (archiveName.lowercase().endsWith(".tar")) archiveName else "$archiveName.tar"
            TarUtils.OutputContainer.TAR_GZ -> {
                val low = archiveName.lowercase()
                if (low.endsWith(".tar.gz") || low.endsWith(".tgz")) archiveName else "$archiveName.tar.gz"
            }
            null -> if (archiveName.lowercase().endsWith(".zip")) archiveName else "$archiveName.zip"
        }
        val outFile = File(destDir, cleanName)
        startArchiveCompression { checkActive, onProgress ->
            try {
                val sources = paths.map { File(it) }
                if (tarContainer != null) {
                    TarUtils.compress(
                        sources = sources,
                        outputArchive = outFile,
                        container = tarContainer,
                        checkActive = checkActive,
                        onByteProgress = onProgress
                    )
                } else {
                    ZipUtils.compress(
                        sources = sources,
                        outputZip = outFile,
                        checkActive = checkActive,
                        compressionLevel = level,
                        onByteProgress = onProgress,
                        password = pwCopy
                    )
                }
            } finally {
                pwCopy?.fill('\u0000')
            }
        }
    }

    fun compressItemsExtended(
        paths: List<String>,
        destinationDirPath: String,
        archiveName: String,
        format: ArchiveOutputFormat
    ) {
        if (paths.isEmpty()) return
        val destDir = File(destinationDirPath)
        val low = archiveName.lowercase()
        val cleanName = when (format) {
            ArchiveOutputFormat.SEVEN_ZIP -> if (low.endsWith(".7z")) archiveName else "$archiveName.7z"
            ArchiveOutputFormat.TAR_BZ2 -> if (low.endsWith(".tar.bz2") || low.endsWith(".tbz2")) archiveName else "$archiveName.tar.bz2"
            ArchiveOutputFormat.TAR_XZ -> if (low.endsWith(".tar.xz") || low.endsWith(".txz")) archiveName else "$archiveName.tar.xz"
            else -> archiveName
        }
        val outFile = File(destDir, cleanName)
        val cacheDir = getApplication<Application>().cacheDir
        startArchiveCompression { checkActive, onProgress ->
            val sources = paths.map { File(it) }
            when (format) {
                ArchiveOutputFormat.SEVEN_ZIP -> ExtendedArchiveUtils.compress7z(
                    sources = sources,
                    outputArchive = outFile,
                    onProgress = onProgress,
                    checkActive = checkActive
                )
                ArchiveOutputFormat.TAR_BZ2 -> ExtendedArchiveUtils.compressTarWith(
                    sources = sources,
                    outputArchive = outFile,
                    compression = ExtendedTarCompression.BZIP2,
                    tempCacheDir = cacheDir,
                    onProgress = onProgress,
                    checkActive = checkActive
                )
                ArchiveOutputFormat.TAR_XZ -> ExtendedArchiveUtils.compressTarWith(
                    sources = sources,
                    outputArchive = outFile,
                    compression = ExtendedTarCompression.XZ,
                    tempCacheDir = cacheDir,
                    onProgress = onProgress,
                    checkActive = checkActive
                )
                else -> Result.failure(IllegalArgumentException("Unsupported extended format"))
            }
        }
    }

    private fun startArchiveCompression(
        compress: suspend (checkActive: () -> Unit, onProgress: (ZipProgressState) -> Unit) -> Result<File>
    ) {
        activeOpJob?.cancel()
        val ctx = getApplication<Application>()
        val message = ctx.getString(R.string.msg_compressing)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]
            try {
                // Cancellation must finish deleting the previous temp archive before
                // the same output path can be used again.
                val result = compressionMutex.withLock {
                    ArchiveCompressionRunner.run { checkActive ->
                        compress(checkActive) { p ->
                            checkActive()
                            val bytesLabel = FileTypeClassifier.formatBytes(p.bytesProcessed)
                            val totalLabel = if (p.totalBytes > 0L) " / ${FileTypeClassifier.formatBytes(p.totalBytes)}" else ""
                            _uiState.update { state ->
                                if (!state.isBusy || owner?.isActive != true) state
                                else state.copy(busyMessage = "$message (${p.completedItems} · $bytesLabel$totalLabel)")
                            }
                        }
                    }
                }
                coroutineContext.ensureActive()
                if (activeOpJob !== owner) return@launch
                result.onSuccess { archive ->
                    clearSelection()
                    refreshActiveList()
                    showToast(ctx.getString(R.string.msg_created_item, archive.name))
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    showToast(FileOpErrorMapper.toMessage(ctx, err))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                if (activeOpJob === owner) showToast(FileOpErrorMapper.toMessage(ctx, err))
            } finally {
                if (activeOpJob === owner) {
                    _uiState.update { it.copy(isBusy = false, busyMessage = "") }
                    activeOpJob = null
                }
            }
        }
        activeOpJob = job
        _uiState.update { it.copy(isBusy = true, busyMessage = message) }
        job.start()
    }

    fun resolveTrashPreviewPath(entry: TrashEntry): String? = trashRepo.resolvePreviewPath(entry)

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

    fun restoreTrashBatch(entries: List<TrashEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            trashRepo.restoreMany(entries)
                .onSuccess { count ->
                    loadTrash()
                    showToast(ctx.resources.getQuantityString(R.plurals.trash_restored_count, count, count))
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

    fun deleteTrashBatchPermanently(entries: List<TrashEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            trashRepo.deletePermanentlyMany(entries)
                .onSuccess { count ->
                    loadTrash()
                    showToast(ctx.resources.getQuantityString(R.plurals.permanently_deleted_count, count, count))
                }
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

    fun shareInstalledApp(app: AppEntry) {
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_backing_up))
            try {
                val sharedDir = File(ctx.cacheDir, "shared").apply { mkdirs() }
                pruneSharedCacheDir(sharedDir)
                fileRepo.exportInstalledAppToDirectory(app, sharedDir)
                    .onSuccess { pkgFile ->
                        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", pkgFile)
                        val mime = if (pkgFile.name.endsWith(".apks", ignoreCase = true)) {
                            "application/zip"
                        } else {
                            "application/vnd.android.package-archive"
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        ctx.startActivity(Intent.createChooser(intent, app.label).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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

    private fun pruneSharedCacheDir(sharedDir: File) {
        val list = sharedDir.listFiles() ?: return
        if (list.size <= 6) return
        list.sortedBy { it.lastModified() }
            .take(list.size - 4)
            .forEach { com.example.core.fs.AtomicFileOps.deleteQuietly(it) }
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
        try {
            ctx.startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            showToast(ctx.getString(R.string.apps_cache_action_unavailable))
        } catch (_: SecurityException) {
            showToast(ctx.getString(R.string.apps_cache_action_unavailable))
        }
    }

    fun uninstallApp(app: AppEntry) {
        val ctx = getApplication<Application>()
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", app.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            showToast(ctx.getString(R.string.apps_cache_action_unavailable))
        } catch (_: SecurityException) {
            showToast(ctx.getString(R.string.apps_cache_action_unavailable))
        }
    }

    private fun associationKeyFor(item: FileItem): FileAssociationKey? {
        val lower = item.name.lowercase()
        return when {
            lower.endsWith(".epub") -> FileAssociationKey.EPUB
            lower.endsWith(".docx") || lower.endsWith(".pptx") || lower.endsWith(".xlsx") ||
                lower.endsWith(".odt") || lower.endsWith(".ods") || lower.endsWith(".odp") ||
                lower.endsWith(".rtf") -> FileAssociationKey.OFFICE
            item.kind == FileKind.IMAGE -> FileAssociationKey.IMAGES
            item.kind == FileKind.VIDEO -> FileAssociationKey.VIDEO
            item.kind == FileKind.AUDIO -> FileAssociationKey.AUDIO
            item.kind == FileKind.PDF -> FileAssociationKey.PDF
            item.kind == FileKind.TEXT -> FileAssociationKey.TEXT
            item.kind == FileKind.ARCHIVE -> FileAssociationKey.ARCHIVES
            else -> null
        }
    }

    private fun resolveLocalSiblingsOfKind(targetPath: String, kind: FileKind): List<String> {
        if (targetPath.startsWith("content://", ignoreCase = true)) return listOf(targetPath)
        val file = File(targetPath)
        val parent = file.parentFile ?: return listOf(targetPath)
        if (!parent.isDirectory) return listOf(targetPath)
        val showHidden = userPrefs.value.showHidden
        val list = parent.listFiles()?.asSequence()
            ?.take(2048)
            ?.filter { it.isFile && (showHidden || !it.name.startsWith(".")) && FileTypeClassifier.classify(it) == kind }
            ?.sortedBy { it.name.lowercase() }
            ?.map { it.absolutePath }
            ?.toList()
            .orEmpty()
        return if (list.isNotEmpty() && targetPath in list) list else listOf(targetPath)
    }

    fun openComicArchive(path: String) {
        val ctx = getApplication<Application>()
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_extracting))
            try {
                com.example.core.fs.ComicArchiveHelper.extractComicPages(File(path), ctx.cacheDir)
                    .onSuccess { pages ->
                        navigateTo(AppScreen.ImageViewer(pages, 0))
                    }
                    .onFailure {
                        navigateTo(AppScreen.ArchiveViewer(path))
                    }
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                activeOpJob = null
            }
        }
    }

    fun openItem(item: FileItem, siblingList: List<FileItem> = emptyList(), bypassAssociation: Boolean = false) {
        if (item.isDirectory) {
            openFolderInBrowser(item.path)
            return
        }
        if (!bypassAssociation) {
            val assoc = associationKeyFor(item)?.let { userPrefs.value.openModeFor(it) } ?: FileOpenMode.NATIVE
            when (assoc) {
                FileOpenMode.EXTERNAL -> {
                    openExternally(item.path)
                    return
                }
                FileOpenMode.ASK -> {
                    _uiState.value = _uiState.value.copy(pendingOpenChoice = PendingOpenChoice(item, siblingList))
                    return
                }
                FileOpenMode.NATIVE -> Unit
            }
        }
        val lower = item.name.lowercase()
        if (lower.endsWith(".epub")) {
            navigateTo(AppScreen.EpubViewer(item.path))
            return
        }
        if (lower.endsWith(".cbz")) {
            openComicArchive(item.path)
            return
        }
        if (lower.endsWith(".docx") || lower.endsWith(".pptx") || lower.endsWith(".xlsx") ||
            lower.endsWith(".odt") || lower.endsWith(".ods") || lower.endsWith(".odp") ||
            lower.endsWith(".rtf")
        ) {
            navigateTo(AppScreen.OfficePreview(item.path))
            return
        }
        when (item.kind) {
            FileKind.IMAGE -> {
                val fromList = siblingList.filter { it.kind == FileKind.IMAGE }.map { it.path }
                val images = if (fromList.size > 1) fromList else resolveLocalSiblingsOfKind(item.path, FileKind.IMAGE)
                val idx = images.indexOf(item.path).coerceAtLeast(0)
                navigateTo(AppScreen.ImageViewer(images, idx))
            }
            FileKind.VIDEO -> {
                stopAudio()
                val fromList = siblingList.filter { it.kind == FileKind.VIDEO }.map { it.path }
                val videos = if (fromList.size > 1) fromList else resolveLocalSiblingsOfKind(item.path, FileKind.VIDEO)
                val idx = videos.indexOf(item.path).coerceAtLeast(0)
                navigateTo(AppScreen.VideoPlayer(item.path, queuePaths = videos, initialIndex = idx))
            }
            FileKind.AUDIO -> {
                val queue = siblingList.filter { it.kind == FileKind.AUDIO }.map { it.path }
                    .ifEmpty { resolveLocalSiblingsOfKind(item.path, FileKind.AUDIO) }
                val idx = queue.indexOf(item.path).coerceAtLeast(0)
                playAudioQueue(queue, idx)
                navigateTo(AppScreen.AudioPlayer(queue, idx))
            }
            FileKind.TEXT -> navigateTo(AppScreen.TextEditor(item.path))
            FileKind.PDF -> navigateTo(AppScreen.PdfViewer(item.path))
            FileKind.ARCHIVE -> {
                if (FileTypeClassifier.isZipReadable(item.name) ||
                    lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
                    lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") ||
                    lower.endsWith(".tar.xz") || lower.endsWith(".txz") ||
                    lower.endsWith(".7z") || lower.endsWith(".rar") ||
                    lower.endsWith(".bz2") || lower.endsWith(".xz")
                ) {
                    navigateTo(AppScreen.ArchiveViewer(item.path))
                } else {
                    openExternally(item.path)
                }
            }
            FileKind.APK -> inspectPackageFile(item.path)
            else -> openExternally(item.path)
        }
    }

    fun saveImageRotation(path: String, degreesDelta: Int) {
        val normDeg = ((degreesDelta % 360) + 360) % 360
        if (normDeg == 0 || path.startsWith("content://", ignoreCase = true)) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(path)
                    require(file.exists() && file.isFile && !SafePathGuard.isRestrictedAndroidPath(file.path))
                    val rawBmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                        ?: error("Unable to decode image")
                    val ext = file.extension.lowercase()
                    var totalRotation = normDeg.toFloat()
                    if (ext == "jpg" || ext == "jpeg") {
                        val exif = android.media.ExifInterface(file.absolutePath)
                        val exifDeg = when (
                            exif.getAttributeInt(
                                android.media.ExifInterface.TAG_ORIENTATION,
                                android.media.ExifInterface.ORIENTATION_NORMAL
                            )
                        ) {
                            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                        totalRotation = (exifDeg + normDeg) % 360f
                    }
                    val rotated = if (totalRotation == 0f) {
                        rawBmp
                    } else {
                        val matrix = android.graphics.Matrix().apply { postRotate(totalRotation) }
                        android.graphics.Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                    }
                    val tmp = com.example.core.fs.AtomicFileOps.tempFileFor(file, uniqueNonce = true)
                    try {
                        java.io.BufferedOutputStream(java.io.FileOutputStream(tmp), 32 * 1024).use { out ->
                            val fmt = when (ext) {
                                "png" -> android.graphics.Bitmap.CompressFormat.PNG
                                "webp" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    android.graphics.Bitmap.CompressFormat.WEBP_LOSSLESS
                                } else {
                                    @Suppress("DEPRECATION")
                                    android.graphics.Bitmap.CompressFormat.WEBP
                                }
                                else -> android.graphics.Bitmap.CompressFormat.JPEG
                            }
                            val quality = if (fmt == android.graphics.Bitmap.CompressFormat.JPEG) 96 else 100
                            if (!rotated.compress(fmt, quality, out)) error("Encode failed")
                            out.flush()
                        }
                        if (ext == "jpg" || ext == "jpeg") {
                            runCatching {
                                val outExif = android.media.ExifInterface(tmp.absolutePath)
                                outExif.setAttribute(
                                    android.media.ExifInterface.TAG_ORIENTATION,
                                    android.media.ExifInterface.ORIENTATION_NORMAL.toString()
                                )
                                outExif.saveAttributes()
                            }
                        }
                        com.example.core.fs.AtomicFileOps.replaceAtomically(tmp, file)
                    } catch (t: Throwable) {
                        com.example.core.fs.AtomicFileOps.deleteQuietly(tmp)
                        throw t
                    } finally {
                        if (rotated !== rawBmp) rawBmp.recycle()
                        rotated.recycle()
                    }
                    MediaThumbnailLoader.invalidatePath(file.absolutePath)
                }
            }
            saved.onSuccess {
                showToast(ctx.getString(R.string.image_rotation_saved))
                refreshActiveList()
            }.onFailure { err ->
                showToast(FileOpErrorMapper.toMessage(ctx, err))
            }
        }
    }

    fun deleteImageFromViewer(path: String) {
        if (path.startsWith("content://", ignoreCase = true)) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val file = File(path)
            val permanent = !userPrefs.value.moveToTrashByDefault
            val res = if (permanent) fileRepo.deletePermanently(listOf(file)) else trashRepo.moveToTrash(listOf(file))
            res.onSuccess { count ->
                MediaThumbnailLoader.invalidatePath(path)
                val pluralRes = if (permanent) R.plurals.permanently_deleted_count else R.plurals.trashed_count
                showToast(ctx.resources.getQuantityString(pluralRes, count, count))
                val cur = _uiState.value.screen
                if (cur is AppScreen.ImageViewer) {
                    val remaining = cur.paths.filterNot { it == path }
                    if (remaining.isEmpty()) {
                        handleBack()
                    } else {
                        val nextIdx = cur.initialIndex.coerceIn(0, remaining.lastIndex)
                        _uiState.value = _uiState.value.copy(
                            screen = AppScreen.ImageViewer(remaining, nextIdx)
                        )
                    }
                }
            }.onFailure { err ->
                showToast(FileOpErrorMapper.toMessage(ctx, err))
            }
        }
    }

    fun dismissOpenChoice() {
        _uiState.value = _uiState.value.copy(pendingOpenChoice = null)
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
        val sourceFiles = paths.map { File(it) }.filter { it.exists() && !SafePathGuard.isRestrictedAndroidPath(it.path) }
        if (sourceFiles.isEmpty()) {
            showToast(ctx.getString(R.string.msg_share_failed))
            return
        }
        // Automatic folder-to-ZIP packaging when any selected item is a directory!
        if (sourceFiles.any { it.isDirectory }) {
            activeOpJob?.cancel()
            activeOpJob = viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.msg_compressing))
                try {
                    val sharedDir = File(ctx.cacheDir, "shared").apply { mkdirs() }
                    pruneSharedCacheDir(sharedDir)
                    val baseLabel = if (sourceFiles.size == 1) {
                        sourceFiles.first().name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "folder" }
                    } else {
                        "shared_items_${sourceFiles.size}"
                    }
                    val outZip = com.example.core.fs.FileConflictResolver.uniqueSibling(
                        File(sharedDir, "$baseLabel.zip")
                    )
                    val compressed = withContext(Dispatchers.IO) {
                        ZipUtils.compress(
                            sources = sourceFiles,
                            outputZip = outZip,
                            checkActive = { coroutineContext.ensureActive() },
                            compressionLevel = ZipCompressionLevel.FAST
                        )
                    }
                    compressed.onSuccess { zipFile ->
                        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", zipFile)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        ctx.startActivity(
                            Intent.createChooser(intent, ctx.getString(R.string.action_share))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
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
            return
        }

        runCatching {
            val uris = ArrayList(
                sourceFiles.mapNotNull { f ->
                    if (f.isFile) FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f) else null
                }
            )
            if (uris.isEmpty()) {
                showToast(ctx.getString(R.string.msg_share_failed))
                return
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = FileTypeClassifier.mimeTypeFor(sourceFiles.first().name)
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
    fun setAudioSpeed(speed: Float) = setAudioSpeedAndPitch(speed, audioState.value.pitchSemitones)
    fun setAudioSpeedAndPitch(speed: Float, pitchSemitones: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitchSemitones.coerceIn(-12f, 12f)
        prefs.setAudioSpeedAndPitch(safeSpeed, safePitch)
        audioBridge.setSpeedAndPitch(safeSpeed, safePitch)
    }
    fun setAudioAbLoop(pointAMs: Long?, pointBMs: Long?, active: Boolean) =
        audioBridge.setAbLoop(pointAMs, pointBMs, active)
    fun clearAudioAbLoop() = audioBridge.clearAbLoop()
    fun moveAudioQueueItem(fromIndex: Int, toIndex: Int) = audioBridge.moveQueueItem(fromIndex, toIndex)
    fun removeAudioQueueItem(index: Int) = audioBridge.removeQueueItem(index)
    fun insertAudioPlayNext(path: String) {
        audioBridge.insertPlayNext(path)
        showToast(getApplication<Application>().getString(R.string.audio_added_play_next))
    }
    fun appendAudioToQueue(path: String) {
        audioBridge.appendToQueue(path)
        showToast(getApplication<Application>().getString(R.string.audio_added_to_queue))
    }
    fun clearAudioQueue() = audioBridge.clearQueue()
    fun restoreAudioQueuePaused(paths: List<String>, index: Int, positionMs: Long): Boolean =
        audioBridge.restoreQueuePaused(paths, index, positionMs)
    fun toggleFavoriteAudio(path: String): Boolean {
        val added = prefs.toggleFavoriteAudio(path)
        showToast(
            getApplication<Application>().getString(
                if (added) R.string.audio_favorite_added else R.string.audio_favorite_removed
            )
        )
        return added
    }
    fun saveAudioQueueAsPlaylist(name: String) {
        val clean = name.trim().take(60)
        val tracks = audioState.value.queue
        if (clean.isEmpty() || tracks.isEmpty()) return
        val newPlaylist = LocalPlaylist(
            id = "pl_${System.currentTimeMillis()}_${clean.hashCode().toUInt()}",
            name = clean,
            trackPaths = tracks.distinct(),
            updatedAt = System.currentTimeMillis()
        )
        val updated = (listOf(newPlaylist) + userPrefs.value.playlists).take(100)
        prefs.savePlaylists(updated)
        showToast(getApplication<Application>().getString(R.string.playlist_saved_toast, clean))
    }
    fun pauseAudioIfActive() = audioBridge.pauseIfActive()
    fun stopAudio() = audioBridge.stopAndClear()
    fun registerAudioProgressConsumer() = audioBridge.registerProgressConsumer()
    fun unregisterAudioProgressConsumer() = audioBridge.unregisterProgressConsumer()
    fun reloadMusicDsp() = audioBridge.reloadMusicDsp()
    fun setAudioSleepTimer(mode: SleepTimerMode, minutes: Int = 0) = audioBridge.setSleepTimer(mode, minutes)
    fun cancelAudioSleepTimer() = audioBridge.cancelSleepTimer()
    fun handoffVideoToBackgroundAudio(path: String, positionMs: Long, speed: Float, preservePitch: Boolean) {
        if (!audioBridge.playFromVideoHandoff(path, positionMs, speed, preservePitch)) {
            showToast(getApplication<Application>().getString(R.string.video_error_source))
        }
    }

    override fun onCleared() {
        searchJob?.cancel()
        analysisJob?.cancel()
        activeOpJob?.cancel()
        installJob?.cancel()
        vaultRepo.lock()
        splitInstaller.cleanupTempDir()
        TempFileManager.cleanupOrphans(getApplication())
        audioBridge.release()
        super.onCleared()
    }

    suspend fun computeSha256(file: File): String = fileRepo.computeSha256(file)
    suspend fun readTextFile(file: File): Result<String> = fileRepo.readTextSafe(file)
    suspend fun saveTextFile(file: File, content: String): Result<Unit> = fileRepo.saveTextAtomic(file, content)
    suspend fun loadTextDocument(file: File, forcedEncoding: TextEncodingOption? = null): Result<TextDocumentLoadResult> =
        techTools.loadTextDocument(file, forcedEncoding)
    suspend fun saveTextDocumentAtomic(
        file: File,
        normalizedLfText: String,
        encoding: TextEncodingOption,
        lineEnding: LineEnding,
        expectedSnapshot: FileSnapshot?,
        forceOverwrite: Boolean = false
    ): Result<FileSnapshot> =
        techTools.saveTextDocumentAtomic(file, normalizedLfText, encoding, lineEnding, expectedSnapshot, forceOverwrite)
    suspend fun computeChecksums(
        file: File,
        algorithms: List<ChecksumAlgorithm>,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<List<ChecksumResult>> = techTools.computeChecksums(file, algorithms, onProgress)
    suspend fun parseChecksumFile(file: File): Result<List<ChecksumFileEntry>> = techTools.parseChecksumFile(file)
    suspend fun inspectAdvancedMetadata(item: FileItem): List<MetadataEntry> = techTools.inspectAdvancedMetadata(item)
    fun openHexViewer(path: String) = navigateTo(AppScreen.HexViewer(path))
    fun openCompare(leftPath: String, rightPath: String? = null) = navigateTo(AppScreen.Compare(leftPath, rightPath))

    fun openDownloadsFolderInBrowser() {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dl.exists() && dl.isDirectory) {
            openFolderInBrowser(dl.absolutePath)
        } else {
            navigateTo(AppScreen.Category(MediaCategory.DOWNLOADS))
        }
    }

    fun handleExternalViewUri(uri: Uri, hintMime: String?) {
        val ctx = getApplication<Application>()
        if (!ExternalUriResolver.isSupportedScheme(uri)) {
            showToast(ctx.getString(R.string.msg_provider_unavailable))
            return
        }

        // 1. Directory URIs (`file://`, ExternalStorageProvider, DownloadsProvider, TodFilesDocumentsProvider)
        ExternalUriResolver.resolveLocalDirectoryIfSafe(ctx, uri)?.let { dir ->
            openFolderInBrowser(dir.absolutePath)
            return
        }
        if (ExternalUriResolver.isDirectoryMime(hintMime)) {
            openDownloadsFolderInBrowser()
            return
        }

        val classified = ImageFormatSniffer.classifySource(uri.toString())
        if (classified.isFileUri) {
            val path = classified.localFilePath ?: uri.path
            if (path.isNullOrBlank()) {
                showToast(ctx.getString(R.string.err_not_found))
                return
            }
            if (SafePathGuard.isRestrictedAndroidPath(path)) {
                showToast(ctx.getString(R.string.restricted_folder_notice))
                return
            }
            val file = File(path)
            if (!file.exists()) {
                showToast(ctx.getString(R.string.err_not_found))
                return
            }
            if (file.isDirectory) {
                openFolderInBrowser(file.absolutePath)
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
            val rawCrType = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
            }
            if (ExternalUriResolver.isDirectoryMime(rawCrType)) {
                openDownloadsFolderInBrowser()
                return@launch
            }
            val meta = withContext(Dispatchers.IO) {
                ExternalUriResolver.queryMeta(ctx, uri, hintMime)
            }
            val mime = (ImageFormatSniffer.normalizeImageMime(meta.mimeType) ?: meta.mimeType).lowercase()
            val kind = FileTypeClassifier.classify(meta.displayName, false)
            when {
                mime == "application/vnd.android.package-archive" ||
                    mime == "application/vnd.apkm" ||
                    kind == FileKind.APK ||
                    FileTypeClassifier.isPackageFile(meta.displayName) -> {
                    _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
                    ExternalUriResolver.stageToPrivateCache(ctx, uri, hintMime)
                        .onSuccess { (staged, _) ->
                            inspectPackageFile(staged.absolutePath)
                        }.onFailure { err ->
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                mime.startsWith("image/") || kind == FileKind.IMAGE -> {
                    navigateTo(AppScreen.ImageViewer(listOf(classified.normalizedSource), 0))
                }
                mime.startsWith("video/") || kind == FileKind.VIDEO -> {
                    stopAudio()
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
                mime == "application/epub+zip" || meta.displayName.lowercase().endsWith(".epub") -> {
                    _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
                    ExternalUriResolver.stageToPrivateCache(ctx, uri, hintMime)
                        .onSuccess { (staged, _) ->
                            navigateTo(AppScreen.EpubViewer(staged.absolutePath))
                        }.onFailure { err ->
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                mime == "application/vnd.comicbook+zip" || meta.displayName.lowercase().endsWith(".cbz") -> {
                    _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
                    ExternalUriResolver.stageToPrivateCache(ctx, uri, hintMime)
                        .onSuccess { (staged, _) ->
                            openComicArchive(staged.absolutePath)
                        }.onFailure { err ->
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                meta.displayName.lowercase().let {
                    it.endsWith(".docx") || it.endsWith(".pptx") || it.endsWith(".xlsx") ||
                        it.endsWith(".odt") || it.endsWith(".ods") || it.endsWith(".odp") || it.endsWith(".rtf")
                } -> {
                    _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
                    ExternalUriResolver.stageToPrivateCache(ctx, uri, hintMime)
                        .onSuccess { (staged, _) ->
                            navigateTo(AppScreen.OfficePreview(staged.absolutePath))
                        }.onFailure { err ->
                            showToast(FileOpErrorMapper.toMessage(ctx, err))
                        }
                    _uiState.value = _uiState.value.copy(isBusy = false, busyMessage = "")
                }
                mime == "application/zip" || mime == "application/x-zip-compressed" || mime == "application/java-archive" ||
                    mime == "application/x-tar" || mime == "application/gzip" || mime == "application/x-gzip" ||
                    mime == "application/x-7z-compressed" || mime == "application/vnd.rar" || mime == "application/x-rar-compressed" ||
                    mime == "application/x-bzip2" || mime == "application/x-xz" ||
                    FileTypeClassifier.isZipReadable(meta.displayName) ||
                    meta.displayName.lowercase().let {
                        it.endsWith(".tar") || it.endsWith(".tar.gz") || it.endsWith(".tgz") ||
                            it.endsWith(".tar.bz2") || it.endsWith(".tbz2") ||
                            it.endsWith(".tar.xz") || it.endsWith(".txz") ||
                            it.endsWith(".7z") || it.endsWith(".rar") ||
                            it.endsWith(".bz2") || it.endsWith(".xz")
                    } -> {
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

    fun dismissPendingSharedSend() {
        _uiState.value = _uiState.value.copy(pendingSharedSend = null)
    }

    fun handleIncomingSend(uris: List<Uri>, hintMime: String?) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        if (!checkStoragePermission()) {
            showToast(ctx.getString(R.string.perm_denied_notice))
            return
        }
        viewModelScope.launch {
            val singleName = if (uris.size == 1) {
                withContext(Dispatchers.IO) {
                    runCatching { ExternalUriResolver.queryMeta(ctx, uris.first(), hintMime).displayName }.getOrNull()
                }
            } else {
                null
            }
            _uiState.value = _uiState.value.copy(
                pendingSharedSend = PendingSharedSend(
                    uris = uris,
                    hintMime = hintMime,
                    initialSingleName = singleName
                )
            )
        }
    }

    fun confirmIncomingSendToFolder(folderPath: String, customSingleName: String?) {
        val pending = _uiState.value.pendingSharedSend ?: return
        _uiState.value = _uiState.value.copy(pendingSharedSend = null)
        val ctx = getApplication<Application>()
        if (!checkStoragePermission()) {
            showToast(ctx.getString(R.string.perm_denied_notice))
            return
        }
        val destDir = File(folderPath)
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_copying))
            try {
                val (saved, firstErr) = ExternalUriResolver.receiveSharedUrisToDirectory(
                    ctx,
                    pending.uris,
                    pending.hintMime,
                    destDir,
                    customSingleName?.takeIf { it.isNotBlank() }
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

    private fun refreshCacheMetrics(action: ((Application) -> Unit)? = null) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            cacheMutex.withLock {
                try {
                    val breakdown = withContext(Dispatchers.IO) {
                        action?.invoke(ctx)
                        TempFileManager.inspectBreakdown(ctx)
                    }
                    _uiState.update { it.copy(thumbnailCacheBytes = MediaThumbnailLoader.cacheSizeBytes(),
                        cacheBreakdown = breakdown) }
                    if (action != null) showToast(ctx.getString(R.string.settings_cache_cleared))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (action != null) refreshCacheMetrics()
                    showToast(ctx.getString(R.string.cache_check_result))
                }
            }
        }
    }

    fun clearOrphanCache() = refreshCacheMetrics { TempFileManager.clearOrphansOnly(it) }

    fun clearRecoverableCache() = refreshCacheMetrics { TempFileManager.clearRecoverableOnly(it) }

    fun clearThumbnailCacheOnly() = refreshCacheMetrics { MediaThumbnailLoader.clear() }

    fun refreshSafTreeStatuses() {
        viewModelScope.launch {
            val statuses = withContext(Dispatchers.IO) {
                userPrefs.value.safTreeUris.map { safRepo.inspectTreeStatus(it) }
            }
            _uiState.value = _uiState.value.copy(safTreeStatuses = statuses)
        }
    }

    fun persistSafTree(treeUri: Uri, grantedFlags: Int = 0) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                safRepo.takePersistablePermissionDetailed(treeUri, grantedFlags)
            }
            if (result.granted) {
                prefs.addSafTreeUri(treeUri.toString())
                refreshSafTreeStatuses()
                val msg = if (result.canWrite) {
                    ctx.getString(R.string.settings_saf_added, result.displayName)
                } else {
                    ctx.getString(R.string.settings_saf_added_readonly, result.displayName)
                }
                showToast(msg)
            } else {
                val errMsg = result.error?.let { FileOpErrorMapper.toMessage(ctx, it) }
                    ?: ctx.getString(R.string.settings_saf_grant_failed)
                showToast(errMsg)
            }
        }
    }

    fun openSafTree(uriString: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) { safRepo.inspectTreeStatus(uriString) }
            refreshSafTreeStatuses()
            if (!status.isPersisted || !status.canRead || !status.isProviderAvailable) {
                showToast(ctx.getString(R.string.settings_saf_revoked_notice))
                return@launch
            }
            navigateTo(AppScreen.SafBrowser(uriString))
        }
    }

    fun removeSafTree(uriString: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { safRepo.releasePersistablePermission(Uri.parse(uriString)) }
            }
            prefs.removeSafTreeUri(uriString)
            refreshSafTreeStatuses()
            showToast(getApplication<Application>().getString(R.string.settings_saf_revoked_done))
        }
    }

    fun invalidateAudioArtworkAndRefresh(path: String) {
        MediaThumbnailLoader.invalidatePath(path)
        AudioMetadataCache.invalidatePath(path)
        if (!path.startsWith("content://", ignoreCase = true)) {
            File(path).parent?.let { MediaThumbnailLoader.invalidateAudioDirectory(it) }
        }
        audioBridge.invalidateArtwork(path)
        refreshActiveList()
    }

    fun restoreLastAudioQueuePaused(notify: Boolean = false): Boolean {
        val current = userPrefs.value
        if (current.audioLastQueuePaths.isEmpty()) {
            if (notify) {
                showToast(getApplication<Application>().getString(R.string.audio_restore_last_queue_empty))
            }
            return false
        }
        val ok = audioBridge.restoreQueuePaused(
            paths = current.audioLastQueuePaths,
            index = current.audioLastQueueIndex,
            positionMs = current.audioLastPositionMs
        )
        if (notify) {
            showToast(
                getApplication<Application>().getString(
                    if (ok) R.string.audio_restore_last_queue_done else R.string.audio_restore_last_queue_empty
                )
            )
        }
        return ok
    }

    fun savePlaylists(playlists: List<LocalPlaylist>) {
        prefs.savePlaylists(playlists)
    }

    fun showToast(message: String) {
        _uiState.value = _uiState.value.copy(toastMessage = message)
    }

    fun consumeToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    fun onAppBackgrounded() {
        if (userPrefs.value.autoLockVaultOnBackground && vaultRepo.state.value.isUnlocked) {
            val previewRoot = File(getApplication<Application>().cacheDir, "vault_preview").absolutePath
            val cur = _uiState.value.screen
            val viewingVaultPreview = when (cur) {
                is AppScreen.ImageViewer -> cur.paths.any { it.startsWith(previewRoot) }
                is AppScreen.VideoPlayer -> cur.path.startsWith(previewRoot)
                is AppScreen.PdfViewer -> cur.path.startsWith(previewRoot)
                is AppScreen.TextEditor -> cur.path.startsWith(previewRoot)
                is AppScreen.EpubViewer -> cur.path.startsWith(previewRoot)
                is AppScreen.OfficePreview -> cur.path.startsWith(previewRoot)
                is AppScreen.HexViewer -> cur.path.startsWith(previewRoot)
                is AppScreen.ArchiveViewer -> cur.path.startsWith(previewRoot)
                else -> false
            }
            vaultRepo.lock()
            if (viewingVaultPreview) {
                returnScreenBeforeViewer = null
                navigateTo(AppScreen.Vault)
            }
        }
    }

    fun moveSelectionToVault(paths: List<String>) {
        val validPaths = paths.filter { File(it).isFile && !SafePathGuard.isRestrictedAndroidPath(it) }
        if (validPaths.isEmpty()) return
        clearSelection()
        if (vaultRepo.state.value.isUnlocked) {
            importFilesToVaultInternal(validPaths, moveAndDeleteOriginals = true)
        } else {
            _uiState.update { it.copy(pendingVaultImportPaths = validPaths) }
            navigateTo(AppScreen.Vault)
            showToast(getApplication<Application>().getString(R.string.vault_unlock_to_import_toast))
        }
    }

    private fun importFilesToVaultInternal(paths: List<String>, moveAndDeleteOriginals: Boolean) {
        val ctx = getApplication<Application>()
        val files = paths.map { File(it) }.filter { it.exists() && it.isFile }
        if (files.isEmpty()) return
        activeOpJob?.cancel()
        activeOpJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, busyMessage = ctx.getString(R.string.op_moving))
            try {
                vaultRepo.importFiles(files, moveAndDeleteOriginals = moveAndDeleteOriginals)
                    .onSuccess { count ->
                        showToast(ctx.getString(R.string.vault_imported_count, count))
                        refreshActiveList()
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

    fun openVaultPreviewFile(previewFile: File) {
        if (!previewFile.exists() || !previewFile.isFile) return
        val item = FileItem(
            path = previewFile.absolutePath,
            name = previewFile.name,
            isDirectory = false,
            size = previewFile.length(),
            lastModified = previewFile.lastModified(),
            kind = FileTypeClassifier.classify(previewFile.name, false),
            canRead = true,
            canWrite = false
        )
        openItem(item, listOf(item), bypassAssociation = true)
    }

    fun cleanImageMetadataLossless(localPath: String, replaceOriginal: Boolean) {
        if (localPath.startsWith("content://", ignoreCase = true)) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val src = File(localPath)
                val parent = src.parentFile
                    ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val dest = if (replaceOriginal) {
                    src
                } else {
                    val ext = src.extension.ifBlank { "jpg" }
                    FileConflictResolver.uniqueSibling(File(parent, "${src.nameWithoutExtension}_clean.$ext"))
                }
                ExifPrivacyCleaner.cleanImageLossless(
                    sourceFile = src,
                    destinationFile = dest,
                    checkActive = { coroutineContext.ensureActive() }
                )
            }
            res.onSuccess { cleanRes ->
                MediaThumbnailLoader.invalidatePath(cleanRes.outputFile.absolutePath)
                showToast(
                    ctx.getString(
                        R.string.exif_cleaned_done,
                        cleanRes.outputFile.name,
                        FileTypeClassifier.formatBytes(cleanRes.removedBytes)
                    )
                )
                refreshActiveList()
            }.onFailure { err ->
                if (err is CancellationException) throw err
                showToast(FileOpErrorMapper.toMessage(ctx, err))
            }
        }
    }

    suspend fun moveSafDocumentsToTrash(docs: List<SafDocumentEntry>): Result<Int> {
        val fallbackDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val res = trashRepo.moveSafDocumentsToTrash(safRepo, docs, fallbackDir)
        if (res.isSuccess) {
            loadTrash()
        }
        return res
    }

    fun refreshActiveList() {
        when (val s = _uiState.value.screen) {
            is AppScreen.Browser -> {
                loadDirectory(s.path)
                if (_uiState.value.isSearchOpen && _uiState.value.searchFilter.hasActiveCriteria()) {
                    runSearch(_uiState.value.searchFilter)
                }
            }
            is AppScreen.Category -> loadCategory(s.category)
            is AppScreen.Trash -> loadTrash()
            is AppScreen.Home -> refreshPermissionAndHome()
            else -> Unit
        }
    }
}
