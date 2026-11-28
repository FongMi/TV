package com.fongmi.android.tv.player.subtitle;

import android.util.Log;

import androidx.media3.common.text.SubtitleContent;

import com.github.catvod.utils.Path;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;

final class SubtitleTranslationCache {

    private static final String TAG = "TV-SubtitleCache";
    private static final int MAX_FILES = 32;
    private static final long MAX_FILE_BYTES = 4 * 1024 * 1024;

    private final File directory;

    SubtitleTranslationCache(File directory) {
        this.directory = directory;
    }

    boolean restore(String key, String suffix, File output) {
        File cached = new File(directory, key + suffix);
        if (!cached.isFile() || cached.length() == 0 || cached.length() > MAX_FILE_BYTES) return false;
        try {
            Files.copy(cached.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING);
            cached.setLastModified(System.currentTimeMillis());
            return true;
        } catch (IOException e) {
            if (cached.isFile()) Log.w(TAG, "Could not read translated subtitles", e);
            return false;
        }
    }

    void remember(String key, String suffix, File output, TranslationCancellation cancellation) {
        if (output.length() > MAX_FILE_BYTES) return;
        File partial = null;
        try {
            Files.createDirectories(directory.toPath());
            partial = File.createTempFile("translation-", ".tmp", directory);
            Files.copy(output.toPath(), partial.toPath(), StandardCopyOption.REPLACE_EXISTING);
            cancellation.check();
            Path.move(partial, new File(directory, key + suffix));
            trim();
        } catch (IOException e) {
            if (!(e instanceof InterruptedIOException)) Log.w(TAG, "Could not keep translated subtitles", e);
        } finally {
            if (partial != null) partial.delete();
        }
    }

    private void trim() {
        File[] files = directory.listFiles((ignored, name) -> name.endsWith(".ass") || name.endsWith(".vtt"));
        if (files == null || files.length <= MAX_FILES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        for (int i = 0; i < files.length - MAX_FILES; i++) files[i].delete();
    }

    static String hash(String... values) {
        Hasher hasher = Hashing.sha256().newHasher();
        for (String value : values) putString(hasher, value);
        return hasher.hash().toString();
    }

    static String hash(byte[] bytes) {
        return Hashing.sha256().hashBytes(bytes).toString();
    }

    static String hash(File file) throws IOException {
        return com.google.common.io.Files.asByteSource(file).hash(Hashing.sha256()).toString();
    }

    static String hash(SubtitleContent content, TranslationCancellation cancellation) throws IOException {
        Hasher hasher = Hashing.sha256().newHasher();
        for (SubtitleContent.Entry entry : content.entries) {
            cancellation.check();
            hasher.putLong(entry.startTimeUs).putLong(entry.endTimeUs).putBoolean(entry.image);
            putString(hasher, entry.text);
        }
        return hasher.hash().toString();
    }

    private static void putString(Hasher hasher, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        hasher.putInt(bytes.length).putBytes(bytes);
    }
}
