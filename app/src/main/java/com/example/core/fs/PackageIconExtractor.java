package com.example.core.fs;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Pure-JVM bounded offline icon & identity extractor for Android package archives:
 * {@code .apk}, {@code .xapk}, {@code .apks}, {@code .apkm} (ZIP), and {@code .aab}.
 *
 * <p>Handles:
 * <ul>
 *   <li>Direct {@code icon.png} / {@code icon.webp} / {@code icon.jpg} inside {@code .xapk},
 *       {@code .apkm}, and {@code .apks} containers plus {@code manifest.json} / {@code info.json}
 *       package metadata.</li>
 *   <li>Binary {@code AndroidManifest.xml} ({@code android:roundIcon}, {@code android:icon},
 *       {@code android:logo}, {@code package}).</li>
 *   <li>Binary {@code resources.arsc} lookup supporting classic 32-bit offsets, AGP 8/9
 *       {@code FLAG_OFFSET16}, {@code FLAG_SPARSE}, and Android 13+ {@code FLAG_COMPACT} entries,
 *       including shortened/obfuscated paths like {@code res/-Y.webp} or {@code r/a/a.png}.</li>
 *   <li>Binary {@code <adaptive-icon>} XML resolution ({@code <background>} raster or solid ARGB
 *       color + {@code <foreground>} raster) across standalone APKs and inner split APKs
 *       ({@code base.apk} + {@code split_config.xxxhdpi.apk}).</li>
 *   <li>Android App Bundle ({@code .aab}) {@code base/res/mipmap-*} launcher rasters.</li>
 * </ul>
 */
public final class PackageIconExtractor {

    private static final int MAX_ZIP_ENTRIES = 6_000;
    private static final int MAX_MANIFEST_BYTES = 4 * 1024 * 1024;
    private static final int MAX_ARSC_BYTES = 28 * 1024 * 1024;
    private static final int MAX_ICON_BYTES = 8 * 1024 * 1024;
    private static final int MAX_XML_BYTES = 256 * 1024;
    private static final long MAX_INNER_APK_STREAM_BYTES = 160L * 1024L * 1024L;

    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_TABLE_TYPE = 0x0002;
    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int RES_XML_RESOURCE_MAP_TYPE = 0x0180;
    private static final int RES_TABLE_PACKAGE_TYPE = 0x0200;
    private static final int RES_TABLE_TYPE_TYPE = 0x0201;

    private static final int FLAG_UTF8 = 1 << 8;
    private static final int TYPE_FLAG_SPARSE = 0x01;
    private static final int TYPE_FLAG_OFFSET16 = 0x02;
    private static final int ENTRY_FLAG_COMPLEX = 0x0001;
    private static final int ENTRY_FLAG_COMPACT = 0x0008;

    private static final int VAL_TYPE_REFERENCE = 0x01;
    private static final int VAL_TYPE_STRING = 0x03;
    private static final int VAL_TYPE_FIRST_COLOR = 0x1C;
    private static final int VAL_TYPE_LAST_COLOR = 0x1F;

    private static final int ATTR_ICON = 0x01010002;
    private static final int ATTR_ROUND_ICON = 0x0101052C;
    private static final int ATTR_LOGO = 0x010102BE;
    private static final int ATTR_DRAWABLE = 0x01010199;

    private static final Pattern JSON_PKG_PATTERN = Pattern.compile(
            "\"(?:package_name|pname|packageName)\"\\s*:\\s*\"([A-Za-z0-9_.$]+)\"");

    private static final Pattern PROTO_PKG_PATTERN = Pattern.compile(
            "([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+){2,})");

    private PackageIconExtractor() {}

    public static final class ExtractedPackageIcon {
        public final byte[] imageBytes;
        public final byte[] foregroundBytes;
        public final byte[] backgroundBytes;
        public final Integer backgroundColor;
        public final String packageName;
        public final int iconResId;
        public final int roundIconResId;
        public final String innerBaseApkEntry;
        public final List<String> innerDensitySplitEntries;

        public ExtractedPackageIcon(
                byte[] imageBytes,
                byte[] foregroundBytes,
                byte[] backgroundBytes,
                Integer backgroundColor,
                String packageName,
                int iconResId,
                int roundIconResId,
                String innerBaseApkEntry,
                List<String> innerDensitySplitEntries
        ) {
            this.imageBytes = imageBytes;
            this.foregroundBytes = foregroundBytes;
            this.backgroundBytes = backgroundBytes;
            this.backgroundColor = backgroundColor;
            this.packageName = packageName;
            this.iconResId = iconResId;
            this.roundIconResId = roundIconResId;
            this.innerBaseApkEntry = innerBaseApkEntry;
            this.innerDensitySplitEntries = innerDensitySplitEntries != null
                    ? Collections.unmodifiableList(innerDensitySplitEntries)
                    : Collections.emptyList();
        }

        public boolean hasDirectRaster() {
            return imageBytes != null && imageBytes.length > 0;
        }

        public boolean hasAdaptiveLayers() {
            return foregroundBytes != null && foregroundBytes.length > 0;
        }
    }

    public static boolean isSupportedPackageFileName(String name) {
        if (name == null || name.isEmpty()) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        // ZIP backups use the same bounded container reader, never an installer.
        if (lower.endsWith(".zip")) lower = lower.substring(0, lower.length() - 4);
        return lower.endsWith(".apk")
                || lower.endsWith(".apk+")
                || lower.endsWith(".apks")
                || lower.endsWith(".xapk")
                || lower.endsWith(".apkm")
                || lower.endsWith(".aab");
    }

    public static boolean isRasterImageBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return false;
        // PNG
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
            return true;
        }
        // JPEG
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return true;
        }
        // WEBP (RIFF....WEBP)
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return true;
        }
        // GIF / BMP
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F') return true;
        return bytes[0] == 'B' && bytes[1] == 'M';
    }

    public static ExtractedPackageIcon extract(File file) {
        return extract(file, () -> {});
    }

    public static ExtractedPackageIcon extract(File file, Runnable checkActive) {
        if (file == null || !file.isFile() || file.length() < 4L) return null;
        if (checkActive != null) checkActive.run();
        if (!hasZipMagic(file)) return null;

        try (ZipFile zip = new ZipFile(file)) {
            List<String> entryNames = new ArrayList<>();
            Map<String, String> lowerToActual = new HashMap<>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            int count = 0;
            while (en.hasMoreElements() && count < MAX_ZIP_ENTRIES) {
                if (checkActive != null && (count & 63) == 0) checkActive.run();
                ZipEntry ze = en.nextElement();
                count++;
                if (ze.isDirectory()) continue;
                String name = ze.getName();
                if (!isSafeEntryName(name)) continue;
                String norm = name.replace('\\', '/');
                entryNames.add(norm);
                lowerToActual.putIfAbsent(norm.toLowerCase(Locale.ROOT), name);
            }
            if (entryNames.isEmpty()) return null;

            boolean hasRootManifest = lowerToActual.containsKey("androidmanifest.xml");
            boolean isAab = lowerToActual.containsKey("bundleconfig.pb")
                    && lowerToActual.containsKey("base/manifest/androidmanifest.xml");
            List<String> innerApks = new ArrayList<>();
            for (String n : entryNames) {
                if (n.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    innerApks.add(n);
                }
            }

            if (isAab) {
                return extractFromAab(zip, entryNames, lowerToActual, checkActive);
            }
            if (!innerApks.isEmpty() && !hasRootManifest) {
                return extractFromSplitContainer(zip, entryNames, lowerToActual, innerApks, checkActive);
            }
            if (hasRootManifest) {
                return extractFromStandaloneApkZip(zip, entryNames, lowerToActual, checkActive);
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ExtractedPackageIcon extractFromSplitContainer(
            ZipFile zip,
            List<String> entryNames,
            Map<String, String> lowerToActual,
            List<String> innerApks,
            Runnable checkActive
    ) {
        String jsonPkg = readPackageNameFromContainerJson(zip, lowerToActual);

        // 1. Check direct root/top-level icon (.xapk / .apkm / .apks often include icon.png)
        String[] rootCandidates = {
                "icon.png", "icon.webp", "icon.jpg", "icon.jpeg", "logo.png", "app_icon.png"
        };
        for (String cand : rootCandidates) {
            String actual = lowerToActual.get(cand);
            if (actual != null) {
                byte[] raw = readZipEntryBounded(zip, actual, MAX_ICON_BYTES);
                if (isRasterImageBytes(raw)) {
                    return new ExtractedPackageIcon(
                            raw, null, null, null, jsonPkg, 0, 0, null, Collections.emptyList());
                }
            }
        }
        // Also check shallow */icon.png
        for (String n : entryNames) {
            String l = n.toLowerCase(Locale.ROOT);
            if ((l.endsWith("/icon.png") || l.endsWith("/icon.webp")) && n.indexOf('/') == n.lastIndexOf('/')) {
                String actual = lowerToActual.get(l);
                byte[] raw = actual != null ? readZipEntryBounded(zip, actual, MAX_ICON_BYTES) : null;
                if (isRasterImageBytes(raw)) {
                    return new ExtractedPackageIcon(
                            raw, null, null, null, jsonPkg, 0, 0, null, Collections.emptyList());
                }
            }
        }

        // 2. Identify base APK and density split APKs inside container
        String baseEntry = null;
        List<String> densitySplits = new ArrayList<>();
        for (String apkEntry : innerApks) {
            String fileName = apkEntry.substring(apkEntry.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            if (fileName.equals("base.apk") || fileName.equals("base-master.apk") || fileName.equals("universal.apk")
                    || (jsonPkg != null && fileName.equals(jsonPkg.toLowerCase(Locale.ROOT) + ".apk"))) {
                if (baseEntry == null) baseEntry = apkEntry;
            } else if (containsDensityToken(fileName)) {
                densitySplits.add(apkEntry);
            }
        }
        densitySplits.sort((a, b) -> Integer.compare(scoreDensityPath(b), scoreDensityPath(a)));

        if (baseEntry == null) {
            // Find the first non-config APK as base
            for (String apkEntry : innerApks) {
                String fileName = apkEntry.substring(apkEntry.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
                if (!fileName.startsWith("split_config.") && !fileName.startsWith("config.")) {
                    baseEntry = apkEntry;
                    break;
                }
            }
            if (baseEntry == null) baseEntry = innerApks.get(0);
        }

        if (checkActive != null) checkActive.run();

        // Stream base APK + top density split APKs to resolve manifest + ARSC + icon rasters
        InnerApkSnapshot baseSnap = readInnerApkSnapshot(zip, lowerToActual.getOrDefault(baseEntry.toLowerCase(Locale.ROOT), baseEntry), true, checkActive);
        ManifestIconMeta meta = baseSnap != null && baseSnap.manifestBytes != null
                ? parseManifestIconMeta(baseSnap.manifestBytes)
                : new ManifestIconMeta(jsonPkg, 0, 0, null, null);
        String pkgName = meta.packageName != null ? meta.packageName : jsonPkg;

        List<InnerApkSnapshot> snapshots = new ArrayList<>();
        if (baseSnap != null) snapshots.add(baseSnap);
        int maxSplitsToScan = Math.min(densitySplits.size(), 3);
        for (int i = 0; i < maxSplitsToScan; i++) {
            if (checkActive != null) checkActive.run();
            String sp = densitySplits.get(i);
            InnerApkSnapshot snap = readInnerApkSnapshot(
                    zip, lowerToActual.getOrDefault(sp.toLowerCase(Locale.ROOT), sp), false, checkActive);
            if (snap != null) snapshots.add(snap);
        }

        ExtractedPackageIcon resolved = resolveAcrossSnapshots(snapshots, meta, pkgName, baseEntry, densitySplits);
        if (resolved != null) return resolved;

        return new ExtractedPackageIcon(
                null, null, null, null, pkgName, meta.iconResId, meta.roundIconResId, baseEntry, densitySplits);
    }

    private static ExtractedPackageIcon extractFromStandaloneApkZip(
            ZipFile zip,
            List<String> entryNames,
            Map<String, String> lowerToActual,
            Runnable checkActive
    ) {
        String manifestActual = lowerToActual.get("androidmanifest.xml");
        byte[] manifestBytes = manifestActual != null ? readZipEntryBounded(zip, manifestActual, MAX_MANIFEST_BYTES) : null;
        ManifestIconMeta meta = manifestBytes != null
                ? parseManifestIconMeta(manifestBytes)
                : new ManifestIconMeta(null, 0, 0, null, null);

        // Direct string path in manifest?
        for (String direct : new String[]{meta.roundIconPath, meta.iconPath}) {
            if (direct != null) {
                byte[] img = readZipEntryCaseInsensitive(zip, lowerToActual, direct, MAX_ICON_BYTES);
                if (isRasterImageBytes(img)) {
                    return new ExtractedPackageIcon(
                            img, null, null, null, meta.packageName, meta.iconResId, meta.roundIconResId, null, Collections.emptyList());
                }
            }
        }

        if (checkActive != null) checkActive.run();

        // Resolve via resources.arsc
        String arscActual = lowerToActual.get("resources.arsc");
        if (arscActual != null && (meta.roundIconResId != 0 || meta.iconResId != 0)) {
            byte[] arscBytes = readZipEntryBounded(zip, arscActual, MAX_ARSC_BYTES);
            if (arscBytes != null) {
                ArscResolutionIndex arsc = parseArscCandidates(
                        arscBytes, new int[]{meta.roundIconResId, meta.iconResId});
                int[] order = meta.roundIconResId != 0 && meta.iconResId != 0
                        ? new int[]{meta.roundIconResId, meta.iconResId}
                        : (meta.roundIconResId != 0 ? new int[]{meta.roundIconResId} : new int[]{meta.iconResId});

                for (int targetId : order) {
                    if (targetId == 0) continue;
                    List<ArscCandidate> cands = arsc.byResId.get(targetId);
                    if (cands == null || cands.isEmpty()) continue;

                    // Prefer highest-density direct raster first
                    cands.sort((a, b) -> Integer.compare(b.densityScore, a.densityScore));
                    for (ArscCandidate c : cands) {
                        if (c.path != null && !c.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                            byte[] img = readZipEntryCaseInsensitive(zip, lowerToActual, c.path, MAX_ICON_BYTES);
                            if (isRasterImageBytes(img)) {
                                return new ExtractedPackageIcon(
                                        img, null, null, null, meta.packageName, meta.iconResId, meta.roundIconResId, null, Collections.emptyList());
                            }
                        }
                    }

                    // Otherwise check binary <adaptive-icon> XML candidates
                    for (ArscCandidate c : cands) {
                        if (c.path != null && c.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                            byte[] xmlBytes = readZipEntryCaseInsensitive(zip, lowerToActual, c.path, MAX_XML_BYTES);
                            AdaptiveIconRefs refs = xmlBytes != null ? parseAdaptiveIconXml(xmlBytes) : null;
                            if (refs != null) {
                                ExtractedPackageIcon adaptive = resolveAdaptiveFromZip(
                                        zip, lowerToActual, arscBytes, refs, meta);
                                if (adaptive != null) return adaptive;
                            }
                        }
                    }
                }
            }
        }

        // Heuristic fallback: scan mipmap/drawable launcher rasters by density
        byte[] bestRaster = findBestLauncherRasterInZip(zip, entryNames, lowerToActual, "");
        if (isRasterImageBytes(bestRaster)) {
            return new ExtractedPackageIcon(
                    bestRaster, null, null, null, meta.packageName, meta.iconResId, meta.roundIconResId, null, Collections.emptyList());
        }

        // Adaptive heuristic fallback (ic_launcher_foreground + ic_launcher_background)
        byte[] fg = findBestNamedRasterInZip(zip, entryNames, lowerToActual, "ic_launcher_foreground");
        if (isRasterImageBytes(fg)) {
            byte[] bg = findBestNamedRasterInZip(zip, entryNames, lowerToActual, "ic_launcher_background");
            return new ExtractedPackageIcon(
                    null, fg, isRasterImageBytes(bg) ? bg : null, 0xFFFFFFFF,
                    meta.packageName, meta.iconResId, meta.roundIconResId, null, Collections.emptyList());
        }

        if (meta.packageName != null || meta.iconResId != 0 || meta.roundIconResId != 0) {
            return new ExtractedPackageIcon(
                    null, null, null, null, meta.packageName, meta.iconResId, meta.roundIconResId, null, Collections.emptyList());
        }
        return null;
    }

    private static ExtractedPackageIcon extractFromAab(
            ZipFile zip,
            List<String> entryNames,
            Map<String, String> lowerToActual,
            Runnable checkActive
    ) {
        if (checkActive != null) checkActive.run();
        String pkgName = null;
        String pbManifest = lowerToActual.get("base/manifest/androidmanifest.xml");
        if (pbManifest != null) {
            byte[] pbBytes = readZipEntryBounded(zip, pbManifest, 512 * 1024);
            if (pbBytes != null) {
                pkgName = guessPackageFromProtoManifest(pbBytes);
            }
        }
        byte[] best = findBestLauncherRasterInZip(zip, entryNames, lowerToActual, "base/");
        if (isRasterImageBytes(best)) {
            return new ExtractedPackageIcon(
                    best, null, null, null, pkgName, 0, 0, null, Collections.emptyList());
        }
        byte[] fg = findBestNamedRasterInZip(zip, entryNames, lowerToActual, "ic_launcher_foreground");
        if (isRasterImageBytes(fg)) {
            byte[] bg = findBestNamedRasterInZip(zip, entryNames, lowerToActual, "ic_launcher_background");
            return new ExtractedPackageIcon(
                    null, fg, isRasterImageBytes(bg) ? bg : null, 0xFFFFFFFF,
                    pkgName, 0, 0, null, Collections.emptyList());
        }
        return pkgName != null
                ? new ExtractedPackageIcon(null, null, null, null, pkgName, 0, 0, null, Collections.emptyList())
                : null;
    }

    private static ExtractedPackageIcon resolveAdaptiveFromZip(
            ZipFile zip,
            Map<String, String> lowerToActual,
            byte[] arscBytes,
            AdaptiveIconRefs refs,
            ManifestIconMeta meta
    ) {
        List<Integer> idsToQuery = new ArrayList<>(3);
        if (refs.foregroundResId != 0) idsToQuery.add(refs.foregroundResId);
        if (refs.backgroundResId != 0) idsToQuery.add(refs.backgroundResId);
        int[] arr = new int[idsToQuery.size()];
        for (int i = 0; i < idsToQuery.size(); i++) arr[i] = idsToQuery.get(i);

        ArscResolutionIndex subArsc = arr.length > 0 ? parseArscCandidates(arscBytes, arr) : new ArscResolutionIndex();
        byte[] fgBytes = null;
        if (refs.foregroundPath != null && !refs.foregroundPath.toLowerCase(Locale.ROOT).endsWith(".xml")) {
            fgBytes = readZipEntryCaseInsensitive(zip, lowerToActual, refs.foregroundPath, MAX_ICON_BYTES);
        }
        if (!isRasterImageBytes(fgBytes) && refs.foregroundResId != 0) {
            fgBytes = pickBestRasterFromArsc(zip, lowerToActual, subArsc.byResId.get(refs.foregroundResId));
        }
        if (!isRasterImageBytes(fgBytes)) return null;

        byte[] bgBytes = null;
        Integer bgColor = refs.backgroundColor;
        if (refs.backgroundPath != null && !refs.backgroundPath.toLowerCase(Locale.ROOT).endsWith(".xml")) {
            bgBytes = readZipEntryCaseInsensitive(zip, lowerToActual, refs.backgroundPath, MAX_ICON_BYTES);
        }
        if (!isRasterImageBytes(bgBytes) && refs.backgroundResId != 0) {
            List<ArscCandidate> bgCands = subArsc.byResId.get(refs.backgroundResId);
            bgBytes = pickBestRasterFromArsc(zip, lowerToActual, bgCands);
            if (!isRasterImageBytes(bgBytes) && bgColor == null && bgCands != null) {
                for (ArscCandidate c : bgCands) {
                    if (c.colorValue != null) {
                        bgColor = c.colorValue;
                        break;
                    }
                }
            }
        }
        return new ExtractedPackageIcon(
                null,
                fgBytes,
                isRasterImageBytes(bgBytes) ? bgBytes : null,
                bgColor != null ? bgColor : 0xFFFFFFFF,
                meta.packageName,
                meta.iconResId,
                meta.roundIconResId,
                null,
                Collections.emptyList()
        );
    }

    private static byte[] pickBestRasterFromArsc(
            ZipFile zip,
            Map<String, String> lowerToActual,
            List<ArscCandidate> cands
    ) {
        if (cands == null || cands.isEmpty()) return null;
        cands.sort((a, b) -> Integer.compare(b.densityScore, a.densityScore));
        for (ArscCandidate c : cands) {
            if (c.path != null && !c.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                byte[] raw = readZipEntryCaseInsensitive(zip, lowerToActual, c.path, MAX_ICON_BYTES);
                if (isRasterImageBytes(raw)) return raw;
            }
        }
        return null;
    }

    // =========================================================================
    // Inner APK streaming for .apks / .xapk / .apkm split containers
    // =========================================================================

    private static final class InnerApkSnapshot {
        byte[] manifestBytes;
        byte[] arscBytes;
        final Map<String, byte[]> candidateFiles = new HashMap<>();
    }

    private static InnerApkSnapshot readInnerApkSnapshot(
            ZipFile outerZip,
            String innerEntryName,
            boolean needManifest,
            Runnable checkActive
    ) {
        ZipEntry outerEntry = outerZip.getEntry(innerEntryName);
        if (outerEntry == null || outerEntry.getSize() > MAX_INNER_APK_STREAM_BYTES) return null;
        InnerApkSnapshot snap = new InnerApkSnapshot();
        int filesStoredBytes = 0;
        final int maxStoredBytes = 12 * 1024 * 1024;

        try (InputStream rawIn = outerZip.getInputStream(outerEntry);
             ZipInputStream zis = new ZipInputStream(rawIn)) {
            ZipEntry ie;
            int count = 0;
            while ((ie = zis.getNextEntry()) != null && count < MAX_ZIP_ENTRIES) {
                count++;
                if (checkActive != null && (count & 63) == 0) checkActive.run();
                if (ie.isDirectory()) continue;
                String name = ie.getName();
                if (!isSafeEntryName(name)) continue;
                String norm = name.replace('\\', '/');
                String lower = norm.toLowerCase(Locale.ROOT);

                if (needManifest && lower.equals("androidmanifest.xml")) {
                    snap.manifestBytes = readStreamBounded(zis, MAX_MANIFEST_BYTES);
                } else if (lower.equals("resources.arsc")) {
                    snap.arscBytes = readStreamBounded(zis, MAX_ARSC_BYTES);
                } else if (isPotentialIconResourceEntry(lower) && filesStoredBytes < maxStoredBytes) {
                    byte[] data = readStreamBounded(zis, MAX_ICON_BYTES);
                    if (data != null && data.length > 0 && filesStoredBytes + data.length <= maxStoredBytes) {
                        snap.candidateFiles.put(lower, data);
                        filesStoredBytes += data.length;
                    }
                }
            }
            return snap;
        } catch (Throwable ignored) {
            return snap.manifestBytes != null || !snap.candidateFiles.isEmpty() ? snap : null;
        }
    }

    private static boolean isPotentialIconResourceEntry(String lowerPath) {
        boolean isImg = lowerPath.endsWith(".png") || lowerPath.endsWith(".webp") || lowerPath.endsWith(".jpg");
        boolean isXml = lowerPath.endsWith(".xml");
        if (!isImg && !isXml) return false;
        if (lowerPath.contains("mipmap")) return true;
        if (lowerPath.contains("ic_launcher") || lowerPath.contains("app_icon") || lowerPath.contains("/icon.")) {
            return true;
        }
        // Shortened AGP 8/9 resource paths live directly under res/xx.webp or res/xx.xml (1 slash)
        if (lowerPath.startsWith("res/") && lowerPath.indexOf('/', 4) < 0) {
            return true;
        }
        return false;
    }

    private static ExtractedPackageIcon resolveAcrossSnapshots(
            List<InnerApkSnapshot> snapshots,
            ManifestIconMeta meta,
            String pkgName,
            String baseEntry,
            List<String> densitySplits
    ) {
        int[] targetIds = meta.roundIconResId != 0 && meta.iconResId != 0
                ? new int[]{meta.roundIconResId, meta.iconResId}
                : (meta.roundIconResId != 0 ? new int[]{meta.roundIconResId}
                : (meta.iconResId != 0 ? new int[]{meta.iconResId} : new int[0]));

        List<ArscCandidate> allCands = new ArrayList<>();
        for (InnerApkSnapshot snap : snapshots) {
            if (snap.arscBytes != null && targetIds.length > 0) {
                ArscResolutionIndex idx = parseArscCandidates(snap.arscBytes, targetIds);
                for (int id : targetIds) {
                    List<ArscCandidate> list = idx.byResId.get(id);
                    if (list != null) allCands.addAll(list);
                }
            }
        }
        allCands.sort((a, b) -> Integer.compare(b.densityScore, a.densityScore));

        for (ArscCandidate c : allCands) {
            if (c.path != null && !c.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                byte[] img = findBytesInSnapshots(snapshots, c.path);
                if (isRasterImageBytes(img)) {
                    return new ExtractedPackageIcon(
                            img, null, null, null, pkgName, meta.iconResId, meta.roundIconResId, baseEntry, densitySplits);
                }
            }
        }

        // Check adaptive icon XML across snapshots
        for (ArscCandidate c : allCands) {
            if (c.path != null && c.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                byte[] xml = findBytesInSnapshots(snapshots, c.path);
                AdaptiveIconRefs refs = xml != null ? parseAdaptiveIconXml(xml) : null;
                if (refs != null && (refs.foregroundResId != 0 || refs.foregroundPath != null)) {
                    byte[] fg = refs.foregroundPath != null ? findBytesInSnapshots(snapshots, refs.foregroundPath) : null;
                    byte[] bg = refs.backgroundPath != null ? findBytesInSnapshots(snapshots, refs.backgroundPath) : null;
                    Integer bgColor = refs.backgroundColor;
                    if (!isRasterImageBytes(fg) || (!isRasterImageBytes(bg) && refs.backgroundResId != 0)) {
                        int[] subIds = new int[]{refs.foregroundResId, refs.backgroundResId};
                        List<ArscCandidate> fgCands = new ArrayList<>();
                        List<ArscCandidate> bgCands = new ArrayList<>();
                        for (InnerApkSnapshot snap : snapshots) {
                            if (snap.arscBytes != null) {
                                ArscResolutionIndex sub = parseArscCandidates(snap.arscBytes, subIds);
                                if (refs.foregroundResId != 0 && sub.byResId.get(refs.foregroundResId) != null) {
                                    fgCands.addAll(sub.byResId.get(refs.foregroundResId));
                                }
                                if (refs.backgroundResId != 0 && sub.byResId.get(refs.backgroundResId) != null) {
                                    bgCands.addAll(sub.byResId.get(refs.backgroundResId));
                                }
                            }
                        }
                        fgCands.sort((a, b) -> Integer.compare(b.densityScore, a.densityScore));
                        bgCands.sort((a, b) -> Integer.compare(b.densityScore, a.densityScore));
                        if (!isRasterImageBytes(fg)) {
                            for (ArscCandidate fc : fgCands) {
                                if (fc.path != null && !fc.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                                    byte[] candBytes = findBytesInSnapshots(snapshots, fc.path);
                                    if (isRasterImageBytes(candBytes)) {
                                        fg = candBytes;
                                        break;
                                    }
                                }
                            }
                        }
                        if (!isRasterImageBytes(bg)) {
                            for (ArscCandidate bc : bgCands) {
                                if (bc.path != null && !bc.path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                                    byte[] candBytes = findBytesInSnapshots(snapshots, bc.path);
                                    if (isRasterImageBytes(candBytes)) {
                                        bg = candBytes;
                                        break;
                                    }
                                } else if (bgColor == null && bc.colorValue != null) {
                                    bgColor = bc.colorValue;
                                }
                            }
                        }
                    }
                    if (isRasterImageBytes(fg)) {
                        return new ExtractedPackageIcon(
                                null, fg, isRasterImageBytes(bg) ? bg : null,
                                bgColor != null ? bgColor : 0xFFFFFFFF,
                                pkgName, meta.iconResId, meta.roundIconResId, baseEntry, densitySplits);
                    }
                }
            }
        }

        // Heuristic fallback across captured mipmap entries in snapshots
        byte[] bestImg = null;
        int bestScore = Integer.MIN_VALUE;
        for (InnerApkSnapshot snap : snapshots) {
            for (Map.Entry<String, byte[]> e : snap.candidateFiles.entrySet()) {
                String p = e.getKey();
                byte[] b = e.getValue();
                if (!isRasterImageBytes(b)) continue;
                int s = scoreLauncherEntry(p, "");
                if (s > bestScore) {
                    bestScore = s;
                    bestImg = b;
                }
            }
        }
        if (bestScore >= 100 && isRasterImageBytes(bestImg)) {
            return new ExtractedPackageIcon(
                    bestImg, null, null, null, pkgName, meta.iconResId, meta.roundIconResId, baseEntry, densitySplits);
        }
        return null;
    }

    private static byte[] findBytesInSnapshots(List<InnerApkSnapshot> snapshots, String path) {
        if (path == null) return null;
        String lower = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        for (InnerApkSnapshot snap : snapshots) {
            byte[] hit = snap.candidateFiles.get(lower);
            if (hit != null) return hit;
        }
        return null;
    }

    // =========================================================================
    // Binary AXML parsers (AndroidManifest.xml + <adaptive-icon> XML)
    // =========================================================================

    private static final class ManifestIconMeta {
        final String packageName;
        final int iconResId;
        final int roundIconResId;
        final String iconPath;
        final String roundIconPath;

        ManifestIconMeta(String packageName, int iconResId, int roundIconResId, String iconPath, String roundIconPath) {
            this.packageName = packageName;
            this.iconResId = iconResId;
            this.roundIconResId = roundIconResId;
            this.iconPath = iconPath;
            this.roundIconPath = roundIconPath;
        }
    }

    private static ManifestIconMeta parseManifestIconMeta(byte[] data) {
        if (data == null || data.length < 8) return new ManifestIconMeta(null, 0, 0, null, null);
        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int rootType = bb.getShort(0) & 0xFFFF;
        int rootHeader = bb.getShort(2) & 0xFFFF;
        int rootSize = bb.getInt(4);
        if (rootType != RES_XML_TYPE || rootHeader < 8) return new ManifestIconMeta(null, 0, 0, null, null);
        int limit = Math.min(data.length, rootSize > 0 ? rootSize : data.length);

        List<String> strings = Collections.emptyList();
        int[] resIds = new int[0];
        String pkg = null;
        int iconId = 0;
        int roundId = 0;
        String iconPath = null;
        String roundPath = null;

        int offset = rootHeader;
        int chunks = 0;
        while (offset + 8 <= limit && chunks++ < 100_000) {
            int type = bb.getShort(offset) & 0xFFFF;
            int headerSize = bb.getShort(offset + 2) & 0xFFFF;
            int size = bb.getInt(offset + 4);
            if (headerSize < 8 || size < headerSize || (long) offset + size > limit) break;
            int chunkEnd = offset + size;

            if (type == RES_STRING_POOL_TYPE) {
                strings = parseStringPool(bb, data, offset, headerSize, chunkEnd);
            } else if (type == RES_XML_RESOURCE_MAP_TYPE) {
                int count = Math.min(100_000, Math.max(0, (chunkEnd - (offset + headerSize)) / 4));
                resIds = new int[count];
                for (int i = 0; i < count; i++) {
                    resIds[i] = bb.getInt(offset + headerSize + i * 4);
                }
            } else if (type == RES_XML_START_ELEMENT_TYPE && offset + 36 <= chunkEnd) {
                int nameIdx = bb.getInt(offset + 20);
                String elem = (nameIdx >= 0 && nameIdx < strings.size()) ? strings.get(nameIdx) : "";
                int attrStart = bb.getShort(offset + 24) & 0xFFFF;
                int attrSize = bb.getShort(offset + 26) & 0xFFFF;
                int attrCount = bb.getShort(offset + 28) & 0xFFFF;
                int attrsBase = offset + 16 + attrStart;
                if (attrSize >= 20 && attrCount <= 512 && (long) attrsBase + (long) attrCount * attrSize <= chunkEnd) {
                    for (int i = 0; i < attrCount; i++) {
                        int aOff = attrsBase + i * attrSize;
                        int aNameIdx = bb.getInt(aOff + 4);
                        int aRawIdx = bb.getInt(aOff + 8);
                        int aType = bb.get(aOff + 15) & 0xFF;
                        int aData = bb.getInt(aOff + 16);
                        String aName = (aNameIdx >= 0 && aNameIdx < strings.size()) ? strings.get(aNameIdx) : "";
                        int aResId = (aNameIdx >= 0 && aNameIdx < resIds.length) ? resIds[aNameIdx] : 0;
                        String strVal = (aRawIdx >= 0 && aRawIdx < strings.size())
                                ? strings.get(aRawIdx)
                                : ((aType == VAL_TYPE_STRING && aData >= 0 && aData < strings.size()) ? strings.get(aData) : null);

                        if ("manifest".equals(elem) && "package".equals(aName) && strVal != null && !strVal.isEmpty()) {
                            pkg = strVal;
                        } else if ("application".equals(elem)) {
                            if ("roundIcon".equals(aName) || aResId == ATTR_ROUND_ICON) {
                                if (aType == VAL_TYPE_REFERENCE && aData != 0) roundId = aData;
                                else if (strVal != null && !strVal.isEmpty()) roundPath = strVal;
                            } else if ("icon".equals(aName) || aResId == ATTR_ICON) {
                                if (aType == VAL_TYPE_REFERENCE && aData != 0) iconId = aData;
                                else if (strVal != null && !strVal.isEmpty()) iconPath = strVal;
                            } else if (("logo".equals(aName) || aResId == ATTR_LOGO) && iconId == 0 && iconPath == null) {
                                if (aType == VAL_TYPE_REFERENCE && aData != 0) iconId = aData;
                                else if (strVal != null && !strVal.isEmpty()) iconPath = strVal;
                            }
                        }
                    }
                }
            }
            offset = chunkEnd;
        }
        return new ManifestIconMeta(pkg, iconId, roundId, iconPath, roundPath);
    }

    private static final class AdaptiveIconRefs {
        int foregroundResId;
        String foregroundPath;
        int backgroundResId;
        String backgroundPath;
        Integer backgroundColor;
    }

    private static AdaptiveIconRefs parseAdaptiveIconXml(byte[] data) {
        if (data == null || data.length < 8) return null;
        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int rootType = bb.getShort(0) & 0xFFFF;
        int rootHeader = bb.getShort(2) & 0xFFFF;
        int rootSize = bb.getInt(4);
        if (rootType != RES_XML_TYPE || rootHeader < 8) return null;
        int limit = Math.min(data.length, rootSize > 0 ? rootSize : data.length);

        List<String> strings = Collections.emptyList();
        int[] resIds = new int[0];
        AdaptiveIconRefs refs = new AdaptiveIconRefs();
        boolean isAdaptive = false;

        int offset = rootHeader;
        int chunks = 0;
        while (offset + 8 <= limit && chunks++ < 10_000) {
            int type = bb.getShort(offset) & 0xFFFF;
            int headerSize = bb.getShort(offset + 2) & 0xFFFF;
            int size = bb.getInt(offset + 4);
            if (headerSize < 8 || size < headerSize || (long) offset + size > limit) break;
            int chunkEnd = offset + size;

            if (type == RES_STRING_POOL_TYPE) {
                strings = parseStringPool(bb, data, offset, headerSize, chunkEnd);
            } else if (type == RES_XML_RESOURCE_MAP_TYPE) {
                int count = Math.min(10_000, Math.max(0, (chunkEnd - (offset + headerSize)) / 4));
                resIds = new int[count];
                for (int i = 0; i < count; i++) resIds[i] = bb.getInt(offset + headerSize + i * 4);
            } else if (type == RES_XML_START_ELEMENT_TYPE && offset + 36 <= chunkEnd) {
                int nameIdx = bb.getInt(offset + 20);
                String elem = (nameIdx >= 0 && nameIdx < strings.size()) ? strings.get(nameIdx) : "";
                if ("adaptive-icon".equals(elem)) {
                    isAdaptive = true;
                } else if (isAdaptive && ("foreground".equals(elem) || "background".equals(elem))) {
                    int attrStart = bb.getShort(offset + 24) & 0xFFFF;
                    int attrSize = bb.getShort(offset + 26) & 0xFFFF;
                    int attrCount = bb.getShort(offset + 28) & 0xFFFF;
                    int attrsBase = offset + 16 + attrStart;
                    if (attrSize >= 20 && attrCount <= 64 && (long) attrsBase + (long) attrCount * attrSize <= chunkEnd) {
                        for (int i = 0; i < attrCount; i++) {
                            int aOff = attrsBase + i * attrSize;
                            int aNameIdx = bb.getInt(aOff + 4);
                            int aRawIdx = bb.getInt(aOff + 8);
                            int aType = bb.get(aOff + 15) & 0xFF;
                            int aData = bb.getInt(aOff + 16);
                            String aName = (aNameIdx >= 0 && aNameIdx < strings.size()) ? strings.get(aNameIdx) : "";
                            int aResId = (aNameIdx >= 0 && aNameIdx < resIds.length) ? resIds[aNameIdx] : 0;
                            if ("drawable".equals(aName) || aResId == ATTR_DRAWABLE) {
                                String strVal = (aRawIdx >= 0 && aRawIdx < strings.size())
                                        ? strings.get(aRawIdx)
                                        : ((aType == VAL_TYPE_STRING && aData >= 0 && aData < strings.size()) ? strings.get(aData) : null);
                                if ("foreground".equals(elem)) {
                                    if (aType == VAL_TYPE_REFERENCE && aData != 0) refs.foregroundResId = aData;
                                    else if (strVal != null) refs.foregroundPath = strVal;
                                } else {
                                    if (aType == VAL_TYPE_REFERENCE && aData != 0) refs.backgroundResId = aData;
                                    else if (aType >= VAL_TYPE_FIRST_COLOR && aType <= VAL_TYPE_LAST_COLOR) refs.backgroundColor = aData;
                                    else if (strVal != null) refs.backgroundPath = strVal;
                                }
                            }
                        }
                    }
                }
            }
            offset = chunkEnd;
        }
        return isAdaptive ? refs : null;
    }

    // =========================================================================
    // Binary resources.arsc parser (classic + OFFSET16 + SPARSE + COMPACT)
    // =========================================================================

    private static final class ArscCandidate {
        final String path;
        final Integer colorValue;
        final int densityScore;

        ArscCandidate(String path, Integer colorValue, int densityScore) {
            this.path = path;
            this.colorValue = colorValue;
            this.densityScore = densityScore;
        }
    }

    private static final class ArscResolutionIndex {
        final Map<Integer, List<ArscCandidate>> byResId = new HashMap<>();
    }

    private static ArscResolutionIndex parseArscCandidates(byte[] data, int[] targetIds) {
        ArscResolutionIndex result = new ArscResolutionIndex();
        if (data == null || data.length < 12 || targetIds == null || targetIds.length == 0) return result;

        Set<Integer> wanted = new LinkedHashSet<>();
        for (int id : targetIds) {
            if (id != 0) wanted.add(id);
        }
        if (wanted.isEmpty()) return result;

        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int rootType = bb.getShort(0) & 0xFFFF;
        int rootHeader = bb.getShort(2) & 0xFFFF;
        int rootSize = bb.getInt(4);
        if (rootType != RES_TABLE_TYPE || rootHeader < 12) return result;
        int limit = Math.min(data.length, rootSize > 0 ? rootSize : data.length);

        List<String> globalStrings = Collections.emptyList();
        int offset = rootHeader;
        int chunks = 0;

        while (offset + 8 <= limit && chunks++ < 200_000) {
            int type = bb.getShort(offset) & 0xFFFF;
            int headerSize = bb.getShort(offset + 2) & 0xFFFF;
            int size = bb.getInt(offset + 4);
            if (headerSize < 8 || size < headerSize || (long) offset + size > limit) break;
            int chunkEnd = offset + size;

            if (type == RES_STRING_POOL_TYPE && globalStrings.isEmpty()) {
                globalStrings = parseStringPool(bb, data, offset, headerSize, chunkEnd);
            } else if (type == RES_TABLE_PACKAGE_TYPE && offset + 12 <= chunkEnd) {
                int pkgId = bb.getInt(offset + 8) & 0xFF;
                int sub = offset + headerSize;
                int subChunks = 0;
                while (sub + 8 <= chunkEnd && subChunks++ < 200_000) {
                    int st = bb.getShort(sub) & 0xFFFF;
                    int sh = bb.getShort(sub + 2) & 0xFFFF;
                    int ss = bb.getInt(sub + 4);
                    if (sh < 8 || ss < sh || (long) sub + ss > chunkEnd) break;
                    int subEnd = sub + ss;

                    if (st == RES_TABLE_TYPE_TYPE && sub + 24 <= subEnd) {
                        int typeId = bb.get(sub + 8) & 0xFF;
                        int typeFlags = bb.get(sub + 9) & 0xFF;
                        int entryCount = bb.getInt(sub + 12);
                        int entriesStart = bb.getInt(sub + 16);
                        int density = (sub + 36 <= subEnd) ? (bb.getShort(sub + 20 + 14) & 0xFFFF) : 0;
                        int densityScore = rankArscDensity(density);

                        for (int wantId : wanted) {
                            int wantPkg = (wantId >>> 24) & 0xFF;
                            int wantType = (wantId >>> 16) & 0xFF;
                            int wantEntry = wantId & 0xFFFF;
                            if (wantPkg == pkgId && wantType == typeId && entryCount > 0 && entriesStart >= sh) {
                                ArscCandidate cand = readArscEntry(
                                        bb, sub, sh, subEnd, typeFlags, entryCount, entriesStart,
                                        wantEntry, densityScore, globalStrings);
                                if (cand != null) {
                                    result.byResId.computeIfAbsent(wantId, k -> new ArrayList<>()).add(cand);
                                }
                            }
                        }
                    }
                    sub = subEnd;
                }
            }
            offset = chunkEnd;
        }
        return result;
    }

    private static ArscCandidate readArscEntry(
            ByteBuffer bb,
            int typeChunkStart,
            int typeHeaderSize,
            int typeChunkEnd,
            int typeFlags,
            int entryCount,
            int entriesStart,
            int targetEntryIdx,
            int densityScore,
            List<String> globalStrings
    ) {
        int offsetsBase = typeChunkStart + typeHeaderSize;
        long entryRelByteOffset = -1L;

        if ((typeFlags & TYPE_FLAG_SPARSE) != 0) {
            if ((long) offsetsBase + (long) entryCount * 4L > typeChunkStart + entriesStart) return null;
            // Binary search or bounded scan over sparse (idx16, off16_div4) pairs
            for (int i = 0; i < entryCount; i++) {
                int pos = offsetsBase + i * 4;
                int idx = bb.getShort(pos) & 0xFFFF;
                if (idx == targetEntryIdx) {
                    int off16 = bb.getShort(pos + 2) & 0xFFFF;
                    if (off16 != 0xFFFF) {
                        entryRelByteOffset = (off16 & 0xFFFFL) * 4L;
                    }
                    break;
                }
                if (idx > targetEntryIdx) break;
            }
        } else if ((typeFlags & TYPE_FLAG_OFFSET16) != 0) {
            if (targetEntryIdx >= entryCount) return null;
            int pos = offsetsBase + targetEntryIdx * 2;
            if (pos + 2 > typeChunkStart + entriesStart) return null;
            int off16 = bb.getShort(pos) & 0xFFFF;
            if (off16 != 0xFFFF) {
                entryRelByteOffset = (off16 & 0xFFFFL) * 4L;
            }
        } else {
            if (targetEntryIdx >= entryCount) return null;
            int pos = offsetsBase + targetEntryIdx * 4;
            if (pos + 4 > typeChunkStart + entriesStart) return null;
            int off32 = bb.getInt(pos);
            if (off32 != -1) {
                entryRelByteOffset = off32 & 0xFFFFFFFFL;
            }
        }

        if (entryRelByteOffset < 0L) return null;
        long absPosLong = (long) typeChunkStart + (long) entriesStart + entryRelByteOffset;
        if (absPosLong < typeChunkStart || absPosLong + 8L > typeChunkEnd) return null;
        int entryPos = (int) absPosLong;

        int flagsOrSecondShort = bb.getShort(entryPos + 2) & 0xFFFF;
        int dataType;
        int data;
        if ((flagsOrSecondShort & ENTRY_FLAG_COMPACT) != 0) {
            // Compact 8-byte ResTable_entry: key16 (0..1), flags8 (2), dataType8 (3), data32 (4..7)
            dataType = bb.get(entryPos + 3) & 0xFF;
            data = bb.getInt(entryPos + 4);
        } else {
            int entrySize = bb.getShort(entryPos) & 0xFFFF;
            if ((flagsOrSecondShort & ENTRY_FLAG_COMPLEX) != 0) return null;
            if (entrySize < 8 || entryPos + entrySize + 8 > typeChunkEnd) return null;
            int valPos = entryPos + entrySize;
            dataType = bb.get(valPos + 3) & 0xFF;
            data = bb.getInt(valPos + 4);
        }

        if (dataType == VAL_TYPE_STRING && data >= 0 && data < globalStrings.size()) {
            String path = globalStrings.get(data);
            if (path != null && !path.isEmpty()) {
                int bonus = path.toLowerCase(Locale.ROOT).endsWith(".xml") ? 0 : 1000;
                return new ArscCandidate(path, null, densityScore + bonus);
            }
        } else if (dataType >= VAL_TYPE_FIRST_COLOR && dataType <= VAL_TYPE_LAST_COLOR) {
            return new ArscCandidate(null, data, densityScore);
        }
        return null;
    }

    private static int rankArscDensity(int density) {
        if (density == 640) return 640; // xxxhdpi
        if (density == 480) return 600; // xxhdpi
        if (density == 320) return 520; // xhdpi
        if (density == 240) return 440; // hdpi
        if (density == 213) return 400; // tvdpi
        if (density == 160) return 360; // mdpi
        if (density == 120) return 280; // ldpi
        if (density == 0xFFFE) return 650; // anydpi
        if (density == 0xFFFF) return 500; // nodpi
        if (density > 0 && density < 2000) return Math.min(630, density);
        return 300;
    }

    // =========================================================================
    // StringPool & Heuristic Helpers
    // =========================================================================

    private static List<String> parseStringPool(ByteBuffer bb, byte[] data, int offset, int headerSize, int chunkEnd) {
        if (headerSize < 28 || offset + 28 > chunkEnd) return Collections.emptyList();
        int stringCount = bb.getInt(offset + 8);
        int flags = bb.getInt(offset + 16);
        int stringsStart = bb.getInt(offset + 20);
        if (stringCount <= 0 || stringCount > 300_000 || stringsStart < headerSize) return Collections.emptyList();
        long offsetsBase = (long) offset + headerSize;
        long poolBase = (long) offset + stringsStart;
        if (offsetsBase + (long) stringCount * 4L > chunkEnd || poolBase > chunkEnd) return Collections.emptyList();

        boolean utf8 = (flags & FLAG_UTF8) != 0;
        List<String> out = new ArrayList<>(stringCount);
        for (int i = 0; i < stringCount; i++) {
            int rel = bb.getInt((int) offsetsBase + i * 4);
            if (rel < 0) {
                out.add("");
                continue;
            }
            long pos = poolBase + (rel & 0xFFFFFFFFL);
            if (pos < poolBase || pos >= chunkEnd) {
                out.add("");
                continue;
            }
            out.add(utf8 ? readUtf8(data, (int) pos, chunkEnd) : readUtf16(bb, data, (int) pos, chunkEnd));
        }
        return out;
    }

    private static String readUtf8(byte[] data, int start, int limit) {
        int p = start;
        if (p >= limit) return "";
        p += ((data[p] & 0x80) != 0) ? 2 : 1;
        if (p >= limit) return "";
        int byteLen;
        if ((data[p] & 0x80) != 0) {
            if (p + 1 >= limit) return "";
            byteLen = ((data[p] & 0x7F) << 8) | (data[p + 1] & 0xFF);
            p += 2;
        } else {
            byteLen = data[p] & 0x7F;
            p += 1;
        }
        int safe = Math.max(0, Math.min(byteLen, limit - p));
        return new String(data, p, safe, StandardCharsets.UTF_8);
    }

    private static String readUtf16(ByteBuffer bb, byte[] data, int start, int limit) {
        if (start + 2 > limit) return "";
        int p = start;
        int first = bb.getShort(p) & 0xFFFF;
        int charLen;
        if ((first & 0x8000) != 0) {
            if (p + 4 > limit) return "";
            int low = bb.getShort(p + 2) & 0xFFFF;
            p += 4;
            charLen = ((first & 0x7FFF) << 16) | low;
        } else {
            p += 2;
            charLen = first;
        }
        int safeBytes = (int) Math.max(0L, Math.min((long) charLen * 2L, (long) (limit - p)));
        return new String(data, p, safeBytes, StandardCharsets.UTF_16LE);
    }

    private static byte[] findBestLauncherRasterInZip(
            ZipFile zip,
            List<String> entryNames,
            Map<String, String> lowerToActual,
            String requiredPrefix
    ) {
        String bestLower = null;
        int bestScore = Integer.MIN_VALUE;
        for (String n : entryNames) {
            String l = n.toLowerCase(Locale.ROOT);
            if (!requiredPrefix.isEmpty() && !l.startsWith(requiredPrefix)) continue;
            int s = scoreLauncherEntry(l, requiredPrefix);
            if (s > bestScore) {
                bestScore = s;
                bestLower = l;
            }
        }
        if (bestLower == null || bestScore < 100) return null;
        String actual = lowerToActual.get(bestLower);
        return actual != null ? readZipEntryBounded(zip, actual, MAX_ICON_BYTES) : null;
    }

    private static byte[] findBestNamedRasterInZip(
            ZipFile zip,
            List<String> entryNames,
            Map<String, String> lowerToActual,
            String token
    ) {
        String bestLower = null;
        int bestScore = Integer.MIN_VALUE;
        for (String n : entryNames) {
            String l = n.toLowerCase(Locale.ROOT);
            if (!(l.endsWith(".png") || l.endsWith(".webp") || l.endsWith(".jpg"))) continue;
            String fileName = l.substring(l.lastIndexOf('/') + 1);
            if (!fileName.startsWith(token)) continue;
            int s = 200 + scoreDensityPath(l);
            if (s > bestScore) {
                bestScore = s;
                bestLower = l;
            }
        }
        if (bestLower == null) return null;
        String actual = lowerToActual.get(bestLower);
        return actual != null ? readZipEntryBounded(zip, actual, MAX_ICON_BYTES) : null;
    }

    private static int scoreLauncherEntry(String lowerPath, String prefix) {
        if (!(lowerPath.endsWith(".png") || lowerPath.endsWith(".webp") || lowerPath.endsWith(".jpg"))) {
            return -1;
        }
        if (lowerPath.endsWith(".9.png")) return -1;
        String rel = !prefix.isEmpty() && lowerPath.startsWith(prefix)
                ? lowerPath.substring(prefix.length())
                : lowerPath;
        String fileName = rel.substring(rel.lastIndexOf('/') + 1);
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        if (stem.endsWith("_foreground") || stem.endsWith("_background") || stem.endsWith("_monochrome")
                || stem.contains("notification") || stem.contains("splash")) {
            return -1;
        }
        int base = 0;
        if (stem.equals("ic_launcher") || stem.equals("ic_launcher_round")) base = 500;
        else if (stem.startsWith("ic_launcher")) base = 420;
        else if (stem.equals("app_icon") || stem.equals("icon") || stem.equals("ic_app")) base = 380;
        else if (rel.startsWith("res/mipmap")) base = 260;
        else return -1;

        if (rel.contains("mipmap")) base += 80;
        return base + scoreDensityPath(rel);
    }

    private static boolean containsDensityToken(String lowerName) {
        return lowerName.contains("xxxhdpi")
                || lowerName.contains("xxhdpi")
                || lowerName.contains("xhdpi")
                || lowerName.contains("hdpi")
                || lowerName.contains("mdpi")
                || lowerName.contains("tvdpi")
                || lowerName.contains("anydpi")
                || lowerName.contains("nodpi");
    }

    private static int scoreDensityPath(String lower) {
        if (lower.contains("xxxhdpi")) return 90;
        if (lower.contains("xxhdpi")) return 80;
        if (lower.contains("xhdpi")) return 70;
        if (lower.contains("hdpi")) return 55;
        if (lower.contains("tvdpi")) return 48;
        if (lower.contains("mdpi")) return 40;
        if (lower.contains("nodpi") || lower.contains("anydpi")) return 60;
        if (lower.contains("ldpi")) return 20;
        return 30;
    }

    private static String readPackageNameFromContainerJson(ZipFile zip, Map<String, String> lowerToActual) {
        for (String jsonName : new String[]{"manifest.json", "info.json"}) {
            String actual = lowerToActual.get(jsonName);
            if (actual == null) continue;
            byte[] raw = readZipEntryBounded(zip, actual, 128 * 1024);
            if (raw == null) continue;
            String text = new String(raw, StandardCharsets.UTF_8);
            Matcher m = JSON_PKG_PATTERN.matcher(text);
            if (m.find()) {
                String pkg = m.group(1);
                if (pkg != null && pkg.contains(".")) return pkg;
            }
        }
        return null;
    }

    private static String guessPackageFromProtoManifest(byte[] pbBytes) {
        String ascii = new String(pbBytes, StandardCharsets.ISO_8859_1);
        Matcher m = PROTO_PKG_PATTERN.matcher(ascii);
        while (m.find()) {
            String cand = m.group(1);
            if (!cand.startsWith("android.")
                    && !cand.startsWith("androidx.")
                    && !cand.startsWith("http.")
                    && !cand.startsWith("schemas.android")) {
                return cand;
            }
        }
        return null;
    }

    private static boolean hasZipMagic(File file) {
        byte[] hdr = new byte[4];
        try (FileInputStream fis = new FileInputStream(file)) {
            if (fis.read(hdr) < 4) return false;
        } catch (Throwable t) {
            return false;
        }
        if (hdr[0] != 0x50 || hdr[1] != 0x4B) return false;
        int b2 = hdr[2] & 0xFF;
        int b3 = hdr[3] & 0xFF;
        return (b2 == 0x03 && b3 == 0x04) || (b2 == 0x05 && b3 == 0x06) || (b2 == 0x07 && b3 == 0x08);
    }

    private static boolean isSafeEntryName(String name) {
        if (name == null || name.isEmpty() || name.indexOf('\0') >= 0) return false;
        String norm = name.replace('\\', '/');
        if (norm.startsWith("/")) return false;
        for (String seg : norm.split("/")) {
            if ("..".equals(seg)) return false;
        }
        return true;
    }

    private static byte[] readZipEntryCaseInsensitive(
            ZipFile zip,
            Map<String, String> lowerToActual,
            String candidatePath,
            int maxBytes
    ) {
        if (candidatePath == null || candidatePath.isEmpty()) return null;
        String norm = candidatePath.replace('\\', '/');
        while (norm.startsWith("/")) norm = norm.substring(1);
        String actual = lowerToActual.get(norm.toLowerCase(Locale.ROOT));
        if (actual == null) return null;
        return readZipEntryBounded(zip, actual, maxBytes);
    }

    private static byte[] readZipEntryBounded(ZipFile zip, String entryName, int maxBytes) {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null || entry.isDirectory()) return null;
        long declSize = entry.getSize();
        if (declSize > maxBytes) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return readStreamBounded(in, maxBytes);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] readStreamBounded(InputStream in, int maxBytes) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] buf = new byte[16 * 1024];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) return null;
                out.write(buf, 0, n);
            }
            return total > 0 ? out.toByteArray() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
