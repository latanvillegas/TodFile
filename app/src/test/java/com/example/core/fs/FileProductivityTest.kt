package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FileProductivityTest {

    private val nowMs = 1_760_000_000_000L
    private val dayMs = 24L * 60L * 60L * 1000L

    private fun item(
        name: String,
        parent: String = "/storage/Docs",
        isDir: Boolean = false,
        size: Long = 1024L,
        modified: Long = nowMs,
        hidden: Boolean = name.startsWith(".")
    ): FileItem = FileItem(
        path = "$parent/$name",
        name = name,
        isDirectory = isDir,
        size = size,
        lastModified = modified,
        kind = FileTypeClassifier.classify(name, isDir),
        isHidden = hidden
    )

    // -------------------- P0: SearchMatcher --------------------

    @Test
    fun searchMatchesPartialAndExactNames() {
        val f = item("Report_2026_Final.pdf")
        assertTrue(SearchMatcher.matches(f, SearchFilter(query = "2026"), nowMs))
        assertFalse(SearchMatcher.matches(f, SearchFilter(query = "2026", exactName = true), nowMs))
        assertTrue(SearchMatcher.matches(f, SearchFilter(query = "report_2026_final.pdf", exactName = true), nowMs))
    }

    @Test
    fun searchRespectsHiddenToggle() {
        val h = item(".secret.txt")
        assertFalse(SearchMatcher.matches(h, SearchFilter(query = "secret", includeHidden = false), nowMs))
        assertTrue(SearchMatcher.matches(h, SearchFilter(query = "secret", includeHidden = true), nowMs))
    }

    @Test
    fun searchFiltersByExtensionAndCategoryCombined() {
        val pdf = item("invoice.pdf", size = 2L * 1024L * 1024L)
        val jpg = item("photo.jpg", size = 2L * 1024L * 1024L)
        val filter = SearchFilter(
            extension = "pdf, docx",
            category = FileKind.DOCUMENT,
            sizePreset = SizeFilterPreset.MEDIUM
        )
        assertTrue(SearchMatcher.matches(pdf, filter, nowMs))
        assertFalse(SearchMatcher.matches(jpg, filter, nowMs))
    }

    @Test
    fun searchFiltersByDatePresetsAndSizeEmpty() {
        val empty = item("zero.log", size = 0L, modified = nowMs - (200L * dayMs))
        val recent = item("fresh.log", size = 500L, modified = nowMs - (2L * dayMs))

        assertTrue(SearchMatcher.matches(empty, SearchFilter(sizePreset = SizeFilterPreset.EMPTY), nowMs))
        assertFalse(SearchMatcher.matches(recent, SearchFilter(sizePreset = SizeFilterPreset.EMPTY), nowMs))

        assertTrue(SearchMatcher.matches(empty, SearchFilter(datePreset = DateFilterPreset.OLDER_THAN_180_DAYS), nowMs))
        assertFalse(SearchMatcher.matches(recent, SearchFilter(datePreset = DateFilterPreset.OLDER_THAN_180_DAYS), nowMs))

        assertTrue(SearchMatcher.matches(recent, SearchFilter(datePreset = DateFilterPreset.LAST_7_DAYS), nowMs))
        assertFalse(SearchMatcher.matches(empty, SearchFilter(datePreset = DateFilterPreset.LAST_7_DAYS), nowMs))
    }

    @Test
    fun searchHistoryDeduplicatesAndCaps() {
        val initial = (1..15).map { "term_$it" }
        val updated = SearchMatcher.recordHistory(initial, "TERM_3", maxItems = 15)
        assertEquals(15, updated.size)
        assertEquals("TERM_3", updated.first())
        assertEquals(1, updated.count { it.equals("term_3", ignoreCase = true) })
    }

    // -------------------- P1: BatchRenamePlanner --------------------

    @Test
    fun batchRenameAppliesPrefixSuffixNumberingAndPreservesExt() {
        val items = listOf(item("alpha.jpg"), item("beta.jpg"))
        val spec = BatchRenameSpec(
            prefix = "img_",
            suffix = "_edit",
            useNumbering = true,
            startNumber = 5,
            numberPadding = 3,
            numberSeparator = "-",
            preserveExtension = true
        )
        val previews = BatchRenamePlanner.buildPreview(items, spec)
        assertFalse(BatchRenamePlanner.hasBlockingErrors(previews))
        assertEquals("img_alpha_edit-005.jpg", previews[0].proposedName)
        assertEquals("img_beta_edit-006.jpg", previews[1].proposedName)
    }

    @Test
    fun batchRenameAppliesCaseTransformAndFindReplace() {
        val items = listOf(item("my_old_photo.PNG"))
        val lower = BatchRenamePlanner.buildPreview(
            items,
            BatchRenameSpec(findText = "old", replaceText = "new", caseTransform = CaseTransform.UPPER, preserveExtension = true)
        )
        assertEquals("MY_NEW_PHOTO.PNG", lower.first().proposedName)

        val title = BatchRenamePlanner.buildPreview(
            listOf(item("summer_trip_day.txt")),
            BatchRenameSpec(caseTransform = CaseTransform.TITLE, preserveExtension = true)
        )
        assertEquals("Summer_Trip_Day.txt", title.first().proposedName)
    }

    @Test
    fun batchRenameDetectsInvalidEmptyDuplicateAndExistingCollisions() {
        val invalid = BatchRenamePlanner.buildPreview(
            listOf(item("a.txt")),
            BatchRenameSpec(prefix = "bad/name_")
        )
        assertEquals(BatchRenameError.INVALID_NAME, invalid.first().error)

        val trailingDot = BatchRenamePlanner.buildPreview(
            listOf(item("only")),
            BatchRenameSpec(suffix = ".", preserveExtension = false)
        )
        assertEquals(BatchRenameError.INVALID_NAME, trailingDot.first().error)

        val trulyEmpty = BatchRenamePlanner.buildPreview(
            listOf(item("only")),
            BatchRenameSpec(findText = "only", replaceText = "", preserveExtension = false)
        )
        assertEquals(BatchRenameError.EMPTY_NAME, trulyEmpty.first().error)

        val dup = BatchRenamePlanner.buildPreview(
            listOf(item("a.txt"), item("b.txt")),
            BatchRenameSpec(findText = "a", replaceText = "b")
        )
        assertEquals(BatchRenameError.DUPLICATE_TARGET, dup[0].error)
        assertEquals(BatchRenameError.DUPLICATE_TARGET, dup[1].error)

        val existing = BatchRenamePlanner.buildPreview(
            items = listOf(item("a.txt")),
            spec = BatchRenameSpec(findText = "a", replaceText = "taken"),
            existingNamesByParent = mapOf("/storage/Docs" to setOf("a.txt", "taken.txt"))
        )
        assertEquals(BatchRenameError.COLLISION_EXISTING, existing.first().error)
    }

    @Test
    fun batchRenameHandlesSwapAndCaseOnlyWithTwoPhaseStaging() {
        // Case-only rename: foo.txt -> Foo.txt
        val caseItems = listOf(item("foo.txt"))
        val casePreviews = BatchRenamePlanner.buildPreview(
            caseItems,
            BatchRenameSpec(caseTransform = CaseTransform.TITLE, preserveExtension = true),
            existingNamesByParent = mapOf("/storage/Docs" to setOf("foo.txt"))
        )
        assertNull(casePreviews.first().error)
        assertTrue(casePreviews.first().isCaseOnlyChange)
        val casePlan = BatchRenamePlanner.buildExecutionPlan(casePreviews)
        assertEquals(1, casePlan.size)
        assertTrue(casePlan.first().needsTwoPhase)

        // Swap: a.txt -> b.txt, b.txt -> a.txt (constructed directly as preview items)
        val swapPreviews = listOf(
            BatchRenamePreviewItem("/storage/Docs/a.txt", "a.txt", "b.txt", isDirectory = false),
            BatchRenamePreviewItem("/storage/Docs/b.txt", "b.txt", "a.txt", isDirectory = false)
        )
        val swapPlan = BatchRenamePlanner.buildExecutionPlan(swapPreviews)
        assertEquals(2, swapPlan.size)
        assertTrue(swapPlan.all { it.needsTwoPhase })
    }

    // -------------------- P2: SelectionHelper & BatchOperationSummary --------------------

    @Test
    fun selectionHelperComputesStatsInvertAndFilters() {
        val list = listOf(
            item("a.jpg", size = 100L),
            item("b.JPG", size = 250L),
            item("c.mp4", size = 500L),
            item("Sub", isDir = true, size = 0L)
        )
        val sel = setOf(list[0].path, list[3].path)
        val stats = SelectionHelper.computeStats(list, sel)
        assertEquals(2, stats.count)
        assertEquals(100L, stats.totalBytes)
        assertEquals(1, stats.fileCount)
        assertEquals(1, stats.folderCount)

        val inverted = SelectionHelper.invert(list.map { it.path }, sel)
        assertEquals(setOf(list[1].path, list[2].path), inverted)

        assertEquals(setOf(list[0].path, list[1].path), SelectionHelper.selectByExtension(list, ".jpg"))
        assertEquals(setOf(list[2].path), SelectionHelper.selectByCategory(list, FileKind.VIDEO))
    }

    @Test
    fun batchOperationSummaryDetectsPartialAndFailures() {
        val summary = BatchOperationSummary(
            total = 5,
            succeeded = 3,
            skipped = 1,
            failedPaths = listOf("/storage/x.bin"),
            firstError = FileOpError.PermissionDenied
        )
        assertEquals(1, summary.failedCount)
        assertTrue(summary.hasFailures)
        assertTrue(summary.isPartial)
    }

    // -------------------- P3: DuplicateGroup --------------------

    @Test
    fun duplicateGroupCalculatesReclaimableBytes() {
        val dup = DuplicateGroup(
            sha256 = "abc123",
            fileSize = 10_000L,
            files = listOf(item("a.bin"), item("b.bin"), item("c.bin"))
        )
        assertEquals(20_000L, dup.reclaimableBytes)
    }

    // -------------------- P4: Grouping & Per-Folder Sort --------------------

    @Test
    fun groupingByCategoryAndDateProducesExpectedSections() {
        val today = Calendar.getInstance().apply { timeInMillis = nowMs }.timeInMillis
        val list = listOf(
            item("Dir", isDir = true, modified = today),
            item("pic.jpg", modified = today),
            item("old.mp4", modified = nowMs - (45L * dayMs)),
            item("week.txt", modified = nowMs - (3L * dayMs))
        )
        val byCat = FileGroupingHelper.groupItems(list, FileGroupMode.CATEGORY, nowMs)
        assertEquals(4, byCat.size)
        assertEquals(FileKind.FOLDER, byCat.first().kind)

        val byDate = FileGroupingHelper.groupItems(list, FileGroupMode.DATE, nowMs)
        assertEquals(DateGroupBucket.TODAY, byDate.first().dateBucket)
        assertEquals(DateGroupBucket.OLDER, byDate.last().dateBucket)
    }

    @Test
    fun folderSortCodecRoundTripsAndEnforcesBound() {
        var map = emptyMap<String, FolderSortConfig>()
        for (i in 1..70) {
            map = FolderSortCodec.putBounded(
                map,
                "/storage/Folder_$i/",
                FolderSortConfig(if (i % 2 == 0) SortField.SIZE else SortField.DATE, SortOrder.DESC)
            )
        }
        assertEquals(FolderSortCodec.MAX_FOLDER_SORT_OVERRIDES, map.size)
        assertFalse("/storage/Folder_1" in map)
        assertTrue("/storage/Folder_70" in map)

        val decoded = FolderSortCodec.decode(FolderSortCodec.encode(map))
        assertEquals(map, decoded)
    }
}
