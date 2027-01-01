package com.fongmi.android.tv.db;

import android.os.Environment;

import com.github.catvod.utils.Path;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class BackupAssets {

    static final String PREFIX = "assets/";
    private static final List<String> DIRECTORIES = List.of("fonts", "mpv");

    static File storage() {
        return new File(Path.root(), "TV");
    }

    static void requireStorage() throws ConfigFolderBackup.MissingConfig {
        if (!isStorageAvailable()) throw new ConfigFolderBackup.MissingConfig(storage().getPath());
    }

    static boolean isStorageAvailable() {
        return isReadableState(Environment.getExternalStorageState());
    }

    static boolean isReadableState(String state) {
        return Environment.MEDIA_MOUNTED.equals(state) || Environment.MEDIA_MOUNTED_READ_ONLY.equals(state);
    }

    static Map<String, File> sources() {
        Map<String, File> sources = new LinkedHashMap<>();
        File root = storage();
        if (Files.isSymbolicLink(root.toPath())) return sources;
        for (String name : DIRECTORIES) {
            File file = new File(root, name);
            if (Files.isSymbolicLink(file.toPath()) || Files.notExists(file.toPath()) || file.exists() && !file.isDirectory()) continue;
            String[] entries = file.list();
            if (entries == null || entries.length != 0) sources.put(name, file);
        }
        return sources;
    }

    static boolean valid(String name, boolean directory, int maxDepth) {
        if (!name.startsWith(PREFIX) || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) return false;
        if (name.equals(PREFIX)) return directory;
        String path = directory && name.endsWith("/") ? name.substring(PREFIX.length(), name.length() - 1) : name.substring(PREFIX.length());
        String[] parts = path.split("/", -1);
        if (!DIRECTORIES.contains(parts[0]) || parts.length > maxDepth + 1 || !directory && parts.length < 2) return false;
        for (String part : parts) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return true;
    }

    static File destination(String name) throws IOException {
        if (!valid(name, false, ConfigFolderBackup.MAX_DEPTH)) throw new IOException("Invalid backup file");
        File file = storage();
        checkLink(file);
        for (String part : name.substring(PREFIX.length()).split("/")) {
            file = new File(file, part);
            checkLink(file);
        }
        return file;
    }

    static void checkLink(File file) throws IOException {
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("Invalid backup file location");
    }
}
