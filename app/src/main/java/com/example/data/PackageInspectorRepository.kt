package com.example.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import com.example.core.fs.AppEntry
import com.example.core.fs.AppStorageUsage
import com.example.core.fs.AxmlLiteParser
import com.example.core.fs.BoundedZipIo
import com.example.core.fs.DevicePackageProfile
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.PackageBadgeResolver
import com.example.core.fs.PackageComparisonResolver
import com.example.core.fs.PackageComparisonResult
import com.example.core.fs.PackageContainerAnalyzer
import com.example.core.fs.PackageFormat
import com.example.core.fs.PackageIdentityRules
import com.example.core.fs.PackageInspectionSummary
import com.example.core.fs.PackageInstallRelation
import com.example.core.fs.PackageSizeCalculator
import com.example.core.fs.PackageSplitInfo
import com.example.core.fs.SafePathGuard
import com.example.core.fs.SplitCompatibilitySelector
import com.example.core.fs.SplitKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Reusable native inspector for Android package files (.apk, .apks, .xapk, .apkm ZIP, .aab)
 * and installed applications.
 *
 * - Structure/header-based format detection via [PackageContainerAnalyzer] (never extension alone).
 * - Never labels non-ZIP .apkm as encrypted; never labels null PackageInfo APK as split.
 * - Uses bounded [AxmlLiteParser], [ZipFile], [JSONObject] (informational only), and [PackageManager].
 * - Distinguishes version match vs signature compatibility, supporting cert rotation via
 *   `signingCertificateHistory`.
 * - StorageStatsManager data/cache sizes are queried gracefully without extra permissions.
 */
class PackageInspectorRepository(private val context: Context) {

    fun currentDeviceProfile(): DevicePackageProfile {
        val dm = context.resources.displayMetrics
        val localeList = context.resources.configuration.locales
        val locales = buildList {
            for (i in 0 until localeList.size()) {
                val loc = localeList.get(i)
                val tag = loc.language.lowercase(Locale.ROOT)
                if (tag.isNotBlank()) add(tag)
            }
        }
        return DevicePackageProfile(
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            densityDpi = dm.densityDpi,
            locales = locales,
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    /**
     * Queries APK code size (deduplicated) + data/cache usage when permitted by the platform
     * (succeeds for own app; degrades gracefully to code-only on other apps without PACKAGE_USAGE_STATS).
     */
    fun queryAppStorageUsage(appInfo: ApplicationInfo, uniqueApkBytes: Long): AppStorageUsage {
        val statsManager = context.getSystemService(StorageStatsManager::class.java)
            ?: return AppStorageUsage(codeBytes = uniqueApkBytes)
        return runCatching {
            val stats = statsManager.queryStatsForPackage(
                appInfo.storageUuid,
                appInfo.packageName,
                Process.myUserHandle()
            )
            AppStorageUsage(
                codeBytes = uniqueApkBytes.coerceAtLeast(0L),
                dataBytes = stats.dataBytes.coerceAtLeast(0L),
                cacheBytes = stats.cacheBytes.coerceAtLeast(0L),
                statsAvailable = true
            )
        }.getOrDefault(AppStorageUsage(codeBytes = uniqueApkBytes))
    }

    /**
     * Builds a rich [PackageInspectionSummary] for an already-installed application
     * so Properties / Inspector shows all resolved badges, splits, ABIs, SDKs, signers, and storage.
     */
    suspend fun inspectInstalledApp(app: AppEntry): PackageInspectionSummary = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val pkgInfo = getInstalledPackageInfo(pm, app.packageName, includeSignatures = true)
        val appInfo = pkgInfo?.applicationInfo
        val abis = readAbisFromApkFile(app.sourceDir)
        val (signers, hasMulti, _) = extractSigners(pkgInfo)
        val splits = app.splitSourceDirs.map { sp ->
            val f = File(sp)
            val parsed = readManifestFromApkFile(sp)
            val (kind, qualifier) = PackageContainerAnalyzer.classifySplitEntry(
                entryName = f.name,
                manifest = parsed,
                apkNativeAbis = readAbisFromApkFile(sp)
            )
            PackageSplitInfo(
                entryName = f.name,
                fileName = f.name,
                sizeBytes = f.takeIf { it.exists() }?.length() ?: 0L,
                kind = kind,
                qualifier = qualifier,
                packageName = parsed?.packageName ?: app.packageName,
                versionCode = parsed?.versionCode ?: app.versionCode,
                minSdk = parsed?.minSdkVersion,
                targetSdk = parsed?.targetSdkVersion,
                splitName = parsed?.splitName,
                configForSplit = parsed?.configForSplit
            )
        }
        val usage = if (appInfo != null) {
            queryAppStorageUsage(appInfo, app.apkSize)
        } else {
            app.storageUsage
        }
        PackageInspectionSummary(
            sourcePath = app.sourceDir,
            displayName = app.label,
            format = if (app.splitCount > 0) PackageFormat.APK_BASE else PackageFormat.APK,
            fileSizeBytes = app.apkSize,
            packageName = app.packageName,
            appLabel = app.label,
            versionName = app.versionName,
            versionCode = app.versionCode,
            minSdk = appInfo?.minSdkVersion,
            targetSdk = appInfo?.targetSdkVersion,
            abis = abis,
            splits = splits,
            obbEntries = if (app.hasVerifiedObb) listOf("Android/obb/${app.packageName}") else emptyList(),
            signerSha256s = signers,
            hasMultipleSigners = hasMulti,
            isDebuggable = app.isDebuggable,
            isPreviewIdentity = app.isPreviewIdentity,
            isCompatibleWithDevice = true,
            comparison = PackageComparisonResult(
                relation = PackageInstallRelation.INSTALLED_SAME,
                versionRelation = PackageInstallRelation.INSTALLED_SAME,
                signatureCompatible = true
            ),
            installedVersionName = app.versionName,
            installedVersionCode = app.versionCode,
            installedStorage = usage,
            badges = PackageBadgeResolver.resolveForInstalledApp(app),
            canInstallDirectly = false,
            canInstallViaSplitSession = false
        )
    }

    /**
     * Inspects any local package file (.apk, .apks, .xapk, .apkm, .aab) safely off main thread.
     */
    suspend fun inspectPackageFile(path: String, includeStorageStats: Boolean = true): PackageInspectionSummary = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists() || !file.isFile) {
            return@withContext PackageInspectionSummary(
                sourcePath = path,
                displayName = file.name.ifBlank { path },
                format = PackageFormat.INVALID,
                fileSizeBytes = 0L,
                isCompatibleWithDevice = false,
                errorDetail = "File not found or inaccessible",
                badges = listOf(com.example.core.fs.PackageBadge.CORRUPT)
            )
        }
        val fileSize = file.length().coerceAtLeast(0L)
        val header = ByteArray(4)
        val readLen = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (!PackageContainerAnalyzer.isZipMagic(header, readLen)) {
            val base = PackageInspectionSummary(
                sourcePath = path,
                displayName = file.name,
                format = PackageFormat.UNKNOWN,
                fileSizeBytes = fileSize,
                isCompatibleWithDevice = false,
                compatibilityNote = "File is not a standard ZIP-based Android package archive."
            )
            return@withContext base.copy(badges = PackageBadgeResolver.resolveForPackageFile(base))
        }

        val zipResult = runCatching {
            ZipFile(file).use { zip ->
                val entriesList = ArrayList<String>(zip.size().coerceAtMost(PackageContainerAnalyzer.MAX_CONTAINER_ENTRIES))
                var tooManyEntries = false
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    coroutineContext.ensureActive()
                    if (entriesList.size >= PackageContainerAnalyzer.MAX_CONTAINER_ENTRIES) {
                        tooManyEntries = true
                        break
                    }
                    val entry = en.nextElement()
                    if (PackageContainerAnalyzer.isSafeEntryName(entry.name)) {
                        entriesList.add(entry.name)
                    }
                }
                if (tooManyEntries) {
                    return@use PackageInspectionSummary(
                        sourcePath = path,
                        displayName = file.name,
                        format = PackageFormat.INVALID,
                        fileSizeBytes = fileSize,
                        isCompatibleWithDevice = false,
                        errorDetail = "Container exceeds safe entry count limit."
                    )
                }

                val rootManifest = zip.getEntry("AndroidManifest.xml")?.let { entry ->
                    if (entry.size in 8..AxmlLiteParser.MAX_MANIFEST_BYTES.toLong()) {
                        readBoundedZipBytes(zip, entry.name, AxmlLiteParser.MAX_MANIFEST_BYTES)?.let {
                            AxmlLiteParser.parse(it)
                        }
                    } else null
                }

                val format = PackageContainerAnalyzer.classifyByEntries(
                    entryNames = entriesList,
                    isZipReadable = true,
                    rootManifest = rootManifest
                )

                when (format) {
                    PackageFormat.APK, PackageFormat.APK_BASE, PackageFormat.SPLIT_MODULE -> {
                        inspectStandaloneApk(file, format, fileSize, entriesList, rootManifest, includeStorageStats)
                    }
                    PackageFormat.APKS, PackageFormat.XAPK, PackageFormat.APKM_ZIP -> {
                        inspectSplitContainer(file, zip, format, fileSize, entriesList, includeStorageStats)
                    }
                    PackageFormat.AAB -> {
                        val jsonNote = readInformationalJsonNote(zip, entriesList)
                        PackageInspectionSummary(
                            sourcePath = path,
                            displayName = file.name,
                            format = PackageFormat.AAB,
                            fileSizeBytes = fileSize,
                            abis = entriesList
                                .filter { it.startsWith("base/lib/") && it.endsWith(".so") }
                                .map { it.removePrefix("base/lib/").substringBefore('/') }
                                .distinct(),
                            isCompatibleWithDevice = false,
                            compatibilityNote = "Android App Bundle (.aab) is a publishing format and cannot be installed directly.",
                            informationalJsonNote = jsonNote,
                            canInstallDirectly = false,
                            canInstallViaSplitSession = false
                        )
                    }
                    PackageFormat.INVALID, PackageFormat.UNKNOWN -> {
                        PackageInspectionSummary(
                            sourcePath = path,
                            displayName = file.name,
                            format = format,
                            fileSizeBytes = fileSize,
                            isCompatibleWithDevice = false,
                            compatibilityNote = "Archive structure does not match a recognized Android package."
                        )
                    }
                }
            }
        }

        val summary = zipResult.getOrElse { err ->
            if (err is CancellationException) throw err
            PackageInspectionSummary(
                sourcePath = path,
                displayName = file.name,
                format = PackageFormat.INVALID,
                fileSizeBytes = fileSize,
                isCompatibleWithDevice = false,
                errorDetail = err.localizedMessage ?: "Corrupted or unreadable ZIP package"
            )
        }
        summary.copy(badges = PackageBadgeResolver.resolveForPackageFile(summary))
    }

    /**
     * Discovers local package files (.apk, .apks, .xapk, .apkm, .aab) via MediaStore.Files
     * without broad recursive filesystem stalling.
     */
    suspend fun discoverPackageFiles(
        maxResults: Int = 250,
        previous: List<PackageInspectionSummary> = emptyList(),
        onMore: (Boolean) -> Unit = {},
        onProgress: suspend (List<PackageInspectionSummary>) -> Unit = {}
    ): List<PackageInspectionSummary> = withContext(Dispatchers.IO) {
        val foundPaths = LinkedHashSet<String>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME
        )
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%.apk", "%.apks", "%.xapk", "%.apkm", "%.aab", "%.apk+")
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(uri, projection, selection, args, sortOrder)?.use { cursor ->
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                while (cursor.moveToNext() && foundPaths.size <= maxResults) {
                    coroutineContext.ensureActive()
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    if (!rawPath.isNullOrBlank() && !SafePathGuard.isRestrictedAndroidPath(rawPath)) {
                        val f = File(rawPath)
                        if (f.exists() && f.isFile && !SafePathGuard.isSymlink(f) && FileTypeClassifier.isPackageFile(f.name)) {
                            foundPaths.add(f.absolutePath)
                        }
                    }
                }
            }
        }

        coroutineContext.ensureActive()

        // Scan Download and its subdirectories (e.g. Telegram, Backups, Received, browser folders)
        // so freshly downloaded .apk/.xapk/.apks/.apkm/.aab packages appear before MediaStore indexes them.
        val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        // Include newly downloaded files even if MediaStore already filled the page.
        val downloadLimit = foundPaths.size + maxResults
        var scannedCount = 0
        val scanContext = coroutineContext
        fun scanPkgDir(dir: File, depth: Int) {
            if (depth > 3 || scannedCount >= 1500 || foundPaths.size > downloadLimit) return
            if (!dir.exists() || !dir.isDirectory || SafePathGuard.isSymlink(dir)) return
            if (SafePathGuard.isRestrictedAndroidPath(dir.path)) return
            val children = dir.listFiles() ?: return
            for (f in children) {
                scanContext.ensureActive()
                if (scannedCount >= 1500 || foundPaths.size > downloadLimit) break
                scannedCount++
                if (f.name.startsWith(".") || SafePathGuard.isSymlink(f)) continue
                if (f.isFile && FileTypeClassifier.isPackageFile(f.name)) {
                    foundPaths.add(f.absolutePath)
                } else if (f.isDirectory) {
                    scanPkgDir(f, depth + 1)
                }
            }
        }
        scanPkgDir(downloadsRoot, 0)

        onMore(foundPaths.size > maxResults)
        val reusable = previous.filterNot { it.inspectionPending }.associateBy { it.sourcePath }
        val modified = foundPaths.associateWith { File(it).lastModified() }
        val rows = foundPaths.sortedByDescending { modified[it] }
            .take(maxResults)
            .map { path ->
                val file = File(path)
                val stamp = modified.getValue(path)
                val cached = reusable[path]
                if (cached != null && stamp > 0 && stamp == cached.inspectedModifiedMs && file.length() == cached.fileSizeBytes) {
                    return@map cached
                }
                PackageInspectionSummary(
                    sourcePath = path,
                    displayName = file.name,
                    format = PackageFormat.UNKNOWN,
                    fileSizeBytes = file.length().coerceAtLeast(0L),
                    isCompatibleWithDevice = false,
                    inspectionPending = true
                )
            }.toMutableList()
        // First render filenames immediately; publish completed inspections in small batches.
        onProgress(rows.toList())
        for (index in rows.indices) {
            coroutineContext.ensureActive()
            if (!rows[index].inspectionPending) continue
            val path = rows[index].sourcePath
            rows[index] = inspectPackageFile(path, includeStorageStats = false)
                .copy(inspectedModifiedMs = modified.getValue(path))
            if (index == 0 || (index + 1) % 8 == 0 || index == rows.lastIndex) {
                onProgress(rows.toList())
            }
        }
        rows.toList()
    }

    /**
     * Loads a real app icon for any supported package file (.apk, .xapk, .apks, .apkm, .aab).
     */
    suspend fun loadIconBitmapForPackage(path: String, reqPx: Int = 192): Bitmap? =
        MediaThumbnailLoader.loadPackageFileIcon(path, context, reqPx)

    private fun inspectStandaloneApk(
        file: File,
        format: PackageFormat,
        fileSize: Long,
        entriesList: List<String>,
        rootManifest: com.example.core.fs.ParsedManifestSummary?,
        includeStorageStats: Boolean
    ): PackageInspectionSummary {
        val pm = context.packageManager
        val archiveInfo = getArchivePackageInfo(pm, file.absolutePath, includeSignatures = true)
        val appInfo = archiveInfo?.applicationInfo?.apply {
            sourceDir = file.absolutePath
            publicSourceDir = file.absolutePath
        }
        val pkgName = archiveInfo?.packageName ?: rootManifest?.packageName
        val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            ?.takeIf { it.isNotBlank() && it != pkgName }
            ?: rootManifest?.appLabelLiteral
        val versionName = archiveInfo?.versionName ?: rootManifest?.versionName
        val versionCode = archiveInfo?.longVersionCode ?: rootManifest?.versionCode
        val minSdk = appInfo?.minSdkVersion ?: rootManifest?.minSdkVersion
        val targetSdk = appInfo?.targetSdkVersion ?: rootManifest?.targetSdkVersion
        val isDebuggable = ((appInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE) != 0 ||
            (rootManifest?.isDebuggable == true)
        val abis = PackageContainerAnalyzer.detectAbisFromApkEntries(entriesList)
        val (candSigners, candMulti, _) = extractSigners(archiveInfo)

        val installedInfo = pkgName?.let { getInstalledPackageInfo(pm, it, includeSignatures = true) }
        val (instCurrent, instMulti, instHistory) = extractSigners(installedInfo)
        val comparison = PackageComparisonResolver.compare(
            candidateVersionCode = versionCode,
            candidateSignerSha256s = candSigners,
            installedVersionCode = installedInfo?.longVersionCode,
            installedCurrentSigners = instCurrent,
            installedHistorySigners = instHistory,
            candidateHasMultipleSigners = candMulti,
            installedHasMultipleSigners = instMulti
        )
        val instStorage = installedInfo?.applicationInfo?.let { ia ->
            val unique = PackageSizeCalculator.calculateUniqueApkBytes(
                sourceDir = ia.sourceDir,
                splitSourceDirs = ia.splitSourceDirs?.toList()
            ) { p -> File(p).takeIf { it.exists() }?.length() ?: 0L }
            if (includeStorageStats) queryAppStorageUsage(ia, unique) else AppStorageUsage(codeBytes = unique)
        }

        val device = currentDeviceProfile()
        val sdkOk = minSdk == null || minSdk <= device.sdkInt
        val abiOk = abis.isEmpty() || abis.any { abi -> device.supportedAbis.any { it.equals(abi, true) } }
        val compatNote = when {
            !sdkOk -> "Requires Android API $minSdk (device is API ${device.sdkInt})."
            !abiOk -> "Native ABIs (${abis.joinToString()}) do not match device (${device.supportedAbis.joinToString()})."
            comparison.relation == PackageInstallRelation.SIGNATURE_MISMATCH ->
                "Signing certificate does not match the installed application."
            format == PackageFormat.APK_BASE ->
                "Base APK may require matching split modules to install completely."
            else -> null
        }

        return PackageInspectionSummary(
            sourcePath = file.absolutePath,
            displayName = file.name,
            format = format,
            fileSizeBytes = fileSize,
            packageName = pkgName,
            appLabel = label,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            abis = abis,
            signerSha256s = candSigners,
            hasMultipleSigners = candMulti,
            isDebuggable = isDebuggable,
            isPreviewIdentity = PackageIdentityRules.isVerifiablePreviewPackage(pkgName),
            isCompatibleWithDevice = sdkOk && abiOk && format != PackageFormat.SPLIT_MODULE,
            compatibilityNote = compatNote,
            comparison = comparison,
            installedVersionName = installedInfo?.versionName,
            installedVersionCode = installedInfo?.longVersionCode,
            installedStorage = instStorage,
            canInstallDirectly = format == PackageFormat.APK && sdkOk && abiOk &&
                comparison.signatureCompatible != false,
            canInstallViaSplitSession = false
        )
    }

    private suspend fun inspectSplitContainer(
        file: File,
        zip: ZipFile,
        format: PackageFormat,
        fileSize: Long,
        entriesList: List<String>,
        includeStorageStats: Boolean
    ): PackageInspectionSummary {
        val pm = context.packageManager
        val apkEntries = entriesList.filter { it.lowercase(Locale.ROOT).endsWith(".apk") }
        val obbEntries = entriesList.filter { it.lowercase(Locale.ROOT).endsWith(".obb") }
        val jsonNote = readInformationalJsonNote(zip, entriesList)
        val parsedSplits = ArrayList<PackageSplitInfo>(apkEntries.size)
        var baseTempFile: File? = null
        val allAbis = LinkedHashSet<String>()

        try {
            val inspectDir = File(context.cacheDir, "pkg_inspect/${System.nanoTime()}").apply { mkdirs() }
            try {
                for (entryName in apkEntries) {
                    coroutineContext.ensureActive()
                    val zipEntry = zip.getEntry(entryName) ?: continue
                    if (zipEntry.isDirectory) continue
                    val fileName = entryName.replace('\\', '/').substringAfterLast('/')
                    if (PackageContainerAnalyzer.isSuspiciousCompression(zipEntry.compressedSize, zipEntry.size)) {
                        continue
                    }

                    // Read inner APK manifest & ABIs safely from a temp file (bounded) without keeping in RAM
                    val isLikelyBase = fileName.equals("base.apk", ignoreCase = true) ||
                        fileName.equals("base-master.apk", ignoreCase = true) ||
                        fileName.equals("universal.apk", ignoreCase = true) ||
                        parsedSplits.none { it.kind == SplitKind.BASE }

                    var manifest: com.example.core.fs.ParsedManifestSummary? = null
                    var nativeAbis: List<String> = emptyList()
                    if (zipEntry.size in 1..MAX_INNER_APK_INSPECT_BYTES) {
                        val tmpApk = File(inspectDir, "inner_${parsedSplits.size}.apk")
                        val copied = copyZipEntryToFile(zip, entryName, tmpApk, MAX_INNER_APK_INSPECT_BYTES)
                        if (copied) {
                            val innerMeta = readManifestAndAbisFromApkFile(tmpApk.absolutePath)
                            manifest = innerMeta.first
                            nativeAbis = innerMeta.second
                            allAbis.addAll(nativeAbis)
                            if ((manifest != null && manifest.splitName == null) || (isLikelyBase && baseTempFile == null)) {
                                if (baseTempFile == null) {
                                    baseTempFile = tmpApk
                                }
                            }
                            if (tmpApk != baseTempFile) {
                                tmpApk.delete()
                            }
                        }
                    }

                    val (kind, qualifier) = PackageContainerAnalyzer.classifySplitEntry(
                        entryName = entryName,
                        manifest = manifest,
                        apkNativeAbis = nativeAbis
                    )
                    parsedSplits.add(
                        PackageSplitInfo(
                            entryName = entryName,
                            fileName = fileName,
                            sizeBytes = zipEntry.size.coerceAtLeast(0L),
                            kind = kind,
                            qualifier = qualifier,
                            packageName = manifest?.packageName,
                            versionCode = manifest?.versionCode,
                            minSdk = manifest?.minSdkVersion,
                            targetSdk = manifest?.targetSdkVersion,
                            splitName = manifest?.splitName,
                            configForSplit = manifest?.configForSplit,
                            usesSplits = manifest?.usesSplits.orEmpty(),
                            isRequired = manifest?.isFeatureSplit == true,
                            abis = nativeAbis
                        )
                    )
                }

                // Read PackageManager metadata & signing certs from base APK when extracted
                val baseArchiveInfo = baseTempFile?.let { getArchivePackageInfo(pm, it.absolutePath, includeSignatures = true) }
                val baseAppInfo = baseTempFile?.let { tmp ->
                    baseArchiveInfo?.applicationInfo?.apply {
                        sourceDir = tmp.absolutePath
                        publicSourceDir = tmp.absolutePath
                    }
                }
                val baseSplit = parsedSplits.firstOrNull { it.kind == SplitKind.BASE }
                val pkgName = baseArchiveInfo?.packageName ?: baseSplit?.packageName
                val appLabel = baseAppInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
                val versionName = baseArchiveInfo?.versionName
                val versionCode = baseArchiveInfo?.longVersionCode ?: baseSplit?.versionCode
                val minSdk = baseAppInfo?.minSdkVersion ?: baseSplit?.minSdk
                val targetSdk = baseAppInfo?.targetSdkVersion ?: baseSplit?.targetSdk
                val isDebuggable = ((baseAppInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                val (candSigners, candMulti, _) = extractSigners(baseArchiveInfo)

                val installedInfo = pkgName?.let { getInstalledPackageInfo(pm, it, includeSignatures = true) }
                val (instCurrent, instMulti, instHistory) = extractSigners(installedInfo)
                val comparison = PackageComparisonResolver.compare(
                    candidateVersionCode = versionCode,
                    candidateSignerSha256s = candSigners,
                    installedVersionCode = installedInfo?.longVersionCode,
                    installedCurrentSigners = instCurrent,
                    installedHistorySigners = instHistory,
                    candidateHasMultipleSigners = candMulti,
                    installedHasMultipleSigners = instMulti
                )
                val instStorage = installedInfo?.applicationInfo?.let { ia ->
                    val unique = PackageSizeCalculator.calculateUniqueApkBytes(
                        sourceDir = ia.sourceDir,
                        splitSourceDirs = ia.splitSourceDirs?.toList()
                    ) { p -> File(p).takeIf { it.exists() }?.length() ?: 0L }
                    if (includeStorageStats) queryAppStorageUsage(ia, unique) else AppStorageUsage(codeBytes = unique)
                }

                val selection = SplitCompatibilitySelector.selectCompatibleSet(
                    format = format,
                    splits = parsedSplits,
                    device = currentDeviceProfile(),
                    installedSignersMatch = comparison.signatureCompatible != false
                )

                val note = buildString {
                    if (!selection.isCompatible) {
                        append(selection.failureDetail ?: selection.failure.name)
                    } else if (obbEntries.isNotEmpty()) {
                        append("Contains ${obbEntries.size} OBB file(s). Android/obb cannot be written automatically.")
                    }
                }.ifBlank { null }

                return PackageInspectionSummary(
                    sourcePath = file.absolutePath,
                    displayName = file.name,
                    format = format,
                    fileSizeBytes = fileSize,
                    packageName = pkgName,
                    appLabel = appLabel,
                    versionName = versionName,
                    versionCode = versionCode,
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    abis = allAbis.toList(),
                    splits = parsedSplits,
                    obbEntries = obbEntries,
                    signerSha256s = candSigners,
                    hasMultipleSigners = candMulti,
                    isDebuggable = isDebuggable,
                    isPreviewIdentity = PackageIdentityRules.isVerifiablePreviewPackage(pkgName),
                    isCompatibleWithDevice = selection.isCompatible,
                    compatibilityNote = note,
                    comparison = comparison,
                    installedVersionName = installedInfo?.versionName,
                    installedVersionCode = installedInfo?.longVersionCode,
                    installedStorage = instStorage,
                    informationalJsonNote = jsonNote,
                    canInstallDirectly = false,
                    canInstallViaSplitSession = selection.isCompatible
                )
            } finally {
                inspectDir.deleteRecursively()
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return PackageInspectionSummary(
                sourcePath = file.absolutePath,
                displayName = file.name,
                format = PackageFormat.INVALID,
                fileSizeBytes = fileSize,
                isCompatibleWithDevice = false,
                errorDetail = t.localizedMessage ?: "Failed to inspect split package container"
            )
        }
    }

    private fun readInformationalJsonNote(zip: ZipFile, entriesList: List<String>): String? {
        val candidate = entriesList.firstOrNull {
            val l = it.replace('\\', '/').lowercase(Locale.ROOT)
            l == "manifest.json" || l == "info.json"
        } ?: return null
        val raw = readBoundedZipBytes(zip, candidate, 64 * 1024) ?: return null
        return runCatching {
            val obj = JSONObject(String(raw, Charsets.UTF_8))
            val parts = buildList {
                obj.optString("package_name").takeIf { it.isNotBlank() }?.let { add("pkg=$it") }
                obj.optString("pname").takeIf { it.isNotBlank() }?.let { add("pkg=$it") }
                obj.optString("version_name").takeIf { it.isNotBlank() }?.let { add("ver=$it") }
                obj.optString("release_version").takeIf { it.isNotBlank() }?.let { add("ver=$it") }
            }
            if (parts.isEmpty()) candidate else "$candidate (${parts.joinToString(", ")})"
        }.getOrNull()
    }

    private suspend fun copyZipEntryToFile(zip: ZipFile, entryName: String, dest: File, maxBytes: Long): Boolean =
        runCatching {
            val entry = zip.getEntry(entryName) ?: return false
            val buf = ByteArray(32 * 1024)
            var total = 0L
            zip.getInputStream(entry).use { input ->
                FileOutputStream(dest).use { out ->
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        coroutineContext.ensureActive()
                        total += n
                        if (total > maxBytes) {
                            dest.delete()
                            return false
                        }
                        out.write(buf, 0, n)
                    }
                }
            }
            total > 0L
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            false
        }

    private fun readBoundedZipBytes(zip: ZipFile, entryName: String, maxBytes: Int): ByteArray? =
        runCatching {
            val entry = zip.getEntry(entryName) ?: return null
            if (entry.isDirectory || entry.size > maxBytes) return null
            zip.getInputStream(entry).use { BoundedZipIo.readStreamBounded(it, maxBytes) }
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    private fun readManifestFromApkFile(apkPath: String): com.example.core.fs.ParsedManifestSummary? =
        runCatching {
            ZipFile(File(apkPath)).use { zip ->
                val bytes = readBoundedZipBytes(zip, "AndroidManifest.xml", AxmlLiteParser.MAX_MANIFEST_BYTES)
                    ?: return@use null
                AxmlLiteParser.parse(bytes)
            }
        }.getOrNull()

    private fun readAbisFromApkFile(apkPath: String): List<String> =
        runCatching {
            ZipFile(File(apkPath)).use { zip ->
                val names = ArrayList<String>()
                val en = zip.entries()
                var count = 0
                while (en.hasMoreElements() && count < PackageContainerAnalyzer.MAX_CONTAINER_ENTRIES) {
                    names.add(en.nextElement().name)
                    count++
                }
                PackageContainerAnalyzer.detectAbisFromApkEntries(names)
            }
        }.getOrDefault(emptyList())

    private fun readManifestAndAbisFromApkFile(
        apkPath: String
    ): Pair<com.example.core.fs.ParsedManifestSummary?, List<String>> =
        runCatching {
            ZipFile(File(apkPath)).use { zip ->
                val names = ArrayList<String>()
                val en = zip.entries()
                var count = 0
                while (en.hasMoreElements() && count < PackageContainerAnalyzer.MAX_CONTAINER_ENTRIES) {
                    names.add(en.nextElement().name)
                    count++
                }
                val manifest = readBoundedZipBytes(zip, "AndroidManifest.xml", AxmlLiteParser.MAX_MANIFEST_BYTES)
                    ?.let { AxmlLiteParser.parse(it) }
                manifest to PackageContainerAnalyzer.detectAbisFromApkEntries(names)
            }
        }.getOrDefault(null to emptyList())

    private fun getInstalledPackageInfo(
        pm: PackageManager,
        packageName: String,
        includeSignatures: Boolean
    ): PackageInfo? = runCatching {
        val baseFlags = if (includeSignatures) PackageManager.GET_SIGNING_CERTIFICATES.toLong() else 0L
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            baseFlags or PackageManager.MATCH_ARCHIVED_PACKAGES
        } else {
            baseFlags
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags.toInt())
        }
    }.getOrNull()

    private fun getArchivePackageInfo(
        pm: PackageManager,
        apkPath: String,
        includeSignatures: Boolean
    ): PackageInfo? = runCatching {
        val flags = if (includeSignatures) PackageManager.GET_SIGNING_CERTIFICATES.toLong() else 0L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, flags.toInt())
        }
    }.getOrNull()

    private fun extractSigners(info: PackageInfo?): Triple<List<String>, Boolean, List<String>> {
        val signingInfo = info?.signingInfo ?: return Triple(emptyList(), false, emptyList())
        val hasMultiple = signingInfo.hasMultipleSigners()
        val current = signingInfo.apkContentsSigners.orEmpty().mapNotNull { sha256Of(it) }.distinct()
        val history = if (!hasMultiple) {
            signingInfo.signingCertificateHistory.orEmpty().mapNotNull { sha256Of(it) }.distinct()
        } else {
            emptyList()
        }
        return Triple(current, hasMultiple, history)
    }

    private fun sha256Of(signature: Signature): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        digest.joinToString("") { "%02x".format(it) }
    }.getOrNull()

    companion object {
        private const val MAX_INNER_APK_INSPECT_BYTES = 256L * 1024L * 1024L
    }
}
