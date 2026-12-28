package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-JVM regression tests for advanced package management, binary AXML parsing,
 * structure-based container analysis, rotation-aware signer comparison, badge prioritization,
 * and fail-closed split APK selection.
 */
class PackageManagementTest {
    @Test
    fun undiscoveredMetadataNeverMakesPackageInstallable() {
        val row = PackageInspectionSummary(
            sourcePath = "/storage/file.apk",
            displayName = "file.apk",
            format = PackageFormat.UNKNOWN,
            fileSizeBytes = 100,
            isCompatibleWithDevice = false,
            inspectionPending = true
        )
        assertTrue(row.inspectionPending)
        assertFalse(row.canInstallDirectly)
        assertFalse(row.canInstallViaSplitSession)
        assertTrue(row.badges.isEmpty())
    }

    @Test
    fun measuredZeroCacheIsDifferentFromMissingPermission() {
        assertFalse(AppStorageUsage(codeBytes = 100).isDetailedAvailable)
        assertTrue(AppStorageUsage(codeBytes = 100, statsAvailable = true).isDetailedAvailable)
    }


    @Test
    fun uniqueApkSizeDeduplicatesDuplicateAndBlankPaths() {
        val sizes = mapOf(
            "/data/app/base.apk" to 10_000L,
            "/data/app/split_config.arm64_v8a.apk" to 4_000L,
            "/data/app/split_config.es.apk" to 500L
        )
        val total = PackageSizeCalculator.calculateUniqueApkBytes(
            sourceDir = "/data/app/base.apk",
            splitSourceDirs = listOf(
                "/data/app/base.apk",
                "",
                "   ",
                "/data/app/split_config.arm64_v8a.apk",
                "/data/app/split_config.arm64_v8a.apk",
                "/data/app/split_config.es.apk"
            )
        ) { sizes[it] ?: 0L }
        assertEquals(14_500L, total)
    }

    @Test
    fun previewIdentityMatchesOnlyVerifiableSuffixesOrSegments() {
        assertTrue(PackageIdentityRules.isVerifiablePreviewPackage("com.example.app.preview"))
        assertTrue(PackageIdentityRules.isVerifiablePreviewPackage("com.example.preview.app"))
        assertTrue(PackageIdentityRules.isVerifiablePreviewPackage("org.test.browser.nightly"))
        assertTrue(PackageIdentityRules.isVerifiablePreviewPackage("org.test.canary"))
        assertFalse(PackageIdentityRules.isVerifiablePreviewPackage("com.example.previews"))
        assertFalse(PackageIdentityRules.isVerifiablePreviewPackage("com.example.app"))
    }

    @Test
    fun comparisonSeparatesVersionAndSignatureAndSupportsRotation() {
        val sameSignerUpdate = PackageComparisonResolver.compare(
            candidateVersionCode = 20L,
            candidateSignerSha256s = listOf("aaa"),
            installedVersionCode = 10L,
            installedCurrentSigners = listOf("AAA")
        )
        assertEquals(PackageInstallRelation.UPDATE, sameSignerUpdate.relation)
        assertEquals(true, sameSignerUpdate.signatureCompatible)
        assertFalse(sameSignerUpdate.usedCertificateRotation)

        val badSignerSameVersion = PackageComparisonResolver.compare(
            candidateVersionCode = 10L,
            candidateSignerSha256s = listOf("bbb"),
            installedVersionCode = 10L,
            installedCurrentSigners = listOf("aaa")
        )
        assertEquals(PackageInstallRelation.SIGNATURE_MISMATCH, badSignerSameVersion.relation)
        assertEquals(PackageInstallRelation.INSTALLED_SAME, badSignerSameVersion.versionRelation)
        assertEquals(false, badSignerSameVersion.signatureCompatible)

        val rotatedSigner = PackageComparisonResolver.compare(
            candidateVersionCode = 15L,
            candidateSignerSha256s = listOf("oldcert"),
            installedVersionCode = 10L,
            installedCurrentSigners = listOf("newcert"),
            installedHistorySigners = listOf("oldcert", "newcert"),
            candidateHasMultipleSigners = false,
            installedHasMultipleSigners = false
        )
        assertEquals(PackageInstallRelation.UPDATE, rotatedSigner.relation)
        assertEquals(true, rotatedSigner.signatureCompatible)
        assertTrue(rotatedSigner.usedCertificateRotation)

        val multiSignerNoRotation = PackageComparisonResolver.compare(
            candidateVersionCode = 15L,
            candidateSignerSha256s = listOf("oldcert"),
            installedVersionCode = 10L,
            installedCurrentSigners = listOf("newcert"),
            installedHistorySigners = listOf("oldcert"),
            candidateHasMultipleSigners = false,
            installedHasMultipleSigners = true
        )
        assertEquals(PackageInstallRelation.SIGNATURE_MISMATCH, multiSignerNoRotation.relation)
        assertFalse(multiSignerNoRotation.usedCertificateRotation)
    }

    @Test
    fun badgesStayEmptyForPlainUserAppAndCapAtTwoForRows() {
        val plain = AppEntry(
            packageName = "com.example.notes",
            label = "Notes",
            versionName = "1.0",
            versionCode = 1L,
            sourceDir = "/data/app/base.apk",
            apkSize = 1024L,
            isSystemApp = false,
            lastUpdateTime = 0L
        )
        assertTrue(PackageBadgeResolver.resolveForInstalledApp(plain).isEmpty())

        val busy = plain.copy(
            isSystemApp = true,
            isUpdatedSystemApp = true,
            isDisabled = true,
            isArchived = true,
            splitSourceDirs = listOf("/data/app/split.apk"),
            hasVerifiedObb = true
        )
        val all = PackageBadgeResolver.resolveForInstalledApp(busy)
        assertTrue(all.contains(PackageBadge.ARCHIVED))
        assertTrue(all.contains(PackageBadge.DISABLED))
        assertTrue(all.contains(PackageBadge.SYSTEM_UPDATED))
        assertTrue(all.contains(PackageBadge.SPLIT))
        assertTrue(all.contains(PackageBadge.OBB))

        val rowBadges = PackageBadgeResolver.prioritizeForRow(all, maxVisible = 2)
        assertEquals(2, rowBadges.size)
        assertEquals(PackageBadge.ARCHIVED, rowBadges[0])
        assertEquals(PackageBadge.DISABLED, rowBadges[1])
    }

    @Test
    fun containerAnalyzerDistinguishesFormatsAndNeverAssumesEncryptedApkmOrSplit() {
        // Non-ZIP .apkm must NOT be treated as corrupt/encrypted
        assertEquals(
            PackageFormat.UNKNOWN,
            PackageContainerAnalyzer.classifyByEntries(emptyList(), isZipReadable = false)
        )
        // Null manifest with AndroidManifest.xml must classify as plain APK, not SPLIT_MODULE
        assertEquals(
            PackageFormat.APK,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("AndroidManifest.xml", "classes.dex"),
                isZipReadable = true,
                rootManifest = null
            )
        )
        // APK with split attribute
        assertEquals(
            PackageFormat.SPLIT_MODULE,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("AndroidManifest.xml"),
                isZipReadable = true,
                rootManifest = ParsedManifestSummary(packageName = "com.ex", splitName = "config.arm64_v8a")
            )
        )
        // APK base with requiredSplitTypes
        assertEquals(
            PackageFormat.APK_BASE,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("AndroidManifest.xml"),
                isZipReadable = true,
                rootManifest = ParsedManifestSummary(packageName = "com.ex", requiredSplitTypes = "base__abi")
            )
        )
        assertEquals(
            PackageFormat.APKS,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("base.apk", "split_config.arm64_v8a.apk", "toc.pb"),
                isZipReadable = true
            )
        )
        assertEquals(
            PackageFormat.XAPK,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("com.game.apk", "Android/obb/com.game/main.1.com.game.obb", "manifest.json"),
                isZipReadable = true
            )
        )
        assertEquals(
            PackageFormat.APKM_ZIP,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("base.apk", "split_config.arm64_v8a.apk", "info.json"),
                isZipReadable = true
            )
        )
        assertEquals(
            PackageFormat.AAB,
            PackageContainerAnalyzer.classifyByEntries(
                entryNames = listOf("BundleConfig.pb", "base/manifest/AndroidManifest.xml", "base/dex/classes.dex"),
                isZipReadable = true
            )
        )
    }

    @Test
    fun containerAnalyzerGuardsZipMagicSlipAndCompressionRatio() {
        assertTrue(PackageContainerAnalyzer.isZipMagic(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(PackageContainerAnalyzer.isZipMagic(byteArrayOf(0x00, 0x00, 0x00, 0x00)))
        assertFalse(PackageContainerAnalyzer.isSafeEntryName("../evil.apk"))
        assertFalse(PackageContainerAnalyzer.isSafeEntryName("/etc/passwd"))
        assertFalse(PackageContainerAnalyzer.isSafeEntryName("sub\\..\\evil.apk"))
        assertTrue(PackageContainerAnalyzer.isSafeEntryName("splits/config.arm64_v8a.apk"))
        assertTrue(PackageContainerAnalyzer.isSuspiciousCompression(compressedBytes = 1000L, uncompressedBytes = 500_000_000L))
        assertFalse(PackageContainerAnalyzer.isSuspiciousCompression(compressedBytes = 1_000_000L, uncompressedBytes = 2_000_000L))
    }

    @Test
    fun splitSelectorPicksCompatibleAbiDensityLanguageAndFailsClosed() {
        val device = DevicePackageProfile(
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            densityDpi = 440,
            locales = listOf("es"),
            sdkInt = 35
        )
        val base = PackageSplitInfo("base.apk", "base.apk", 10_000L, SplitKind.BASE, packageName = "com.app", versionCode = 5L, minSdk = 26)
        val arm64 = PackageSplitInfo("arm64.apk", "arm64.apk", 3_000L, SplitKind.ABI, "arm64-v8a", "com.app", 5L)
        val x86 = PackageSplitInfo("x86.apk", "x86.apk", 3_000L, SplitKind.ABI, "x86_64", "com.app", 5L)
        val xxhdpi = PackageSplitInfo("xxhdpi.apk", "xxhdpi.apk", 1_000L, SplitKind.DENSITY, "xxhdpi", "com.app", 5L)
        val hdpi = PackageSplitInfo("hdpi.apk", "hdpi.apk", 800L, SplitKind.DENSITY, "hdpi", "com.app", 5L)
        val langEs = PackageSplitInfo("es.apk", "es.apk", 200L, SplitKind.LANGUAGE, "es", "com.app", 5L)
        val langFr = PackageSplitInfo("fr.apk", "fr.apk", 200L, SplitKind.LANGUAGE, "fr", "com.app", 5L)

        val ok = SplitCompatibilitySelector.selectCompatibleSet(
            format = PackageFormat.APKS,
            splits = listOf(base, arm64, x86, xxhdpi, hdpi, langEs, langFr),
            device = device
        )
        assertTrue(ok.isCompatible)
        assertEquals(listOf("base.apk", "arm64.apk", "xxhdpi.apk", "es.apk"), ok.selectedSplits.map { it.fileName })

        // Refuse AAB
        val aab = SplitCompatibilitySelector.selectCompatibleSet(PackageFormat.AAB, listOf(base), device)
        assertFalse(aab.isCompatible)
        assertEquals(SplitSelectionFailure.UNSUPPORTED_FORMAT_AAB, aab.failure)

        // Refuse incompatible ABI
        val badAbi = SplitCompatibilitySelector.selectCompatibleSet(PackageFormat.APKS, listOf(base, x86), device)
        assertFalse(badAbi.isCompatible)
        assertEquals(SplitSelectionFailure.ABI_INCOMPATIBLE, badAbi.failure)

        // Refuse mismatched versionCode
        val badVer = SplitCompatibilitySelector.selectCompatibleSet(
            PackageFormat.XAPK,
            listOf(base, arm64.copy(versionCode = 99L)),
            device
        )
        assertFalse(badVer.isCompatible)
        assertEquals(SplitSelectionFailure.VERSION_CODE_MISMATCH, badVer.failure)

        // Refuse signature conflict
        val badSig = SplitCompatibilitySelector.selectCompatibleSet(
            PackageFormat.APKM_ZIP,
            listOf(base, arm64),
            device,
            installedSignersMatch = false
        )
        assertFalse(badSig.isCompatible)
        assertEquals(SplitSelectionFailure.SIGNATURE_CONFLICT, badSig.failure)
    }

    @Test
    fun axmlLiteParserRejectsCorruptDataAndParsesMinimalSyntheticManifest() {
        assertNull(AxmlLiteParser.parse(byteArrayOf(1, 2, 3)))
        assertNull(AxmlLiteParser.parse(ByteArray(16) { 0xFF.toByte() }))

        val axml = buildSyntheticManifestAxml(
            pkg = "com.example.demo",
            versionCode = 42,
            versionName = "2.1.0",
            splitName = "config.arm64_v8a"
        )
        val parsed = AxmlLiteParser.parse(axml)
        assertNotNull(parsed)
        assertEquals("com.example.demo", parsed?.packageName)
        assertEquals(42L, parsed?.versionCode)
        assertEquals("2.1.0", parsed?.versionName)
        assertEquals("config.arm64_v8a", parsed?.splitName)
    }

    private fun buildSyntheticManifestAxml(
        pkg: String,
        versionCode: Int,
        versionName: String,
        splitName: String
    ): ByteArray {
        val strings = listOf("manifest", "package", "versionCode", "versionName", "split", pkg, versionName, splitName)
        val poolData = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for ((i, s) in strings.withIndex()) {
            offsets[i] = poolData.size()
            val utf8 = s.toByteArray(Charsets.UTF_8)
            poolData.write(s.length)
            poolData.write(utf8.size)
            poolData.write(utf8)
            poolData.write(0)
        }
        val poolBytes = poolData.toByteArray()
        val pad = (4 - (poolBytes.size % 4)) % 4
        val stringHeaderSize = 28
        val stringsStart = stringHeaderSize + strings.size * 4
        val stringPoolSize = stringsStart + poolBytes.size + pad

        val attrCount = 4
        val startElemSize = 36 + attrCount * 20
        val totalSize = 8 + stringPoolSize + startElemSize

        val bb = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        // RES_XML_TYPE header
        bb.putShort(0x0003)
        bb.putShort(8)
        bb.putInt(totalSize)

        // RES_STRING_POOL_TYPE (UTF-8)
        bb.putShort(0x0001)
        bb.putShort(stringHeaderSize.toShort())
        bb.putInt(stringPoolSize)
        bb.putInt(strings.size)
        bb.putInt(0) // styleCount
        bb.putInt(1 shl 8) // FLAG_UTF8
        bb.putInt(stringsStart)
        bb.putInt(0) // stylesStart
        offsets.forEach { bb.putInt(it) }
        bb.put(poolBytes)
        repeat(pad) { bb.put(0) }

        // RES_XML_START_ELEMENT_TYPE <manifest ...>
        bb.putShort(0x0102)
        bb.putShort(16)
        bb.putInt(startElemSize)
        bb.putInt(1) // lineNumber
        bb.putInt(-1) // comment
        bb.putInt(-1) // ns
        bb.putInt(0) // "manifest"
        bb.putShort(20) // attributeStart (from +16)
        bb.putShort(20) // attributeSize
        bb.putShort(attrCount.toShort())
        bb.putShort(0) // idIndex
        bb.putShort(0) // classIndex
        bb.putShort(0) // styleIndex

        fun putStringAttr(nameIdx: Int, valIdx: Int) {
            bb.putInt(-1)
            bb.putInt(nameIdx)
            bb.putInt(valIdx)
            bb.putShort(8)
            bb.put(0)
            bb.put(0x03) // TYPE_STRING
            bb.putInt(valIdx)
        }

        fun putIntAttr(nameIdx: Int, v: Int) {
            bb.putInt(-1)
            bb.putInt(nameIdx)
            bb.putInt(-1)
            bb.putShort(8)
            bb.put(0)
            bb.put(0x10) // TYPE_INT_DEC
            bb.putInt(v)
        }

        putStringAttr(1, 5)
        putIntAttr(2, versionCode)
        putStringAttr(3, 6)
        putStringAttr(4, 7)
        return bb.array()
    }
}
