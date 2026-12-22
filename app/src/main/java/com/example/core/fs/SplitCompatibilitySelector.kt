package com.example.core.fs

import java.util.Locale

/**
 * Pure Kotlin deterministic selector for Split APK sets (APKS / XAPK / APKM ZIP).
 * Refuses blind installation of all APKs and fails closed with an explicit reason
 * whenever a safe, compatible install set cannot be verified.
 */
object SplitCompatibilitySelector {

    private val DENSITY_RANK = listOf(
        "ldpi" to 120,
        "mdpi" to 160,
        "tvdpi" to 213,
        "hdpi" to 240,
        "xhdpi" to 320,
        "xxhdpi" to 480,
        "xxxhdpi" to 640
    )

    fun selectCompatibleSet(
        format: PackageFormat,
        splits: List<PackageSplitInfo>,
        device: DevicePackageProfile,
        installedSignersMatch: Boolean = true
    ): SplitSelectionResult {
        if (format == PackageFormat.AAB) {
            return SplitSelectionResult(
                isCompatible = false,
                failure = SplitSelectionFailure.UNSUPPORTED_FORMAT_AAB,
                failureDetail = "AAB bundles cannot be installed directly on Android devices."
            )
        }
        if (format != PackageFormat.APKS && format != PackageFormat.XAPK && format != PackageFormat.APKM_ZIP) {
            return SplitSelectionResult(
                isCompatible = false,
                failure = SplitSelectionFailure.INVALID_OR_NON_ZIP_CONTAINER,
                failureDetail = "Container is not a verified split APK ZIP package."
            )
        }
        if (!installedSignersMatch) {
            return SplitSelectionResult(
                isCompatible = false,
                failure = SplitSelectionFailure.SIGNATURE_CONFLICT,
                failureDetail = "Signing certificate is incompatible with the currently installed app."
            )
        }

        val bases = splits.filter { it.kind == SplitKind.BASE }
        if (bases.isEmpty()) {
            return SplitSelectionResult(
                isCompatible = false,
                failure = SplitSelectionFailure.NO_BASE_APK,
                failureDetail = "No verified base APK was found in the container."
            )
        }
        val base = bases.first()
        if (bases.size > 1 && bases.map { "${it.packageName}:${it.versionCode}" }.distinct().size > 1) {
            return SplitSelectionResult(
                isCompatible = false,
                failure = SplitSelectionFailure.MULTIPLE_CONFLICTING_BASES,
                failureDetail = "Multiple conflicting base APKs exist inside the container."
            )
        }

        if (base.minSdk != null && base.minSdk > device.sdkInt) {
            return SplitSelectionResult(
                isCompatible = false,
                failure = SplitSelectionFailure.SDK_INCOMPATIBLE,
                failureDetail = "Requires Android API ${base.minSdk} (device is API ${device.sdkInt})."
            )
        }

        val basePkg = base.packageName
        val baseVer = base.versionCode
        val nonBase = splits.filter { it !== base && it.kind != SplitKind.BASE }

        // Validate identity and version consistency for every parsed split
        for (sp in nonBase) {
            if (!basePkg.isNullOrBlank() && !sp.packageName.isNullOrBlank() && sp.packageName != basePkg) {
                return SplitSelectionResult(
                    isCompatible = false,
                    failure = SplitSelectionFailure.PACKAGE_NAME_MISMATCH,
                    failureDetail = "Split '${sp.fileName}' belongs to '${sp.packageName}', expected '$basePkg'."
                )
            }
            if (baseVer != null && sp.versionCode != null && sp.versionCode != baseVer) {
                return SplitSelectionResult(
                    isCompatible = false,
                    failure = SplitSelectionFailure.VERSION_CODE_MISMATCH,
                    failureDetail = "Split '${sp.fileName}' has versionCode ${sp.versionCode}, expected $baseVer."
                )
            }
        }

        val chosen = ArrayList<PackageSplitInfo>()
        chosen.add(base)

        // 1. Select best compatible ABI split if any ABI splits exist
        val abiSplits = nonBase.filter { it.kind == SplitKind.ABI }
        if (abiSplits.isNotEmpty()) {
            val bestAbi = pickBestAbiSplit(abiSplits, device.supportedAbis)
                ?: return SplitSelectionResult(
                    isCompatible = false,
                    failure = SplitSelectionFailure.ABI_INCOMPATIBLE,
                    failureDetail = "Available ABIs (${abiSplits.mapNotNull { it.qualifier }.joinToString()}) are incompatible with device (${device.supportedAbis.joinToString()})."
                )
            chosen.add(bestAbi)
        }

        // 2. Select best matching density split if any density splits exist
        val densitySplits = nonBase.filter { it.kind == SplitKind.DENSITY }
        if (densitySplits.isNotEmpty()) {
            pickBestDensitySplit(densitySplits, device.densityDpi)?.let { chosen.add(it) }
        }

        // 3. Select matching language splits (device locales + en fallback if none match)
        val langSplits = nonBase.filter { it.kind == SplitKind.LANGUAGE }
        if (langSplits.isNotEmpty()) {
            val normalizedLocales = device.locales
                .map { it.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_') }
                .filter { it.isNotBlank() }
                .toSet()
            val matched = langSplits.filter { sp ->
                val q = sp.qualifier?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')
                q != null && (q in normalizedLocales || (q == "en" && normalizedLocales.isEmpty()))
            }
            if (matched.isNotEmpty()) {
                chosen.addAll(matched.distinctBy { it.qualifier })
            } else {
                langSplits.firstOrNull { it.qualifier?.equals("en", ignoreCase = true) == true }
                    ?.let { chosen.add(it) }
            }
        }

        // 4. Include non-config feature / asset packs (and check required split dependencies)
        val featureSplits = nonBase.filter { it.kind == SplitKind.FEATURE || it.kind == SplitKind.ASSET_PACK }
        for (fp in featureSplits) {
            if (fp.minSdk != null && fp.minSdk > device.sdkInt) continue
            val parentSplit = fp.configForSplit
            if (!parentSplit.isNullOrBlank() && chosen.none { it.splitName == parentSplit }) {
                // Config split targets another split not selected; skip safely unless required
                if (fp.isRequired) {
                    return SplitSelectionResult(
                        isCompatible = false,
                        failure = SplitSelectionFailure.MISSING_REQUIRED_SPLIT,
                        failureDetail = "Required split '${fp.fileName}' depends on missing split '$parentSplit'."
                    )
                }
                continue
            }
            chosen.add(fp)
        }

        // Verify uses-split dependencies across chosen splits
        val availableSplitNames = chosen.mapNotNull { it.splitName }.toSet()
        for (sp in chosen) {
            for (dep in sp.usesSplits) {
                if (dep !in availableSplitNames) {
                    return SplitSelectionResult(
                        isCompatible = false,
                        failure = SplitSelectionFailure.MISSING_REQUIRED_SPLIT,
                        failureDetail = "Split '${sp.fileName}' requires missing split '$dep'."
                    )
                }
            }
        }

        val deduped = chosen.distinctBy { it.entryName }
        return SplitSelectionResult(
            isCompatible = true,
            baseSplit = base,
            selectedSplits = deduped,
            totalSelectedBytes = deduped.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        )
    }

    private fun pickBestAbiSplit(
        abiSplits: List<PackageSplitInfo>,
        supportedAbis: List<String>
    ): PackageSplitInfo? {
        for (deviceAbi in supportedAbis) {
            val match = abiSplits.firstOrNull { sp ->
                sp.qualifier.equals(deviceAbi, ignoreCase = true) ||
                    sp.abis.any { it.equals(deviceAbi, ignoreCase = true) }
            }
            if (match != null) return match
        }
        return null
    }

    private fun pickBestDensitySplit(
        densitySplits: List<PackageSplitInfo>,
        deviceDpi: Int
    ): PackageSplitInfo? {
        val ranked = densitySplits.mapNotNull { sp ->
            val q = sp.qualifier?.lowercase(Locale.ROOT) ?: return@mapNotNull null
            if (q == "nodpi" || q == "anydpi") return@mapNotNull sp to Int.MAX_VALUE
            val dpi = DENSITY_RANK.firstOrNull { it.first == q }?.second ?: return@mapNotNull null
            sp to dpi
        }
        if (ranked.isEmpty()) return null
        val exact = ranked.firstOrNull { it.second == deviceDpi }?.first
        if (exact != null) return exact
        val higher = ranked.filter { it.second in deviceDpi..640 }.minByOrNull { it.second }?.first
        if (higher != null) return higher
        return ranked.filter { it.second != Int.MAX_VALUE }.maxByOrNull { it.second }?.first
            ?: ranked.first().first
    }
}
