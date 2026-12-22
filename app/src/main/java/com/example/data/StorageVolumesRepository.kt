package com.example.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import com.example.R
import com.example.core.fs.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class StorageVolumesRepository(private val context: Context) {

    suspend fun loadVolumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<StorageVolumeInfo>()
        val seenPaths = mutableSetOf<String>()

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = storageManager?.storageVolumes.orEmpty()

        for (volume in volumes) {
            val state = volume.state
            if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
            val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                volume.directory
            } else {
                if (volume.isPrimary) Environment.getExternalStorageDirectory() else null
            }
            if (dir == null || !dir.exists()) continue
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!seenPaths.add(canonical)) continue

            val stat = runCatching { StatFs(dir.absolutePath) }.getOrNull() ?: continue
            if (stat.totalBytes <= 0L) continue
            val label = when {
                volume.isPrimary -> context.getString(R.string.main_storage)
                volume.getDescription(context).isNotBlank() -> volume.getDescription(context)
                else -> context.getString(R.string.sd_card)
            }
            result.add(
                StorageVolumeInfo(
                    label = label,
                    path = dir.absolutePath,
                    totalBytes = stat.totalBytes,
                    freeBytes = stat.availableBytes,
                    isPrimary = volume.isPrimary,
                    isRemovable = volume.isRemovable
                )
            )
        }

        if (result.isEmpty()) {
            val primary = Environment.getExternalStorageDirectory()
            val stat = runCatching { StatFs(primary.absolutePath) }.getOrNull()
            result.add(
                StorageVolumeInfo(
                    label = context.getString(R.string.main_storage),
                    path = primary.absolutePath,
                    totalBytes = stat?.totalBytes ?: 0L,
                    freeBytes = stat?.availableBytes ?: 0L,
                    isPrimary = true,
                    isRemovable = false
                )
            )
        }
        result
    }
}
