package com.example.core.fs

import java.util.Locale

/**
 * Pure Kotlin analyzer for Android package containers (.apk, .apks, .xapk, .apkm, .aab).
 * Detects formats by internal ZIP entry structure and magic bytes rather than trusting extensions.
 * Never assumes a non-ZIP .apkm is encrypted and never treats a null PackageInfo APK as a split.
 */
object PackageContainerAnalyzer {

    const val MAX_CONTAINER_ENTRIES = 5_000
    const val MAX_SINGLE_ENTRY_BYTES = 1024L * 1024L * 1024L // 1 GiB
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 4L * 1024L * 1024L * 1024L // 4 GiB
    const val MAX_COMPRESSION_RATIO = 120.0

    private val KNOWN_ABIS = listOf(
        "arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86"
    )

    private val DENSITY_TOKENS = setOf(
        "ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi", "tvdpi", "nodpi", "anydpi"
    )

    /**
     * Checks ZIP local file header magic (`PK\x03\x04`, `PK\x05\x06`, or `PK\x07\x08`).
     */
    fun isZipMagic(header: ByteArray, length: Int = header.size): Boolean {
        val len = length.coerceIn(0, header.size)
        if (len < 4) return false
        if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) return false
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        return (b2 == 0x03 && b3 == 0x04) || (b2 == 0x05 && b3 == 0x06) || (b2 == 0x07 && b3 == 0x08)
    }

    /**
     * Rejects Zip-Slip traversal, absolute paths, control characters, and duplicate normalized paths.
     */
    fun isSafeEntryName(rawName: String): Boolean {
        if (rawName.isBlank()) return false
        if (rawName.indexOf('\u0000') >= 0) return false
        val normalized = rawName.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.matches(Regex("^[a-zA-Z]:.*"))) return false
        val parts = normalized.split('/')
        return parts.none { it == ".." }
    }

    fun isSuspiciousCompression(compressedBytes: Long, uncompressedBytes: Long): Boolean {
        if (uncompressedBytes < 0L) return true
        if (uncompressedBytes > MAX_SINGLE_ENTRY_BYTES) return true
        if (uncompressedBytes > 1024L * 1024L && compressedBytes > 0L) {
            val ratio = uncompressedBytes.toDouble() / compressedBytes.toDouble()
            if (ratio > MAX_COMPRESSION_RATIO) return true
        }
        return false
    }

    /**
     * Classifies container format purely from internal ZIP entry structure plus parsed manifest
     * (when present). Non-ZIP files return [PackageFormat.UNKNOWN] / [PackageFormat.INVALID]
     * without assuming encryption.
     */
    fun classifyByEntries(
        entryNames: List<String>,
        isZipReadable: Boolean,
        rootManifest: ParsedManifestSummary? = null
    ): PackageFormat {
        if (!isZipReadable) return PackageFormat.UNKNOWN
        if (entryNames.isEmpty()) return PackageFormat.INVALID

        val lowerNames = entryNames.map { it.replace('\\', '/').lowercase(Locale.ROOT) }
        val hasRootAndroidManifest = "androidmanifest.xml" in lowerNames
        val hasBundleConfig = "bundleconfig.pb" in lowerNames
        val hasBaseManifestPb = lowerNames.any { it.endsWith("/manifest/androidmanifest.xml") && it.startsWith("base/") }
        val apkEntries = lowerNames.filter { it.endsWith(".apk") }
        val hasInfoJson = "info.json" in lowerNames
        val hasManifestJson = "manifest.json" in lowerNames
        val hasTocPb = "toc.pb" in lowerNames
        val hasObb = lowerNames.any { it.endsWith(".obb") }

        if (hasBundleConfig && hasBaseManifestPb) {
            return PackageFormat.AAB
        }
        if (apkEntries.isNotEmpty()) {
            return when {
                hasInfoJson && !hasManifestJson -> PackageFormat.APKM_ZIP
                hasManifestJson || hasObb -> PackageFormat.XAPK
                hasTocPb -> PackageFormat.APKS
                else -> PackageFormat.APKS
            }
        }
        if (hasRootAndroidManifest) {
            return when {
                rootManifest?.splitName != null -> PackageFormat.SPLIT_MODULE
                !rootManifest?.requiredSplitTypes.isNullOrBlank() -> PackageFormat.APK_BASE
                else -> PackageFormat.APK
            }
        }
        return PackageFormat.UNKNOWN
    }

    fun detectAbisFromApkEntries(entryNames: List<String>): List<String> {
        val found = LinkedHashSet<String>()
        for (raw in entryNames) {
            val norm = raw.replace('\\', '/')
            if (norm.startsWith("lib/") && norm.endsWith(".so")) {
                val abi = norm.removePrefix("lib/").substringBefore('/')
                if (abi in KNOWN_ABIS) found.add(abi)
            }
        }
        return found.toList()
    }

    /**
     * Classifies a split APK inside a container using manifest metadata first, then entry naming.
     */
    fun classifySplitEntry(
        entryName: String,
        manifest: ParsedManifestSummary?,
        apkNativeAbis: List<String> = emptyList()
    ): Pair<SplitKind, String?> {
        val fileName = entryName.replace('\\', '/').substringAfterLast('/')
        val lower = fileName.lowercase(Locale.ROOT)
        val splitName = manifest?.splitName?.lowercase(Locale.ROOT)

        // Base APK: manifest present with no split attribute OR explicit base naming without split attr
        if (manifest != null && splitName == null) {
            return SplitKind.BASE to null
        }

        val token = splitName ?: lower.removeSuffix(".apk")
        // ABI split
        for (abi in KNOWN_ABIS) {
            val abiToken = abi.replace('-', '_')
            if (token.endsWith(".$abiToken") || token.endsWith(".$abi") ||
                token == "split_config.$abiToken" || token == "config.$abiToken" ||
                token == "config.$abi" || (splitName != null && apkNativeAbis.size == 1 && apkNativeAbis.first() == abi)
            ) {
                return SplitKind.ABI to abi
            }
        }

        // Density split
        for (dpi in DENSITY_TOKENS) {
            if (token.endsWith(".$dpi") || token == "split_config.$dpi" || token == "config.$dpi") {
                return SplitKind.DENSITY to dpi
            }
        }

        // Language split (2-letter ISO code or xx-rYY / xx_rYY)
        val langCandidate = token.substringAfterLast("config.", missingDelimiterValue = "")
            .ifBlank { token.substringAfterLast('.', missingDelimiterValue = "") }
        if (langCandidate.matches(Regex("^[a-z]{2}([-_][a-z]{2,4})?$")) && langCandidate != "in") {
            return SplitKind.LANGUAGE to langCandidate
        }
        if (langCandidate == "in" || langCandidate == "iw" || langCandidate == "ji") {
            return SplitKind.LANGUAGE to langCandidate
        }

        if (manifest?.isFeatureSplit == true) {
            return SplitKind.FEATURE to manifest.splitName
        }

        // Fallback base filename check when manifest could not be read
        if (manifest == null && (lower == "base.apk" || lower == "base-master.apk" || lower == "universal.apk")) {
            return SplitKind.BASE to null
        }
        if (manifest == null && splitName == null && lower.startsWith("split_config.")) {
            return SplitKind.UNKNOWN to token
        }
        if (splitName != null) {
            return SplitKind.FEATURE to manifest.splitName
        }
        return SplitKind.UNKNOWN to null
    }
}
