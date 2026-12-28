package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import com.example.MainActivity
import com.example.R

/**
 * Publishes 100% offline Dynamic App Shortcuts so long-pressing the TodFiles launcher icon on
 * phones and tablets opens Storage, Downloads, Storage Analysis, or Private Vault in one tap.
 */
object AppShortcutsHelper {

    const val ACTION_SHORTCUT_STORAGE = "com.example.todfiles.action.SHORTCUT_STORAGE"
    const val ACTION_SHORTCUT_DOWNLOADS = "com.example.todfiles.action.SHORTCUT_DOWNLOADS"
    const val ACTION_SHORTCUT_ANALYSIS = "com.example.todfiles.action.SHORTCUT_ANALYSIS"
    const val ACTION_SHORTCUT_VAULT = "com.example.todfiles.action.SHORTCUT_VAULT"

    fun publishDynamicShortcuts(context: Context) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        runCatching {
            val shortcuts = listOf(
                buildShortcut(
                    context = context,
                    id = "shortcut_storage",
                    rank = 0,
                    shortLabelRes = R.string.main_storage,
                    longLabelRes = R.string.main_storage,
                    iconRes = R.drawable.ic_home_storage,
                    action = ACTION_SHORTCUT_STORAGE
                ),
                buildShortcut(
                    context = context,
                    id = "shortcut_downloads",
                    rank = 1,
                    shortLabelRes = R.string.cat_downloads,
                    longLabelRes = R.string.cat_downloads,
                    iconRes = R.drawable.ic_home_downloads,
                    action = ACTION_SHORTCUT_DOWNLOADS
                ),
                buildShortcut(
                    context = context,
                    id = "shortcut_vault",
                    rank = 2,
                    shortLabelRes = R.string.vault_title_short,
                    longLabelRes = R.string.vault_title,
                    iconRes = R.drawable.ic_home_vault,
                    action = ACTION_SHORTCUT_VAULT
                ),
                buildShortcut(
                    context = context,
                    id = "shortcut_analysis",
                    rank = 3,
                    shortLabelRes = R.string.home_action_analyze,
                    longLabelRes = R.string.cat_analysis,
                    iconRes = R.drawable.ic_home_analyze,
                    action = ACTION_SHORTCUT_ANALYSIS
                )
            )
            sm.dynamicShortcuts = shortcuts.take(sm.maxShortcutCountPerActivity.coerceAtLeast(1))
        }
    }

    private fun buildShortcut(
        context: Context,
        id: String,
        rank: Int,
        shortLabelRes: Int,
        longLabelRes: Int,
        iconRes: Int,
        action: String
    ): ShortcutInfo {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return ShortcutInfo.Builder(context, id)
            .setRank(rank)
            .setShortLabel(context.getString(shortLabelRes))
            .setLongLabel(context.getString(longLabelRes))
            .setIcon(Icon.createWithResource(context, iconRes))
            .setIntent(intent)
            .build()
    }
}
