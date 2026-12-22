package com.example.core.fs

import java.io.File

enum class ConflictAction {
    KEEP_BOTH,
    OVERWRITE,
    SKIP
}

object FileConflictResolver {

    fun uniqueSibling(target: File): File {
        if (!target.exists()) return target
        val parent = target.parentFile ?: return target
        val fullName = target.name
        val isDir = target.isDirectory
        val dotIndex = if (isDir) -1 else fullName.lastIndexOf('.')
        val base = if (dotIndex > 0) fullName.substring(0, dotIndex) else fullName
        val ext = if (dotIndex > 0) fullName.substring(dotIndex) else ""

        var index = 1
        while (index < 10_000) {
            val candidate = File(parent, "$base ($index)$ext")
            if (!candidate.exists()) return candidate
            index++
        }
        return File(parent, "${base}_${System.currentTimeMillis()}$ext")
    }

    fun resolve(target: File, action: ConflictAction): File? {
        if (!target.exists()) return target
        return when (action) {
            ConflictAction.KEEP_BOTH -> uniqueSibling(target)
            ConflictAction.OVERWRITE -> target
            ConflictAction.SKIP -> null
        }
    }
}
