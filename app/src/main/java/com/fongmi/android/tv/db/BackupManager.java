package com.fongmi.android.tv.db;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.utils.FileExport;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.Formatters;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Task;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class BackupManager {

    private static final String TAG = BackupManager.class.getSimpleName();
    private static final int MAX_AUTOMATIC = 7;
    private static final String BACKUP_EXTENSION = ".tv";
    private static final String MANUAL_BACKUP = "manual.tv";
    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

    public static boolean isAutoBackup() {
        return preferences().getBoolean("auto_backup", true);
    }

    public static void putAutoBackup(boolean enabled) {
        preferences().edit().putBoolean("auto_backup", enabled).apply();
    }

    private static SharedPreferences preferences() {
        return App.get().getSharedPreferences("backup", Context.MODE_PRIVATE);
    }

    public static void backupAutomatically() {
        if (isAutoBackup()) execute(new Callback(), () -> {
            File file = new File(Path.backup(), LocalDate.now().format(Formatters.DATE) + BACKUP_EXTENSION);
            save(file, false);
            trim();
        });
    }

    public static void backup(boolean includeFolders, Callback callback) {
        execute(callback, () -> {
            save(manual(), includeFolders);
            trim();
        });
    }

    public static void restore(File file, Callback callback) {
        execute(callback, () -> {
            checkName(file.getName());
            restore(file);
        });
    }

    public static void restore(Uri uri, Callback callback) {
        execute(callback, () -> {
            File file = receive(uri);
            try {
                restore(file);
            } finally {
                Path.clear(file);
            }
        });
    }

    private static void checkName(String name) throws IOException {
        if (!name.toLowerCase(Locale.ROOT).endsWith(BACKUP_EXTENSION)) throw new IOException("Invalid backup filename");
    }

    private static File receive(Uri uri) throws IOException {
        checkName(FileUtil.getDisplayName(uri));
        File file = null;
        try (InputStream input = App.get().getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Missing backup file");
            file = ConfigFolderBackup.receive(input);
            return file;
        } catch (IOException | RuntimeException e) {
            Path.clear(file);
            throw e;
        }
    }

    public static String getExportName() {
        File file = manual();
        return file.isFile() ? "TV-" + EXPORT_TIME.format(modifiedTime(file)) + BACKUP_EXTENSION : null;
    }

    public static void export(Uri uri, Callback callback) {
        execute(callback, () -> FileExport.copy(App.get().getContentResolver(), manual(), uri));
    }

    public static void exportToDownloads(String filename, Callback callback) {
        execute(callback, () -> FileExport.toDownloads(App.get().getContentResolver(), manual(), filename));
    }

    public static List<File> getFiles() {
        List<File> backups = new ArrayList<>();
        File manual = manual();
        if (manual.isFile()) backups.add(manual);
        backups.addAll(automatic().stream().limit(MAX_AUTOMATIC).toList());
        return backups;
    }

    public static synchronized boolean delete(File file) {
        return !file.exists() || file.isFile() && file.delete();
    }

    public static boolean isManual(File file) {
        return MANUAL_BACKUP.equals(file.getName());
    }

    public static String getTimestamp(File file) {
        DateTimeFormatter formatter = isManual(file) ? Formatters.LOCAL_DATETIME : Formatters.TIME_SEC;
        return formatter.format(modifiedTime(file));
    }

    private static ZonedDateTime modifiedTime(File file) {
        return Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault());
    }

    private static File manual() {
        return new File(Path.backup(), MANUAL_BACKUP);
    }

    private static List<File> automatic() {
        List<File> backups = new ArrayList<>();
        for (File file : Path.list(Path.backup())) if (isAutomatic(file)) backups.add(file);
        backups.sort(Comparator.comparing(File::getName).reversed());
        return backups;
    }

    private static void save(File target, boolean includeFolders) throws IOException {
        Backup backup = Backup.create();
        if (backup.getConfig().isEmpty()) throw new IOException("No configuration to back up");
        File temp = File.createTempFile("tv-backup-", ".tmp", target.getParentFile());
        try {
            ConfigFolderBackup bundle = includeFolders ? ConfigFolderBackup.plan(backup) : null;
            if (bundle != null && bundle.hasFolders()) bundle.write(temp);
            else Files.write(temp.toPath(), backup.encode());
            publish(temp, target);
        } finally {
            Path.clear(temp);
        }
    }

    private static void restore(File file) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file))) {
            input.mark(2);
            int first = input.read();
            int second = input.read();
            input.reset();
            if (first == 'P' && second == 'K') ConfigFolderBackup.restore(file);
            else Backup.read(input).restore();
        }
    }

    private static void execute(Callback callback, Operation operation) {
        Task.executeSerial(() -> {
            try {
                operation.run();
                App.post(callback::success);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Backup operation failed", e);
                App.post(callback::error);
            }
        });
    }

    private static void trim() {
        automatic().stream().skip(MAX_AUTOMATIC).forEach(BackupManager::delete);
    }

    private static boolean isAutomatic(File file) {
        String name = file.getName();
        if (!file.isFile()) return false;
        return name.length() == 10 + BACKUP_EXTENSION.length() && name.endsWith(BACKUP_EXTENSION) && DATE.matcher(name.substring(0, 10)).matches();
    }

    private static synchronized void publish(File temp, File target) throws IOException {
        Path.move(temp, target);
    }

    private interface Operation {

        void run() throws IOException;
    }
}
