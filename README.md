# TodFiles — Native Offline Android File Manager

A 100% offline, native **Kotlin + Jetpack Compose** file manager built with Material 3, pure `#FFFFFF` Light and `#000000` AMOLED Dark themes, and strict path/archive security.

## Highlights

- **100% Offline & Private**: Intentionally omits `INTERNET` permission — zero network clients, zero ads, zero analytics, zero tracking.
- **Pure AMOLED Design**: Crisp `1.dp` hairline borders with zero tonal elevation tints on `#FFFFFF` light and `#000000` AMOLED dark surfaces, plus vivid saturated category and file-type icon tokens.
- **English & Spanish Parity**: Full `values/strings.xml` and `values-es/strings.xml` localization including `<plurals>`.
- **Adaptive Layout**: Responsive `BoxWithConstraints` dual-pane layout on wide/tablet displays (`>= 840.dp`).

## Features

- **Home Dashboard**: Real `StorageManager` / `StatFs` volume usage cards, 9 category shortcuts (Images, Audio, Videos, Documents, Downloads, Apps, Archives, Storage Analysis, Trash) with live counts, storage permission banner, and recent files.
- **File Browser**: Scrollable breadcrumbs, recursive search, List / Grid / Detailed view modes, sorting (Name, Date, Size, Type), multi-select contextual action bar (Copy, Move, Rename, ZIP Compress, Share, Properties with SHA-256, Delete/Trash), paste banner, conflict resolution dialog, and New Folder / Text File creation.
- **App Manager**: User / System / All tabs with cached icons, Launch, Backup APK (to `Downloads/TodFiles/Backups`), App Info, and Uninstall.
- **Storage Analysis**: Background directory scanner with Canvas segmented breakdown chart, largest files, largest folders, and empty folder cleanup.
- **Private Recycle Bin**: File-backed Trash inside internal `filesDir/todfiles_trash` (never exposed via `FileProvider`) with atomic JSON index, restore, permanent delete, and empty Trash.
- **Built-in Viewers & Editor**: Safe ZIP archive viewer/extractor (Zip-Slip protected), pinch-zoom image viewer, local video player, background audio service (`TodFilesAudioService` with `prepareAsync`, `FLAG_IMMUTABLE` notification controls, queue, shuffle, and repeat modes), and text/code editor with line numbers, find, and atomic `.tmp` saves.

## Security & Architecture

- `com.example.core.fs`: Pure Kotlin file engine (`SafePathGuard`, `FileConflictResolver`, `FileTypeClassifier`, `ZipUtils`, `BackNavigationResolver`, `AudioQueueLogic`) with JUnit tests in `app/src/test/`.
- `com.example.data`: Local repositories (`AppPreferences`, `StorageVolumesRepository`, `MediaCategoryRepository`, `TrashRepository`, `FileOperationsRepository`, bounded `LruCache` `MediaThumbnailLoader`).
- `com.example.service`: Non-exported `START_NOT_STICKY` `TodFilesAudioService`.
- `com.example.ui`: Material 3 theme tokens, reusable file components, screens, and viewers.
- `FileProvider` restricted to `<external-path>` and `<cache-path name="shared_cache" path="shared/" />`. `android:allowBackup="false"`.

## Build & Test

- **Debug APK**: `./gradlew :app:assembleDebug`
- **Unit Tests**: `./gradlew :app:testDebugUnitTest`
- **Optimized Release APK**: `./gradlew :app:assembleRelease`

## Notes / Limitations

- Cloud storage providers, LAN/FTP/SMB/WebDAV remote servers, PC access, root/Shizuku, billing, and ad SDKs from the original reverse-engineered reference APK were intentionally omitted to keep TodFiles 100% offline, minimal, and privacy-focused.
- Restricted system directories (`Android/data` and `Android/obb`) are blocked by `SafePathGuard` in compliance with scoped storage policies.
