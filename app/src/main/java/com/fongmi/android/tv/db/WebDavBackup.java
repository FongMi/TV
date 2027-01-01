package com.fongmi.android.tv.db;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.utils.Crypto;
import com.github.catvod.utils.Path;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BinaryOperator;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import okio.ByteString;

public final class WebDavBackup {

    static final int[] ITEMS = {BackupSync.CONFIG, BackupSync.SETTINGS, BackupSync.HISTORY, BackupSync.KEEP};
    private static final int[] HISTORY_FIRST = {BackupSync.HISTORY, BackupSync.KEEP, BackupSync.CONFIG, BackupSync.SETTINGS};
    private static final int[] KEEP_FIRST = {BackupSync.KEEP, BackupSync.HISTORY, BackupSync.CONFIG, BackupSync.SETTINGS};

    private final WebDav webDav;
    private final WebDavSetting setting;
    private final BooleanSupplier current;
    private final BackupProgress progress;

    WebDavBackup(WebDav webDav, WebDavSetting setting, BooleanSupplier current) {
        this(webDav, setting, current, BackupProgress.NONE);
    }

    WebDavBackup(WebDav webDav, WebDavSetting setting, BooleanSupplier current, BackupProgress progress) {
        this.webDav = webDav;
        this.setting = setting;
        this.current = current;
        this.progress = progress;
    }

    UploadReport upload() throws IOException {
        return upload(false, ITEMS, setting.items());
    }

    UploadReport uploadAutomatic(int priority, int selected) throws IOException {
        int[] items = ITEMS;
        if (BackupSync.includes(priority, BackupSync.HISTORY)) items = HISTORY_FIRST;
        else if (BackupSync.includes(priority, BackupSync.KEEP)) items = KEEP_FIRST;
        return upload(true, items, selected & setting.items());
    }

    private UploadReport upload(boolean automatic, int[] items, int selected) throws IOException {
        IOException skipped = null;
        UploadFailure retry = null;
        List<UploadFailure> decisions = new ArrayList<>();
        int completed = 0;
        for (int item : items) {
            if (!current.getAsBoolean()) throw new CancellationException();
            if (!BackupSync.includes(selected, item)) continue;
            try {
                progress.step(R.string.backup_progress_upload_item, WebDavSync.itemName(item));
                upload(item, automatic, null, !automatic);
                completed |= item;
            } catch (ConfigFolderBackup.MissingConfig e) {
                skipItem(item, ResUtil.getString(R.string.backup_progress_missing_file, e.getMessage()));
                if (skipped == null) skipped = e;
            } catch (UploadFailure e) {
                if (!e.canSkip()) return new UploadReport(e, e, List.of(), completed);
                if (e.remote() && retry == null) retry = e;
                if (!automatic && e.replacement != null) decisions.add(e);
                skipItem(item, e.skipReason());
                if (skipped == null) skipped = e;
            }
        }
        return new UploadReport(completed == 0 ? skipped : null, retry, decisions, completed);
    }

    private void upload(int item, boolean automatic, WebDav.Archive replacement, boolean confirmConflict) throws IOException {
        File file = null;
        try {
            Backup local;
            String hash;
            try {
                local = BackupSync.snapshot(item, item == BackupSync.KEEP);
                file = File.createTempFile("webdav-", ".tv", Path.cache());
                hash = prepareUpload(item, local, file);
                if (item == BackupSync.CONFIG && setting.folders()) BackupAssets.requireStorage();
                if (automatic && hash.equals(WebDavSetting.getUploadHash(item))) return;
            } catch (ConfigFolderBackup.MissingConfig | UploadFailure | CancellationException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                throw new UploadFailure(item, UploadStep.PREPARE, e);
            }
            uploadSnapshot(item, local, file, replacement, confirmConflict);
            progress.step(R.string.backup_progress_uploaded_item, WebDavSync.itemName(item));
            synchronized (WebDavSetting.class) {
                if (current.getAsBoolean()) WebDavSetting.putUploadHash(item, hash);
            }
        } finally {
            Path.clear(file);
        }
    }

    private static Map<String, String> uploadPaths(int item, Backup backup) throws UploadFailure {
        if (item == BackupSync.SETTINGS && !backup.hasLocalConfigSelection()) return Map.of();
        try {
            return localPaths();
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            throw new UploadFailure(item, UploadStep.PATHS, e);
        }
    }

    private void uploadSnapshot(int item, Backup local, File file, WebDav.Archive replacement, boolean confirmConflict) throws UploadFailure {
        boolean merge = BackupSync.recordsOnly(item);
        UploadStep step = UploadStep.READ;
        try (WebDav.Archive previous = replacement == null ? webDav.read(name(item), merge) : replacement) {
            if (merge) {
                Backup remote = readForMerge(previous, item);
                step = UploadStep.MERGE;
                Files.write(file.toPath(), BackupSync.combineRecords(local, remote, item).encode());
            }
            step = UploadStep.WRITE;
            if (!current.getAsBoolean()) throw new CancellationException();
            publish(item, previous, file, confirmConflict && !merge);
        } catch (UploadFailure e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new UploadFailure(item, step, e);
        }
    }

    private void publish(int item, WebDav.Archive previous, File file, boolean confirmConflict) throws IOException {
        try {
            webDav.write(name(item), previous, file);
        } catch (WebDav.HttpFailure e) {
            if (!confirmConflict || e.code != 412) throw e;
            try (WebDav.Archive latest = webDav.read(name(item), false)) {
                if (!latest.hasStrongEtag() || latest.etag().equals(previous.etag())) throw e;
                throw new UploadFailure(item, UploadStep.WRITE, e, new Replacement(item, latest.etag()));
            }
        }
    }

    private Backup readForMerge(WebDav.Archive previous, int item) throws IOException {
        if (previous.file() == null) return null;
        try {
            return readSnapshot(previous.file(), item);
        } catch (JsonParseException | IllegalArgumentException | IllegalStateException | EOFException | ZipException e) {
            Replacement replacement = previous.hasStrongEtag() ? new Replacement(item, previous.etag()) : null;
            throw new InvalidRemote(item, replacement, e);
        }
    }

    boolean delete(int item) throws IOException {
        if (!current.getAsBoolean()) throw new CancellationException();
        boolean deleted = webDav.deleteBackup(name(item));
        synchronized (WebDavSetting.class) {
            if (setting.sameConnection(WebDavSetting.get())) WebDavSetting.clearBackupState(item);
        }
        return deleted;
    }

    Download download(int items) throws IOException {
        return download(items, false);
    }

    void restoreRecords(int items) throws IOException {
        try (Download records = download(items, true)) {
            records.restore();
            records.checkInvalid();
        }
    }

    Download download(int items, boolean automatic) throws IOException {
        Download download = new Download();
        try {
            for (int item : ITEMS) {
                if (!current.getAsBoolean()) throw new CancellationException();
                if (BackupSync.includes(items, item)) download(item, download, automatic);
            }
            download.checkUsable();
            return download;
        } catch (IOException | RuntimeException e) {
            download.close();
            throw e;
        }
    }

    private void download(int item, Download download, boolean automatic) throws IOException {
        progress.step(R.string.backup_progress_download_item, WebDavSync.itemName(item));
        String name = name(item);
        WebDav.Archive archive;
        try {
            archive = automatic ? webDav.read(name, true, WebDavSetting.getDownloadEtag(item)) : webDav.read(name, true);
        } catch (IOException e) {
            if (!itemFailure(e)) throw e;
            skipItem(item, WebDavSync.failure(e).error());
            if (download.invalid == null) download.invalid = e;
            return;
        }
        try {
            if (!archive.exists()) {
                synchronized (WebDavSetting.class) {
                    if (current.getAsBoolean()) WebDavSetting.clearDownloadEtags(item);
                }
                if (!automatic) skipItem(item, ResUtil.getString(R.string.webdav_no_backup));
                return;
            }
            if (archive.file() == null) return;
            readDownload(item, download, archive);
        } catch (IOException | JsonParseException | IllegalArgumentException | IllegalStateException e) {
            skipItem(item, ResUtil.getString(R.string.webdav_sync_invalid_data));
            if (download.invalid == null) download.invalid = e;
        } finally {
            if (archive != download.folders) archive.close();
        }
    }

    private void readDownload(int item, Download download, WebDav.Archive archive) throws IOException {
        if (item == BackupSync.CONFIG && zipped(archive.file())) {
            var contents = ConfigFolderBackup.inspect(archive.file(), item);
            download.backups.put(item, contents.backup());
            if (setting.folders()) {
                download.contents = contents;
                download.folders = archive;
            }
        } else {
            download.backups.put(item, readSnapshot(archive.file(), item));
            if (BackupSync.includes(WebDavSetting.RECORDS, item)) download.etags.put(item, archive.etag());
        }
    }

    private void skipItem(int item, String reason) {
        progress.skip(R.string.backup_progress_skipped_item, WebDavSync.itemName(item), reason);
    }

    private static boolean itemFailure(Throwable cause) {
        if (cause instanceof WebDav.HttpFailure http) return http.code >= 400 && http.code < 500 && http.code != 401 && http.code != 408 && http.code != 429;
        return cause instanceof WebDav.MissingEtag || cause instanceof WebDav.FileTooLarge;
    }

    private String prepareUpload(int item, Backup backup, File file) throws IOException {
        Map<String, String> paths = uploadPaths(item, backup);
        if (!paths.isEmpty()) {
            Map<String, String> origins = originalPaths(paths);
            if (item == BackupSync.CONFIG) paths = prepareConfigs(backup, origins);
            BackupSync.remap(backup, type -> origins);
        }
        ConfigFolderBackup plan = item == BackupSync.CONFIG && setting.folders() ? ConfigFolderBackup.plan(backup, paths, true, progress) : null;
        if (plan != null && plan.hasFolders()) {
            plan.write(file);
            return folderHash(file);
        }
        byte[] data = backup.encode();
        if (!BackupSync.recordsOnly(item)) Files.write(file.toPath(), data);
        return ByteString.of(Crypto.newDigest("SHA-256").digest(data)).hex();
    }

    private static Backup readSnapshot(File file, int item) throws IOException {
        try (var stream = Files.newInputStream(file.toPath())) {
            return BackupSync.readWebDav(stream, item);
        }
    }

    private static boolean zipped(File file) throws IOException {
        try (var stream = new BufferedInputStream(Files.newInputStream(file.toPath()))) {
            return stream.read() == 'P' && stream.read() == 'K';
        }
    }

    private static String folderHash(File file) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            StringBuilder entries = new StringBuilder();
            var files = zip.entries();
            while (files.hasMoreElements()) {
                var entry = files.nextElement();
                entries.append(entry.getName()).append('\0').append(entry.getSize()).append(':').append(entry.getCrc()).append('\n');
            }
            return Crypto.sha256(entries.toString());
        }
    }

    static String name(int item) {
        return switch (item) {
            case BackupSync.CONFIG -> "fongmi-tv-config.tv";
            case BackupSync.SETTINGS -> "fongmi-tv-settings.tv";
            case BackupSync.HISTORY -> "fongmi-tv-history.tv";
            case BackupSync.KEEP -> "fongmi-tv-favorites.tv";
            default -> throw new IllegalArgumentException("Invalid WebDAV item");
        };
    }

    private static Map<String, String> localPaths() {
        JsonObject json = JsonParser.parseString(WebDavSetting.getConfigPaths()).getAsJsonObject();
        Map<String, String> paths = new LinkedHashMap<>();
        json.entrySet().forEach(entry -> paths.put(entry.getKey(), entry.getValue().getAsString()));
        return paths;
    }

    private static String mergedPaths(Map<String, String> previous, Map<String, String> installed) {
        if (installed.isEmpty()) return null;
        Map<String, String> paths = new LinkedHashMap<>(previous);
        paths.putAll(installed);
        return App.gson().toJson(paths);
    }

    private static Map<String, String> originalPaths(Map<String, String> localPaths) {
        Map<String, String> paths = new HashMap<>();
        localPaths.forEach((origin, local) -> paths.put(local, origin));
        return paths;
    }

    private static Map<String, String> prepareConfigs(Backup backup, Map<String, String> origins) {
        Map<String, Config> configs = new LinkedHashMap<>();
        Map<String, Config> files = new LinkedHashMap<>();
        for (Config config : backup.getConfig()) {
            String url = origins.getOrDefault(config.getUrl(), config.getUrl());
            BinaryOperator<Config> latest = (first, second) -> BackupSync.latestConfig(url, first, second);
            configs.merge(config.getType() + ":" + url, config, latest);
            files.merge(url, config, latest);
        }
        backup.setConfig(new ArrayList<>(configs.values()));
        Map<String, String> paths = new LinkedHashMap<>();
        files.forEach((url, config) -> {
            if (!url.equals(config.getUrl())) paths.put(url, config.getUrl());
        });
        return paths;
    }

    public final class Replacement {

        private final int item;
        private final String etag;

        private Replacement(int item, String etag) {
            this.item = item;
            this.etag = etag;
        }

        public int item() {
            return item;
        }

        boolean isCurrent() {
            return current.getAsBoolean();
        }

        void upload() throws IOException {
            WebDavBackup.this.upload(item, false, new WebDav.Archive(null, etag, true), false);
        }
    }

    record UploadReport(IOException error, UploadFailure retry, List<UploadFailure> decisions, int completed) {}

    enum UploadStep {
        PREPARE(R.string.webdav_upload_prepare_failed),
        PATHS(R.string.webdav_upload_paths_failed),
        READ(R.string.webdav_upload_read_failed),
        MERGE(R.string.webdav_upload_merge_failed),
        WRITE(R.string.webdav_upload_write_failed);

        final int message;

        UploadStep(int message) {
            this.message = message;
        }
    }

    static class UploadFailure extends IOException {

        final int item;
        final UploadStep step;
        final Replacement replacement;

        private UploadFailure(int item, UploadStep step, Exception cause) {
            this(item, step, cause, null);
        }

        private UploadFailure(int item, UploadStep step, Exception cause, Replacement replacement) {
            super(cause);
            this.item = item;
            this.step = step;
            this.replacement = replacement;
        }

        boolean remote() {
            return step == UploadStep.READ || step == UploadStep.WRITE;
        }

        boolean canSkip() {
            return !remote() || itemFailure(getCause());
        }

        String skipReason() {
            Throwable cause = getCause();
            return remote() || cause instanceof BackupFailure ? WebDavSync.failure(cause).error() : ResUtil.getString(step.message);
        }
    }

    static final class InvalidRemote extends UploadFailure {

        private InvalidRemote(int item, Replacement replacement, Exception cause) {
            super(item, UploadStep.READ, cause, replacement);
        }

        @Override
        boolean canSkip() {
            return true;
        }

        @Override
        String skipReason() {
            return ResUtil.getString(R.string.webdav_sync_invalid_data);
        }
    }

    public final class Download implements AutoCloseable {

        private final Map<Integer, Backup> backups = new LinkedHashMap<>();
        private final Map<Integer, String> etags = new HashMap<>();
        private ConfigFolderBackup.Contents contents;
        private WebDav.Archive folders;
        private Exception invalid;
        private BackupSync.RestoreResult result = new BackupSync.RestoreResult(false, 0);

        boolean isEmpty() {
            return backups.isEmpty();
        }

        private void checkUsable() throws IOException {
            if (isEmpty()) checkInvalid();
        }

        private void checkInvalid() throws IOException {
            if (invalid instanceof IOException error) throw error;
            if (invalid instanceof RuntimeException error) throw error;
        }

        public boolean replacesSettings() {
            return !BackupSync.recordsOnly(items());
        }

        public int items() {
            int items = 0;
            for (int item : backups.keySet()) items |= item;
            return items;
        }

        public boolean webDavSettingsChanged() {
            return result.webDavSettingsChanged();
        }

        public int missingFiles() {
            return result.missingFiles();
        }

        void restore() throws IOException {
            boolean needsPaths = backups.entrySet().stream().anyMatch(entry -> entry.getKey() != BackupSync.SETTINGS || entry.getValue().hasLocalConfigSelection());
            Map<String, String> previous = needsPaths ? localPaths() : Map.of();
            if (folders == null) {
                restore(previous, Map.of(), null);
            } else {
                restoreFolders(previous);
            }
        }

        private void restoreFolders(Map<String, String> previous) throws IOException {
            try {
                ConfigFolderBackup.restore(folders.file(), contents, (backup, installed, installation) -> {
                    restore(previous, installed, installation);
                    return null;
                });
            } catch (ConfigFolderBackup.InstallFailure e) {
                if (backups.size() == 1) throw e;
                backups.remove(BackupSync.CONFIG);
                skipItem(BackupSync.CONFIG, ResUtil.getString(R.string.backup_error_install));
                restore(previous, Map.of(), null);
            }
        }

        private void restore(Map<String, String> previous, Map<String, String> installed, String installation) {
            String configPaths = mergedPaths(previous, installed);
            progress.step(R.string.backup_progress_apply);
            result = BackupSync.restoreWebDav(backups, installed, previous, current, () -> WebDavSetting.saveRestoreState(backups.keySet(), etags, configPaths), installation, progress);
            for (int item : ITEMS) if (backups.containsKey(item)) progress.step(R.string.backup_progress_restored_item, WebDavSync.itemName(item));
        }

        @Override
        public void close() {
            if (folders != null) folders.close();
        }
    }
}
