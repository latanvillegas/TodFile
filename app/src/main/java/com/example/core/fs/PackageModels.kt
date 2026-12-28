package com.example.core.fs

import java.util.Locale

enum class PackageFormat {
    APK,
    APK_BASE,
    SPLIT_MODULE,
    APKS,
    XAPK,
    APKM_ZIP,
    AAB,
    UNKNOWN,
    INVALID
}

enum class PackageInstallRelation {
    NOT_INSTALLED,
    INSTALLED_SAME,
    UPDATE,
    DOWNGRADE,
    SIGNATURE_MISMATCH,
    UNKNOWN
}

enum class PackageBadgeTone {
    NEUTRAL,
    INFO,
    POSITIVE,
    WARNING,
    DANGER
}

enum class PackageBadge(val priority: Int, val tone: PackageBadgeTone) {
    // Highest priority: safety / compatibility / errors
    CORRUPT(100, PackageBadgeTone.DANGER),
    SIGNATURE_MISMATCH(98, PackageBadgeTone.DANGER),
    INCOMPATIBLE(95, PackageBadgeTone.DANGER),
    INCOMPLETE(92, PackageBadgeTone.WARNING),

    // Platform & lifecycle state badges
    ARCHIVED(88, PackageBadgeTone.INFO),
    DISABLED(86, PackageBadgeTone.DANGER),
    SUSPENDED(84, PackageBadgeTone.WARNING),
    PREVIEW(80, PackageBadgeTone.INFO),
    DEBUG(78, PackageBadgeTone.WARNING),

    // Install relation badges (package files)
    UPDATE(76, PackageBadgeTone.POSITIVE),
    OLDER(74, PackageBadgeTone.WARNING),
    INSTALLED(70, PackageBadgeTone.NEUTRAL),

    // Packaging / structural badges
    SPLIT(65, PackageBadgeTone.INFO),
    SPLIT_MODULE(64, PackageBadgeTone.INFO),
    APK_BASE(62, PackageBadgeTone.INFO),
    APKS(60, PackageBadgeTone.INFO),
    XAPK(60, PackageBadgeTone.INFO),
    APKM(60, PackageBadgeTone.INFO),
    AAB(60, PackageBadgeTone.WARNING),
    OBB(55, PackageBadgeTone.INFO),
    SYSTEM_UPDATED(50, PackageBadgeTone.INFO),
    SYSTEM(48, PackageBadgeTone.NEUTRAL),
    APK(30, PackageBadgeTone.NEUTRAL)
}

enum class AppListTab {
    INSTALLED,
    SYSTEM,
    ALL,
    APK_FILES
}

enum class SplitKind {
    BASE,
    ABI,
    DENSITY,
    LANGUAGE,
    FEATURE,
    ASSET_PACK,
    UNKNOWN
}

enum class SplitSelectionFailure {
    NONE,
    UNSUPPORTED_FORMAT_AAB,
    INVALID_OR_NON_ZIP_CONTAINER,
    NO_BASE_APK,
    MULTIPLE_CONFLICTING_BASES,
    PACKAGE_NAME_MISMATCH,
    VERSION_CODE_MISMATCH,
    SDK_INCOMPATIBLE,
    ABI_INCOMPATIBLE,
    MISSING_REQUIRED_SPLIT,
    SIGNATURE_CONFLICT
}

data class PackageSplitInfo(
    val entryName: String,
    val fileName: String,
    val sizeBytes: Long,
    val kind: SplitKind,
    val qualifier: String? = null,
    val packageName: String? = null,
    val versionCode: Long? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val splitName: String? = null,
    val configForSplit: String? = null,
    val usesSplits: List<String> = emptyList(),
    val isRequired: Boolean = false,
    val abis: List<String> = emptyList()
)

data class DevicePackageProfile(
    val supportedAbis: List<String>,
    val densityDpi: Int,
    val locales: List<String>,
    val sdkInt: Int
)

data class AppStorageUsage(
    val codeBytes: Long = 0L,
    val dataBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val statsAvailable: Boolean = false
) {
    val isDetailedAvailable: Boolean get() = statsAvailable || dataBytes > 0L || cacheBytes > 0L
}

data class PackageComparisonResult(
    val relation: PackageInstallRelation,
    val versionRelation: PackageInstallRelation,
    val signatureCompatible: Boolean?,
    val usedCertificateRotation: Boolean = false
)

data class PackageInspectionSummary(
    val sourcePath: String,
    val displayName: String,
    val format: PackageFormat,
    val fileSizeBytes: Long,
    val packageName: String? = null,
    val appLabel: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val abis: List<String> = emptyList(),
    val splits: List<PackageSplitInfo> = emptyList(),
    val obbEntries: List<String> = emptyList(),
    val signerSha256s: List<String> = emptyList(),
    val hasMultipleSigners: Boolean = false,
    val isDebuggable: Boolean = false,
    val isPreviewIdentity: Boolean = false,
    val isCompatibleWithDevice: Boolean = true,
    val compatibilityNote: String? = null,
    val comparison: PackageComparisonResult = PackageComparisonResult(
        relation = PackageInstallRelation.UNKNOWN,
        versionRelation = PackageInstallRelation.UNKNOWN,
        signatureCompatible = null
    ),
    val installedVersionName: String? = null,
    val installedVersionCode: Long? = null,
    val installedStorage: AppStorageUsage? = null,
    val informationalJsonNote: String? = null,
    val errorDetail: String? = null,
    val badges: List<PackageBadge> = emptyList(),
    val canInstallDirectly: Boolean = false,
    val canInstallViaSplitSession: Boolean = false,
    val inspectionPending: Boolean = false,
    val inspectedModifiedMs: Long = 0L
)

data class SplitSelectionResult(
    val isCompatible: Boolean,
    val failure: SplitSelectionFailure = SplitSelectionFailure.NONE,
    val failureDetail: String? = null,
    val baseSplit: PackageSplitInfo? = null,
    val selectedSplits: List<PackageSplitInfo> = emptyList(),
    val totalSelectedBytes: Long = 0L
)

object PackageSizeCalculator {
    /**
     * Sums unique APK files (base sourceDir + splitSourceDirs) without double-counting
     * identical paths or blank/null entries.
     */
    fun calculateUniqueApkBytes(
        sourceDir: String?,
        splitSourceDirs: List<String>?,
        sizeOf: (String) -> Long
    ): Long {
        val seen = LinkedHashSet<String>()
        var total = 0L
        val candidates = buildList {
            if (!sourceDir.isNullOrBlank()) add(sourceDir.trim())
            splitSourceDirs?.forEach { if (it.isNotBlank()) add(it.trim()) }
        }
        for (raw in candidates) {
            val normalized = raw.replace('\\', '/')
            if (seen.add(normalized)) {
                total += sizeOf(raw).coerceAtLeast(0L)
            }
        }
        return total
    }
}

object PackageIdentityRules {
    /**
     * Conservative preview-identity detection based purely on verifiable package naming
     * (never guesswork).
     */
    fun isVerifiablePreviewPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val lower = packageName.lowercase(Locale.ROOT)
        return lower.endsWith(".preview") ||
            lower.contains(".preview.") ||
            lower.endsWith(".nightly") ||
            lower.endsWith(".canary")
    }
}

object PackageComparisonResolver {
    /**
     * Compares an incoming package against an installed package while separating
     * version relation from signature compatibility. Supports certificate rotation
     * via the installed app's signingCertificateHistory when single-signer.
     */
    fun compare(
        candidateVersionCode: Long?,
        candidateSignerSha256s: List<String>,
        installedVersionCode: Long?,
        installedCurrentSigners: List<String>,
        installedHistorySigners: List<String> = emptyList(),
        candidateHasMultipleSigners: Boolean = false,
        installedHasMultipleSigners: Boolean = false
    ): PackageComparisonResult {
        if (installedVersionCode == null) {
            return PackageComparisonResult(
                relation = PackageInstallRelation.NOT_INSTALLED,
                versionRelation = PackageInstallRelation.NOT_INSTALLED,
                signatureCompatible = null
            )
        }

        val versionRel = when {
            candidateVersionCode == null -> PackageInstallRelation.UNKNOWN
            candidateVersionCode > installedVersionCode -> PackageInstallRelation.UPDATE
            candidateVersionCode < installedVersionCode -> PackageInstallRelation.DOWNGRADE
            else -> PackageInstallRelation.INSTALLED_SAME
        }

        val candSet = candidateSignerSha256s.map { it.lowercase(Locale.ROOT).trim() }.filter { it.isNotEmpty() }.toSet()
        val instCurrent = installedCurrentSigners.map { it.lowercase(Locale.ROOT).trim() }.filter { it.isNotEmpty() }.toSet()
        val instHistory = installedHistorySigners.map { it.lowercase(Locale.ROOT).trim() }.filter { it.isNotEmpty() }.toSet()

        if (candSet.isEmpty() || instCurrent.isEmpty()) {
            return PackageComparisonResult(
                relation = versionRel,
                versionRelation = versionRel,
                signatureCompatible = null
            )
        }

        val exactMatch = candSet == instCurrent
        val rotationMatch = !exactMatch &&
            !candidateHasMultipleSigners &&
            !installedHasMultipleSigners &&
            candSet.size == 1 &&
            instHistory.isNotEmpty() &&
            candSet.first() in instHistory

        val compatible = exactMatch || rotationMatch
        val effectiveRel = if (!compatible) {
            PackageInstallRelation.SIGNATURE_MISMATCH
        } else {
            versionRel
        }
        return PackageComparisonResult(
            relation = effectiveRel,
            versionRelation = versionRel,
            signatureCompatible = compatible,
            usedCertificateRotation = rotationMatch
        )
    }
}

object PackageBadgeResolver {
    /**
     * Resolves compact badges for an installed app without cluttering conventional user apps.
     */
    fun resolveForInstalledApp(app: AppEntry): List<PackageBadge> {
        val list = ArrayList<PackageBadge>(4)
        if (app.splitCount > 0) list.add(PackageBadge.SPLIT)
        when {
            app.isSystemApp && app.isUpdatedSystemApp -> list.add(PackageBadge.SYSTEM_UPDATED)
            app.isSystemApp -> list.add(PackageBadge.SYSTEM)
        }
        if (app.isArchived) list.add(PackageBadge.ARCHIVED)
        if (app.isDisabled) list.add(PackageBadge.DISABLED)
        if (app.isSuspended) list.add(PackageBadge.SUSPENDED)
        if (app.isDebuggable) list.add(PackageBadge.DEBUG)
        if (app.isPreviewIdentity) list.add(PackageBadge.PREVIEW)
        if (app.hasVerifiedObb) list.add(PackageBadge.OBB)
        return list.sortedByDescending { it.priority }
    }

    /**
     * Resolves compact badges for a package file / container on disk.
     */
    fun resolveForPackageFile(summary: PackageInspectionSummary): List<PackageBadge> {
        val list = ArrayList<PackageBadge>(6)
        when (summary.format) {
            PackageFormat.APK -> list.add(PackageBadge.APK)
            PackageFormat.APK_BASE -> list.add(PackageBadge.APK_BASE)
            PackageFormat.SPLIT_MODULE -> list.add(PackageBadge.SPLIT_MODULE)
            PackageFormat.APKS -> list.add(PackageBadge.APKS)
            PackageFormat.XAPK -> list.add(PackageBadge.XAPK)
            PackageFormat.APKM_ZIP -> list.add(PackageBadge.APKM)
            PackageFormat.AAB -> list.add(PackageBadge.AAB)
            PackageFormat.INVALID -> list.add(PackageBadge.CORRUPT)
            PackageFormat.UNKNOWN -> Unit
        }
        if (summary.obbEntries.isNotEmpty()) list.add(PackageBadge.OBB)
        if (summary.isDebuggable) list.add(PackageBadge.DEBUG)
        if (summary.isPreviewIdentity) list.add(PackageBadge.PREVIEW)

        if (!summary.isCompatibleWithDevice && summary.format != PackageFormat.INVALID) {
            list.add(PackageBadge.INCOMPATIBLE)
        }
        if (summary.format == PackageFormat.APK_BASE && summary.splits.isEmpty()) {
            // Standalone base APK without accompanying split modules
            list.add(PackageBadge.INCOMPLETE)
        }

        when (summary.comparison.relation) {
            PackageInstallRelation.SIGNATURE_MISMATCH -> list.add(PackageBadge.SIGNATURE_MISMATCH)
            PackageInstallRelation.UPDATE -> list.add(PackageBadge.UPDATE)
            PackageInstallRelation.DOWNGRADE -> list.add(PackageBadge.OLDER)
            PackageInstallRelation.INSTALLED_SAME -> list.add(PackageBadge.INSTALLED)
            else -> Unit
        }
        return list.distinct().sortedByDescending { it.priority }
    }

    /**
     * Caps visible row badges (default 2) so list rows remain crisp and readable at any text scale.
     */
    fun prioritizeForRow(badges: List<PackageBadge>, maxVisible: Int = 2): List<PackageBadge> =
        badges.distinct().sortedByDescending { it.priority }.take(maxVisible.coerceAtLeast(0))
}
