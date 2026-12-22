package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreFsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun safePathGuard_blocksTraversalAndInvalidChars() {
        assertFalse(SafePathGuard.isValidEntryName(""))
        assertFalse(SafePathGuard.isValidEntryName("."))
        assertFalse(SafePathGuard.isValidEntryName(".."))
        assertFalse(SafePathGuard.isValidEntryName("a/b.txt"))
        assertFalse(SafePathGuard.isValidEntryName("bad:name.txt"))
        assertFalse(SafePathGuard.isValidEntryName("bad*name.txt"))
        assertFalse(SafePathGuard.isValidEntryName("trailing."))
        assertFalse(SafePathGuard.isValidEntryName("bad\nname.txt"))
        assertFalse(SafePathGuard.isValidEntryName("a\u0007b"))
        assertTrue(SafePathGuard.isValidEntryName("notes_2026.txt"))
    }

    @Test
    fun safePathGuard_blocksRestrictedAndroidDirectories() {
        assertTrue(SafePathGuard.isRestrictedAndroidPath("/storage/emulated/0/Android/data/com.foo"))
        assertTrue(SafePathGuard.isRestrictedAndroidPath("/storage/emulated/0/Android/obb"))
        assertTrue(SafePathGuard.isRestrictedAndroidPath("/storage/emulated/0/Android/foo/../data/x"))
        assertTrue(SafePathGuard.isRestrictedAndroidPath("/storage/emulated/0/Android/./obb/com.bar"))
        assertFalse(SafePathGuard.isRestrictedAndroidPath("/storage/emulated/0/Android/media/com.foo"))
        assertFalse(SafePathGuard.isRestrictedAndroidPath("/storage/emulated/0/Download"))
    }

    @Test
    fun safePathGuard_blocksZipSlip() {
        val dest = tempFolder.newFolder("extract")
        assertTrue(SafePathGuard.resolveZipEntry(dest, "../../evil.txt").isFailure)
        assertTrue(SafePathGuard.resolveZipEntry(dest, "/etc/passwd").isFailure)
        assertTrue(SafePathGuard.resolveZipEntry(dest, "bad\u0007entry.txt").isFailure)
        assertTrue(SafePathGuard.resolveZipEntry(dest, "sub/ok.txt").isSuccess)
    }

    @Test
    fun deletePolicyResolver_coversAllFourCombinations() {
        assertEquals(
            DeleteDecision(shouldPrompt = true, permanent = false),
            DeletePolicyResolver.resolve(moveToTrashByDefault = true, confirmTrashDelete = true)
        )
        assertEquals(
            DeleteDecision(shouldPrompt = false, permanent = false),
            DeletePolicyResolver.resolve(moveToTrashByDefault = true, confirmTrashDelete = false)
        )
        assertEquals(
            DeleteDecision(shouldPrompt = true, permanent = true),
            DeletePolicyResolver.resolve(moveToTrashByDefault = false, confirmTrashDelete = true)
        )
        assertEquals(
            DeleteDecision(shouldPrompt = true, permanent = true),
            DeletePolicyResolver.resolve(moveToTrashByDefault = false, confirmTrashDelete = false)
        )
    }

    @Test
    fun atomicFileOps_replacePreservesOriginalOnTypeMismatch() {
        val dir = tempFolder.newFolder("atomic_mismatch")
        val destFile = File(dir, "target").apply { writeText("original") }
        val tempDir = File(dir, "temp_dir").apply { mkdirs() }

        val result = runCatching { AtomicFileOps.replaceAtomically(tempDir, destFile) }
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull() as FileOperationException
        assertEquals(FileOpError.TypeMismatch, ex.error)
        assertTrue(destFile.isFile)
        assertEquals("original", destFile.readText())
    }

    @Test
    fun atomicFileOps_replaceAtomicallyOverwritesAndCleansTemp() {
        val dir = tempFolder.newFolder("atomic_ok")
        val destFile = File(dir, "doc.txt").apply { writeText("old-content") }
        val tempFile = File(dir, "doc.txt.todfiles.tmp").apply { writeText("new-content") }

        AtomicFileOps.replaceAtomically(tempFile, destFile)

        assertEquals("new-content", destFile.readText())
        assertFalse(tempFile.exists())
        assertEquals(listOf("doc.txt"), dir.listFiles()?.map { it.name })
    }

    @Test
    fun fileConflictResolver_generatesUniqueNames() {
        val dir = tempFolder.newFolder("conflicts")
        val orig = File(dir, "report.pdf").apply { writeText("v1") }
        val first = FileConflictResolver.uniqueSibling(orig)
        assertEquals("report (1).pdf", first.name)
        first.writeText("v2")
        val second = FileConflictResolver.uniqueSibling(orig)
        assertEquals("report (2).pdf", second.name)
        assertNull(FileConflictResolver.resolve(orig, ConflictAction.SKIP))
    }

    @Test
    fun zipUtils_compressAndExtractRoundTrip() {
        val srcDir = tempFolder.newFolder("src")
        File(srcDir, "hello.txt").writeText("TodFiles Offline")
        val zipFile = File(tempFolder.root, "bundle.zip")
        assertTrue(ZipUtils.compress(listOf(srcDir), zipFile).isSuccess)
        val entries = ZipUtils.listEntries(zipFile).getOrThrow()
        assertEquals(1, entries.size)
        assertEquals("src/hello.txt", entries.first().name)

        val outDir = tempFolder.newFolder("out")
        val count = ZipUtils.extract(zipFile, outDir).getOrThrow()
        assertEquals(1, count)
        assertEquals("TodFiles Offline", File(outDir, "src/hello.txt").readText())
    }

    @Test
    fun zipUtils_skipsSelfOutputAndSupportsCancellation() {
        val srcDir = tempFolder.newFolder("self_zip")
        File(srcDir, "a.txt").writeText("alpha")
        val outputZip = File(srcDir, "archive.zip")

        val compressed = ZipUtils.compress(listOf(srcDir), outputZip)
        assertTrue(compressed.isSuccess)
        val entries = ZipUtils.listEntries(outputZip).getOrThrow()
        assertEquals(1, entries.size)
        assertEquals("self_zip/a.txt", entries.first().name)

        val cancelledZip = File(srcDir, "cancelled.zip")
        val cancelledResult = ZipUtils.compress(
            sources = listOf(srcDir),
            outputZip = cancelledZip,
            checkActive = { throw CancellationException("cancelled") }
        )
        assertTrue(cancelledResult.exceptionOrNull() is CancellationException)
        assertFalse(cancelledZip.exists())
        assertFalse(File(srcDir, "cancelled.zip.todfiles.tmp").exists())
    }

    @Test
    fun zipUtils_extractPreservesExistingOnUnsafeEntry() {
        val base = tempFolder.newFolder("unsafe_zip")
        val evilZip = File(base, "evil.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../escaped.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("safe.txt"))
            zos.write("overwrite".toByteArray())
            zos.closeEntry()
        }

        val outDir = File(base, "out").apply { mkdirs() }
        val existingSafe = File(outDir, "safe.txt").apply { writeText("keep-me") }
        val result = ZipUtils.extract(evilZip, outDir)

        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull() as FileOperationException
        assertEquals(FileOpError.ArchiveUnsafe, ex.error)
        assertEquals("keep-me", existingSafe.readText())
        assertFalse(File(base, "escaped.txt").exists())
    }

    @Test
    fun atomicFileOps_recoverOrphanedArtifacts_restoresMissingAndProtectsUserFiles() {
        val dir = tempFolder.newFolder("recover")
        val now = 1_000_000_000L
        val staleTime = now - (20L * 60L * 1000L)

        val orphanBak = File(dir, "missing.txt.todfiles.12345.bak").apply {
            writeText("recovered-body")
            setLastModified(staleTime)
        }
        val existingFile = File(dir, "present.txt").apply { writeText("keep-current") }
        val staleBak = File(dir, "present.txt.todfiles.99999.bak").apply {
            writeText("old-copy")
            setLastModified(staleTime)
        }
        val userBak = File(dir, "notes.bak").apply {
            writeText("user-file")
            setLastModified(staleTime)
        }
        val staleTmp = File(dir, "old.txt.todfiles.tmp").apply {
            writeText("partial")
            setLastModified(staleTime)
        }
        val freshTmp = File(dir, "active.txt.todfiles.tmp").apply {
            writeText("in-progress")
            setLastModified(now - 1000L)
        }

        val touched = AtomicFileOps.recoverOrphanedArtifacts(dir, staleAgeMs = 10L * 60L * 1000L, nowMs = now)

        assertEquals(3, touched)
        assertFalse(orphanBak.exists())
        assertEquals("recovered-body", File(dir, "missing.txt").readText())
        assertEquals("keep-current", existingFile.readText())
        assertFalse(staleBak.exists())
        assertTrue(userBak.exists())
        assertEquals("user-file", userBak.readText())
        assertFalse(staleTmp.exists())
        assertTrue(freshTmp.exists())
    }

    @Test
    fun atomicFileOps_verifyCopiedTreeAndSameVolume() {
        val srcDir = tempFolder.newFolder("tree_src")
        val dstDir = tempFolder.newFolder("tree_dst")
        File(srcDir, "sub").mkdirs()
        File(srcDir, "sub/a.bin").writeBytes(ByteArray(128) { it.toByte() })

        assertTrue(AtomicFileOps.isSameVolume(srcDir, dstDir))
        assertFalse(AtomicFileOps.verifyCopiedTree(srcDir, dstDir))

        File(dstDir, "sub").mkdirs()
        File(dstDir, "sub/a.bin").writeBytes(ByteArray(128) { it.toByte() })
        assertTrue(AtomicFileOps.verifyCopiedTree(srcDir, dstDir))

        File(dstDir, "sub/a.bin").writeBytes(ByteArray(64))
        assertFalse(AtomicFileOps.verifyCopiedTree(srcDir, dstDir))
    }

    @Test
    fun zipUtils_extractPreflightRejectsLateZipSlipWithoutWritingEarlyEntry() {
        val base = tempFolder.newFolder("preflight_zip")
        val zipFile = File(base, "late_evil.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("good.txt"))
            zos.write("should-not-land".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("../escape.txt"))
            zos.write("evil".toByteArray())
            zos.closeEntry()
        }
        val outDir = File(base, "out").apply { mkdirs() }
        val result = ZipUtils.extract(zipFile, outDir)

        assertTrue(result.isFailure)
        assertEquals(FileOpError.ArchiveUnsafe, (result.exceptionOrNull() as FileOperationException).error)
        assertFalse(File(outDir, "good.txt").exists())
        assertFalse(File(base, "escape.txt").exists())
    }

    @Test
    fun zipUtils_extractEnforcesDepthRatioAndCleansOnlyNewFiles() {
        val base = tempFolder.newFolder("bomb_zip")
        val deepZip = File(base, "deep.zip")
        val deepPath = (1..35).joinToString("/") { "d$it" } + "/leaf.txt"
        ZipOutputStream(FileOutputStream(deepZip)).use { zos ->
            zos.putNextEntry(ZipEntry(deepPath))
            zos.write("x".toByteArray())
            zos.closeEntry()
        }
        val deepOut = File(base, "deep_out").apply { mkdirs() }
        val deepRes = ZipUtils.extract(deepZip, deepOut)
        assertTrue(deepRes.isFailure)
        assertEquals(FileOpError.ArchiveUnsafe, (deepRes.exceptionOrNull() as FileOperationException).error)

        val ratioZip = File(base, "ratio.zip")
        val payload = ByteArray(256 * 1024) { 'A'.code.toByte() }
        ZipOutputStream(FileOutputStream(ratioZip)).use { zos ->
            zos.putNextEntry(ZipEntry("first.txt"))
            zos.write("new-file".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("bomb.txt"))
            zos.write(payload)
            zos.closeEntry()
        }
        val outDir = File(base, "ratio_out").apply { mkdirs() }
        val existing = File(outDir, "existing.txt").apply { writeText("stay-safe") }

        val ratioRes = ZipUtils.extract(
            archiveFile = ratioZip,
            destinationDir = outDir,
            maxCompressionRatio = 10.0,
            ratioCheckMinBytes = 32L * 1024L
        )
        assertTrue(ratioRes.isFailure)
        assertEquals(FileOpError.ArchiveLimitExceeded, (ratioRes.exceptionOrNull() as FileOperationException).error)
        assertEquals("stay-safe", existing.readText())
        assertFalse(File(outDir, "first.txt").exists())
        assertFalse(File(outDir, "bomb.txt").exists())
        assertFalse(File(outDir, "bomb.txt.todfiles.tmp").exists())
    }

    @Test
    fun backNavigationResolver_prioritizesContextualState() {
        assertEquals(BackAction.ClearSelection, BackNavigationResolver.resolve(true, true, false, true))
        assertEquals(BackAction.CloseSearch, BackNavigationResolver.resolve(false, true, false, true))
        assertEquals(BackAction.NavigateUpDirectory, BackNavigationResolver.resolve(false, false, false, true))
        assertEquals(BackAction.ReturnToHome, BackNavigationResolver.resolve(false, false, false, false))
        assertEquals(BackAction.ExitApp, BackNavigationResolver.resolve(false, false, true, false))
    }

    @Test
    fun audioQueueLogic_handlesRepeatModes() {
        assertEquals(1, AudioQueueLogic.nextIndex(0, 3, RepeatMode.OFF, false))
        assertNull(AudioQueueLogic.nextIndex(2, 3, RepeatMode.OFF, false))
        assertEquals(0, AudioQueueLogic.nextIndex(2, 3, RepeatMode.ALL, false))
        assertEquals(2, AudioQueueLogic.nextIndex(2, 3, RepeatMode.ONE, false))
        assertEquals(0, AudioQueueLogic.previousIndex(0, 3, 5000L, RepeatMode.OFF))
        assertEquals(2, AudioQueueLogic.previousIndex(0, 3, 1000L, RepeatMode.ALL))
    }

    @Test
    fun activeFileTracker_protectsInUseFilesFromRecovery() {
        val dir = tempFolder.newFolder("active_recover")
        val now = 2_000_000_000L
        val staleTime = now - (20L * 60L * 1000L)

        val missing = File(dir, "missing.txt")
        val orphanBak = File(dir, "missing.txt.todfiles.555.bak").apply {
            writeText("safe-backup")
            setLastModified(staleTime)
        }
        val activeTarget = File(dir, "active.txt")
        val staleTmp = File(dir, "active.txt.todfiles.tmp").apply {
            writeText("in-use-temp")
            setLastModified(staleTime)
        }

        val missingKey = ActiveFileTracker.acquire(missing)
        val activeKey = ActiveFileTracker.acquire(activeTarget)
        try {
            val touched = AtomicFileOps.recoverOrphanedArtifacts(dir, staleAgeMs = 10L * 60L * 1000L, nowMs = now)
            assertEquals(0, touched)
            assertFalse(missing.exists())
            assertTrue(orphanBak.exists())
            assertTrue(staleTmp.exists())
        } finally {
            ActiveFileTracker.release(missingKey)
            ActiveFileTracker.release(activeKey)
        }

        val touchedAfter = AtomicFileOps.recoverOrphanedArtifacts(dir, staleAgeMs = 10L * 60L * 1000L, nowMs = now)
        assertEquals(2, touchedAfter)
        assertEquals("safe-backup", missing.readText())
        assertFalse(orphanBak.exists())
        assertFalse(staleTmp.exists())
    }

    @Test
    fun atomicFileOps_recoverOrphanedArtifacts_picksNewestBackupAndRespectsAge() {
        val dir = tempFolder.newFolder("newest_bak")
        val now = 3_000_000_000L
        val staleTime = now - (20L * 60L * 1000L)

        val olderBak = File(dir, "report.pdf.todfiles.1000.bak").apply {
            writeText("older-version")
            setLastModified(staleTime)
        }
        val newerBak = File(dir, "report.pdf.todfiles.2000.bak").apply {
            writeText("newer-version")
            setLastModified(staleTime)
        }
        val freshTarget = File(dir, "fresh.txt")
        val freshBak = File(dir, "fresh.txt.todfiles.3000.bak").apply {
            writeText("live-swap")
            setLastModified(now - 1000L)
        }

        val touched = AtomicFileOps.recoverOrphanedArtifacts(dir, staleAgeMs = 10L * 60L * 1000L, nowMs = now)
        assertEquals(2, touched)
        assertEquals("newer-version", File(dir, "report.pdf").readText())
        assertFalse(olderBak.exists())
        assertFalse(newerBak.exists())
        // Fresh backup must NOT be prematurely restored.
        assertFalse(freshTarget.exists())
        assertTrue(freshBak.exists())
    }

    @Test
    fun atomicFileOps_verifyCopiedTree_detectsSameSizeContentCorruption() {
        val srcDir = tempFolder.newFolder("corrupt_src")
        val dstDir = tempFolder.newFolder("corrupt_dst")
        File(srcDir, "payload.bin").writeBytes(ByteArray(256) { 'A'.code.toByte() })
        File(dstDir, "payload.bin").writeBytes(ByteArray(256) { 'B'.code.toByte() })

        assertTrue(AtomicFileOps.verifyCopiedTree(srcDir, dstDir, adaptiveContentCheck = false))
        assertFalse(AtomicFileOps.verifyCopiedTree(srcDir, dstDir, adaptiveContentCheck = true))
    }

    @Test
    fun zipUtils_extractRollbackRestoresOverwrittenPreExistingFiles() {
        val base = tempFolder.newFolder("rollback_overwrite")
        val zipFile = File(base, "partial_fail.zip")
        val firstPayload = ByteArray(100) { 'N'.code.toByte() }
        val secondPayload = ByteArray(500) { 'Z'.code.toByte() }
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("a.txt"))
            zos.write(firstPayload)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("b.txt"))
            zos.write(secondPayload)
            zos.closeEntry()
        }

        val outDir = File(base, "out").apply { mkdirs() }
        val existingA = File(outDir, "a.txt").apply { writeText("original-v1") }

        val result = ZipUtils.extract(
            archiveFile = zipFile,
            destinationDir = outDir,
            maxTotalBytes = 200L,
            maxEntryBytes = 200L
        )
        assertTrue(result.isFailure)
        assertEquals(FileOpError.ArchiveLimitExceeded, (result.exceptionOrNull() as FileOperationException).error)
        assertEquals("original-v1", existingA.readText())
        assertFalse(File(outDir, "b.txt").exists())
        val leftoverArtifacts = outDir.listFiles().orEmpty().filter {
            it.name.contains(".todfiles.")
        }
        assertTrue("Expected no leftover artifacts, got: $leftoverArtifacts", leftoverArtifacts.isEmpty())
    }

    @Test
    fun zipUtils_extractGzipRoundTripAndLimits() {
        val base = tempFolder.newFolder("gzip_test")
        val gzFile = File(base, "notes.txt.gz")
        val content = "TodFiles GZIP native stream ".repeat(50)
        GZIPOutputStream(FileOutputStream(gzFile)).use { gzos ->
            gzos.write(content.toByteArray())
        }

        val outDir = File(base, "out").apply { mkdirs() }
        val extracted = ZipUtils.extractGzip(gzFile, outDir).getOrThrow()
        assertEquals("notes.txt", extracted.name)
        assertEquals(content, extracted.readText())

        val limitedOut = File(base, "limited").apply { mkdirs() }
        val limitedRes = ZipUtils.extractGzip(
            gzFile = gzFile,
            destinationDir = limitedOut,
            limits = ZipLimits(maxTotalBytes = 64L, maxEntryBytes = 64L)
        )
        assertTrue(limitedRes.isFailure)
        assertEquals(FileOpError.ArchiveLimitExceeded, (limitedRes.exceptionOrNull() as FileOperationException).error)
        assertFalse(File(limitedOut, "notes.txt").exists())
        assertFalse(File(limitedOut, "notes.txt.todfiles.tmp").exists())
    }

    @Test
    fun zipUtils_computeAdaptiveLimits_boundsValuesSafely() {
        val dir = tempFolder.newFolder("adaptive_limits")
        val limits = ZipUtils.computeAdaptiveLimits(dir)
        val minBytes = 16L * 1024L * 1024L
        val maxTotalCap = 16L * 1024L * 1024L * 1024L
        assertTrue(limits.maxTotalBytes >= minBytes)
        assertTrue(limits.maxEntryBytes <= limits.maxTotalBytes)
        assertTrue(limits.maxTotalBytes <= maxTotalCap)
    }

    @Test
    fun atomicFileOps_fullVerifyCatchesCorruptionOutsideSamplingWindows() {
        val dir = tempFolder.newFolder("full_verify_5mb")
        val fiveMb = 5 * 1024 * 1024
        val data = ByteArray(fiveMb) { (it % 251).toByte() }
        val src = File(dir, "large_src.bin").apply { writeBytes(data) }
        val tempDest = File(dir, "large_dst.bin.todfiles.tmp")
        val dest = File(dir, "large_dst.bin")

        val (snapshot, sha256) = AtomicFileOps.copyFileWithSha256(src, tempDest)
        assertTrue(AtomicFileOps.verifyFileFullSha256(tempDest, sha256))
        AtomicFileOps.replaceAtomically(tempDest, dest)

        // Flip 1 byte at 1 MB — strictly outside head (0..64KB), mid (~2.5MB +-32KB), tail (end-64KB..end).
        java.io.RandomAccessFile(dest, "rw").use { raf ->
            raf.seek(1L * 1024L * 1024L)
            val original = raf.readByte()
            raf.seek(1L * 1024L * 1024L)
            raf.writeByte(original.toInt() xor 0xFF)
        }

        // Non-destructive sampled check misses the 1-byte flip outside its windows.
        assertTrue(AtomicFileOps.verifyCopiedTree(src, dest, adaptiveContentCheck = true))
        // Full streaming SHA-256 catches the corruption and prevents deleting src.
        assertFalse(AtomicFileOps.verifyFileFullSha256(dest, sha256))
        val records = listOf(AtomicFileOps.VerifiedCopyRecord(src, dest, snapshot, sha256))
        assertFalse(AtomicFileOps.verifyCopiedTreeFull(src, dest, records))
        assertTrue(src.exists())
    }

    @Test
    fun atomicFileOps_verifyCopiedTreeFull_detectsConcurrentSourceChange() {
        val dir = tempFolder.newFolder("concurrent_src")
        val src = File(dir, "doc.bin").apply {
            writeBytes(ByteArray(2048) { it.toByte() })
            setLastModified(1_000_000L)
        }
        val tmp = File(dir, "doc_copy.bin.todfiles.tmp")
        val dst = File(dir, "doc_copy.bin")
        val (snapshot, sha256) = AtomicFileOps.copyFileWithSha256(src, tmp)
        AtomicFileOps.replaceAtomically(tmp, dst)

        val records = listOf(AtomicFileOps.VerifiedCopyRecord(src, dst, snapshot, sha256))
        assertTrue(AtomicFileOps.verifyCopiedTreeFull(src, dst, records))

        // Simulate concurrent source edit (mtime + content change).
        src.setLastModified(2_000_000L)
        assertFalse(AtomicFileOps.verifyCopiedTreeFull(src, dst, records))
    }

    @Test
    fun atomicFileOps_verifyCopiedTreeFull_rejectsNewFileAddedToSourceDir() {
        val srcDir = tempFolder.newFolder("dir_src")
        val dstDir = tempFolder.newFolder("dir_dst")
        val srcA = File(srcDir, "a.txt").apply { writeText("alpha") }
        val tmpA = File(dstDir, "a.txt.todfiles.tmp")
        val dstA = File(dstDir, "a.txt")
        val (snapA, shaA) = AtomicFileOps.copyFileWithSha256(srcA, tmpA)
        AtomicFileOps.replaceAtomically(tmpA, dstA)

        val records = listOf(AtomicFileOps.VerifiedCopyRecord(srcA, dstA, snapA, shaA))
        assertTrue(AtomicFileOps.verifyCopiedTreeFull(srcDir, dstDir, records))

        // Concurrent addition of a new file inside source directory must block deletion.
        File(srcDir, "b.txt").writeText("new-concurrent-file")
        assertFalse(AtomicFileOps.verifyCopiedTreeFull(srcDir, dstDir, records))
    }
}
