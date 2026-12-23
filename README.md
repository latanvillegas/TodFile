# TodFiles — Native Offline Android File Manager

A 100% offline, native **Kotlin + Jetpack Compose** file manager (`latanvillegas/TodFile`, single Gradle module `:app`) built with Material 3, pure `#FFFFFF` Light and `#000000` AMOLED Dark themes, hardened file integrity, and strict path/archive security.

## Highlights

- **100% Offline & Private**: Intentionally omits `INTERNET` permission and strips transitive `ACCESS_NETWORK_STATE` via `tools:node="remove"`. Zero network clients, zero ads, zero analytics, zero Firebase, zero tracking.
- **Pure AMOLED Design**: Crisp `1.dp` hairline borders with zero tonal elevation tints on `#FFFFFF` Light and `#000000` AMOLED Dark surfaces, preserving vivid saturated category and file-type icon tokens.
- **English & Spanish Parity**: Full `values/strings.xml` and `values-es/strings.xml` localization including `<plurals>` and Lint-verified formatting.
- **Adaptive Layout**: Responsive dual-pane experience for handheld and wide/tablet displays.

## Features

- **Home Dashboard**: `StorageManager` / `StatFs` volume usage cards, category shortcuts (Images, Audio, Videos, Documents, Downloads, Apps, Archives, New Files, Storage Analysis, Recycle Bin) with live counts, permission banner, and recent files.
- **File Browser**: Scrollable breadcrumbs, recursive search, 6 selectable view modes (Detailed list, Compact list, Extended list, Grid, Gallery, Mosaic), live-preview customization dialog (icon/thumbnail scale 50%–250%, independent text size, row height, spacing, auto/manual columns 1–8, Reset, global and optional per-folder preferences), sorting (Name, Date, Size, Type), multi-select action bar (Copy, Move, Rename, ZIP Compress, Share, Properties with SHA-256, Delete/Trash), paste banner, conflict resolution dialog, and New Folder / Text File creation.
- **App Manager**: User / System / All tabs with cached icons, Launch, Backup APK (to `Downloads/TodFiles/Backups`), App Info, and Uninstall.
- **Storage Analysis**: Background scanner with Canvas segmented breakdown chart, largest files, largest folders, and empty folder cleanup.
- **Hardened Private Recycle Bin**: File-backed Trash inside internal `filesDir/todfiles_trash` (never exposed via `FileProvider`) using `SafeMoveEngine` full streaming SHA-256 verification before deleting sources, `TrashIndexIntegrity` V2 revisioned SHA-256 envelopes (`index.json` + `index.json.lastgood`), automatic repair of lagging/corrupt copies, and preservation of corrupted indexes instead of silent overwrite.
- **Built-in Viewers, Media DSP & Editor**: Safe archive explorer & extractor (`ZIP`, `GZIP`, `TAR`, `TAR.BZ2`, `TAR.XZ`, `7z`, `RAR4`/`RAR5` extraction via `ZipUtils`, `TarUtils`, and `ExtendedArchiveUtils` with Zip-Slip, symlink, traversal & zip-bomb guards), resilient high-resolution image viewer (`HighResImagePage` + `ImageFormatSniffer` with magic-byte sniffing, `file://`/`content://` support, `ImageDecoder`/OOM/buffer fallbacks, EXIF safety, gated tiled `BitmapRegionDecoder`, and Retry/Open-with error UI), `PdfRenderer` PDF viewer, EPUB viewer, Media3 `ExoPlayer` video player (`WAKE_MODE_NONE`, real-time SDR GL visual effects via `media3-effect` with automatic bypass on HDR10/HLG/HDR10+/Dolby Vision and DRM), shared audio DSP engine (`AudioEffectsController` using `MODIFY_AUDIO_SETTINGS`), Media3 `MediaSessionService` offline audio player (`TodFilesAudioService` with `WAKE_MODE_LOCAL`, queue, shuffle, repeat, and `PlaybackArbiter`/`PlaybackCoordinator`), MP3 ID3v2 tag editor (`Id3TagWriter`), and text/code/hex editor with line numbers, find, diff, and atomic `.tmp` saves.

## Security & Architecture

- `com.example.core.fs`: Pure JVM engine (`SafePathGuard`, `SafeMoveEngine`, `TrashIndexIntegrity`, `AtomicFileOps`, `ActiveFileTracker`, `FileConflictResolver`, `FileTypeClassifier`, `ImageFormatSniffer`, `DisplayLayoutModels`, `ZipUtils`, `BackNavigationResolver`, `AudioQueueLogic`, `ImageTilingMath`, `MediaSourceGuard`, `PlaybackArbiter`) with JUnit regression tests in `app/src/test/`.
- `com.example.data`: Local repositories (`AppPreferences` with global/per-folder display settings, `ExternalUriResolver`, `FileOperationsRepository`, `MediaCategoryRepository`, `MediaThumbnailLoader` bounded `LruCache`, `StorageVolumesRepository`, `TrashRepository`).
- `com.example.media` & `com.example.service`: Local-only Media3 factory, playback coordinator, and non-exported `TodFilesAudioService` with strict `ControllerInfo` validation.
- `FileProvider` restricted to `<external-path>` and `<cache-path name="shared_cache" path="shared/" />`. `android:allowBackup="false"` paired with `data_extraction_rules.xml` excluding all domains.

## Validated Toolchain

- **JDK**: 21 (Temurin LTS; bytecode target JVM 17)
- **Gradle Wrapper**: Official `9.9.4` (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar` SHA-256 `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8`, `distributionSha256Sum` pinned)
- **AGP**: `9.5.3` (built-in Kotlin)
- **Kotlin / Compose Compiler**: `2.5.0`
- **Compose BOM**: `2026.09.00` (compatible with `compileSdk = 37`; `2026.11.01+` / `2026.12.00` require `compileSdk 37.1`)
- **Android SDK**: `minSdk = 29`, `targetSdk = 36`, `compileSdk = 37` (`android-37.0`)
- **Identities**: Production `com.aistudio.todfiles.kxtmvr` (default, preserved) and isolated Release Preview `com.aistudio.todfiles.kxtmvr.preview` (`-PpreviewIdentity=true` / `TODFILES_PREVIEW_IDENTITY=true`, no product flavors)
- **Key libraries**: `core-ktx 1.20.0`, `lifecycle 2.11.1`, `activity-compose 1.13.1`, `kotlinx-coroutines-android 1.11.0`, `documentfile 1.1.0`, `media3 1.12.0-rc02` (`exoplayer`, `effect`, `session`, `ui`), `commons-compress 1.28.0` (Apache-2.0), `xz 1.13` (0BSD), `junrar 8.1.2` (UnRAR license, extraction-only), `junit 4.13.2`

## Build, Test & `BRANCH_FAST` CI

```bash
# Run JVM tests and Android Lint (local validation; no emulator required)
./gradlew :app:testDebugUnitTest :app:lintDebug --no-daemon --no-scan --console=plain

# Build Debug APK
./gradlew :app:assembleDebug --no-daemon --no-scan --console=plain

# Build production Release APK (R8 + shrinkResources, default identity)
./gradlew :app:assembleRelease --no-daemon --no-scan --console=plain

# Build isolated Release Preview APK (uses TODFILES_PREVIEW_* ephemeral keystore)
./gradlew :app:assembleRelease -PpreviewIdentity=true --no-daemon --no-scan --console=plain
```

### Signing & GitHub Actions (`DEV_FIRST` / `BRANCH_FAST`)

- **Local / AI Studio**: Uses host-managed `debug.keystore` when present at project root (excluded via `.gitignore`; never commit or sync `debug.keystore` or `debug.keystore.base64` to GitHub).
- **CI `BRANCH_FAST` Preview**: `.github/workflows/todfiles-preview.yml` (`workflow_dispatch` only, restricted strictly to `refs/heads/dev`, blocking `main` and tags, SHA-pinned actions, minimal `contents: read`, cache reuse, no `clean`, no Build Scan, no JVM tests/Lint/SCA, no emulators):
  - Generates a **new ephemeral RSA 3072 PKCS12 keystore** per run in `$RUNNER_TEMP` with a cryptographically random `openssl` password (zero persistent Preview Secrets, no production credentials, no Debug cert fallback).
  - Signs a single R8-shrunk Release Preview APK with isolated identity `com.aistudio.todfiles.kxtmvr.preview`, verifies cert SHA-256 fingerprint match, badging, non-debuggable status, merged manifest permissions (no `INTERNET` / `ACCESS_NETWORK_STATE`), `FileProvider` authority, ZIP integrity, ABIs, and 16 KiB ZIP & ELF `PT_LOAD` alignment.
  - Cleans up ephemeral signing material and staging via `trap` and `if: always()`.
  - Uploads **one** artifact: `app-branch-test-apk` containing only `app-release.apk` (7-day retention).
  - Note: Because each Preview build uses a fresh ephemeral key, Android may reject direct in-place updates between Preview builds. Never auto-uninstall or wipe user data to force an update.

## Limitations & Verifiable Scope

- Restricted system directories (`Android/data` and `Android/obb`) are blocked by `SafePathGuard` in compliance with scoped storage policies.
- Cloud providers, LAN/FTP/SMB/WebDAV remote servers, billing, and ad SDKs are intentionally omitted to remain 100% offline.
- Updating to Compose BOM `2026.12.00` requires bumping `compileSdk` to `37.1` once available in both the local/AI Studio SDK and CI environment.
- Cross-filesystem moves and sudden power-loss guarantees on arbitrary external storage/SD cards remain bounded by Android/Linux kernel semantics; `SafeMoveEngine` and `TrashIndexIntegrity` provide fail-closed SHA-256 verification, rollback on pre-commit failure, and corrupt-copy preservation rather than pretending hardware-level ACID guarantees.
- ELF `PT_LOAD` 16 KiB alignment is verified as `0x4000` on 64-bit ABIs (`arm64-v8a`, `x86_64`) for `libandroidx.graphics.path.so` and `libmedia3EffectJNI.so`. On 32-bit ABIs (`armeabi-v7a`, `x86`), `libmedia3EffectJNI.so` remains `0x1000` (4 KiB), which does not affect 64-bit 16 KiB page-size compliance.
- `com.github.junrar:junrar:8.1.2` uses the non-standard UnRAR license (permits extraction only; prohibits creating a WinRAR-compatible archiver).
- Non-SDR video content (`HDR10`, `HLG`, `HDR10+`, `Dolby Vision`) and DRM streams bypass OpenGL visual effects to preserve native `SurfaceView` rendering.
