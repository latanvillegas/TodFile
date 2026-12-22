package com.example.core.fs

import java.io.File
import java.io.IOException

/**
 * Guards every file creation, rename, extract, copy, move, and trash operation against
 * path traversal, prefix spoofing, invalid characters, escaping symlinks, and
 * restricted Android/data & Android/obb directories.
 */
object SafePathGuard {

    private val INVALID_NAME_CHARS = setOf('/', '\\', '\u0000', ':', '*', '?', '"', '<', '>', '|')

    fun isValidEntryName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name == "." || name == "..") return false
        if (name.any { it in INVALID_NAME_CHARS || it.code < 32 }) return false
        if (name.endsWith(' ') || name.endsWith('.')) return false
        return true
    }

    fun isSymlink(file: File): Boolean {
        return try {
            val parent = file.parentFile ?: return false
            val canonicalParent = parent.canonicalFile
            val fileInCanonicalParent = File(canonicalParent, file.name)
            fileInCanonicalParent.canonicalFile != fileInCanonicalParent.absoluteFile
        } catch (_: IOException) {
            true
        }
    }

    fun isRestrictedAndroidPath(path: String): Boolean {
        if (isLexicallyRestrictedAndroidPath(path)) return true
        val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
        return isLexicallyRestrictedAndroidPath(canonical)
    }

    private fun isLexicallyRestrictedAndroidPath(path: String): Boolean {
        val normalized = path.replace('\\', '/').lowercase()
        val parts = ArrayDeque<String>()
        for (segment in normalized.split('/')) {
            when (segment) {
                "", "." -> continue
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        val list = parts.toList()
        for (i in 0 until list.size - 1) {
            if (list[i] == "android" && (list[i + 1] == "data" || list[i + 1] == "obb")) {
                return true
            }
        }
        return false
    }

    fun isWithinBase(baseDir: File, candidate: File): Boolean {
        return try {
            val baseCanonical = baseDir.canonicalFile.path
            val candCanonical = candidate.canonicalFile.path
            if (candCanonical == baseCanonical) return true
            val prefix = if (baseCanonical.endsWith(File.separator)) baseCanonical else baseCanonical + File.separator
            candCanonical.startsWith(prefix)
        } catch (_: IOException) {
            false
        }
    }

    fun resolveSafeChild(baseDir: File, childName: String): Result<File> {
        if (!isValidEntryName(childName)) {
            return Result.failure(FileOperationException(FileOpError.InvalidName))
        }
        val candidate = File(baseDir, childName)
        if (!isWithinBase(baseDir, candidate)) {
            return Result.failure(FileOperationException(FileOpError.RestrictedPath))
        }
        if (isRestrictedAndroidPath(candidate.path)) {
            return Result.failure(FileOperationException(FileOpError.RestrictedPath))
        }
        return Result.success(candidate)
    }

    fun resolveZipEntry(destDir: File, entryName: String): Result<File> {
        if (entryName.contains('\u0000') || entryName.any { it.code < 32 }) {
            return Result.failure(FileOperationException(FileOpError.ArchiveUnsafe))
        }
        val cleaned = entryName.replace('\\', '/')
        if (cleaned.startsWith("/")) {
            return Result.failure(FileOperationException(FileOpError.ArchiveUnsafe))
        }
        val segments = cleaned.split('/')
        if (segments.any { it == ".." }) {
            return Result.failure(FileOperationException(FileOpError.ArchiveUnsafe))
        }
        val candidate = File(destDir, cleaned)
        if (!isWithinBase(destDir, candidate)) {
            return Result.failure(FileOperationException(FileOpError.ArchiveUnsafe))
        }
        if (isRestrictedAndroidPath(candidate.path)) {
            return Result.failure(FileOperationException(FileOpError.RestrictedPath))
        }
        return Result.success(candidate)
    }
}
