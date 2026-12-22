package com.example.data

import android.content.Context
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.SafePathGuard
import java.io.File
import java.util.UUID

/**
 * Consolidated manager for app-private temporary files (archive previews, external URI staging,
 * and shared exports). Never touches user originals, never deletes active files, and runs strictly
 * on demand with zero background services, WorkManager, AlarmManager, or WakeLocks.
 */
object TempFileManager {
    const val DIR_ARCHIVE_PREVIEW = "archive_preview"
    const val DIR_EXTERNAL_IN = "external_in"
    const val DIR_SHARED = "shared"

    private const val MAX_AGE_MS = 24L * 3600L * 1000L
    private const val MIN_BUDGET_BYTES = 64L * 1024L * 1024L
    private const val MAX_BUDGET_BYTES = 1024L * 1024L * 1024L
    private const val RESERVE_HEADROOM_BYTES = 128L * 1024L * 1024L
    private const val BUDGET_FRACTION = 0.15

    private val managedSubdirs = listOf(DIR_ARCHIVE_PREVIEW, DIR_EXTERNAL_IN, DIR_SHARED)

    data class CacheBreakdown(
        val activeBytes: Long,
        val sharedBytes: Long,
        val recoverableBytes: Long,
        val orphanBytes: Long
    ) {
        val totalBytes: Long get() = activeBytes + sharedBytes + recoverableBytes + orphanBytes
    }

    /**
     * Computes an adaptive temp cache budget from usable storage while preserving reserve headroom.
     */
    fun computeAdaptiveBudgetBytes(context: Context): Long {
        val usable = runCatching { context.cacheDir.usableSpace }.getOrDefault(0L)
        if (usable <= RESERVE_HEADROOM_BYTES) return MIN_BUDGET_BYTES
        val availableAboveReserve = (usable - RESERVE_HEADROOM_BYTES).coerceAtLeast(0L)
        return (availableAboveReserve * BUDGET_FRACTION).toLong().coerceIn(MIN_BUDGET_BYTES, MAX_BUDGET_BYTES)
    }

    fun dirFor(context: Context, subdirName: String): File {
        val dir = File(context.cacheDir, subdirName)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Allocates a unique sanitized temporary file inside the specified private cache bucket.
     */
    fun allocateTempFile(context: Context, subdirName: String, originalName: String): File {
        val bucket = dirFor(context, subdirName)
        val cleanBase = originalName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001F/:*?\"<>|]"), "_")
            .trim()
            .takeIf { it.isNotEmpty() && SafePathGuard.isValidEntryName(it) }
            ?: "temp_${UUID.randomUUID().toString().take(8)}.bin"
        val uniqueName = "${UUID.randomUUID().toString().take(8)}_$cleanBase"
        return SafePathGuard.resolveSafeChild(bucket, uniqueName)
            .getOrElse { File(bucket, "${UUID.randomUUID()}.bin") }
    }

    /**
     * Deletes a specific managed temp file only if it lives inside app cacheDir and is inactive.
     */
    fun releaseTempFile(context: Context, file: File?) {
        if (file == null) return
        val cacheBase = runCatching { context.cacheDir.canonicalPath }.getOrNull() ?: return
        val targetCanon = runCatching { file.canonicalPath }.getOrNull() ?: return
        if (!targetCanon.startsWith(cacheBase + File.separator)) return
        if (ActiveFileTracker.isActive(file)) return
        AtomicFileOps.deleteQuietly(file)
    }

    /**
     * Classifies managed private cache files into active, shared, recoverable, and orphaned bytes.
     */
    fun inspectBreakdown(context: Context, maxAgeMs: Long = MAX_AGE_MS): CacheBreakdown {
        val now = System.currentTimeMillis()
        var active = 0L
        var shared = 0L
        var recoverable = 0L
        var orphan = 0L
        managedSubdirs.forEach { name ->
            val dir = File(context.cacheDir, name)
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.listFiles().orEmpty().forEach { f ->
                if (!f.isFile) return@forEach
                val len = f.length().coerceAtLeast(0L)
                val isAtomicOrphan = f.name.endsWith(".tmp") || f.name.endsWith(".bak")
                when {
                    ActiveFileTracker.isActive(f) -> active += len
                    isAtomicOrphan -> orphan += len
                    name == DIR_SHARED && (now - f.lastModified() < maxAgeMs) -> shared += len
                    now - f.lastModified() >= maxAgeMs -> orphan += len
                    else -> recoverable += len
                }
            }
        }
        return CacheBreakdown(active, shared, recoverable, orphan)
    }

    /**
     * Returns total disk usage of managed private temporary directories.
     */
    fun totalTempBytes(context: Context): Long = inspectBreakdown(context).totalBytes

    /**
     * Bounded on-demand cleanup of stale/orphaned files across managed private temp dirs.
     * Respects ActiveFileTracker and trims oldest inactive files if total exceeds adaptive budget.
     */
    fun cleanupOrphans(context: Context, maxAgeMs: Long = MAX_AGE_MS, forceAll: Boolean = false) {
        val now = System.currentTimeMillis()
        val budget = computeAdaptiveBudgetBytes(context)
        val remaining = mutableListOf<File>()
        managedSubdirs.forEach { name ->
            val dir = File(context.cacheDir, name)
            if (!dir.exists() || !dir.isDirectory) return@forEach
            runCatching { AtomicFileOps.recoverOrphanedArtifacts(dir) }
            dir.listFiles().orEmpty().forEach { f ->
                if (!f.isFile || ActiveFileTracker.isActive(f)) return@forEach
                val isAtomicOrphan = f.name.endsWith(".tmp")
                if (forceAll || isAtomicOrphan || (maxAgeMs > 0L && now - f.lastModified() >= maxAgeMs)) {
                    AtomicFileOps.deleteQuietly(f)
                } else {
                    remaining.add(f)
                }
            }
        }
        if (!forceAll) {
            var total = remaining.sumOf { it.length().coerceAtLeast(0L) }
            if (total > budget) {
                remaining.sortedWith(
                    compareBy<File> { it.parentFile?.name == DIR_SHARED }
                        .thenBy { it.lastModified() }
                ).forEach { f ->
                    if (total <= budget) return@forEach
                    val len = f.length().coerceAtLeast(0L)
                    if (!ActiveFileTracker.isActive(f)) {
                        AtomicFileOps.deleteQuietly(f)
                        total -= len
                    }
                }
            }
        }
    }

    fun clearAllManagedTemp(context: Context) {
        cleanupOrphans(context, maxAgeMs = 0L, forceAll = true)
    }

    /**
     * Deletes only stale/orphaned temp files and leftover .tmp/.bak artifacts,
     * preserving active files and recent shared exports.
     */
    fun clearOrphansOnly(context: Context, maxAgeMs: Long = MAX_AGE_MS) {
        val now = System.currentTimeMillis()
        managedSubdirs.forEach { name ->
            val dir = File(context.cacheDir, name)
            if (!dir.exists() || !dir.isDirectory) return@forEach
            runCatching { AtomicFileOps.recoverOrphanedArtifacts(dir) }
            dir.listFiles().orEmpty().forEach { f ->
                if (!f.isFile || ActiveFileTracker.isActive(f)) return@forEach
                val isAtomicOrphan = f.name.endsWith(".tmp") || f.name.endsWith(".bak")
                if (isAtomicOrphan || (maxAgeMs > 0L && now - f.lastModified() >= maxAgeMs)) {
                    AtomicFileOps.deleteQuietly(f)
                }
            }
        }
    }

    /**
     * Deletes inactive recoverable temporary preview/staging files while preserving
     * active files (ActiveFileTracker) and recent shared exports.
     */
    fun clearRecoverableOnly(context: Context, maxAgeMs: Long = MAX_AGE_MS) {
        val now = System.currentTimeMillis()
        managedSubdirs.forEach { name ->
            if (name == DIR_SHARED) return@forEach
            val dir = File(context.cacheDir, name)
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.listFiles().orEmpty().forEach { f ->
                if (!f.isFile || ActiveFileTracker.isActive(f)) return@forEach
                if (now - f.lastModified() < maxAgeMs) {
                    AtomicFileOps.deleteQuietly(f)
                }
            }
        }
    }

    fun isInsideArchivePreview(context: Context, path: String): Boolean {
        val previewBase = runCatching { File(context.cacheDir, DIR_ARCHIVE_PREVIEW).canonicalPath }.getOrNull()
            ?: return false
        val targetCanon = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
        return targetCanon.startsWith(previewBase + File.separator)
    }
}
