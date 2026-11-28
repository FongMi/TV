package com.fongmi.android.tv.player.subtitle;

import static com.github.catvod.utils.Path.deleteIfExists;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.annotation.RequiresApi;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class SubtitleExport {

    public static void copy(ContentResolver resolver, File source, Uri destination) throws IOException {
        try (OutputStream output = resolver.openOutputStream(destination, "wt")) {
            if (output == null) throw new IOException("Missing subtitle export destination");
            Files.copy(source.toPath(), output);
        }
    }

    public static void toDownloads(ContentResolver resolver, File source, String filename) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            toMediaStore(resolver, source, filename);
        } else {
            File folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            toDirectory(source.toPath(), folder.toPath(), filename);
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static void toMediaStore(ContentResolver resolver, File source, String filename) throws IOException {
        Uri uri = createDownload(resolver, filename);
        try {
            copy(resolver, source, uri);
            publishDownload(resolver, uri);
        } catch (IOException | RuntimeException e) {
            deleteDownload(resolver, uri, e);
            throw e;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static Uri createDownload(ContentResolver resolver, String filename) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Could not create a download");
        return uri;
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static void publishDownload(ContentResolver resolver, Uri uri) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.IS_PENDING, 0);
        if (resolver.update(uri, values, null, null) != 1) throw new IOException("Could not publish the downloaded subtitle");
    }

    private static void deleteDownload(ContentResolver resolver, Uri uri, Exception failure) {
        try {
            resolver.delete(uri, null, null);
        } catch (RuntimeException e) {
            failure.addSuppressed(e);
        }
    }

    static Path toDirectory(Path source, Path directory, String filename) throws IOException {
        Files.createDirectories(directory);
        Path target = reserveFile(directory, filename);
        try (OutputStream output = Files.newOutputStream(target)) {
            Files.copy(source, output);
        } catch (IOException | RuntimeException e) {
            deleteFile(target, e);
            throw e;
        }
        return target;
    }

    private static void deleteFile(Path target, Exception failure) {
        try {
            deleteIfExists(target.toFile());
        } catch (IOException | RuntimeException e) {
            failure.addSuppressed(e);
        }
    }

    private static Path reserveFile(Path directory, String filename) throws IOException {
        int dot = filename.lastIndexOf('.');
        for (int index = 0; ; index++) {
            String name = index == 0 ? filename : filename.substring(0, dot) + " (" + index + ")" + filename.substring(dot);
            Path target = directory.resolve(name);
            if (target.toFile().createNewFile()) return target;
        }
    }

    private SubtitleExport() {
    }
}
