package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.fs.AppScreen
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import android.content.res.Configuration
import androidx.compose.runtime.mutableStateOf
import com.example.core.fs.ViewMode
import com.example.ui.components.ConflictDialog
import com.example.ui.components.MiniAudioPlayerBar
import com.example.ui.components.TodFilesDrawerSheet
import com.example.ui.screens.AnalysisScreen
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.ArchiveViewerScreen
import com.example.ui.screens.AudioPlayerScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.CategoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageViewerScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TextEditorScreen
import com.example.ui.screens.TrashScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.TodFilesTheme
import com.example.viewmodel.BrowserViewModel
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()
    private val isInPipModeState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val prefs by viewModel.userPrefs.collectAsStateWithLifecycle()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val audioState by viewModel.audioState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()

            val legacyPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) {
                viewModel.refreshPermissionAndHome()
            }

            val allFilesLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) {
                viewModel.refreshPermissionAndHome()
            }

            val requestStoragePermission: () -> Unit = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    runCatching { allFilesLauncher.launch(intent) }.onFailure {
                        allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                } else {
                    legacyPermLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                        )
                    )
                }
            }

            LaunchedEffect(uiState.toastMessage) {
                val msg = uiState.toastMessage
                if (msg != null) {
                    snackbarHostState.showSnackbar(msg)
                    viewModel.consumeToast()
                }
            }

            val gesturesEnabled = uiState.screen is AppScreen.Home || uiState.screen is AppScreen.Browser

            BackHandler(
                enabled = drawerState.isOpen ||
                    uiState.screen !is AppScreen.Home ||
                    uiState.selectedPaths.isNotEmpty() ||
                    uiState.isSearchOpen
            ) {
                if (drawerState.isOpen) {
                    scope.launch { drawerState.close() }
                } else {
                    viewModel.handleBack()
                }
            }

            TodFilesTheme(themeMode = prefs.themeMode) {
                val ext = LocalTodFilesColors.current

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = gesturesEnabled,
                    scrimColor = if (ext.isAmoledDark) Color.Black.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.34f),
                    drawerContent = {
                        TodFilesDrawerSheet(
                            uiState = uiState,
                            userPrefs = prefs,
                            onNavigateHome = {
                                scope.launch { drawerState.close() }
                                viewModel.navigateTo(AppScreen.Home)
                            },
                            onOpenVolume = { vol ->
                                scope.launch { drawerState.close() }
                                viewModel.openStorage(vol)
                            },
                            onOpenFolder = { path ->
                                scope.launch { drawerState.close() }
                                viewModel.openFolderInBrowser(path)
                            },
                            onOpenTrash = {
                                scope.launch { drawerState.close() }
                                viewModel.navigateTo(AppScreen.Trash)
                            },
                            onOpenDownloads = {
                                scope.launch { drawerState.close() }
                                viewModel.navigateTo(AppScreen.Category(MediaCategory.DOWNLOADS))
                            },
                            onToggleBookmark = { path -> viewModel.toggleBookmark(path) },
                            onClearHistory = { viewModel.prefs.clearRecentFolders() }
                        )
                    }
                ) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                AnimatedContent(
                                    targetState = uiState.screen,
                                    transitionSpec = {
                                        (fadeIn(TodFilesMotion.expressiveSpring()) +
                                            scaleIn(initialScale = 0.985f, animationSpec = TodFilesMotion.expressiveSpring()))
                                            .togetherWith(fadeOut(TodFilesMotion.snappySpring()))
                                    },
                                    label = "screenTransition",
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) { screen ->
                                    ScreenRouter(
                                        screen = screen,
                                        uiState = uiState,
                                        prefs = prefs,
                                        audioState = audioState,
                                        viewModel = viewModel,
                                        onOpenDrawer = { scope.launch { drawerState.open() } },
                                        onRequestPermission = requestStoragePermission,
                                        isInPipMode = isInPipModeState.value,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                // Spotify Encore Floating Pill Mini Audio Player Bar
                                if (!isInPipModeState.value && audioState.hasTrack && uiState.screen !is AppScreen.AudioPlayer) {
                                    MiniAudioPlayerBar(
                                        audio = audioState,
                                        onOpenFull = {
                                            viewModel.navigateTo(
                                                AppScreen.AudioPlayer(audioState.queue, audioState.currentIndex)
                                            )
                                        },
                                        onToggle = { viewModel.toggleAudioPlayPause() },
                                        onNext = { viewModel.audioNext() },
                                        onStop = { viewModel.stopAudio() },
                                        onRegisterProgressConsumer = { viewModel.registerAudioProgressConsumer() },
                                        onUnregisterProgressConsumer = { viewModel.unregisterAudioProgressConsumer() }
                                    )
                                }
                            }

                            if (uiState.isBusy) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.55f))
                                ) {
                                    Surface(
                                        shape = TodFilesRadius.OneUiCard,
                                        tonalElevation = 0.dp,
                                        modifier = Modifier
                                            .clip(TodFilesRadius.OneUiCard)
                                            .border(1.dp, ext.border, TodFilesRadius.OneUiCard)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 16.dp)
                                        ) {
                                            CircularProgressIndicator()
                                            Spacer(Modifier.width(16.dp))
                                            Text(uiState.busyMessage, style = MaterialTheme.typography.titleSmall)
                                            Spacer(Modifier.width(12.dp))
                                            TextButton(onClick = { viewModel.cancelActiveOperation() }) {
                                                Text(stringResource(R.string.action_cancel))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                uiState.pendingConflict?.let { conflict ->
                    ConflictDialog(
                        fileName = conflict.source.name,
                        onResolve = { action, applyAll ->
                            viewModel.resolveConflict(action, applyAll)
                        },
                        onDismiss = {
                            viewModel.resolveConflict(com.example.core.fs.ConflictAction.SKIP, false)
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionAndHome()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState.value = isInPictureInPictureMode
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_APPLICATION_PREFERENCES -> {
                viewModel.navigateTo(AppScreen.Settings)
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                viewModel.handleExternalViewUri(uri, intent.type)
            }
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) {
                    viewModel.handleIncomingSend(listOf(uri), intent.type)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }.orEmpty()
                if (uris.isNotEmpty()) {
                    viewModel.handleIncomingSend(uris, intent.type)
                }
            }
        }
    }
}

@Composable
private fun ScreenRouter(
    screen: AppScreen,
    uiState: com.example.viewmodel.BrowserUiState,
    prefs: com.example.data.UserPrefs,
    audioState: com.example.service.AudioPlaybackState,
    viewModel: BrowserViewModel,
    onOpenDrawer: () -> Unit,
    onRequestPermission: () -> Unit,
    isInPipMode: Boolean,
    modifier: Modifier = Modifier
) {
    when (screen) {
        is AppScreen.Home -> HomeScreen(
            uiState = uiState,
            userPrefs = prefs,
            onOpenDrawer = onOpenDrawer,
            onRequestPermission = onRequestPermission,
            onOpenVolume = { viewModel.openStorage(it) },
            onNavigate = { viewModel.navigateTo(it) },
            onQuickSearch = {
                val root = uiState.volumes.firstOrNull { it.isPrimary }?.path
                    ?: Environment.getExternalStorageDirectory().absolutePath
                viewModel.navigateTo(AppScreen.Browser(root, root))
                viewModel.setSearchOpen(true)
            },
            onRefresh = { viewModel.refreshPermissionAndHome() },
            onToggleTheme = { viewModel.prefs.setThemeMode(it) },
            modifier = modifier
        )
        is AppScreen.Browser -> BrowserScreen(
            path = screen.path,
            rootPath = screen.rootPath,
            uiState = uiState,
            userPrefs = prefs,
            onOpenDrawer = onOpenDrawer,
            onNavigateHome = { viewModel.navigateTo(AppScreen.Home) },
            onBack = { viewModel.handleBack() },
            onNavigatePath = { viewModel.navigateTo(AppScreen.Browser(it, screen.rootPath)) },
            onRefresh = { viewModel.loadDirectory(screen.path) },
            onOpenItem = { item, siblings -> viewModel.openItem(item, siblings) },
            onToggleSelect = { viewModel.toggleSelection(it) },
            onSelectAll = { viewModel.selectAll(it) },
            onClearSelection = { viewModel.clearSelection() },
            onSetSearchOpen = { viewModel.setSearchOpen(it) },
            onSearchQuery = { viewModel.updateSearchQuery(it) },
            onSetSort = { field, order -> viewModel.setSort(field, order) },
            onSetViewMode = { viewModel.setViewMode(it) },
            onSetShowHidden = { viewModel.setShowHidden(it) },
            onToggleBookmark = { viewModel.toggleBookmark(it) },
            onOpenSettings = { viewModel.navigateTo(AppScreen.Settings) },
            onCreateFolder = { viewModel.createFolder(screen.path, it) },
            onCreateFile = { viewModel.createFile(screen.path, it) },
            onRename = { p, n -> viewModel.renameItem(p, n) },
            onQueueClipboard = { paths, op -> viewModel.queueClipboard(paths, op, File(screen.path).name) },
            onPaste = { viewModel.pasteClipboard(screen.path) },
            onClearClipboard = { viewModel.clearClipboard() },
            onDelete = { paths, perm -> viewModel.deleteItems(paths, perm) },
            onCompress = { paths, name -> viewModel.compressItems(paths, name) },
            onShare = { viewModel.shareItems(it) },
            onComputeSha256 = { viewModel.computeSha256(it) },
            modifier = modifier
        )
        is AppScreen.Category -> CategoryScreen(
            category = screen.category,
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onOpenItem = { item, list -> viewModel.openItem(item, list) },
            onToggleViewMode = {
                val next = if (prefs.viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID
                viewModel.setViewMode(next)
            },
            onRefresh = { viewModel.loadCategory(screen.category) },
            modifier = modifier
        )
        is AppScreen.Apps -> AppsScreen(
            uiState = uiState,
            onBack = { viewModel.handleBack() },
            onRefresh = { viewModel.loadApps(force = true) },
            onLaunch = { viewModel.launchApp(it) },
            onBackup = { viewModel.backupAppApk(it) },
            onInfo = { viewModel.openAppInfo(it) },
            onUninstall = { viewModel.uninstallApp(it) },
            modifier = modifier,
            useBinaryUnits = prefs.sizeUnitBinary
        )
        is AppScreen.Analysis -> AnalysisScreen(
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onRescan = { viewModel.runStorageAnalysis() },
            onOpenFile = { viewModel.openItem(it, uiState.analysisReport?.largestFiles.orEmpty()) },
            onOpenFolder = { viewModel.openFolderInBrowser(it) },
            onCleanEmpty = { viewModel.cleanEmptyFolders(it) },
            modifier = modifier
        )
        is AppScreen.Trash -> TrashScreen(
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onRestore = { viewModel.restoreTrash(it) },
            onDeletePermanently = { viewModel.deleteTrashPermanently(it) },
            onEmptyTrash = { viewModel.emptyTrash() },
            modifier = modifier
        )
        is AppScreen.Settings -> SettingsScreen(
            userPrefs = prefs,
            cacheBytes = uiState.cacheBytes,
            onBack = { viewModel.handleBack() },
            onThemeChange = { viewModel.prefs.setThemeMode(it) },
            onViewModeChange = { viewModel.prefs.setViewMode(it) },
            onShowHiddenChange = { viewModel.setShowHidden(it) },
            onShowExtensionsChange = { viewModel.prefs.setShowExtensions(it) },
            onMoveToTrashChange = { viewModel.prefs.setMoveToTrashByDefault(it) },
            onConfirmTrashChange = { viewModel.prefs.setConfirmTrashDelete(it) },
            onWarnStorageFullChange = { viewModel.prefs.setWarnStorageFull(it) },
            onAlwaysShowDrawerChange = { viewModel.prefs.setAlwaysShowDrawerIcon(it) },
            onSizeUnitBinaryChange = { viewModel.prefs.setSizeUnitBinary(it) },
            onDateFormatChange = { viewModel.prefs.setDateFormatStyle(it) },
            onShowBookmarkMenuChange = { viewModel.prefs.setShowBookmarkMenu(it) },
            onShowQuickBarChange = { viewModel.prefs.setShowQuickCommandsBar(it) },
            onClearCache = { viewModel.clearThumbnailCache() },
            modifier = modifier
        )
        is AppScreen.ArchiveViewer -> ArchiveViewerScreen(
            archivePath = screen.path,
            uiState = uiState,
            onBack = { viewModel.handleBack() },
            onExtract = { intoSub -> viewModel.extractArchive(screen.path, intoSub) },
            modifier = modifier
        )
        is AppScreen.ImageViewer -> ImageViewerScreen(
            paths = screen.paths,
            initialIndex = screen.initialIndex,
            onBack = { viewModel.handleBack() },
            onShare = { viewModel.shareItems(listOf(it)) },
            onOpenExternal = { viewModel.openExternally(it) },
            modifier = modifier
        )
        is AppScreen.VideoPlayer -> VideoPlayerScreen(
            path = screen.path,
            onBack = { viewModel.handleBack() },
            isInPipMode = isInPipMode,
            onPauseBackgroundAudio = { viewModel.pauseAudioIfActive() },
            onOpenExternal = { viewModel.openExternally(it) },
            modifier = modifier
        )
        is AppScreen.AudioPlayer -> AudioPlayerScreen(
            audio = audioState,
            onBack = { viewModel.handleBack() },
            onTogglePlayPause = { viewModel.toggleAudioPlayPause() },
            onPrevious = { viewModel.audioPrevious() },
            onNext = { viewModel.audioNext() },
            onSeek = { viewModel.seekAudio(it) },
            onToggleShuffle = { viewModel.toggleAudioShuffle() },
            onCycleRepeat = { viewModel.cycleAudioRepeat() },
            onSelectSpeed = { viewModel.setAudioSpeed(it) },
            onPlayQueueItem = { idx -> viewModel.playAudioQueueItem(idx) },
            onRegisterProgressConsumer = { viewModel.registerAudioProgressConsumer() },
            onUnregisterProgressConsumer = { viewModel.unregisterAudioProgressConsumer() },
            modifier = modifier
        )
        is AppScreen.TextEditor -> TextEditorScreen(
            path = screen.path,
            onRead = { viewModel.readTextFile(it) },
            onSave = { f, c -> viewModel.saveTextFile(f, c) },
            onNotify = { viewModel.showToast(it) },
            onBack = { viewModel.handleBack() },
            modifier = modifier
        )
        is AppScreen.PdfViewer -> PdfViewerScreen(
            path = screen.path,
            onBack = { viewModel.handleBack() },
            onOpenExternal = { viewModel.openExternally(it) },
            modifier = modifier
        )
    }
}
