package com.example.data

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AppCacheStats(private val context: Context) {
    fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return try {
            @Suppress("DEPRECATION")
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        } catch (_: SecurityException) {
            false
        }
    }

    suspend fun cacheBytes(packageName: String): Long? = withContext(Dispatchers.IO) {
        if (!hasUsageAccess()) return@withContext null
        val stats = context.getSystemService(StorageStatsManager::class.java)
            ?: return@withContext null
        try {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            stats.queryStatsForPackage(info.storageUuid, packageName, Process.myUserHandle())
                .cacheBytes.coerceAtLeast(0L)
        } catch (_: SecurityException) {
            null
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        } catch (_: java.io.IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
