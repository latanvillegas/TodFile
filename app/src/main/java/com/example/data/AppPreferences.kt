package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.core.fs.AtomicFileOps
import com.example.core.fs.AudioDspProfile
import com.example.core.fs.AudioDspScope
import com.example.core.fs.AudioQueueLogic
import com.example.core.fs.CustomAudioPreset
import com.example.core.fs.CustomVideoPreset
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import com.example.core.fs.ExternalAccessMode
import com.example.core.fs.FileGroupMode
import com.example.core.fs.FolderSortCodec
import com.example.core.fs.FolderSortConfig
import com.example.core.fs.LocalPlaylist
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.MusicAudioPresetId
import com.example.core.fs.RepeatMode
import com.example.core.fs.SearchMatcher
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.StatusBarMode
import com.example.core.fs.SubtitleStylePrefs
import com.example.core.fs.ThemeMode
import com.example.core.fs.VideoAspectMode
import com.example.core.fs.VideoAudioPresetId
import com.example.core.fs.VideoOrientationMode
import com.example.core.fs.VideoPlayerBehaviorPrefs
import com.example.core.fs.VideoVisualPresetId
import com.example.core.fs.VideoVisualProfile
import com.example.core.fs.ViewMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

enum class ReaderTheme {
    SYSTEM,
    LIGHT,
    AMOLED,
    SEPIA
}

enum class FileOpenMode {
    NATIVE,
    EXTERNAL,
    ASK
}

enum class FileAssociationKey(val prefKey: String) {
    IMAGES("images"),
    VIDEO("video"),
    AUDIO("audio"),
    PDF("pdf"),
    EPUB("epub"),
    TEXT("text"),
    ARCHIVES("archives"),
    OFFICE("office")
}

enum class StartLocation {
    HOME,
    INTERNAL_STORAGE,
    LAST_FOLDER,
    FAVORITE_FOLDER
}

data class UserPrefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val statusBarMode: StatusBarMode = StatusBarMode.SHOW_ALWAYS,
    val externalAccessMode: ExternalAccessMode = ExternalAccessMode.TODFILES_PICKER,
    val viewMode: ViewMode = ViewMode.EXTENDED_LIST,
    val displaySettings: DisplaySettings = DisplaySettings(),
    val folderDisplayOverrides: Map<String, DisplaySettings> = emptyMap(),
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val folderSortOverrides: Map<String, FolderSortConfig> = emptyMap(),
    val groupMode: FileGroupMode = FileGroupMode.NONE,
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
    val recentFolderPaths: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    // P9 — Centralized viewer/player preferences
    val slideshowIntervalSec: Int = 4,
    val slideshowShuffle: Boolean = false,
    val slideshowRepeat: Boolean = true,
    val videoDefaultFitMode: VideoAspectMode = VideoAspectMode.FIT,
    val readerFontSizeSp: Int = 17,
    val readerLineSpacingPct: Int = 150,
    val readerMarginDp: Int = 18,
    val readerTheme: ReaderTheme = ReaderTheme.SYSTEM,
    val hexDefaultBytesPerRow: Int = 16,
    val documentPositions: Map<String, Int> = emptyMap(),
    val documentBookmarks: Map<String, List<Int>> = emptyMap(),
    val safTreeUris: List<String> = emptyList(),
    val playlists: List<LocalPlaylist> = emptyList(),
    val fileAssociations: Map<String, FileOpenMode> = emptyMap(),
    // P3 — Home screen customization
    val homeHiddenTileKeys: Set<String> = emptySet(),
    val homeTileOrder: List<String> = emptyList(),
    val homeColumns: Int = 0, // 0 = adaptive auto, 2..5 manual
    val homeItemScalePct: Int = 100, // 80..130
    val homePinnedPaths: List<String> = emptyList(),
    val startLocation: StartLocation = StartLocation.HOME,
    val startFavoritePath: String? = null,
    // P0-P3 — Multimedia DSP, visual processing, subtitles & player behavior (all effects OFF by default)
    val mediaEfficiencyMode: MediaEfficiencyMode = MediaEfficiencyMode.ORIGINAL,
    val musicDspProfile: AudioDspProfile = AudioDspProfile(enabled = false, presetId = MusicAudioPresetId.FLAT.key),
    val videoDspProfile: AudioDspProfile = AudioDspProfile(enabled = false, presetId = VideoAudioPresetId.ORIGINAL.key),
    val customAudioPresets: List<CustomAudioPreset> = emptyList(),
    val videoVisualProfile: VideoVisualProfile = VideoVisualProfile(enabled = false, presetId = VideoVisualPresetId.ORIGINAL),
    val customVideoPresets: List<CustomVideoPreset> = emptyList(),
    val subtitleStylePrefs: SubtitleStylePrefs = SubtitleStylePrefs(),
    val videoBehaviorPrefs: VideoPlayerBehaviorPrefs = VideoPlayerBehaviorPrefs(),
    val videoPositions: Map<String, Long> = emptyMap(),
    // Music library & player expansion preferences
    val favoriteAudioPaths: List<String> = emptyList(),
    val audioPlayHistory: List<String> = emptyList(),
    val audioPlayCounts: Map<String, Int> = emptyMap(),
    val audioShowRemainingTime: Boolean = false,
    val audioLastQueuePaths: List<String> = emptyList(),
    val audioLastQueueIndex: Int = 0,
    val audioLastPositionMs: Long = 0L,
    val audioPitchSemitones: Float = 0f,
    val audioPlaybackSpeed: Float = 1.0f,
    val audioShuffle: Boolean = false,
    val audioRepeatMode: RepeatMode = RepeatMode.OFF,
    val autoLockVaultOnBackground: Boolean = true
) {
    fun effectiveDisplayFor(folderPath: String?): DisplaySettings =
        DisplayLayoutMath.resolveEffectiveSettings(displaySettings, folderDisplayOverrides, folderPath)

    fun hasFolderOverride(folderPath: String?): Boolean {
        if (folderPath.isNullOrBlank()) return false
        return DisplayLayoutMath.normalizeFolderKey(folderPath) in folderDisplayOverrides
    }

    fun effectiveSortFor(folderPath: String?): FolderSortConfig {
        if (!folderPath.isNullOrBlank()) {
            val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
            folderSortOverrides[key]?.let { return it }
        }
        return FolderSortConfig(sortField, sortOrder)
    }

    fun hasFolderSortOverride(folderPath: String?): Boolean {
        if (folderPath.isNullOrBlank()) return false
        return DisplayLayoutMath.normalizeFolderKey(folderPath) in folderSortOverrides
    }

    fun openModeFor(category: FileAssociationKey): FileOpenMode =
        fileAssociations[category.prefKey] ?: FileOpenMode.NATIVE

    fun documentPositionFor(path: String): Int = documentPositions[path] ?: 0

    fun documentBookmarksFor(path: String): List<Int> = documentBookmarks[path].orEmpty()

    fun videoPositionFor(path: String): Long = videoPositions[path] ?: 0L

    fun audioDspProfileFor(scope: AudioDspScope): AudioDspProfile =
        if (scope == AudioDspScope.VIDEO) videoDspProfile else musicDspProfile

    fun customAudioPresetsFor(scope: AudioDspScope): List<CustomAudioPreset> =
        customAudioPresets.filter { it.scope == scope }
}

class AppPreferences(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Dedicated off-main-thread atomic JSON store for large collections (playlists, resume maps,
     * audio queues, play counts) so `SharedPreferences.apply()` never stalls `QueuedWork` on
     * `Activity.onStop()`. Transparently migrates existing keys from `todfiles_prefs.xml` on first read.
     */
    private val asyncDir = File(appContext.filesDir, "prefs_async")
    private val asyncShadowCache = ConcurrentHashMap<String, String>()
    private val ioWriterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private fun readAsyncCollectionJson(key: String): String? {
        asyncShadowCache[key]?.let { cached ->
            return cached.ifEmpty { null }
        }
        val file = File(asyncDir, "$key.json")
        if (file.exists() && file.isFile) {
            val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (content != null) {
                asyncShadowCache[key] = content
                return content.ifEmpty { null }
            }
        }
        val legacy = prefs.getString(key, null)
        if (!legacy.isNullOrBlank()) {
            asyncShadowCache[key] = legacy
            writeAsyncCollectionJson(key, legacy, migrateFromPrefs = true)
            return legacy
        }
        return null
    }

    private fun writeAsyncCollectionJson(key: String, rawJson: String, migrateFromPrefs: Boolean = false) {
        asyncShadowCache[key] = rawJson
        ioWriterScope.launch {
            runCatching {
                if (!asyncDir.exists()) asyncDir.mkdirs()
                val target = File(asyncDir, "$key.json")
                val tmp = AtomicFileOps.tempFileFor(target, uniqueNonce = true)
                try {
                    FileOutputStream(tmp).use {
                        it.write(rawJson.toByteArray(Charsets.UTF_8))
                        it.flush()
                    }
                    AtomicFileOps.syncFile(tmp)
                    AtomicFileOps.replaceAtomically(tmp, target)
                    if (migrateFromPrefs || prefs.contains(key)) {
                        prefs.edit().remove(key).apply()
                    }
                } catch (t: Throwable) {
                    AtomicFileOps.deleteQuietly(tmp)
                }
            }
        }
    }

    private fun removeAsyncCollectionJson(key: String) {
        asyncShadowCache[key] = ""
        ioWriterScope.launch {
            runCatching {
                AtomicFileOps.deleteQuietly(File(asyncDir, "$key.json"))
                if (prefs.contains(key)) {
                    prefs.edit().remove(key).apply()
                }
            }
        }
    }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<UserPrefs> = _state.asStateFlow()

    private fun load(): UserPrefs {
        val storedView = ViewMode.fromStored(prefs.getString(KEY_VIEW, ViewMode.EXTENDED_LIST.name))
        val globalDisplay = DisplaySettings(
            viewMode = storedView,
            iconScalePercent = prefs.getInt(KEY_ICON_SCALE, 100),
            textScalePercent = prefs.getInt(KEY_TEXT_SCALE, 100),
            rowHeightDp = prefs.getInt(KEY_ROW_HEIGHT, 0),
            itemSpacingDp = prefs.getInt(KEY_ITEM_SPACING, 8),
            manualColumns = prefs.getInt(KEY_MANUAL_COLUMNS, 0)
        ).normalized()
        val overrides = DisplayLayoutMath.decodeFolderOverrides(prefs.getString(KEY_FOLDER_OVERRIDES, null))
        val sortOverrides = FolderSortCodec.decode(prefs.getString(KEY_FOLDER_SORT_OVERRIDES, null))
        return UserPrefs(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name)!!)
            }.getOrDefault(ThemeMode.SYSTEM),
            statusBarMode = runCatching {
                StatusBarMode.valueOf(prefs.getString(KEY_STATUS_BAR_MODE, StatusBarMode.SHOW_ALWAYS.name)!!)
            }.getOrDefault(StatusBarMode.SHOW_ALWAYS),
            externalAccessMode = parseExternalAccessMode(prefs),
            viewMode = globalDisplay.viewMode,
            displaySettings = globalDisplay,
            folderDisplayOverrides = overrides,
            sortField = runCatching {
                SortField.valueOf(prefs.getString(KEY_SORT_FIELD, SortField.NAME.name)!!)
            }.getOrDefault(SortField.NAME),
            sortOrder = runCatching {
                SortOrder.valueOf(prefs.getString(KEY_SORT_ORDER, SortOrder.ASC.name)!!)
            }.getOrDefault(SortOrder.ASC),
            folderSortOverrides = sortOverrides,
            groupMode = runCatching {
                FileGroupMode.valueOf(prefs.getString(KEY_GROUP_MODE, FileGroupMode.NONE.name)!!)
            }.getOrDefault(FileGroupMode.NONE),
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
            recentFolderPaths = decodeList(prefs.getString(KEY_RECENTS, null)),
            searchHistory = decodeList(prefs.getString(KEY_SEARCH_HISTORY, null)),
            slideshowIntervalSec = prefs.getInt(KEY_SLIDESHOW_INTERVAL, 4).coerceIn(2, 15),
            slideshowShuffle = prefs.getBoolean(KEY_SLIDESHOW_SHUFFLE, false),
            slideshowRepeat = prefs.getBoolean(KEY_SLIDESHOW_REPEAT, true),
            videoDefaultFitMode = runCatching {
                VideoAspectMode.valueOf(prefs.getString(KEY_VIDEO_FIT_MODE, VideoAspectMode.FIT.name)!!)
            }.getOrDefault(VideoAspectMode.FIT),
            readerFontSizeSp = prefs.getInt(KEY_READER_FONT_SIZE, 17).coerceIn(12, 30),
            readerLineSpacingPct = prefs.getInt(KEY_READER_LINE_SPACING, 150).coerceIn(110, 220),
            readerMarginDp = prefs.getInt(KEY_READER_MARGIN, 18).coerceIn(8, 40),
            readerTheme = runCatching {
                ReaderTheme.valueOf(prefs.getString(KEY_READER_THEME, ReaderTheme.SYSTEM.name)!!)
            }.getOrDefault(ReaderTheme.SYSTEM),
            hexDefaultBytesPerRow = prefs.getInt(KEY_HEX_BPR, 16).let { if (it == 8 || it == 32) it else 16 },
            documentPositions = decodeIntMap(readAsyncCollectionJson(KEY_DOC_POSITIONS)),
            documentBookmarks = decodeIntListMap(readAsyncCollectionJson(KEY_DOC_BOOKMARKS)),
            safTreeUris = decodeList(prefs.getString(KEY_SAF_TREE_URIS, null)),
            playlists = decodePlaylists(readAsyncCollectionJson(KEY_PLAYLISTS)),
            fileAssociations = decodeAssociations(prefs.getString(KEY_FILE_ASSOCIATIONS, null)),
            homeHiddenTileKeys = decodeList(prefs.getString(KEY_HOME_HIDDEN_KEYS, null)).toSet(),
            homeTileOrder = decodeList(prefs.getString(KEY_HOME_TILE_ORDER, null)),
            homeColumns = prefs.getInt(KEY_HOME_COLUMNS, 0).let { if (it in 2..6) it else 0 },
            homeItemScalePct = prefs.getInt(KEY_HOME_SCALE_PCT, 100).coerceIn(80, 220),
            homePinnedPaths = decodeList(prefs.getString(KEY_HOME_PINNED_PATHS, null)),
            startLocation = runCatching {
                StartLocation.valueOf(prefs.getString(KEY_START_LOCATION, StartLocation.HOME.name)!!)
            }.getOrDefault(StartLocation.HOME),
            startFavoritePath = prefs.getString(KEY_START_FAVORITE_PATH, null)?.takeIf { it.isNotBlank() },
            mediaEfficiencyMode = runCatching {
                MediaEfficiencyMode.valueOf(prefs.getString(KEY_MEDIA_EFFICIENCY_MODE, MediaEfficiencyMode.ORIGINAL.name)!!)
            }.getOrDefault(MediaEfficiencyMode.ORIGINAL),
            musicDspProfile = decodeAudioDspProfile(
                prefs.getString(KEY_MUSIC_DSP_PROFILE, null),
                AudioDspScope.MUSIC
            ),
            videoDspProfile = decodeAudioDspProfile(
                prefs.getString(KEY_VIDEO_DSP_PROFILE, null),
                AudioDspScope.VIDEO
            ),
            customAudioPresets = decodeCustomAudioPresets(prefs.getString(KEY_CUSTOM_AUDIO_PRESETS, null)),
            videoVisualProfile = decodeVideoVisualProfile(prefs.getString(KEY_VIDEO_VISUAL_PROFILE, null)),
            customVideoPresets = decodeCustomVideoPresets(prefs.getString(KEY_CUSTOM_VIDEO_PRESETS, null)),
            subtitleStylePrefs = decodeSubtitleStyle(prefs.getString(KEY_SUBTITLE_STYLE, null)),
            videoBehaviorPrefs = decodeVideoBehavior(prefs.getString(KEY_VIDEO_BEHAVIOR, null)),
            videoPositions = decodeLongMap(readAsyncCollectionJson(KEY_VIDEO_POSITIONS)),
            favoriteAudioPaths = decodeList(prefs.getString(KEY_AUDIO_FAVORITES, null)),
            audioPlayHistory = decodeList(readAsyncCollectionJson(KEY_AUDIO_HISTORY)),
            audioPlayCounts = decodeIntMap(readAsyncCollectionJson(KEY_AUDIO_PLAY_COUNTS)),
            audioShowRemainingTime = prefs.getBoolean(KEY_AUDIO_SHOW_REMAINING, false),
            audioLastQueuePaths = decodeList(readAsyncCollectionJson(KEY_AUDIO_LAST_QUEUE)),
            audioLastQueueIndex = prefs.getInt(KEY_AUDIO_LAST_INDEX, 0).coerceAtLeast(0),
            audioLastPositionMs = prefs.getLong(KEY_AUDIO_LAST_POS, 0L).coerceAtLeast(0L),
            audioPitchSemitones = prefs.getFloat(KEY_AUDIO_PITCH_ST, 0f).coerceIn(-12f, 12f),
            audioPlaybackSpeed = prefs.getFloat(KEY_AUDIO_SPEED, 1.0f).coerceIn(0.5f, 2.0f),
            audioShuffle = prefs.getBoolean(KEY_AUDIO_SHUFFLE, false),
            audioRepeatMode = runCatching {
                RepeatMode.valueOf(prefs.getString(KEY_AUDIO_REPEAT_MODE, RepeatMode.OFF.name)!!)
            }.getOrDefault(RepeatMode.OFF),
            autoLockVaultOnBackground = prefs.getBoolean(KEY_AUTO_LOCK_VAULT, true)
        )
    }

    fun setAutoLockVaultOnBackground(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_LOCK_VAULT, enabled).apply()
        _state.value = _state.value.copy(autoLockVaultOnBackground = enabled)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _state.value = _state.value.copy(themeMode = mode)
    }

    fun setStatusBarMode(mode: StatusBarMode) {
        prefs.edit().putString(KEY_STATUS_BAR_MODE, mode.name).apply()
        _state.value = _state.value.copy(statusBarMode = mode)
    }

    fun setExternalAccessMode(mode: ExternalAccessMode) {
        prefs.edit().putString(KEY_EXTERNAL_ACCESS_MODE, mode.name).apply()
        _state.value = _state.value.copy(externalAccessMode = mode)
    }

    fun setViewMode(mode: ViewMode, folderPath: String? = null) {
        if (!folderPath.isNullOrBlank() && _state.value.hasFolderOverride(folderPath)) {
            val current = _state.value.effectiveDisplayFor(folderPath)
            updateDisplaySettings(current.copy(viewMode = mode), folderPath = folderPath)
            return
        }
        val updated = _state.value.displaySettings.copy(viewMode = mode).normalized()
        prefs.edit().putString(KEY_VIEW, mode.name).apply()
        _state.value = _state.value.copy(viewMode = mode, displaySettings = updated)
    }

    fun updateDisplaySettings(settings: DisplaySettings, folderPath: String? = null) {
        val safe = settings.normalized()
        if (folderPath.isNullOrBlank()) {
            prefs.edit()
                .putString(KEY_VIEW, safe.viewMode.name)
                .putInt(KEY_ICON_SCALE, safe.iconScalePercent)
                .putInt(KEY_TEXT_SCALE, safe.textScalePercent)
                .putInt(KEY_ROW_HEIGHT, safe.rowHeightDp)
                .putInt(KEY_ITEM_SPACING, safe.itemSpacingDp)
                .putInt(KEY_MANUAL_COLUMNS, safe.manualColumns)
                .apply()
            _state.value = _state.value.copy(
                viewMode = safe.viewMode,
                displaySettings = safe
            )
        } else {
            val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
            val updatedMap = LinkedHashMap(_state.value.folderDisplayOverrides)
            updatedMap.remove(key)
            updatedMap[key] = safe
            while (updatedMap.size > DisplayLayoutMath.MAX_FOLDER_OVERRIDES) {
                val oldest = updatedMap.keys.firstOrNull() ?: break
                updatedMap.remove(oldest)
            }
            prefs.edit()
                .putString(KEY_FOLDER_OVERRIDES, DisplayLayoutMath.encodeFolderOverrides(updatedMap))
                .apply()
            _state.value = _state.value.copy(folderDisplayOverrides = updatedMap)
        }
    }

    fun resetDisplaySettings(folderPath: String? = null) {
        if (folderPath.isNullOrBlank()) {
            updateDisplaySettings(DisplaySettings(), folderPath = null)
        } else {
            val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
            val updatedMap = LinkedHashMap(_state.value.folderDisplayOverrides)
            if (updatedMap.remove(key) != null) {
                prefs.edit()
                    .putString(KEY_FOLDER_OVERRIDES, DisplayLayoutMath.encodeFolderOverrides(updatedMap))
                    .apply()
                _state.value = _state.value.copy(folderDisplayOverrides = updatedMap)
            }
        }
    }

    fun setSort(field: SortField, order: SortOrder, folderPath: String? = null) {
        if (!folderPath.isNullOrBlank()) {
            val updated = FolderSortCodec.putBounded(
                _state.value.folderSortOverrides,
                folderPath,
                FolderSortConfig(field, order)
            )
            prefs.edit().putString(KEY_FOLDER_SORT_OVERRIDES, FolderSortCodec.encode(updated)).apply()
            _state.value = _state.value.copy(folderSortOverrides = updated)
        } else {
            prefs.edit()
                .putString(KEY_SORT_FIELD, field.name)
                .putString(KEY_SORT_ORDER, order.name)
                .apply()
            _state.value = _state.value.copy(sortField = field, sortOrder = order)
        }
    }

    fun resetFolderSort(folderPath: String) {
        val key = DisplayLayoutMath.normalizeFolderKey(folderPath)
        val updated = LinkedHashMap(_state.value.folderSortOverrides)
        if (updated.remove(key) != null) {
            prefs.edit().putString(KEY_FOLDER_SORT_OVERRIDES, FolderSortCodec.encode(updated)).apply()
            _state.value = _state.value.copy(folderSortOverrides = updated)
        }
    }

    fun setGroupMode(mode: FileGroupMode) {
        prefs.edit().putString(KEY_GROUP_MODE, mode.name).apply()
        _state.value = _state.value.copy(groupMode = mode)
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
        val clean = if (path.length > 1) path.trimEnd('/') else path
        val updated = (listOf(clean) + _state.value.recentFolderPaths.filterNot {
            val other = if (it.length > 1) it.trimEnd('/') else it
            other == clean
        }).take(20)
        prefs.edit().putString(KEY_RECENTS, encodeList(updated)).apply()
        _state.value = _state.value.copy(recentFolderPaths = updated)
    }

    fun removeRecentFolder(path: String) {
        val clean = if (path.length > 1) path.trimEnd('/') else path
        val updated = _state.value.recentFolderPaths.filterNot {
            val other = if (it.length > 1) it.trimEnd('/') else it
            other == clean
        }
        prefs.edit().putString(KEY_RECENTS, encodeList(updated)).apply()
        _state.value = _state.value.copy(recentFolderPaths = updated)
    }

    fun clearRecentFolders() {
        prefs.edit().remove(KEY_RECENTS).apply()
        _state.value = _state.value.copy(recentFolderPaths = emptyList())
    }

    fun recordSearchQuery(query: String) {
        val updated = SearchMatcher.recordHistory(_state.value.searchHistory, query)
        if (updated == _state.value.searchHistory) return
        prefs.edit().putString(KEY_SEARCH_HISTORY, encodeList(updated)).apply()
        _state.value = _state.value.copy(searchHistory = updated)
    }

    fun removeSearchHistoryItem(query: String) {
        val updated = _state.value.searchHistory.filterNot { it.equals(query, ignoreCase = true) }
        prefs.edit().putString(KEY_SEARCH_HISTORY, encodeList(updated)).apply()
        _state.value = _state.value.copy(searchHistory = updated)
    }

    fun clearSearchHistory() {
        prefs.edit().remove(KEY_SEARCH_HISTORY).apply()
        _state.value = _state.value.copy(searchHistory = emptyList())
    }

    // ---- P9 Centralized Viewer & Player Preferences ----

    fun setSlideshowDefaults(intervalSec: Int, shuffle: Boolean, repeat: Boolean) {
        val safeSec = intervalSec.coerceIn(2, 15)
        prefs.edit()
            .putInt(KEY_SLIDESHOW_INTERVAL, safeSec)
            .putBoolean(KEY_SLIDESHOW_SHUFFLE, shuffle)
            .putBoolean(KEY_SLIDESHOW_REPEAT, repeat)
            .apply()
        _state.value = _state.value.copy(
            slideshowIntervalSec = safeSec,
            slideshowShuffle = shuffle,
            slideshowRepeat = repeat
        )
    }

    fun setVideoDefaultFitMode(mode: VideoAspectMode) {
        prefs.edit().putString(KEY_VIDEO_FIT_MODE, mode.name).apply()
        _state.value = _state.value.copy(videoDefaultFitMode = mode)
    }

    fun setReaderPrefs(
        fontSizeSp: Int = _state.value.readerFontSizeSp,
        lineSpacingPct: Int = _state.value.readerLineSpacingPct,
        marginDp: Int = _state.value.readerMarginDp,
        theme: ReaderTheme = _state.value.readerTheme
    ) {
        val fs = fontSizeSp.coerceIn(12, 30)
        val ls = lineSpacingPct.coerceIn(110, 220)
        val mg = marginDp.coerceIn(8, 40)
        prefs.edit()
            .putInt(KEY_READER_FONT_SIZE, fs)
            .putInt(KEY_READER_LINE_SPACING, ls)
            .putInt(KEY_READER_MARGIN, mg)
            .putString(KEY_READER_THEME, theme.name)
            .apply()
        _state.value = _state.value.copy(
            readerFontSizeSp = fs,
            readerLineSpacingPct = ls,
            readerMarginDp = mg,
            readerTheme = theme
        )
    }

    fun setHexDefaultBytesPerRow(bpr: Int) {
        val safe = if (bpr == 8 || bpr == 32) bpr else 16
        prefs.edit().putInt(KEY_HEX_BPR, safe).apply()
        _state.value = _state.value.copy(hexDefaultBytesPerRow = safe)
    }

    fun saveDocumentPosition(path: String, position: Int) {
        val map = LinkedHashMap(_state.value.documentPositions)
        map.remove(path)
        map[path] = position.coerceAtLeast(0)
        while (map.size > MAX_DOC_STATES) {
            val oldest = map.keys.firstOrNull() ?: break
            map.remove(oldest)
        }
        writeAsyncCollectionJson(KEY_DOC_POSITIONS, encodeIntMap(map))
        _state.value = _state.value.copy(documentPositions = map)
    }

    fun toggleDocumentBookmark(path: String, position: Int): Boolean {
        val map = LinkedHashMap(_state.value.documentBookmarks)
        val existing = map[path].orEmpty().toMutableList()
        val added = if (position in existing) {
            existing.remove(position)
            false
        } else {
            existing.add(position)
            existing.sort()
            true
        }
        if (existing.isEmpty()) map.remove(path) else map[path] = existing.take(MAX_BOOKMARKS_PER_DOC)
        while (map.size > MAX_DOC_STATES) {
            val oldest = map.keys.firstOrNull() ?: break
            map.remove(oldest)
        }
        writeAsyncCollectionJson(KEY_DOC_BOOKMARKS, encodeIntListMap(map))
        _state.value = _state.value.copy(documentBookmarks = map)
        return added
    }

    fun addSafTreeUri(uriString: String) {
        val current = _state.value.safTreeUris
        if (uriString in current) return
        val updated = (listOf(uriString) + current).take(MAX_SAF_TREES)
        prefs.edit().putString(KEY_SAF_TREE_URIS, encodeList(updated)).apply()
        _state.value = _state.value.copy(safTreeUris = updated)
    }

    fun removeSafTreeUri(uriString: String) {
        val updated = _state.value.safTreeUris.filterNot { it == uriString }
        prefs.edit().putString(KEY_SAF_TREE_URIS, encodeList(updated)).apply()
        _state.value = _state.value.copy(safTreeUris = updated)
    }

    fun savePlaylists(playlists: List<LocalPlaylist>) {
        val bounded = playlists.take(MAX_PLAYLISTS)
        writeAsyncCollectionJson(KEY_PLAYLISTS, encodePlaylists(bounded))
        _state.value = _state.value.copy(playlists = bounded)
    }

    fun setFileAssociation(category: FileAssociationKey, mode: FileOpenMode) {
        val map = LinkedHashMap(_state.value.fileAssociations)
        if (mode == FileOpenMode.NATIVE) map.remove(category.prefKey) else map[category.prefKey] = mode
        prefs.edit().putString(KEY_FILE_ASSOCIATIONS, encodeAssociations(map)).apply()
        _state.value = _state.value.copy(fileAssociations = map)
    }

    fun resetFileAssociations() {
        prefs.edit().remove(KEY_FILE_ASSOCIATIONS).apply()
        _state.value = _state.value.copy(fileAssociations = emptyMap())
    }

    // =========================================================================
    // P3 — Home Screen Customization
    // =========================================================================

    fun setHomeCustomization(
        hiddenKeys: Set<String>,
        tileOrder: List<String>,
        columns: Int,
        itemScalePct: Int,
        pinnedPaths: List<String>,
        startLocation: StartLocation,
        startFavoritePath: String?
    ) {
        val safeCols = if (columns in 2..6) columns else 0
        val safeScale = itemScalePct.coerceIn(80, 220)
        val safePinned = pinnedPaths.distinct().take(MAX_HOME_PINNED)
        val safeOrder = tileOrder.distinct().take(32)
        val safeFav = startFavoritePath?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit()
            .putString(KEY_HOME_HIDDEN_KEYS, encodeList(hiddenKeys.toList()))
            .putString(KEY_HOME_TILE_ORDER, encodeList(safeOrder))
            .putInt(KEY_HOME_COLUMNS, safeCols)
            .putInt(KEY_HOME_SCALE_PCT, safeScale)
            .putString(KEY_HOME_PINNED_PATHS, encodeList(safePinned))
            .putString(KEY_START_LOCATION, startLocation.name)
            .apply {
                if (safeFav != null) putString(KEY_START_FAVORITE_PATH, safeFav)
                else remove(KEY_START_FAVORITE_PATH)
            }
            .apply()
        _state.value = _state.value.copy(
            homeHiddenTileKeys = hiddenKeys,
            homeTileOrder = safeOrder,
            homeColumns = safeCols,
            homeItemScalePct = safeScale,
            homePinnedPaths = safePinned,
            startLocation = startLocation,
            startFavoritePath = safeFav
        )
    }

    fun toggleHomePinnedPath(path: String) {
        val current = _state.value.homePinnedPaths
        val updated = if (path in current) current.filterNot { it == path }
        else (listOf(path) + current).take(MAX_HOME_PINNED)
        prefs.edit().putString(KEY_HOME_PINNED_PATHS, encodeList(updated)).apply()
        _state.value = _state.value.copy(homePinnedPaths = updated)
    }

    fun resetHomeCustomization() {
        prefs.edit()
            .remove(KEY_HOME_HIDDEN_KEYS)
            .remove(KEY_HOME_TILE_ORDER)
            .remove(KEY_HOME_COLUMNS)
            .remove(KEY_HOME_SCALE_PCT)
            .remove(KEY_HOME_PINNED_PATHS)
            .remove(KEY_START_LOCATION)
            .remove(KEY_START_FAVORITE_PATH)
            .apply()
        _state.value = _state.value.copy(
            homeHiddenTileKeys = emptySet(),
            homeTileOrder = emptyList(),
            homeColumns = 0,
            homeItemScalePct = 100,
            homePinnedPaths = emptyList(),
            startLocation = StartLocation.HOME,
            startFavoritePath = null
        )
    }

    // =========================================================================
    // P0–P3 — Multimedia DSP, Visual Processing, Subtitles & Video Behavior
    // =========================================================================

    fun reloadFromDisk(): UserPrefs {
        val loaded = load()
        _state.value = loaded
        return loaded
    }

    fun setMediaEfficiencyMode(mode: MediaEfficiencyMode) {
        prefs.edit().putString(KEY_MEDIA_EFFICIENCY_MODE, mode.name).apply()
        _state.value = _state.value.copy(mediaEfficiencyMode = mode)
    }

    fun setAudioDspProfile(scope: AudioDspScope, profile: AudioDspProfile) {
        val safe = profile.normalized(scope)
        val key = if (scope == AudioDspScope.VIDEO) KEY_VIDEO_DSP_PROFILE else KEY_MUSIC_DSP_PROFILE
        prefs.edit().putString(key, encodeAudioDspProfile(safe)).apply()
        _state.value = if (scope == AudioDspScope.VIDEO) {
            _state.value.copy(videoDspProfile = safe)
        } else {
            _state.value.copy(musicDspProfile = safe)
        }
    }

    fun resetAudioDspProfile(scope: AudioDspScope) {
        val defaultProfile = if (scope == AudioDspScope.VIDEO) {
            AudioDspProfile(enabled = false, presetId = VideoAudioPresetId.ORIGINAL.key)
        } else {
            AudioDspProfile(enabled = false, presetId = MusicAudioPresetId.FLAT.key)
        }
        setAudioDspProfile(scope, defaultProfile)
    }

    fun saveCustomAudioPreset(scope: AudioDspScope, name: String, profile: AudioDspProfile): CustomAudioPreset? {
        val cleanName = name.trim().take(40)
        if (cleanName.isEmpty()) return null
        val safe = profile.normalized(scope).copy(presetId = "CUSTOM")
        val preset = CustomAudioPreset(
            id = "ap_${System.currentTimeMillis()}_${cleanName.hashCode().toUInt()}",
            name = cleanName,
            scope = scope,
            profile = safe
        )
        val updated = (listOf(preset) + _state.value.customAudioPresets).take(MAX_CUSTOM_PRESETS)
        prefs.edit().putString(KEY_CUSTOM_AUDIO_PRESETS, encodeCustomAudioPresets(updated)).apply()
        _state.value = _state.value.copy(customAudioPresets = updated)
        return preset
    }

    fun renameCustomAudioPreset(id: String, newName: String) {
        val clean = newName.trim().take(40)
        if (clean.isEmpty()) return
        val updated = _state.value.customAudioPresets.map { if (it.id == id) it.copy(name = clean) else it }
        prefs.edit().putString(KEY_CUSTOM_AUDIO_PRESETS, encodeCustomAudioPresets(updated)).apply()
        _state.value = _state.value.copy(customAudioPresets = updated)
    }

    fun deleteCustomAudioPreset(id: String) {
        val updated = _state.value.customAudioPresets.filterNot { it.id == id }
        prefs.edit().putString(KEY_CUSTOM_AUDIO_PRESETS, encodeCustomAudioPresets(updated)).apply()
        _state.value = _state.value.copy(customAudioPresets = updated)
    }

    fun setVideoVisualProfile(profile: VideoVisualProfile) {
        val safe = profile.normalized()
        prefs.edit().putString(KEY_VIDEO_VISUAL_PROFILE, encodeVideoVisualProfile(safe)).apply()
        _state.value = _state.value.copy(videoVisualProfile = safe)
    }

    fun resetVideoVisualProfile() {
        setVideoVisualProfile(VideoVisualProfile(enabled = false, presetId = VideoVisualPresetId.ORIGINAL))
    }

    fun saveCustomVideoPreset(name: String, profile: VideoVisualProfile): CustomVideoPreset? {
        val cleanName = name.trim().take(40)
        if (cleanName.isEmpty()) return null
        val safe = profile.normalized().copy(presetId = VideoVisualPresetId.CUSTOM)
        val preset = CustomVideoPreset(
            id = "vp_${System.currentTimeMillis()}_${cleanName.hashCode().toUInt()}",
            name = cleanName,
            profile = safe
        )
        val updated = (listOf(preset) + _state.value.customVideoPresets).take(MAX_CUSTOM_PRESETS)
        prefs.edit().putString(KEY_CUSTOM_VIDEO_PRESETS, encodeCustomVideoPresets(updated)).apply()
        _state.value = _state.value.copy(customVideoPresets = updated)
        return preset
    }

    fun renameCustomVideoPreset(id: String, newName: String) {
        val clean = newName.trim().take(40)
        if (clean.isEmpty()) return
        val updated = _state.value.customVideoPresets.map { if (it.id == id) it.copy(name = clean) else it }
        prefs.edit().putString(KEY_CUSTOM_VIDEO_PRESETS, encodeCustomVideoPresets(updated)).apply()
        _state.value = _state.value.copy(customVideoPresets = updated)
    }

    fun deleteCustomVideoPreset(id: String) {
        val updated = _state.value.customVideoPresets.filterNot { it.id == id }
        prefs.edit().putString(KEY_CUSTOM_VIDEO_PRESETS, encodeCustomVideoPresets(updated)).apply()
        _state.value = _state.value.copy(customVideoPresets = updated)
    }

    fun setSubtitleStylePrefs(style: SubtitleStylePrefs) {
        val safe = style.normalized()
        prefs.edit().putString(KEY_SUBTITLE_STYLE, encodeSubtitleStyle(safe)).apply()
        _state.value = _state.value.copy(subtitleStylePrefs = safe)
    }

    fun resetSubtitleStylePrefs() {
        setSubtitleStylePrefs(SubtitleStylePrefs())
    }

    fun setVideoBehaviorPrefs(behavior: VideoPlayerBehaviorPrefs) {
        val safe = behavior.normalized()
        prefs.edit().putString(KEY_VIDEO_BEHAVIOR, encodeVideoBehavior(safe)).apply()
        _state.value = _state.value.copy(videoBehaviorPrefs = safe)
    }

    fun saveVideoPosition(path: String, positionMs: Long, durationMs: Long) {
        if (path.isBlank()) return
        val map = LinkedHashMap(_state.value.videoPositions)
        // Clear finished videos (>95% or <3s remaining) so next open starts fresh.
        val nearEnd = durationMs > 0L && (positionMs >= durationMs - 3_000L || positionMs.toFloat() / durationMs.toFloat() > 0.95f)
        if (positionMs < 3_000L || nearEnd) {
            if (map.remove(path) == null) return
        } else {
            map.remove(path)
            map[path] = positionMs
            while (map.size > MAX_VIDEO_POSITIONS) {
                val oldest = map.keys.firstOrNull() ?: break
                map.remove(oldest)
            }
        }
        writeAsyncCollectionJson(KEY_VIDEO_POSITIONS, encodeLongMap(map))
        _state.value = _state.value.copy(videoPositions = map)
    }

    fun toggleFavoriteAudio(path: String): Boolean {
        if (path.isBlank()) return false
        val current = _state.value.favoriteAudioPaths
        val added = path !in current
        val updated = if (added) (listOf(path) + current).take(MAX_AUDIO_FAVORITES)
        else current.filterNot { it == path }
        prefs.edit().putString(KEY_AUDIO_FAVORITES, encodeList(updated)).apply()
        _state.value = _state.value.copy(favoriteAudioPaths = updated)
        return added
    }

    fun recordAudioPlayed(path: String) {
        if (path.isBlank()) return
        val history = (listOf(path) + _state.value.audioPlayHistory.filterNot { it == path }).take(MAX_AUDIO_HISTORY)
        val counts = LinkedHashMap(_state.value.audioPlayCounts)
        counts[path] = ((counts[path] ?: 0) + 1).coerceAtMost(999_999)
        while (counts.size > MAX_AUDIO_HISTORY * 2) {
            val oldest = counts.keys.firstOrNull() ?: break
            counts.remove(oldest)
        }
        writeAsyncCollectionJson(KEY_AUDIO_HISTORY, encodeList(history))
        writeAsyncCollectionJson(KEY_AUDIO_PLAY_COUNTS, encodeIntMap(counts))
        _state.value = _state.value.copy(audioPlayHistory = history, audioPlayCounts = counts)
    }

    fun setAudioShowRemainingTime(showRemaining: Boolean) {
        prefs.edit().putBoolean(KEY_AUDIO_SHOW_REMAINING, showRemaining).apply()
        _state.value = _state.value.copy(audioShowRemainingTime = showRemaining)
    }

    fun saveAudioPlaybackState(queuePaths: List<String>, index: Int, positionMs: Long) {
        val window = AudioQueueLogic.windowForPersistence(queuePaths, index, MAX_AUDIO_QUEUE)
        val safePos = if (window.paths.isEmpty()) 0L else positionMs.coerceAtLeast(0L)
        writeAsyncCollectionJson(KEY_AUDIO_LAST_QUEUE, encodeList(window.paths))
        prefs.edit()
            .putInt(KEY_AUDIO_LAST_INDEX, window.index)
            .putLong(KEY_AUDIO_LAST_POS, safePos)
            .apply()
        _state.value = _state.value.copy(
            audioLastQueuePaths = window.paths,
            audioLastQueueIndex = window.index,
            audioLastPositionMs = safePos
        )
    }

    fun setAudioSpeedAndPitch(speed: Float, pitchSemitones: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitchSemitones.coerceIn(-12f, 12f)
        prefs.edit()
            .putFloat(KEY_AUDIO_SPEED, safeSpeed)
            .putFloat(KEY_AUDIO_PITCH_ST, safePitch)
            .apply()
        _state.value = _state.value.copy(audioPlaybackSpeed = safeSpeed, audioPitchSemitones = safePitch)
    }

    fun setAudioShuffle(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUDIO_SHUFFLE, enabled).apply()
        _state.value = _state.value.copy(audioShuffle = enabled)
    }

    fun setAudioRepeatMode(mode: RepeatMode) {
        prefs.edit().putString(KEY_AUDIO_REPEAT_MODE, mode.name).apply()
        _state.value = _state.value.copy(audioRepeatMode = mode)
    }

    fun clearAudioPlaybackState() {
        removeAsyncCollectionJson(KEY_AUDIO_LAST_QUEUE)
        prefs.edit()
            .remove(KEY_AUDIO_LAST_INDEX)
            .remove(KEY_AUDIO_LAST_POS)
            .apply()
        _state.value = _state.value.copy(
            audioLastQueuePaths = emptyList(),
            audioLastQueueIndex = 0,
            audioLastPositionMs = 0L
        )
    }

    fun resetMediaAndDspSettings() {
        removeAsyncCollectionJson(KEY_VIDEO_POSITIONS)
        prefs.edit()
            .remove(KEY_MEDIA_EFFICIENCY_MODE)
            .remove(KEY_MUSIC_DSP_PROFILE)
            .remove(KEY_VIDEO_DSP_PROFILE)
            .remove(KEY_CUSTOM_AUDIO_PRESETS)
            .remove(KEY_VIDEO_VISUAL_PROFILE)
            .remove(KEY_CUSTOM_VIDEO_PRESETS)
            .remove(KEY_SUBTITLE_STYLE)
            .remove(KEY_VIDEO_BEHAVIOR)
            .remove(KEY_AUDIO_SHOW_REMAINING)
            .remove(KEY_AUDIO_SPEED)
            .remove(KEY_AUDIO_PITCH_ST)
            .remove(KEY_AUDIO_SHUFFLE)
            .remove(KEY_AUDIO_REPEAT_MODE)
            .apply()
        _state.value = _state.value.copy(
            mediaEfficiencyMode = MediaEfficiencyMode.ORIGINAL,
            musicDspProfile = AudioDspProfile(enabled = false, presetId = MusicAudioPresetId.FLAT.key),
            videoDspProfile = AudioDspProfile(enabled = false, presetId = VideoAudioPresetId.ORIGINAL.key),
            customAudioPresets = emptyList(),
            videoVisualProfile = VideoVisualProfile(enabled = false, presetId = VideoVisualPresetId.ORIGINAL),
            customVideoPresets = emptyList(),
            subtitleStylePrefs = SubtitleStylePrefs(),
            videoBehaviorPrefs = VideoPlayerBehaviorPrefs(),
            videoPositions = emptyMap(),
            audioShowRemainingTime = false,
            audioPlaybackSpeed = 1.0f,
            audioPitchSemitones = 0f,
            audioShuffle = false,
            audioRepeatMode = RepeatMode.OFF
        )
    }

    // =========================================================================
    // P5 — Preferences Import & Selective / Full Reset
    // =========================================================================

    /**
     * Persists a validated [UserPrefs] snapshot while explicitly preserving local non-transferable
     * persistent SAF URI grants.
     */
    fun applySnapshotPreservingSaf(snapshot: UserPrefs) {
        val preservedSaf = _state.value.safTreeUris
        val merged = snapshot.copy(safTreeUris = preservedSaf)
        writeAsyncCollectionJson(KEY_PLAYLISTS, encodePlaylists(merged.playlists))
        prefs.edit()
            .putString(KEY_THEME, merged.themeMode.name)
            .putString(KEY_STATUS_BAR_MODE, merged.statusBarMode.name)
            .putString(KEY_EXTERNAL_ACCESS_MODE, merged.externalAccessMode.name)
            .putString(KEY_VIEW, merged.viewMode.name)
            .putInt(KEY_ICON_SCALE, merged.displaySettings.iconScalePercent)
            .putInt(KEY_TEXT_SCALE, merged.displaySettings.textScalePercent)
            .putInt(KEY_ROW_HEIGHT, merged.displaySettings.rowHeightDp)
            .putInt(KEY_ITEM_SPACING, merged.displaySettings.itemSpacingDp)
            .putInt(KEY_MANUAL_COLUMNS, merged.displaySettings.manualColumns)
            .putString(KEY_SORT_FIELD, merged.sortField.name)
            .putString(KEY_SORT_ORDER, merged.sortOrder.name)
            .putString(KEY_GROUP_MODE, merged.groupMode.name)
            .putBoolean(KEY_HIDDEN, merged.showHidden)
            .putBoolean(KEY_EXTENSIONS, merged.showExtensions)
            .putBoolean(KEY_TRASH, merged.moveToTrashByDefault)
            .putBoolean(KEY_CONFIRM_TRASH, merged.confirmTrashDelete)
            .putBoolean(KEY_WARN_FULL, merged.warnStorageFull)
            .putBoolean(KEY_ALWAYS_DRAWER, merged.alwaysShowDrawerIcon)
            .putBoolean(KEY_SIZE_BINARY, merged.sizeUnitBinary)
            .putString(KEY_DATE_STYLE, merged.dateFormatStyle.name)
            .putBoolean(KEY_SHOW_BOOKMARK_MENU, merged.showBookmarkMenu)
            .putBoolean(KEY_SHOW_QUICK_BAR, merged.showQuickCommandsBar)
            .putString(KEY_BOOKMARKS, encodeList(merged.bookmarks))
            .putString(KEY_RECENTS, encodeList(merged.recentFolderPaths))
            .putString(KEY_SEARCH_HISTORY, encodeList(merged.searchHistory))
            .putInt(KEY_SLIDESHOW_INTERVAL, merged.slideshowIntervalSec)
            .putBoolean(KEY_SLIDESHOW_SHUFFLE, merged.slideshowShuffle)
            .putBoolean(KEY_SLIDESHOW_REPEAT, merged.slideshowRepeat)
            .putString(KEY_VIDEO_FIT_MODE, merged.videoDefaultFitMode.name)
            .putInt(KEY_READER_FONT_SIZE, merged.readerFontSizeSp)
            .putInt(KEY_READER_LINE_SPACING, merged.readerLineSpacingPct)
            .putInt(KEY_READER_MARGIN, merged.readerMarginDp)
            .putString(KEY_READER_THEME, merged.readerTheme.name)
            .putInt(KEY_HEX_BPR, merged.hexDefaultBytesPerRow)
            .putString(KEY_FILE_ASSOCIATIONS, encodeAssociations(merged.fileAssociations))
            .putString(KEY_HOME_HIDDEN_KEYS, encodeList(merged.homeHiddenTileKeys.toList()))
            .putString(KEY_HOME_TILE_ORDER, encodeList(merged.homeTileOrder))
            .putInt(KEY_HOME_COLUMNS, merged.homeColumns)
            .putInt(KEY_HOME_SCALE_PCT, merged.homeItemScalePct)
            .putString(KEY_HOME_PINNED_PATHS, encodeList(merged.homePinnedPaths))
            .putString(KEY_START_LOCATION, merged.startLocation.name)
            .putString(KEY_MEDIA_EFFICIENCY_MODE, merged.mediaEfficiencyMode.name)
            .putString(KEY_MUSIC_DSP_PROFILE, encodeAudioDspProfile(merged.musicDspProfile.normalized(AudioDspScope.MUSIC)))
            .putString(KEY_VIDEO_DSP_PROFILE, encodeAudioDspProfile(merged.videoDspProfile.normalized(AudioDspScope.VIDEO)))
            .putString(KEY_CUSTOM_AUDIO_PRESETS, encodeCustomAudioPresets(merged.customAudioPresets.take(MAX_CUSTOM_PRESETS)))
            .putString(KEY_VIDEO_VISUAL_PROFILE, encodeVideoVisualProfile(merged.videoVisualProfile.normalized()))
            .putString(KEY_CUSTOM_VIDEO_PRESETS, encodeCustomVideoPresets(merged.customVideoPresets.take(MAX_CUSTOM_PRESETS)))
            .putString(KEY_SUBTITLE_STYLE, encodeSubtitleStyle(merged.subtitleStylePrefs.normalized()))
            .putString(KEY_VIDEO_BEHAVIOR, encodeVideoBehavior(merged.videoBehaviorPrefs.normalized()))
            .putBoolean(KEY_AUDIO_SHOW_REMAINING, merged.audioShowRemainingTime)
            .putFloat(KEY_AUDIO_SPEED, merged.audioPlaybackSpeed.coerceIn(0.5f, 2.0f))
            .putFloat(KEY_AUDIO_PITCH_ST, merged.audioPitchSemitones.coerceIn(-12f, 12f))
            .putBoolean(KEY_AUDIO_SHUFFLE, merged.audioShuffle)
            .putString(KEY_AUDIO_REPEAT_MODE, merged.audioRepeatMode.name)
            .putBoolean(KEY_AUTO_LOCK_VAULT, merged.autoLockVaultOnBackground)
            .apply {
                if (!merged.startFavoritePath.isNullOrBlank()) putString(KEY_START_FAVORITE_PATH, merged.startFavoritePath)
                else remove(KEY_START_FAVORITE_PATH)
            }
            .apply()
        _state.value = merged
    }

    /**
     * Resets only the requested preference category. Never deletes personal files, Trash, or SAF grants.
     */
    fun resetCategory(category: PrefsResetCategory) {
        when (category) {
            PrefsResetCategory.APPEARANCE -> {
                prefs.edit()
                    .remove(KEY_THEME)
                    .remove(KEY_STATUS_BAR_MODE)
                    .remove(KEY_SIZE_BINARY)
                    .remove(KEY_DATE_STYLE)
                    .remove(KEY_ALWAYS_DRAWER)
                    .apply()
                _state.value = _state.value.copy(
                    themeMode = ThemeMode.SYSTEM,
                    statusBarMode = StatusBarMode.SHOW_ALWAYS,
                    sizeUnitBinary = true,
                    dateFormatStyle = DateFormatStyle.MEDIUM,
                    alwaysShowDrawerIcon = true
                )
            }
            PrefsResetCategory.BROWSING -> {
                prefs.edit()
                    .remove(KEY_VIEW).remove(KEY_ICON_SCALE).remove(KEY_TEXT_SCALE)
                    .remove(KEY_ROW_HEIGHT).remove(KEY_ITEM_SPACING).remove(KEY_MANUAL_COLUMNS)
                    .remove(KEY_FOLDER_OVERRIDES).remove(KEY_SORT_FIELD).remove(KEY_SORT_ORDER)
                    .remove(KEY_FOLDER_SORT_OVERRIDES).remove(KEY_GROUP_MODE)
                    .remove(KEY_HIDDEN).remove(KEY_EXTENSIONS)
                    .remove(KEY_SHOW_BOOKMARK_MENU).remove(KEY_SHOW_QUICK_BAR)
                    .apply()
                _state.value = _state.value.copy(
                    viewMode = ViewMode.EXTENDED_LIST,
                    displaySettings = DisplaySettings(),
                    folderDisplayOverrides = emptyMap(),
                    sortField = SortField.NAME,
                    sortOrder = SortOrder.ASC,
                    folderSortOverrides = emptyMap(),
                    groupMode = FileGroupMode.NONE,
                    showHidden = false,
                    showExtensions = true,
                    showBookmarkMenu = true,
                    showQuickCommandsBar = false
                )
            }
            PrefsResetCategory.HOME_SCREEN -> resetHomeCustomization()
            PrefsResetCategory.VIEWER_DEFAULTS -> {
                prefs.edit()
                    .remove(KEY_SLIDESHOW_INTERVAL).remove(KEY_SLIDESHOW_SHUFFLE).remove(KEY_SLIDESHOW_REPEAT)
                    .remove(KEY_VIDEO_FIT_MODE).remove(KEY_READER_FONT_SIZE).remove(KEY_READER_LINE_SPACING)
                    .remove(KEY_READER_MARGIN).remove(KEY_READER_THEME).remove(KEY_HEX_BPR)
                    .apply()
                _state.value = _state.value.copy(
                    slideshowIntervalSec = 4,
                    slideshowShuffle = false,
                    slideshowRepeat = true,
                    videoDefaultFitMode = VideoAspectMode.FIT,
                    readerFontSizeSp = 17,
                    readerLineSpacingPct = 150,
                    readerMarginDp = 18,
                    readerTheme = ReaderTheme.SYSTEM,
                    hexDefaultBytesPerRow = 16
                )
            }
            PrefsResetCategory.FILE_ASSOCIATIONS -> resetFileAssociations()
            PrefsResetCategory.MEDIA_AND_DSP -> resetMediaAndDspSettings()
            PrefsResetCategory.HISTORY_AND_RECENTS -> {
                prefs.edit().remove(KEY_RECENTS).remove(KEY_SEARCH_HISTORY).apply()
                _state.value = _state.value.copy(recentFolderPaths = emptyList(), searchHistory = emptyList())
            }
            PrefsResetCategory.ALL_PREFERENCES -> {
                val preservedSaf = _state.value.safTreeUris
                listOf(
                    KEY_DOC_POSITIONS, KEY_DOC_BOOKMARKS, KEY_PLAYLISTS,
                    KEY_VIDEO_POSITIONS, KEY_AUDIO_HISTORY, KEY_AUDIO_PLAY_COUNTS, KEY_AUDIO_LAST_QUEUE
                ).forEach { removeAsyncCollectionJson(it) }
                prefs.edit().clear().apply()
                if (preservedSaf.isNotEmpty()) {
                    prefs.edit().putString(KEY_SAF_TREE_URIS, encodeList(preservedSaf)).apply()
                }
                _state.value = UserPrefs(safTreeUris = preservedSaf)
            }
        }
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

    private fun encodeIntMap(map: Map<String, Int>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun decodeIntMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            LinkedHashMap<String, Int>().also { out ->
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    out[k] = obj.optInt(k, 0).coerceAtLeast(0)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeIntListMap(map: Map<String, List<Int>>): String {
        val obj = JSONObject()
        map.forEach { (k, list) ->
            val arr = JSONArray()
            list.forEach { arr.put(it) }
            obj.put(k, arr)
        }
        return obj.toString()
    }

    private fun decodeIntListMap(raw: String?): Map<String, List<Int>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            LinkedHashMap<String, List<Int>>().also { out ->
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val arr = obj.optJSONArray(k) ?: continue
                    val list = buildList {
                        for (i in 0 until arr.length()) add(arr.optInt(i))
                    }.distinct().sorted()
                    if (list.isNotEmpty()) out[k] = list
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodePlaylists(playlists: List<LocalPlaylist>): String {
        val arr = JSONArray()
        playlists.forEach { pl ->
            val obj = JSONObject()
            obj.put("id", pl.id)
            obj.put("name", pl.name)
            obj.put("updatedAt", pl.updatedAt)
            val tracks = JSONArray()
            pl.trackPaths.take(MAX_TRACKS_PER_PLAYLIST).forEach { tracks.put(it) }
            obj.put("tracks", tracks)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodePlaylists(raw: String?): List<LocalPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val tracksArr = obj.optJSONArray("tracks")
                    val tracks = buildList {
                        if (tracksArr != null) {
                            for (j in 0 until tracksArr.length()) {
                                val t = tracksArr.optString(j)
                                if (t.isNotBlank()) add(t)
                            }
                        }
                    }
                    add(
                        LocalPlaylist(
                            id = id,
                            name = name,
                            trackPaths = tracks,
                            updatedAt = obj.optLong("updatedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeAssociations(map: Map<String, FileOpenMode>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.name) }
        return obj.toString()
    }

    private fun decodeAssociations(raw: String?): Map<String, FileOpenMode> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            LinkedHashMap<String, FileOpenMode>().also { out ->
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = runCatching { FileOpenMode.valueOf(obj.optString(k)) }.getOrNull()
                    if (v != null && v != FileOpenMode.NATIVE) out[k] = v
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeLongMap(map: Map<String, Long>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun decodeLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            LinkedHashMap<String, Long>().also { out ->
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = obj.optLong(k, 0L)
                    if (v > 0L) out[k] = v
                }
            }
        }.getOrDefault(emptyMap())
    }

    companion object {
        private const val PREFS_NAME = "todfiles_prefs"

        internal fun readExternalAccessMode(context: Context): ExternalAccessMode =
            parseExternalAccessMode(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

        private fun parseExternalAccessMode(prefs: SharedPreferences): ExternalAccessMode =
            runCatching {
                ExternalAccessMode.valueOf(
                    prefs.getString(KEY_EXTERNAL_ACCESS_MODE, ExternalAccessMode.TODFILES_PICKER.name)!!
                )
            }.getOrDefault(ExternalAccessMode.TODFILES_PICKER)

        private const val MAX_DOC_STATES = 64
        private const val MAX_BOOKMARKS_PER_DOC = 50
        private const val MAX_SAF_TREES = 16
        private const val MAX_PLAYLISTS = 40
        private const val MAX_TRACKS_PER_PLAYLIST = 1000
        private const val MAX_HOME_PINNED = 24
        private const val MAX_CUSTOM_PRESETS = 24
        private const val MAX_VIDEO_POSITIONS = 64

        private const val KEY_THEME = "theme_mode"
        private const val KEY_STATUS_BAR_MODE = "status_bar_mode"
        private const val KEY_EXTERNAL_ACCESS_MODE = "external_access_mode"
        private const val KEY_VIEW = "view_mode"
        private const val KEY_ICON_SCALE = "display_icon_scale"
        private const val KEY_TEXT_SCALE = "display_text_scale"
        private const val KEY_ROW_HEIGHT = "display_row_height_dp"
        private const val KEY_ITEM_SPACING = "display_item_spacing_dp"
        private const val KEY_MANUAL_COLUMNS = "display_manual_columns"
        private const val KEY_FOLDER_OVERRIDES = "display_folder_overrides"
        private const val KEY_SORT_FIELD = "sort_field"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_FOLDER_SORT_OVERRIDES = "folder_sort_overrides"
        private const val KEY_GROUP_MODE = "file_group_mode"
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
        private const val KEY_SEARCH_HISTORY = "search_history_list"
        private const val KEY_SLIDESHOW_INTERVAL = "slideshow_interval_sec"
        private const val KEY_SLIDESHOW_SHUFFLE = "slideshow_shuffle"
        private const val KEY_SLIDESHOW_REPEAT = "slideshow_repeat"
        private const val KEY_VIDEO_FIT_MODE = "video_default_fit_mode"
        private const val KEY_READER_FONT_SIZE = "reader_font_size_sp"
        private const val KEY_READER_LINE_SPACING = "reader_line_spacing_pct"
        private const val KEY_READER_MARGIN = "reader_margin_dp"
        private const val KEY_READER_THEME = "reader_theme"
        private const val KEY_HEX_BPR = "hex_default_bpr"
        private const val KEY_DOC_POSITIONS = "doc_positions"
        private const val KEY_DOC_BOOKMARKS = "doc_bookmarks"
        private const val KEY_SAF_TREE_URIS = "saf_tree_uris"
        private const val KEY_PLAYLISTS = "local_playlists"
        private const val KEY_FILE_ASSOCIATIONS = "file_associations"
        private const val KEY_HOME_HIDDEN_KEYS = "home_hidden_keys"
        private const val KEY_HOME_TILE_ORDER = "home_tile_order"
        private const val KEY_HOME_COLUMNS = "home_columns"
        private const val KEY_HOME_SCALE_PCT = "home_scale_pct"
        private const val KEY_HOME_PINNED_PATHS = "home_pinned_paths"
        private const val KEY_START_LOCATION = "start_location"
        private const val KEY_START_FAVORITE_PATH = "start_favorite_path"
        private const val KEY_MEDIA_EFFICIENCY_MODE = "media_efficiency_mode"
        private const val KEY_MUSIC_DSP_PROFILE = "music_dsp_profile"
        private const val KEY_VIDEO_DSP_PROFILE = "video_dsp_profile"
        private const val KEY_CUSTOM_AUDIO_PRESETS = "custom_audio_presets"
        private const val KEY_VIDEO_VISUAL_PROFILE = "video_visual_profile"
        private const val KEY_CUSTOM_VIDEO_PRESETS = "custom_video_presets"
        private const val KEY_SUBTITLE_STYLE = "subtitle_style_prefs"
        private const val KEY_VIDEO_BEHAVIOR = "video_behavior_prefs"
        private const val KEY_VIDEO_POSITIONS = "video_resume_positions"
        private const val MAX_AUDIO_FAVORITES = 500
        private const val MAX_AUDIO_HISTORY = 120
        private const val MAX_AUDIO_QUEUE = 400
        private const val KEY_AUDIO_FAVORITES = "audio_favorites"
        private const val KEY_AUDIO_HISTORY = "audio_play_history"
        private const val KEY_AUDIO_PLAY_COUNTS = "audio_play_counts"
        private const val KEY_AUDIO_SHOW_REMAINING = "audio_show_remaining"
        private const val KEY_AUDIO_LAST_QUEUE = "audio_last_queue"
        private const val KEY_AUDIO_LAST_INDEX = "audio_last_index"
        private const val KEY_AUDIO_LAST_POS = "audio_last_pos"
        private const val KEY_AUDIO_PITCH_ST = "audio_pitch_semitones"
        private const val KEY_AUDIO_SPEED = "audio_playback_speed"
        private const val KEY_AUDIO_SHUFFLE = "audio_shuffle"
        private const val KEY_AUDIO_REPEAT_MODE = "audio_repeat_mode"
        private const val KEY_AUTO_LOCK_VAULT = "auto_lock_vault_on_bg"

        internal fun encodeAudioDspProfile(p: AudioDspProfile): String = JSONObject().apply {
            put("enabled", p.enabled)
            put("presetId", p.presetId)
            put("preampDb", p.preampDb.toDouble())
            val arr = JSONArray()
            p.bandGainsDb.forEach { arr.put(it.toDouble()) }
            put("bands", arr)
            put("bass", p.bassBoostDb.toDouble())
            put("treble", p.trebleBoostDb.toDouble())
            put("voice", p.voiceBoostDb.toDouble())
            put("balance", p.balance.toDouble())
            put("limiter", p.limiterEnabled)
            put("normalization", p.normalizationEnabled)
            put("night", p.nightModeCompression)
        }.toString()

        internal fun decodeAudioDspProfile(raw: String?, scope: AudioDspScope): AudioDspProfile {
            val defaultPreset = if (scope == AudioDspScope.VIDEO) VideoAudioPresetId.ORIGINAL.key else MusicAudioPresetId.FLAT.key
            if (raw.isNullOrBlank()) return AudioDspProfile(enabled = false, presetId = defaultPreset)
            return runCatching {
                val o = JSONObject(raw)
                val bandsArr = o.optJSONArray("bands")
                val bands = if (bandsArr != null) {
                    buildList {
                        for (i in 0 until minOf(bandsArr.length(), 16)) {
                            val v = bandsArr.optDouble(i, 0.0)
                            if (v.isFinite()) add(v.toFloat())
                        }
                    }
                } else emptyList()
                AudioDspProfile(
                    enabled = o.optBoolean("enabled", false),
                    presetId = o.optString("presetId", defaultPreset),
                    preampDb = o.optDouble("preampDb", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    bandGainsDb = bands,
                    bassBoostDb = o.optDouble("bass", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    trebleBoostDb = o.optDouble("treble", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    voiceBoostDb = o.optDouble("voice", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    balance = o.optDouble("balance", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    limiterEnabled = o.optBoolean("limiter", true),
                    normalizationEnabled = o.optBoolean("normalization", false),
                    nightModeCompression = o.optBoolean("night", false)
                ).normalized(scope)
            }.getOrDefault(AudioDspProfile(enabled = false, presetId = defaultPreset))
        }

        internal fun encodeCustomAudioPresets(items: List<CustomAudioPreset>): String {
            val arr = JSONArray()
            items.take(MAX_CUSTOM_PRESETS).forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("scope", item.scope.name)
                    put("profile", JSONObject(encodeAudioDspProfile(item.profile.normalized(item.scope))))
                })
            }
            return arr.toString()
        }

        internal fun decodeCustomAudioPresets(raw: String?): List<CustomAudioPreset> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until minOf(arr.length(), MAX_CUSTOM_PRESETS)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = o.optString("name").trim().take(40).takeIf { it.isNotEmpty() } ?: continue
                        val scope = runCatching { AudioDspScope.valueOf(o.optString("scope")) }
                            .getOrDefault(AudioDspScope.MUSIC)
                        val pObj = o.optJSONObject("profile")?.toString()
                        add(CustomAudioPreset(id, name, scope, decodeAudioDspProfile(pObj, scope)))
                    }
                }
            }.getOrDefault(emptyList())
        }

        internal fun encodeVideoVisualProfile(p: VideoVisualProfile): String = JSONObject().apply {
            put("enabled", p.enabled)
            put("presetId", p.presetId.name)
            put("brightness", p.brightness.toDouble())
            put("contrast", p.contrast.toDouble())
            put("saturation", p.saturation.toDouble())
            put("temperature", p.temperature.toDouble())
            put("hue", p.hueDegrees.toDouble())
            put("grayscale", p.grayscale)
            put("rotation", p.rotationDegrees)
            put("flipH", p.flipHorizontal)
            put("flipV", p.flipVertical)
        }.toString()

        internal fun decodeVideoVisualProfile(raw: String?): VideoVisualProfile {
            if (raw.isNullOrBlank()) return VideoVisualProfile(enabled = false, presetId = VideoVisualPresetId.ORIGINAL)
            return runCatching {
                val o = JSONObject(raw)
                val preset = runCatching { VideoVisualPresetId.valueOf(o.optString("presetId")) }
                    .getOrDefault(VideoVisualPresetId.ORIGINAL)
                VideoVisualProfile(
                    enabled = o.optBoolean("enabled", false),
                    presetId = preset,
                    brightness = o.optDouble("brightness", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    contrast = o.optDouble("contrast", 1.0).let { if (it.isFinite()) it.toFloat() else 1f },
                    saturation = o.optDouble("saturation", 1.0).let { if (it.isFinite()) it.toFloat() else 1f },
                    temperature = o.optDouble("temperature", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    hueDegrees = o.optDouble("hue", 0.0).let { if (it.isFinite()) it.toFloat() else 0f },
                    grayscale = o.optBoolean("grayscale", false),
                    rotationDegrees = o.optInt("rotation", 0),
                    flipHorizontal = o.optBoolean("flipH", false),
                    flipVertical = o.optBoolean("flipV", false)
                ).normalized()
            }.getOrDefault(VideoVisualProfile(enabled = false, presetId = VideoVisualPresetId.ORIGINAL))
        }

        internal fun encodeCustomVideoPresets(items: List<CustomVideoPreset>): String {
            val arr = JSONArray()
            items.take(MAX_CUSTOM_PRESETS).forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("profile", JSONObject(encodeVideoVisualProfile(item.profile.normalized())))
                })
            }
            return arr.toString()
        }

        internal fun decodeCustomVideoPresets(raw: String?): List<CustomVideoPreset> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until minOf(arr.length(), MAX_CUSTOM_PRESETS)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = o.optString("name").trim().take(40).takeIf { it.isNotEmpty() } ?: continue
                        val pObj = o.optJSONObject("profile")?.toString()
                        add(CustomVideoPreset(id, name, decodeVideoVisualProfile(pObj)))
                    }
                }
            }.getOrDefault(emptyList())
        }

        internal fun encodeSubtitleStyle(s: SubtitleStylePrefs): String = JSONObject().apply {
            put("textSizeSp", s.textSizeSp.toDouble())
            put("textColorArgb", s.textColorArgb)
            put("bgColorArgb", s.backgroundColorArgb)
            put("bgOpacity", s.backgroundOpacity.toDouble())
            put("edgeType", s.edgeType)
            put("bottomPad", s.bottomPaddingFraction.toDouble())
            put("embedded", s.applyEmbeddedStyles)
        }.toString()

        internal fun decodeSubtitleStyle(raw: String?): SubtitleStylePrefs {
            if (raw.isNullOrBlank()) return SubtitleStylePrefs()
            return runCatching {
                val o = JSONObject(raw)
                SubtitleStylePrefs(
                    textSizeSp = o.optDouble("textSizeSp", 18.0).let { if (it.isFinite()) it.toFloat() else 18f },
                    textColorArgb = o.optInt("textColorArgb", 0xFFFFFFFF.toInt()),
                    backgroundColorArgb = o.optInt("bgColorArgb", 0x000000),
                    backgroundOpacity = o.optDouble("bgOpacity", 0.55).let { if (it.isFinite()) it.toFloat() else 0.55f },
                    edgeType = o.optInt("edgeType", 1),
                    bottomPaddingFraction = o.optDouble("bottomPad", 0.08).let { if (it.isFinite()) it.toFloat() else 0.08f },
                    applyEmbeddedStyles = o.optBoolean("embedded", false)
                ).normalized()
            }.getOrDefault(SubtitleStylePrefs())
        }

        internal fun encodeVideoBehavior(b: VideoPlayerBehaviorPrefs): String = JSONObject().apply {
            put("seekStepSec", b.seekStepSeconds)
            put("defaultSpeed", b.defaultSpeed.toDouble())
            put("preservePitch", b.preservePitch)
            put("orientationMode", b.orientationMode.name)
            put("autoResume", b.autoResume)
            put("gesturesEnabled", b.gesturesEnabled)
            put("autoHideMs", b.autoHideControlsMs)
        }.toString()

        internal fun decodeVideoBehavior(raw: String?): VideoPlayerBehaviorPrefs {
            if (raw.isNullOrBlank()) return VideoPlayerBehaviorPrefs()
            return runCatching {
                val o = JSONObject(raw)
                val orient = runCatching { VideoOrientationMode.valueOf(o.optString("orientationMode")) }
                    .getOrDefault(VideoOrientationMode.AUTO)
                VideoPlayerBehaviorPrefs(
                    seekStepSeconds = o.optInt("seekStepSec", 10),
                    defaultSpeed = o.optDouble("defaultSpeed", 1.0).let { if (it.isFinite()) it.toFloat() else 1.0f },
                    preservePitch = o.optBoolean("preservePitch", true),
                    orientationMode = orient,
                    autoResume = o.optBoolean("autoResume", true),
                    gesturesEnabled = o.optBoolean("gesturesEnabled", true),
                    autoHideControlsMs = o.optLong("autoHideMs", 3500L)
                ).normalized()
            }.getOrDefault(VideoPlayerBehaviorPrefs())
        }
    }
}
