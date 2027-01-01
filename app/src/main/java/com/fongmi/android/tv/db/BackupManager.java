package com.fongmi.android.tv.db;

import android.net.Uri;
import android.util.Log;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.db.BackupFailure.Reason;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.utils.FileExport;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.Formatters;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Prefers;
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
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

public final class BackupManager {

    private static final String TAG = BackupManager.class.getSimpleName();
    private static final int MAX_AUTOMATIC = 7;
    public static final String BACKUP_EXTENSION = ".tv";
    private static final String MANUAL_BACKUP = "manual.tv";
    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

    public static boolean isAutoBackup() {
        return Prefers.getBoolean("auto_backup", true);
    }

    public static void putAutoBackup(boolean enabled) {
        Prefers.put("auto_backup", enabled);
    }

    public static void backupAutomatically() {
        if (isAutoBackup()) execute(new Callback(), () -> {
            File file = new File(Path.backup(), LocalDate.now().format(Formatters.DATE) + BACKUP_EXTENSION);
            save(file, false, BackupProgress.NONE);
            trim();
        });
    }

    public static void backup(boolean includeFolders, BackupProgress progress, Callback callback) {
        execute(callback, BackupManager::backupFailure, () -> {
            save(manual(), includeFolders, progress);
            trim();
        });
    }

    public static void restore(File file, BackupProgress progress, Callback callback) {
        execute(callback, BackupFailure::forRestore, () -> {
            progress.step(R.string.backup_progress_read);
            checkName(file.getName());
            restore(file, progress);
        });
    }

    public static void restore(Uri uri, BackupProgress progress, Callback callback) {
        execute(callback, BackupFailure::forRestore, () -> {
            progress.step(R.string.backup_progress_read);
            File file = receive(uri);
            try {
                restore(file, progress);
            } finally {
                Path.clear(file);
            }
        });
    }

    private static void checkName(String name) throws IOException {
        if (!name.toLowerCase(Locale.ROOT).endsWith(BACKUP_EXTENSION)) throw new BackupFailure(Reason.FILE_TYPE);
    }

    private static File receive(Uri uri) throws IOException {
        checkName(FileUtil.getDisplayName(uri));
        File file = null;
        try (InputStream input = App.get().getContentResolver().openInputStream(uri)) {
            if (input == null) throw new BackupFailure(Reason.READ);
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

    private static void save(File target, boolean includeFolders, BackupProgress progress) throws IOException {
        progress.step(R.string.backup_progress_collect);
        Backup backup = Backup.create();
        if (backup.getConfig().isEmpty()) throw new BackupFailure(Reason.NO_CONFIG);
        File temp = File.createTempFile("tv-backup-", ".tmp", target.getParentFile());
        try {
            ConfigFolderBackup bundle = includeFolders ? ConfigFolderBackup.plan(backup, Map.of(), false, progress) : null;
            progress.step(R.string.backup_progress_write);
            if (bundle != null && bundle.hasFolders()) bundle.write(temp);
            else Files.write(temp.toPath(), backup.encode());
            publish(temp, target);
        } finally {
            Path.clear(temp);
        }
    }

    private static void restore(File file, BackupProgress progress) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file))) {
            input.mark(2);
            int first = input.read();
            int second = input.read();
            input.reset();
            if (first == 'P' && second == 'K') {
                ConfigFolderBackup.restore(file, progress);
            } else {
                Backup backup = Backup.read(input);
                progress.step(R.string.backup_progress_apply);
                backup.restore(null, Map.of(), progress);
            }
        }
    }

    private static Reason backupFailure(Exception cause) {
        if (cause instanceof BackupFailure failure) return failure.reason();
        if (cause instanceof ConfigFolderBackup.MissingConfig) return Reason.PREPARE;
        return cause instanceof IOException || cause instanceof SecurityException ? Reason.WRITE : Reason.PREPARE;
    }

    private static void execute(Callback callback, Operation operation) {
        execute(callback, null, operation);
    }

    private static void execute(Callback callback, Function<Exception, Reason> failure, Operation operation) {
        Task.executeSerial(() -> {
            try {
                operation.run();
                App.post(callback::success);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Backup operation failed", e);
                App.post(() -> {
                    if (failure == null) callback.error();
                    else callback.error(ResUtil.getString(failure.apply(e).message()));
                });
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
