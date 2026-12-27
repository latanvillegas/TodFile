package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.example.ExternalPickerActivity
import com.example.core.fs.ExternalAccessMode
import com.example.service.TodFilesDocumentsProvider

/**
 * Governs how external Android applications (e.g. Gemini file uploads, browsers, messengers,
 * and Android's native DocumentsUI picker) discover and invoke TodFiles.
 *
 * - [ExternalAccessMode.ISOLATED]: Disables both [TodFilesDocumentsProvider] and [ExternalPickerActivity]
 *   for strict local-only privacy.
 * - [ExternalAccessMode.TODFILES_PICKER]: Enables [ExternalPickerActivity] while disabling
 *   [TodFilesDocumentsProvider] so Android's DocumentsUI does not deduplicate/suppress TodFiles
 *   from "Browse files in other apps" — tapping TodFiles opens TodFiles's full-screen visual picker.
 * - [ExternalAccessMode.SAF_AND_PICKER]: Enables both Android SAF sidebar roots and the direct picker.
 */
object ExternalIntegrationManager {

    fun applyMode(context: Context, mode: ExternalAccessMode) {
        val appCtx = context.applicationContext
        val pm = appCtx.packageManager
        val pickerComponent = ComponentName(appCtx, ExternalPickerActivity::class.java)
        val safProviderComponent = ComponentName(appCtx, TodFilesDocumentsProvider::class.java)

        val (pickerState, safState) = when (mode) {
            ExternalAccessMode.ISOLATED ->
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED to PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            ExternalAccessMode.TODFILES_PICKER ->
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED to PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            ExternalAccessMode.SAF_AND_PICKER ->
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED to PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

        setComponentStateSafely(pm, pickerComponent, pickerState)
        setComponentStateSafely(pm, safProviderComponent, safState)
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
        }
    }
}
