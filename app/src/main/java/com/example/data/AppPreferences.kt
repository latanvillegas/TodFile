package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.ThemeMode
import com.example.core.fs.ViewMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

data class UserPrefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val viewMode: ViewMode = ViewMode.LIST,
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val showHidden: Boolean = false,
    val showExtensions: Boolean = true,
    val moveToTrashByDefault: Boolean = true,
    val confirmTrashDelete: Boolean = true,
    val warnStorageFull: Boolean = true,
    val alwaysShowDrawerIcon: Boolean = true,
    val sizeUnitBinary: Boolean = true,
    val dateFormatStyle: DateFormatStyle = DateFormatStyle.MEDIUM,
    val showBookmarkMenu: Boolean = true,
    val showQuickCommandsBar: Boolean = false,
    val bookmarks: List<String> = emptyList(),
    val recentFolderPaths: List<String> = emptyList()
)

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("todfiles_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<UserPrefs> = _state.asStateFlow()

    private fun load(): UserPrefs {
        return UserPrefs(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name)!!)
            }.getOrDefault(ThemeMode.SYSTEM),
            viewMode = runCatching {
                ViewMode.valueOf(prefs.getString(KEY_VIEW, ViewMode.LIST.name)!!)
            }.getOrDefault(ViewMode.LIST),
            sortField = runCatching {
                SortField.valueOf(prefs.getString(KEY_SORT_FIELD, SortField.NAME.name)!!)
            }.getOrDefault(SortField.NAME),
            sortOrder = runCatching {
                SortOrder.valueOf(prefs.getString(KEY_SORT_ORDER, SortOrder.ASC.name)!!)
            }.getOrDefault(SortOrder.ASC),
            showHidden = prefs.getBoolean(KEY_HIDDEN, false),
            showExtensions = prefs.getBoolean(KEY_EXTENSIONS, true),
            moveToTrashByDefault = prefs.getBoolean(KEY_TRASH, true),
            confirmTrashDelete = prefs.getBoolean(KEY_CONFIRM_TRASH, true),
            warnStorageFull = prefs.getBoolean(KEY_WARN_FULL, true),
            alwaysShowDrawerIcon = prefs.getBoolean(KEY_ALWAYS_DRAWER, true),
            sizeUnitBinary = prefs.getBoolean(KEY_SIZE_BINARY, true),
            dateFormatStyle = runCatching {
                DateFormatStyle.valueOf(prefs.getString(KEY_DATE_STYLE, DateFormatStyle.MEDIUM.name)!!)
            }.getOrDefault(DateFormatStyle.MEDIUM),
            showBookmarkMenu = prefs.getBoolean(KEY_SHOW_BOOKMARK_MENU, true),
            showQuickCommandsBar = prefs.getBoolean(KEY_SHOW_QUICK_BAR, false),
            bookmarks = decodeList(prefs.getString(KEY_BOOKMARKS, null)),
            recentFolderPaths = decodeList(prefs.getString(KEY_RECENTS, null))
        )
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _state.value = _state.value.copy(themeMode = mode)
    }

    fun setViewMode(mode: ViewMode) {
        prefs.edit().putString(KEY_VIEW, mode.name).apply()
        _state.value = _state.value.copy(viewMode = mode)
    }

    fun setSort(field: SortField, order: SortOrder) {
        prefs.edit()
            .putString(KEY_SORT_FIELD, field.name)
            .putString(KEY_SORT_ORDER, order.name)
            .apply()
        _state.value = _state.value.copy(sortField = field, sortOrder = order)
    }

    fun setShowHidden(show: Boolean) {
        prefs.edit().putBoolean(KEY_HIDDEN, show).apply()
        _state.value = _state.value.copy(showHidden = show)
    }

    fun setShowExtensions(show: Boolean) {
        prefs.edit().putBoolean(KEY_EXTENSIONS, show).apply()
        _state.value = _state.value.copy(showExtensions = show)
    }

    fun setMoveToTrashByDefault(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TRASH, enabled).apply()
        _state.value = _state.value.copy(moveToTrashByDefault = enabled)
    }

    fun setConfirmTrashDelete(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONFIRM_TRASH, enabled).apply()
        _state.value = _state.value.copy(confirmTrashDelete = enabled)
    }

    fun setWarnStorageFull(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WARN_FULL, enabled).apply()
        _state.value = _state.value.copy(warnStorageFull = enabled)
    }

    fun setAlwaysShowDrawerIcon(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ALWAYS_DRAWER, enabled).apply()
        _state.value = _state.value.copy(alwaysShowDrawerIcon = enabled)
    }

    fun setSizeUnitBinary(binary: Boolean) {
        prefs.edit().putBoolean(KEY_SIZE_BINARY, binary).apply()
        _state.value = _state.value.copy(sizeUnitBinary = binary)
    }

    fun setDateFormatStyle(style: DateFormatStyle) {
        prefs.edit().putString(KEY_DATE_STYLE, style.name).apply()
        _state.value = _state.value.copy(dateFormatStyle = style)
    }

    fun setShowBookmarkMenu(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_BOOKMARK_MENU, enabled).apply()
        _state.value = _state.value.copy(showBookmarkMenu = enabled)
    }

    fun setShowQuickCommandsBar(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_QUICK_BAR, enabled).apply()
        _state.value = _state.value.copy(showQuickCommandsBar = enabled)
    }

    fun toggleBookmark(path: String): Boolean {
        val current = _state.value.bookmarks
        val added = path !in current
        val updated = if (added) listOf(path) + current else current.filterNot { it == path }
        prefs.edit().putString(KEY_BOOKMARKS, encodeList(updated)).apply()
        _state.value = _state.value.copy(bookmarks = updated)
        return added
    }

    fun removeBookmark(path: String) {
        val updated = _state.value.bookmarks.filterNot { it == path }
        prefs.edit().putString(KEY_BOOKMARKS, encodeList(updated)).apply()
        _state.value = _state.value.copy(bookmarks = updated)
    }

    fun recordRecentFolder(path: String) {
        val updated = (listOf(path) + _state.value.recentFolderPaths.filterNot { it == path }).take(20)
        prefs.edit().putString(KEY_RECENTS, encodeList(updated)).apply()
        _state.value = _state.value.copy(recentFolderPaths = updated)
    }

    fun clearRecentFolders() {
        prefs.edit().remove(KEY_RECENTS).apply()
        _state.value = _state.value.copy(recentFolderPaths = emptyList())
    }

    private fun encodeList(items: List<String>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    private fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            return runCatching {
                val arr = JSONArray(trimmed)
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
            }.getOrDefault(emptyList())
        }
        return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_VIEW = "view_mode"
        private const val KEY_SORT_FIELD = "sort_field"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_HIDDEN = "show_hidden"
        private const val KEY_EXTENSIONS = "show_extensions"
        private const val KEY_TRASH = "move_to_trash"
        private const val KEY_CONFIRM_TRASH = "confirm_trash_delete"
        private const val KEY_WARN_FULL = "warn_storage_full"
        private const val KEY_ALWAYS_DRAWER = "always_show_drawer_icon"
        private const val KEY_SIZE_BINARY = "size_unit_binary"
        private const val KEY_DATE_STYLE = "date_format_style"
        private const val KEY_SHOW_BOOKMARK_MENU = "show_bookmark_menu"
        private const val KEY_SHOW_QUICK_BAR = "show_quick_commands_bar"
        private const val KEY_BOOKMARKS = "bookmarks_list"
        private const val KEY_RECENTS = "recent_folders_list"
    }
}
