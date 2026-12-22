# TodFiles — Native Offline Android File Manager

A 100% offline, native **Kotlin + Jetpack Compose** file manager (`latanvillegas/TodFile`, single Gradle module `:app`) built with Material 3, pure `#FFFFFF` Light and `#000000` AMOLED Dark themes, hardened file integrity, and strict path/archive security.

## Highlights

- **100% Offline & Private**: Intentionally omits `INTERNET` permission and strips transitive `ACCESS_NETWORK_STATE` via `tools:node="remove"`. Zero network clients, zero ads, zero analytics, zero Firebase, zero tracking.
- **Pure AMOLED Design**: Crisp `1.dp` hairline borders with zero tonal elevation tints on `#FFFFFF` Light and `#000000` AMOLED Dark surfaces, preserving vivid saturated category and file-type icon tokens.
- **English & Spanish Parity**: Full `values/strings.xml` and `values-es/strings.xml` localization including `<plurals>` and Lint-verified formatting.
- **Adaptive Layout**: Responsive dual-pane experience for handheld and wide/tablet displays.

## Features

- **Home Dashboard**: `StorageManager` / `StatFs` volume usage cards, category shortcuts (Images, Audio, Videos, Documents, Downloads, Apps, Archives, New Files, Storage Analysis, Recycle Bin) with live counts, permission banner, and recent files.
- **File Browser**: Scrollable breadcrumbs, recursive search, List / Grid / Detailed view modes, sorting (Name, Date, Size, Type), multi-select action bar (Copy, Move, Rename, ZIP Compress, Share, Properties with SHA-256, Delete/Trash), paste banner, conflict resolution dialog, and New Folder / Text File creation.
- **App Manager**: User / System / All tabs with cached icons, Launch, Backup APK (to `Downloads/TodFiles/Backups`), App Info, and Uninstall.
- **Storage Analysis**: Background scanner with Canvas segmented breakdown chart, largest files, largest folders, and empty folder cleanup.
- **Hardened Private Recycle Bin**: File-backed Trash inside internal `filesDir/todfiles_trash` (never exposed via `FileProvider`) using `SafeMoveEngine` full streaming SHA-256 verification before deleting sources, write-ahead `index.json` persistence, `index.json.lastgood` backup recovery, and preservation of verified copies on partial source deletion.
- **Built-in Viewers & Editor**: Safe ZIP/GZIP archive viewer & extractor (Zip-Slip & zip-bomb protected with rollback), tiled high-resolution image viewer (`HighResImagePage` with `BitmapRegionDecoder` + `HorizontalPager`), `PdfRenderer` PDF viewer, Media3 `ExoPlayer` video player (`WAKE_MODE_NONE`), Media3 `MediaSessionService` offline audio player (`TodFilesAudioService` with `WAKE_MODE_LOCAL` for screen-off playback, queue, shuffle, repeat, and bidirectional coordination via `PlaybackArbiter`/`PlaybackCoordinator`), and text/code editor with line numbers, find, and atomic `.tmp` saves.

## Security & Architecture

- `com.example.core.fs`: Pure JVM engine (`SafePathGuard`, `SafeMoveEngine`, `AtomicFileOps`, `ActiveFileTracker`, `FileConflictResolver`, `FileTypeClassifier`, `ZipUtils`, `BackNavigationResolver`, `AudioQueueLogic`, `ImageTilingMath`, `MediaSourceGuard`, `PlaybackArbiter`) with JUnit regression tests in `app/src/test/`.
- `com.example.data`: Local repositories (`AppPreferences`, `ExternalUriResolver`, `FileOperationsRepository`, `MediaCategoryRepository`, `MediaThumbnailLoader` bounded `LruCache`, `StorageVolumesRepository`, `TrashRepository`).
- `com.example.media` & `com.example.service`: Local-only Media3 factory, playback coordinator, and non-exported `TodFilesAudioService` with strict `ControllerInfo` validation.
- `FileProvider` restricted to `<external-path>` and `<cache-path name="shared_cache" path="shared/" />`. `android:allowBackup="false"`.

## Validated Toolchain

- **JDK**: 21 (Temurin LTS; bytecode target JVM 17)
- **Gradle Wrapper**: `9.9.4` (verified via `distributionSha256Sum`)
- **AGP**: `9.5.3` (built-in Kotlin)
- **Kotlin / Compose Compiler**: `2.5.0`
- **Compose BOM**: `2026.09.00` (compatible with `compileSdk = 37`; `2026.11.01+` / `2026.12.00` require `compileSdk 37.1`)
- **Android SDK**: `minSdk = 29`, `targetSdk = 36`, `compileSdk = 37` (`android-37.0`)
- **Key libraries**: `core-ktx 1.20.0`, `lifecycle 2.11.1`, `activity-compose 1.13.1`, `kotlinx-coroutines-android 1.11.0`, `documentfile 1.1.0`, `media3 1.12.0-rc02`, `junit 4.13.2`

## Build, Test & CI

```bash
# Run JVM tests and Android Lint
./gradlew :app:testDebugUnitTest :app:lintDebug --no-daemon --no-scan --console=plain

# Build Debug APK
./gradlew :app:assembleDebug --no-daemon --no-scan --console=plain

# Build optimized Release APK (R8 + shrinkResources)
./gradlew :app:assembleRelease --no-daemon --no-scan --console=plain
```

### Signing & GitHub Actions

- **Debug / AI Studio Preview**: Uses AI Studio's generated `debug.keystore` when present at project root; falls back to standard Android debug signing when absent (no keystore needs to be committed).
- **CI Preview Signing**: `.github/workflows/todfiles-preview.yml` (`workflow_dispatch` only, SHA-pinned actions, minimal permissions) optionally signs Release APKs using GitHub Actions Secrets:
  - `TODFILES_PREVIEW_KEYSTORE_BASE64`
  - `TODFILES_PREVIEW_STORE_PASSWORD`
  - `TODFILES_PREVIEW_KEY_ALIAS`
  - `TODFILES_PREVIEW_KEY_PASSWORD`
  No private keys, certificates, or passwords are committed to the repository.

## Limitations

- Restricted system directories (`Android/data` and `Android/obb`) are blocked by `SafePathGuard` in compliance with scoped storage policies.
- Cloud providers, LAN/FTP/SMB/WebDAV remote servers, billing, and ad SDKs are intentionally omitted to remain 100% offline.
- `gradlew.bat` is not currently included in the repository; Unix/Linux/macOS runners use `./gradlew`.
- Updating to Compose BOM `2026.12.00` requires bumping `compileSdk` to `37.1` once available in both the local/AI Studio SDK and CI environment.
