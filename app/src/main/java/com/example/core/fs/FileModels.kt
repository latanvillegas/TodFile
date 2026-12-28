package com.example.core.fs

enum class SortField {
    NAME,
    DATE,
    SIZE,
    TYPE
}

enum class SortOrder {
    ASC,
    DESC
}

enum class ViewMode {
    DETAILED,
    COMPACT_LIST,
    EXTENDED_LIST,
    GRID,
    GALLERY,
    MOSAIC;

    companion object {
        fun fromStored(raw: String?): ViewMode = when (raw?.trim()?.uppercase()) {
            "DETAILED" -> DETAILED
            "COMPACT_LIST", "COMPACT" -> COMPACT_LIST
            "EXTENDED_LIST", "LIST", "EXTENDED" -> EXTENDED_LIST
            "GRID" -> GRID
            "GALLERY" -> GALLERY
            "MOSAIC" -> MOSAIC
            else -> EXTENDED_LIST
        }
    }
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK_AMOLED,
    PAPER_SEPIA,
    PAPER_BOOK,
    PAPER_KRAFT,
    PAPER_LAID,
    PAPER_CHARCOAL,
    PAPER_IVORY,
    PAPER_MINERAL,
    PAPER_RECYCLED;

    val isPaperTheme: Boolean
        get() = ordinal >= PAPER_SEPIA.ordinal

    val isDarkPalette: Boolean
        get() = this == DARK_AMOLED || this == PAPER_CHARCOAL
}

enum class MediaCategory {
    IMAGES,
    AUDIO,
    VIDEOS,
    DOCUMENTS,
    DOWNLOADS,
    ARCHIVES,
    NEW_FILES
}

enum class DateFormatStyle {
    SHORT,
    MEDIUM,
    ISO
}

data class CategorySummary(
    val count: Int = 0,
    val totalBytes: Long = 0L,
    val partial: Boolean = false
)

enum class ClipboardOp {
    COPY,
    MOVE
}

data class FileItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val kind: FileKind,
    val childCount: Int = 0,
    val isHidden: Boolean = false,
    val canRead: Boolean = true,
    val canWrite: Boolean = true,
    val canExecute: Boolean = false
)

data class StorageVolumeInfo(
    val label: String,
    val path: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val isPrimary: Boolean,
    val isRemovable: Boolean
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ClipboardState(
    val paths: List<String>,
    val operation: ClipboardOp,
    val sourceLabel: String
)

data class TrashEntry(
    val id: String,
    val originalPath: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val deletedAt: Long,
    val storedName: String,
    val kind: FileKind
)

data class AppEntry(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val sourceDir: String,
    val apkSize: Long,
    val isSystemApp: Boolean,
    val lastUpdateTime: Long,
    val splitSourceDirs: List<String> = emptyList(),
    val isUpdatedSystemApp: Boolean = false,
    val isDisabled: Boolean = false,
    val isSuspended: Boolean = false,
    val isArchived: Boolean = false,
    val isDebuggable: Boolean = false,
    val isPreviewIdentity: Boolean = false,
    val hasVerifiedObb: Boolean = false,
    val storageUsage: AppStorageUsage = AppStorageUsage(codeBytes = apkSize),
    val badges: List<PackageBadge> = emptyList()
) {
    val splitCount: Int get() = splitSourceDirs.size
}

data class CategoryStat(
    val label: String,
    val bytes: Long,
    val fileCount: Int,
    val colorKey: String
)

data class FolderSizeItem(
    val path: String,
    val name: String,
    val size: Long,
    val fileCount: Int
)

data class AnalysisReport(
    val totalScannedBytes: Long,
    val totalFileCount: Int,
    val totalFolderCount: Int,
    val categoryStats: List<CategoryStat>,
    val largestFiles: List<FileItem>,
    val largestFolders: List<FolderSizeItem>,
    val emptyFolders: List<FileItem>,
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val emptyFiles: List<FileItem> = emptyList(),
    val oldFiles: List<FileItem> = emptyList(),
    val scannedVolumeLabels: List<String> = emptyList()
)

sealed interface AppScreen {
    data object Home : AppScreen
    data class Browser(val path: String, val rootPath: String) : AppScreen
    data class Category(val category: MediaCategory) : AppScreen
    data object Apps : AppScreen
    data object Analysis : AppScreen
    data object Trash : AppScreen
    data object Vault : AppScreen
    data object Settings : AppScreen
    data class ArchiveViewer(val path: String) : AppScreen
    data class ImageViewer(val paths: List<String>, val initialIndex: Int) : AppScreen
    data class VideoPlayer(
        val path: String,
        val queuePaths: List<String> = emptyList(),
        val initialIndex: Int = 0
    ) : AppScreen
    data class AudioPlayer(val queuePaths: List<String>, val initialIndex: Int) : AppScreen
    data class TextEditor(val path: String) : AppScreen
    data class PdfViewer(val path: String) : AppScreen
    data class HexViewer(val path: String) : AppScreen
    data class Compare(val leftPath: String, val rightPath: String? = null) : AppScreen
    data class EpubViewer(val path: String) : AppScreen
    data class OfficePreview(val path: String) : AppScreen
    data class SafBrowser(val treeUri: String) : AppScreen

    val isImmersiveViewerOrPlayer: Boolean
        get() = when (this) {
            is PdfViewer,
            is EpubViewer,
            is ImageViewer,
            is OfficePreview,
            is TextEditor,
            is VideoPlayer,
            is AudioPlayer -> true
            else -> false
        }
}

enum class StatusBarMode {
    SHOW_ALWAYS,
    HIDE_IN_VIEWERS,
    HIDE_ALWAYS;

    fun shouldHideOn(screen: AppScreen): Boolean = when (this) {
        SHOW_ALWAYS -> false
        HIDE_IN_VIEWERS -> screen.isImmersiveViewerOrPlayer
        HIDE_ALWAYS -> true
    }
}

enum class ExternalAccessMode(
    val allowsPicker: Boolean,
    val showsDocumentRoots: Boolean,
    val opensFullHome: Boolean
) {
    ISOLATED(false, false, false),
    TODFILES_PICKER(true, false, true),
    SAF_AND_PICKER(true, true, false)
}

data class DetailedColumnsConfig(
    val showSize: Boolean = true,
    val showDate: Boolean = true,
    val showPermissions: Boolean = false
)

