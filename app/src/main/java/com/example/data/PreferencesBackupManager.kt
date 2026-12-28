package com.example.data

import android.content.Context
import android.net.Uri
import com.example.core.fs.AudioDspScope
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.DisplaySettings
import com.example.core.fs.ExternalAccessMode
import com.example.core.fs.FileGroupMode
import com.example.core.fs.LocalPlaylist
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.RepeatMode
import com.example.core.fs.SortField
import com.example.core.fs.SortOrder
import com.example.core.fs.StatusBarMode
import com.example.core.fs.ThemeMode
import com.example.core.fs.VideoAspectMode
import com.example.core.fs.ViewMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class BackupImportMode {
    MERGE,
    REPLACE
}

enum class PrefsResetCategory {
    APPEARANCE,
    BROWSING,
    HOME_SCREEN,
    VIEWER_DEFAULTS,
    MEDIA_AND_DSP,
    FILE_ASSOCIATIONS,
    HISTORY_AND_RECENTS,
    ALL_PREFERENCES
}

data class BackupExportOptions(
    val includeHistory: Boolean = false,
    val includeBookmarks: Boolean = true,
    val includePlaylists: Boolean = false
)

data class PreferencesImportPreview(
    val schemaVersion: Int,
    val rawJson: String,
    val hasAppearance: Boolean,
    val hasBrowsing: Boolean,
    val hasHomeCustomization: Boolean,
    val hasViewerDefaults: Boolean,
    val hasMediaSettings: Boolean,
    val hasAssociations: Boolean,
    val bookmarksCount: Int,
    val historyCount: Int,
    val playlistsCount: Int,
    val unknownKeysCount: Int
)

sealed interface BackupImportResult {
    data class Valid(val preview: PreferencesImportPreview) : BackupImportResult
    data class Invalid(val reason: String) : BackupImportResult
}

/**
 * Local, versioned JSON export/import engine for TodFiles preferences (P5).
 *
 * Security & privacy invariants:
 * - Explicitly EXCLUDES passwords, credentials, tokens, persistent SAF URI grants (not transferable
 *   across installs), temporary caches, and active trackers.
 * - Strictly enforces maximum payload size, schema version compatibility, value clamping,
 *   and enum validation before mutating any live preferences.
 * - Unknown keys are tolerated and counted without crashing so newer backups degrade gracefully.
 * - Original preferences remain untouched on any parse, validation, or I/O error.
 */
object PreferencesBackupManager {
    const val SCHEMA_VERSION = 2
    const val APP_MARKER = "TodFiles"
    private const val MAX_IMPORT_BYTES = 1024 * 1024 // 1 MB hard cap
    private const val MAX_LIST_ENTRIES = 200
    private const val MAX_PLAYLISTS = 40
    private const val MAX_TRACKS_PER_PLAYLIST = 1000
    private const val MAX_CUSTOM_PRESETS = 24

    private val KNOWN_TOP_KEYS = setOf(
        "app", "schemaVersion", "exportedAt",
        "appearance", "browsing", "home", "viewerDefaults", "mediaSettings",
        "associations", "bookmarks", "history", "playlists"
    )

    fun exportToJson(prefs: UserPrefs, options: BackupExportOptions): String {
        val root = JSONObject()
        root.put("app", APP_MARKER)
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        val appearance = JSONObject().apply {
            put("themeMode", prefs.themeMode.name)
            put("statusBarMode", prefs.statusBarMode.name)
            put("externalAccessMode", prefs.externalAccessMode.name)
            put("sizeUnitBinary", prefs.sizeUnitBinary)
            put("dateFormatStyle", prefs.dateFormatStyle.name)
            put("alwaysShowDrawerIcon", prefs.alwaysShowDrawerIcon)
        }
        root.put("appearance", appearance)

        val browsing = JSONObject().apply {
            put("viewMode", prefs.viewMode.name)
            put("iconScalePercent", prefs.displaySettings.iconScalePercent)
            put("textScalePercent", prefs.displaySettings.textScalePercent)
            put("rowHeightDp", prefs.displaySettings.rowHeightDp)
            put("itemSpacingDp", prefs.displaySettings.itemSpacingDp)
            put("manualColumns", prefs.displaySettings.manualColumns)
            put("sortField", prefs.sortField.name)
            put("sortOrder", prefs.sortOrder.name)
            put("groupMode", prefs.groupMode.name)
            put("showHidden", prefs.showHidden)
            put("showExtensions", prefs.showExtensions)
            put("moveToTrashByDefault", prefs.moveToTrashByDefault)
            put("confirmTrashDelete", prefs.confirmTrashDelete)
            put("warnStorageFull", prefs.warnStorageFull)
            put("showBookmarkMenu", prefs.showBookmarkMenu)
            put("showQuickCommandsBar", prefs.showQuickCommandsBar)
            put("autoLockVaultOnBackground", prefs.autoLockVaultOnBackground)
        }
        root.put("browsing", browsing)

        val home = JSONObject().apply {
            put("hiddenTileKeys", JSONArray(prefs.homeHiddenTileKeys.toList()))
            put("tileOrder", JSONArray(prefs.homeTileOrder))
            put("columns", prefs.homeColumns)
            put("itemScalePct", prefs.homeItemScalePct)
            put("pinnedPaths", JSONArray(prefs.homePinnedPaths))
            put("startLocation", prefs.startLocation.name)
            if (!prefs.startFavoritePath.isNullOrBlank()) {
                put("startFavoritePath", prefs.startFavoritePath)
            }
        }
        root.put("home", home)

        val viewer = JSONObject().apply {
            put("slideshowIntervalSec", prefs.slideshowIntervalSec)
            put("slideshowShuffle", prefs.slideshowShuffle)
            put("slideshowRepeat", prefs.slideshowRepeat)
            put("videoDefaultFitMode", prefs.videoDefaultFitMode.name)
            put("readerFontSizeSp", prefs.readerFontSizeSp)
            put("readerLineSpacingPct", prefs.readerLineSpacingPct)
            put("readerMarginDp", prefs.readerMarginDp)
            put("readerTheme", prefs.readerTheme.name)
            put("hexDefaultBytesPerRow", prefs.hexDefaultBytesPerRow)
        }
        root.put("viewerDefaults", viewer)

        val mediaSettings = JSONObject().apply {
            put("efficiencyMode", prefs.mediaEfficiencyMode.name)
            put("musicDsp", JSONObject(AppPreferences.encodeAudioDspProfile(prefs.musicDspProfile)))
            put("videoDsp", JSONObject(AppPreferences.encodeAudioDspProfile(prefs.videoDspProfile)))
            put("customAudioPresets", JSONArray(AppPreferences.encodeCustomAudioPresets(prefs.customAudioPresets)))
            put("videoVisual", JSONObject(AppPreferences.encodeVideoVisualProfile(prefs.videoVisualProfile)))
            put("customVideoPresets", JSONArray(AppPreferences.encodeCustomVideoPresets(prefs.customVideoPresets)))
            put("subtitleStyle", JSONObject(AppPreferences.encodeSubtitleStyle(prefs.subtitleStylePrefs)))
            put("videoBehavior", JSONObject(AppPreferences.encodeVideoBehavior(prefs.videoBehaviorPrefs)))
            put("audioShowRemainingTime", prefs.audioShowRemainingTime)
            put("audioPlaybackSpeed", prefs.audioPlaybackSpeed.toDouble())
            put("audioPitchSemitones", prefs.audioPitchSemitones.toDouble())
            put("audioShuffle", prefs.audioShuffle)
            put("audioRepeatMode", prefs.audioRepeatMode.name)
            // Explicitly excludes ephemeral audioSessionId, DSP engine instances, GPU state, and resume positions.
        }
        root.put("mediaSettings", mediaSettings)

        val assoc = JSONObject()
        prefs.fileAssociations.forEach { (k, v) -> assoc.put(k, v.name) }
        root.put("associations", assoc)

        if (options.includeBookmarks) {
            root.put("bookmarks", JSONArray(prefs.bookmarks.take(MAX_LIST_ENTRIES)))
        }
        if (options.includeHistory) {
            val hist = JSONObject().apply {
                put("recentFolders", JSONArray(prefs.recentFolderPaths.take(MAX_LIST_ENTRIES)))
                put("searchHistory", JSONArray(prefs.searchHistory.take(MAX_LIST_ENTRIES)))
            }
            root.put("history", hist)
        }
        if (options.includePlaylists) {
            val pls = JSONArray()
            prefs.playlists.take(MAX_PLAYLISTS).forEach { pl ->
                pls.put(
                    JSONObject().apply {
                        put("id", pl.id)
                        put("name", pl.name)
                        put("updatedAt", pl.updatedAt)
                        put("tracks", JSONArray(pl.trackPaths.take(MAX_TRACKS_PER_PLAYLIST)))
                    }
                )
            }
            root.put("playlists", pls)
        }

        // Explicitly NEVER export safTreeUris, passwords, tokens, or temp/cache state.
        return root.toString(2)
    }

    suspend fun writeBackupToUri(context: Context, uri: Uri, json: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Unable to open destination URI")
            out.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(json)
                writer.flush()
            }
        }
    }

    suspend fun readAndValidateBackup(context: Context, uri: Uri): BackupImportResult = withContext(Dispatchers.IO) {
        val raw = runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext BackupImportResult.Invalid("Unreadable file")
            input.use { stream ->
                val buf = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val r = stream.read(buf)
                    if (r <= 0) break
                    total += r
                    if (total > MAX_IMPORT_BYTES) {
                        return@withContext BackupImportResult.Invalid("Backup file exceeds 1 MB safety limit")
                    }
                    out.write(buf, 0, r)
                }
                out.toString("UTF-8")
            }
        }.getOrElse { return@withContext BackupImportResult.Invalid(it.message ?: "Read error") }

        validateJson(raw)
    }

    fun validateJson(rawJson: String): BackupImportResult {
        if (rawJson.length > MAX_IMPORT_BYTES || rawJson.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES) {
            return BackupImportResult.Invalid("Backup file exceeds 1 MB safety limit")
        }
        val obj = runCatching { JSONObject(rawJson) }.getOrElse {
            return BackupImportResult.Invalid("Malformed JSON")
        }
        val app = obj.optString("app")
        if (app.isNotBlank() && !app.equals(APP_MARKER, ignoreCase = true)) {
            return BackupImportResult.Invalid("Backup belongs to another app")
        }
        val version = obj.optInt("schemaVersion", -1)
        if (version !in 1..SCHEMA_VERSION) {
            return BackupImportResult.Invalid("Unsupported backup schema version: $version")
        }

        var unknown = 0
        val keys = obj.keys()
        while (keys.hasNext()) {
            if (keys.next() !in KNOWN_TOP_KEYS) unknown++
        }

        val histObj = obj.optJSONObject("history")
        val histCount = (histObj?.optJSONArray("recentFolders")?.length() ?: 0) +
            (histObj?.optJSONArray("searchHistory")?.length() ?: 0)

        return BackupImportResult.Valid(
            PreferencesImportPreview(
                schemaVersion = version,
                rawJson = rawJson,
                hasAppearance = obj.optJSONObject("appearance") != null,
                hasBrowsing = obj.optJSONObject("browsing") != null,
                hasHomeCustomization = obj.optJSONObject("home") != null,
                hasViewerDefaults = obj.optJSONObject("viewerDefaults") != null,
                hasMediaSettings = obj.optJSONObject("mediaSettings") != null,
                hasAssociations = obj.optJSONObject("associations") != null,
                bookmarksCount = obj.optJSONArray("bookmarks")?.length() ?: 0,
                historyCount = histCount,
                playlistsCount = obj.optJSONArray("playlists")?.length() ?: 0,
                unknownKeysCount = unknown
            )
        )
    }

    /**
     * Parses validated JSON into an updated [UserPrefs] snapshot using either MERGE or REPLACE semantics.
     * Never modifies safTreeUris (non-transferable persistent URI grants).
     */
    fun applyImport(current: UserPrefs, rawJson: String, mode: BackupImportMode): Result<UserPrefs> = runCatching {
        val obj = JSONObject(rawJson)
        var next = current

        obj.optJSONObject("appearance")?.let { a ->
            next = next.copy(
                themeMode = safeEnum(a.optString("themeMode"), next.themeMode),
                statusBarMode = safeEnum(a.optString("statusBarMode"), next.statusBarMode),
                externalAccessMode = safeEnum(a.optString("externalAccessMode"), next.externalAccessMode),
                sizeUnitBinary = if (a.has("sizeUnitBinary")) a.optBoolean("sizeUnitBinary", next.sizeUnitBinary) else next.sizeUnitBinary,
                dateFormatStyle = safeEnum(a.optString("dateFormatStyle"), next.dateFormatStyle),
                alwaysShowDrawerIcon = if (a.has("alwaysShowDrawerIcon")) a.optBoolean("alwaysShowDrawerIcon", next.alwaysShowDrawerIcon) else next.alwaysShowDrawerIcon
            )
        }

        obj.optJSONObject("browsing")?.let { b ->
            val viewMode = ViewMode.fromStored(b.optString("viewMode", next.viewMode.name))
            val display = DisplaySettings(
                viewMode = viewMode,
                iconScalePercent = b.optInt("iconScalePercent", next.displaySettings.iconScalePercent),
                textScalePercent = b.optInt("textScalePercent", next.displaySettings.textScalePercent),
                rowHeightDp = b.optInt("rowHeightDp", next.displaySettings.rowHeightDp),
                itemSpacingDp = b.optInt("itemSpacingDp", next.displaySettings.itemSpacingDp),
                manualColumns = b.optInt("manualColumns", next.displaySettings.manualColumns)
            ).normalized()
            next = next.copy(
                viewMode = display.viewMode,
                displaySettings = display,
                sortField = safeEnum(b.optString("sortField"), next.sortField),
                sortOrder = safeEnum(b.optString("sortOrder"), next.sortOrder),
                groupMode = safeEnum(b.optString("groupMode"), next.groupMode),
                showHidden = if (b.has("showHidden")) b.optBoolean("showHidden", next.showHidden) else next.showHidden,
                showExtensions = if (b.has("showExtensions")) b.optBoolean("showExtensions", next.showExtensions) else next.showExtensions,
                moveToTrashByDefault = if (b.has("moveToTrashByDefault")) b.optBoolean("moveToTrashByDefault", next.moveToTrashByDefault) else next.moveToTrashByDefault,
                confirmTrashDelete = if (b.has("confirmTrashDelete")) b.optBoolean("confirmTrashDelete", next.confirmTrashDelete) else next.confirmTrashDelete,
                warnStorageFull = if (b.has("warnStorageFull")) b.optBoolean("warnStorageFull", next.warnStorageFull) else next.warnStorageFull,
                showBookmarkMenu = if (b.has("showBookmarkMenu")) b.optBoolean("showBookmarkMenu", next.showBookmarkMenu) else next.showBookmarkMenu,
                showQuickCommandsBar = if (b.has("showQuickCommandsBar")) b.optBoolean("showQuickCommandsBar", next.showQuickCommandsBar) else next.showQuickCommandsBar,
                autoLockVaultOnBackground = if (b.has("autoLockVaultOnBackground")) b.optBoolean("autoLockVaultOnBackground", next.autoLockVaultOnBackground) else next.autoLockVaultOnBackground
            )
        }

        obj.optJSONObject("home")?.let { h ->
            val hidden = readStringList(h.optJSONArray("hiddenTileKeys"), MAX_LIST_ENTRIES).toSet()
            val order = readStringList(h.optJSONArray("tileOrder"), MAX_LIST_ENTRIES)
            val pinned = readStringList(h.optJSONArray("pinnedPaths"), MAX_LIST_ENTRIES)
            next = next.copy(
                homeHiddenTileKeys = if (mode == BackupImportMode.REPLACE) hidden else (next.homeHiddenTileKeys + hidden),
                homeTileOrder = if (order.isNotEmpty() || mode == BackupImportMode.REPLACE) order else next.homeTileOrder,
                homeColumns = h.optInt("columns", next.homeColumns).let { if (it in 2..5) it else 0 },
                homeItemScalePct = h.optInt("itemScalePct", next.homeItemScalePct).coerceIn(80, 130),
                homePinnedPaths = if (mode == BackupImportMode.REPLACE) pinned else (next.homePinnedPaths + pinned).distinct().take(24),
                startLocation = safeEnum(h.optString("startLocation"), next.startLocation),
                startFavoritePath = h.optString("startFavoritePath").takeIf { it.isNotBlank() } ?: if (mode == BackupImportMode.REPLACE) null else next.startFavoritePath
            )
        }

        obj.optJSONObject("viewerDefaults")?.let { v ->
            next = next.copy(
                slideshowIntervalSec = v.optInt("slideshowIntervalSec", next.slideshowIntervalSec).coerceIn(2, 15),
                slideshowShuffle = if (v.has("slideshowShuffle")) v.optBoolean("slideshowShuffle", next.slideshowShuffle) else next.slideshowShuffle,
                slideshowRepeat = if (v.has("slideshowRepeat")) v.optBoolean("slideshowRepeat", next.slideshowRepeat) else next.slideshowRepeat,
                videoDefaultFitMode = safeEnum(v.optString("videoDefaultFitMode"), next.videoDefaultFitMode),
                readerFontSizeSp = v.optInt("readerFontSizeSp", next.readerFontSizeSp).coerceIn(12, 30),
                readerLineSpacingPct = v.optInt("readerLineSpacingPct", next.readerLineSpacingPct).coerceIn(110, 220),
                readerMarginDp = v.optInt("readerMarginDp", next.readerMarginDp).coerceIn(8, 40),
                readerTheme = safeEnum(v.optString("readerTheme"), next.readerTheme),
                hexDefaultBytesPerRow = v.optInt("hexDefaultBytesPerRow", next.hexDefaultBytesPerRow).let { if (it == 8 || it == 32) it else 16 }
            )
        }

        obj.optJSONObject("mediaSettings")?.let { m ->
            val musicDsp = m.optJSONObject("musicDsp")?.toString()
                ?.let { AppPreferences.decodeAudioDspProfile(it, AudioDspScope.MUSIC) }
                ?: next.musicDspProfile
            val videoDsp = m.optJSONObject("videoDsp")?.toString()
                ?.let { AppPreferences.decodeAudioDspProfile(it, AudioDspScope.VIDEO) }
                ?: next.videoDspProfile
            val customAudio = m.optJSONArray("customAudioPresets")?.toString()
                ?.let { AppPreferences.decodeCustomAudioPresets(it) }
                ?: emptyList()
            val visual = m.optJSONObject("videoVisual")?.toString()
                ?.let { AppPreferences.decodeVideoVisualProfile(it) }
                ?: next.videoVisualProfile
            val customVideo = m.optJSONArray("customVideoPresets")?.toString()
                ?.let { AppPreferences.decodeCustomVideoPresets(it) }
                ?: emptyList()
            val subStyle = m.optJSONObject("subtitleStyle")?.toString()
                ?.let { AppPreferences.decodeSubtitleStyle(it) }
                ?: next.subtitleStylePrefs
            val behavior = m.optJSONObject("videoBehavior")?.toString()
                ?.let { AppPreferences.decodeVideoBehavior(it) }
                ?: next.videoBehaviorPrefs
            next = next.copy(
                mediaEfficiencyMode = safeEnum(m.optString("efficiencyMode"), next.mediaEfficiencyMode),
                musicDspProfile = musicDsp,
                videoDspProfile = videoDsp,
                customAudioPresets = if (mode == BackupImportMode.REPLACE) customAudio else {
                    (customAudio + next.customAudioPresets).distinctBy { it.id }.take(MAX_CUSTOM_PRESETS)
                },
                videoVisualProfile = visual,
                customVideoPresets = if (mode == BackupImportMode.REPLACE) customVideo else {
                    (customVideo + next.customVideoPresets).distinctBy { it.id }.take(MAX_CUSTOM_PRESETS)
                },
                subtitleStylePrefs = subStyle,
                videoBehaviorPrefs = behavior,
                audioShowRemainingTime = if (m.has("audioShowRemainingTime")) m.optBoolean("audioShowRemainingTime", next.audioShowRemainingTime) else next.audioShowRemainingTime,
                audioPlaybackSpeed = if (m.has("audioPlaybackSpeed")) m.optDouble("audioPlaybackSpeed", next.audioPlaybackSpeed.toDouble()).let { if (it.isFinite()) it.toFloat().coerceIn(0.5f, 2.0f) else next.audioPlaybackSpeed } else next.audioPlaybackSpeed,
                audioPitchSemitones = if (m.has("audioPitchSemitones")) m.optDouble("audioPitchSemitones", next.audioPitchSemitones.toDouble()).let { if (it.isFinite()) it.toFloat().coerceIn(-12f, 12f) else next.audioPitchSemitones } else next.audioPitchSemitones,
                audioShuffle = if (m.has("audioShuffle")) m.optBoolean("audioShuffle", next.audioShuffle) else next.audioShuffle,
                audioRepeatMode = safeEnum(m.optString("audioRepeatMode"), next.audioRepeatMode)
            )
        }

        obj.optJSONObject("associations")?.let { a ->
            val imported = LinkedHashMap<String, FileOpenMode>()
            val allowedKeys = FileAssociationKey.entries.map { it.prefKey }.toSet()
            val it = a.keys()
            while (it.hasNext()) {
                val k = it.next()
                if (k !in allowedKeys) continue
                val m = runCatching { FileOpenMode.valueOf(a.optString(k)) }.getOrNull() ?: continue
                if (m != FileOpenMode.NATIVE) imported[k] = m
            }
            next = next.copy(
                fileAssociations = if (mode == BackupImportMode.REPLACE) imported else (next.fileAssociations + imported)
            )
        }

        obj.optJSONArray("bookmarks")?.let { arr ->
            val list = readStringList(arr, MAX_LIST_ENTRIES)
            next = next.copy(
                bookmarks = if (mode == BackupImportMode.REPLACE) list else (next.bookmarks + list).distinct().take(MAX_LIST_ENTRIES)
            )
        }

        obj.optJSONObject("history")?.let { h ->
            val recents = readStringList(h.optJSONArray("recentFolders"), MAX_LIST_ENTRIES)
            val searches = readStringList(h.optJSONArray("searchHistory"), MAX_LIST_ENTRIES)
            next = next.copy(
                recentFolderPaths = if (mode == BackupImportMode.REPLACE) recents else (next.recentFolderPaths + recents).distinct().take(MAX_LIST_ENTRIES),
                searchHistory = if (mode == BackupImportMode.REPLACE) searches else (next.searchHistory + searches).distinct().take(MAX_LIST_ENTRIES)
            )
        }

        obj.optJSONArray("playlists")?.let { arr ->
            val parsed = buildList {
                for (i in 0 until minOf(arr.length(), MAX_PLAYLISTS)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = o.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val tracks = readStringList(o.optJSONArray("tracks"), MAX_TRACKS_PER_PLAYLIST)
                    add(LocalPlaylist(id, name, tracks, o.optLong("updatedAt", 0L)))
                }
            }
            next = next.copy(
                playlists = if (mode == BackupImportMode.REPLACE) {
                    parsed
                } else {
                    val byId = LinkedHashMap<String, LocalPlaylist>()
                    next.playlists.forEach { byId[it.id] = it }
                    parsed.forEach { byId[it.id] = it }
                    byId.values.toList().take(MAX_PLAYLISTS)
                }
            )
        }

        next
    }

    private fun readStringList(arr: JSONArray?, max: Int): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until minOf(arr.length(), max)) {
                val v = arr.optString(i).trim()
                if (v.isNotEmpty() && !v.contains('\u0000')) add(v)
            }
        }
    }

    private inline fun <reified T : Enum<T>> safeEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }
}
