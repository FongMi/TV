package com.fongmi.android.tv.utils;

import com.github.catvod.net.Download;
import com.github.catvod.utils.Archive;
import com.github.catvod.utils.Crypto;
import com.github.catvod.utils.Path;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.function.BooleanSupplier;

import okhttp3.Request;
import okio.ByteString;

public final class SubtitleArchive {

    private static final String ZIP = ".zip";
    private static final String CACHE_DIR = "subtitle/";
    private static final int MAX_ENTRIES = 256;
    private static final long MAX_DOWNLOAD_BYTES = 32L * 1024 * 1024;
    private static final long MAX_EXTRACTED_BYTES = 128L * 1024 * 1024;

    public static boolean isZip(String name, String url) {
        return ZIP.equals(getFileExtension(name, url));
    }

    public static boolean isSupported(String name, String url) {
        return !getFileExtension(name, url).isEmpty();
    }

    public static Download createDownload(String name, Request request) {
        return new Download(request, getFile(name, request.url().toString())).maxBytes(MAX_DOWNLOAD_BYTES);
    }

    public static List<File> unzip(File archive, String url, BooleanSupplier canceled) throws IOException {
        return unzip(archive, Path.cache(CACHE_DIR + getKey(url)), canceled);
    }

    static List<File> unzip(File archive, File directory, BooleanSupplier canceled) throws IOException {
        checkCanceled(canceled);
        java.nio.file.Path root = Files.createDirectories(directory.toPath());
        java.nio.file.Path staging = Files.createTempDirectory(root, "extract-");
        List<File> subtitles;
        try {
            subtitles = extractSubtitles(archive, root, staging, canceled);
        } catch (IOException | RuntimeException error) {
            clearAfterFailure(staging.toFile(), error);
            throw error;
        }
        Download.clearCache(staging.toFile());
        return subtitles;
    }

    private static List<File> extractSubtitles(File archive, java.nio.file.Path root, java.nio.file.Path staging, BooleanSupplier canceled) throws IOException {
        File snapshot = Files.copy(archive.toPath(), staging.resolve("subtitle.zip")).toFile();
        checkCanceled(canceled);
        String hash = ByteString.of(Crypto.sha256(snapshot)).hex();
        File published = root.resolve(hash).toFile();
        if (published.isDirectory()) return findSubtitles(published);
        File extracted = Files.createDirectory(staging.resolve("files")).toFile();
        Archive.extractZip(snapshot, extracted, MAX_ENTRIES, MAX_EXTRACTED_BYTES);
        if (findSubtitles(extracted).isEmpty()) return List.of();
        publish(extracted, published, canceled);
        return findSubtitles(published);
    }

    private static void clearAfterFailure(File staging, Exception error) {
        try {
            Download.clearCache(staging);
        } catch (IOException | RuntimeException cleanup) {
            error.addSuppressed(cleanup);
        }
    }

    private static synchronized void publish(File extracted, File published, BooleanSupplier canceled) throws IOException {
        checkCanceled(canceled);
        if (!published.isDirectory()) Path.move(extracted, published);
    }

    private static void checkCanceled(BooleanSupplier canceled) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || canceled.getAsBoolean()) throw new InterruptedIOException();
    }

    private static List<File> findSubtitles(File dir) throws IOException {
        try (var paths = Files.walk(dir.toPath())) {
            return paths.map(java.nio.file.Path::toFile).filter(File::isFile).filter(file -> SubtitleFile.isSubtitle(file.getName())).toList();
        }
    }

    private static String getKey(String url) {
        return Crypto.md5(url);
    }

    private static File getFile(String name, String url) {
        return Path.cache(CACHE_DIR + getKey(url) + getFileExtension(name, url));
    }

    private static String getFileExtension(String name, String url) {
        String file = SubtitleFile.getExtension(name);
        String path = SubtitleFile.getExtension(url);
        if (ZIP.equals(file) || ZIP.equals(path)) return ZIP;
        if (SubtitleFile.isSubtitleExtension(file)) return file;
        return SubtitleFile.isSubtitleExtension(path) ? path : "";
    }
}
