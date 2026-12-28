package com.example.core.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class VaultWrongSecretException(message: String = "Incorrect Vault PIN or passphrase") : Exception(message)
class VaultCorruptedException(message: String = "Vault container integrity check failed") : Exception(message)

/**
 * Pure-JVM authenticated streaming encryption engine (`AES-256-GCM` + `PBKDF2WithHmacSHA256`)
 * for TodFiles' 100% offline Private Vault.
 *
 * Security invariants:
 * - Zero external dependencies, zero native `.so` libraries, zero network access.
 * - Derives 256-bit AES keys via `PBKDF2WithHmacSHA256` (120,000 iterations by default) with a
 *   cryptographically random 16-byte salt.
 * - Streams arbitrary-size files in 64 KiB AEAD frames (`AES/GCM/NoPadding`, 128-bit auth tag).
 * - Each frame derives a deterministic unique 12-byte nonce (`baseIv XOR chunkIndex`) and binds
 *   `magic || version || chunkIndex || isFinalFrame` into GCM Additional Authenticated Data (AAD),
 *   preventing frame reordering, replay, splice, or silent truncation attacks.
 * - Wipes sensitive key material from memory (`ByteArray.fill(0)`) when closed/finished.
 */
object VaultCryptoEngine {

    private val MAGIC = byteArrayOf('T'.code.toByte(), 'F'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
    private const val FORMAT_VERSION: Byte = 1
    const val SALT_BYTES = 16
    const val NONCE_BYTES = 12
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = 16
    const val DEFAULT_PBKDF2_ITERATIONS = 120_000
    const val DEFAULT_CHUNK_PLAIN_BYTES = 64 * 1024

    private val secureRandom = SecureRandom()

    fun randomBytes(length: Int): ByteArray = ByteArray(length).also { secureRandom.nextBytes(it) }

    fun deriveKeyBytes(
        secret: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS
    ): ByteArray {
        require(secret.isNotEmpty()) { "Secret must not be empty" }
        require(salt.size >= SALT_BYTES) { "Salt must be at least $SALT_BYTES bytes" }
        require(iterations in 10_000..1_000_000) { "Invalid PBKDF2 iteration count" }
        val spec = PBEKeySpec(secret, salt, iterations, 256)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * Encrypts a small metadata blob (such as the Vault index or auth verifier) using a pre-derived
     * 32-byte key and a fresh random 12-byte GCM nonce.
     */
    fun encryptSmallBlob(keyBytes: ByteArray, plaintext: ByteArray, aad: ByteArray? = null): ByteArray {
        require(keyBytes.size == 32) { "Expected 256-bit key" }
        val nonce = randomBytes(NONCE_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
        if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        return ByteArray(1 + NONCE_BYTES + ct.size).also { out ->
            out[0] = FORMAT_VERSION
            System.arraycopy(nonce, 0, out, 1, NONCE_BYTES)
            System.arraycopy(ct, 0, out, 1 + NONCE_BYTES, ct.size)
        }
    }

    fun decryptSmallBlob(keyBytes: ByteArray, blob: ByteArray, aad: ByteArray? = null): ByteArray {
        require(keyBytes.size == 32) { "Expected 256-bit key" }
        if (blob.size < 1 + NONCE_BYTES + GCM_TAG_BYTES || blob[0] != FORMAT_VERSION) {
            throw VaultCorruptedException("Invalid Vault metadata envelope")
        }
        val nonce = blob.copyOfRange(1, 1 + NONCE_BYTES)
        val ct = blob.copyOfRange(1 + NONCE_BYTES, blob.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = SecretKeySpec(keyBytes, "AES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
            if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
            cipher.doFinal(ct)
        } catch (badTag: AEADBadTagException) {
            throw VaultWrongSecretException()
        } catch (gse: GeneralSecurityException) {
            throw VaultCorruptedException(gse.message ?: "Vault cryptographic failure")
        }
    }

    /**
     * Streams plaintext from [input] into chunked AES-256-GCM frames on [output] using [masterKeyBytes]
     * mixed with a per-file random salt via HKDF-style SHA-256 key separation so every Vault file has an
     * independent 256-bit content encryption key.
     */
    fun encryptStreamWithMasterKey(
        masterKeyBytes: ByteArray,
        input: InputStream,
        output: OutputStream,
        chunkSize: Int = DEFAULT_CHUNK_PLAIN_BYTES,
        checkActive: () -> Unit = {}
    ): Long {
        require(masterKeyBytes.size == 32) { "Expected 256-bit master key" }
        val safeChunk = chunkSize.coerceIn(4096, 1024 * 1024)
        val fileSalt = randomBytes(SALT_BYTES)
        val baseNonce = randomBytes(NONCE_BYTES)
        val fileKey = deriveSubKey(masterKeyBytes, fileSalt)
        try {
            val dout = DataOutputStream(BufferedOutputStream(output, 32 * 1024))
            dout.write(MAGIC)
            dout.writeByte(FORMAT_VERSION.toInt())
            dout.write(fileSalt)
            dout.write(baseNonce)
            dout.writeInt(safeChunk)

            val keySpec = SecretKeySpec(fileKey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val buf = ByteArray(safeChunk)
            var nextBuf = ByteArray(safeChunk)
            var totalPlain = 0L
            var chunkIndex = 0L

            var curLen = readUpToChunk(input, buf)
            while (true) {
                checkActive()
                val nextLen = if (curLen > 0) readUpToChunk(input, nextBuf) else 0
                val isFinal = nextLen <= 0
                val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                val aad = buildFrameAad(chunkIndex, isFinal)

                cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
                cipher.updateAAD(aad)
                val encrypted = if (curLen > 0) cipher.doFinal(buf, 0, curLen) else cipher.doFinal()

                dout.writeByte(if (isFinal) 1 else 0)
                dout.writeInt(encrypted.size)
                dout.write(encrypted)
                totalPlain += curLen.coerceAtLeast(0)

                if (isFinal) break
                val swap = buf
                System.arraycopy(nextBuf, 0, swap, 0, nextLen)
                curLen = nextLen
                chunkIndex++
            }
            dout.flush()
            return totalPlain
        } finally {
            fileKey.fill(0)
        }
    }

    fun decryptStreamWithMasterKey(
        masterKeyBytes: ByteArray,
        input: InputStream,
        output: OutputStream,
        checkActive: () -> Unit = {}
    ): Long {
        require(masterKeyBytes.size == 32) { "Expected 256-bit master key" }
        val din = DataInputStream(BufferedInputStream(input, 32 * 1024))
        val magic = ByteArray(4)
        try {
            din.readFully(magic)
        } catch (_: EOFException) {
            throw VaultCorruptedException("Truncated Vault file header")
        }
        if (!magic.contentEquals(MAGIC)) {
            throw VaultCorruptedException("Unrecognized Vault file magic")
        }
        val version = din.readByte()
        if (version != FORMAT_VERSION) {
            throw VaultCorruptedException("Unsupported Vault format version: $version")
        }
        val fileSalt = ByteArray(SALT_BYTES).also { din.readFully(it) }
        val baseNonce = ByteArray(NONCE_BYTES).also { din.readFully(it) }
        val declaredChunk = din.readInt()
        if (declaredChunk !in 4096..(4 * 1024 * 1024)) {
            throw VaultCorruptedException("Invalid Vault chunk size")
        }

        val fileKey = deriveSubKey(masterKeyBytes, fileSalt)
        try {
            val keySpec = SecretKeySpec(fileKey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val bout = BufferedOutputStream(output, 32 * 1024)
            var chunkIndex = 0L
            var totalPlain = 0L
            var sawFinal = false

            while (!sawFinal) {
                checkActive()
                val finalFlag = try {
                    din.readByte().toInt()
                } catch (_: EOFException) {
                    throw VaultCorruptedException("Truncated Vault stream before final AEAD frame")
                }
                if (finalFlag != 0 && finalFlag != 1) {
                    throw VaultCorruptedException("Invalid frame flag in Vault stream")
                }
                val isFinal = finalFlag == 1
                val encLen = din.readInt()
                if (encLen < GCM_TAG_BYTES || encLen > declaredChunk + GCM_TAG_BYTES) {
                    throw VaultCorruptedException("Out-of-bounds encrypted frame length")
                }
                val encBytes = ByteArray(encLen)
                din.readFully(encBytes)

                val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                val aad = buildFrameAad(chunkIndex, isFinal)
                val plain = try {
                    cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
                    cipher.updateAAD(aad)
                    cipher.doFinal(encBytes)
                } catch (_: AEADBadTagException) {
                    throw VaultWrongSecretException("Vault frame authentication failed")
                } catch (gse: GeneralSecurityException) {
                    throw VaultCorruptedException(gse.message ?: "Vault frame decryption error")
                }

                if (plain.isNotEmpty()) {
                    bout.write(plain)
                    totalPlain += plain.size
                }
                sawFinal = isFinal
                chunkIndex++
            }
            // Reject trailing unauthenticated bytes appended after the final frame
            if (din.read() != -1) {
                throw VaultCorruptedException("Unexpected trailing data after final Vault frame")
            }
            bout.flush()
            return totalPlain
        } finally {
            fileKey.fill(0)
        }
    }

    fun encryptFileAtomic(
        masterKeyBytes: ByteArray,
        sourceFile: File,
        destVaultFile: File,
        checkActive: () -> Unit = {}
    ): Long {
        val parent = destVaultFile.parentFile ?: error("Destination parent missing")
        if (!parent.exists() && !parent.mkdirs()) {
            throw FileOperationException(FileOpError.DirectoryNotAccessible)
        }
        val tmp = AtomicFileOps.tempFileFor(destVaultFile, uniqueNonce = true)
        return try {
            val writtenPlain = FileInputStream(sourceFile).use { input ->
                FileOutputStream(tmp).use { output ->
                    encryptStreamWithMasterKey(masterKeyBytes, input, output, checkActive = checkActive)
                }
            }
            AtomicFileOps.syncFile(tmp)
            AtomicFileOps.replaceAtomically(tmp, destVaultFile)
            writtenPlain
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }

    fun decryptFileAtomic(
        masterKeyBytes: ByteArray,
        sourceVaultFile: File,
        destPlainFile: File,
        checkActive: () -> Unit = {}
    ): Long {
        val parent = destPlainFile.parentFile ?: error("Destination parent missing")
        if (!parent.exists() && !parent.mkdirs()) {
            throw FileOperationException(FileOpError.DirectoryNotAccessible)
        }
        val tmp = AtomicFileOps.tempFileFor(destPlainFile, uniqueNonce = true)
        return try {
            val plainBytes = FileInputStream(sourceVaultFile).use { input ->
                FileOutputStream(tmp).use { output ->
                    decryptStreamWithMasterKey(masterKeyBytes, input, output, checkActive = checkActive)
                }
            }
            AtomicFileOps.syncFile(tmp)
            AtomicFileOps.replaceAtomically(tmp, destPlainFile)
            plainBytes
        } catch (t: Throwable) {
            AtomicFileOps.deleteQuietly(tmp)
            throw t
        }
    }

    private fun deriveSubKey(masterKey: ByteArray, fileSalt: ByteArray): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(masterKey, "HmacSHA256"))
        mac.update("TodFilesVaultFileKeyV1".toByteArray(Charsets.US_ASCII))
        mac.update(fileSalt)
        return mac.doFinal()
    }

    private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        for (i in 0 until 8) {
            val shift = (7 - i) * 8
            nonce[4 + i] = (nonce[4 + i].toInt() xor ((chunkIndex ushr shift) and 0xFFL).toInt()).toByte()
        }
        return nonce
    }

    private fun buildFrameAad(chunkIndex: Long, isFinal: Boolean): ByteArray {
        val bb = ByteBuffer.allocate(4 + 1 + 8 + 1)
        bb.put(MAGIC)
        bb.put(FORMAT_VERSION)
        bb.putLong(chunkIndex)
        bb.put(if (isFinal) 1.toByte() else 0.toByte())
        return bb.array()
    }

    private fun readUpToChunk(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val r = input.read(dest, total, dest.size - total)
            if (r <= 0) break
            total += r
        }
        return total
    }
}
