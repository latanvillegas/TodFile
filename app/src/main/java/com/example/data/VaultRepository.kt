package com.example.data

import android.content.Context
import android.os.Environment
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.FileConflictResolver
import com.example.core.fs.FileKind
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.SafePathGuard
import com.example.core.fs.VaultCorruptedException
import com.example.core.fs.VaultCryptoEngine
import com.example.core.fs.VaultWrongSecretException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class VaultEntry(
    val id: String,
    val originalName: String,
    val originalParentPath: String,
    val storedFileName: String,
    val plainSizeBytes: Long,
    val addedAtMs: Long,
    val kind: FileKind
)

data class VaultUiState(
    val isInitialized: Boolean = false,
    val isUnlocked: Boolean = false,
    val entries: List<VaultEntry> = emptyList(),
    val totalPlainBytes: Long = 0L,
    val errorDetail: String? = null
)

/**
 * Private Encrypted Vault stored strictly inside internal `filesDir/todfiles_vault`
 * (NEVER exposed via `FileProvider` or `TodFilesDocumentsProvider`).
 *
 * Security invariants:
 * - Every file on disk has an opaque UUID filename (`<uuid>.vlt`) encrypted via [VaultCryptoEngine]
 *   (`AES-256-GCM` chunked AEAD).
 * - Filenames, original paths, sizes, and timestamps are stored ONLY inside `vault_index.bin`,
 *   which is itself encrypted with `AES-256-GCM` + AAD.
 * - Master key lives only in RAM while unlocked and is zeroized (`fill(0)`) immediately on [lock].
 * - Temporary decrypted preview files live under `cacheDir/vault_preview` and are wiped on [lock].
 */
class VaultRepository(private val context: Context) {

    private val vaultRoot = File(context.filesDir, "todfiles_vault")
    private val blobsDir = File(vaultRoot, "blobs")
    private val authFile = File(vaultRoot, "vault_auth.bin")
    private val indexFile = File(vaultRoot, "vault_index.bin")
    private val indexBackupFile = File(vaultRoot, "vault_index.bin.bak")
    private val previewDir = File(context.cacheDir, "vault_preview")

    private val mutex = Mutex()
    private var unlockedMasterKey: ByteArray? = null

    private val _state = MutableStateFlow(
        VaultUiState(isInitialized = authFile.exists() && authFile.length() > 0L)
    )
    val state: StateFlow<VaultUiState> = _state.asStateFlow()

    fun refreshInitializedFlag() {
        val init = authFile.exists() && authFile.length() > 0L
        _state.value = _state.value.copy(isInitialized = init)
    }

    fun lock() {
        unlockedMasterKey?.fill(0)
        unlockedMasterKey = null
        wipePreviewTempFiles()
        _state.value = VaultUiState(
            isInitialized = authFile.exists() && authFile.length() > 0L,
            isUnlocked = false,
            entries = emptyList(),
            totalPlainBytes = 0L,
            errorDetail = null
        )
    }

    fun wipePreviewTempFiles() {
        runCatching {
            if (previewDir.exists()) {
                previewDir.listFiles()?.forEach { AtomicFileOps.deleteTreeSafely(it) }
            }
        }
    }

    suspend fun initializeVault(secret: CharArray): Result<Unit> = withContext(Dispatchers.IO) {
        val secretCopy = secret.copyOf()
        secret.fill('\u0000')
        try {
            mutex.withLock {
                runCatching {
                    require(secretCopy.size >= 4) { "PIN must have at least 4 characters" }
                    if (!blobsDir.exists() && !blobsDir.mkdirs()) {
                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                    }
                    val salt = VaultCryptoEngine.randomBytes(VaultCryptoEngine.SALT_BYTES)
                    val iterations = VaultCryptoEngine.DEFAULT_PBKDF2_ITERATIONS
                    val key = VaultCryptoEngine.deriveKeyBytes(secretCopy, salt, iterations)
                    val verifier = VaultCryptoEngine.encryptSmallBlob(
                        keyBytes = key,
                        plaintext = AUTH_MAGIC.toByteArray(Charsets.UTF_8),
                        aad = AUTH_AAD
                    )
                    writeAuthFileAtomic(salt, iterations, verifier)
                    writeEncryptedIndexAtomic(key, emptyList())

                    unlockedMasterKey?.fill(0)
                    unlockedMasterKey = key
                    _state.value = VaultUiState(
                        isInitialized = true,
                        isUnlocked = true,
                        entries = emptyList(),
                        totalPlainBytes = 0L
                    )
                }
            }
        } finally {
            secretCopy.fill('\u0000')
        }
    }

    suspend fun unlock(secret: CharArray): Result<List<VaultEntry>> = withContext(Dispatchers.IO) {
        val secretCopy = secret.copyOf()
        secret.fill('\u0000')
        try {
            mutex.withLock {
                runCatching {
                    if (!authFile.exists()) {
                        throw FileOperationException(FileOpError.NotFound)
                    }
                    val (salt, iterations, verifierBlob) = readAuthFile()
                    val candidateKey = VaultCryptoEngine.deriveKeyBytes(secretCopy, salt, iterations)
                    try {
                        val plainVerifier = VaultCryptoEngine.decryptSmallBlob(
                            keyBytes = candidateKey,
                            blob = verifierBlob,
                            aad = AUTH_AAD
                        )
                        if (String(plainVerifier, Charsets.UTF_8) != AUTH_MAGIC) {
                            candidateKey.fill(0)
                            throw VaultWrongSecretException()
                        }
                        val entries = readEncryptedIndex(candidateKey)
                            .filter { File(blobsDir, it.storedFileName).exists() }
                            .sortedByDescending { it.addedAtMs }

                        unlockedMasterKey?.fill(0)
                        unlockedMasterKey = candidateKey
                        _state.value = VaultUiState(
                            isInitialized = true,
                            isUnlocked = true,
                            entries = entries,
                            totalPlainBytes = entries.sumOf { it.plainSizeBytes.coerceAtLeast(0L) }
                        )
                        entries
                    } catch (t: Throwable) {
                        candidateKey.fill(0)
                        throw t
                    }
                }
            }
        } finally {
            secretCopy.fill('\u0000')
        }
    }

    suspend fun changeSecret(currentSecret: CharArray, newSecret: CharArray): Result<Unit> = withContext(Dispatchers.IO) {
        val curCopy = currentSecret.copyOf()
        val newCopy = newSecret.copyOf()
        currentSecret.fill('\u0000')
        newSecret.fill('\u0000')
        try {
            mutex.withLock {
                runCatching {
                    require(newCopy.size >= 4) { "New PIN must have at least 4 characters" }
                    val (oldSalt, oldIter, oldVerifier) = readAuthFile()
                    val oldKey = VaultCryptoEngine.deriveKeyBytes(curCopy, oldSalt, oldIter)
                    try {
                        val check = VaultCryptoEngine.decryptSmallBlob(oldKey, oldVerifier, AUTH_AAD)
                        if (String(check, Charsets.UTF_8) != AUTH_MAGIC) throw VaultWrongSecretException()
                        val entries = readEncryptedIndex(oldKey)

                        val newSalt = VaultCryptoEngine.randomBytes(VaultCryptoEngine.SALT_BYTES)
                        val newIter = VaultCryptoEngine.DEFAULT_PBKDF2_ITERATIONS
                        val newKey = VaultCryptoEngine.deriveKeyBytes(newCopy, newSalt, newIter)
                        try {
                            // Re-encrypt each blob atomically onto newKey before swapping auth + index
                            for (entry in entries) {
                                coroutineContext.ensureActive()
                                val blob = File(blobsDir, entry.storedFileName)
                                if (!blob.exists()) continue
                                val reEncryptedTmp = File(blobsDir, "${entry.storedFileName}.rekey.tmp")
                                val plainTmp = File(blobsDir, "${entry.storedFileName}.plain.tmp")
                                try {
                                    VaultCryptoEngine.decryptFileAtomic(oldKey, blob, plainTmp) {
                                        coroutineContext.ensureActive()
                                    }
                                    VaultCryptoEngine.encryptFileAtomic(newKey, plainTmp, reEncryptedTmp) {
                                        coroutineContext.ensureActive()
                                    }
                                    AtomicFileOps.replaceAtomically(reEncryptedTmp, blob)
                                } finally {
                                    AtomicFileOps.deleteQuietly(plainTmp)
                                    AtomicFileOps.deleteQuietly(reEncryptedTmp)
                                }
                            }
                            val newVerifier = VaultCryptoEngine.encryptSmallBlob(
                                keyBytes = newKey,
                                plaintext = AUTH_MAGIC.toByteArray(Charsets.UTF_8),
                                aad = AUTH_AAD
                            )
                            writeEncryptedIndexAtomic(newKey, entries)
                            writeAuthFileAtomic(newSalt, newIter, newVerifier)
                            unlockedMasterKey?.fill(0)
                            unlockedMasterKey = newKey.copyOf()
                        } finally {
                            newKey.fill(0)
                        }
                    } finally {
                        oldKey.fill(0)
                    }
                }
            }
        } finally {
            curCopy.fill('\u0000')
            newCopy.fill('\u0000')
        }
    }

    suspend fun importFiles(
        sources: List<File>,
        moveAndDeleteOriginals: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val key = unlockedMasterKey?.copyOf()
                    ?: throw VaultWrongSecretException("Vault is locked")
                try {
                    if (!blobsDir.exists() && !blobsDir.mkdirs()) {
                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                    }
                    val current = readEncryptedIndex(key).toMutableList()
                    var imported = 0
                    for (src in sources) {
                        coroutineContext.ensureActive()
                        if (!src.exists() || !src.isFile) continue
                        if (SafePathGuard.isRestrictedAndroidPath(src.path) || SafePathGuard.isSymlink(src)) {
                            throw FileOperationException(FileOpError.RestrictedPath)
                        }
                        AtomicFileOps.checkFreeSpace(vaultRoot, src.length() + 16L * 1024L * 1024L)
                        val id = UUID.randomUUID().toString()
                        val storedFileName = "$id.vlt"
                        val destBlob = SafePathGuard.resolveSafeChild(blobsDir, storedFileName).getOrThrow()

                        val expectedBytes = src.length()
                        val writtenPlain = VaultCryptoEngine.encryptFileAtomic(
                            masterKeyBytes = key,
                            sourceFile = src,
                            destVaultFile = destBlob,
                            checkActive = { coroutineContext.ensureActive() }
                        )
                        if (writtenPlain != expectedBytes || !destBlob.exists() || destBlob.length() <= VaultCryptoEngine.GCM_TAG_BYTES) {
                            AtomicFileOps.deleteQuietly(destBlob)
                            throw FileOperationException(FileOpError.IoFailure)
                        }

                        val entry = VaultEntry(
                            id = id,
                            originalName = src.name,
                            originalParentPath = src.parentFile?.absolutePath
                                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
                            storedFileName = storedFileName,
                            plainSizeBytes = writtenPlain,
                            addedAtMs = System.currentTimeMillis(),
                            kind = FileTypeClassifier.classify(src.name, false)
                        )
                        current.add(0, entry)
                        // Persist encrypted index BEFORE deleting source (write-ahead durability)
                        writeEncryptedIndexAtomic(key, current)

                        if (moveAndDeleteOriginals) {
                            runCatching { src.delete() }
                        }
                        imported++
                    }
                    val sorted = current.sortedByDescending { it.addedAtMs }
                    _state.value = _state.value.copy(
                        entries = sorted,
                        totalPlainBytes = sorted.sumOf { it.plainSizeBytes.coerceAtLeast(0L) }
                    )
                    imported
                } catch (ce: CancellationException) {
                    throw ce
                } finally {
                    key.fill(0)
                }
            }
        }
    }

    suspend fun restoreEntries(
        entryIds: Set<String>,
        overrideDestDir: File? = null,
        keepCopyInVault: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val key = unlockedMasterKey?.copyOf()
                    ?: throw VaultWrongSecretException("Vault is locked")
                try {
                    val current = readEncryptedIndex(key).toMutableList()
                    val restoredIds = HashSet<String>()
                    var count = 0

                    for (entry in current) {
                        if (entry.id !in entryIds) continue
                        coroutineContext.ensureActive()
                        val blob = File(blobsDir, entry.storedFileName)
                        if (!blob.exists() || !SafePathGuard.isWithinBase(blobsDir, blob)) continue

                        val targetDir = overrideDestDir ?: File(entry.originalParentPath).let { origParent ->
                            if (!SafePathGuard.isRestrictedAndroidPath(origParent.path) && (origParent.exists() || origParent.mkdirs())) {
                                origParent
                            } else {
                                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                            }
                        }
                        if (SafePathGuard.isRestrictedAndroidPath(targetDir.path)) {
                            throw FileOperationException(FileOpError.RestrictedPath)
                        }
                        if (!targetDir.exists() && !targetDir.mkdirs()) {
                            throw FileOperationException(FileOpError.DirectoryNotAccessible)
                        }
                        val safeName = if (SafePathGuard.isValidEntryName(entry.originalName)) entry.originalName else "restored_${entry.id.take(8)}"
                        val candidate = SafePathGuard.resolveSafeChild(targetDir, safeName).getOrThrow()
                        val finalOut = FileConflictResolver.uniqueSibling(candidate)

                        val plainWritten = VaultCryptoEngine.decryptFileAtomic(
                            masterKeyBytes = key,
                            sourceVaultFile = blob,
                            destPlainFile = finalOut,
                            checkActive = { coroutineContext.ensureActive() }
                        )
                        if (plainWritten != entry.plainSizeBytes) {
                            AtomicFileOps.deleteQuietly(finalOut)
                            throw VaultCorruptedException("Restored file size mismatch")
                        }

                        if (!keepCopyInVault) {
                            if (AtomicFileOps.deleteTreeSafely(blob)) {
                                restoredIds.add(entry.id)
                            }
                        }
                        count++
                    }

                    if (restoredIds.isNotEmpty()) {
                        val remaining = current.filterNot { it.id in restoredIds }.sortedByDescending { it.addedAtMs }
                        writeEncryptedIndexAtomic(key, remaining)
                        _state.value = _state.value.copy(
                            entries = remaining,
                            totalPlainBytes = remaining.sumOf { it.plainSizeBytes.coerceAtLeast(0L) }
                        )
                    }
                    count
                } catch (ce: CancellationException) {
                    throw ce
                } finally {
                    key.fill(0)
                }
            }
        }
    }

    suspend fun decryptToPreviewTemp(entry: VaultEntry): Result<File> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val key = unlockedMasterKey?.copyOf()
                    ?: throw VaultWrongSecretException("Vault is locked")
                try {
                    val blob = File(blobsDir, entry.storedFileName)
                    if (!blob.exists() || !SafePathGuard.isWithinBase(blobsDir, blob)) {
                        throw FileOperationException(FileOpError.NotFound)
                    }
                    wipePreviewTempFiles()
                    if (!previewDir.exists() && !previewDir.mkdirs()) {
                        throw FileOperationException(FileOpError.DirectoryNotAccessible)
                    }
                    val safeLeaf = if (SafePathGuard.isValidEntryName(entry.originalName)) entry.originalName else "preview.bin"
                    val out = SafePathGuard.resolveSafeChild(previewDir, safeLeaf).getOrThrow()
                    VaultCryptoEngine.decryptFileAtomic(
                        masterKeyBytes = key,
                        sourceVaultFile = blob,
                        destPlainFile = out,
                        checkActive = { coroutineContext.ensureActive() }
                    )
                    out
                } finally {
                    key.fill(0)
                }
            }
        }
    }

    suspend fun deletePermanentlyFromVault(entryIds: Set<String>): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val key = unlockedMasterKey?.copyOf()
                    ?: throw VaultWrongSecretException("Vault is locked")
                try {
                    val current = readEncryptedIndex(key)
                    val deletedIds = HashSet<String>()
                    for (entry in current) {
                        if (entry.id !in entryIds) continue
                        coroutineContext.ensureActive()
                        val blob = File(blobsDir, entry.storedFileName)
                        if (!blob.exists() || (SafePathGuard.isWithinBase(blobsDir, blob) && AtomicFileOps.deleteTreeSafely(blob))) {
                            deletedIds.add(entry.id)
                        }
                    }
                    val remaining = current.filterNot { it.id in deletedIds }.sortedByDescending { it.addedAtMs }
                    writeEncryptedIndexAtomic(key, remaining)
                    _state.value = _state.value.copy(
                        entries = remaining,
                        totalPlainBytes = remaining.sumOf { it.plainSizeBytes.coerceAtLeast(0L) }
                    )
                    deletedIds.size
                } finally {
                    key.fill(0)
                }
            }
        }
    }

    private fun writeAuthFileAtomic(salt: ByteArray, iterations: Int, verifierBlob: ByteArray) {
        if (!vaultRoot.exists() && !vaultRoot.mkdirs()) {
            throw FileOperationException(FileOpError.DirectoryNotAccessible)
        }
        val tmp = AtomicFileOps.tempFileFor(authFile, uniqueNonce = true)
        try {
            DataOutputStream(FileOutputStream(tmp)).use { dout ->
                dout.writeInt(AUTH_FILE_VERSION)
                dout.writeInt(iterations)
                dout.writeInt(salt.size)
                dout.write(salt)
                dout.writeInt(verifierBlob.size)
                dout.write(verifierBlob)
                dout.flush()
            }
            AtomicFileOps.syncFile(tmp)
            AtomicFileOps.replaceAtomically(tmp, authFile)
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }

    private fun readAuthFile(): Triple<ByteArray, Int, ByteArray> {
        DataInputStream(FileInputStream(authFile)).use { din ->
            val ver = din.readInt()
            if (ver != AUTH_FILE_VERSION) throw VaultCorruptedException("Unsupported Vault auth version")
            val iter = din.readInt()
            val saltLen = din.readInt()
            if (saltLen !in 16..64) throw VaultCorruptedException("Invalid Vault salt length")
            val salt = ByteArray(saltLen).also { din.readFully(it) }
            val verifierLen = din.readInt()
            if (verifierLen !in 17..4096) throw VaultCorruptedException("Invalid Vault verifier length")
            val verifier = ByteArray(verifierLen).also { din.readFully(it) }
            return Triple(salt, iter, verifier)
        }
    }

    private fun writeEncryptedIndexAtomic(keyBytes: ByteArray, entries: List<VaultEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("name", e.originalName)
                    put("parent", e.originalParentPath)
                    put("stored", e.storedFileName)
                    put("size", e.plainSizeBytes)
                    put("added", e.addedAtMs)
                    put("kind", e.kind.name)
                }
            )
        }
        val encrypted = VaultCryptoEngine.encryptSmallBlob(
            keyBytes = keyBytes,
            plaintext = arr.toString().toByteArray(Charsets.UTF_8),
            aad = INDEX_AAD
        )
        writeBytesAtomic(indexFile, encrypted)
        runCatching { writeBytesAtomic(indexBackupFile, encrypted) }
    }

    private fun readEncryptedIndex(keyBytes: ByteArray): List<VaultEntry> {
        val primaryBytes = if (indexFile.exists()) runCatching { indexFile.readBytes() }.getOrNull() else null
        val backupBytes = if (indexBackupFile.exists()) runCatching { indexBackupFile.readBytes() }.getOrNull() else null
        if (primaryBytes == null && backupBytes == null) return emptyList()

        val decodedJson = runCatching {
            primaryBytes?.let { String(VaultCryptoEngine.decryptSmallBlob(keyBytes, it, INDEX_AAD), Charsets.UTF_8) }
        }.getOrNull() ?: runCatching {
            backupBytes?.let { String(VaultCryptoEngine.decryptSmallBlob(keyBytes, it, INDEX_AAD), Charsets.UTF_8) }
        }.getOrElse { throw it } ?: return emptyList()

        val arr = JSONArray(decodedJson)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val kind = runCatching { FileKind.valueOf(o.optString("kind")) }.getOrDefault(FileKind.UNKNOWN)
                add(
                    VaultEntry(
                        id = o.getString("id"),
                        originalName = o.getString("name"),
                        originalParentPath = o.optString("parent"),
                        storedFileName = o.getString("stored"),
                        plainSizeBytes = o.optLong("size", 0L),
                        addedAtMs = o.optLong("added", 0L),
                        kind = kind
                    )
                )
            }
        }
    }

    private fun writeBytesAtomic(target: File, bytes: ByteArray) {
        val tmp = AtomicFileOps.tempFileFor(target, uniqueNonce = true)
        try {
            FileOutputStream(tmp).use {
                it.write(bytes)
                it.flush()
            }
            AtomicFileOps.syncFile(tmp)
            AtomicFileOps.replaceAtomically(tmp, target)
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }

    companion object {
        private const val AUTH_FILE_VERSION = 1
        private const val AUTH_MAGIC = "TODFILES_VAULT_V1_OK"
        private val AUTH_AAD = "TodFilesVaultAuthV1".toByteArray(Charsets.US_ASCII)
        private val INDEX_AAD = "TodFilesVaultIndexV1".toByteArray(Charsets.US_ASCII)
    }
}
