package com.example.data

import android.content.Context
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafePathGuard
import com.example.core.fs.TrashEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Private Recycle Bin stored inside filesDir/todfiles_trash (NEVER exposed via FileProvider).
 */
class TrashRepository(context: Context) {

    private val trashRoot = File(context.filesDir, "todfiles_trash")
    private val itemsDir = File(trashRoot, "items")
    private val indexFile = File(trashRoot, "index.json")
    private val indexMutex = Mutex()

    private fun ensureDirs() {
        if (!itemsDir.exists()) itemsDir.mkdirs()
        AtomicFileOps.recoverOrphanedArtifacts(trashRoot)
        AtomicFileOps.recoverOrphanedArtifacts(itemsDir)
    }

    suspend fun listEntries(): List<TrashEntry> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            ensureDirs()
            readIndex().filter { File(itemsDir, it.storedName).exists() }
                .sortedByDescending { it.deletedAt }
        }
    }

    suspend fun moveToTrash(files: List<File>): Result<Int> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
        runCatching {
            ensureDirs()
            val entries = readIndex().toMutableList()
            var moved = 0
            for (src in files) {
                coroutineContext.ensureActive()
                if (!src.exists()) continue
                if (SafePathGuard.isRestrictedAndroidPath(src.path)) {
                    throw FileOperationException(FileOpError.RestrictedPath)
                }
                val id = UUID.randomUUID().toString()
                val storedName = "${id}_${src.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"
                val dest = File(itemsDir, storedName)
                val size = AtomicFileOps.computeRequiredBytes(src)
                val movedOk = moveAtomically(src, dest, size) { coroutineContext.ensureActive() }
                if (movedOk) {
                    entries.add(
                        TrashEntry(
                            id = id,
                            originalPath = src.absolutePath,
                            name = src.name,
                            isDirectory = dest.isDirectory,
                            size = size,
                            deletedAt = System.currentTimeMillis(),
                            storedName = storedName,
                            kind = FileTypeClassifier.classify(src.name, dest.isDirectory)
                        )
                    )
                    moved++
                    writeIndex(entries)
                }
            }
            if (files.isNotEmpty() && moved == 0) {
                throw FileOperationException(FileOpError.DeleteFailed)
            }
            moved
        }
        }
    }

    suspend fun restore(entry: TrashEntry): Result<File> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
        runCatching {
            ensureDirs()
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
            val size = AtomicFileOps.computeRequiredBytes(stored)
            val ok = moveAtomically(stored, target, size) { coroutineContext.ensureActive() }
            if (!ok) throw FileOperationException(FileOpError.IoFailure)
            val updated = readIndex().filterNot { it.id == entry.id }
            writeIndex(updated)
            target
        }
        }
    }

    suspend fun deletePermanently(entry: TrashEntry): Result<Unit> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
        runCatching {
            val stored = File(itemsDir, entry.storedName)
            if (!SafePathGuard.isWithinBase(itemsDir, stored)) {
                throw FileOperationException(FileOpError.RestrictedPath)
            }
            if (stored.exists()) {
                val ok = if (stored.isDirectory && !SafePathGuard.isSymlink(stored)) stored.deleteRecursively() else stored.delete()
                if (!ok) throw FileOperationException(FileOpError.DeleteFailed)
            }
            val updated = readIndex().filterNot { it.id == entry.id }
            writeIndex(updated)
        }
        }
    }

    suspend fun emptyTrash(): Result<Unit> = withContext(Dispatchers.IO) {
        indexMutex.withLock {
        runCatching {
            if (itemsDir.exists()) itemsDir.deleteRecursively()
            if (!itemsDir.exists() && !itemsDir.mkdirs()) {
                throw FileOperationException(FileOpError.IoFailure)
            }
            writeIndex(emptyList())
        }
        }
    }

    private fun moveAtomically(src: File, dest: File, size: Long, checkActive: () -> Unit): Boolean {
        if (AtomicFileOps.isSameVolume(src, dest) && !dest.exists() && src.renameTo(dest)) return true
        AtomicFileOps.checkFreeSpace(dest.parentFile ?: dest, size)
        try {
            copyRecursiveChecked(src, dest, mutableSetOf(), checkActive)
            if (!AtomicFileOps.verifyCopiedTree(src, dest)) {
                AtomicFileOps.deleteQuietly(dest)
                throw FileOperationException(FileOpError.IoFailure)
            }
            val removed = if (src.isDirectory && !SafePathGuard.isSymlink(src)) {
                src.deleteRecursively()
            } else {
                src.delete()
            }
            return removed
        } catch (t: Throwable) {
            // Preserve original source if moving to/from Trash failed mid-copy.
            AtomicFileOps.deleteQuietly(dest)
            throw t
        }
    }

    private fun copyRecursiveChecked(
        src: File,
        dest: File,
        visited: MutableSet<String>,
        checkActive: () -> Unit
    ) {
        checkActive()
        if (src.isDirectory) {
            if (SafePathGuard.isSymlink(src)) return
            val canonical = runCatching { src.canonicalPath }.getOrNull() ?: return
            if (!visited.add(canonical)) return
            if (!dest.exists() && !dest.mkdirs()) {
                throw FileOperationException(FileOpError.DirectoryNotAccessible)
            }
            src.listFiles().orEmpty().forEach { child ->
                copyRecursiveChecked(child, File(dest, child.name), visited, checkActive)
            }
        } else {
            dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val temp = File(dest.parentFile, "${dest.name}.todfiles.tmp")
            val buffer = ByteArray(16 * 1024)
            try {
                BufferedInputStream(FileInputStream(src), buffer.size).use { input ->
                    BufferedOutputStream(FileOutputStream(temp), buffer.size).use { output ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            checkActive()
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                AtomicFileOps.replaceAtomically(temp, dest)
            } catch (t: Throwable) {
                AtomicFileOps.deleteQuietly(temp)
                throw t
            }
        }
    }

    private fun readIndex(): List<TrashEntry> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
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
        }.getOrDefault(emptyList())
    }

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
        val tmp = AtomicFileOps.tempFileFor(indexFile)
        try {
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            AtomicFileOps.replaceAtomically(tmp, indexFile)
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }
}
