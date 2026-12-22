package com.example.core.fs

import java.security.MessageDigest

/**
 * Pure-JVM integrity framing for TrashRepository's index.json / index.json.lastgood pair.
 *
 * Uses a revisioned SHA-256 envelope so callers can:
 * - Detect truncated or silently corrupted index files even when JSON braces appear intact.
 * - Reconcile interruptions between writing index.json and index.json.lastgood by selecting
 *   the valid snapshot with the highest monotonic revision and flagging the lagging side for repair.
 * - Seamlessly upgrade legacy v1 plain JSON-array index files (revision = 0).
 */
object TrashIndexIntegrity {

    private const val MAGIC = "TODFILES_TRASH_INDEX_V2"

    data class DecodedSnapshot(
        val revision: Long,
        val payloadJson: String,
        val isLegacy: Boolean
    )

    enum class SelectedSource {
        PRIMARY,
        BACKUP,
        NONE
    }

    data class SelectionResult(
        val source: SelectedSource,
        val snapshot: DecodedSnapshot?,
        val primaryCorrupt: Boolean,
        val backupCorrupt: Boolean,
        val shouldRepairPrimary: Boolean,
        val shouldRepairBackup: Boolean
    )

    fun sha256Hex(payload: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"

    /**
     * Wraps a serialized JSON array [payloadJson] into a revisioned, SHA-256-verified text envelope.
     * Deliberately keeps the payload unescaped on the final line so SHA-256 covers the exact bytes.
     */
    fun encode(revision: Long, payloadJson: String): String {
        val hash = sha256Hex(payloadJson)
        return buildString(payloadJson.length + 128) {
            append(MAGIC).append('\n')
            append("rev=").append(revision).append('\n')
            append("sha256=").append(hash).append('\n')
            append(payloadJson)
        }
    }

    /**
     * Decodes either a V2 SHA-256 envelope or a legacy V1 JSON array (`[...]`).
     * Returns null if corrupted, truncated, or if the SHA-256 checksum does not match.
     */
    fun decode(raw: String?): DecodedSnapshot? {
        if (raw.isNullOrBlank()) return null
        if (raw.startsWith("$MAGIC\n")) {
            val firstNl = raw.indexOf('\n')
            val secondNl = raw.indexOf('\n', firstNl + 1)
            val thirdNl = raw.indexOf('\n', secondNl + 1)
            if (secondNl < 0 || thirdNl < 0) return null
            val revLine = raw.substring(firstNl + 1, secondNl)
            val hashLine = raw.substring(secondNl + 1, thirdNl)
            if (!revLine.startsWith("rev=") || !hashLine.startsWith("sha256=")) return null
            val rev = revLine.removePrefix("rev=").toLongOrNull()?.takeIf { it >= 1L } ?: return null
            val expectedHash = hashLine.removePrefix("sha256=").lowercase()
            if (expectedHash.length != 64 || expectedHash.any { it !in '0'..'9' && it !in 'a'..'f' }) {
                return null
            }
            val payload = raw.substring(thirdNl + 1)
            val trimmed = payload.trim()
            if (!trimmed.startsWith('[') || !trimmed.endsWith(']')) return null
            if (sha256Hex(payload) != expectedHash) return null
            return DecodedSnapshot(revision = rev, payloadJson = payload, isLegacy = false)
        }

        // Legacy V1 plain JSON array fallback (basic structural guard; full JSON parsed by caller).
        val trimmed = raw.trim()
        if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
            return DecodedSnapshot(revision = 0L, payloadJson = raw, isLegacy = true)
        }
        return null
    }

    /**
     * Reconciles [primaryRaw] (index.json) and [backupRaw] (index.json.lastgood).
     * Always prefers the valid snapshot with the highest revision; on tie, prefers primary.
     */
    fun selectBest(
        primaryRaw: String?,
        backupRaw: String?,
        primaryExists: Boolean,
        backupExists: Boolean
    ): SelectionResult {
        val primary = if (primaryExists) decode(primaryRaw) else null
        val backup = if (backupExists) decode(backupRaw) else null
        val primaryCorrupt = primaryExists && primary == null
        val backupCorrupt = backupExists && backup == null

        return when {
            primary == null && backup == null -> SelectionResult(
                source = SelectedSource.NONE,
                snapshot = null,
                primaryCorrupt = primaryCorrupt,
                backupCorrupt = backupCorrupt,
                shouldRepairPrimary = false,
                shouldRepairBackup = false
            )
            primary != null && backup == null -> SelectionResult(
                source = SelectedSource.PRIMARY,
                snapshot = primary,
                primaryCorrupt = false,
                backupCorrupt = backupCorrupt,
                shouldRepairPrimary = false,
                shouldRepairBackup = !primary.isLegacy
            )
            primary == null && backup != null -> SelectionResult(
                source = SelectedSource.BACKUP,
                snapshot = backup,
                primaryCorrupt = primaryCorrupt,
                backupCorrupt = false,
                shouldRepairPrimary = true,
                shouldRepairBackup = false
            )
            primary!!.revision >= backup!!.revision -> SelectionResult(
                source = SelectedSource.PRIMARY,
                snapshot = primary,
                primaryCorrupt = false,
                backupCorrupt = false,
                shouldRepairPrimary = false,
                shouldRepairBackup = primary.revision > backup.revision || primary.payloadJson != backup.payloadJson
            )
            else -> SelectionResult(
                source = SelectedSource.BACKUP,
                snapshot = backup,
                primaryCorrupt = false,
                backupCorrupt = false,
                shouldRepairPrimary = true,
                shouldRepairBackup = false
            )
        }
    }
}
