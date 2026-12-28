package com.example.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    SPANISH("es"),
    ENGLISH("en");

    companion object {
        fun fromTag(raw: String?): AppLanguage {
            val norm = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return when {
                norm.startsWith("es") -> SPANISH
                norm.startsWith("en") -> ENGLISH
                else -> SYSTEM
            }
        }
    }
}

/**
 * 100% offline Per-App Language controller without AppCompat bloat:
 * - Android 13+ (API 33+): synchronizes directly with system [LocaleManager.applicationLocales]
 *   so System Settings -> App Languages and TodFiles Settings stay in exact lockstep.
 * - Android 10–12 (API 29–32): persists user choice in lightweight preferences and wraps
 *   Activity base contexts with [Configuration.setLocales].
 */
object AppLocaleController {

    private const val PREFS_NAME = "todfiles_prefs"
    private const val KEY_APP_LOCALE = "app_language_tag"

    fun currentLanguage(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            if (lm != null) {
                val list = lm.applicationLocales
                return if (list.isEmpty) AppLanguage.SYSTEM else AppLanguage.fromTag(list.get(0)?.language)
            }
        }
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_APP_LOCALE, "")
        return AppLanguage.fromTag(raw)
    }

    fun applyLanguage(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_LOCALE, language.tag)
            .apply()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            if (lm != null) {
                val locales = if (language == AppLanguage.SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
                lm.applicationLocales = locales
            }
        }
    }

    /**
     * Wraps [base] on Android 10–12 (API 29–32) when an explicit app language is chosen.
     * On Android 13+ (API 33+), [LocaleManager] handles Activity configuration automatically.
     */
    fun wrapBaseContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val raw = runCatching {
            base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_APP_LOCALE, "")
        }.getOrNull().orEmpty()
        val lang = AppLanguage.fromTag(raw)
        if (lang == AppLanguage.SYSTEM) return base
        val locale = Locale.forLanguageTag(lang.tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
