package com.example.core.fs

import java.io.File
import java.util.Calendar
import java.util.Locale

// -------------------- P0: Advanced Search --------------------

enum class SearchScope {
    CURRENT_FOLDER,
    SUBFOLDERS,
    ALL_ACCESSIBLE_STORAGE
}

enum class SizeFilterPreset(val minBytes: Long?, val maxBytes: Long?) {
    ANY(null, null),
    EMPTY(0L, 0L),
    SMALL(1L, 1L * 1024L * 1024L),
    MEDIUM(1L * 1024L * 1024L, 50L * 1024L * 1024L),
    LARGE(50L * 1024L * 1024L, 500L * 1024L * 1024L),
    HUGE(500L * 1024L * 1024L, null)
}

enum class DateFilterPreset(val maxAgeDays: Int?) {
    ANY(null),
    TODAY(1),
    LAST_7_DAYS(7),
    LAST_30_DAYS(30),
    LAST_90_DAYS(90),
    OLDER_THAN_180_DAYS(-180)
}

data class SearchFilter(
    val query: String = "",
    val exactName: Boolean = false,
    val extension: String = "",
    val category: FileKind? = null,
    val minBytes: Long? = null,
    val maxBytes: Long? = null,
    val minModifiedMs: Long? = null,
    val maxModifiedMs: Long? = null,
    val includeHidden: Boolean = false,
    val scope: SearchScope = SearchScope.SUBFOLDERS,
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val sizePreset: SizeFilterPreset = SizeFilterPreset.ANY,
    val datePreset: DateFilterPreset = DateFilterPreset.ANY
) {
    fun hasActiveCriteria(): Boolean =
        query.isNotBlank() ||
            extension.isNotBlank() ||
            category != null ||
            minBytes != null ||
            maxBytes != null ||
            minModifiedMs != null ||
            maxModifiedMs != null ||
            sizePreset != SizeFilterPreset.ANY ||
            datePreset != DateFilterPreset.ANY

    fun resolvedBounds(nowMs: Long = System.currentTimeMillis()): ResolvedSearchBounds {
        val effMinBytes = minBytes ?: sizePreset.minBytes
        val effMaxBytes = maxBytes ?: sizeFilterMax(sizePreset)
        var effMinMod = minModifiedMs
        var effMaxMod = maxModifiedMs
        val dayMs = 24L * 60L * 60L * 1000L
        val ageDays = datePreset.maxAgeDays
        if (ageDays != null) {
            if (ageDays > 0) {
                val cutoff = nowMs - (ageDays * dayMs)
                if (effMinMod == null || cutoff > effMinMod) effMinMod = cutoff
            } else if (ageDays < 0) {
                val cutoff = nowMs - ((-ageDays) * dayMs)
                if (effMaxMod == null || cutoff < effMaxMod) effMaxMod = cutoff
            }
        }
        return ResolvedSearchBounds(effMinBytes, effMaxBytes, effMinMod, effMaxMod)
    }

    private fun sizeFilterMax(preset: SizeFilterPreset): Long? = preset.maxBytes
}

data class ResolvedSearchBounds(
    val minBytes: Long?,
    val maxBytes: Long?,
    val minModifiedMs: Long?,
    val maxModifiedMs: Long?
)

data class SearchProgressState(
    val results: List<FileItem> = emptyList(),
    val scannedEntries: Int = 0,
    val isSearching: Boolean = false,
    val truncated: Boolean = false
)

object SearchMatcher {

    fun normalizeExtension(raw: String): String =
        raw.trim().removePrefix(".").lowercase(Locale.ROOT)

    fun matches(
        item: FileItem,
        filter: SearchFilter,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!filter.includeHidden && (item.isHidden || item.name.startsWith("."))) {
            return false
        }

        val needle = filter.query.trim().lowercase(Locale.ROOT)
        if (needle.isNotEmpty()) {
            val lowerName = item.name.lowercase(Locale.ROOT)
            val nameMatched = if (filter.exactName) {
                lowerName == needle
            } else {
                lowerName.contains(needle)
            }
            if (!nameMatched) return false
        }

        val targetExt = normalizeExtension(filter.extension)
        if (targetExt.isNotEmpty()) {
            if (item.isDirectory) return false
            val itemExt = FileTypeClassifier.extensionOf(item.name)
            val allowed = targetExt.split(',', ';', ' ')
                .map { normalizeExtension(it) }
                .filter { it.isNotEmpty() }
            if (allowed.isNotEmpty() && itemExt !in allowed) return false
        }

        val targetKind = filter.category
        if (targetKind != null) {
            val kindMatch = when (targetKind) {
                FileKind.DOCUMENT -> item.kind == FileKind.DOCUMENT || item.kind == FileKind.PDF || item.kind == FileKind.TEXT
                else -> item.kind == targetKind
            }
            if (!kindMatch) return false
        }

        val bounds = filter.resolvedBounds(nowMs)
        if (bounds.minBytes != null || bounds.maxBytes != null) {
            if (item.isDirectory) return false
            if (bounds.minBytes != null && item.size < bounds.minBytes) return false
            if (bounds.maxBytes != null && item.size > bounds.maxBytes) return false
        }

        if (bounds.minModifiedMs != null && item.lastModified < bounds.minModifiedMs) return false
        if (bounds.maxModifiedMs != null && item.lastModified > bounds.maxModifiedMs) return false

        return true
    }

    fun recordHistory(history: List<String>, query: String, maxItems: Int = 15): List<String> {
        val clean = query.trim()
        if (clean.length < 2) return history
        return (listOf(clean) + history.filterNot { it.equals(clean, ignoreCase = true) }).take(maxItems)
    }
}

// -------------------- P1: Batch Rename --------------------

enum class CaseTransform {
    NONE,
    LOWER,
    UPPER,
    TITLE
}

data class BatchRenameSpec(
    val prefix: String = "",
    val suffix: String = "",
    val findText: String = "",
    val replaceText: String = "",
    val ignoreCaseFind: Boolean = true,
    val useNumbering: Boolean = false,
    val startNumber: Int = 1,
    val numberPadding: Int = 2,
    val numberSeparator: String = "_",
    val caseTransform: CaseTransform = CaseTransform.NONE,
    val preserveExtension: Boolean = true
)

enum class BatchRenameError {
    EMPTY_NAME,
    INVALID_NAME,
    DUPLICATE_TARGET,
    COLLISION_EXISTING,
    RESTRICTED_PATH
}

data class BatchRenamePreviewItem(
    val sourcePath: String,
    val originalName: String,
    val proposedName: String,
    val isDirectory: Boolean,
    val error: BatchRenameError? = null
) {
    val isChanged: Boolean get() = originalName != proposedName
    val isCaseOnlyChange: Boolean get() = originalName != proposedName && originalName.equals(proposedName, ignoreCase = true)
}

data class BatchRenamePlanStep(
    val sourcePath: String,
    val parentPath: String,
    val originalName: String,
    val targetName: String,
    val tempName: String,
    val needsTwoPhase: Boolean
)

data class BatchRenameExecutionResult(
    val renamedCount: Int,
    val skippedUnchangedCount: Int,
    val rolledBackCount: Int = 0,
    val failedPath: String? = null,
    val firstError: FileOpError? = null
)

object BatchRenamePlanner {

    fun buildPreview(
        items: List<FileItem>,
        spec: BatchRenameSpec,
        existingNamesByParent: Map<String, Set<String>> = emptyMap(),
        caseInsensitiveFs: Boolean = true
    ): List<BatchRenamePreviewItem> {
        val rawProposals = items.mapIndexed { index, item ->
            val proposed = computeTargetName(item.name, item.isDirectory, index, spec)
            BatchRenamePreviewItem(
                sourcePath = item.path,
                originalName = item.name,
                proposedName = proposed,
                isDirectory = item.isDirectory
            )
        }

        // Group by parent directory to detect intra-batch collisions and collisions with untouched siblings.
        val indexGroups = rawProposals.indices.groupBy { idx ->
            File(rawProposals[idx].sourcePath).parent.orEmpty()
        }
        val errors = arrayOfNulls<BatchRenameError>(rawProposals.size)

        for ((parent, indices) in indexGroups) {
            val existing = existingNamesByParent[parent].orEmpty()
            val sourcesInBatch = indices.map { rawProposals[it].originalName }
                .map { normalizeKey(it, caseInsensitiveFs) }
                .toSet()
            val untouchedExisting = existing
                .map { normalizeKey(it, caseInsensitiveFs) }
                .filterNot { it in sourcesInBatch }
                .toSet()

            val targetCounts = mutableMapOf<String, Int>()
            for (idx in indices) {
                val p = rawProposals[idx]
                if (SafePathGuard.isRestrictedAndroidPath(p.sourcePath)) {
                    errors[idx] = BatchRenameError.RESTRICTED_PATH
                    continue
                }
                if (p.proposedName.isBlank()) {
                    errors[idx] = BatchRenameError.EMPTY_NAME
                    continue
                }
                if (!SafePathGuard.isValidEntryName(p.proposedName)) {
                    errors[idx] = BatchRenameError.INVALID_NAME
                    continue
                }
                val key = normalizeKey(p.proposedName, caseInsensitiveFs)
                targetCounts[key] = (targetCounts[key] ?: 0) + 1
            }

            for (idx in indices) {
                if (errors[idx] != null) continue
                val p = rawProposals[idx]
                val targetKey = normalizeKey(p.proposedName, caseInsensitiveFs)
                when {
                    (targetCounts[targetKey] ?: 0) > 1 -> errors[idx] = BatchRenameError.DUPLICATE_TARGET
                    p.isChanged && targetKey in untouchedExisting -> errors[idx] = BatchRenameError.COLLISION_EXISTING
                }
            }
        }

        return rawProposals.mapIndexed { idx, p -> p.copy(error = errors[idx]) }
    }

    fun hasBlockingErrors(previews: List<BatchRenamePreviewItem>): Boolean =
        previews.any { it.error != null }

    /**
     * Produces safe rename steps that correctly handle:
     * - Name swaps (e.g., A -> B and B -> A)
     * - Chain shifts (e.g., file_1 -> file_2, file_2 -> file_3)
     * - Case-only renames on case-insensitive filesystems (e.g., foo.txt -> Foo.txt)
     */
    fun buildExecutionPlan(
        previews: List<BatchRenamePreviewItem>,
        caseInsensitiveFs: Boolean = true,
        tempTokenProvider: (Int) -> String = { idx -> ".todfiles_rn_${idx}_${System.nanoTime()}" }
    ): List<BatchRenamePlanStep> {
        require(!hasBlockingErrors(previews)) { "Cannot build rename plan while blocking errors exist" }
        val changed = previews.filter { it.isChanged }
        if (changed.isEmpty()) return emptyList()

        val sourceKeysByParent = changed.groupBy { File(it.sourcePath).parent.orEmpty() }
            .mapValues { (_, group) ->
                group.map { normalizeKey(it.originalName, caseInsensitiveFs) }.toSet()
            }

        return changed.mapIndexed { idx, p ->
            val parent = File(p.sourcePath).parent.orEmpty()
            val parentSources = sourceKeysByParent[parent].orEmpty()
            val targetKey = normalizeKey(p.proposedName, caseInsensitiveFs)
            val needsTwoPhase = p.isCaseOnlyChange || targetKey in parentSources
            BatchRenamePlanStep(
                sourcePath = p.sourcePath,
                parentPath = parent,
                originalName = p.originalName,
                targetName = p.proposedName,
                tempName = tempTokenProvider(idx),
                needsTwoPhase = needsTwoPhase
            )
        }
    }

    fun computeTargetName(
        originalName: String,
        isDirectory: Boolean,
        index: Int,
        spec: BatchRenameSpec
    ): String {
        val (basePart, extPart) = splitStemAndExtension(originalName, isDirectory, spec.preserveExtension)
        var stem = basePart
        if (spec.findText.isNotEmpty()) {
            stem = stem.replace(spec.findText, spec.replaceText, ignoreCase = spec.ignoreCaseFind)
        }
        stem = when (spec.caseTransform) {
            CaseTransform.NONE -> stem
            CaseTransform.LOWER -> stem.lowercase(Locale.ROOT)
            CaseTransform.UPPER -> stem.uppercase(Locale.ROOT)
            CaseTransform.TITLE -> toTitleCase(stem)
        }
        val prefix = spec.prefix
        val suffix = spec.suffix
        val numberPart = if (spec.useNumbering) {
            val padding = spec.numberPadding.coerceIn(1, 6)
            val num = (spec.startNumber.coerceAtLeast(0) + index).toString().padStart(padding, '0')
            "${spec.numberSeparator}$num"
        } else ""

        val finalStem = "$prefix$stem$suffix$numberPart"
        val finalExt = if (spec.preserveExtension) extPart else ""
        return "$finalStem$finalExt"
    }

    private fun splitStemAndExtension(
        name: String,
        isDirectory: Boolean,
        preserveExtension: Boolean
    ): Pair<String, String> {
        if (isDirectory || !preserveExtension) return name to ""
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) {
            name.substring(0, dot) to name.substring(dot)
        } else {
            name to ""
        }
    }

    private fun toTitleCase(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        var capitalizeNext = true
        for (ch in input) {
            if (ch.isWhitespace() || ch == '_' || ch == '-' || ch == '.') {
                sb.append(ch)
                capitalizeNext = true
            } else if (capitalizeNext) {
                sb.append(ch.titlecase(Locale.ROOT))
                capitalizeNext = false
            } else {
                sb.append(ch.lowercase(Locale.ROOT))
            }
        }
        return sb.toString()
    }

    private fun normalizeKey(name: String, caseInsensitive: Boolean): String =
        if (caseInsensitive) name.lowercase(Locale.ROOT) else name
}

// -------------------- P2: Selection & Batch Summary --------------------

data class SelectionStats(
    val count: Int = 0,
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val folderCount: Int = 0
)

object SelectionHelper {

    fun computeStats(items: List<FileItem>, selectedPaths: Set<String>): SelectionStats {
        if (selectedPaths.isEmpty()) return SelectionStats()
        var count = 0
        var bytes = 0L
        var files = 0
        var folders = 0
        for (item in items) {
            if (item.path in selectedPaths) {
                count++
                if (item.isDirectory) {
                    folders++
                } else {
                    files++
                    bytes += item.size.coerceAtLeast(0L)
                }
            }
        }
        return SelectionStats(count = count, totalBytes = bytes, fileCount = files, folderCount = folders)
    }

    fun invert(visiblePaths: List<String>, currentSelection: Set<String>): Set<String> {
        val visibleSet = visiblePaths.toSet()
        return visibleSet.filterNot { it in currentSelection }.toSet()
    }

    fun selectByExtension(items: List<FileItem>, extension: String): Set<String> {
        val target = SearchMatcher.normalizeExtension(extension)
        if (target.isEmpty()) return emptySet()
        return items.filter { !it.isDirectory && FileTypeClassifier.extensionOf(it.name) == target }
            .map { it.path }
            .toSet()
    }

    fun selectByCategory(items: List<FileItem>, kind: FileKind): Set<String> =
        items.filter { item ->
            when (kind) {
                FileKind.DOCUMENT -> item.kind == FileKind.DOCUMENT || item.kind == FileKind.PDF || item.kind == FileKind.TEXT
                else -> item.kind == kind
            }
        }.map { it.path }.toSet()
}

// BatchOperationSummary is canonically defined in FileOpError.kt.

// -------------------- P3: Smart Storage Analysis --------------------

data class DuplicateGroup(
    val sha256: String,
    val fileSize: Long,
    val files: List<FileItem>
) {
    val reclaimableBytes: Long get() = fileSize.coerceAtLeast(0L) * (files.size - 1).coerceAtLeast(0)
}

enum class AnalysisPhase {
    IDLE,
    SCANNING_FILES,
    HASHING_DUPLICATES,
    COMPLETE
}

enum class AnalysisGroupBy {
    SIZE,
    CATEGORY,
    LOCATION
}

data class AnalysisProgressState(
    val phase: AnalysisPhase = AnalysisPhase.IDLE,
    val scannedFiles: Int = 0,
    val scannedFolders: Int = 0,
    val scannedBytes: Long = 0L,
    val duplicateCandidatesChecked: Int = 0,
    val duplicateCandidatesTotal: Int = 0
)

// -------------------- P4: Per-Folder Sort & Grouping --------------------

enum class FileGroupMode {
    NONE,
    CATEGORY,
    DATE
}

enum class DateGroupBucket {
    TODAY,
    THIS_WEEK,
    THIS_MONTH,
    OLDER
}

data class FileGroupSection(
    val key: String,
    val kind: FileKind? = null,
    val dateBucket: DateGroupBucket? = null,
    val items: List<FileItem>
)

object FileGroupingHelper {

    fun groupItems(
        items: List<FileItem>,
        mode: FileGroupMode,
        nowMs: Long = System.currentTimeMillis()
    ): List<FileGroupSection> {
        if (items.isEmpty() || mode == FileGroupMode.NONE) return emptyList()
        return when (mode) {
            FileGroupMode.NONE -> emptyList()
            FileGroupMode.CATEGORY -> groupByCategory(items)
            FileGroupMode.DATE -> groupByDate(items, nowMs)
        }
    }

    private fun groupByCategory(items: List<FileItem>): List<FileGroupSection> {
        val order = listOf(
            FileKind.FOLDER,
            FileKind.IMAGE,
            FileKind.VIDEO,
            FileKind.AUDIO,
            FileKind.DOCUMENT,
            FileKind.PDF,
            FileKind.TEXT,
            FileKind.ARCHIVE,
            FileKind.APK,
            FileKind.UNKNOWN
        )
        val grouped = items.groupBy { it.kind }
        return order.mapNotNull { kind ->
            val list = grouped[kind]
            if (list.isNullOrEmpty()) null
            else FileGroupSection(key = "cat_${kind.name}", kind = kind, items = list)
        }
    }

    private fun groupByDate(items: List<FileItem>, nowMs: Long): List<FileGroupSection> {
        val startOfToday = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val weekCutoff = startOfToday - (6L * 24L * 60L * 60L * 1000L)
        val monthCutoff = startOfToday - (29L * 24L * 60L * 60L * 1000L)

        val buckets = items.groupBy { item ->
            when {
                item.lastModified >= startOfToday -> DateGroupBucket.TODAY
                item.lastModified >= weekCutoff -> DateGroupBucket.THIS_WEEK
                item.lastModified >= monthCutoff -> DateGroupBucket.THIS_MONTH
                else -> DateGroupBucket.OLDER
            }
        }
        return DateGroupBucket.entries.mapNotNull { bucket ->
            val list = buckets[bucket]
            if (list.isNullOrEmpty()) null
            else FileGroupSection(key = "date_${bucket.name}", dateBucket = bucket, items = list)
        }
    }
}

data class FolderSortConfig(
    val field: SortField,
    val order: SortOrder
)

object FolderSortCodec {
    const val MAX_FOLDER_SORT_OVERRIDES = 64

    fun encode(overrides: Map<String, FolderSortConfig>): String =
        overrides.entries
            .take(MAX_FOLDER_SORT_OVERRIDES)
            .joinToString("\n") { (path, cfg) ->
                "${path.replace("\n", "")}\t${cfg.field.name},${cfg.order.name}"
            }

    fun decode(raw: String?): Map<String, FolderSortConfig> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, FolderSortConfig>()
        raw.lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0 && tab < line.length - 1) {
                val path = DisplayLayoutMath.normalizeFolderKey(line.substring(0, tab))
                val parts = line.substring(tab + 1).split(',')
                if (parts.size == 2 && path.isNotBlank()) {
                    val field = runCatching { SortField.valueOf(parts[0].trim()) }.getOrNull()
                    val order = runCatching { SortOrder.valueOf(parts[1].trim()) }.getOrNull()
                    if (field != null && order != null) {
                        result[path] = FolderSortConfig(field, order)
                    }
                }
            }
        }
        return result
    }

    fun putBounded(
        existing: Map<String, FolderSortConfig>,
        folderPath: String,
        config: FolderSortConfig
    ): Map<String, FolderSortConfig> {
        val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
        val updated = LinkedHashMap(existing)
        updated.remove(key)
        updated[key] = config
        while (updated.size > MAX_FOLDER_SORT_OVERRIDES) {
            val oldest = updated.keys.firstOrNull() ?: break
            updated.remove(oldest)
        }
        return updated
    }
}
