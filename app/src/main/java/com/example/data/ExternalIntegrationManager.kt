package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.DocumentsContract
import android.util.Log
import com.example.ExternalPickerActivity
import com.example.core.fs.ExternalAccessMode
import com.example.service.TodFilesDocumentsProvider

/**
 * Governs how external Android applications (e.g. Gemini file uploads, browsers, messengers,
 * and Android's native DocumentsUI picker) discover and invoke TodFiles.
 *
 * - [ExternalAccessMode.ISOLATED]: Disables both [TodFilesDocumentsProvider] and [ExternalPickerActivity]
 *   for strict local-only privacy.
 * - [ExternalAccessMode.TODFILES_PICKER]: Enables the visual picker and the document URI
 *   backend, but the provider publishes no browsable roots. Selected documents can still
 *   be opened by callers holding a scoped grant, including OPEN_DOCUMENT clients.
 * - [ExternalAccessMode.SAF_AND_PICKER]: Enables both Android SAF sidebar roots and the direct picker.
 */
object ExternalIntegrationManager {

    fun applyMode(context: Context, mode: ExternalAccessMode) {
        val appCtx = context.applicationContext
        val pm = appCtx.packageManager
        val pickerComponent = ComponentName(appCtx, ExternalPickerActivity::class.java)
        val safProviderComponent = ComponentName(appCtx, TodFilesDocumentsProvider::class.java)

        val componentState = if (mode.allowsPicker) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        // Enable the URI backend before the activity can return a document grant.
        // When isolating, stop new picker launches before disabling the backend.
        if (!mode.allowsPicker) {
            setComponentStateSafely(pm, pickerComponent, componentState)
            setComponentStateSafely(pm, safProviderComponent, componentState)
        } else {
            setComponentStateSafely(pm, safProviderComponent, componentState)
            setComponentStateSafely(pm, pickerComponent, componentState)
        }
        // Mode 2 <-> mode 3 changes root visibility even when both components remain enabled.
        runCatching {
            appCtx.contentResolver.notifyChange(
                DocumentsContract.buildRootsUri("${appCtx.packageName}.documents"), null
            )
        }.onFailure { Log.w("ExternalIntegration", "Could not refresh document roots", it) }
    }

    private fun setComponentStateSafely(pm: PackageManager, component: ComponentName, desiredState: Int) {
        runCatching {
            val current = pm.getComponentEnabledSetting(component)
            if (current != desiredState) {
                pm.setComponentEnabledSetting(
                    component,
                    desiredState,
                    PackageManager.DONT_KILL_APP
                )
            }
        }.onFailure { Log.w("ExternalIntegration", "Could not configure ${component.className}", it) }
    }
}
