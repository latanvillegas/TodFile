package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Test

class TemporaryFilePolicyTest {
    @Test fun protectActiveAndRecentlySharedFilesEvenWithTemporarySuffixes() {
        for (name in listOf("note.pdf", "note.bak", "note.tmp")) {
            assertEquals(TemporaryFileKind.ACTIVE, temporaryFileKind(true, false, name, 200, 100))
            assertEquals(TemporaryFileKind.SHARED, temporaryFileKind(false, true, name, 99, 100))
            assertEquals(TemporaryFileKind.ORPHAN, temporaryFileKind(false, true, name, 100, 100))
        }
    }

    @Test fun cleanupTargetsCannotOverlap() {
        assertEquals(TemporaryFileKind.RECOVERABLE, temporaryFileKind(false, false, "preview", 1, 100))
        assertEquals(TemporaryFileKind.ORPHAN, temporaryFileKind(false, false, "draft.tmp", 1, 100))
        assertEquals(TemporaryFileKind.ORPHAN, temporaryFileKind(false, false, "draft.bak", 1, 100))
    }
}
