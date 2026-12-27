package com.example.core.fs;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JDK, 100% offline encrypted ZIP codec implementing:
 * - WinZip AE-1 / AE-2 (0x9901) AES-128 / AES-192 / AES-256 listing, extraction, and AES-256 creation
 *   (PBKDF2-HMAC-SHA1 1000 iterations, little-endian 128-bit CTR counter starting at 1, HMAC-SHA1-80 MAC).
 * - Legacy PKWARE ZipCrypto (GPBF bit 0, traditional 3x32-bit stream cipher) read-only extraction
 *   for compatibility with archives created on desktop OSes.
 *
 * Zero external or Kotlin-inline-class dependencies so javac and OpenJDK 21 compile identically.
 */
public final class AesZipCodec {

    public static final class PasswordRequiredException extends IOException {
        public PasswordRequiredException(String message) {
            super(message);
        }
    }

    public static final class WrongPasswordException extends IOException {
        public WrongPasswordException(String message) {
            super(message);
        }
    }

    public static final class UnsafeArchiveException extends IOException {
        public UnsafeArchiveException(String message) {
            super(message);
        }
    }

    public static final class LimitExceededException extends IOException {
        public LimitExceededException(String message) {
            super(message);
        }
    }

    public static final class EntryMeta {
        public final String name;
        public final boolean isDirectory;
        public final long uncompressedSize;
        public final long compressedSize;
        public final long lastModifiedMs;
        public final boolean isEncrypted;

        public EntryMeta(
                String name,
                boolean isDirectory,
                long uncompressedSize,
                long compressedSize,
                long lastModifiedMs,
                boolean isEncrypted
        ) {
            this.name = name;
            this.isDirectory = isDirectory;
            this.uncompressedSize = uncompressedSize;
            this.compressedSize = compressedSize;
            this.lastModifiedMs = lastModifiedMs;
            this.isEncrypted = isEncrypted;
        }
    }

    public interface ProgressListener {
        void onProgress(int completedItems, long bytesProcessed, long totalBytes, String currentName);
    }

    public interface CancelHook {
        void checkActive();
    }

    public interface TargetResolver {
        /**
         * Resolves destination file for a non-directory entry (applying Zip-Slip validation + conflict policy).
         * Return null to skip this entry (ConflictAction.SKIP).
         */
        File resolveTargetFile(String entryName, boolean isDirectory) throws IOException;
    }

    private static final long LOC_SIG = 0x04034b50L;
    private static final long CEN_SIG = 0x02014b50L;
    private static final long END_SIG = 0x06054b50L;

    private static final int METHOD_STORE = 0;
    private static final int METHOD_DEFLATE = 8;
    private static final int METHOD_WINZIP_AES = 99;

    private static final int EXTRA_WINZIP_AES = 0x9901;
    private static final int EXTRA_ZIP64 = 0x0001;

    private static final int GPBF_ENCRYPTED = 1;
    private static final int GPBF_DATA_DESCRIPTOR = 1 << 3;
    private static final int GPBF_UTF8 = 1 << 11;

    private static final int PBKDF2_ITERATIONS = 1000;
    private static final int HMAC_AUTH_LEN = 10;
    private static final int PW_VERIFY_LEN = 2;
    private static final int IO_BUF_SIZE = 16 * 1024;
    private static final int MAX_EOCD_SEARCH = 65535 + 22;

    private static final class ParsedCdEntry {
        final String name;
        final boolean isDirectory;
        final int gpbf;
        final int compressionMethod;
        final int dosTime;
        final int dosDate;
        final long crc32;
        final long compressedSize;
        final long uncompressedSize;
        final long localHeaderOffset;
        final int aesVendorVersion;
        final int aesStrength;
        final int actualMethod;

        ParsedCdEntry(
                String name,
                boolean isDirectory,
                int gpbf,
                int compressionMethod,
                int dosTime,
                int dosDate,
                long crc32,
                long compressedSize,
                long uncompressedSize,
                long localHeaderOffset,
                int aesVendorVersion,
                int aesStrength,
                int actualMethod
        ) {
            this.name = name;
            this.isDirectory = isDirectory;
            this.gpbf = gpbf;
            this.compressionMethod = compressionMethod;
            this.dosTime = dosTime;
            this.dosDate = dosDate;
            this.crc32 = crc32;
            this.compressedSize = compressedSize;
            this.uncompressedSize = uncompressedSize;
            this.localHeaderOffset = localHeaderOffset;
            this.aesVendorVersion = aesVendorVersion;
            this.aesStrength = aesStrength;
            this.actualMethod = actualMethod;
        }

        boolean isEncrypted() {
            return (gpbf & GPBF_ENCRYPTED) != 0 || compressionMethod == METHOD_WINZIP_AES;
        }

        long lastModifiedEpochMs() {
            return dosToJavaTime(dosDate, dosTime);
        }
    }

    private static final class WrittenEntryMeta {
        final byte[] nameBytes;
        final boolean isDirectory;
        final int gpbf;
        final int method;
        final int dosTime;
        final int dosDate;
        final long crc32;
        final long compressedSize;
        final long uncompressedSize;
        final long localHeaderOffset;
        final byte[] extraField;

        WrittenEntryMeta(
                byte[] nameBytes,
                boolean isDirectory,
                int gpbf,
                int method,
                int dosTime,
                int dosDate,
                long crc32,
                long compressedSize,
                long uncompressedSize,
                long localHeaderOffset,
                byte[] extraField
        ) {
            this.nameBytes = nameBytes;
            this.isDirectory = isDirectory;
            this.gpbf = gpbf;
            this.method = method;
            this.dosTime = dosTime;
            this.dosDate = dosDate;
            this.crc32 = crc32;
            this.compressedSize = compressedSize;
            this.uncompressedSize = uncompressedSize;
            this.localHeaderOffset = localHeaderOffset;
            this.extraField = extraField;
        }
    }

    private AesZipCodec() {}

    /**
     * Returns true if the ZIP file contains any encrypted entry (WinZip AE method 99 or ZipCrypto GPBF bit 0).
     */
    public static boolean hasEncryptedEntries(File zipFile) {
        if (zipFile == null || !zipFile.isFile() || zipFile.length() < 22L) return false;
        try {
            List<ParsedCdEntry> entries = parseCentralDirectory(zipFile, 50_000);
            for (ParsedCdEntry e : entries) {
                if (!e.isDirectory && e.isEncrypted()) return true;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Lists entries from Central Directory without requiring decryption.
     */
    public static List<EntryMeta> listEntries(File zipFile, int maxEntries) throws IOException {
        if (zipFile == null || !zipFile.isFile()) {
            throw new IOException("Archive not found");
        }
        List<ParsedCdEntry> raw = parseCentralDirectory(zipFile, maxEntries);
        List<EntryMeta> items = new ArrayList<>(raw.size());
        for (ParsedCdEntry e : raw) {
            items.add(new EntryMeta(
                    e.name,
                    e.isDirectory,
                    Math.max(0L, e.uncompressedSize),
                    Math.max(0L, e.compressedSize),
                    Math.max(0L, e.lastModifiedEpochMs()),
                    e.isEncrypted()
            ));
        }
        Collections.sort(items, new Comparator<EntryMeta>() {
            @Override
            public int compare(EntryMeta a, EntryMeta b) {
                if (a.isDirectory != b.isDirectory) {
                    return a.isDirectory ? -1 : 1;
                }
                return String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name);
            }
        });
        return items;
    }

    /**
     * Extracts selected (or all when selectedPaths is empty) entries from a ZIP archive.
     */
    public static int extractEntries(
            File archiveFile,
            Set<String> selectedPaths,
            char[] password,
            int maxEntries,
            int maxDepth,
            long maxEntryBytes,
            long maxTotalBytes,
            double maxCompressionRatio,
            long ratioCheckMinBytes,
            TargetResolver targetResolver,
            ProgressListener progressListener,
            CancelHook cancelHook
    ) throws IOException {
        if (archiveFile == null || !archiveFile.isFile()) {
            throw new IOException("Archive not found");
        }
        List<String> normSelected = new ArrayList<>();
        if (selectedPaths != null) {
            for (String s : selectedPaths) {
                if (s != null) {
                    String clean = trimSlashes(s.replace('\\', '/'));
                    if (!clean.isEmpty()) normSelected.add(clean);
                }
            }
        }
        boolean extractAll = normSelected.isEmpty();

        List<ParsedCdEntry> allEntries = parseCentralDirectory(archiveFile, maxEntries);
        List<ParsedCdEntry> targets = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        long expectedTotalBytes = 0L;
        boolean anyEncryptedTarget = false;

        for (ParsedCdEntry e : allEntries) {
            if (cancelHook != null) cancelHook.checkActive();
            validateEntryPathSafety(e.name, maxDepth);
            String normKey = stripTrailingSlashes(e.name.replace('\\', '/'));
            if (!normKey.isEmpty() && !seenNames.add(normKey.toLowerCase(Locale.ROOT))) {
                throw new UnsafeArchiveException("Duplicate ZIP entry: " + e.name);
            }
            if (!matchesSelection(e.name, extractAll, normSelected)) continue;
            targets.add(e);
            if (!e.isDirectory) {
                if (e.uncompressedSize > 0L) expectedTotalBytes += e.uncompressedSize;
                if (e.isEncrypted()) anyEncryptedTarget = true;
            }
        }

        if (anyEncryptedTarget && (password == null || password.length == 0)) {
            throw new PasswordRequiredException("Archive requires a password");
        }

        List<File> createdFiles = new ArrayList<>();
        long totalBytesWritten = 0L;
        int extractedCount = 0;

        try (RandomAccessFile raf = new RandomAccessFile(archiveFile, "r")) {
            for (ParsedCdEntry entry : targets) {
                if (cancelHook != null) cancelHook.checkActive();
                File outFile = targetResolver.resolveTargetFile(entry.name, entry.isDirectory);
                if (outFile == null) {
                    continue; // skipped by conflict policy
                }
                if (entry.isDirectory) {
                    if (!outFile.exists() && !outFile.mkdirs() && !outFile.isDirectory()) {
                        throw new IOException("Unable to create directory: " + outFile.getName());
                    }
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
                    throw new IOException("Unable to create parent directory");
                }

                File tempFile = new File(outFile.getParentFile(), outFile.getName() + "." + System.nanoTime() + ".todfiles.tmp");
                try {
                    long remainingBudget = Math.min(maxEntryBytes, Math.max(0L, maxTotalBytes - totalBytesWritten));
                    long written = extractSingleEntryFromRaf(
                            raf, entry, tempFile, password,
                            remainingBudget, maxCompressionRatio, ratioCheckMinBytes, cancelHook
                    );
                    totalBytesWritten += written;
                    boolean existed = outFile.exists();
                    replaceTempFile(tempFile, outFile);
                    if (!existed) createdFiles.add(outFile);
                    extractedCount++;
                    if (progressListener != null) {
                        progressListener.onProgress(extractedCount, totalBytesWritten, expectedTotalBytes, entry.name);
                    }
                } catch (Throwable t) {
                    tempFile.delete();
                    throw t;
                }
            }
            return extractedCount;
        } catch (Throwable t) {
            for (int i = createdFiles.size() - 1; i >= 0; i--) {
                createdFiles.get(i).delete();
            }
            if (t instanceof IOException) throw (IOException) t;
            if (t instanceof RuntimeException) throw (RuntimeException) t;
            throw new IOException(t);
        }
    }

    /**
     * Extracts a single named file entry into targetTempFile.
     */
    public static File extractSingleEntry(
            File archiveFile,
            String entryName,
            File targetTempFile,
            char[] password,
            int maxEntries,
            long maxEntryBytes,
            double maxCompressionRatio,
            long ratioCheckMinBytes,
            CancelHook cancelHook
    ) throws IOException {
        if (archiveFile == null || !archiveFile.isFile()) {
            throw new IOException("Archive not found");
        }
        String normTarget = trimSlashes(entryName.replace('\\', '/'));
        List<ParsedCdEntry> all = parseCentralDirectory(archiveFile, maxEntries);
        ParsedCdEntry match = null;
        for (ParsedCdEntry e : all) {
            if (!e.isDirectory && trimSlashes(e.name.replace('\\', '/')).equals(normTarget)) {
                match = e;
                break;
            }
        }
        if (match == null) {
            throw new IOException("Entry not found: " + entryName);
        }
        if (match.isEncrypted() && (password == null || password.length == 0)) {
            throw new PasswordRequiredException("Archive requires a password");
        }
        File parent = targetTempFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File partial = new File(parent, targetTempFile.getName() + "." + System.nanoTime() + ".todfiles.tmp");
        try (RandomAccessFile raf = new RandomAccessFile(archiveFile, "r")) {
            extractSingleEntryFromRaf(
                    raf, match, partial, password,
                    maxEntryBytes, maxCompressionRatio, ratioCheckMinBytes, cancelHook
            );
            replaceTempFile(partial, targetTempFile);
            return targetTempFile;
        } catch (Throwable t) {
            partial.delete();
            targetTempFile.delete();
            if (t instanceof IOException) throw (IOException) t;
            if (t instanceof RuntimeException) throw (RuntimeException) t;
            throw new IOException(t);
        }
    }

    /**
     * Creates a standard WinZip AE-2 (AES-256 + HMAC-SHA1-80) encrypted ZIP archive into tempZipOut.
     */
    public static void writeAes256Zip(
            List<File> sources,
            File tempZipOut,
            String finalOutputCanonicalPath,
            char[] password,
            int deflateLevel,
            long totalEstimatedBytes,
            ProgressListener progressListener,
            CancelHook cancelHook
    ) throws IOException {
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Password must not be empty");
        }
        File parent = tempZipOut.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Destination directory not accessible");
        }
        String tempCanon = canonicalOrAbs(tempZipOut);
        SecureRandom rng = new SecureRandom();
        List<WrittenEntryMeta> writtenEntries = new ArrayList<>();
        Set<String> visitedDirs = new HashSet<>();
        long[] stats = new long[]{0L, 0L};

        try (RandomAccessFile outRaf = new RandomAccessFile(tempZipOut, "rw")) {
            outRaf.setLength(0L);
            for (File src : sources) {
                writeSourceRecursive(
                        outRaf, src, "", deflateLevel, password, rng,
                        finalOutputCanonicalPath, tempCanon, visitedDirs, writtenEntries,
                        stats, totalEstimatedBytes, progressListener, cancelHook
                );
            }
            if (cancelHook != null) cancelHook.checkActive();

            long cdStartOffset = outRaf.getFilePointer();
            ByteArrayOutputStream cdBuf = new ByteArrayOutputStream(Math.max(256, writtenEntries.size() * 80));
            for (WrittenEntryMeta m : writtenEntries) {
                writeCentralDirectoryHeader(cdBuf, m);
            }
            byte[] cdBytes = cdBuf.toByteArray();
            outRaf.write(cdBytes);
            long cdSize = cdBytes.length;

            if (writtenEntries.size() > 0xFFFF || cdSize > 0xFFFFFFFFL || cdStartOffset > 0xFFFFFFFFL) {
                throw new LimitExceededException("Archive exceeds standard ZIP32 header bounds");
            }
            ByteArrayOutputStream eocd = new ByteArrayOutputStream(22);
            writeLeInt(eocd, END_SIG);
            writeLeShort(eocd, 0);
            writeLeShort(eocd, 0);
            writeLeShort(eocd, writtenEntries.size());
            writeLeShort(eocd, writtenEntries.size());
            writeLeInt(eocd, cdSize);
            writeLeInt(eocd, cdStartOffset);
            writeLeShort(eocd, 0);
            outRaf.write(eocd.toByteArray());
            outRaf.getFD().sync();
        } catch (Throwable t) {
            tempZipOut.delete();
            if (t instanceof IOException) throw (IOException) t;
            if (t instanceof RuntimeException) throw (RuntimeException) t;
            throw new IOException(t);
        }
    }

    private static void writeSourceRecursive(
            RandomAccessFile outRaf,
            File file,
            String basePrefix,
            int deflateLevel,
            char[] password,
            SecureRandom rng,
            String outputCanon,
            String tempCanon,
            Set<String> visitedDirs,
            List<WrittenEntryMeta> writtenEntries,
            long[] stats,
            long totalEstimated,
            ProgressListener progressListener,
            CancelHook cancelHook
    ) throws IOException {
        if (cancelHook != null) cancelHook.checkActive();
        if (file == null || !file.exists()) return;
        if (isLexicallyRestrictedAndroidPath(file.getPath())) return;
        String fileCanon = canonicalOrAbs(file);
        if (fileCanon.equals(outputCanon) || fileCanon.equals(tempCanon)) return;
        if (writtenEntries.size() >= 50_000) {
            throw new LimitExceededException("Maximum entry count exceeded");
        }

        String entryPath = basePrefix.isEmpty() ? file.getName() : basePrefix + "/" + file.getName();
        int[] dosDt = javaToDosTime(file.lastModified());

        if (file.isDirectory()) {
            if (isSymlinkFile(file)) return;
            if (!visitedDirs.add(fileCanon)) return;
            File[] children = file.listFiles();
            if (children == null || children.length == 0) {
                String dirName = entryPath + "/";
                byte[] nameBytes = dirName.getBytes(StandardCharsets.UTF_8);
                long locOffset = outRaf.getFilePointer();
                byte[] emptyExtra = new byte[0];
                writeLocalFileHeader(outRaf, nameBytes, GPBF_UTF8, METHOD_STORE, dosDt[0], dosDt[1], 0L, 0L, 0L, emptyExtra);
                writtenEntries.add(new WrittenEntryMeta(
                        nameBytes, true, GPBF_UTF8, METHOD_STORE, dosDt[0], dosDt[1], 0L, 0L, 0L, locOffset, emptyExtra
                ));
            } else {
                for (File child : children) {
                    writeSourceRecursive(
                            outRaf, child, entryPath, deflateLevel, password, rng,
                            outputCanon, tempCanon, visitedDirs, writtenEntries,
                            stats, totalEstimated, progressListener, cancelHook
                    );
                }
            }
            return;
        }

        if (!file.isFile()) return;
        long uncompressedSize = file.length();
        if (uncompressedSize > 0xFFFFFFFFL) {
            throw new LimitExceededException("Single file exceeds 4 GiB ZIP32 limit");
        }

        int actualMethod = (deflateLevel == Deflater.NO_COMPRESSION || uncompressedSize == 0L)
                ? METHOD_STORE
                : METHOD_DEFLATE;
        byte[] aeExtra = buildWinZipAeExtraField(2, 3, actualMethod);
        byte[] nameBytes = entryPath.getBytes(StandardCharsets.UTF_8);
        int gpbf = GPBF_ENCRYPTED | GPBF_UTF8;

        long locOffset = outRaf.getFilePointer();
        writeLocalFileHeader(outRaf, nameBytes, gpbf, METHOD_WINZIP_AES, dosDt[0], dosDt[1], 0L, 0L, uncompressedSize, aeExtra);
        long payloadStart = outRaf.getFilePointer();

        byte[] salt = new byte[16];
        rng.nextBytes(salt);
        byte[] derived = null;
        byte[] aesKey = null;
        byte[] hmacKey = null;

        try {
            derived = deriveWinZipKeys(password, salt, 32);
            aesKey = Arrays.copyOfRange(derived, 0, 32);
            hmacKey = Arrays.copyOfRange(derived, 32, 64);
            byte[] pwVerify = Arrays.copyOfRange(derived, 64, 66);

            outRaf.write(salt);
            outRaf.write(pwVerify);

            WinZipAesCtrCipher ctr = new WinZipAesCtrCipher(aesKey);
            Mac hmac = Mac.getInstance("HmacSHA1");
            hmac.init(new SecretKeySpec(hmacKey, "HmacSHA1"));

            byte[] inBuf = new byte[IO_BUF_SIZE];
            long rawReadTotal = 0L;

            if (actualMethod == METHOD_STORE) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(file), IO_BUF_SIZE)) {
                    int r;
                    while ((r = in.read(inBuf)) != -1) {
                        if (cancelHook != null) cancelHook.checkActive();
                        ctr.processInPlace(inBuf, 0, r);
                        hmac.update(inBuf, 0, r);
                        outRaf.write(inBuf, 0, r);
                        rawReadTotal += r;
                        stats[1] += r;
                    }
                }
            } else {
                Deflater deflater = new Deflater(deflateLevel, true);
                byte[] compBuf = new byte[IO_BUF_SIZE];
                try (InputStream in = new BufferedInputStream(new FileInputStream(file), IO_BUF_SIZE)) {
                    int r;
                    while ((r = in.read(inBuf)) != -1) {
                        if (cancelHook != null) cancelHook.checkActive();
                        rawReadTotal += r;
                        stats[1] += r;
                        deflater.setInput(inBuf, 0, r);
                        while (!deflater.needsInput()) {
                            int deflated = deflater.deflate(compBuf, 0, compBuf.length);
                            if (deflated > 0) {
                                ctr.processInPlace(compBuf, 0, deflated);
                                hmac.update(compBuf, 0, deflated);
                                outRaf.write(compBuf, 0, deflated);
                            }
                        }
                    }
                    deflater.finish();
                    while (!deflater.finished()) {
                        int deflated = deflater.deflate(compBuf, 0, compBuf.length);
                        if (deflated > 0) {
                            ctr.processInPlace(compBuf, 0, deflated);
                            hmac.update(compBuf, 0, deflated);
                            outRaf.write(compBuf, 0, deflated);
                        }
                    }
                } finally {
                    deflater.end();
                }
            }

            byte[] fullMac = hmac.doFinal();
            outRaf.write(fullMac, 0, HMAC_AUTH_LEN);
            long payloadEnd = outRaf.getFilePointer();
            long compressedSize = payloadEnd - payloadStart;
            if (compressedSize > 0xFFFFFFFFL) {
                throw new LimitExceededException("Compressed entry exceeds 4 GiB");
            }

            outRaf.seek(locOffset + 18L);
            writeLeIntRaf(outRaf, compressedSize);
            writeLeIntRaf(outRaf, rawReadTotal);
            outRaf.seek(payloadEnd);

            writtenEntries.add(new WrittenEntryMeta(
                    nameBytes, false, gpbf, METHOD_WINZIP_AES,
                    dosDt[0], dosDt[1], 0L, compressedSize, rawReadTotal, locOffset, aeExtra
            ));

            stats[0]++;
            if (progressListener != null) {
                progressListener.onProgress((int) stats[0], stats[1], totalEstimated, entryPath);
            }
        } catch (GeneralSecurityException gse) {
            throw new IOException("AES encryption initialization failed", gse);
        } finally {
            zeroBytes(derived);
            zeroBytes(aesKey);
            zeroBytes(hmacKey);
        }
    }

    private static long extractSingleEntryFromRaf(
            RandomAccessFile raf,
            ParsedCdEntry entry,
            File outTempFile,
            char[] password,
            long maxAllowedBytes,
            double maxRatio,
            long ratioMinBytes,
            CancelHook cancelHook
    ) throws IOException {
        raf.seek(entry.localHeaderOffset);
        long sig = readLeInt(raf);
        if (sig != LOC_SIG) {
            throw new IOException("Invalid ZIP local header signature");
        }
        raf.skipBytes(2);
        int locGpbf = readLeShort(raf);
        int locMethod = readLeShort(raf);
        raf.skipBytes(16);
        int nameLen = readLeShort(raf);
        int extraLen = readLeShort(raf);
        raf.skipBytes(nameLen);

        int aesVendorVersion = entry.aesVendorVersion;
        int aesStrength = entry.aesStrength;
        int actualMethod = entry.actualMethod;
        if (extraLen > 0) {
            byte[] locExtra = new byte[extraLen];
            raf.readFully(locExtra);
            if (locMethod == METHOD_WINZIP_AES || entry.compressionMethod == METHOD_WINZIP_AES) {
                int[] parsedAe = parseWinZipAeExtra(locExtra);
                if (parsedAe != null) {
                    aesVendorVersion = parsedAe[0];
                    aesStrength = parsedAe[1];
                    actualMethod = parsedAe[2];
                }
            }
        }

        long dataOffset = raf.getFilePointer();
        int effectiveMethod = entry.compressionMethod;
        boolean encrypted = entry.isEncrypted() || (locGpbf & GPBF_ENCRYPTED) != 0;

        if (!encrypted) {
            return streamDecompressPlain(
                    raf, dataOffset, entry.compressedSize, effectiveMethod, entry.crc32,
                    true, outTempFile, maxAllowedBytes, maxRatio, ratioMinBytes, cancelHook
            );
        }

        if (password == null || password.length == 0) {
            throw new PasswordRequiredException("Archive requires a password");
        }

        try {
            if (effectiveMethod == METHOD_WINZIP_AES) {
                return decryptAndDecompressWinZipAe(
                        raf, dataOffset, entry.compressedSize, entry.crc32,
                        aesVendorVersion, aesStrength, actualMethod,
                        password, outTempFile, maxAllowedBytes, maxRatio, ratioMinBytes, cancelHook
                );
            }
            return decryptAndDecompressZipCrypto(
                    raf, dataOffset, entry.compressedSize, entry.gpbf, entry.dosTime, entry.crc32,
                    effectiveMethod, password, outTempFile, maxAllowedBytes, maxRatio, ratioMinBytes, cancelHook
            );
        } catch (GeneralSecurityException gse) {
            throw new IOException("Decryption error", gse);
        }
    }

    private static long decryptAndDecompressWinZipAe(
            RandomAccessFile raf,
            long dataOffset,
            long totalCompSize,
            long expectedCrc32,
            int vendorVersion,
            int strength,
            int actualMethod,
            char[] password,
            File outTempFile,
            long maxAllowedBytes,
            double maxRatio,
            long ratioMinBytes,
            CancelHook cancelHook
    ) throws IOException, GeneralSecurityException {
        int keyLen;
        int saltLen;
        switch (strength) {
            case 1: keyLen = 16; saltLen = 8; break;
            case 2: keyLen = 24; saltLen = 12; break;
            case 3: keyLen = 32; saltLen = 16; break;
            default: throw new IOException("Unsupported WinZip AES strength: " + strength);
        }
        long overhead = saltLen + PW_VERIFY_LEN + HMAC_AUTH_LEN;
        if (totalCompSize < overhead) {
            throw new IOException("Corrupted WinZip AES entry");
        }
        long cipherLen = totalCompSize - overhead;

        raf.seek(dataOffset);
        byte[] salt = new byte[saltLen];
        raf.readFully(salt);
        byte[] filePwVerify = new byte[PW_VERIFY_LEN];
        raf.readFully(filePwVerify);

        byte[] derived = null;
        byte[] aesKey = null;
        byte[] hmacKey = null;
        Inflater inflater = null;

        try {
            derived = deriveWinZipKeys(password, salt, keyLen);
            aesKey = Arrays.copyOfRange(derived, 0, keyLen);
            hmacKey = Arrays.copyOfRange(derived, keyLen, keyLen * 2);
            byte[] calcPwVerify = Arrays.copyOfRange(derived, keyLen * 2, keyLen * 2 + 2);

            if (!MessageDigest.isEqual(filePwVerify, calcPwVerify)) {
                throw new WrongPasswordException("Incorrect archive password");
            }

            WinZipAesCtrCipher ctr = new WinZipAesCtrCipher(aesKey);
            Mac hmac = Mac.getInstance("HmacSHA1");
            hmac.init(new SecretKeySpec(hmacKey, "HmacSHA1"));
            CRC32 crc = new CRC32();

            byte[] cipherBuf = new byte[IO_BUF_SIZE];
            byte[] outBuf = new byte[IO_BUF_SIZE];
            long remainingCipher = cipherLen;
            long writtenPlain = 0L;

            if (actualMethod == METHOD_DEFLATE) {
                inflater = new Inflater(true);
            } else if (actualMethod != METHOD_STORE) {
                throw new IOException("Unsupported inner compression method: " + actualMethod);
            }

            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outTempFile), IO_BUF_SIZE)) {
                while (remainingCipher > 0L) {
                    if (cancelHook != null) cancelHook.checkActive();
                    int toRead = (int) Math.min(cipherBuf.length, remainingCipher);
                    int r = raf.read(cipherBuf, 0, toRead);
                    if (r < 0) throw new EOFException("Unexpected EOF in AES ZIP entry");
                    remainingCipher -= r;

                    hmac.update(cipherBuf, 0, r);
                    ctr.processInPlace(cipherBuf, 0, r);

                    if (actualMethod == METHOD_STORE) {
                        writtenPlain = writeCheckedPlain(
                                out, crc, cipherBuf, 0, r, writtenPlain, totalCompSize, maxAllowedBytes, maxRatio, ratioMinBytes
                        );
                    } else {
                        inflater.setInput(cipherBuf, 0, r);
                        while (!inflater.needsInput() && !inflater.finished()) {
                            int n;
                            try {
                                n = inflater.inflate(outBuf);
                            } catch (DataFormatException dfe) {
                                throw new WrongPasswordException("Incorrect archive password");
                            }
                            if (n == 0) break;
                            writtenPlain = writeCheckedPlain(
                                    out, crc, outBuf, 0, n, writtenPlain, totalCompSize, maxAllowedBytes, maxRatio, ratioMinBytes
                            );
                        }
                    }
                }
                if (inflater != null) {
                    while (!inflater.finished()) {
                        int n;
                        try {
                            n = inflater.inflate(outBuf);
                        } catch (DataFormatException dfe) {
                            throw new WrongPasswordException("Incorrect archive password");
                        }
                        if (n <= 0) break;
                        writtenPlain = writeCheckedPlain(
                                out, crc, outBuf, 0, n, writtenPlain, totalCompSize, maxAllowedBytes, maxRatio, ratioMinBytes
                        );
                    }
                }
                out.flush();
            }

            byte[] expectedAuth = new byte[HMAC_AUTH_LEN];
            raf.readFully(expectedAuth);
            byte[] actualAuthFull = hmac.doFinal();
            byte[] actualAuth10 = Arrays.copyOf(actualAuthFull, HMAC_AUTH_LEN);
            if (!MessageDigest.isEqual(expectedAuth, actualAuth10)) {
                throw new WrongPasswordException("HMAC authentication failed");
            }
            if (vendorVersion == 1 && expectedCrc32 != 0L && (crc.getValue() & 0xFFFFFFFFL) != (expectedCrc32 & 0xFFFFFFFFL)) {
                throw new WrongPasswordException("CRC mismatch in AE-1 entry");
            }
            return writtenPlain;
        } finally {
            if (inflater != null) inflater.end();
            zeroBytes(derived);
            zeroBytes(aesKey);
            zeroBytes(hmacKey);
        }
    }

    private static long decryptAndDecompressZipCrypto(
            RandomAccessFile raf,
            long dataOffset,
            long totalCompSize,
            int gpbf,
            int dosTime,
            long expectedCrc32,
            int method,
            char[] password,
            File outTempFile,
            long maxAllowedBytes,
            double maxRatio,
            long ratioMinBytes,
            CancelHook cancelHook
    ) throws IOException {
        if (totalCompSize < 12L) {
            throw new IOException("Corrupted ZipCrypto entry");
        }
        raf.seek(dataOffset);
        byte[] pwBytes = new String(password).getBytes(StandardCharsets.UTF_8);
        ZipCryptoState crypto = new ZipCryptoState();
        try {
            crypto.initKeys(pwBytes);
            byte[] header = new byte[12];
            raf.readFully(header);
            for (int i = 0; i < 12; i++) {
                int plain = (header[i] & 0xFF) ^ crypto.decryptByte();
                crypto.updateKeys((byte) plain);
                header[i] = (byte) plain;
            }
            int checkExpected = ((gpbf & GPBF_DATA_DESCRIPTOR) != 0)
                    ? ((dosTime >>> 8) & 0xFF)
                    : (int) ((expectedCrc32 >>> 24) & 0xFF);
            if ((header[11] & 0xFF) != checkExpected) {
                throw new WrongPasswordException("Incorrect archive password");
            }

            long remaining = totalCompSize - 12L;
            byte[] buf = new byte[IO_BUF_SIZE];
            byte[] outBuf = new byte[IO_BUF_SIZE];
            CRC32 crc = new CRC32();
            long writtenPlain = 0L;
            Inflater inflater = (method == METHOD_DEFLATE) ? new Inflater(true) : null;
            if (method != METHOD_STORE && method != METHOD_DEFLATE) {
                throw new IOException("Unsupported compression method: " + method);
            }

            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outTempFile), IO_BUF_SIZE)) {
                while (remaining > 0L) {
                    if (cancelHook != null) cancelHook.checkActive();
                    int toRead = (int) Math.min(buf.length, remaining);
                    int r = raf.read(buf, 0, toRead);
                    if (r < 0) throw new EOFException("Unexpected EOF in ZipCrypto entry");
                    remaining -= r;
                    for (int i = 0; i < r; i++) {
                        int plain = (buf[i] & 0xFF) ^ crypto.decryptByte();
                        crypto.updateKeys((byte) plain);
                        buf[i] = (byte) plain;
                    }
                    if (method == METHOD_STORE) {
                        writtenPlain = writeCheckedPlain(
                                out, crc, buf, 0, r, writtenPlain, totalCompSize, maxAllowedBytes, maxRatio, ratioMinBytes
                        );
                    } else {
                        inflater.setInput(buf, 0, r);
                        while (!inflater.needsInput() && !inflater.finished()) {
                            int n;
                            try {
                                n = inflater.inflate(outBuf);
                            } catch (DataFormatException dfe) {
                                throw new WrongPasswordException("Incorrect archive password");
                            }
                            if (n == 0) break;
                            writtenPlain = writeCheckedPlain(
                                    out, crc, outBuf, 0, n, writtenPlain, totalCompSize, maxAllowedBytes, maxRatio, ratioMinBytes
                            );
                        }
                    }
                }
                if (inflater != null) {
                    while (!inflater.finished()) {
                        int n;
                        try {
                            n = inflater.inflate(outBuf);
                        } catch (DataFormatException dfe) {
                            throw new WrongPasswordException("Incorrect archive password");
                        }
                        if (n <= 0) break;
                        writtenPlain = writeCheckedPlain(
                                out, crc, outBuf, 0, n, writtenPlain, totalCompSize, maxAllowedBytes, maxRatio, ratioMinBytes
                        );
                    }
                }
                out.flush();
            } finally {
                if (inflater != null) inflater.end();
            }

            if ((crc.getValue() & 0xFFFFFFFFL) != (expectedCrc32 & 0xFFFFFFFFL)) {
                throw new WrongPasswordException("Incorrect archive password");
            }
            return writtenPlain;
        } finally {
            zeroBytes(pwBytes);
        }
    }

    private static long streamDecompressPlain(
            RandomAccessFile raf,
            long dataOffset,
            long compSize,
            int method,
            long expectedCrc32,
            boolean verifyCrc,
            File outTempFile,
            long maxAllowedBytes,
            double maxRatio,
            long ratioMinBytes,
            CancelHook cancelHook
    ) throws IOException {
        raf.seek(dataOffset);
        byte[] buf = new byte[IO_BUF_SIZE];
        byte[] outBuf = new byte[IO_BUF_SIZE];
        CRC32 crc = new CRC32();
        long remaining = compSize;
        long writtenPlain = 0L;
        Inflater inflater = (method == METHOD_DEFLATE) ? new Inflater(true) : null;
        if (method != METHOD_STORE && method != METHOD_DEFLATE) {
            throw new IOException("Unsupported compression method: " + method);
        }
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outTempFile), IO_BUF_SIZE)) {
            while (remaining > 0L) {
                if (cancelHook != null) cancelHook.checkActive();
                int toRead = (int) Math.min(buf.length, remaining);
                int r = raf.read(buf, 0, toRead);
                if (r < 0) throw new EOFException("Unexpected EOF in ZIP entry");
                remaining -= r;
                if (method == METHOD_STORE) {
                    writtenPlain = writeCheckedPlain(
                            out, crc, buf, 0, r, writtenPlain, compSize, maxAllowedBytes, maxRatio, ratioMinBytes
                    );
                } else {
                    inflater.setInput(buf, 0, r);
                    while (!inflater.needsInput() && !inflater.finished()) {
                        int n;
                        try {
                            n = inflater.inflate(outBuf);
                        } catch (DataFormatException dfe) {
                            throw new IOException("Corrupted DEFLATE stream", dfe);
                        }
                        if (n == 0) break;
                        writtenPlain = writeCheckedPlain(
                                out, crc, outBuf, 0, n, writtenPlain, compSize, maxAllowedBytes, maxRatio, ratioMinBytes
                        );
                    }
                }
            }
            if (inflater != null) {
                while (!inflater.finished()) {
                    int n;
                    try {
                        n = inflater.inflate(outBuf);
                    } catch (DataFormatException dfe) {
                        throw new IOException("Corrupted DEFLATE stream", dfe);
                    }
                    if (n <= 0) break;
                    writtenPlain = writeCheckedPlain(
                            out, crc, outBuf, 0, n, writtenPlain, compSize, maxAllowedBytes, maxRatio, ratioMinBytes
                    );
                }
            }
            out.flush();
        } finally {
            if (inflater != null) inflater.end();
        }
        if (verifyCrc && (crc.getValue() & 0xFFFFFFFFL) != (expectedCrc32 & 0xFFFFFFFFL)) {
            throw new IOException("CRC32 verification failed");
        }
        return writtenPlain;
    }

    private static long writeCheckedPlain(
            OutputStream out,
            CRC32 crc,
            byte[] data,
            int off,
            int len,
            long currentWritten,
            long compSize,
            long maxAllowedBytes,
            double maxRatio,
            long ratioMinBytes
    ) throws IOException {
        if (maxAllowedBytes - currentWritten < len) {
            throw new LimitExceededException("Archive extraction byte limit exceeded");
        }
        long nextWritten = currentWritten + len;
        if (compSize > 0L && nextWritten >= ratioMinBytes) {
            double ratio = (double) nextWritten / (double) compSize;
            if (ratio > maxRatio) {
                throw new LimitExceededException("Compression ratio limit exceeded");
            }
        }
        crc.update(data, off, len);
        out.write(data, off, len);
        return nextWritten;
    }

    private static byte[] deriveWinZipKeys(char[] password, byte[] salt, int keyLenBytes) throws GeneralSecurityException {
        int totalBits = (keyLenBytes * 2 + PW_VERIFY_LEN) * 8;
        PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, totalBits);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            return skf.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static final class WinZipAesCtrCipher {
        private final Cipher ecb;
        private final byte[] counter = new byte[16];
        private final byte[] keystream = new byte[16];
        private int ksIndex = 16;

        WinZipAesCtrCipher(byte[] aesKey) throws GeneralSecurityException {
            this.ecb = Cipher.getInstance("AES/ECB/NoPadding");
            this.ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"));
        }

        void processInPlace(byte[] buf, int off, int len) throws GeneralSecurityException {
            int end = off + len;
            for (int i = off; i < end; i++) {
                if (ksIndex >= 16) {
                    incrementLittleEndianCounter();
                    ecb.doFinal(counter, 0, 16, keystream, 0);
                    ksIndex = 0;
                }
                buf[i] = (byte) (buf[i] ^ keystream[ksIndex++]);
            }
        }

        private void incrementLittleEndianCounter() {
            for (int i = 0; i < 16; i++) {
                int next = (counter[i] & 0xFF) + 1;
                counter[i] = (byte) next;
                if ((next & 0x100) == 0) break;
            }
        }
    }

    private static final class ZipCryptoState {
        private static final int[] CRC_TABLE = new int[256];
        static {
            for (int i = 0; i < 256; i++) {
                int r = i;
                for (int j = 0; j < 8; j++) {
                    r = ((r & 1) == 1) ? ((r >>> 1) ^ 0xEDB88320) : (r >>> 1);
                }
                CRC_TABLE[i] = r;
            }
        }

        private int k0 = 0x12345678;
        private int k1 = 0x23457689 - 0x0000FD00; // exact 0x23456789 below
        private int k2 = 0x34567890;

        ZipCryptoState() {
            k0 = 0x12345678;
            k1 = 0x23456789;
            k2 = 0x34567890;
        }

        void initKeys(byte[] pw) {
            for (byte b : pw) {
                updateKeys(b);
            }
        }

        void updateKeys(byte b) {
            k0 = crc32Step(k0, b);
            k1 = (k1 + (k0 & 0xFF)) * 134775813 + 1;
            k2 = crc32Step(k2, (byte) (k1 >>> 24));
        }

        int decryptByte() {
            int temp = (k2 & 0xFFFF) | 2;
            return ((temp * (temp ^ 1)) >>> 8) & 0xFF;
        }

        private static int crc32Step(int crc, byte b) {
            return (crc >>> 8) ^ CRC_TABLE[(crc ^ b) & 0xFF];
        }
    }

    private static List<ParsedCdEntry> parseCentralDirectory(File zipFile, int maxEntries) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(zipFile, "r")) {
            long fileLen = raf.length();
            if (fileLen < 22L) throw new IOException("File too short to be a ZIP archive");
            int scanSize = (int) Math.min(fileLen, MAX_EOCD_SEARCH);
            long scanStart = fileLen - scanSize;
            raf.seek(scanStart);
            byte[] tail = new byte[scanSize];
            raf.readFully(tail);

            int eocdPos = -1;
            for (int i = scanSize - 22; i >= 0; i--) {
                if ((tail[i] & 0xFF) == 0x50 &&
                        (tail[i + 1] & 0xFF) == 0x4b &&
                        (tail[i + 2] & 0xFF) == 0x05 &&
                        (tail[i + 3] & 0xFF) == 0x06) {
                    eocdPos = i;
                    break;
                }
            }
            if (eocdPos < 0) throw new IOException("EOCD signature not found");

            int totalEntries = readLeShortArr(tail, eocdPos + 10);
            long cdSize = readLeIntArr(tail, eocdPos + 12);
            long cdOffset = readLeIntArr(tail, eocdPos + 16);

            if (totalEntries > maxEntries) {
                throw new LimitExceededException("Archive exceeds maximum entry count");
            }
            if (cdOffset < 0L || cdOffset + cdSize > fileLen) {
                throw new IOException("Invalid Central Directory bounds");
            }

            raf.seek(cdOffset);
            List<ParsedCdEntry> result = new ArrayList<>(Math.min(totalEntries, 4096));
            for (int i = 0; i < totalEntries; i++) {
                long sig = readLeInt(raf);
                if (sig != CEN_SIG) break;
                raf.skipBytes(4);
                int gpbf = readLeShort(raf);
                int method = readLeShort(raf);
                int dosTime = readLeShort(raf);
                int dosDate = readLeShort(raf);
                long crc32 = readLeInt(raf);
                long compSize = readLeInt(raf);
                long uncompSize = readLeInt(raf);
                int nameLen = readLeShort(raf);
                int extraLen = readLeShort(raf);
                int commentLen = readLeShort(raf);
                raf.skipBytes(8);
                long locOffset = readLeInt(raf);

                byte[] nameBytes = new byte[nameLen];
                raf.readFully(nameBytes);
                String name = ((gpbf & GPBF_UTF8) != 0)
                        ? new String(nameBytes, StandardCharsets.UTF_8)
                        : new String(nameBytes, StandardCharsets.ISO_8859_1);

                int aesVendorVer = 2;
                int aesStrength = 3;
                int actualMethod = method;

                if (extraLen > 0) {
                    byte[] extra = new byte[extraLen];
                    raf.readFully(extra);
                    if (method == METHOD_WINZIP_AES) {
                        int[] ae = parseWinZipAeExtra(extra);
                        if (ae != null) {
                            aesVendorVer = ae[0];
                            aesStrength = ae[1];
                            actualMethod = ae[2];
                        }
                    }
                    long[] z64 = parseZip64Extra(extra, uncompSize == 0xFFFFFFFFL, compSize == 0xFFFFFFFFL, locOffset == 0xFFFFFFFFL);
                    if (z64 != null) {
                        if (z64[0] >= 0L) uncompSize = z64[0];
                        if (z64[1] >= 0L) compSize = z64[1];
                        if (z64[2] >= 0L) locOffset = z64[2];
                    }
                }
                if (commentLen > 0) raf.skipBytes(commentLen);

                boolean isDir = name.endsWith("/") || name.endsWith("\\");
                result.add(new ParsedCdEntry(
                        name, isDir, gpbf, method, dosTime, dosDate,
                        crc32, compSize, uncompSize, locOffset,
                        aesVendorVer, aesStrength, actualMethod
                ));
            }
            return result;
        }
    }

    private static void validateEntryPathSafety(String rawName, int maxDepth) throws UnsafeArchiveException {
        if (rawName == null || rawName.isEmpty()) {
            throw new UnsafeArchiveException("Empty entry name");
        }
        for (int i = 0; i < rawName.length(); i++) {
            if (rawName.charAt(i) < 32) {
                throw new UnsafeArchiveException("Control character in entry name");
            }
        }
        String unified = rawName.replace('\\', '/');
        if (unified.startsWith("/")) {
            throw new UnsafeArchiveException("Absolute entry path rejected");
        }
        String[] parts = unified.split("/");
        int depth = 0;
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (p.equals(".") || p.equals("..") || p.contains(":")) {
                throw new UnsafeArchiveException("Unsafe path traversal segment: " + p);
            }
            depth++;
        }
        if (depth > maxDepth) {
            throw new UnsafeArchiveException("Entry exceeds max directory depth");
        }
        if (isLexicallyRestrictedAndroidPath(unified)) {
            throw new UnsafeArchiveException("Restricted Android path rejected");
        }
    }

    private static boolean isLexicallyRestrictedAndroidPath(String path) {
        String[] segs = path.replace('\\', '/').toLowerCase(Locale.ROOT).split("/");
        for (int i = 0; i < segs.length - 1; i++) {
            if ("android".equals(segs[i]) && ("data".equals(segs[i + 1]) || "obb".equals(segs[i + 1]))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSymlinkFile(File file) {
        try {
            File parent = file.getParentFile();
            File check = (parent == null) ? file : new File(parent.getCanonicalFile(), file.getName());
            return !check.getCanonicalFile().equals(check.getAbsoluteFile());
        } catch (IOException e) {
            return true;
        }
    }

    private static void replaceTempFile(File temp, File dest) throws IOException {
        if (dest.exists() && !dest.delete()) {
            throw new IOException("Unable to overwrite destination: " + dest.getName());
        }
        if (!temp.renameTo(dest)) {
            throw new IOException("Atomic rename failed for: " + dest.getName());
        }
    }

    private static int[] parseWinZipAeExtra(byte[] extra) {
        int pos = 0;
        while (pos + 4 <= extra.length) {
            int headerId = readLeShortArr(extra, pos);
            int dataSize = readLeShortArr(extra, pos + 2);
            pos += 4;
            if (pos + dataSize > extra.length) break;
            if (headerId == EXTRA_WINZIP_AES && dataSize >= 7) {
                int vendorVer = readLeShortArr(extra, pos);
                int strength = extra[pos + 4] & 0xFF;
                int actualMethod = readLeShortArr(extra, pos + 5);
                return new int[]{vendorVer, strength, actualMethod};
            }
            pos += dataSize;
        }
        return null;
    }

    private static long[] parseZip64Extra(byte[] extra, boolean needUncomp, boolean needComp, boolean needOffset) {
        if (!needUncomp && !needComp && !needOffset) return null;
        int pos = 0;
        while (pos + 4 <= extra.length) {
            int headerId = readLeShortArr(extra, pos);
            int dataSize = readLeShortArr(extra, pos + 2);
            pos += 4;
            if (pos + dataSize > extra.length) break;
            if (headerId == EXTRA_ZIP64) {
                long[] out = new long[]{-1L, -1L, -1L};
                int cursor = pos;
                int limit = pos + dataSize;
                if (needUncomp && cursor + 8 <= limit) {
                    out[0] = readLeLongArr(extra, cursor);
                    cursor += 8;
                }
                if (needComp && cursor + 8 <= limit) {
                    out[1] = readLeLongArr(extra, cursor);
                    cursor += 8;
                }
                if (needOffset && cursor + 8 <= limit) {
                    out[2] = readLeLongArr(extra, cursor);
                }
                return out;
            }
            pos += dataSize;
        }
        return null;
    }

    private static byte[] buildWinZipAeExtraField(int vendorVersion, int strength, int actualMethod) {
        byte[] extra = new byte[11];
        extra[0] = 0x01;
        extra[1] = (byte) 0x99;
        extra[2] = 7;
        extra[3] = 0;
        extra[4] = (byte) (vendorVersion & 0xFF);
        extra[5] = (byte) ((vendorVersion >>> 8) & 0xFF);
        extra[6] = 'A';
        extra[7] = 'E';
        extra[8] = (byte) (strength & 0xFF);
        extra[9] = (byte) (actualMethod & 0xFF);
        extra[10] = (byte) ((actualMethod >>> 8) & 0xFF);
        return extra;
    }

    private static void writeLocalFileHeader(
            RandomAccessFile raf,
            byte[] nameBytes,
            int gpbf,
            int method,
            int dosTime,
            int dosDate,
            long crc32,
            long compSize,
            long uncompSize,
            byte[] extra
    ) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(30 + nameBytes.length + extra.length);
        writeLeInt(bos, LOC_SIG);
        writeLeShort(bos, method == METHOD_WINZIP_AES ? 51 : 20);
        writeLeShort(bos, gpbf);
        writeLeShort(bos, method);
        writeLeShort(bos, dosTime);
        writeLeShort(bos, dosDate);
        writeLeInt(bos, crc32);
        writeLeInt(bos, compSize);
        writeLeInt(bos, uncompSize);
        writeLeShort(bos, nameBytes.length);
        writeLeShort(bos, extra.length);
        bos.write(nameBytes);
        bos.write(extra);
        raf.write(bos.toByteArray());
    }

    private static void writeCentralDirectoryHeader(ByteArrayOutputStream bos, WrittenEntryMeta m) throws IOException {
        writeLeInt(bos, CEN_SIG);
        writeLeShort(bos, 51);
        writeLeShort(bos, m.method == METHOD_WINZIP_AES ? 51 : 20);
        writeLeShort(bos, m.gpbf);
        writeLeShort(bos, m.method);
        writeLeShort(bos, m.dosTime);
        writeLeShort(bos, m.dosDate);
        writeLeInt(bos, m.crc32);
        writeLeInt(bos, m.compressedSize);
        writeLeInt(bos, m.uncompressedSize);
        writeLeShort(bos, m.nameBytes.length);
        writeLeShort(bos, m.extraField.length);
        writeLeShort(bos, 0);
        writeLeShort(bos, 0);
        writeLeShort(bos, 0);
        writeLeInt(bos, m.isDirectory ? 0x10L : 0L);
        writeLeInt(bos, m.localHeaderOffset);
        bos.write(m.nameBytes);
        bos.write(m.extraField);
    }

    private static boolean matchesSelection(String entryName, boolean extractAll, List<String> normSelected) {
        if (extractAll) return true;
        String norm = trimSlashes(entryName.replace('\\', '/'));
        for (String sel : normSelected) {
            if (norm.equals(sel) || norm.startsWith(sel + "/")) return true;
        }
        return false;
    }

    private static String canonicalOrAbs(File f) {
        try {
            return f.getCanonicalPath();
        } catch (IOException e) {
            return f.getAbsolutePath();
        }
    }

    private static String trimSlashes(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) == '/') start++;
        while (end > start && s.charAt(end - 1) == '/') end--;
        return s.substring(start, end);
    }

    private static String stripTrailingSlashes(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '/') end--;
        return s.substring(0, end);
    }

    private static int[] javaToDosTime(long javaTimeMs) {
        if (javaTimeMs <= 0L) return new int[]{0, (1 << 5) | 1};
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(javaTimeMs);
        int year = cal.get(Calendar.YEAR);
        if (year < 1980) return new int[]{0, (1 << 5) | 1};
        int dosDate = ((year - 1980) << 9)
                | ((cal.get(Calendar.MONTH) + 1) << 5)
                | cal.get(Calendar.DAY_OF_MONTH);
        int dosTime = (cal.get(Calendar.HOUR_OF_DAY) << 11)
                | (cal.get(Calendar.MINUTE) << 5)
                | (cal.get(Calendar.SECOND) >> 1);
        return new int[]{dosTime & 0xFFFF, dosDate & 0xFFFF};
    }

    private static long dosToJavaTime(int dosDate, int dosTime) {
        if (dosDate <= 0) return 0L;
        Calendar cal = Calendar.getInstance();
        cal.set(
                ((dosDate >>> 9) & 0x7F) + 1980,
                ((dosDate >>> 5) & 0x0F) - 1,
                dosDate & 0x1F,
                (dosTime >>> 11) & 0x1F,
                (dosTime >>> 5) & 0x3F,
                (dosTime & 0x1F) << 1
        );
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static void zeroBytes(byte[] arr) {
        if (arr != null) Arrays.fill(arr, (byte) 0);
    }

    private static int readLeShort(RandomAccessFile raf) throws IOException {
        int b0 = raf.read();
        int b1 = raf.read();
        if ((b0 | b1) < 0) throw new EOFException();
        return (b0 & 0xFF) | ((b1 & 0xFF) << 8);
    }

    private static long readLeInt(RandomAccessFile raf) throws IOException {
        long b0 = raf.read();
        long b1 = raf.read();
        long b2 = raf.read();
        long b3 = raf.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new EOFException();
        return (b0 & 0xFFL) | ((b1 & 0xFFL) << 8) | ((b2 & 0xFFL) << 16) | ((b3 & 0xFFL) << 24);
    }

    private static int readLeShortArr(byte[] a, int off) {
        return (a[off] & 0xFF) | ((a[off + 1] & 0xFF) << 8);
    }

    private static long readLeIntArr(byte[] a, int off) {
        return (a[off] & 0xFFL)
                | ((a[off + 1] & 0xFFL) << 8)
                | ((a[off + 2] & 0xFFL) << 16)
                | ((a[off + 3] & 0xFFL) << 24);
    }

    private static long readLeLongArr(byte[] a, int off) {
        return readLeIntArr(a, off) | (readLeIntArr(a, off + 4) << 32);
    }

    private static void writeLeShort(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static void writeLeInt(OutputStream out, long v) throws IOException {
        out.write((int) (v & 0xFFL));
        out.write((int) ((v >>> 8) & 0xFFL));
        out.write((int) ((v >>> 16) & 0xFFL));
        out.write((int) ((v >>> 24) & 0xFFL));
    }

    private static void writeLeIntRaf(RandomAccessFile raf, long v) throws IOException {
        raf.write((int) (v & 0xFFL));
        raf.write((int) ((v >>> 8) & 0xFFL));
        raf.write((int) ((v >>> 16) & 0xFFL));
        raf.write((int) ((v >>> 24) & 0xFFL));
    }
}
