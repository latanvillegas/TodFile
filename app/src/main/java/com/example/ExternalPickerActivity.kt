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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafePathGuard
import com.example.core.fs.StorageVolumeInfo
import com.example.data.AppPreferences
import com.example.data.ExternalUriResolver
import com.example.data.StorageVolumesRepository
import com.example.service.TodFilesDocumentsProviderHelper
import com.example.ui.components.PickerMode
import com.example.ui.components.UniversalPickerDialog
import com.example.ui.theme.TodFilesTheme
import java.io.File

/**
 * Dedicated system picker & Save-As entry point so external apps invoking
 * `ACTION_GET_CONTENT`, `ACTION_PICK`, `org.openintents.action.PICK_FILE`,
 * `org.openintents.action.PICK_DIRECTORY`, or `ACTION_CREATE_DOCUMENT` receive an
 * isolated `startActivityForResult` sheet (even in tablet split-screen alongside MainActivity)
 * with safe `FileProvider` / `DocumentsContract` URI grants.
 */
class ExternalPickerActivity : ComponentActivity() {

    private val hasPermState = mutableStateOf(false)
    private var completedWithResult = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasPermState.value = checkStorageAccess()

        val prefsRepo = AppPreferences(applicationContext)
        val volumesRepo = StorageVolumesRepository(applicationContext)

        val action = intent?.action.orEmpty()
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

            TodFilesTheme(themeMode = userPrefs.themeMode) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f))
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
                    } else {
                        val pickerMode = when {
                            isPickDirectory || isCreateDocument -> PickerMode.FOLDER
                            allowMultiple -> PickerMode.MULTIPLE_FILES
                            else -> PickerMode.SINGLE_FILE
                        }
                        val titleText = when {
                            isCreateDocument -> getString(R.string.picker_external_save_title)
                            isPickDirectory -> getString(R.string.picker_external_folder_title)
                            allowMultiple -> getString(R.string.picker_external_multi_title)
                            else -> getString(R.string.picker_external_file_title)
                        }

                        UniversalPickerDialog(
                            mode = pickerMode,
                            title = titleText,
                            initialPath = initialDir,
                            volumes = volumes,
                            bookmarks = userPrefs.bookmarks,
                            recentPaths = userPrefs.recentFolderPaths,
                            requireWritable = isCreateDocument,
                            allowedMimePatterns = if (isPickDirectory || isCreateDocument) null else mimePatterns,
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
                                if (isPickDirectory) {
                                    selectedPaths.firstOrNull()?.let { deliverPickedDirectory(it) } ?: cancelAndFinish()
                                } else {
                                    deliverPickedFiles(selectedPaths)
                                }
                            }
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

    private fun deliverPickedFiles(paths: List<String>) {
        val validFiles = paths.map { File(it) }
            .filter { it.exists() && it.isFile && !SafePathGuard.isRestrictedAndroidPath(it.path) && !SafePathGuard.isSymlink(it) }
        if (validFiles.isEmpty()) {
            cancelAndFinish()
            return
        }

        val authority = "$packageName.fileprovider"
        val uris = validFiles.mapNotNull { f ->
            runCatching { FileProvider.getUriForFile(this, authority, f) }.getOrNull()
        }
        if (uris.isEmpty()) {
            cancelAndFinish()
            return
        }

        val primaryMime = FileTypeClassifier.mimeTypeFor(validFiles.first().name)
        val resultIntent = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.size == 1) {
                setDataAndType(uris.first(), primaryMime)
                clipData = ClipData.newRawUri(validFiles.first().name, uris.first())
            } else {
                type = if (validFiles.map { FileTypeClassifier.mimeTypeFor(it.name).substringBefore('/') }.distinct().size == 1) {
                    "${primaryMime.substringBefore('/')}/*"
                } else {
                    "*/*"
                }
                val clip = ClipData.newRawUri(validFiles.first().name, uris.first())
                for (i in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[i]))
                }
                clipData = clip
            }
        }
        completedWithResult = true
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    private fun deliverPickedDirectory(dirPath: String) {
        val dir = File(dirPath)
        if (!dir.exists() || !dir.isDirectory || SafePathGuard.isRestrictedAndroidPath(dir.path)) {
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
        if (!folder.exists() || !folder.isDirectory || SafePathGuard.isRestrictedAndroidPath(folder.path)) {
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
        val created = runCatching { target.createNewFile() || target.exists() }.getOrDefault(false)
        if (!created) {
            cancelAndFinish()
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", target)
        }.getOrNull()
        if (uri == null) {
            cancelAndFinish()
            return
        }
        val mime = FileTypeClassifier.mimeTypeFor(target.name).let { if (it == "*/*") intent?.type ?: "*/*" else it }
        val resultIntent = Intent().apply {
            setDataAndType(uri, mime)
            clipData = ClipData.newRawUri(target.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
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
