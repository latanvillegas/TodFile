# AGENTS.md — TodFiles (`latanvillegas/TodFile`)

Instructions, architectural invariants, security guarantees, and engineering policies for any AI agent or developer continuing **TodFiles**.

## 1. Repository Layout & Preservation Mandate

- **Repository**: `latanvillegas/TodFile`
- **Active branch policy (`DEV_FIRST`)**: Work exclusively on `dev`. Do **not** commit, push, tag, create releases, or modify `main` unless explicitly authorized. If an environment does not expose Git or the `dev` branch, preserve changes locally and report the limitation before syncing.
- **Native Android root**: Project root (`/`), single Gradle module `:app`.
- **Preservation mandate**: **ALWAYS preserve the existing native Kotlin + Jetpack Compose Android project.** Never rebuild, redesign, reimport, or convert TodFiles into a web application.

### Package Structure (`app/src/main/java/com/example/`)

| Package | Responsibility |
|---|---|
| `core.fs` | Pure JVM file engine: `SafePathGuard`, `SafeMoveEngine`, `TrashIndexIntegrity`, `AtomicFileOps`, `ActiveFileTracker`, `BoundedZipIo`, `VaultCryptoEngine`, `ExifPrivacyCleaner`, `FileConflictResolver`, `FileTypeClassifier`, `ImageFormatSniffer`, `DisplayLayoutModels`, `ZipUtils`, `TarUtils`, `ExtendedArchiveUtils`, `BackNavigationResolver`, `AudioQueueLogic`, `ImageTilingMath`, `MediaSourceGuard`, `PlaybackArbiter`. Unit tests live in `app/src/test/java/com/example/core/fs/`. |
| `data` | Local repositories and adapters: `AppPreferences` (global & per-folder `DisplaySettings` + off-main-thread atomic JSON collection store), `AppLocaleController` (Per-App Language via `LocaleManager` API 33+ & context fallback API 29–32), `AppShortcutsHelper`, `VaultRepository` (private `AES-256-GCM` Vault in `filesDir/todfiles_vault`), `ExternalUriResolver`, `FileOpErrorMapper`, `FileOperationsRepository`, `MediaCategoryRepository`, `MediaThumbnailLoader`, `StorageVolumesRepository`, `TrashRepository`. |
| `media` | Offline Media3 helpers: `AudioControllerBridge`, `OfflineMediaFactory`, `PlaybackCoordinator`. |
| `service` | Non-exported `TodFilesAudioService` (`MediaSessionService` backed by Media3 `ExoPlayer`) and `TodFilesDocumentsProvider`. |
| `ui` | Pure `#FFFFFF` Light / `#000000` AMOLED Dark & tactile Paper Material 3 theme tokens, shared controls (`ExplorerSharedControls`), and modular screens (`HomeScreen`, `BrowserScreen`, `SettingsScreen`, `VaultScreen`, `SafBrowserScreen`, `TextEditorScreen`, `PdfViewerScreen`, `VideoPlayerScreen`, `ViewerScreens`, `CategoryAndToolsScreens`, `TechnicalToolsScreens`). |
| `viewmodel` | `BrowserViewModel` (`StateFlow`-driven state management). |

## 2. Non-Negotiable Architecture, Privacy & Security Rules

1. **100% Offline — NO `INTERNET` or `ACCESS_NETWORK_STATE`**:
   - Never add `android.permission.INTERNET`, HTTP/network clients (OkHttp/Retrofit/HttpURLConnection/WebView), Firebase, Crashlytics, Analytics, Ads, Billing, Cloud, Remote, or PC Access features.
   - Retain `tools:node="remove"` on `android.permission.ACCESS_NETWORK_STATE` to strip transitive declarations from Media3 AARs.
2. **Design System & Pure AMOLED**:
   - Light background/surface: `#FFFFFF`.
   - Dark background/surface: `#000000` (pure AMOLED, zero tonal elevation tints, zero gray surfaces, crisp `1.dp` hairline borders).
   - System theme follows Android.
   - Preserve vivid saturated category/file icon tokens without altering real app icons, photos, thumbnails, or album art.
   - No blur, acrylic, mica, or dynamic glass refraction.
3. **Minimal, Justified Permissions**:
   - `MANAGE_EXTERNAL_STORAGE` (local file manager), `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`), `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="29"`), `QUERY_ALL_PACKAGES` (App Manager "All" tab with specific `tools:ignore="QueryAllPackagesPermission"` rationale), `REQUEST_INSTALL_PACKAGES` / `REQUEST_DELETE_PACKAGES` (local APK install/uninstall), `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` + `POST_NOTIFICATIONS` (audio playback only while active), and `WAKE_LOCK` **strictly** for Media3 `C.WAKE_MODE_LOCAL` screen-off local audio playback.
   - Video playback uses `WAKE_MODE_NONE`. Zero manual `WakeLock`, `WorkManager`, `JobScheduler`, `AlarmManager`, or persistent polling.
4. **File, Archive, Trash, Vault & Path Integrity (`REAL_IMPLEMENTATION`)**:
   - Route all file creation, rename, SAF/URI staging, copy/move, extract, vault, and trash operations through `SafePathGuard`.
   - All destructive copy+delete moves (`TrashRepository.moveToTrash`, `TrashRepository.restore`, `FileOperationsRepository.copyOrMoveSingle(move = true)`, and `replaceAtomically` fallback copy) **must** use `SafeMoveEngine` with full streaming SHA-256 verification (`copyFileWithSha256`, `verifyFileFullSha256`, `verifyCopiedTreeFull`), symlink rejection, fail-closed traversal/depth limits, and source snapshot concurrency checks.
   - Never use sampled `AtomicFileOps.verifyCopiedTree()` as the sole guarantee before deleting originals.
   - In `FastRenamed`, if the post-rename callback throws, roll back via `dest.renameTo(src)` without losing data. Once committed in copy+delete mode, never roll back a verified destination copy if source deletion fails partially or completely.
   - Keep `TrashRepository` index persistence write-ahead using `TrashIndexIntegrity` V2 revisioned SHA-256 envelopes (`index.json` + `index.json.lastgood`), automatic repair of lagging/corrupt copies when a valid counterpart exists, and preservation of corrupted files instead of silently overwriting with `[]`.
   - Keep `FileProvider` (`app/src/main/res/xml/file_paths.xml`) restricted to `<external-path>` and `<cache-path name="shared_cache" path="shared/" />`. Never expose internal `filesDir`, `todfiles_trash`, `todfiles_vault`, or `cacheDir/vault_preview`.
   - Keep `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, `PendingIntent.FLAG_IMMUTABLE`, and `ContextCompat.RECEIVER_NOT_EXPORTED`.
5. **Media3 & Resource Discipline**:
   - `TodFilesAudioService` must stay `android:exported="false"`, use Media3 `ExoPlayer` + `MediaSessionService` with `OfflineMediaFactory` (local-only `DataSource`), validate `ControllerInfo` against own app and legitimate system controllers, release resources when destroyed/idle, and coordinate mutually exclusive audio/video playback via `PlaybackArbiter` and `PlaybackCoordinator`.
   - Keep image/APK/audio caches bounded via `LruCache` and clear/trim them on `onTrimMemory`.
6. **Build, Identity, Signing & Release Hygiene**:
   - Preserve production `applicationId = "com.aistudio.todfiles.kxtmvr"`, `minSdk = 29`, `targetSdk = 36`, `compileSdk = 37` (`android-37.0`), `versionCode = 1`, `versionName = "1.0.0"`.
   - Isolated Release Preview builds on `dev` opt into `com.aistudio.todfiles.kxtmvr.preview` via `-PpreviewIdentity=true` or `TODFILES_PREVIEW_IDENTITY=true` (no product flavors). Keep all `FileProvider`, `MediaSession`, and intent references package-relative (`${applicationId}` / `packageName`).
   - Use AGP 9.x built-in Kotlin (do **not** reintroduce the legacy `kotlin-android` plugin).
   - Keep `isMinifyEnabled = true` and `isShrinkResources = true` on `release`.
   - Never commit or sync APKs, `debug.keystore`, `debug.keystore.base64`, keystores (`.p12`, `.jks`, `.keystore`, `.pfx`, `.pk8`, `*.base64`), `.pem`/`.key`, `keystore.properties`, `.env*`, secrets, `build/`, `.gradle/`, `.kotlin/`, `.build-outputs/`, or `local.properties`. Do **not** delete local AI Studio `debug.keystore` / `debug.keystore.base64` files if managed by the host platform; exclude them from GitHub exports/sync.
   - `BRANCH_FAST` Release Preview signing uses a **new ephemeral RSA 3072 PKCS12 keystore** per run in `$RUNNER_TEMP` with a cryptographically random password (`openssl`), zero persistent Preview Secrets, no production credentials, no Debug cert fallback, independent SHA-256 cert fingerprint verification, and guaranteed cleanup (`trap` + `if: always()`). Because each Preview build uses a fresh key, direct in-place updates between Preview builds may not be possible (never auto-uninstall or wipe user data).
   - Keep English (`values/strings.xml`) and Spanish (`values-es/strings.xml`) parity, `<plurals>`, and `formatted="false"` on literal `%` strings.

## 3. Validated Toolchain & Dependencies

- **JDK**: 21 (Temurin LTS; bytecode target JVM 17)
- **Gradle Wrapper**: Official `9.9.4` (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar` SHA-256 `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8`, `distributionSha256Sum` pinned)
- **AGP**: `9.5.3` (built-in Kotlin)
- **Kotlin / Compose Compiler**: `2.5.0`
- **Compose BOM**: `2026.09.00` (latest stable compatible with `compileSdk = 37`; `2026.11.01+` / `2026.12.00` require `compileSdk 37.1`)
- **AndroidX Core KTX**: `1.20.0`
- **Activity Compose**: `1.13.1`
- **Lifecycle**: `2.11.1`
- **Kotlinx Coroutines Android**: `1.11.0`
- **DocumentFile**: `1.1.0`
- **Media3**: `1.12.0-rc02` (aligned across `exoplayer`, `session`, `ui`; preserved pre-release exception)
- **JUnit**: `4.13.2`

## 4. `BRANCH_FAST`, CI Economy & Reproducible Commands

- Only one workflow exists: `.github/workflows/todfiles-preview.yml`, strictly `workflow_dispatch`, restricted to `refs/heads/dev` (blocks `main` and tags), SHA-pinned actions, minimal `contents: read`, concurrency cancellation, cache reuse, no `clean`, no Build Scan, no emulators, no JVM tests/Lint/SCA inside `BRANCH_FAST`, and **one** single artifact (`app-branch-test-apk` containing only `app-release.apk`, 7-day retention).
- Local verification is proportional to change scope (no extra Release APK/AAB or emulator requirement unless requested). Batch changes before running commands or CI.

```bash
# Targeted local verification (JVM tests + Debug Lint)
./gradlew :app:testDebugUnitTest :app:lintDebug --no-daemon --no-scan --console=plain

# Dependency inspection
./gradlew :app:dependencies --configuration releaseRuntimeClasspath --no-daemon --no-scan --console=plain

# Production Release build (default identity com.aistudio.todfiles.kxtmvr)
./gradlew :app:assembleRelease --no-daemon --no-scan --console=plain

# Isolated Preview Release build (identity com.aistudio.todfiles.kxtmvr.preview; requires TODFILES_PREVIEW_* ephemeral keystore)
./gradlew :app:assembleRelease -PpreviewIdentity=true --no-daemon --no-scan --console=plain
```

See [README.md](README.md) for user-facing overview, security architecture, and verifiable limitations.
