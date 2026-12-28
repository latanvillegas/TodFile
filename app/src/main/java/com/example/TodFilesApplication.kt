package com.example

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import com.example.data.ExternalUriResolver
import com.example.data.AudioMetadataCache
import com.example.data.MediaThumbnailLoader
import com.example.ui.theme.PaperTextureCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class TodFilesApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val isLowRam = getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        MediaThumbnailLoader.configureForMemory(isLowRam)
        PaperTextureCache.configureForMemory(isLowRam)
        val appCtx = applicationContext
        // Reconcile before an externally launched picker/provider can handle a request.
        val mode = com.example.data.AppPreferences.readExternalAccessMode(appCtx)
        com.example.data.ExternalIntegrationManager.applyMode(appCtx, mode)
        appScope.launch {
            com.example.data.AppShortcutsHelper.publishDynamicShortcuts(appCtx)
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                MediaThumbnailLoader.clear()
                AudioMetadataCache.clear()
                PaperTextureCache.clear()
                val stagingDir = File(cacheDir, "external_in")
                appScope.launch {
                    ExternalUriResolver.cleanOldStagedFiles(stagingDir, maxAgeMs = 60L * 60L * 1000L)
                }
            }
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                MediaThumbnailLoader.trimToHalf()
                AudioMetadataCache.trimToHalf()
                PaperTextureCache.clear()
            }
        }
    }
}
