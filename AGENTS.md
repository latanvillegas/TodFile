# AGENTS.md — TodFiles Native (`latanvillegas/todfiles`)

Instructions, architectural invariants, conventions, and engineering policies for any AI agent or developer continuing **TodFiles Native** from GitHub (`feature/native-app`).

## 1. Repository Layout & Single Source of Truth

- **Primary active branch**: `feature/native-app`
- **Native project root**: `todfiles-native/` (independent native Kotlin + Jetpack Compose implementation)
- **Legacy reference directories** (`app/`, `apktool/`, `smali*/`, `ANALYSIS_3.8.6.md`): reverse-engineered reference material of File Manager + 3.8.6 kept strictly for analysis. **Never copy proprietary code or assets** into `todfiles-native/`.
- **Do NOT touch** `main`, `dev`, tags, releases, or `.github/workflows/*.yml` unless explicitly authorized.

### Native Module Boundaries (`todfiles-native/`)

| Module | Responsibility | Allowed Dependencies |
|---|---|---|
| `:core-fs` | Pure file operations, path security (`SafePathGuard`), conflict resolution (`FileConflictResolver`), ZIP safety (`ZipUtils`), file classification (`FileTypeClassifier`), contextual back logic (`BackNavigationResolver`), queue transitions (`AudioQueueLogic`), column config (`DetailedColumnsConfig`), and JVM unit tests. | `androidx.core:core-ktx`, `kotlinx-coroutines-android`, JUnit (no Compose/UI, no `StorageManager` coupling). |
| `:feature-browser` | Design System (`TodFilesTheme`, tokens), all Compose screens (Home, Browser, Apps, Category lists, Analysis, Trash, Settings, Image/Video/Audio viewers, Text editor), `BrowserViewModel`, `AppPreferences`, `MediaCategoryRepository`, `TrashRepository`, `StorageVolumesRepository`, `ApkMetadataLoader`, `AudioMetadataLoader`, `MediaThumbnailLoader`, `TodFilesAudioService`, and `TodFilesDocumentsProvider`. | `:core-fs`, Compose BOM, Material 3, Icons Extended, Activity Compose, Lifecycle ViewModel Compose, Coroutines. |
| `:app` | Thin Android application shell (`MainActivity`), `AndroidManifest.xml`, `file_paths.xml`, adaptive launcher icon, R8/ProGuard rules, intent dispatch, dual-pane host, and `PredictiveBackHandler` top-level animation. | `:core-fs`, `:feature-browser`, AndroidX Core/Lifecycle/Activity/Compose. |

## 2. Non-Negotiable Architecture, Privacy & Security Rules

1. **100% Offline — NO `INTERNET` permission**: Never add `android.permission.INTERNET`, network clients (OkHttp/Retrofit/HttpURLConnection/WebView), Firebase, Crashlytics, Analytics, Ads, Billing, Premium, Cloud, Remote, or PC Access features.
2. **Design System & Pure AMOLED**:
   - Light theme background/surface: `#FFFFFF`.
   - Dark theme background/surface: `#000000` (pure AMOLED, zero tonal elevation tints, zero gray surfaces, crisp `1.dp` hairline borders).
   - System theme: follow Android.
   - Preserve vivid saturated category/file icon tokens (`TodFilesColors`) without altering real app icons, photos, thumbnails, or album art.
   - No blur, acrylic, mica, or dynamic glass refraction.
3. **Minimal, Justified Permissions**:
   - Keep `MANAGE_EXTERNAL_STORAGE` (local file manager), `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`), `QUERY_ALL_PACKAGES` (App Manager "All" tab, with specific `tools:ignore="QueryAllPackagesPermission"` and rationale comment), `REQUEST_INSTALL_PACKAGES` (local APK install via `FileProvider`), `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` + `POST_NOTIFICATIONS` (audio playback only while active).
   - Never add broad Lint suppressions to hide warnings or errors.
4. **Path, Archive & SAF Security**:
   - Route all file creation, rename, SAF, trash, and drop operations through `SafePathGuard` (blocks traversal `..`, prefix spoofing, invalid characters, escaping symlinks, and `Android/data` & `Android/obb`).
   - Use atomic `.tmp` write + rename with cleanup on failure/cancellation for copies, downloads, and ZIP extraction.
   - Keep `FileProvider` (`app/src/main/res/xml/file_paths.xml`) restricted to `<external-path>` and `<cache-path name="shared_cache" path="shared/" />`. Never expose internal `filesDir` or trash storage.
   - Keep `android:allowBackup="false"`.
   - Keep all `PendingIntent` instances `FLAG_IMMUTABLE`.
   - Keep dynamic `BroadcastReceiver` registrations `ContextCompat.RECEIVER_NOT_EXPORTED`.
5. **Energy & Resource Discipline**:
   - Zero `WakeLock`, `WorkManager`, `JobScheduler`, `AlarmManager`, or persistent polling.
   - `TodFilesAudioService` must stay `exported="false"`, `START_NOT_STICKY`, use `prepareAsync()` (never blocking main thread), detach foreground on pause, and call `stopSelf()` when the queue ends with repeat off or on stop.
   - Keep image/APK/audio caches bounded in memory via `LruCache` and clear them on `onTrimMemory(TRIM_MEMORY_UI_HIDDEN+)`.
   - Avoid duplicating bitmaps across caches (`AudioMetadataLoader` delegates artwork to `MediaThumbnailLoader`).
6. **Build & Release Hygiene**:
   - Maintain `minSdk = 29`, `compileSdk = 35`, `targetSdk = 35` until targetSdk 36 regressions are verified physically.
   - Keep `isMinifyEnabled = true` and `isShrinkResources = true` on `release`.
   - Never commit APKs, keystores (`.p12`, `.jks`, `.keystore`), `.pem`/`.key`, secrets, `build/`, `.gradle/`, `.kotlin/`, or `local.properties`.
   - Never introduce Alpha/Beta dependencies in production without explicit approval.
   - Keep `en` (`values/strings.xml`) and `es` (`values-es/strings.xml`) resource parity, using `<plurals>` for counted strings.

## 3. Coding & Validation Conventions

- **Modifier ordering**: In public `@Composable` functions, always place `modifier: Modifier = Modifier` as the **first optional parameter** (Compose API guidelines / Lint `ModifierParameter`).
- **Primitive state**: Prefer `mutableIntStateOf`, `mutableLongStateOf`, and `mutableFloatStateOf` to avoid autoboxing.
- **Predictive Back**: Use `PredictiveBackHandler` with cancellation recovery (`CancellationException`) and keep navigation decisions pure inside `BackNavigationResolver`.
- **Pure logic in `:core-fs`**: When adding navigation, safety, conflict, queue, or layout rules, put pure Kotlin logic in `:core-fs` and add JUnit regression tests in `core-fs/src/test/`.
- **No main-thread I/O**: Run directory sizing, content URI streaming, metadata loading, and file operations on `Dispatchers.IO`.
- **CI Economy**:
  - `.github/workflows/android-build.yml` and `.github/workflows/native-build.yml` are strictly `workflow_dispatch` (never auto-trigger on push).
  - Batch changes and run one consolidated validation pass locally before proposing commit, push, or CI.

## 4. Reproducible Commands (Standard Environment)

Prerequisites: **JDK 17**, **Gradle 8.9**, **Android SDK Platform 35 & Build Tools 35.0.0**.

```bash
cd todfiles-native

# Unit tests (pure JVM in :core-fs)
gradle :core-fs:testDebugUnitTest --no-daemon

# Lint (Debug & Release across all modules)
gradle lintDebug lintRelease --no-daemon

# Optimized Release build (R8 + shrinkResources)
gradle :app:assembleRelease --no-daemon

# Combined full validation pass
gradle :core-fs:testDebugUnitTest lintDebug lintRelease :app:assembleRelease --no-daemon
```

16 KiB alignment and ephemeral RSA 3072 PKCS12 signing:

```bash
zipalign -P 16 -f 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
keytool -genkeypair -noprompt -keystore ephemeral.p12 -storetype PKCS12 \
  -alias preview -keyalg RSA -keysize 3072 -validity 1 \
  -storepass "$KS_PASS" -keypass "$KS_PASS" \
  -dname "CN=TodFiles Native Preview,O=latanvillegas,C=US"
apksigner sign --ks ephemeral.p12 --ks-type PKCS12 \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out todfiles-native-preview-optimized-signed.apk aligned.apk
rm -f ephemeral.p12 aligned.apk
zipalign -c -P 16 4 todfiles-native-preview-optimized-signed.apk
apksigner verify --print-certs todfiles-native-preview-optimized-signed.apk
```

See [todfiles-native/README.md](todfiles-native/README.md) for current validation status, dependency compatibility matrix, and pending tasks.
