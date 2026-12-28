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
import com.example.core.fs.TrashIndexIntegrity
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
 * write-ahead revisioned SHA-256 index persistence, and reconciliation between index.json
 * and index.json.lastgood so interruptions or corruption never silently destroy user data.
 */
class TrashRepository(context: Context) {

    private val trashRoot = File(context.filesDir, "todfiles_trash")
    private val itemsDir = File(trashRoot, "items")
    private val indexFile = File(trashRoot, "index.json")
    private val indexBackupFile = File(trashRoot, "index.json.lastgood")
    private val indexMutex = Mutex()
    private var lastKnownRevision: Long = 0L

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

    /**
     * Copies SAF documents into TodFiles' private local Recycle Bin (`filesDir/todfiles_trash/items`),
     * verifies byte counts, commits the Trash index write-ahead, and only then deletes the source
     * SAF document. Restoring a SAF-trashed file restores it to [fallbackRestoreDir] (e.g. Downloads).
     */
    suspend fun moveSafDocumentsToTrash(
        safRepo: SafOperationsRepository,
        docs: List<SafDocumentEntry>,
        fallbackRestoreDir: File
    ): Result<Int> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                val stageDir = File(trashRoot, "saf_stage").apply { mkdirs() }
                val entries = readIndex(strictForMutation = true).toMutableList()
                var moved = 0
                for (doc in docs) {
                    coroutineContext.ensureActive()
                    if (doc.isDirectory || !doc.canRead || !doc.canDelete) continue
                    val copied = safRepo.copySafToFs(doc.uri, stageDir, doc.name).getOrThrow()
                    try {
                        val actualSize = copied.length()
                        if (!copied.exists() || (doc.sizeBytes > 0L && actualSize != doc.sizeBytes)) {
                            AtomicFileOps.deleteQuietly(copied)
                            throw FileOperationException(FileOpError.IoFailure)
                        }
                        val id = UUID.randomUUID().toString()
                        val safeBase = doc.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                        val storedName = "${id}_$safeBase"
                        val dest = SafePathGuard.resolveSafeChild(itemsDir, storedName).getOrThrow()
                        AtomicFileOps.replaceAtomically(copied, dest)

                        val restoreTarget = File(fallbackRestoreDir, ExternalUriResolver.sanitizeDisplayName(doc.name, doc.mimeType))
                        val newEntry = TrashEntry(
                            id = id,
                            originalPath = restoreTarget.absolutePath,
                            name = doc.name,
                            isDirectory = false,
                            size = actualSize,
                            deletedAt = System.currentTimeMillis(),
                            storedName = dest.name,
                            kind = FileTypeClassifier.classify(doc.name, false)
                        )
                        entries.add(newEntry)
                        writeIndex(entries)

                        val deleted = safRepo.deleteDocument(doc.uri).getOrDefault(false)
                        if (!deleted) {
                            // Source could not be removed; roll back Trash copy so we don't duplicate silently
                            entries.removeAll { it.id == id }
                            writeIndex(entries)
                            AtomicFileOps.deleteQuietly(dest)
                            throw FileOperationException(FileOpError.DeleteFailed)
                        }
                        moved++
                    } finally {
                        AtomicFileOps.deleteQuietly(copied)
                    }
                }
                if (docs.isNotEmpty() && moved == 0) {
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

    /**
     * Resolves the internal stored path strictly for in-app thumbnail/cover rendering
     * (never exposed via FileProvider).
     */
    fun resolvePreviewPath(entry: TrashEntry): String? {
        val stored = File(itemsDir, entry.storedName)
        if (!SafePathGuard.isWithinBase(itemsDir, stored) || !stored.exists()) return null
        return stored.absolutePath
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

    suspend fun restoreMany(entriesToRestore: List<TrashEntry>): Result<Int> = withContext(Dispatchers.IO) {
        if (entriesToRestore.isEmpty()) return@withContext Result.success(0)
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                var working = readIndex(strictForMutation = true)
                var restoredCount = 0
                for (entry in entriesToRestore) {
                    coroutineContext.ensureActive()
                    val stored = File(itemsDir, entry.storedName)
                    if (!stored.exists() || !SafePathGuard.isWithinBase(itemsDir, stored)) continue
                    val original = File(entry.originalPath)
                    if (SafePathGuard.isRestrictedAndroidPath(original.path)) continue
                    val parent = original.parentFile ?: continue
                    if (!parent.exists() && !parent.mkdirs()) continue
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
                    if (moveResult == VerifiedMoveResult.FastRenamed ||
                        moveResult == VerifiedMoveResult.CopiedVerifiedAndDeleted
                    ) {
                        working = working.filterNot { it.id == entry.id }
                        writeIndex(working)
                        restoredCount++
                    }
                }
                if (restoredCount == 0) throw FileOperationException(FileOpError.TrashItemMissing)
                restoredCount
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    suspend fun deletePermanentlyMany(entriesToDelete: List<TrashEntry>): Result<Int> = withContext(Dispatchers.IO) {
        if (entriesToDelete.isEmpty()) return@withContext Result.success(0)
        indexMutex.withLock {
            runCatching {
                ensureDirs()
                val targetIds = entriesToDelete.mapTo(HashSet()) { it.id }
                val currentEntries = readIndex(strictForMutation = true)
                val deletedIds = HashSet<String>()
                for (entry in currentEntries) {
                    if (entry.id !in targetIds) continue
                    coroutineContext.ensureActive()
                    val stored = File(itemsDir, entry.storedName)
                    if (!SafePathGuard.isWithinBase(itemsDir, stored)) continue
                    if (!stored.exists() || AtomicFileOps.deleteTreeSafely(stored)) {
                        deletedIds.add(entry.id)
                    }
                }
                if (deletedIds.isNotEmpty()) {
                    writeIndex(currentEntries.filterNot { it.id in deletedIds })
                }
                deletedIds.size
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
        val primaryExists = indexFile.exists()
        val backupExists = indexBackupFile.exists()
        val primaryRaw = if (primaryExists) runCatching { indexFile.readText(Charsets.UTF_8) }.getOrNull() else null
        val backupRaw = if (backupExists) runCatching { indexBackupFile.readText(Charsets.UTF_8) }.getOrNull() else null

        val selection = TrashIndexIntegrity.selectBest(
            primaryRaw = primaryRaw,
            backupRaw = backupRaw,
            primaryExists = primaryExists,
            backupExists = backupExists
        )

        if (selection.primaryCorrupt && primaryExists) {
            preserveCorruptCopy(indexFile)
        }
        if (selection.backupCorrupt && backupExists) {
            preserveCorruptCopy(indexBackupFile)
        }

        val chosen = selection.snapshot
        if (chosen == null) {
            if (strictForMutation && (selection.primaryCorrupt || selection.backupCorrupt)) {
                throw FileOperationException(FileOpError.IoFailure)
            }
            return emptyList()
        }

        val parsed = parseEntriesJson(chosen.payloadJson)
        if (parsed == null) {
            // Structural JSON parse failure despite valid envelope/legacy brackets: fail safely on mutations.
            val failingFile = if (selection.source == TrashIndexIntegrity.SelectedSource.PRIMARY) indexFile else indexBackupFile
            preserveCorruptCopy(failingFile)
            val fallback = if (selection.source == TrashIndexIntegrity.SelectedSource.PRIMARY) {
                TrashIndexIntegrity.decode(backupRaw)?.let { snap ->
                    parseEntriesJson(snap.payloadJson)?.also {
                        lastKnownRevision = maxOf(lastKnownRevision, snap.revision)
                        runCatching { writeIndexBytes(indexFile, backupRaw!!.toByteArray(Charsets.UTF_8)) }
                    }
                }
            } else {
                TrashIndexIntegrity.decode(primaryRaw)?.let { snap ->
                    parseEntriesJson(snap.payloadJson)?.also {
                        lastKnownRevision = maxOf(lastKnownRevision, snap.revision)
                        runCatching { writeIndexBytes(indexBackupFile, primaryRaw!!.toByteArray(Charsets.UTF_8)) }
                    }
                }
            }
            if (fallback != null) return fallback
            if (strictForMutation) throw FileOperationException(FileOpError.IoFailure)
            return emptyList()
        }

        lastKnownRevision = maxOf(lastKnownRevision, chosen.revision)
        val rawToSync = if (chosen.isLegacy) {
            null
        } else {
            TrashIndexIntegrity.encode(chosen.revision, chosen.payloadJson).toByteArray(Charsets.UTF_8)
        }
        if (rawToSync != null) {
            if (selection.shouldRepairPrimary) {
                runCatching { writeIndexBytes(indexFile, rawToSync) }
            }
            if (selection.shouldRepairBackup) {
                runCatching { writeIndexBytes(indexBackupFile, rawToSync) }
            }
        }
        return parsed
    }

    private fun preserveCorruptCopy(file: File) {
        val corruptCopy = File(trashRoot, "${file.name}.corrupt.${System.currentTimeMillis()}")
        runCatching { file.renameTo(corruptCopy) }
    }

    private fun parseEntriesJson(jsonArrayText: String): List<TrashEntry>? = runCatching {
        val arr = JSONArray(jsonArrayText)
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
        val nextRevision = lastKnownRevision + 1L
        val envelopeBytes = TrashIndexIntegrity.encode(nextRevision, arr.toString())
            .toByteArray(Charsets.UTF_8)
        // Write primary first (durable fsync + atomic swap), then mirror identical envelope to lastgood.
        // If interrupted between writes, readIndex() picks the higher valid revision and repairs lastgood.
        writeIndexBytes(indexFile, envelopeBytes)
        lastKnownRevision = nextRevision
        runCatching { writeIndexBytes(indexBackupFile, envelopeBytes) }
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
