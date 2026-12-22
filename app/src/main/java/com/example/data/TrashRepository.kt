package com.example.data

import android.content.Context
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafeMoveEngine
import com.example.core.fs.SafePathGuard
import com.example.core.fs.TrashEntry
import com.example.core.fs.VerifiedMoveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

/**
 * Private Recycle Bin stored inside filesDir/todfiles_trash (NEVER exposed via FileProvider).
 * Uses SafeMoveEngine for full streaming SHA-256 verification before deleting sources,
 * write-ahead index persistence, and last-good backup recovery so corrupted indexes or
 * partial source deletions never silently destroy user data.
 */
class TrashRepository(context: Context) {

    private val trashRoot = File(context.filesDir, "todfiles_trash")
    private val itemsDir = File(trashRoot, "items")
    private val indexFile = File(trashRoot, "index.json")
    private val indexBackupFile = File(trashRoot, "index.json.lastgood")
    private val indexMutex = Mutex()

    private fun ensureDirs() {
        if (!itemsDir.exists()) itemsDir.mkdirs()
        AtomicFileOps.recoverOrphanedArtifacts(trashRoot)
        AtomicFileOps.recoverOrphanedArtifacts(itemsDir)
    }

    suspend fun listEntries(): List<TrashEntry> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            ensureDirs()
            readIndex(strictForMutation = false)
                .filter { File(itemsDir, it.storedName).exists() }
                .sortedByDescending { it.deletedAt }
        }
    }

    suspend fun moveToTrash(files: List<File>): Result<Int> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                val entries = readIndex(strictForMutation = true).toMutableList()
                var moved = 0
                for (src in files) {
                    coroutineContext.ensureActive()
                    if (!src.exists()) continue
                    if (SafePathGuard.isRestrictedAndroidPath(src.path)) {
                        throw FileOperationException(FileOpError.RestrictedPath)
                    }
                    if (SafePathGuard.isSymlink(src)) {
                        throw FileOperationException(FileOpError.RestrictedPath)
                    }
                    val id = UUID.randomUUID().toString()
                    val storedName = "${id}_${src.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"
                    val dest = SafePathGuard.resolveSafeChild(itemsDir, storedName).getOrThrow()
                    val size = AtomicFileOps.computeRequiredBytes(src, failOnLimit = true)
                    val deletedAt = System.currentTimeMillis()
                    val srcName = src.name
                    val originalPath = src.absolutePath

                    // Write-ahead persistence: index the verified Trash copy BEFORE deleting source.
                    var entryPersisted = false
                    val moveResult = SafeMoveEngine.moveWithFullVerification(
                        src = src,
                        dest = dest,
                        size = size,
                        allowSameVolumeRename = true,
                        requireFreshDest = true,
                        checkActive = { coroutineContext.ensureActive() },
                        onVerifiedBeforeDeleteSource = { committedDest, isDir ->
                            entries.add(
                                TrashEntry(
                                    id = id,
                                    originalPath = originalPath,
                                    name = srcName,
                                    isDirectory = isDir,
                                    size = size,
                                    deletedAt = deletedAt,
                                    storedName = committedDest.name,
                                    kind = FileTypeClassifier.classify(srcName, isDir)
                                )
                            )
                            writeIndex(entries)
                            entryPersisted = true
                        }
                    )

                    when (moveResult) {
                        VerifiedMoveResult.FastRenamed,
                        VerifiedMoveResult.CopiedVerifiedAndDeleted -> {
                            moved++
                        }
                        is VerifiedMoveResult.CopiedVerifiedSourceDeleteFailed -> {
                            // Verified copy is safely preserved and indexed in Trash; report incomplete delete.
                            check(entryPersisted)
                            throw FileOperationException(FileOpError.DeleteFailed)
                        }
                    }
                }
                if (files.isNotEmpty() && moved == 0) {
                    throw FileOperationException(FileOpError.DeleteFailed)
                }
                moved
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    suspend fun restore(entry: TrashEntry): Result<File> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                val currentEntries = readIndex(strictForMutation = true)
                val stored = File(itemsDir, entry.storedName)
                if (!stored.exists()) throw FileOperationException(FileOpError.TrashItemMissing)
                if (!SafePathGuard.isWithinBase(itemsDir, stored)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                val original = File(entry.originalPath)
                if (SafePathGuard.isRestrictedAndroidPath(original.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                val parent = original.parentFile ?: throw FileOperationException(FileOpError.DirectoryNotAccessible)
                if (!parent.exists() && !parent.mkdirs()) {
                    throw FileOperationException(FileOpError.DirectoryNotAccessible)
                }
                val target = FileConflictResolver.uniqueSibling(original)
                val size = AtomicFileOps.computeRequiredBytes(stored, failOnLimit = true)

                val moveResult = SafeMoveEngine.moveWithFullVerification(
                    src = stored,
                    dest = target,
                    size = size,
                    allowSameVolumeRename = true,
                    requireFreshDest = true,
                    checkActive = { coroutineContext.ensureActive() }
                )

                when (moveResult) {
                    VerifiedMoveResult.FastRenamed,
                    VerifiedMoveResult.CopiedVerifiedAndDeleted -> {
                        val updated = currentEntries.filterNot { it.id == entry.id }
                        writeIndex(updated)
                        target
                    }
                    is VerifiedMoveResult.CopiedVerifiedSourceDeleteFailed -> {
                        // Preserve both the verified restored file and the Trash entry for safe follow-up.
                        throw FileOperationException(FileOpError.DeleteFailed)
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    suspend fun deletePermanently(entry: TrashEntry): Result<Unit> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                val currentEntries = readIndex(strictForMutation = true)
                val stored = File(itemsDir, entry.storedName)
                if (!SafePathGuard.isWithinBase(itemsDir, stored)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                if (stored.exists() && !AtomicFileOps.deleteTreeSafely(stored)) {
                    throw FileOperationException(FileOpError.DeleteFailed)
                }
                val updated = currentEntries.filterNot { it.id == entry.id }
                writeIndex(updated)
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    suspend fun emptyTrash(): Result<Unit> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                val currentEntries = readIndex(strictForMutation = true)
                val remainingEntries = mutableListOf<TrashEntry>()
                var anyFailed = false

                for (entry in currentEntries) {
                    coroutineContext.ensureActive()
                    val stored = File(itemsDir, entry.storedName)
                    if (!SafePathGuard.isWithinBase(itemsDir, stored)) {
                        remainingEntries.add(entry)
                        anyFailed = true
                        continue
                    }
                    if (!stored.exists() || AtomicFileOps.deleteTreeSafely(stored)) {
                        continue
                    }
                    remainingEntries.add(entry)
                    anyFailed = true
                }

                // Clean any unindexed leftover files in itemsDir only if every indexed item succeeded.
                if (!anyFailed && itemsDir.exists()) {
                    itemsDir.listFiles().orEmpty().forEach { extra ->
                        if (!AtomicFileOps.deleteTreeSafely(extra)) {
                            anyFailed = true
                        }
                    }
                }

                writeIndex(remainingEntries)
                if (anyFailed) {
                    throw FileOperationException(FileOpError.DeleteFailed)
                }
                if (!itemsDir.exists() && !itemsDir.mkdirs()) {
                    throw FileOperationException(FileOpError.IoFailure)
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    private fun readIndex(strictForMutation: Boolean): List<TrashEntry> {
        if (!indexFile.exists()) {
            if (indexBackupFile.exists()) {
                val recovered = parseIndexFile(indexBackupFile)
                if (recovered != null) {
                    runCatching { writeIndexBytes(indexFile, indexBackupFile.readBytes()) }
                    return recovered
                }
            }
            return emptyList()
        }
        val parsed = parseIndexFile(indexFile)
        if (parsed != null) return parsed

        // Preserve corrupted index for diagnostics rather than silently overwriting with [].
        val corruptCopy = File(trashRoot, "index.json.corrupt.${System.currentTimeMillis()}")
        runCatching { indexFile.renameTo(corruptCopy) }

        if (indexBackupFile.exists()) {
            val recovered = parseIndexFile(indexBackupFile)
            if (recovered != null) {
                runCatching { writeIndexBytes(indexFile, indexBackupFile.readBytes()) }
                return recovered
            }
        }
        if (strictForMutation) {
            throw FileOperationException(FileOpError.IoFailure)
        }
        return emptyList()
    }

    private fun parseIndexFile(file: File): List<TrashEntry>? = runCatching {
        val arr = JSONArray(file.readText(Charsets.UTF_8))
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val kind = runCatching { FileKind.valueOf(obj.getString("kind")) }
                    .getOrDefault(FileKind.UNKNOWN)
                add(
                    TrashEntry(
                        id = obj.getString("id"),
                        originalPath = obj.getString("originalPath"),
                        name = obj.getString("name"),
                        isDirectory = obj.getBoolean("isDirectory"),
                        size = obj.getLong("size"),
                        deletedAt = obj.getLong("deletedAt"),
                        storedName = obj.getString("storedName"),
                        kind = kind
                    )
                )
            }
        }
    }.getOrNull()

    private fun writeIndex(entries: List<TrashEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("originalPath", e.originalPath)
                    put("name", e.name)
                    put("isDirectory", e.isDirectory)
                    put("size", e.size)
                    put("deletedAt", e.deletedAt)
                    put("storedName", e.storedName)
                    put("kind", e.kind.name)
                }
            )
        }
        val bytes = arr.toString().toByteArray(Charsets.UTF_8)
        writeIndexBytes(indexFile, bytes)
        runCatching { writeIndexBytes(indexBackupFile, bytes) }
    }

    private fun writeIndexBytes(target: File, bytes: ByteArray) {
        val tmp = AtomicFileOps.tempFileFor(target, uniqueNonce = true)
        try {
            BufferedOutputStream(FileOutputStream(tmp)).use { out ->
                out.write(bytes)
                out.flush()
            }
            AtomicFileOps.syncFile(tmp)
            AtomicFileOps.replaceAtomically(tmp, target)
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }
}
