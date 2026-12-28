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
    private val VIDEO_MIMES = mapOf(
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "f4v" to "video/mp4",
        "mp4v" to "video/mp4",
        "mkv" to "video/x-matroska",
        "mk3d" to "video/x-matroska",
        "webm" to "video/webm",
        "avi" to "video/x-msvideo",
        "divx" to "video/x-msvideo",
        "xvid" to "video/x-msvideo",
        "mov" to "video/quicktime",
        "qt" to "video/quicktime",
        "3gp" to "video/3gpp",
        "3gpp" to "video/3gpp",
        "3g2" to "video/3gpp2",
        "3gpp2" to "video/3gpp2",
        "flv" to "video/x-flv",
        "wmv" to "video/x-ms-wmv",
        "asf" to "video/x-ms-asf",
        "ts" to "video/mp2t",
        "m2ts" to "video/mp2t",
        "mts" to "video/mp2t",
        "m2t" to "video/mp2t",
        "mpeg" to "video/mpeg",
        "mpg" to "video/mpeg",
        "mpe" to "video/mpeg",
        "m1v" to "video/mpeg",
        "m2v" to "video/mpeg",
        "mpv" to "video/mpeg",
        "vob" to "video/mpeg",
        "vro" to "video/mpeg",
        "ogv" to "video/ogg",
        "ogm" to "video/ogg",
        "dv" to "video/x-dv",
        "dif" to "video/x-dv",
        "rv" to "video/x-realvideo",
        "rmvb" to "video/vnd.rn-realvideo",
        "f4p" to "video/x-f4v",
        "h264" to "video/h264",
        "264" to "video/h264",
        "avc" to "video/h264",
        "h265" to "video/h265",
        "265" to "video/h265",
        "hevc" to "video/h265",
        "av1" to "video/av1",
        "amv" to "video/x-amv",
        "nsv" to "video/x-nsv",
        "mjpeg" to "video/x-mjpeg",
        "mjpg" to "video/x-mjpeg",
        "dvr-ms" to "video/x-ms-dvr",
        "wtv" to "video/x-ms-wtv",
        "y4m" to "video/x-yuv4mpeg",
        "mxf" to "application/mxf",
        "rm" to "application/vnd.rn-realmedia",
    )
    // Artwork recognition is independent of the playback codecs installed on the device.
    private val AUDIO_MIMES = mapOf(
        "mp3" to "audio/mpeg", "mp2" to "audio/mpeg", "mp1" to "audio/mpeg",
        "mpa" to "audio/mpeg", "mpga" to "audio/mpeg", "flac" to "audio/flac",
        "wav" to "audio/wav", "wave" to "audio/wav",
        "bwf" to "audio/wav", "rf64" to "audio/wav", "ogg" to "audio/ogg",
        "oga" to "audio/ogg", "opus" to "audio/opus", "m4a" to "audio/mp4",
        "m4b" to "audio/mp4", "m4p" to "audio/mp4", "m4r" to "audio/mp4",
        "alac" to "audio/mp4", "aac" to "audio/mp4", "adts" to "audio/aac",
        "wma" to "audio/x-ms-wma", "amr" to "audio/amr", "awb" to "audio/amr-wb",
        "mid" to "audio/midi", "midi" to "audio/midi", "kar" to "audio/midi",
        "rmi" to "audio/midi", "aiff" to "audio/x-aiff", "aif" to "audio/x-aiff",
        "aifc" to "audio/x-aiff", "ape" to "audio/x-ape", "wv" to "audio/x-wavpack",
        "mpc" to "audio/x-musepack", "mp+" to "audio/x-musepack",
        "tta" to "audio/x-tta", "mka" to "audio/x-matroska", "weba" to "audio/webm",
        "dsf" to "audio/x-dsf", "dff" to "audio/x-dff", "caf" to "audio/x-caf",
        "spx" to "audio/speex", "ac3" to "audio/ac3", "eac3" to "audio/eac3",
        "ec3" to "audio/eac3", "dts" to "audio/vnd.dts", "dtshd" to "audio/vnd.dts.hd",
        "au" to "audio/basic", "snd" to "audio/basic", "voc" to "audio/x-voc",
        "tak" to "audio/x-tak", "mod" to "audio/x-mod", "xm" to "audio/x-xm",
        "s3m" to "audio/x-s3m", "it" to "audio/x-it", "latm" to "audio/x-aac",
        "3ga" to "audio/3gpp",
    )
    private val EXTRA_DOCUMENT_MIMES = mapOf(
        "docm" to "application/vnd.ms-word.document.macroEnabled.12",
        "dotm" to "application/vnd.ms-word.template.macroEnabled.12",
        "xlsm" to "application/vnd.ms-excel.sheet.macroEnabled.12",
        "xltm" to "application/vnd.ms-excel.template.macroEnabled.12",
        "pptm" to "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
        "ppsm" to "application/vnd.ms-powerpoint.slideshow.macroEnabled.12",
        "potm" to "application/vnd.ms-powerpoint.template.macroEnabled.12",
        "dotx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
        "xltx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
        "ppsx" to "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
        "potx" to "application/vnd.openxmlformats-officedocument.presentationml.template",
        "ott" to "application/vnd.oasis.opendocument.text-template",
        "ots" to "application/vnd.oasis.opendocument.spreadsheet-template",
        "otp" to "application/vnd.oasis.opendocument.presentation-template",
        "odg" to "application/vnd.oasis.opendocument.graphics",
        "otg" to "application/vnd.oasis.opendocument.graphics-template",
        "odm" to "application/vnd.oasis.opendocument.text-master",
        "odf" to "application/vnd.oasis.opendocument.formula",
        "dot" to "application/msword",
        "xlt" to "application/vnd.ms-excel",
        "pps" to "application/vnd.ms-powerpoint",
        "pot" to "application/vnd.ms-powerpoint",
        "pages" to "application/vnd.apple.pages",
        "numbers" to "application/vnd.apple.numbers",
        "keynote" to "application/vnd.apple.keynote",
        "xhtml" to "application/xhtml+xml",
        "tsv" to "text/tab-separated-values",
        "rst" to "text/x-rst",
        "adoc" to "text/asciidoc",
        "tex" to "application/x-tex",
        "srt" to "application/x-subrip",
        "vtt" to "text/vtt",
    )
    private val PDF_EXTS = setOf("pdf")
    private val DOC_EXTS = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub", "cbz")
    private val TEXT_EXTS = setOf(
        "tsv", "rst", "adoc", "tex", "srt", "vtt", "markdown", "xhtml",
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
            ext in VIDEO_MIMES -> FileKind.VIDEO
            ext in AUDIO_MIMES -> FileKind.AUDIO
            ext in PDF_EXTS -> FileKind.PDF
            ext in DOC_EXTS -> FileKind.DOCUMENT
            ext in TEXT_EXTS -> FileKind.TEXT
            ext in EXTRA_DOCUMENT_MIMES -> FileKind.DOCUMENT
            ext in ARCHIVE_EXTS -> FileKind.ARCHIVE
            ext in APK_EXTS -> FileKind.APK
            else -> FileKind.UNKNOWN
        }
    }

    fun mimeTypeFor(name: String): String {
        val ext = extensionOf(name)
        EXTRA_DOCUMENT_MIMES[ext]?.let { return it }
        VIDEO_MIMES[ext]?.let { return it }
        AUDIO_MIMES[ext]?.let { return it }
        return when (ext) {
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
                if (patPrefix == "video" && extensionOf(fileName) in VIDEO_MIMES) return true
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
