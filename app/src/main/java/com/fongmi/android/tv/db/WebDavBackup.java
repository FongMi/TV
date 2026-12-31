package com.fongmi.android.tv.db;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.setting.WebDavSetting;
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
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BinaryOperator;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import okio.ByteString;

public final class WebDavBackup {

    static final int[] ITEMS = {BackupSync.CONFIG, BackupSync.SETTINGS, BackupSync.HISTORY, BackupSync.KEEP};
    private static final int[] EXIT_ITEMS = {BackupSync.HISTORY, BackupSync.CONFIG, BackupSync.SETTINGS, BackupSync.KEEP};

    private final WebDav webDav;
    private final WebDavSetting setting;
    private final BooleanSupplier current;

    WebDavBackup(WebDav webDav, WebDavSetting setting, BooleanSupplier current) {
        this.webDav = webDav;
        this.setting = setting;
        this.current = current;
    }

    void upload(boolean automatic) throws IOException {
        upload(automatic, ITEMS);
    }

    void uploadOnExit() throws IOException {
        upload(true, EXIT_ITEMS);
    }

    private void upload(boolean automatic, int[] items) throws IOException {
        ConfigFolderBackup.MissingConfig missing = null;
        for (int item : items) {
            if (!current.getAsBoolean()) return;
            if (!BackupSync.includes(setting.items(), item)) continue;
            try {
                upload(item, automatic, null);
            } catch (ConfigFolderBackup.MissingConfig e) {
                missing = e;
            }
        }
        if (missing != null) throw missing;
    }

    private void upload(int item, boolean automatic, WebDav.Archive replacement) throws IOException {
        File file = null;
        try {
            Backup local;
            String hash;
            try {
                local = BackupSync.snapshot(item, item == BackupSync.KEEP);
                file = File.createTempFile("webdav-", ".tv", Path.cache());
                hash = prepareUpload(item, local, file);
                if (automatic && hash.equals(WebDavSetting.getUploadHash(item))) return;
            } catch (ConfigFolderBackup.MissingConfig | UploadFailure | CancellationException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                throw new UploadFailure(item, UploadStep.PREPARE, e);
            }
            uploadSnapshot(item, local, file, replacement);
            synchronized (WebDavSetting.class) {
                if (current.getAsBoolean()) WebDavSetting.putUploadHash(item, hash);
            }
        } finally {
            Path.clear(file);
        }
    }

    private static Map<String, String> uploadPaths(int item) throws UploadFailure {
        if (item == BackupSync.SETTINGS) return Map.of();
        try {
            return localPaths();
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            throw new UploadFailure(item, UploadStep.PATHS, e);
        }
    }

    private void uploadSnapshot(int item, Backup local, File file, WebDav.Archive replacement) throws UploadFailure {
        boolean merge = BackupSync.recordsOnly(item);
        UploadStep step = UploadStep.READ;
        try (WebDav.Archive previous = replacement == null ? webDav.read(name(item), merge) : replacement) {
            if (merge) {
                Backup remote = readForMerge(previous, item);
                step = UploadStep.MERGE;
                Files.write(file.toPath(), BackupSync.combineRecords(local, remote, item).encode());
            }
            step = UploadStep.WRITE;
            if (current.getAsBoolean()) webDav.write(name(item), previous, file);
        } catch (InvalidRemote e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new UploadFailure(item, step, e);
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
        }
    }

    Download download(int items, boolean automatic) throws IOException {
        Download download = new Download();
        try {
            for (int item : ITEMS) {
                if (!current.getAsBoolean()) throw new CancellationException();
                if (BackupSync.includes(items, item)) download(item, download, automatic);
            }
            return download;
        } catch (IOException | RuntimeException e) {
            download.close();
            throw e;
        }
    }

    private void download(int item, Download download, boolean automatic) throws IOException {
        String name = name(item);
        WebDav.Archive archive = automatic ? webDav.read(name, true, WebDavSetting.getDownloadEtag(item)) : webDav.read(name, true);
        try {
            if (!archive.exists()) {
                synchronized (WebDavSetting.class) {
                    if (current.getAsBoolean()) WebDavSetting.clearDownloadEtags(item);
                }
                return;
            }
            if (archive.file() == null) return;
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
        } finally {
            if (archive != download.folders) archive.close();
        }
    }

    private String prepareUpload(int item, Backup backup, File file) throws IOException {
        Map<String, String> paths = uploadPaths(item);
        if (!paths.isEmpty()) {
            Map<String, String> origins = originalPaths(paths);
            if (item == BackupSync.CONFIG) paths = prepareConfigs(backup, origins);
            BackupSync.remap(backup, type -> origins);
        }
        ConfigFolderBackup plan = item == BackupSync.CONFIG && setting.folders() ? ConfigFolderBackup.plan(backup, paths, true) : null;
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

    private static String name(int item) {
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
            WebDavBackup.this.upload(item, false, new WebDav.Archive(null, etag, true));
        }
    }

    enum UploadStep { PREPARE, PATHS, READ, MERGE, WRITE }

    static class UploadFailure extends IOException {

        final int item;
        final UploadStep step;

        private UploadFailure(int item, UploadStep step, Exception cause) {
            super(cause);
            this.item = item;
            this.step = step;
        }
    }

    static final class InvalidRemote extends UploadFailure {

        final Replacement replacement;

        private InvalidRemote(int item, Replacement replacement, Exception cause) {
            super(item, UploadStep.READ, cause);
            this.replacement = replacement;
        }
    }

    public final class Download implements AutoCloseable {

        private final Map<Integer, Backup> backups = new LinkedHashMap<>();
        private final Map<Integer, String> etags = new HashMap<>();
        private ConfigFolderBackup.Contents contents;
        private WebDav.Archive folders;

        boolean isEmpty() {
            return backups.isEmpty();
        }

        public boolean replacesSettings() {
            return backups.containsKey(BackupSync.CONFIG) || backups.containsKey(BackupSync.SETTINGS);
        }

        void restore() throws IOException {
            boolean needsPaths = backups.keySet().stream().anyMatch(item -> item != BackupSync.SETTINGS);
            Map<String, String> previous = needsPaths ? localPaths() : Map.of();
            if (folders == null) {
                restore(previous, Map.of());
            } else {
                ConfigFolderBackup.restore(folders.file(), contents, (backup, installed) -> {
                    restore(previous, installed);
                    return null;
                });
            }
        }

        private void restore(Map<String, String> previous, Map<String, String> installed) {
            String configPaths = mergedPaths(previous, installed);
            BackupSync.restoreWebDav(backups, installed, previous, current, () -> WebDavSetting.saveRestoreState(backups.keySet(), etags, configPaths));
        }

        @Override
        public void close() {
            if (folders != null) folders.close();
        }
    }
}
