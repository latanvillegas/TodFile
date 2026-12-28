package com.example.core.fs

/** The size breakdown and cleanup must use the same classification. */
internal enum class TemporaryFileKind { ACTIVE, SHARED, ORPHAN, RECOVERABLE }

internal fun temporaryFileKind(
    active: Boolean, shared: Boolean, name: String, ageMs: Long, maxAgeMs: Long
): TemporaryFileKind = when {
    active -> TemporaryFileKind.ACTIVE
    maxAgeMs > 0 && ageMs >= maxAgeMs -> TemporaryFileKind.ORPHAN
    shared -> TemporaryFileKind.SHARED
    name.endsWith(".tmp") || name.endsWith(".bak") -> TemporaryFileKind.ORPHAN
    else -> TemporaryFileKind.RECOVERABLE
}
