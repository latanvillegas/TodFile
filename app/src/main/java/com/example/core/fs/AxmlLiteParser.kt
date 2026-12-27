package com.example.core.fs

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedManifestSummary(
    val packageName: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val splitName: String? = null,
    val configForSplit: String? = null,
    val isFeatureSplit: Boolean = false,
    val minSdkVersion: Int? = null,
    val targetSdkVersion: Int? = null,
    val requiredSplitTypes: String? = null,
    val splitTypes: String? = null,
    val isDebuggable: Boolean = false,
    val usesSplits: List<String> = emptyList(),
    val usesPermissions: List<String> = emptyList(),
    val iconResId: Int = 0,
    val roundIconResId: Int = 0,
    val iconPath: String? = null,
    val roundIconPath: String? = null,
    val appLabelLiteral: String? = null
)

/**
 * Bounded, zero-dependency parser for Android Binary XML (AXML) `AndroidManifest.xml`.
 * Enforces strict byte, chunk, string-count, and depth caps to stay immune to corrupt or
 * adversarial manifests.
 */
object AxmlLiteParser {

    const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    private const val MAX_STRINGS = 100_000
    private const val MAX_CHUNKS = 200_000
    private const val MAX_DEPTH = 64

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_TYPE = 0x0003
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180

    private const val FLAG_UTF8 = 1 shl 8

    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_FIRST_INT = 0x10
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12
    private const val TYPE_LAST_INT = 0x1F

    // Canonical Android framework attribute resource IDs (stable across SDK levels)
    private const val ATTR_LABEL = 0x01010001
    private const val ATTR_ICON = 0x01010002
    private const val ATTR_NAME = 0x01010003
    private const val ATTR_DEBUGGABLE = 0x0101000F
    private const val ATTR_MIN_SDK = 0x0101020C
    private const val ATTR_VERSION_CODE = 0x0101021B
    private const val ATTR_VERSION_NAME = 0x0101021C
    private const val ATTR_TARGET_SDK = 0x01010270
    private const val ATTR_LOGO = 0x010102BE
    private const val ATTR_ROUND_ICON = 0x0101052C
    private const val ATTR_CONFIG_FOR_SPLIT = 0x01010549
    private const val ATTR_IS_FEATURE_SPLIT = 0x0101055B
    private const val ATTR_VERSION_CODE_MAJOR = 0x01010576
    private const val ATTR_REQUIRED_SPLIT_TYPES = 0x0101064E
    private const val ATTR_SPLIT_TYPES = 0x0101064F

    fun isBinaryXml(data: ByteArray): Boolean {
        if (data.size < 8) return false
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        return (bb.getShort(0).toInt() and 0xFFFF) == RES_XML_TYPE
    }

    fun parse(data: ByteArray): ParsedManifestSummary? {
        if (data.size < 8 || data.size > MAX_MANIFEST_BYTES) return null
        return runCatching { parseInternal(data) }.getOrNull()
    }

    private fun parseInternal(data: ByteArray): ParsedManifestSummary? {
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val rootType = bb.getShort(0).toInt() and 0xFFFF
        val rootHeaderSize = bb.getShort(2).toInt() and 0xFFFF
        val rootSize = bb.getInt(4)
        if (rootType != RES_XML_TYPE || rootHeaderSize < 8 || rootSize < rootHeaderSize) return null
        val endLimit = minOf(data.size, rootSize)

        var offset = rootHeaderSize
        var strings: List<String> = emptyList()
        var resourceIds: IntArray = IntArray(0)

        var packageName: String? = null
        var versionCodeLow: Int? = null
        var versionCodeMajor: Int? = null
        var versionName: String? = null
        var splitName: String? = null
        var configForSplit: String? = null
        var isFeatureSplit = false
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var requiredSplitTypes: String? = null
        var splitTypes: String? = null
        var isDebuggable = false
        var iconResId = 0
        var roundIconResId = 0
        var iconPath: String? = null
        var roundIconPath: String? = null
        var appLabelLiteral: String? = null
        val usesSplits = LinkedHashSet<String>()
        val usesPermissions = LinkedHashSet<String>()

        var depth = 0
        var chunksRead = 0

        while (offset + 8 <= endLimit) {
            chunksRead++
            if (chunksRead > MAX_CHUNKS) break

            val chunkType = bb.getShort(offset).toInt() and 0xFFFF
            val headerSize = bb.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = bb.getInt(offset + 4)
            if (headerSize < 8 || chunkSize < headerSize || offset.toLong() + chunkSize.toLong() > endLimit) {
                break
            }
            val chunkEnd = offset + chunkSize

            when (chunkType) {
                RES_STRING_POOL_TYPE -> {
                    strings = parseStringPool(bb, data, offset, headerSize, chunkEnd)
                }
                RES_XML_RESOURCE_MAP_TYPE -> {
                    val count = ((chunkEnd - (offset + headerSize)) / 4).coerceIn(0, MAX_STRINGS)
                    resourceIds = IntArray(count) { i ->
                        bb.getInt(offset + headerSize + i * 4)
                    }
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    depth++
                    if (depth > MAX_DEPTH) return null
                    if (offset + 36 <= chunkEnd) {
                        val nameIdx = bb.getInt(offset + 20)
                        val elemName = strings.getOrNull(nameIdx).orEmpty()
                        val attrStart = bb.getShort(offset + 24).toInt() and 0xFFFF
                        val attrSize = bb.getShort(offset + 26).toInt() and 0xFFFF
                        val attrCount = bb.getShort(offset + 28).toInt() and 0xFFFF
                        val attrsBase = offset + 16 + attrStart
                        if (attrSize >= 20 && attrCount in 0..512 &&
                            attrsBase.toLong() + attrCount.toLong() * attrSize.toLong() <= chunkEnd
                        ) {
                            for (i in 0 until attrCount) {
                                val aOff = attrsBase + i * attrSize
                                val aNameIdx = bb.getInt(aOff + 4)
                                val aRawValIdx = bb.getInt(aOff + 8)
                                val aDataType = bb.get(aOff + 15).toInt() and 0xFF
                                val aData = bb.getInt(aOff + 16)
                                val aName = strings.getOrNull(aNameIdx).orEmpty()
                                val aResId = resourceIds.getOrNull(aNameIdx) ?: 0

                                fun asString(): String? = when {
                                    aRawValIdx in strings.indices -> strings[aRawValIdx]
                                    aDataType == TYPE_STRING && aData in strings.indices -> strings[aData]
                                    else -> null
                                }

                                fun asInt(): Int? = when {
                                    aDataType in TYPE_FIRST_INT..TYPE_LAST_INT -> aData
                                    else -> asString()?.toIntOrNull()
                                }

                                fun asBool(): Boolean = when {
                                    TYPE_INT_BOOLEAN == aDataType -> aData != 0
                                    else -> asString()?.equals("true", ignoreCase = true) == true
                                }

                                when (elemName) {
                                    "manifest" -> when {
                                        aName == "package" -> packageName = asString()
                                        aName == "split" -> splitName = asString()
                                        aName == "versionCode" || aResId == ATTR_VERSION_CODE -> versionCodeLow = asInt()
                                        aName == "versionCodeMajor" || aResId == ATTR_VERSION_CODE_MAJOR -> versionCodeMajor = asInt()
                                        aName == "versionName" || aResId == ATTR_VERSION_NAME -> versionName = asString()
                                        aName == "configForSplit" || aResId == ATTR_CONFIG_FOR_SPLIT -> configForSplit = asString()
                                        aName == "isFeatureSplit" || aResId == ATTR_IS_FEATURE_SPLIT -> isFeatureSplit = asBool()
                                        aName == "requiredSplitTypes" || aResId == ATTR_REQUIRED_SPLIT_TYPES -> requiredSplitTypes = asString()
                                        aName == "splitTypes" || aResId == ATTR_SPLIT_TYPES -> splitTypes = asString()
                                    }
                                    "uses-sdk" -> when {
                                        aName == "minSdkVersion" || aResId == ATTR_MIN_SDK -> minSdk = asInt()
                                        aName == "targetSdkVersion" || aResId == ATTR_TARGET_SDK -> targetSdk = asInt()
                                    }
                                    "application" -> when {
                                        aName == "debuggable" || aResId == ATTR_DEBUGGABLE -> isDebuggable = asBool()
                                        aName == "icon" || aResId == ATTR_ICON -> {
                                            if (aDataType == TYPE_REFERENCE && aData != 0) iconResId = aData
                                            else asString()?.takeIf { it.isNotBlank() }?.let { iconPath = it }
                                        }
                                        aName == "roundIcon" || aResId == ATTR_ROUND_ICON -> {
                                            if (aDataType == TYPE_REFERENCE && aData != 0) roundIconResId = aData
                                            else asString()?.takeIf { it.isNotBlank() }?.let { roundIconPath = it }
                                        }
                                        (aName == "logo" || aResId == ATTR_LOGO) && iconResId == 0 && iconPath == null -> {
                                            if (aDataType == TYPE_REFERENCE && aData != 0) iconResId = aData
                                            else asString()?.takeIf { it.isNotBlank() }?.let { iconPath = it }
                                        }
                                        aName == "label" || aResId == ATTR_LABEL -> {
                                            if (aDataType != TYPE_REFERENCE) {
                                                asString()?.takeIf { it.isNotBlank() }?.let { appLabelLiteral = it }
                                            }
                                        }
                                    }
                                    "uses-split" -> if (aName == "name" || aResId == ATTR_NAME) {
                                        asString()?.takeIf { it.isNotBlank() }?.let { usesSplits.add(it) }
                                    }
                                    "uses-permission" -> if (aName == "name" || aResId == ATTR_NAME) {
                                        asString()?.takeIf { it.isNotBlank() }?.let { usesPermissions.add(it) }
                                    }
                                }
                            }
                        }
                    }
                }
                RES_XML_END_ELEMENT_TYPE -> {
                    depth = (depth - 1).coerceAtLeast(0)
                }
            }
            offset = chunkEnd
        }

        val combinedVersion = versionCodeLow?.let { low ->
            val high = versionCodeMajor ?: 0
            (high.toLong() shl 32) or (low.toLong() and 0xFFFFFFFFL)
        }

        if (packageName == null && versionCodeLow == null && splitName == null && minSdk == null) {
            return null
        }

        return ParsedManifestSummary(
            packageName = packageName,
            versionCode = combinedVersion,
            versionName = versionName,
            splitName = splitName?.takeIf { it.isNotBlank() },
            configForSplit = configForSplit?.takeIf { it.isNotBlank() },
            isFeatureSplit = isFeatureSplit,
            minSdkVersion = minSdk,
            targetSdkVersion = targetSdk,
            requiredSplitTypes = requiredSplitTypes?.takeIf { it.isNotBlank() },
            splitTypes = splitTypes?.takeIf { it.isNotBlank() },
            isDebuggable = isDebuggable,
            usesSplits = usesSplits.toList(),
            usesPermissions = usesPermissions.toList(),
            iconResId = iconResId,
            roundIconResId = roundIconResId,
            iconPath = iconPath,
            roundIconPath = roundIconPath,
            appLabelLiteral = appLabelLiteral
        )
    }

    private fun parseStringPool(
        bb: ByteBuffer,
        data: ByteArray,
        offset: Int,
        headerSize: Int,
        chunkEnd: Int
    ): List<String> {
        if (headerSize < 28 || offset + 28 > chunkEnd) return emptyList()
        val stringCount = bb.getInt(offset + 8)
        val flags = bb.getInt(offset + 16)
        val stringsStart = bb.getInt(offset + 20)
        if (stringCount !in 0..MAX_STRINGS || stringsStart < headerSize) return emptyList()

        val offsetsBase = offset + headerSize
        val poolBase = offset + stringsStart
        if (offsetsBase.toLong() + stringCount.toLong() * 4L > chunkEnd || poolBase > chunkEnd) {
            return emptyList()
        }
        val isUtf8 = (flags and FLAG_UTF8) != 0
        val out = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val rel = bb.getInt(offsetsBase + i * 4)
            if (rel < 0) {
                out.add("")
                continue
            }
            val pos = poolBase + rel
            if (pos >= chunkEnd) {
                out.add("")
                continue
            }
            val str = if (isUtf8) readUtf8String(data, pos, chunkEnd) else readUtf16String(bb, data, pos, chunkEnd)
            out.add(str)
        }
        return out
    }

    private fun readUtf8String(data: ByteArray, start: Int, limit: Int): String {
        var p = start
        // Skip UTF-16 length (1 or 2 bytes)
        if (p >= limit) return ""
        if ((data[p].toInt() and 0x80) != 0) p += 2 else p += 1
        if (p >= limit) return ""
        // Read UTF-8 byte length (1 or 2 bytes)
        val byteLen = if ((data[p].toInt() and 0x80) != 0) {
            if (p + 1 >= limit) return ""
            val v = ((data[p].toInt() and 0x7F) shl 8) or (data[p + 1].toInt() and 0xFF)
            p += 2
            v
        } else {
            val v = data[p].toInt() and 0x7F
            p += 1
            v
        }
        val safeLen = byteLen.coerceIn(0, (limit - p).coerceAtLeast(0))
        return String(data, p, safeLen, Charsets.UTF_8)
    }

    private fun readUtf16String(bb: ByteBuffer, data: ByteArray, start: Int, limit: Int): String {
        if (start + 2 > limit) return ""
        var p = start
        val first = bb.getShort(p).toInt() and 0xFFFF
        val charLen = if ((first and 0x8000) != 0) {
            if (p + 4 > limit) return ""
            val low = bb.getShort(p + 2).toInt() and 0xFFFF
            p += 4
            ((first and 0x7FFF) shl 16) or low
        } else {
            p += 2
            first
        }
        val byteLen = (charLen.toLong() * 2L).coerceIn(0L, (limit - p).coerceAtLeast(0).toLong()).toInt()
        return String(data, p, byteLen, Charsets.UTF_16LE)
    }
}
