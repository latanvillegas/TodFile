package com.example

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.fs.DisplaySettings
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileItem
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.AppScreen
import com.example.core.fs.CategorySummary
import com.example.core.fs.MediaCategory
import com.example.core.fs.SafePathGuard
import com.example.core.fs.StatusBarMode
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.ViewMode
import com.example.data.AppLocaleController
import com.example.data.AppPreferences
import com.example.data.ExternalUriResolver
import com.example.data.MediaCategoryRepository
import com.example.data.StorageVolumesRepository
import com.example.data.UserPrefs
import com.example.service.TodFilesDocumentsProviderHelper
import com.example.ui.components.ExplorerBreadcrumbStrip
import com.example.ui.components.FileGridTile
import com.example.ui.components.FileListRow
import com.example.ui.components.PickerMode
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.components.buildFilePathBreadcrumbs
import com.example.ui.screens.HomeScreen
import com.example.viewmodel.BrowserUiState
import com.example.ui.theme.todFilesWindowInsets
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesRadius
import com.example.ui.theme.TodFilesTheme
import com.example.ui.theme.applyWindowStatusBarVisibility
import com.example.ui.theme.paperSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class ExternalPickerTab {
    RECENTS,
    DOWNLOADS,
    IMAGES,
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    ARCHIVES,
    FOLDERS,
    FAVORITES
}

private enum class ExternalPickerSort {
    RECENT,
    NAME,
    SIZE
}

/**
 * Full-featured TodFiles system picker & Save-As sheet for external apps (such as Gemini file uploads,
 * browsers, messengers, and email clients) invoking `ACTION_GET_CONTENT`, `ACTION_OPEN_DOCUMENT`, `ACTION_PICK`,
 * `org.openintents.action.PICK_FILE`, `org.openintents.action.PICK_DIRECTORY`, or `ACTION_CREATE_DOCUMENT`.
 *
 * - Provides a full-screen tablet-ready visual explorer with Category chips, real Moon+ Reader covers,
 *   high-res Grid/List toggle, Folder browser, Search, and multi-select dock.
 * - Delivers properly typed `ClipData` MIME descriptions and scoped SAF document URI grants.
 */
class ExternalPickerActivity : ComponentActivity() {

    private val hasPermState = mutableStateOf(false)
    private var completedWithResult = false
    private var hideStatusBarActive = false

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocaleController.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Use the Core API: no Activity ProtectionLayout over the Compose content.
        WindowCompat.enableEdgeToEdge(window)
        hasPermState.value = checkStorageAccess()

        val prefsRepo = AppPreferences(applicationContext)
        val volumesRepo = StorageVolumesRepository(applicationContext)
        val mediaRepo = MediaCategoryRepository(applicationContext)

        val action = intent?.action.orEmpty()
        if (!prefsRepo.state.value.externalAccessMode.allowsPicker ||
            action !in setOf(Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_PICK,
                ACTION_OI_PICK_FILE, ACTION_OI_PICK_DIRECTORY, Intent.ACTION_CREATE_DOCUMENT)
        ) {
            cancelAndFinish()
            return
        }
        val isPickDirectory = action == ACTION_OI_PICK_DIRECTORY
        val isCreateDocument = action == Intent.ACTION_CREATE_DOCUMENT
        val allowMultiple = !isPickDirectory && !isCreateDocument &&
            (intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true)

        val mimePatterns = buildList {
            val extraMimes = intent?.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
            if (!extraMimes.isNullOrEmpty()) {
                extraMimes.filterNotNull().forEach { add(it) }
            } else {
                intent?.type?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }

        val initialSuggestedName = if (isCreateDocument) {
            val rawTitle = intent?.getStringExtra(Intent.EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "Document"
            ExternalUriResolver.sanitizeDisplayName(rawTitle, intent?.type ?: "*/*")
        } else {
            null
        }

        val initialDir = resolveStartingDirectory()

        setContent {
            val userPrefs by prefsRepo.state.collectAsStateWithLifecycle()
            val hasPerm by remember { hasPermState }
            var volumes by remember { mutableStateOf<List<StorageVolumeInfo>>(emptyList()) }
            val hideStatusBar = userPrefs.statusBarMode == StatusBarMode.HIDE_ALWAYS
            hideStatusBarActive = hideStatusBar

            val legacyPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) {
                hasPermState.value = checkStorageAccess()
            }
            val allFilesLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) {
                hasPermState.value = checkStorageAccess()
            }

            LaunchedEffect(hasPerm) {
                if (hasPerm) {
                    volumes = volumesRepo.loadVolumes()
                }
            }

            TodFilesTheme(
                themeMode = userPrefs.themeMode,
                hideStatusBar = hideStatusBar
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .paperSurface()
                        .todFilesWindowInsets(hideStatusBar)
                ) {
                    if (!hasPerm) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(32.dp)
                        ) {
                            Text(
                                text = getString(R.string.perm_denied_notice),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        val sIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                            data = Uri.parse("package:$packageName")
                                        }
                                        runCatching { allFilesLauncher.launch(sIntent) }.onFailure {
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
                            ) {
                                Text(getString(R.string.perm_grant))
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = { cancelAndFinish() }) {
                                Text(getString(R.string.action_cancel))
                            }
                        }
                    } else if (isPickDirectory || isCreateDocument) {
                        val titleText = if (isCreateDocument) {
                            getString(R.string.picker_external_save_title)
                        } else {
                            getString(R.string.picker_external_folder_title)
                        }
                        UniversalPickerDialog(
                            mode = PickerMode.FOLDER,
                            title = titleText,
                            initialPath = initialDir,
                            volumes = volumes,
                            bookmarks = userPrefs.bookmarks,
                            recentPaths = userPrefs.recentFolderPaths,
                            requireWritable = isCreateDocument,
                            allowedMimePatterns = null,
                            saveFileNameInitial = initialSuggestedName,
                            onConfirmSaveInFolder = if (isCreateDocument) {
                                { folderPath, chosenName ->
                                    deliverCreatedDocument(folderPath, chosenName)
                                }
                            } else {
                                null
                            },
                            onDismiss = { cancelAndFinish() },
                            onConfirmPaths = { selectedPaths ->
                                selectedPaths.firstOrNull()?.let { deliverPickedDirectory(it) } ?: cancelAndFinish()
                            }
                        )
                    } else {
                        ExternalFileExplorerPickerScreen(
                            fullHome = userPrefs.externalAccessMode.opensFullHome,
                            allowMultiple = allowMultiple,
                            mimePatterns = mimePatterns,
                            initialFolderPath = initialDir,
                            volumes = volumes,
                            userPrefs = userPrefs,
                            mediaRepo = mediaRepo,
                            canAccessExternalStorage = { canDeliverExternalResult() },
                            onCancel = { cancelAndFinish() },
                            onConfirmFiles = { selectedPaths -> deliverPickedFiles(selectedPaths, mimePatterns, allowMultiple) }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasPermState.value = checkStorageAccess()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyWindowStatusBarVisibility(window, window.decorView, hideStatusBarActive)
        }
    }

    private fun checkStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun resolveStartingDirectory(): String {
        val dataUri = intent?.data
        if (dataUri != null) {
            ExternalUriResolver.resolveLocalDirectoryIfSafe(this, dataUri)?.let { return it.absolutePath }
            if (dataUri.scheme.equals("file", ignoreCase = true)) {
                val p = dataUri.path
                if (!p.isNullOrBlank() && !SafePathGuard.isRestrictedAndroidPath(p)) {
                    val f = File(p)
                    if (f.isDirectory) return f.absolutePath
                    if (f.parentFile?.isDirectory == true) return f.parentFile!!.absolutePath
                }
            }
        }
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return if (downloads.isDirectory) downloads.absolutePath else Environment.getExternalStorageDirectory().absolutePath
    }

    private fun canDeliverExternalResult(): Boolean =
        AppPreferences.readExternalAccessMode(this).allowsPicker &&
            checkStorageAccess()

    private fun documentUriFor(file: File): Uri? =
        TodFilesDocumentsProviderHelper.buildDocumentIdForLocalFile(this, file)?.let { docId ->
            DocumentsContract.buildDocumentUri(TodFilesDocumentsProviderHelper.authorityFor(this), docId)
        }

    private fun deliverPickedFiles(paths: List<String>, mimePatterns: List<String>, allowMultiple: Boolean) {
        if (!canDeliverExternalResult() || paths.isEmpty() || (!allowMultiple && paths.size != 1)) {
            cancelAndFinish()
            return
        }
        val pairs = paths.distinct().mapNotNull { path ->
            val file = File(path)
            if (!file.isFile || !file.canRead()) return@mapNotNull null
            if (mimePatterns.isNotEmpty() && !FileTypeClassifier.matchesMimeFilter(file.name, mimePatterns)) {
                return@mapNotNull null
            }
            val uri = documentUriFor(file) ?: return@mapNotNull null
            val mime = FileTypeClassifier.mimeTypeFor(file.name).let {
                if (it == "*/*") "application/octet-stream" else it
            }
            Triple(file, uri, mime)
        }
        // Never silently return only a subset of a requested multi-selection.
        if (pairs.isEmpty() || pairs.size != paths.distinct().size) {
            cancelAndFinish()
            return
        }

        val distinctMimes = pairs.map { it.third }.distinct().toTypedArray()
        val primaryMime = pairs.first().third
        val clip = ClipData(
            pairs.first().first.name,
            distinctMimes,
            ClipData.Item(pairs.first().second)
        )
        for (i in 1 until pairs.size) {
            clip.addItem(ClipData.Item(pairs[i].second))
        }

        val resultIntent = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (this@ExternalPickerActivity.intent?.action == Intent.ACTION_OPEN_DOCUMENT) {
                addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                if (((this@ExternalPickerActivity.intent?.flags ?: 0) and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0 &&
                    pairs.all { it.first.canWrite() }
                ) {
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            }
            if (pairs.size == 1) {
                setDataAndType(pairs.first().second, primaryMime)
            } else {
                type = if (distinctMimes.size == 1) {
                    primaryMime
                } else if (distinctMimes.map { it.substringBefore('/') }.distinct().size == 1) {
                    "${primaryMime.substringBefore('/')}/*"
                } else {
                    "*/*"
                }
            }
            clipData = clip
        }
        completedWithResult = true
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    private fun deliverPickedDirectory(dirPath: String) {
        val dir = File(dirPath)
        if (!canDeliverExternalResult() || !dir.isDirectory || SafePathGuard.isRestrictedAndroidPath(dir.path)) {
            cancelAndFinish()
            return
        }
        val docId = TodFilesDocumentsProviderHelper.buildDocumentIdForLocalFile(this, dir)
        if (docId == null) {
            cancelAndFinish()
            return
        }
        val authority = TodFilesDocumentsProviderHelper.authorityFor(this)
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, docId)
        val resultUri = if (intent?.action == ACTION_OI_PICK_DIRECTORY) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        } else {
            treeUri
        }
        val resultIntent = Intent().apply {
            data = resultUri
            clipData = ClipData.newRawUri(dir.name, resultUri)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        completedWithResult = true
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    private fun deliverCreatedDocument(folderPath: String, rawFileName: String) {
        val folder = File(folderPath)
        if (!canDeliverExternalResult() || !folder.isDirectory || !folder.canWrite() ||
            documentUriFor(folder) == null) {
            cancelAndFinish()
            return
        }
        val safeName = ExternalUriResolver.sanitizeDisplayName(rawFileName, intent?.type ?: "*/*")
        val intended = SafePathGuard.resolveSafeChild(folder, safeName).getOrNull()
        if (intended == null) {
            cancelAndFinish()
            return
        }
        val target = FileConflictResolver.uniqueSibling(intended)
        // Never reuse/overwrite a file created concurrently by another process.
        val created = runCatching { target.createNewFile() }.getOrDefault(false)
        if (!created) {
            cancelAndFinish()
            return
        }
        val uri = documentUriFor(target)
        if (uri == null) {
            target.delete()
            cancelAndFinish()
            return
        }
        val mime = FileTypeClassifier.mimeTypeFor(target.name).let { if (it == "*/*") intent?.type ?: "*/*" else it }
        val resultIntent = Intent().apply {
            setDataAndType(uri, mime)
            clipData = ClipData(target.name, arrayOf(mime), ClipData.Item(uri))
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        completedWithResult = true
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    private fun cancelAndFinish() {
        if (completedWithResult) return
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    companion object {
        const val ACTION_OI_PICK_FILE = "org.openintents.action.PICK_FILE"
        const val ACTION_OI_PICK_DIRECTORY = "org.openintents.action.PICK_DIRECTORY"
    }
}

@Composable
private fun ExternalFileExplorerPickerScreen(
    fullHome: Boolean,
    allowMultiple: Boolean,
    mimePatterns: List<String>,
    initialFolderPath: String,
    volumes: List<StorageVolumeInfo>,
    userPrefs: UserPrefs,
    mediaRepo: MediaCategoryRepository,
    canAccessExternalStorage: () -> Boolean,
    onCancel: () -> Unit,
    onConfirmFiles: (List<String>) -> Unit
) {
    val ext = LocalTodFilesColors.current
    val initialTab = remember(mimePatterns) {
        val lower = mimePatterns.map { it.lowercase(Locale.ROOT) }
        when {
            lower.size == 1 && lower[0].startsWith("image/") -> ExternalPickerTab.IMAGES
            lower.size == 1 && lower[0].startsWith("video/") -> ExternalPickerTab.VIDEOS
            lower.size == 1 && lower[0].startsWith("audio/") -> ExternalPickerTab.AUDIO
            lower.isNotEmpty() && lower.all { it.contains("pdf") || it.contains("word") || it.contains("officedocument") || it.startsWith("text/") } ->
                ExternalPickerTab.DOCUMENTS
            else -> ExternalPickerTab.RECENTS
        }
    }

    var showHome by rememberSaveable(fullHome) { mutableStateOf(fullHome) }
    var homeSummaries by remember { mutableStateOf<Map<MediaCategory, CategorySummary>>(emptyMap()) }
    var homeRefresh by remember { mutableStateOf(0) }

    LaunchedEffect(fullHome, userPrefs.showHidden, homeRefresh) {
        if (fullHome && canAccessExternalStorage()) {
            homeSummaries = mediaRepo.loadCategorySummaries(userPrefs.showHidden)
        }
    }

    var activeTabName by rememberSaveable { mutableStateOf(initialTab.name) }
    val activeTab = runCatching { ExternalPickerTab.valueOf(activeTabName) }.getOrDefault(ExternalPickerTab.RECENTS)
    var useGrid by rememberSaveable {
        mutableStateOf(
            userPrefs.viewMode == ViewMode.GRID ||
                userPrefs.viewMode == ViewMode.GALLERY ||
                initialTab == ExternalPickerTab.IMAGES ||
                initialTab == ExternalPickerTab.VIDEOS ||
                initialTab == ExternalPickerTab.DOCUMENTS
        )
    }
    var sortOrdinal by rememberSaveable { mutableStateOf(0) }
    val sortMode = ExternalPickerSort.entries.getOrElse(sortOrdinal) { ExternalPickerSort.RECENT }
    var showSortMenu by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val primaryRoot = volumes.firstOrNull { it.isPrimary }?.path
        ?: Environment.getExternalStorageDirectory().absolutePath
    val allowedRoots = remember(volumes, primaryRoot) {
        (volumes.map { it.path } + primaryRoot).distinct().map { File(it) }
    }
    var currentFolder by rememberSaveable { mutableStateOf(initialFolderPath.ifBlank { primaryRoot }) }
    var rawItems by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val selectedPaths = remember { mutableStateListOf<String>() }

    fun openHome() {
        searchOpen = false
        searchQuery = ""
        showHome = true
    }

    fun openTab(tab: ExternalPickerTab, search: Boolean = false) {
        activeTabName = tab.name
        isLoading = true
        searchOpen = search
        searchQuery = ""
        showHome = false
    }

    BackHandler(enabled = true) {
        if (showHome) {
            if (selectedPaths.isNotEmpty()) selectedPaths.clear() else onCancel()
        } else if (searchOpen && searchQuery.isNotEmpty()) {
            searchQuery = ""
        } else if (searchOpen) {
            searchOpen = false
        } else if (activeTab == ExternalPickerTab.FOLDERS) {
            val cur = File(currentFolder)
            val parent = cur.parentFile
            val withinVolume = volumes.any { vol ->
                parent != null && SafePathGuard.isWithinBase(File(vol.path), parent)
            }
            if (parent != null && withinVolume) {
                currentFolder = parent.absolutePath
            } else if (fullHome) {
                openHome()
            } else {
                onCancel()
            }
        } else if (fullHome) {
            openHome()
        } else if (selectedPaths.isNotEmpty()) {
            selectedPaths.clear()
        } else {
            onCancel()
        }
    }

    LaunchedEffect(showHome, activeTab, currentFolder, userPrefs.showHidden, userPrefs.bookmarks, allowedRoots) {
        if (showHome) return@LaunchedEffect
        isLoading = true
        val loaded = withContext(Dispatchers.IO) {
            if (!canAccessExternalStorage()) return@withContext emptyList<FileItem>()
            fun isSharedPath(file: File): Boolean =
                allowedRoots.any { SafePathGuard.isWithinBase(it, file) } &&
                    !SafePathGuard.isRestrictedAndroidPath(file.path) && !SafePathGuard.isSymlink(file)

            when (activeTab) {
                ExternalPickerTab.RECENTS -> mediaRepo.loadCategoryItems(MediaCategory.NEW_FILES, userPrefs.showHidden)
                ExternalPickerTab.DOWNLOADS -> mediaRepo.loadCategoryItems(MediaCategory.DOWNLOADS, userPrefs.showHidden)
                ExternalPickerTab.IMAGES -> mediaRepo.loadCategoryItems(MediaCategory.IMAGES, userPrefs.showHidden)
                ExternalPickerTab.VIDEOS -> mediaRepo.loadCategoryItems(MediaCategory.VIDEOS, userPrefs.showHidden)
                ExternalPickerTab.AUDIO -> mediaRepo.loadCategoryItems(MediaCategory.AUDIO, userPrefs.showHidden)
                ExternalPickerTab.DOCUMENTS -> mediaRepo.loadCategoryItems(MediaCategory.DOCUMENTS, userPrefs.showHidden)
                ExternalPickerTab.ARCHIVES -> mediaRepo.loadCategoryItems(MediaCategory.ARCHIVES, userPrefs.showHidden)
                ExternalPickerTab.FAVORITES -> {
                    userPrefs.bookmarks.mapNotNull { p ->
                        val f = File(p)
                        if (!f.exists() || !isSharedPath(f)) null
                        else FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = f.isDirectory,
                            size = if (f.isFile) f.length() else 0L,
                            lastModified = f.lastModified(),
                            kind = FileTypeClassifier.classify(f),
                            childCount = if (f.isDirectory) f.list()?.size ?: 0 else 0,
                            isHidden = f.name.startsWith("."),
                            canRead = f.canRead(),
                            canWrite = f.canWrite()
                        )
                    }
                }
                ExternalPickerTab.FOLDERS -> {
                    val dir = File(currentFolder)
                    if (!dir.isDirectory || !isSharedPath(dir)) {
                        emptyList()
                    } else {
                        dir.listFiles().orEmpty().mapNotNull { child ->
                            if (!userPrefs.showHidden && child.name.startsWith(".")) return@mapNotNull null
                            if (!isSharedPath(child)) return@mapNotNull null
                            val isDir = child.isDirectory
                            FileItem(
                                path = child.absolutePath,
                                name = child.name,
                                isDirectory = isDir,
                                size = if (isDir) 0L else child.length(),
                                lastModified = child.lastModified(),
                                kind = FileTypeClassifier.classify(child.name, isDir),
                                childCount = if (isDir) child.list()?.size ?: 0 else 0,
                                isHidden = child.name.startsWith("."),
                                canRead = child.canRead(),
                                canWrite = child.canWrite()
                            )
                        }
                    }
                }
            }
        }
        rawItems = loaded
        isLoading = false
    }

    val visibleItems = remember(rawItems, mimePatterns, searchQuery, sortMode) {
        val needle = searchQuery.trim().lowercase(Locale.ROOT)
        val filtered = rawItems.filter { item ->
            val mimeOk = item.isDirectory || mimePatterns.isEmpty() ||
                FileTypeClassifier.matchesMimeFilter(item.name, mimePatterns)
            val queryOk = needle.isEmpty() || item.name.lowercase(Locale.ROOT).contains(needle)
            mimeOk && queryOk
        }
        when (sortMode) {
            ExternalPickerSort.RECENT -> filtered.sortedWith(
                compareByDescending<FileItem> { it.isDirectory }.thenByDescending { it.lastModified }
            )
            ExternalPickerSort.NAME -> filtered.sortedWith(
                compareByDescending<FileItem> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
            ExternalPickerSort.SIZE -> filtered.sortedWith(
                compareByDescending<FileItem> { it.isDirectory }.thenByDescending { it.size }
            )
        }
    }

    val filterSummary = remember(mimePatterns) {
        if (mimePatterns.isEmpty() || "*/*" in mimePatterns) ""
        else mimePatterns.joinToString(", ")
    }

    val gridDisplaySettings = remember(userPrefs.displaySettings) {
        userPrefs.displaySettings.copy(viewMode = ViewMode.GRID)
    }
    val listDisplaySettings = remember(userPrefs.displaySettings) {
        userPrefs.displaySettings.copy(viewMode = ViewMode.EXTENDED_LIST)
    }

    fun handleItemClick(item: FileItem) {
        if (item.isDirectory) {
            currentFolder = item.path
            activeTabName = ExternalPickerTab.FOLDERS.name
            return
        }
        if (!allowMultiple) {
            onConfirmFiles(listOf(item.path))
        } else {
            if (item.path in selectedPaths) {
                selectedPaths.remove(item.path)
            } else {
                selectedPaths.add(item.path)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (showHome) {
            // Reuse the real dashboard without creating a second Activity or file-manager ViewModel.
            HomeScreen(
                uiState = BrowserUiState(
                    hasStoragePermission = true,
                    volumes = volumes,
                    categorySummaries = homeSummaries
                ),
                userPrefs = userPrefs,
                onOpenDrawer = onCancel,
                onRequestPermission = onCancel,
                onOpenVolume = { volume ->
                    currentFolder = volume.path
                    openTab(ExternalPickerTab.FOLDERS)
                },
                onNavigate = { screen ->
                    if (screen is AppScreen.Category) {
                        openTab(when (screen.category) {
                            MediaCategory.NEW_FILES -> ExternalPickerTab.RECENTS
                            MediaCategory.DOWNLOADS -> ExternalPickerTab.DOWNLOADS
                            MediaCategory.IMAGES -> ExternalPickerTab.IMAGES
                            MediaCategory.VIDEOS -> ExternalPickerTab.VIDEOS
                            MediaCategory.AUDIO -> ExternalPickerTab.AUDIO
                            MediaCategory.DOCUMENTS -> ExternalPickerTab.DOCUMENTS
                            MediaCategory.ARCHIVES -> ExternalPickerTab.ARCHIVES
                        })
                    }
                },
                onQuickSearch = { openTab(initialTab, search = true) },
                onRefresh = { homeRefresh++ },
                onToggleTheme = {},
                modifier = Modifier.weight(1f),
                selectionOnly = true
            )
        } else {
            // Top Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 6.dp)
            ) {
                IconButton(onClick = { if (fullHome) openHome() else onCancel() }) {
                    Icon(
                        if (fullHome) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close,
                        contentDescription = stringResource(if (fullHome) R.string.cd_back else R.string.action_cancel)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            if (allowMultiple) R.string.picker_external_multi_title else R.string.picker_external_file_title
                        ),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (filterSummary.isNotEmpty()) {
                            "${stringResource(R.string.app_name)} · $filterSummary"
                        } else {
                            stringResource(R.string.picker_todfiles_subtitle)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }) {
                    Icon(
                        imageVector = if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = stringResource(R.string.action_search)
                    )
                }
                IconButton(onClick = { useGrid = !useGrid }) {
                    Icon(
                        imageVector = if (useGrid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                        contentDescription = stringResource(R.string.settings_default_view)
                    )
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.audio_sort_recent)) },
                            trailingIcon = { if (sortMode == ExternalPickerSort.RECENT) Icon(Icons.Filled.Check, null) },
                            onClick = { sortOrdinal = ExternalPickerSort.RECENT.ordinal; showSortMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_name)) },
                            trailingIcon = { if (sortMode == ExternalPickerSort.NAME) Icon(Icons.Filled.Check, null) },
                            onClick = { sortOrdinal = ExternalPickerSort.NAME.ordinal; showSortMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_size)) },
                            trailingIcon = { if (sortMode == ExternalPickerSort.SIZE) Icon(Icons.Filled.Check, null) },
                            onClick = { sortOrdinal = ExternalPickerSort.SIZE.ordinal; showSortMenu = false }
                        )
                    }
                }
            }

            if (searchOpen) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    shape = TodFilesRadius.Pill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            // Category & Folder Navigation Pills
            val tabDefs: List<Triple<ExternalPickerTab, Int, ImageVector>> = listOf(
                Triple(ExternalPickerTab.RECENTS, R.string.cat_new_files, Icons.Filled.History),
                Triple(ExternalPickerTab.DOWNLOADS, R.string.cat_downloads, Icons.Filled.Download),
                Triple(ExternalPickerTab.IMAGES, R.string.cat_images, Icons.Filled.Image),
                Triple(ExternalPickerTab.DOCUMENTS, R.string.cat_documents, Icons.Filled.Description),
                Triple(ExternalPickerTab.VIDEOS, R.string.cat_videos, Icons.Filled.VideoFile),
                Triple(ExternalPickerTab.AUDIO, R.string.cat_audio, Icons.Filled.AudioFile),
                Triple(ExternalPickerTab.ARCHIVES, R.string.cat_archives, Icons.Filled.FolderZip),
                Triple(ExternalPickerTab.FOLDERS, R.string.audio_tab_folders, Icons.Filled.Folder),
                Triple(ExternalPickerTab.FAVORITES, R.string.picker_tab_favorites, Icons.Filled.Star)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                tabDefs.forEach { (tab, labelRes, iconVec) ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTabName = tab.name },
                        leadingIcon = { Icon(iconVec, contentDescription = null, modifier = Modifier.size(17.dp)) },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }

            // Volume & Breadcrumb bar when browsing Folders
            if (activeTab == ExternalPickerTab.FOLDERS) {
                val curFile = File(currentFolder)
                val parent = curFile.parentFile
                val canGoUp = parent != null && volumes.any { SafePathGuard.isWithinBase(File(it.path), parent) }
                if (volumes.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                    ) {
                        volumes.forEach { vol ->
                            val inVol = SafePathGuard.isWithinBase(File(vol.path), curFile)
                            FilterChip(
                                selected = inVol,
                                onClick = { currentFolder = vol.path },
                                label = { Text(vol.label) }
                            )
                        }
                    }
                }
                val crumbs = remember(currentFolder) { buildFilePathBreadcrumbs(currentFolder) }
                ExplorerBreadcrumbStrip(
                    crumbs = crumbs,
                    onSelectCrumb = { _, item ->
                        val target = File(item.key)
                        if (volumes.any { SafePathGuard.isWithinBase(File(it.path), target) }) {
                            currentFolder = target.absolutePath
                        }
                    },
                    canNavigateUp = canGoUp,
                    onNavigateUp = { if (canGoUp) currentFolder = parent!!.absolutePath }
                )
            }

            HorizontalDivider(thickness = 1.dp, color = ext.border)

            // Main File Grid / List
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    visibleItems.isEmpty() -> Text(
                        text = stringResource(R.string.empty_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.mutedText,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    )
                    useGrid -> {
                        val minCellDp = (132f * (userPrefs.displaySettings.iconScalePercent / 100f).coerceIn(0.8f, 2.2f)).dp
                        LazyVerticalGrid(
                            columns = if (userPrefs.displaySettings.manualColumns in 2..8) {
                                GridCells.Fixed(userPrefs.displaySettings.manualColumns)
                            } else {
                                GridCells.Adaptive(minSize = minCellDp)
                            },
                            contentPadding = PaddingValues(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(visibleItems, key = { it.path }) { item ->
                                val selected = item.path in selectedPaths
                                FileGridTile(
                                    item = item,
                                    isSelected = selected,
                                    showExtensions = userPrefs.showExtensions,
                                    onClick = { handleItemClick(item) },
                                    onLongClick = { handleItemClick(item) },
                                    useBinaryUnits = userPrefs.sizeUnitBinary,
                                    displaySettings = gridDisplaySettings
                                )
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(visibleItems, key = { it.path }) { item ->
                                val selected = item.path in selectedPaths
                                FileListRow(
                                    item = item,
                                    isSelected = selected,
                                    selectionMode = allowMultiple && !item.isDirectory,
                                    showExtensions = userPrefs.showExtensions,
                                    onClick = { handleItemClick(item) },
                                    onLongClick = { handleItemClick(item) },
                                    useBinaryUnits = userPrefs.sizeUnitBinary,
                                    dateFormatStyle = userPrefs.dateFormatStyle,
                                    displaySettings = listDisplaySettings
                                )
                            }
                        }
                    }
                }
            }

        }

        // Multi-select Confirmation Dock
        if (allowMultiple) {
            val totalBytes = remember(selectedPaths.size, rawItems) {
                selectedPaths.sumOf { p -> File(p).takeIf { it.isFile }?.length() ?: 0L }
            }
            HorizontalDivider(thickness = 1.dp, color = ext.border)
            Surface(
                color = if (ext.isPaperTheme) ext.cardSurface else MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pluralStringResource(
                                R.plurals.selected_count,
                                selectedPaths.size,
                                selectedPaths.size
                            ),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        if (selectedPaths.isNotEmpty()) {
                            Text(
                                text = FileTypeClassifier.formatBytes(totalBytes, userPrefs.sizeUnitBinary),
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.mutedText
                            )
                        }
                    }
                    if (selectedPaths.isNotEmpty()) {
                        TextButton(onClick = { selectedPaths.clear() }) {
                            Text(stringResource(R.string.action_clear))
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(
                        enabled = selectedPaths.isNotEmpty(),
                        onClick = { onConfirmFiles(selectedPaths.toList()) }
                    ) {
                        Text(stringResource(R.string.picker_confirm_attach, selectedPaths.size))
                    }
                }
            }
        }
    }
}
