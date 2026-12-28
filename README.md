# TodFiles — Native Offline Android File Manager

A 100% offline, native **Kotlin + Jetpack Compose** file manager (`latanvillegas/TodFile`, single Gradle module `:app`) built with Material 3, pure `#FFFFFF` Light and `#000000` AMOLED Dark themes, hardened file integrity, and strict path/archive security.

## Highlights

- **100% Offline & Private**: Intentionally omits `INTERNET` permission and strips transitive `ACCESS_NETWORK_STATE` via `tools:node="remove"`. Zero network clients, zero ads, zero analytics, zero Firebase, zero tracking.
- **Pure AMOLED Design**: Crisp `1.dp` hairline borders with zero tonal elevation tints on `#FFFFFF` Light and `#000000` AMOLED Dark surfaces, preserving vivid saturated category and file-type icon tokens.
- **English & Spanish Parity**: Full `values/strings.xml` and `values-es/strings.xml` localization including `<plurals>` and Lint-verified formatting.
- **Adaptive Layout**: Responsive dual-pane experience for handheld and wide/tablet displays.

## Features

- **Home Dashboard & Dynamic App Shortcuts**: `StorageManager` / `StatFs` volume usage cards, category shortcuts (Images, Audio, Videos, Documents, Downloads, Apps, Archives, New Files, Private Vault, Storage Analysis, Recycle Bin) with live counts, launcher long-press Dynamic Shortcuts (`AppShortcutsHelper`), permission banner, and recent files.
- **File Browser & Tablet Productivity**: Scrollable breadcrumbs, recursive search, 6 selectable view modes (Detailed list, Compact list, Extended list, Grid, Gallery, Mosaic), dual-pane side-by-side transfer, hardware keyboard shortcuts (`Ctrl+A/C/X/V/F/N`, `F2`, `Delete`, `Escape`), live-preview customization dialog, sorting, multi-select action bar (Copy, Move, Move to Vault, Rename, ZIP Compress, Share, Properties with SHA-256, Delete/Trash), paste banner, conflict resolution dialog, and New Folder / Text File creation.
- **Private Encrypted Vault (`AES-256-GCM`)**: 100% offline encrypted container inside internal `filesDir/todfiles_vault` (never exposed via `FileProvider` or `DocumentsProvider`), chunked 64 KiB `AES-256-GCM` AEAD streaming + `PBKDF2WithHmacSHA256` (120k iterations) + per-file HKDF-SHA256 subkeys, encrypted `vault_index.bin` hiding filenames/sizes, PIN rotation, and automatic background lock.
- **App Manager**: User / System / All / APK tabs with progressive package inspection, optional cache measurement, Launch, Backup APK, App Info, and Uninstall.
- **Storage Analysis & Folder Sync**: Background scanner with Canvas segmented breakdown chart, duplicate group SHA-256 verification, empty folder cleanup, and safe 1-way Folder Sync (`A → B` / `B → A`) in `CompareScreen`.
- **Hardened Private Recycle Bin & SAF Parity**: File-backed Trash inside internal `filesDir/todfiles_trash` using `SafeMoveEngine` full streaming SHA-256 verification, `TrashIndexIntegrity` V2 envelopes, and verified SAF multi-select Move-to-Local-Trash in `SafBrowserScreen`.
- **Built-in Viewers, Privacy Cleaners & Editor**: Safe archive explorer, extractor & incremental `.zip` editor (`addFilesToArchive` / `removeEntriesFromArchive`), direct streaming `TAR.BZ2` / `TAR.XZ` without staging `.tar` temp files, high-resolution image viewer with lossless EXIF/GPS/XMP/IPTC stripper (`ExifPrivacyCleaner`), Android 15+ (`API 35`) native `PdfRenderer` text search & page text extraction (`PdfViewerScreen`), EPUB & structured Office viewers, Media3 `ExoPlayer` video/audio DSP players, Per-App Language switcher (`LocaleManager` API 33+ & context fallback API 29–32), and modular `TextEditorScreen` with Case-Sensitive & Regex Find/Replace.

## Security & Architecture

- `com.example.core.fs`: Pure JVM engine (`SafePathGuard`, `SafeMoveEngine`, `TrashIndexIntegrity`, `AtomicFileOps`, `ActiveFileTracker`, `BoundedZipIo`, `VaultCryptoEngine`, `ExifPrivacyCleaner`, `FileConflictResolver`, `FileTypeClassifier`, `ImageFormatSniffer`, `DisplayLayoutModels`, `ZipUtils`, `TarUtils`, `ExtendedArchiveUtils`, `BackNavigationResolver`, `AudioQueueLogic`, `ImageTilingMath`, `MediaSourceGuard`, `PlaybackArbiter`) with JUnit regression tests in `app/src/test/`.
- `com.example.data`: Local repositories (`AppPreferences` with off-main-thread atomic JSON collection store, `AppLocaleController`, `AppShortcutsHelper`, `VaultRepository`, `ExternalUriResolver`, `FileOperationsRepository`, `MediaCategoryRepository`, `MediaThumbnailLoader`, `StorageVolumesRepository`, `TrashRepository`).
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
