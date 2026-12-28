package com.example.data

import com.example.core.fs.TemporaryFileKind
import com.example.core.fs.temporaryFileKind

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
                when (temporaryFileKind(ActiveFileTracker.isActive(f), name == DIR_SHARED,
                    f.name, now - f.lastModified(), maxAgeMs)) {
                    TemporaryFileKind.ACTIVE -> active += len
                    TemporaryFileKind.ORPHAN -> orphan += len
                    TemporaryFileKind.SHARED -> shared += len
                    TemporaryFileKind.RECOVERABLE -> recoverable += len
                }
            }
        }
        return CacheBreakdown(active, shared, recoverable, orphan)
    }

    /**
     * Bounded on-demand cleanup of stale/orphaned files across managed private temp dirs.
     * Respects ActiveFileTracker and trims oldest inactive files if total exceeds adaptive budget.
     */
    fun cleanupOrphans(context: Context, maxAgeMs: Long = MAX_AGE_MS) {
        val now = System.currentTimeMillis()
        val budget = computeAdaptiveBudgetBytes(context)
        val remaining = mutableListOf<File>()
        managedSubdirs.forEach { name ->
            val dir = File(context.cacheDir, name)
            if (!dir.exists() || !dir.isDirectory) return@forEach
            if (name != DIR_SHARED) runCatching { AtomicFileOps.recoverOrphanedArtifacts(dir) }
            dir.listFiles().orEmpty().forEach { f ->
                if (!f.isFile || ActiveFileTracker.isActive(f)) return@forEach
                when (temporaryFileKind(false, name == DIR_SHARED, f.name, now - f.lastModified(), maxAgeMs)) {
                    TemporaryFileKind.ORPHAN -> AtomicFileOps.deleteQuietly(f)
                    TemporaryFileKind.RECOVERABLE -> remaining.add(f)
                    else -> Unit
                }
            }
        }
        if (remaining.isNotEmpty()) {
            var total = remaining.sumOf { it.length().coerceAtLeast(0L) }
            if (total > budget) {
                remaining.sortedBy { it.lastModified() }.forEach { f ->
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

    fun clearOrphansOnly(context: Context, maxAgeMs: Long = MAX_AGE_MS) =
        clearMatching(context, maxAgeMs, TemporaryFileKind.ORPHAN)

    fun clearRecoverableOnly(context: Context, maxAgeMs: Long = MAX_AGE_MS) =
        clearMatching(context, maxAgeMs, TemporaryFileKind.RECOVERABLE)

    private fun clearMatching(context: Context, maxAgeMs: Long, target: TemporaryFileKind) {
        val now = System.currentTimeMillis()
        var failed = false
        for (name in managedSubdirs) {
            val dir = File(context.cacheDir, name)
            if (!dir.isDirectory) continue
            if (name != DIR_SHARED && target == TemporaryFileKind.ORPHAN) {
                runCatching { AtomicFileOps.recoverOrphanedArtifacts(dir) }.onFailure { failed = true }
            }
            val files = dir.listFiles()
            if (files == null) {
                failed = true
                continue
            }
            for (file in files) {
                if (!file.isFile) continue
                val kind = temporaryFileKind(ActiveFileTracker.isActive(file), name == DIR_SHARED,
                    file.name, now - file.lastModified(), maxAgeMs)
                if (kind != target || ActiveFileTracker.isActive(file)) continue
                AtomicFileOps.deleteQuietly(file)
                if (file.exists()) failed = true
            }
        }
        if (failed) throw java.io.IOException("Temporary cleanup incomplete")
    }

    fun isInsideArchivePreview(context: Context, path: String): Boolean {
        val previewBase = runCatching { File(context.cacheDir, DIR_ARCHIVE_PREVIEW).canonicalPath }.getOrNull()
            ?: return false
        val targetCanon = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
        return targetCanon.startsWith(previewBase + File.separator)
    }
}
