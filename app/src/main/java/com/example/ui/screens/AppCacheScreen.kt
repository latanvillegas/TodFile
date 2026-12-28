package com.example.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.fs.AppEntry
import com.example.core.fs.FileTypeClassifier
import com.example.data.AppCacheStats
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.paperSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun openUsageSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        return
    } catch (_: ActivityNotFoundException) {
        // Some system images omit this Settings panel.
    } catch (_: SecurityException) {
        // Restricted profile.
    }
    Toast.makeText(context, R.string.apps_cache_action_unavailable, Toast.LENGTH_LONG).show()
}

private data class Reading(val app: AppEntry, val bytes: Long?)

@Composable
internal fun AppCacheScreen(
    apps: List<AppEntry>,
    binary: Boolean,
    onInfo: (AppEntry) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reader = remember(context) { AppCacheStats(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val colors = LocalTodFilesColors.current
    var scan by remember { mutableStateOf<Job?>(null) }
    var rows by remember { mutableStateOf(emptyList<Reading>()) }
    var target by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<Int?>(null) }
    var query by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(emptyList<Int>()) }
    val running = scan != null
    val canClean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    fun stop() {
        scan?.cancel()
        if (scan != null) message = R.string.cache_stopped
    }

    BackHandler { stop(); onBack() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stop()
            if (event == Lifecycle.Event.ON_RESUME && rows.isNotEmpty() && !reader.hasUsageAccess()) {
                rows = emptyList()
                message = R.string.apps_cache_access_explanation
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            scan?.cancel()
        }
    }

    val clean = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val status = when (result.resultCode) {
            Activity.RESULT_OK -> R.string.apps_cache_system_completed
            Activity.RESULT_CANCELED -> R.string.apps_cache_system_cancelled
            else -> R.string.apps_cache_system_failed
        }
        // A failed operation may still have removed part of the cache.
        if (result.resultCode != Activity.RESULT_CANCELED) rows = emptyList()
        message = status
        history = (listOf(status) + history).take(5)
    }

    fun analyze() {
        if (scan != null || apps.isEmpty() || lifecycle.currentState != Lifecycle.State.RESUMED) return
        rows = emptyList()
        query = ""
        message = null
        target = apps.size
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val batch = ArrayList<Reading>(apps.size)
            try {
                for (app in apps) {
                    ensureActive()
                    val bytes = reader.cacheBytes(app.packageName)
                    if (bytes == null && !withContext(Dispatchers.IO) { reader.hasUsageAccess() }) {
                        rows = emptyList()
                        message = R.string.apps_cache_access_explanation
                        return@launch
                    }
                    batch.add(Reading(app, bytes))
                    // Keep rows stable while scrolling. Sort just once at the end.
                    if (batch.size == 1 || batch.size % 10 == 0) rows = batch.toList()
                }
                rows = batch.sortedByDescending { it.bytes }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                message = R.string.apps_cache_action_unavailable
            } finally {
                scan = null
            }
        }
        scan = job
        job.start()
    }

    val measured = remember(rows) { rows.mapNotNull { it.bytes } }
    val visible = remember(query, rows) {
        rows.filter { it.app.label.contains(query, true) || it.app.packageName.contains(query, true) }
    }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).paperSurface()) {
        SimpleTopBar(stringResource(R.string.cache_manager), onBack = { stop(); onBack() })
        Button(
            onClick = { if (scan == null) analyze() else stop() },
            enabled = running || apps.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        ) { Text(stringResource(if (running) R.string.action_cancel else R.string.cache_analyze)) }
        if (running) LinearProgressIndicator(progress = { rows.size.toFloat() / target.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp)) {
            item {
                message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
                if (rows.isNotEmpty() || running) {
                    if (!running) Text(stringResource(R.string.cache_snapshot), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.apps_cache_known,
                        FileTypeClassifier.formatBytes(measured.sum(), binary), measured.size, target))
                    Text(stringResource(R.string.cache_counts, rows.size, target, rows.size - measured.size),
                        style = MaterialTheme.typography.bodySmall)
                } else if (message != R.string.apps_cache_access_explanation) {
                    Text(stringResource(R.string.apps_cache_access_explanation))
                }
                TextButton(enabled = !running, onClick = { openUsageSettings(context) }) {
                    Text(stringResource(R.string.apps_cache_usage_access))
                }
                HorizontalDivider(color = colors.border)
                TextButton(enabled = !running && canClean, onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
                        try {
                            clean.launch(Intent(StorageManager.ACTION_CLEAR_APP_CACHE))
                        } catch (_: ActivityNotFoundException) {
                            message = R.string.apps_cache_action_unavailable
                        } catch (_: SecurityException) {
                            message = R.string.apps_cache_action_unavailable
                        }
                    }
                }) { Text(stringResource(R.string.apps_cache_clear_external)) }
                Text(stringResource(R.string.apps_cache_clear_explanation), style = MaterialTheme.typography.bodySmall)
                if (rows.isNotEmpty()) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text(stringResource(R.string.search_hint)) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
            }
            items(visible, key = { it.app.packageName }) { row ->
                HorizontalDivider(color = colors.border)
                Column(Modifier.fillMaxWidth().clickable(enabled = !running,
                    onClickLabel = stringResource(R.string.app_info)) { onInfo(row.app) }.padding(vertical = 12.dp)) {
                    Text(row.app.label, style = MaterialTheme.typography.titleMedium)
                    Text(row.app.packageName, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    Text(stringResource(R.string.apps_cache_row, row.bytes?.let {
                        FileTypeClassifier.formatBytes(it, binary)
                    } ?: stringResource(R.string.apps_cache_unknown)), color = MaterialTheme.colorScheme.primary)
                }
            }
            if (history.isNotEmpty()) item {
                Text(stringResource(R.string.cache_history), style = MaterialTheme.typography.titleSmall)
                history.forEach { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
