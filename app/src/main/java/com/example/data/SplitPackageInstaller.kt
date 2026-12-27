package com.example.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.FileProvider
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.PackageContainerAnalyzer
import com.example.core.fs.PackageFormat
import com.example.core.fs.PackageInspectionSummary
import com.example.core.fs.PackageSplitInfo
import com.example.core.fs.SplitCompatibilitySelector
import com.example.core.fs.SplitSelectionResult
import com.example.service.InstallSessionState
import com.example.service.PackageInstallReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Installs verified Split APK containers (.apks, .xapk, .apkm ZIP) via PackageInstaller.Session
 * and preserves conventional single-APK installation via FileProvider.
 *
 * Security & policy guarantees:
 * - Always requires explicit user confirmation (USER_ACTION_REQUIRED on API 31+; no silent installs).
 * - Never bypasses Android/obb restrictions or decrypts proprietary non-ZIP formats.
 * - Never installs .aab bundles directly.
 * - Selects only compatible splits via [SplitCompatibilitySelector] and fails closed otherwise.
 * - Enforces Zip-Slip, entry-count, single-entry, total-bytes, compression-ratio, and free-space guards.
 * - Always cleans up temporary extracted files and abandons aborted sessions.
 */
class SplitPackageInstaller(private val context: Context) {

    @Volatile
    private var activeSessionId: Int = -1

    @Volatile
    private var activeTempDir: File? = null

    init {
        PackageInstallReceiver.onSessionFinished = { finishedId ->
            if (finishedId == activeSessionId) {
                activeSessionId = -1
            }
            cleanupTempDir(activeTempDir)
            activeTempDir = null
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    /**
     * Launches standard single-APK installation via FileProvider while explicitly excluding
     * TodFiles's own packageName so `ACTION_VIEW` never loops back into `MainActivity` when
     * TodFiles is set as the default handler for `.apk` files.
     */
    fun launchLegacySingleApkInstall(apkPath: String): Result<Unit> = runCatching {
        val file = File(apkPath)
        require(file.exists() && file.isFile) { "APK file not found" }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val pm = context.packageManager

        @Suppress("DEPRECATION")
        val candidateActions = listOf(Intent.ACTION_INSTALL_PACKAGE, Intent.ACTION_VIEW)
        var targetPkg: String? = null
        var targetCls: String? = null
        var chosenAction: String = Intent.ACTION_VIEW

        for (act in candidateActions) {
            val probe = Intent(act).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(probe, android.content.pm.PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probe, 0)
            }.filter { it.activityInfo != null && it.activityInfo.packageName != context.packageName }

            val preferred = matches.firstOrNull {
                (it.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            } ?: matches.firstOrNull()

            if (preferred != null) {
                targetPkg = preferred.activityInfo.packageName
                targetCls = preferred.activityInfo.name
                chosenAction = act
                break
            }
        }

        val launchIntent = Intent(chosenAction).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (targetPkg != null && targetCls != null) {
                setClassName(targetPkg, targetCls)
            }
        }
        require(targetPkg != null || launchIntent.resolveActivity(pm)?.packageName != context.packageName) {
            "System package installer not found"
        }
        context.startActivity(launchIntent)
    }

    /**
     * Installs a compatible split APK set from a verified ZIP container (.apks, .xapk, .apkm ZIP).
     */
    suspend fun installSplitContainer(
        summary: PackageInspectionSummary,
        inspector: PackageInspectorRepository
    ): Result<SplitSelectionResult> = withContext(Dispatchers.IO) {
        val label = summary.appLabel?.takeIf { it.isNotBlank() } ?: summary.displayName
        var session: PackageInstaller.Session? = null
        var sessionId = -1
        var tempDir: File? = null
        runCatching {
            val containerFile = File(summary.sourcePath)
            require(containerFile.exists() && containerFile.isFile) { "Container file not found" }
            require(summary.format != PackageFormat.AAB) { "AAB bundles cannot be installed directly" }
            require(
                summary.format == PackageFormat.APKS ||
                    summary.format == PackageFormat.XAPK ||
                    summary.format == PackageFormat.APKM_ZIP
            ) { "Unsupported container format: ${summary.format.name}" }

            val device = inspector.currentDeviceProfile()
            val signersMatch = summary.comparison.signatureCompatible != false
            val selection = SplitCompatibilitySelector.selectCompatibleSet(
                format = summary.format,
                splits = summary.splits,
                device = device,
                installedSignersMatch = signersMatch
            )
            if (!selection.isCompatible) {
                val msg = selection.failureDetail ?: "Split package is incompatible (${selection.failure.name})"
                PackageInstallReceiver.updateState(
                    InstallSessionState.Failed(label, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, msg)
                )
                return@runCatching selection
            }

            val totalBytes = selection.totalSelectedBytes.coerceAtLeast(1L)
            tempDir = File(context.cacheDir, "split_install/${System.currentTimeMillis()}").apply {
                mkdirs()
            }
            activeTempDir = tempDir
            AtomicFileOps.checkFreeSpace(tempDir!!, totalBytes)

            PackageInstallReceiver.updateState(InstallSessionState.Preparing(label, 0.05f))

            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                summary.packageName?.takeIf { it.isNotBlank() }?.let { setAppPackageName(it) }
                setSize(totalBytes)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Explicit user confirmation always required; never silent install.
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                }
            }

            sessionId = installer.createSession(params)
            activeSessionId = sessionId
            session = installer.openSession(sessionId)

            val selectedSplits: List<PackageSplitInfo> = selection.selectedSplits
            var writtenTotal = 0L
            val seenEntries = HashSet<String>()

            ZipFile(containerFile).use { zip ->
                val entriesCount = zip.size()
                require(entriesCount <= PackageContainerAnalyzer.MAX_CONTAINER_ENTRIES) {
                    "Container exceeds safe entry limit ($entriesCount)"
                }
                val buffer = ByteArray(64 * 1024)
                for ((idx, split) in selectedSplits.withIndex()) {
                    coroutineContext.ensureActive()
                    require(PackageContainerAnalyzer.isSafeEntryName(split.entryName)) {
                        "Unsafe entry path rejected: ${split.entryName}"
                    }
                    val normalizedEntry = split.entryName.replace('\\', '/')
                    require(seenEntries.add(normalizedEntry)) {
                        "Duplicate split entry rejected: ${split.entryName}"
                    }
                    val zipEntry = zip.getEntry(split.entryName)
                        ?: error("Missing split entry: ${split.entryName}")
                    require(!zipEntry.isDirectory) { "Unexpected directory entry: ${split.entryName}" }
                    require(!PackageContainerAnalyzer.isSuspiciousCompression(zipEntry.compressedSize, zipEntry.size)) {
                        "Suspicious compression ratio detected in ${split.fileName}"
                    }

                    val safeSessionName = sanitizeSessionSplitName(idx, split.fileName)
                    var entryBytes = 0L
                    zip.getInputStream(zipEntry).use { input ->
                        session!!.openWrite(safeSessionName, 0L, zipEntry.size.takeIf { it > 0L } ?: -1L).use { out ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                coroutineContext.ensureActive()
                                entryBytes += read
                                writtenTotal += read
                                require(entryBytes <= PackageContainerAnalyzer.MAX_SINGLE_ENTRY_BYTES) {
                                    "Split entry exceeds max allowed size"
                                }
                                require(writtenTotal <= PackageContainerAnalyzer.MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                    "Container exceeds max total install size"
                                }
                                out.write(buffer, 0, read)
                            }
                            session!!.fsync(out)
                        }
                    }

                    val progress = (writtenTotal.toFloat() / totalBytes.toFloat()).coerceIn(0.05f, 0.95f)
                    session!!.setStagingProgress(progress)
                    PackageInstallReceiver.updateState(InstallSessionState.Preparing(label, progress))
                }
            }

            // Explicit non-exported receiver Intent. On API 31+, PackageInstaller requires FLAG_MUTABLE
            // so the system can attach EXTRA_STATUS, EXTRA_STATUS_MESSAGE, and EXTRA_INTENT.
            val callbackIntent = Intent(context, PackageInstallReceiver::class.java).apply {
                action = PackageInstallReceiver.actionFor(context)
                setPackage(context.packageName)
                putExtra(PackageInstallReceiver.EXTRA_PACKAGE_LABEL, label)
            }
            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, piFlags)
            PackageInstallReceiver.updateState(InstallSessionState.WaitingUserConfirmation(label, sessionId))
            session!!.commit(pendingIntent.intentSender)
            session = null
            selection
        }.onFailure { err ->
            runCatching { session?.abandon() }
            if (sessionId >= 0) {
                runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
            }
            if (activeSessionId == sessionId) activeSessionId = -1
            cleanupTempDir(tempDir)
            if (activeTempDir == tempDir) activeTempDir = null
            PackageInstallReceiver.updateState(
                InstallSessionState.Failed(
                    packageLabel = label,
                    statusCode = PackageInstaller.STATUS_FAILURE,
                    message = err.localizedMessage ?: "Split installation failed"
                )
            )
        }
    }

    fun cancelActiveSession(label: String = "") {
        val sid = activeSessionId
        activeSessionId = -1
        if (sid >= 0) {
            runCatching { context.packageManager.packageInstaller.abandonSession(sid) }
        }
        cleanupTempDir(activeTempDir)
        activeTempDir = null
        PackageInstallReceiver.updateState(InstallSessionState.Cancelled(label))
    }

    fun cleanupTempDir(dir: File? = File(context.cacheDir, "split_install")) {
        if (dir != null && dir.exists()) {
            runCatching { AtomicFileOps.deleteTreeSafely(dir) }
        }
    }

    private fun sanitizeSessionSplitName(index: Int, rawName: String): String {
        val base = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "split_$index.apk" }
        return if (base.lowercase().endsWith(".apk")) "${index}_$base" else "${index}_$base.apk"
    }
}
