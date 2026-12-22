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
    LIST,
    GRID,
    DETAILED
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK_AMOLED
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
    val totalBytes: Long = 0L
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
    val lastUpdateTime: Long
)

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
    val emptyFolders: List<FileItem>
)

sealed interface AppScreen {
    data object Home : AppScreen
    data class Browser(val path: String, val rootPath: String) : AppScreen
    data class Category(val category: MediaCategory) : AppScreen
    data object Apps : AppScreen
    data object Analysis : AppScreen
    data object Trash : AppScreen
    data object Settings : AppScreen
    data class ArchiveViewer(val path: String) : AppScreen
    data class ImageViewer(val paths: List<String>, val initialIndex: Int) : AppScreen
    data class VideoPlayer(val path: String) : AppScreen
    data class AudioPlayer(val queuePaths: List<String>, val initialIndex: Int) : AppScreen
    data class TextEditor(val path: String) : AppScreen
    data class PdfViewer(val path: String) : AppScreen
}

data class DetailedColumnsConfig(
    val showSize: Boolean = true,
    val showDate: Boolean = true,
    val showPermissions: Boolean = false
)
