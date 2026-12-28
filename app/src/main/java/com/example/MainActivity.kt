package com.example

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.fs.AppScreen
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaCategory
import android.content.res.Configuration
import androidx.compose.runtime.mutableStateOf
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.AudioDspScope
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.ViewMode
import com.example.data.AppLocaleController
import com.example.data.AppShortcutsHelper
import com.example.data.ExternalIntegrationManager
import com.example.data.StartLocation
import com.example.ui.components.ArchivePasswordDialog
import com.example.ui.components.ConflictDialog
import com.example.ui.components.MiniAudioPlayerBar
import com.example.ui.components.PackageInspectorDialog
import com.example.ui.components.PickerMode
import com.example.ui.components.TodFilesDrawerSheet
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.screens.AnalysisScreen
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.ArchiveViewerScreen
import com.example.ui.screens.AudioPlayerScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.CategoryScreen
import com.example.ui.screens.CompareScreen
import com.example.ui.screens.EpubViewerScreen
import com.example.ui.screens.HexViewerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageViewerScreen
import com.example.ui.screens.OfficePreviewScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.SafBrowserScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TextEditorScreen
import com.example.ui.screens.TrashScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.todFilesWindowInsets
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.TodFilesTheme
import com.example.ui.theme.applyWindowStatusBarVisibility
import com.example.ui.theme.shouldHideTopBars
import com.example.viewmodel.BrowserViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()
    private val isInPipModeState = mutableStateOf(false)
    private var isColdLaunch = false
    private var hideStatusBarActive: Boolean? = null

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocaleController.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Use the Core API: no Activity ProtectionLayout over the Compose content.
        WindowCompat.enableEdgeToEdge(window)
        isColdLaunch = savedInstanceState == null &&
            (intent?.action == Intent.ACTION_MAIN || intent?.action == null)
        handleIncomingIntent(intent)

        setContent {
            val prefs by viewModel.userPrefs.collectAsStateWithLifecycle()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val audioState by viewModel.audioState.collectAsStateWithLifecycle()
            val audioDspStatus by viewModel.audioDspStatus.collectAsStateWithLifecycle()
            val installState by viewModel.installState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            // The active route owns the window, even while AnimatedContent retains the old player.
            val fullscreen = rememberSaveable(uiState.screen) { mutableStateOf(false) }
            val videoFullscreen = uiState.screen is AppScreen.VideoPlayer && fullscreen.value
            val hideStatusBar = shouldHideTopBars(prefs.statusBarMode, uiState.screen, videoFullscreen)
            SideEffect { hideStatusBarActive = hideStatusBar }

            // Only the explicit video fullscreen toggle controls the bottom navigation bar.
            // The theme applies the top-bar policy independently, including on player exit.
            if (videoFullscreen) {
                DisposableEffect(window) {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    val navigation = WindowInsetsCompat.Type.navigationBars()
                    controller.hide(navigation)
                    onDispose { controller.show(navigation) }
                }
            }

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

            val safTreeLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val data = result.data
                    val treeUri = data?.data
                    if (treeUri != null) {
                        viewModel.persistSafTree(treeUri, data.flags)
                    }
                }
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

            LaunchedEffect(Unit) {
                if (isColdLaunch) {
                    isColdLaunch = false
                    if (uiState.hasStoragePermission && uiState.screen is AppScreen.Home) {
                        val targetPath = withContext(Dispatchers.IO) {
                            when (prefs.startLocation) {
                                StartLocation.HOME -> null
                                StartLocation.INTERNAL_STORAGE ->
                                    Environment.getExternalStorageDirectory().absolutePath
                                        .takeIf { File(it).isDirectory }
                                StartLocation.LAST_FOLDER ->
                                    prefs.recentFolderPaths.firstOrNull { File(it).isDirectory }
                                StartLocation.FAVORITE_FOLDER ->
                                    prefs.startFavoritePath?.takeIf { File(it).exists() }
                            }
                        }
                        if (targetPath != null && uiState.screen is AppScreen.Home) {
                            viewModel.openBookmark(targetPath)
                        }
                    }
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

            TodFilesTheme(
                themeMode = prefs.themeMode,
                hideStatusBar = hideStatusBar
            ) {
                val ext = LocalTodFilesColors.current

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = gesturesEnabled,
                    scrimColor = if (ext.isAmoledDark) Color.Black.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.34f),
                    drawerContent = {
                        TodFilesDrawerSheet(
                            hideStatusBar = hideStatusBar,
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
                            onClearHistory = { viewModel.prefs.clearRecentFolders() },
                            onRemoveHistoryItem = { path -> viewModel.prefs.removeRecentFolder(path) },
                            onOpenBookmark = { path ->
                                scope.launch { drawerState.close() }
                                viewModel.openBookmark(path)
                            },
                            onOpenVault = {
                                scope.launch { drawerState.close() }
                                viewModel.navigateTo(AppScreen.Vault)
                            }
                        )
                    }
                ) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        // The outer modifier owns system-bar padding; never let Scaffold
                        // reserve the hidden status bar or a second set of insets.
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .todFilesWindowInsets(hideStatusBar)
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
                                        audioDspStatus = audioDspStatus,
                                        viewModel = viewModel,
                                        onOpenDrawer = { scope.launch { drawerState.open() } },
                                        onRequestPermission = requestStoragePermission,
                                        onAddSafTree = {
                                            val treeIntent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                                                addFlags(
                                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                                                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                                                )
                                            }
                                            try {
                                                safTreeLauncher.launch(treeIntent)
                                            } catch (_: ActivityNotFoundException) {
                                                viewModel.showToast(getString(R.string.settings_saf_picker_unavailable))
                                            } catch (_: SecurityException) {
                                                viewModel.showToast(getString(R.string.settings_saf_picker_unavailable))
                                            } catch (_: IllegalStateException) {
                                                viewModel.showToast(getString(R.string.settings_saf_picker_unavailable))
                                            } catch (_: IllegalArgumentException) {
                                                viewModel.showToast(getString(R.string.settings_saf_picker_unavailable))
                                            }
                                        },
                                        isInPipMode = isInPipModeState.value,
                                        videoFullscreen = videoFullscreen,
                                        onToggleVideoFullscreen = { fullscreen.value = !fullscreen.value },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                // Spotify Encore Floating Pill Mini Audio Player Bar
                                if (!isInPipModeState.value &&
                                    audioState.hasTrack &&
                                    uiState.screen !is AppScreen.AudioPlayer &&
                                    uiState.screen !is AppScreen.VideoPlayer
                                ) {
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
                                        onUnregisterProgressConsumer = { viewModel.unregisterAudioProgressConsumer() },
                                        onPrevious = { viewModel.audioPrevious() }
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

                uiState.inspectingPackage?.let { summary ->
                    PackageInspectorDialog(
                        summary = summary,
                        installState = installState,
                        canRequestInstalls = viewModel.canRequestPackageInstalls(),
                        useBinaryUnits = prefs.sizeUnitBinary,
                        onDismiss = { viewModel.dismissPackageInspector() },
                        onInstallLegacyApk = { viewModel.installLegacyApk(it) },
                        onInstallSplitContainer = { viewModel.installSplitContainer(it) },
                        onCancelInstall = { viewModel.cancelSplitInstall() },
                        onRequestInstallPermission = { viewModel.requestUnknownSourcesPermission() }
                    )
                }

                uiState.archivePasswordPrompt?.let { prompt ->
                    ArchivePasswordDialog(
                        archiveName = prompt.archiveName,
                        isWrongPassword = prompt.isWrongPassword,
                        onSubmit = { chars -> viewModel.submitArchivePassword(chars) },
                        onDismiss = { viewModel.dismissArchivePassword() }
                    )
                }

                uiState.pendingOpenChoice?.let { choice ->
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissOpenChoice() },
                        shape = TodFilesRadius.OneUiCard,
                        title = { Text(stringResource(R.string.open_choice_title)) },
                        text = { Text(choice.item.name) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    viewModel.dismissOpenChoice()
                                    viewModel.openItem(choice.item, choice.siblings, bypassAssociation = true)
                                }
                            ) {
                                Text(stringResource(R.string.open_choice_internal))
                            }
                        },
                        dismissButton = {
                            Row {
                                TextButton(
                                    onClick = {
                                        viewModel.dismissOpenChoice()
                                        viewModel.openExternally(choice.item.path)
                                    }
                                ) {
                                    Text(stringResource(R.string.open_choice_external))
                                }
                                TextButton(onClick = { viewModel.dismissOpenChoice() }) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        }
                    )
                }

                uiState.pendingSharedSend?.let { shared ->
                    val defaultDir = remember(uiState.screen) {
                        val cur = uiState.screen
                        if (cur is AppScreen.Browser && File(cur.path).isDirectory) {
                            cur.path
                        } else {
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
                        }
                    }
                    UniversalPickerDialog(
                        mode = PickerMode.FOLDER,
                        title = stringResource(R.string.picker_external_save_title),
                        initialPath = defaultDir,
                        volumes = uiState.volumes,
                        bookmarks = prefs.bookmarks,
                        recentPaths = prefs.recentFolderPaths,
                        requireWritable = true,
                        saveFileNameInitial = shared.initialSingleName,
                        onConfirmSaveInFolder = { folderPath, customName ->
                            viewModel.confirmIncomingSendToFolder(folderPath, customName)
                        },
                        onDismiss = { viewModel.dismissPendingSharedSend() },
                        onConfirmPaths = { selected ->
                            selected.firstOrNull()?.let { viewModel.confirmIncomingSendToFolder(it, null) }
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hideStatusBarActive == true) applyWindowStatusBarVisibility(window, window.decorView, true)
        viewModel.refreshPermissionAndHome()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.onAppBackgrounded()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideStatusBarActive?.let { applyWindowStatusBarVisibility(window, window.decorView, it) }
        }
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
        if (!isInPictureInPictureMode && hideStatusBarActive == true) {
            applyWindowStatusBarVisibility(window, window.decorView, true)
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            AppShortcutsHelper.ACTION_SHORTCUT_STORAGE -> {
                val root = Environment.getExternalStorageDirectory().absolutePath
                viewModel.navigateTo(AppScreen.Browser(root, root))
            }
            AppShortcutsHelper.ACTION_SHORTCUT_DOWNLOADS -> {
                viewModel.openDownloadsFolderInBrowser()
            }
            AppShortcutsHelper.ACTION_SHORTCUT_VAULT -> {
                viewModel.navigateTo(AppScreen.Vault)
            }
            AppShortcutsHelper.ACTION_SHORTCUT_ANALYSIS -> {
                viewModel.navigateTo(AppScreen.Analysis)
            }
            Intent.ACTION_APPLICATION_PREFERENCES -> {
                viewModel.navigateTo(AppScreen.Settings)
            }
            android.app.DownloadManager.ACTION_VIEW_DOWNLOADS -> {
                viewModel.openDownloadsFolderInBrowser()
            }
            "org.openintents.action.VIEW_DIRECTORY" -> {
                val uri = intent.data
                if (uri != null) {
                    viewModel.handleExternalViewUri(uri, "resource/folder")
                } else {
                    viewModel.openDownloadsFolderInBrowser()
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data
                if (uri != null) {
                    viewModel.handleExternalViewUri(uri, intent.type)
                } else if (com.example.data.ExternalUriResolver.isDirectoryMime(intent.type)) {
                    viewModel.openDownloadsFolderInBrowser()
                }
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
    audioDspStatus: AudioDspRuntimeStatus,
    viewModel: BrowserViewModel,
    onOpenDrawer: () -> Unit,
    onRequestPermission: () -> Unit,
    onAddSafTree: () -> Unit,
    isInPipMode: Boolean,
    videoFullscreen: Boolean,
    onToggleVideoFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultState by viewModel.vaultState.collectAsStateWithLifecycle()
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
            modifier = modifier,
            onOpenPinnedPath = { viewModel.openBookmark(it) },
            onSaveHomeCustomization = { hidden, order, cols, scale, pinned, startLoc, startFav ->
                viewModel.prefs.setHomeCustomization(hidden, order, cols, scale, pinned, startLoc, startFav)
            },
            onResetHomeCustomization = { viewModel.prefs.resetHomeCustomization() }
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
            onSetSort = { field, order -> viewModel.setSort(field, order, screen.path) },
            onSetViewMode = { mode, folderPath -> viewModel.setViewMode(mode, folderPath) },
            onUpdateDisplaySettings = { settings, folderPath -> viewModel.updateDisplaySettings(settings, folderPath) },
            onResetDisplaySettings = { folderPath -> viewModel.resetDisplaySettings(folderPath) },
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
            modifier = modifier,
            onSearchFilterChange = { viewModel.updateSearchFilter(it) },
            onSearchSubmit = { viewModel.submitSearchQuery(it) },
            onCancelSearch = { viewModel.cancelSearch() },
            onRemoveSearchHistory = { viewModel.removeSearchHistoryItem(it) },
            onClearSearchHistory = { viewModel.clearSearchHistory() },
            onInvertSelection = { viewModel.invertSelection(it) },
            onSelectByExtension = { list, ext -> viewModel.selectByExtension(list, ext) },
            onSelectByCategory = { list, kind -> viewModel.selectByCategory(list, kind) },
            onBatchRename = { list, spec -> viewModel.executeBatchRename(list, spec) },
            onResetFolderSort = { viewModel.resetFolderSort(it) },
            onSetGroupMode = { viewModel.setGroupMode(it) },
            onSaveScrollPosition = { p, idx, off -> viewModel.saveScrollPosition(p, idx, off) },
            onGetScrollPosition = { p -> viewModel.getScrollPosition(p) },
            onCompressAdvanced = { paths, dest, name, level, tarContainer ->
                viewModel.compressItemsAdvanced(paths, dest, name, level, tarContainer)
            },
            onCompressAdvancedWithPassword = { paths, dest, name, level, tarContainer, pw ->
                viewModel.compressItemsAdvanced(paths, dest, name, level, tarContainer, pw)
            },
            onCreateFolderInDir = { dirPath, name ->
                viewModel.createFolder(dirPath, name)
            },
            onCopyMoveTo = { paths, destDir, move ->
                viewModel.copyOrMoveItemsTo(paths, destDir, move)
            },
            onComputeChecksums = { f, algs, prog -> viewModel.computeChecksums(f, algs, prog) },
            onParseChecksumFile = { f -> viewModel.parseChecksumFile(f) },
            onInspectMetadata = { item -> viewModel.inspectAdvancedMetadata(item) },
            onOpenHexViewer = { p -> viewModel.openHexViewer(p) },
            onOpenCompare = { left, right -> viewModel.openCompare(left, right) },
            onCompressExtended = { paths, dest, name, fmt ->
                viewModel.compressItemsExtended(paths, dest, name, fmt)
            },
            onAudioTagsSaved = { path -> viewModel.invalidateAudioArtworkAndRefresh(path) },
            onSavePlaylists = { playlists -> viewModel.savePlaylists(playlists) },
            onPlayQueue = { paths, idx -> viewModel.playAudioQueue(paths, idx) },
            onMoveToVault = { paths -> viewModel.moveSelectionToVault(paths) },
            onNotify = { viewModel.showToast(it) }
        )
        is AppScreen.Category -> CategoryScreen(
            category = screen.category,
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onOpenItem = { item, list -> viewModel.openItem(item, list) },
            onToggleViewMode = {
                viewModel.setViewMode(DisplayLayoutMath.nextViewMode(prefs.viewMode))
            },
            onUpdateDisplaySettings = { settings, folderPath -> viewModel.updateDisplaySettings(settings, folderPath) },
            onResetDisplaySettings = { folderPath -> viewModel.resetDisplaySettings(folderPath) },
            onRefresh = { viewModel.loadCategory(screen.category) },
            onMoreFiles = { viewModel.loadCategory(screen.category, more = true) },
            modifier = modifier,
            favoriteAudioPaths = prefs.favoriteAudioPaths.toSet(),
            audioPlayHistory = prefs.audioPlayHistory,
            audioPlayCounts = prefs.audioPlayCounts,
            hasSavedAudioQueue = prefs.audioLastQueuePaths.isNotEmpty(),
            onRestoreLastQueue = {
                viewModel.restoreLastAudioQueuePaused(notify = true)
            },
            playlists = prefs.playlists,
            onSavePlaylists = { playlists -> viewModel.savePlaylists(playlists) },
            onPlayQueue = { paths, idx -> viewModel.playAudioQueue(paths, idx) },
            onToggleFavoriteAudio = { path -> viewModel.toggleFavoriteAudio(path) },
            onPlayNext = { path -> viewModel.insertAudioPlayNext(path) },
            onAddToQueue = { path -> viewModel.appendAudioToQueue(path) },
            onAudioTagsSaved = { path -> viewModel.invalidateAudioArtworkAndRefresh(path) },
            onNotify = { viewModel.showToast(it) },
            onShareItems = { viewModel.shareItems(it) },
            onToggleBookmark = { viewModel.toggleBookmark(it) },
            onRenameItem = { p, n -> viewModel.renameItem(p, n) },
            onDeleteItems = { paths, perm -> viewModel.deleteItems(paths, perm) },
            onCopyMoveTo = { paths, destDir, move -> viewModel.copyOrMoveItemsTo(paths, destDir, move) },
            onShowInFolder = { p -> File(p).parent?.let { viewModel.openFolderInBrowser(it) } },
            onComputeSha256 = { viewModel.computeSha256(it) },
            onInspectMetadata = { viewModel.inspectAdvancedMetadata(it) }
        )
        is AppScreen.Apps -> AppsScreen(
            uiState = uiState,
            onBack = { viewModel.handleBack() },
            onRefresh = { viewModel.loadApps(force = true) },
            onLoadPackageFiles = { force -> viewModel.loadPackageFiles(force) },
            onMorePackages = { viewModel.loadPackageFiles(more = true) },
            onCancelPackageFiles = { viewModel.cancelPackageFilesScan() },
            onInspectInstalledApp = { viewModel.inspectInstalledApp(it) },
            onInspectPackageFile = { viewModel.inspectPackageFile(it) },
            onLaunch = { viewModel.launchApp(it) },
            onBackup = { viewModel.backupAppApk(it) },
            onInfo = { viewModel.openAppInfo(it) },
            onUninstall = { viewModel.uninstallApp(it) },
            modifier = modifier,
            useBinaryUnits = prefs.sizeUnitBinary,
            onShareApp = { viewModel.shareInstalledApp(it) }
        )
        is AppScreen.Analysis -> AnalysisScreen(
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onRescan = { viewModel.runStorageAnalysis() },
            onOpenFile = { viewModel.openItem(it, uiState.analysisReport?.largestFiles.orEmpty()) },
            onOpenFolder = { viewModel.openFolderInBrowser(it) },
            onCleanEmpty = { viewModel.cleanEmptyFolders(it) },
            modifier = modifier,
            onCancelAnalysis = { viewModel.cancelAnalysis() },
            onDeleteItems = { paths, perm -> viewModel.deleteAnalysisItems(paths, perm) }
        )
        is AppScreen.Trash -> TrashScreen(
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onRestore = { viewModel.restoreTrash(it) },
            onDeletePermanently = { viewModel.deleteTrashPermanently(it) },
            onEmptyTrash = { viewModel.emptyTrash() },
            onRestoreSelected = { viewModel.restoreTrashBatch(it) },
            onDeleteSelectedPermanently = { viewModel.deleteTrashBatchPermanently(it) },
            resolvePreviewPath = { viewModel.resolveTrashPreviewPath(it) },
            modifier = modifier
        )
        is AppScreen.Vault -> VaultScreen(
            vaultState = vaultState,
            vaultRepo = viewModel.vaultRepo,
            volumes = uiState.volumes,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onOpenPreviewFile = { previewFile -> viewModel.openVaultPreviewFile(previewFile) },
            onNotify = { viewModel.showToast(it) },
            modifier = modifier
        )
        is AppScreen.Settings -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            SettingsScreen(
                userPrefs = prefs,
                onBack = { viewModel.handleBack() },
                onThemeChange = { viewModel.prefs.setThemeMode(it) },
                onViewModeChange = { viewModel.setViewMode(it) },
                onUpdateDisplaySettings = { settings, folderPath -> viewModel.updateDisplaySettings(settings, folderPath) },
                onResetDisplaySettings = { folderPath -> viewModel.resetDisplaySettings(folderPath) },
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
                thumbnailCacheBytes = uiState.thumbnailCacheBytes,
                cacheBreakdown = uiState.cacheBreakdown,
                onClearOrphanCache = { viewModel.clearOrphanCache() },
                onClearRecoverableCache = { viewModel.clearRecoverableCache() },
                onClearThumbnailCacheOnly = { viewModel.clearThumbnailCacheOnly() },
                onSaveSlideshowDefaults = { interval, shuffle, repeat ->
                    viewModel.prefs.setSlideshowDefaults(interval, shuffle, repeat)
                },
                onSaveVideoDefaultFit = { mode -> viewModel.prefs.setVideoDefaultFitMode(mode) },
                onSaveReaderPrefs = { fs, ls, mg, theme ->
                    viewModel.prefs.setReaderPrefs(fs, ls, mg, theme)
                },
                onSaveHexDefaultBpr = { bpr -> viewModel.prefs.setHexDefaultBytesPerRow(bpr) },
                onSetFileAssociation = { cat, mode -> viewModel.prefs.setFileAssociation(cat, mode) },
                onResetFileAssociations = { viewModel.prefs.resetFileAssociations() },
                onAddSafTree = onAddSafTree,
                onRemoveSafTree = { uri -> viewModel.removeSafTree(uri) },
                safTreeStatuses = uiState.safTreeStatuses,
                onOpenSafTree = { uri -> viewModel.openSafTree(uri) },
                onApplyBackupSnapshot = {
                    viewModel.prefs.applySnapshotPreservingSaf(it)
                    ExternalIntegrationManager.applyMode(context, it.externalAccessMode)
                    viewModel.reloadMusicDsp()
                },
                onResetPrefsCategory = {
                    viewModel.prefs.resetCategory(it)
                    ExternalIntegrationManager.applyMode(context, viewModel.prefs.state.value.externalAccessMode)
                    viewModel.reloadMusicDsp()
                },
                onChangeMediaEfficiencyMode = { mode ->
                    viewModel.prefs.setMediaEfficiencyMode(mode)
                    viewModel.reloadMusicDsp()
                },
                onStatusBarModeChange = { mode ->
                    viewModel.prefs.setStatusBarMode(mode)
                },
                onExternalAccessModeChange = { mode ->
                    viewModel.prefs.setExternalAccessMode(mode)
                    ExternalIntegrationManager.applyMode(context, mode)
                },
                onOpenVault = { viewModel.navigateTo(AppScreen.Vault) },
                onAutoLockVaultChange = { viewModel.prefs.setAutoLockVaultOnBackground(it) },
                onNotify = { viewModel.showToast(it) },
                modifier = modifier
            )
        }
        is AppScreen.ArchiveViewer -> ArchiveViewerScreen(
            archivePath = screen.path,
            uiState = uiState,
            onBack = { viewModel.handleBack() },
            onExtract = { intoSub -> viewModel.extractArchive(screen.path, intoSub) },
            modifier = modifier,
            onExtractTo = { dest, selected, conflict ->
                viewModel.extractArchiveTo(screen.path, dest, selected, conflict)
            },
            onOpenEntry = { entryName -> viewModel.openArchiveEntry(screen.path, entryName) },
            onAddFilesToZip = { targetFolder, files ->
                viewModel.addFilesToZipArchive(screen.path, targetFolder, files)
            },
            onRemoveEntriesFromZip = { selectedPaths ->
                viewModel.removeEntriesFromZipArchive(screen.path, selectedPaths)
            },
            bookmarks = prefs.bookmarks,
            recentPaths = prefs.recentFolderPaths
        )
        is AppScreen.ImageViewer -> ImageViewerScreen(
            paths = screen.paths,
            initialIndex = screen.initialIndex,
            onBack = { viewModel.handleBack() },
            onShare = { viewModel.shareItems(listOf(it)) },
            onOpenExternal = { viewModel.openExternally(it) },
            onSaveRotation = { path, deg -> viewModel.saveImageRotation(path, deg) },
            onDeleteImage = { path -> viewModel.deleteImageFromViewer(path) },
            onCleanMetadataLossless = { path, replaceOriginal ->
                viewModel.cleanImageMetadataLossless(path, replaceOriginal)
            },
            slideshowIntervalSec = prefs.slideshowIntervalSec,
            slideshowShuffle = prefs.slideshowShuffle,
            slideshowRepeat = prefs.slideshowRepeat,
            modifier = modifier
        )
        is AppScreen.VideoPlayer -> VideoPlayerScreen(
            path = screen.path,
            onBack = { viewModel.handleBack() },
            queuePaths = screen.queuePaths,
            initialIndex = screen.initialIndex,
            isInPipMode = isInPipMode,
            isFullscreen = videoFullscreen,
            onToggleFullscreen = onToggleVideoFullscreen,
            defaultAspectMode = prefs.videoDefaultFitMode,
            efficiencyMode = prefs.mediaEfficiencyMode,
            videoDspProfile = prefs.videoDspProfile,
            customVideoAudioPresets = prefs.customAudioPresetsFor(AudioDspScope.VIDEO),
            videoVisualProfile = prefs.videoVisualProfile,
            customVideoPresets = prefs.customVideoPresets,
            subtitleStylePrefs = prefs.subtitleStylePrefs,
            videoBehaviorPrefs = prefs.videoBehaviorPrefs,
            savedPositionMs = { p -> prefs.videoPositionFor(p) },
            onSaveVideoPosition = { p, pos, dur -> viewModel.prefs.saveVideoPosition(p, pos, dur) },
            onChangeEfficiencyMode = { mode ->
                viewModel.prefs.setMediaEfficiencyMode(mode)
                viewModel.reloadMusicDsp()
            },
            onSaveVideoDspProfile = { profile -> viewModel.prefs.setAudioDspProfile(AudioDspScope.VIDEO, profile) },
            onResetVideoDspProfile = { viewModel.prefs.resetAudioDspProfile(AudioDspScope.VIDEO) },
            onSaveCustomVideoAudioPreset = { name, profile -> viewModel.prefs.saveCustomAudioPreset(AudioDspScope.VIDEO, name, profile) },
            onRenameCustomVideoAudioPreset = { id, name -> viewModel.prefs.renameCustomAudioPreset(id, name) },
            onDeleteCustomVideoAudioPreset = { id -> viewModel.prefs.deleteCustomAudioPreset(id) },
            onSaveVideoVisualProfile = { profile -> viewModel.prefs.setVideoVisualProfile(profile) },
            onResetVideoVisualProfile = { viewModel.prefs.resetVideoVisualProfile() },
            onSaveCustomVideoPreset = { name, profile -> viewModel.prefs.saveCustomVideoPreset(name, profile) },
            onRenameCustomVideoPreset = { id, name -> viewModel.prefs.renameCustomVideoPreset(id, name) },
            onDeleteCustomVideoPreset = { id -> viewModel.prefs.deleteCustomVideoPreset(id) },
            onSaveSubtitleStyle = { style -> viewModel.prefs.setSubtitleStylePrefs(style) },
            onResetSubtitleStyle = { viewModel.prefs.resetSubtitleStylePrefs() },
            onSaveVideoBehavior = { behavior -> viewModel.prefs.setVideoBehaviorPrefs(behavior) },
            onHandoffToBackgroundAudio = { p, pos, spd, keepPitch ->
                viewModel.handoffVideoToBackgroundAudio(p, pos, spd, keepPitch)
            },
            onPauseBackgroundAudio = { viewModel.stopAudio() },
            onOpenExternal = { viewModel.openExternally(it) },
            onNotify = { viewModel.showToast(it) },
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
            efficiencyMode = prefs.mediaEfficiencyMode,
            musicDspProfile = prefs.musicDspProfile,
            dspStatus = audioDspStatus,
            customMusicPresets = prefs.customAudioPresetsFor(AudioDspScope.MUSIC),
            onChangeEfficiencyMode = { mode ->
                viewModel.prefs.setMediaEfficiencyMode(mode)
                viewModel.reloadMusicDsp()
            },
            onSaveMusicDspProfile = { profile ->
                viewModel.prefs.setAudioDspProfile(AudioDspScope.MUSIC, profile)
                viewModel.reloadMusicDsp()
            },
            onResetMusicDspProfile = {
                viewModel.prefs.resetAudioDspProfile(AudioDspScope.MUSIC)
                viewModel.reloadMusicDsp()
            },
            onSaveCustomMusicPreset = { name, profile -> viewModel.prefs.saveCustomAudioPreset(AudioDspScope.MUSIC, name, profile) },
            onRenameCustomMusicPreset = { id, name -> viewModel.prefs.renameCustomAudioPreset(id, name) },
            onDeleteCustomMusicPreset = { id -> viewModel.prefs.deleteCustomAudioPreset(id) },
            onSetSleepTimer = { mode, minutes -> viewModel.setAudioSleepTimer(mode, minutes) },
            onCancelSleepTimer = { viewModel.cancelAudioSleepTimer() },
            onNotify = { viewModel.showToast(it) },
            showRemainingTime = prefs.audioShowRemainingTime,
            favoriteAudioPaths = prefs.favoriteAudioPaths.toSet(),
            useBinaryUnits = prefs.sizeUnitBinary,
            onToggleRemainingTime = { viewModel.prefs.setAudioShowRemainingTime(it) },
            onSelectSpeedAndPitch = { spd, pitch -> viewModel.setAudioSpeedAndPitch(spd, pitch) },
            onSetAbLoop = { a, b, active -> viewModel.setAudioAbLoop(a, b, active) },
            onClearAbLoop = { viewModel.clearAudioAbLoop() },
            onMoveQueueItem = { from, to -> viewModel.moveAudioQueueItem(from, to) },
            onRemoveQueueItem = { idx -> viewModel.removeAudioQueueItem(idx) },
            onClearQueue = { viewModel.clearAudioQueue() },
            onToggleFavorite = { p -> viewModel.toggleFavoriteAudio(p) },
            onSaveQueueAsPlaylist = { name -> viewModel.saveAudioQueueAsPlaylist(name) },
            onShowInFolder = { p -> File(p).parent?.let { viewModel.openFolderInBrowser(it) } },
            onShareTrack = { p -> viewModel.shareItems(listOf(p)) },
            onAudioTagsSaved = { p -> viewModel.invalidateAudioArtworkAndRefresh(p) },
            modifier = modifier
        )
        is AppScreen.TextEditor -> TextEditorScreen(
            path = screen.path,
            onRead = { viewModel.readTextFile(it) },
            onSave = { f, c -> viewModel.saveTextFile(f, c) },
            onNotify = { viewModel.showToast(it) },
            onBack = { viewModel.handleBack() },
            modifier = modifier,
            onLoadDocument = { f, enc -> viewModel.loadTextDocument(f, enc) },
            onSaveDocument = { f, txt, enc, eol, snap, force ->
                viewModel.saveTextDocumentAtomic(f, txt, enc, eol, snap, force)
            },
            onOpenHexViewer = { p -> viewModel.openHexViewer(p) },
            onReadTextChunk = { f, off, len, enc, known ->
                viewModel.techTools.readTextChunk(f, off, len, enc, known)
            },
            onBuildSparseIndex = { f -> viewModel.techTools.buildSparseLineIndex(f) },
            onSearchLargeText = { f, q, off, enc ->
                viewModel.techTools.searchTextInLargeFile(f, q, off, enc)
            },
            volumes = uiState.volumes,
            bookmarks = prefs.bookmarks,
            recentPaths = prefs.recentFolderPaths
        )
        is AppScreen.PdfViewer -> PdfViewerScreen(
            path = screen.path,
            onBack = { viewModel.handleBack() },
            onOpenExternal = { viewModel.openExternally(it) },
            initialPage = prefs.documentPositionFor(screen.path),
            bookmarks = prefs.documentBookmarksFor(screen.path),
            onSavePage = { page -> viewModel.prefs.saveDocumentPosition(screen.path, page) },
            onToggleBookmark = { page -> viewModel.prefs.toggleDocumentBookmark(screen.path, page) },
            onShare = { viewModel.shareItems(listOf(it)) },
            modifier = modifier
        )
        is AppScreen.EpubViewer -> EpubViewerScreen(
            path = screen.path,
            initialChapterIndex = prefs.documentPositionFor(screen.path),
            bookmarks = prefs.documentBookmarksFor(screen.path),
            fontSizeSp = prefs.readerFontSizeSp,
            lineSpacingPct = prefs.readerLineSpacingPct,
            marginDp = prefs.readerMarginDp,
            readerTheme = prefs.readerTheme,
            onSaveChapter = { ch -> viewModel.prefs.saveDocumentPosition(screen.path, ch) },
            onToggleBookmark = { ch -> viewModel.prefs.toggleDocumentBookmark(screen.path, ch) },
            onUpdateReaderPrefs = { fs, ls, mg, theme ->
                viewModel.prefs.setReaderPrefs(fs, ls, mg, theme)
            },
            onBack = { viewModel.handleBack() },
            onOpenExternal = { viewModel.openExternally(it) },
            modifier = modifier
        )
        is AppScreen.OfficePreview -> OfficePreviewScreen(
            path = screen.path,
            onBack = { viewModel.handleBack() },
            onOpenExternal = { viewModel.openExternally(it) },
            modifier = modifier,
            onShare = { viewModel.shareItems(listOf(it)) },
            onNotify = { viewModel.showToast(it) }
        )
        is AppScreen.HexViewer -> HexViewerScreen(
            sourcePath = screen.path,
            techTools = viewModel.techTools,
            onNotify = { viewModel.showToast(it) },
            onBack = { viewModel.handleBack() },
            defaultBytesPerRow = prefs.hexDefaultBytesPerRow,
            modifier = modifier
        )
        is AppScreen.Compare -> CompareScreen(
            leftPath = screen.leftPath,
            initialRightPath = screen.rightPath,
            techTools = viewModel.techTools,
            onBack = { viewModel.handleBack() },
            modifier = modifier,
            volumes = uiState.volumes,
            bookmarks = prefs.bookmarks,
            recentPaths = prefs.recentFolderPaths
        )
        is AppScreen.SafBrowser -> SafBrowserScreen(
            rootTreeUriString = screen.treeUri,
            safRepo = viewModel.safRepo,
            uiState = uiState,
            userPrefs = prefs,
            onBack = { viewModel.handleBack() },
            onOpenSafFile = { uri, mime -> viewModel.handleExternalViewUri(uri, mime) },
            onNotify = { viewModel.showToast(it) },
            modifier = modifier,
            onMoveSafToTrash = { docs -> viewModel.moveSafDocumentsToTrash(docs) }
        )
    }
}
