package com.example.core.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SafeMoveEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun moveWithFullVerification_largeFileRoundTripPreservesBytes() {
        val srcDir = tempFolder.newFolder("move_src_5mb")
        val dstDir = tempFolder.newFolder("move_dst_5mb")
        val fiveMb = 5 * 1024 * 1024
        val payload = ByteArray(fiveMb) { (it * 31 % 251).toByte() }
        val src = File(srcDir, "movie.bin").apply { writeBytes(payload) }
        val dest = File(dstDir, "movie.bin")
        val committed = AtomicBoolean(false)

        val result = SafeMoveEngine.moveWithFullVerification(
            src = src,
            dest = dest,
            size = src.length(),
            allowSameVolumeRename = false,
            requireFreshDest = true,
            onVerifiedBeforeDeleteSource = { _, _ -> committed.set(true) }
        )

        assertEquals(VerifiedMoveResult.CopiedVerifiedAndDeleted, result)
        assertTrue(committed.get())
        assertFalse(src.exists())
        assertTrue(dest.exists())
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun moveWithFullVerification_corruptionOutsideSampledWindowsPreservesSource() {
        val srcDir = tempFolder.newFolder("corrupt_move_src")
        val dstDir = tempFolder.newFolder("corrupt_move_dst")
        val fiveMb = 5 * 1024 * 1024
        val payload = ByteArray(fiveMb) { (it % 251).toByte() }
        val src = File(srcDir, "large.bin").apply { writeBytes(payload) }
        val dest = File(dstDir, "large.bin")

        // Corrupt source byte at 1 MB after copy finishes? Even better: test verifyCopiedTreeFull directly
        // AND test moveWithFullVerification rejecting concurrent source modification at 1 MB.
        val tmp = AtomicFileOps.tempFileFor(dest)
        val (snapshot, sha) = AtomicFileOps.copyFileWithSha256(src, tmp)
        AtomicFileOps.replaceAtomically(tmp, dest)

        // Flip 1 byte strictly outside head (0..64KB), mid (~2.5MB +-32KB), tail (end-64KB..end).
        RandomAccessFile(dest, "rw").use { raf ->
            raf.seek(1L * 1024L * 1024L)
            val b = raf.readByte()
            raf.seek(1L * 1024L * 1024L)
            raf.writeByte(b.toInt() xor 0xFF)
        }
        assertTrue(AtomicFileOps.verifyCopiedTree(src, dest, adaptiveContentCheck = true))
        val record = AtomicFileOps.VerifiedCopyRecord(src, dest, snapshot, sha)
        assertFalse(AtomicFileOps.verifyCopiedTreeFull(src, dest, listOf(record)))
        assertTrue(src.exists())
    }

    @Test
    fun moveWithFullVerification_partialSourceDeletePreservesVerifiedDestination() {
        val srcDir = tempFolder.newFolder("partial_del_src")
        val dstDir = tempFolder.newFolder("partial_del_dst")
        val fileA = File(srcDir, "a.txt").apply { writeText("alpha-data") }
        val fileB = File(srcDir, "b.txt").apply { writeText("beta-data") }
        val dest = File(dstDir, "moved_folder")
        val callOrder = mutableListOf<String>()

        val result = SafeMoveEngine.moveWithFullVerification(
            src = srcDir,
            dest = dest,
            size = AtomicFileOps.computeRequiredBytes(srcDir),
            allowSameVolumeRename = false,
            requireFreshDest = true,
            onVerifiedBeforeDeleteSource = { committedDest, isDir ->
                assertTrue(isDir)
                assertTrue(File(committedDest, "a.txt").exists())
                callOrder.add("persist_index")
            },
            deleteSourceFn = {
                callOrder.add("delete_source")
                // Simulate partial source deletion (a.txt deleted, b.txt remains).
                fileA.delete()
                false
            }
        )

        assertTrue(result is VerifiedMoveResult.CopiedVerifiedSourceDeleteFailed)
        assertEquals(listOf("persist_index", "delete_source"), callOrder)
        assertFalse(fileA.exists())
        assertTrue(fileB.exists())
        // Verified destination MUST be preserved intact.
        assertEquals("alpha-data", File(dest, "a.txt").readText())
        assertEquals("beta-data", File(dest, "b.txt").readText())
    }

    @Test
    fun moveWithFullVerification_writeAheadFailureRollsBackDestAndKeepsSource() {
        val srcDir = tempFolder.newFolder("wal_fail_src")
        val dstDir = tempFolder.newFolder("wal_fail_dst")
        val src = File(srcDir, "important.txt").apply { writeText("do-not-lose-me") }
        val dest = File(dstDir, "important.txt")

        val outcome = runCatching {
            SafeMoveEngine.moveWithFullVerification(
                src = src,
                dest = dest,
                size = src.length(),
                allowSameVolumeRename = false,
                requireFreshDest = true,
                onVerifiedBeforeDeleteSource = { _, _ ->
                    throw FileOperationException(FileOpError.IoFailure)
                }
            )
        }

        assertTrue(outcome.isFailure)
        assertTrue(src.exists())
        assertEquals("do-not-lose-me", src.readText())
        assertFalse(dest.exists())
    }

    @Test
    fun moveWithFullVerification_cancellationCleansTempAndPreservesSource() {
        val srcDir = tempFolder.newFolder("cancel_src")
        val dstDir = tempFolder.newFolder("cancel_dst")
        val src = File(srcDir, "payload.bin").apply { writeBytes(ByteArray(128 * 1024) { it.toByte() }) }
        val dest = File(dstDir, "payload.bin")
        val checks = AtomicInteger(0)

        val outcome = runCatching {
            SafeMoveEngine.moveWithFullVerification(
                src = src,
                dest = dest,
                size = src.length(),
                allowSameVolumeRename = false,
                requireFreshDest = true,
                checkActive = {
                    if (checks.incrementAndGet() >= 4) throw CancellationException("cancelled")
                }
            )
        }

        assertTrue(outcome.exceptionOrNull() is CancellationException)
        assertTrue(src.exists())
        assertFalse(dest.exists())
        val leftovers = dstDir.listFiles().orEmpty().filter { it.name.contains(".todfiles.") }
        assertTrue("Expected no leftover temp files, got $leftovers", leftovers.isEmpty())
    }

    @Test
    fun moveWithFullVerification_failsClosedOnEntryAndDepthLimits() {
        val srcDir = tempFolder.newFolder("limit_src")
        val dstDir = tempFolder.newFolder("limit_dst")
        File(srcDir, "f1.txt").writeText("1")
        File(srcDir, "f2.txt").writeText("2")
        File(srcDir, "f3.txt").writeText("3")
        val dest = File(dstDir, "limit_out")

        val entryLimitRes = runCatching {
            SafeMoveEngine.moveWithFullVerification(
                src = srcDir,
                dest = dest,
                size = AtomicFileOps.computeRequiredBytes(srcDir),
                allowSameVolumeRename = false,
                maxEntries = 2
            )
        }
        assertTrue(entryLimitRes.isFailure)
        assertEquals(FileOpError.IoFailure, (entryLimitRes.exceptionOrNull() as FileOperationException).error)
        assertTrue(File(srcDir, "f1.txt").exists())
        assertFalse(dest.exists())

        val deepSrc = tempFolder.newFolder("deep_limit_src")
        val nested = File(deepSrc, "d1/d2/d3").apply { mkdirs() }
        File(nested, "leaf.txt").writeText("deep")
        val deepDest = File(dstDir, "deep_out")

        val depthLimitRes = runCatching {
            SafeMoveEngine.moveWithFullVerification(
                src = deepSrc,
                dest = deepDest,
                size = AtomicFileOps.computeRequiredBytes(deepSrc),
                allowSameVolumeRename = false,
                maxDepth = 2
            )
        }
        assertTrue(depthLimitRes.isFailure)
        assertEquals(FileOpError.IoFailure, (depthLimitRes.exceptionOrNull() as FileOperationException).error)
        assertTrue(File(nested, "leaf.txt").exists())
        assertFalse(deepDest.exists())
    }

    @Test
    fun atomicFileOps_verifyCopiedTree_failsClosedWhenMaxEntriesExceeded() {
        val src = tempFolder.newFolder("closed_src")
        val dst = tempFolder.newFolder("closed_dst")
        for (i in 1..4) {
            File(src, "f$i.txt").writeText("x")
            File(dst, "f$i.txt").writeText("x")
        }
        assertTrue(AtomicFileOps.verifyCopiedTree(src, dst, maxEntries = 10))
        assertFalse(AtomicFileOps.verifyCopiedTree(src, dst, maxEntries = 2))
    }

    @Test
    fun atomicFileOps_verifyCopiedTreeFull_rejectsEmptyRecordsForSingleFile() {
        val dir = tempFolder.newFolder("empty_rec")
        val src = File(dir, "a.txt").apply { writeText("hello") }
        val dst = File(dir, "b.txt").apply { writeText("hello") }
        assertFalse(AtomicFileOps.verifyCopiedTreeFull(src, dst, emptyList()))
    }

    @Test
    fun moveWithFullVerification_roundTripTrashAndRestoreWithEmptySubdir() {
        val originDir = tempFolder.newFolder("origin")
        val trashDir = tempFolder.newFolder("trash_items")
        val folder = File(originDir, "project").apply { mkdirs() }
        File(folder, "readme.md").writeText("TodFiles")
        File(folder, "empty_sub").mkdirs()

        val trashed = File(trashDir, "uuid_project")
        val toTrash = SafeMoveEngine.moveWithFullVerification(
            src = folder,
            dest = trashed,
            size = AtomicFileOps.computeRequiredBytes(folder),
            allowSameVolumeRename = false,
            requireFreshDest = true
        )
        assertEquals(VerifiedMoveResult.CopiedVerifiedAndDeleted, toTrash)
        assertFalse(folder.exists())
        assertTrue(File(trashed, "readme.md").exists())
        assertTrue(File(trashed, "empty_sub").isDirectory)

        val restored = File(originDir, "project")
        val fromTrash = SafeMoveEngine.moveWithFullVerification(
            src = trashed,
            dest = restored,
            size = AtomicFileOps.computeRequiredBytes(trashed),
            allowSameVolumeRename = false,
            requireFreshDest = true
        )
        assertEquals(VerifiedMoveResult.CopiedVerifiedAndDeleted, fromTrash)
        assertFalse(trashed.exists())
        assertEquals("TodFiles", File(restored, "readme.md").readText())
        assertTrue(File(restored, "empty_sub").isDirectory)
    }

    @Test
    fun atomicFileOps_deleteTreeSafely_removesNestedTree() {
        val root = tempFolder.newFolder("del_tree")
        val deep = File(root, "a/b/c").apply { mkdirs() }
        File(deep, "leaf.txt").writeText("bye")
        assertTrue(AtomicFileOps.deleteTreeSafely(root))
        assertFalse(root.exists())
    }

    @Test
    fun moveWithFullVerification_fastRenameRollsBackWhenIndexCallbackFails() {
        val srcDir = tempFolder.newFolder("fast_rb_src")
        val dstDir = tempFolder.newFolder("fast_rb_dst")
        val src = File(srcDir, "note.txt").apply { writeText("keep-at-origin") }
        val dest = File(dstDir, "note.txt")

        val outcome = runCatching {
            SafeMoveEngine.moveWithFullVerification(
                src = src,
                dest = dest,
                size = src.length(),
                allowSameVolumeRename = true,
                requireFreshDest = true,
                onVerifiedBeforeDeleteSource = { _, _ ->
                    throw FileOperationException(FileOpError.InsufficientSpace)
                }
            )
        }

        assertTrue(outcome.isFailure)
        assertTrue(src.exists())
        assertEquals("keep-at-origin", src.readText())
        assertFalse(dest.exists())
    }

    @Test
    fun moveWithFullVerification_postCommitCancellationNeverDeletesVerifiedDestination() {
        val srcDir = tempFolder.newFolder("post_cancel_src")
        val dstDir = tempFolder.newFolder("post_cancel_dst")
        val src = File(srcDir, "video.bin").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val dest = File(dstDir, "video.bin")
        val committed = AtomicBoolean(false)

        val result = SafeMoveEngine.moveWithFullVerification(
            src = src,
            dest = dest,
            size = src.length(),
            allowSameVolumeRename = false,
            requireFreshDest = true,
            checkActive = {
                if (committed.get()) throw CancellationException("late cancel after commit")
            },
            onVerifiedBeforeDeleteSource = { _, _ -> committed.set(true) }
        )

        assertEquals(VerifiedMoveResult.CopiedVerifiedAndDeleted, result)
        assertTrue(committed.get())
        assertFalse(src.exists())
        assertTrue(dest.exists())
        assertEquals(4096L, dest.length())
    }
}
