package com.example.data

import android.content.Context
import com.example.R
import com.example.core.fs.ArchivePasswordRequiredException
import com.example.core.fs.ArchiveWrongPasswordException
import com.example.core.fs.FileOpError
import com.example.core.fs.FileOperationException
import java.io.FileNotFoundException
import java.io.IOException
import java.util.zip.ZipException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Translates typed [FileOpError] values and low-level I/O exceptions into localized,
 * user-safe messages without exposing sensitive filesystem paths, passwords, or stack traces.
 */
object FileOpErrorMapper {

    fun toError(throwable: Throwable): FileOpError = when (throwable) {
        is FileOperationException -> throwable.error
        is ArchiveWrongPasswordException -> FileOpError.WrongPassword
        is ArchivePasswordRequiredException -> FileOpError.WrongPassword
        is CancellationException -> FileOpError.Cancelled
        is SecurityException -> FileOpError.PermissionDenied
        is FileNotFoundException -> FileOpError.NotFound
        is ZipException -> FileOpError.ArchiveCorrupted
        is IOException -> {
            val msg = throwable.message?.lowercase().orEmpty()
            when {
                "enospc" in msg || "no space" in msg -> FileOpError.InsufficientSpace
                "eacces" in msg || "eperm" in msg || "permission denied" in msg || "read-only" in msg -> FileOpError.PermissionDenied
                "enodev" in msg || "eio" in msg || "unmount" in msg || "disconnected" in msg || "volume" in msg -> FileOpError.VolumeDisconnected
                "unsupported" in msg -> FileOpError.UnsupportedFormat
                else -> FileOpError.IoFailure
            }
        }
        else -> FileOpError.IoFailure
    }

    fun toMessage(context: Context, error: FileOpError): String {
        val resId = when (error) {
            FileOpError.RestrictedPath -> R.string.restricted_folder_notice
            FileOpError.NotFound -> R.string.err_not_found
            FileOpError.AlreadyExists -> R.string.err_already_exists
            FileOpError.PermissionDenied -> R.string.err_permission_denied
            FileOpError.InsufficientSpace -> R.string.err_insufficient_space
            FileOpError.InvalidName -> R.string.invalid_name
            FileOpError.CannotMoveIntoSelf -> R.string.err_move_into_self
            FileOpError.TypeMismatch -> R.string.err_type_mismatch
            FileOpError.FileTooLarge -> R.string.err_file_too_large
            FileOpError.ArchiveUnsafe -> R.string.err_archive_unsafe
            FileOpError.ArchiveLimitExceeded -> R.string.err_archive_limit
            FileOpError.ArchiveCorrupted -> R.string.err_archive_corrupted
            FileOpError.DirectoryNotAccessible -> R.string.err_dir_not_accessible
            FileOpError.Cancelled -> R.string.err_cancelled
            FileOpError.TrashItemMissing -> R.string.err_trash_item_missing
            FileOpError.DeleteFailed -> R.string.msg_delete_failed
            FileOpError.RenameFailed -> R.string.msg_rename_failed
            FileOpError.WrongPassword -> R.string.archive_password_wrong
            FileOpError.VolumeDisconnected -> R.string.err_volume_disconnected
            FileOpError.UnsupportedFormat -> R.string.err_unsupported_format
            FileOpError.IoFailure -> R.string.err_io_failure
        }
        return context.getString(resId)
    }

    fun toMessage(context: Context, throwable: Throwable): String =
        toMessage(context, toError(throwable))
}
