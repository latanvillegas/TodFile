package com.example.core.fs

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Shared pure-JVM bounded ZIP entry reader and path normalizer used across
 * [DocumentCoverExtractor], [EpubParser], and [com.example.data.PackageInspectorRepository]
 * to eliminate duplicated bounded-stream and relative-path sanitization code.
 */
object BoundedZipIo {

    const val DEFAULT_MAX_ZIP_SCAN = 4096

    @JvmStatic
    fun normalizeInternalPath(raw: String?): String {
        if (raw.isNullOrEmpty() || raw.indexOf('\u0000') >= 0) return ""
        val parts = raw.replace('\\', '/').split('/')
        val stack = ArrayDeque<String>()
        for (p in parts) {
            if (p.isEmpty() || p == ".") continue
            if (p == "..") {
                if (stack.isEmpty()) return ""
                stack.removeLast()
            } else {
                stack.addLast(p)
            }
        }
        return stack.joinToString("/")
    }

    @JvmStatic
    fun resolveRelativePath(basePathOrPrefix: String, relativeHref: String?, isBaseDirectoryPrefix: Boolean = false): String {
        if (relativeHref.isNullOrBlank()) return ""
        val cleanHref = relativeHref.substringBefore('#').substringBefore('?').trim()
        if (cleanHref.isEmpty()) return ""
        if (cleanHref.startsWith("/")) {
            return normalizeInternalPath(cleanHref.removePrefix("/"))
        }
        val baseDir = if (isBaseDirectoryPrefix) {
            basePathOrPrefix
        } else {
            val idx = basePathOrPrefix.lastIndexOf('/')
            if (idx >= 0) basePathOrPrefix.substring(0, idx + 1) else ""
        }
        return normalizeInternalPath(baseDir + cleanHref)
    }

    @JvmStatic
    @JvmOverloads
    fun findEntryCaseInsensitive(
        zip: ZipFile,
        rawPath: String?,
        maxScanEntries: Int = DEFAULT_MAX_ZIP_SCAN
    ): ZipEntry? {
        val norm = normalizeInternalPath(rawPath)
        if (norm.isEmpty()) return null
        zip.getEntry(norm)?.let { return it }
        val entries = zip.entries()
        var count = 0
        while (entries.hasMoreElements() && count++ < maxScanEntries) {
            val e = entries.nextElement()
            if (!e.isDirectory && normalizeInternalPath(e.name).equals(norm, ignoreCase = true)) {
                return e
            }
        }
        return null
    }

    @JvmStatic
    @Throws(IOException::class)
    fun readStreamBounded(stream: InputStream, maxBytes: Int): ByteArray? {
        if (maxBytes <= 0) return null
        val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val r = stream.read(buf)
            if (r <= 0) break
            total += r
            if (total > maxBytes) return null
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    fun readEntryBytes(
        zip: ZipFile,
        path: String?,
        maxBytes: Int,
        caseInsensitiveFallback: Boolean = true
    ): ByteArray? {
        val entry = if (caseInsensitiveFallback) {
            findEntryCaseInsensitive(zip, path)
        } else {
            val norm = normalizeInternalPath(path)
            if (norm.isEmpty()) null else zip.getEntry(norm)
        } ?: return null
        if (entry.isDirectory) return null
        if (entry.size > maxBytes) return null
        return zip.getInputStream(entry).use { readStreamBounded(it, maxBytes) }
    }

    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    fun readEntryText(
        zip: ZipFile,
        path: String?,
        maxBytes: Int,
        charset: Charset = StandardCharsets.UTF_8,
        caseInsensitiveFallback: Boolean = true
    ): String? {
        val bytes = readEntryBytes(zip, path, maxBytes, caseInsensitiveFallback) ?: return null
        return String(bytes, charset)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun readEntryPrefixUtf8(zip: ZipFile, path: String?, maxPrefixBytes: Int): String? {
        if (maxPrefixBytes <= 0) return null
        val entry = findEntryCaseInsensitive(zip, path) ?: return null
        if (entry.isDirectory) return null
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream(minOf(maxPrefixBytes, 16 * 1024))
            val buf = ByteArray(4096)
            var remaining = maxPrefixBytes
            while (remaining > 0) {
                val r = input.read(buf, 0, minOf(buf.size, remaining))
                if (r <= 0) break
                out.write(buf, 0, r)
                remaining -= r
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }
    }

    @JvmStatic
    fun extensionLower(nameOrPath: String?): String {
        if (nameOrPath.isNullOrEmpty()) return ""
        val slash = maxOf(nameOrPath.lastIndexOf('/'), nameOrPath.lastIndexOf('\\'))
        val base = if (slash >= 0) nameOrPath.substring(slash + 1) else nameOrPath
        val dot = base.lastIndexOf('.')
        return if (dot in 1 until base.length - 1) {
            base.substring(dot + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }
    }
}
