package com.example.core.fs

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

enum class FileKind {
    FOLDER,
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    PDF,
    TEXT,
    ARCHIVE,
    APK,
    UNKNOWN
}

object FileTypeClassifier {

    private val IMAGE_EXTS = setOf(
        "jpg", "jpeg", "jpe", "jfif", "pjpeg", "pjp",
        "png", "gif", "webp", "bmp", "heic", "heif", "avif",
        "svg", "ico", "tif", "tiff", "raw", "dng"
    )
    private val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "flv", "wmv", "m4v", "ts")
    private val AUDIO_EXTS = setOf("mp3", "flac", "wav", "ogg", "m4a", "aac", "opus", "wma", "amr", "mid")
    private val PDF_EXTS = setOf("pdf")
    private val DOC_EXTS = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub", "cbz")
    private val TEXT_EXTS = setOf(
        "txt", "md", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "log",
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "html", "htm", "css",
        "c", "cpp", "h", "hpp", "rs", "go", "sh", "bash", "sql", "csv", "properties", "gradle"
    )
    private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "jar")
    private val APK_EXTS = setOf("apk", "apks", "xapk", "apkm", "aab")

    fun extensionOf(name: String): String {
        val idx = name.lastIndexOf('.')
        return if (idx > 0 && idx < name.length - 1) name.substring(idx + 1).lowercase(Locale.ROOT) else ""
    }

    fun classify(file: File): FileKind = classify(file.name, file.isDirectory)

    fun classify(name: String, isDirectory: Boolean): FileKind {
        if (isDirectory) return FileKind.FOLDER
        val ext = extensionOf(name)
        return when {
            ext in IMAGE_EXTS -> FileKind.IMAGE
            ext in VIDEO_EXTS -> FileKind.VIDEO
            ext in AUDIO_EXTS -> FileKind.AUDIO
            ext in PDF_EXTS -> FileKind.PDF
            ext in DOC_EXTS -> FileKind.DOCUMENT
            ext in TEXT_EXTS -> FileKind.TEXT
            ext in ARCHIVE_EXTS -> FileKind.ARCHIVE
            ext in APK_EXTS -> FileKind.APK
            else -> FileKind.UNKNOWN
        }
    }

    fun mimeTypeFor(name: String): String {
        return when (extensionOf(name)) {
            "jpg", "jpeg", "jpe", "jfif", "pjpeg", "pjp" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "heic", "heif" -> "image/heif"
            "avif" -> "image/avif"
            "tif", "tiff" -> "image/tiff"
            "ico" -> "image/x-icon"
            "dng" -> "image/x-adobe-dng"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "3gp" -> "video/3gpp"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "opus" -> "audio/opus"
            "m4a", "aac" -> "audio/mp4"
            "pdf" -> "application/pdf"
            "epub" -> "application/epub+zip"
            "cbz" -> "application/vnd.comicbook+zip"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz", "tgz" -> "application/gzip"
            "bz2", "tbz2" -> "application/x-bzip2"
            "xz", "txz" -> "application/x-xz"
            "apk" -> "application/vnd.android.package-archive"
            "apkm" -> "application/vnd.apkm"
            "apks", "xapk", "aab" -> "application/zip"
            "json" -> "application/json"
            "xml" -> "text/xml"
            "html", "htm" -> "text/html"
            "csv" -> "text/csv"
            "rtf" -> "application/rtf"
            "md", "markdown" -> "text/markdown"
            "txt", "log", "kt", "kts", "java", "py", "js", "ts", "css", "c", "cpp", "h", "sh", "yaml", "yml" -> "text/plain"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "odt" -> "application/vnd.oasis.opendocument.text"
            "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
            "odp" -> "application/vnd.oasis.opendocument.presentation"
            else -> "*/*"
        }
    }

    fun matchesMimeFilter(fileName: String, mimePatterns: List<String>?): Boolean {
        if (mimePatterns.isNullOrEmpty()) return true
        val cleaned = mimePatterns.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty() || "*/*" in cleaned || "*" in cleaned) return true
        val fileMime = mimeTypeFor(fileName).lowercase(Locale.ROOT)
        val fileTypePrefix = fileMime.substringBefore('/', "")
        val isPkg = isPackageFile(fileName)
        val isTextKind = classify(fileName, false) == FileKind.TEXT
        for (pat in cleaned) {
            if (pat == fileMime) return true
            if (pat == "application/octet-stream") return true
            if (pat == "text/plain" && isTextKind) return true
            if (pat.endsWith("/*")) {
                val patPrefix = pat.substringBefore('/')
                if (patPrefix == "*" || (fileTypePrefix.isNotEmpty() && patPrefix == fileTypePrefix)) {
                    return true
                }
                if (patPrefix == "text" && isTextKind) return true
            }
            if (isPkg && pat == "application/vnd.android.package-archive") {
                return true
            }
        }
        return false
    }

    fun isZipReadable(name: String): Boolean {
        val ext = extensionOf(name)
        return ext == "zip" || ext == "jar" || ext == "apk" || ext == "apks" || ext == "xapk" || ext == "apkm" || ext == "aab"
    }

    fun isPackageFile(name: String): Boolean = extensionOf(name) in APK_EXTS

    fun isTextEditable(name: String): Boolean {
        return classify(name, false) == FileKind.TEXT
    }

    fun formatBytes(bytes: Long, binary: Boolean = true): String {
        if (bytes <= 0L) return "0 B"
        val base = if (binary) 1024.0 else 1000.0
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(base)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / base.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "$bytes B"
        } else {
            val formatted = if (value >= 100.0 || value % 1.0 < 0.05) {
                String.format(Locale.US, "%.0f", value)
            } else {
                String.format(Locale.US, "%.1f", value)
            }
            "$formatted ${units[digitGroups]}"
        }
    }

    fun formatDate(millis: Long, style: DateFormatStyle = DateFormatStyle.MEDIUM): String {
        if (millis <= 0L) return "—"
        val pattern = when (style) {
            DateFormatStyle.SHORT -> "d/M/yy, h:mm a"
            DateFormatStyle.MEDIUM -> "d MMM yyyy, h:mm a"
            DateFormatStyle.ISO -> "yyyy-MM-dd HH:mm"
        }
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

    fun formatDateSample(millis: Long, style: DateFormatStyle): String {
        val pattern = when (style) {
            DateFormatStyle.SHORT -> "d/M/yy"
            DateFormatStyle.MEDIUM -> "d MMM yyyy"
            DateFormatStyle.ISO -> "yyyy-MM-dd"
        }
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
