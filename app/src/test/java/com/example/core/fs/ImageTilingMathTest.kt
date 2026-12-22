package com.example.core.fs

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ImageTilingMathTest {

    @Test
    fun exifTransform_mapsAllEightOrientationsAndDisplaySize() {
        assertEquals(ExifTransform.NORMAL, ExifTransform.fromExifTag(1))
        assertEquals(ExifTransform.FLIP_HORIZONTAL, ExifTransform.fromExifTag(2))
        assertEquals(ExifTransform.ROTATE_180, ExifTransform.fromExifTag(3))
        assertEquals(ExifTransform.FLIP_VERTICAL, ExifTransform.fromExifTag(4))
        assertEquals(ExifTransform.TRANSPOSE, ExifTransform.fromExifTag(5))
        assertEquals(ExifTransform.ROTATE_90, ExifTransform.fromExifTag(6))
        assertEquals(ExifTransform.TRANSVERSE, ExifTransform.fromExifTag(7))
        assertEquals(ExifTransform.ROTATE_270, ExifTransform.fromExifTag(8))
        assertEquals(ExifTransform.NORMAL, ExifTransform.fromExifTag(99))

        val srcW = 1000
        val srcH = 600
        assertEquals(1000 to 600, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.NORMAL))
        assertEquals(1000 to 600, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.FLIP_HORIZONTAL))
        assertEquals(1000 to 600, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.ROTATE_180))
        assertEquals(1000 to 600, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.FLIP_VERTICAL))
        assertEquals(600 to 1000, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.TRANSPOSE))
        assertEquals(600 to 1000, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.ROTATE_90))
        assertEquals(600 to 1000, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.TRANSVERSE))
        assertEquals(600 to 1000, ImageTilingMath.sourceToDisplaySize(srcW, srcH, ExifTransform.ROTATE_270))
    }

    @Test
    fun displayToSourceRect_transformsAsymmetricRectForAllEightOrientations() {
        val srcW = 1000
        val srcH = 600
        val rect = IntRectBox(left = 0, top = 0, right = 100, bottom = 50)

        // Tag 1 NORMAL: same top-left region
        assertEquals(
            IntRectBox(0, 0, 100, 50),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.NORMAL)
        )
        // Tag 2 FLIP_HORIZONTAL: mirrored X
        assertEquals(
            IntRectBox(900, 0, 1000, 50),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.FLIP_HORIZONTAL)
        )
        // Tag 3 ROTATE_180: bottom-right corner
        assertEquals(
            IntRectBox(900, 550, 1000, 600),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.ROTATE_180)
        )
        // Tag 4 FLIP_VERTICAL: bottom-left corner
        assertEquals(
            IntRectBox(0, 550, 100, 600),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.FLIP_VERTICAL)
        )
        // Tag 5 TRANSPOSE (u,v) -> (v,u): top-left display [0..100, 0..50] maps to [0..50, 0..100]
        assertEquals(
            IntRectBox(0, 0, 50, 100),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.TRANSPOSE)
        )
        // Tag 6 ROTATE_90 CW: top-left display [0..100, 0..50] maps to bottom-left source [0..50, 500..600]
        assertEquals(
            IntRectBox(0, 500, 50, 600),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.ROTATE_90)
        )
        // Tag 7 TRANSVERSE (u,v) -> (H-v,W-u): top-left display [0..100, 0..50] maps to [950..1000, 500..600]
        assertEquals(
            IntRectBox(950, 500, 1000, 600),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.TRANSVERSE)
        )
        // Tag 8 ROTATE_270 CW: top-left display [0..100, 0..50] maps to top-right source [950..1000, 0..100]
        assertEquals(
            IntRectBox(950, 0, 1000, 100),
            ImageTilingMath.displayToSourceRect(rect, srcW, srcH, ExifTransform.ROTATE_270)
        )

        // All 8 transforms must produce valid non-empty rects contained strictly in [0..srcW, 0..srcH].
        for (t in ExifTransform.entries) {
            val mapped = ImageTilingMath.displayToSourceRect(IntRectBox(20, 30, 220, 190), srcW, srcH, t)
            assertFalse("Expected non-empty rect for $t", mapped.isEmpty)
            assertTrue("Bounds invalid for $t: $mapped", mapped.left >= 0 && mapped.top >= 0 && mapped.right <= srcW && mapped.bottom <= srcH)
        }
    }

    @Test
    fun fileTypeClassifier_supportsAvifAndExistingImageFormats() {
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("photo.avif", false))
        assertEquals("image/avif", FileTypeClassifier.mimeTypeFor("photo.AVIF"))
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("a.jpg", false))
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("a.heic", false))
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("a.webp", false))
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("a.gif", false))
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("a.svg", false))
        assertEquals(FileKind.IMAGE, FileTypeClassifier.classify("a.dng", false))
        assertEquals("image/heif", FileTypeClassifier.mimeTypeFor("shot.heic"))
        assertEquals("image/svg+xml", FileTypeClassifier.mimeTypeFor("icon.svg"))
    }

    @Test
    fun planVisibleTiles_prioritizesCenterAndClipsToBounds() {
        assertTrue(
            ImageTilingMath.planVisibleTiles(
                srcW = 2000,
                srcH = 2000,
                transform = ExifTransform.NORMAL,
                visibleDisplayRect = IntRectBox(100, 100, 100, 500),
                sampleSize = 1
            ).isEmpty()
        )

        val tiles = ImageTilingMath.planVisibleTiles(
            srcW = 2200,
            srcH = 1800,
            transform = ExifTransform.NORMAL,
            visibleDisplayRect = IntRectBox(0, 0, 2500, 2000),
            sampleSize = 1,
            baseTilePx = 512,
            maxTiles = 24
        )
        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.size <= 24)
        for (i in 1 until tiles.size) {
            assertTrue(
                "Expected ascending priority distance at $i",
                tiles[i - 1].priorityDistance <= tiles[i].priorityDistance
            )
        }
        for (tile in tiles) {
            assertTrue(tile.displayRect.right <= 2200)
            assertTrue(tile.displayRect.bottom <= 1800)
            assertTrue(tile.sourceRect.right <= 2200)
            assertTrue(tile.sourceRect.bottom <= 1800)
            assertFalse(tile.sourceRect.isEmpty)
        }
    }

    @Test
    fun adaptiveMaxZoomAndClampPanOffset_preventEmptyGaps() {
        val (x0, y0) = ImageTilingMath.clampPanOffset(
            panX = 250f,
            panY = -180f,
            scale = 1f,
            fitContentW = 1000f,
            fitContentH = 800f,
            viewW = 1000f,
            viewH = 1200f
        )
        assertEquals(0f, x0, 0.001f)
        assertEquals(0f, y0, 0.001f)

        val (x1, y1) = ImageTilingMath.clampPanOffset(
            panX = 1000f,
            panY = -1000f,
            scale = 2f,
            fitContentW = 1000f,
            fitContentH = 800f,
            viewW = 1000f,
            viewH = 1200f
        )
        // scaledW=2000 vs viewW=1000 -> maxX=500; scaledH=1600 vs viewH=1200 -> maxY=200
        assertEquals(500f, x1, 0.001f)
        assertEquals(-200f, y1, 0.001f)

        val hiResMax = ImageTilingMath.computeAdaptiveMaxZoom(8000, 6000, 1080, 1920, 2.5f)
        val smallMax = ImageTilingMath.computeAdaptiveMaxZoom(400, 300, 1080, 1920, 2.5f)
        assertTrue(hiResMax > smallMax)
        assertTrue(hiResMax in 4f..12f)
        assertEquals(4f, smallMax, 0.001f)
    }

    @Test
    fun singleFlightGate_deduplicatesConcurrentRequests() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val gate = SingleFlightGate<String, String>(scope)
            val invocations = AtomicInteger(0)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()

            val jobs = (1..3).map {
                async(Dispatchers.Default) {
                    gate.awaitOrLaunch("thumb:1") {
                        invocations.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                        "bitmap-ok"
                    }
                }
            }
            started.await()
            delay(30)
            release.complete(Unit)
            val results = jobs.map { it.await() }
            assertEquals(1, invocations.get())
            assertEquals(listOf("bitmap-ok", "bitmap-ok", "bitmap-ok"), results)
            assertEquals(0, gate.activeCount())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun singleFlightGate_survivesSingleWaiterCancelAndCancelsWhenAllLeave() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val gate = SingleFlightGate<String, String>(scope)

            // Scenario A: 2 waiters, cancel 1 -> waiter 2 still succeeds.
            val startedA = CompletableDeferred<Unit>()
            val releaseA = CompletableDeferred<Unit>()
            val job1 = async(Dispatchers.Default) {
                gate.awaitOrLaunch("kA") {
                    startedA.complete(Unit)
                    releaseA.await()
                    "survived"
                }
            }
            startedA.await()
            val job2 = async(Dispatchers.Default) {
                gate.awaitOrLaunch("kA") {
                    error("Loader must not run twice")
                }
            }
            delay(25)
            job1.cancel()
            job1.join()
            assertEquals(1, gate.activeCount())
            releaseA.complete(Unit)
            assertEquals("survived", job2.await())
            assertEquals(0, gate.activeCount())

            // Scenario B: 1 waiter, cancel it -> underlying loader is cancelled and cleaned up.
            val startedB = CompletableDeferred<Unit>()
            val loaderCancelled = AtomicBoolean(false)
            val soloJob = async(Dispatchers.Default) {
                gate.awaitOrLaunch("kB") {
                    startedB.complete(Unit)
                    try {
                        delay(10_000)
                        "never"
                    } finally {
                        loaderCancelled.set(true)
                    }
                }
            }
            startedB.await()
            assertEquals(1, gate.activeCount())
            soloJob.cancel()
            soloJob.join()
            delay(50)
            assertTrue("Expected underlying loader to be cancelled", loaderCancelled.get())
            assertEquals(0, gate.activeCount())
        } finally {
            scope.cancel()
        }
    }
}
