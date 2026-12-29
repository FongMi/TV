package com.fongmi.android.tv.db;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.room.InvalidationTracker;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.utils.Prefers;
import com.github.catvod.utils.Task;
import com.google.gson.JsonParseException;

import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.zip.ZipException;

import okhttp3.HttpUrl;

public final class WebDavSync {

    private static final String TAG = WebDavSync.class.getSimpleName();
    private static final long UPLOAD_DELAY = TimeUnit.SECONDS.toMillis(30);
    private static final long FOLDER_CHECK_INTERVAL = TimeUnit.MINUTES.toMillis(5);
    private static final Runnable UPLOAD = WebDavSync::onUploadDue;
    private static final Runnable LAST_RECHECK = WebDavSync::onRecheck;
    private static final Runnable FIRST_RECHECK = () -> {
        App.post(LAST_RECHECK, TimeUnit.SECONDS.toMillis(7));
        onRecheck();
    };
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTINGS = (preferences, key) -> {
        if (BackupSync.isSyncSetting(key)) onLocalChange(BackupSync.SETTINGS);
    };
    private static final InvalidationTracker.Observer CONFIG = new InvalidationTracker.Observer("Config") {
        @Override
        public void onInvalidated(@NonNull Set<String> tables) {
            onLocalChange(BackupSync.CONFIG);
        }
    };

    private static boolean running;
    private static boolean downloadPending;
    private static boolean foregroundPending;
    private static int observedItems;
    private static Upload uploadState = Upload.IDLE;
    private static int uploadError;
    private static LastFailure lastFailure;
    private static WebDavBackup.Download pendingRestore;
    private static long uploadRevision;
    private static long nextFolderCheck;

    private enum Upload { IDLE, SCHEDULED, NORMAL, PLAYBACK_EXIT }

    public static void onForeground() {
        clearForegroundChecks();
        if (!PermissionUtil.hasLocalNetwork(App.get())) return;
        WebDavSetting setting = WebDavSetting.get();
        updateUploadObservers(setting);
        uploadError = 0;
        if (uploadState == Upload.IDLE && canUpload(setting)) uploadState = Upload.NORMAL;
        long now = SystemClock.elapsedRealtime();
        if (setting.autoUpload() && setting.folders() && now >= nextFolderCheck) {
            nextFolderCheck = now + FOLDER_CHECK_INTERVAL;
            queueUpload(BackupSync.CONFIG, false);
        }
        if (canDownload(setting)) {
            foregroundPending = true;
            App.post(FIRST_RECHECK, TimeUnit.SECONDS.toMillis(3));
        }
        runAutomatic();
    }

    public static void onBackground() {
        clearForegroundChecks();
    }

    private static void clearForegroundChecks() {
        App.removeCallbacks(FIRST_RECHECK, LAST_RECHECK);
        foregroundPending = false;
    }

    private static void onRecheck() {
        foregroundPending = true;
        runAutomatic();
    }

    private static void updateUploadObservers(WebDavSetting setting) {
        int items = setting.items() & (BackupSync.CONFIG | BackupSync.SETTINGS);
        if (!setting.autoUpload() || WebDav.directory(setting.url()) == null) items = 0;
        int changed = observedItems ^ items;
        if (BackupSync.includes(changed, BackupSync.SETTINGS)) {
            SharedPreferences preferences = Prefers.getPrefers();
            if (BackupSync.includes(items, BackupSync.SETTINGS)) preferences.registerOnSharedPreferenceChangeListener(SETTINGS);
            else preferences.unregisterOnSharedPreferenceChangeListener(SETTINGS);
        }
        if (BackupSync.includes(changed, BackupSync.CONFIG)) {
            InvalidationTracker tracker = AppDatabase.get().getInvalidationTracker();
            if (BackupSync.includes(items, BackupSync.CONFIG)) Task.executeSerial(() -> tracker.addObserver(CONFIG));
            else Task.executeSerial(() -> tracker.removeObserver(CONFIG));
        }
        observedItems = items;
    }

    public static void save(WebDavSetting setting) {
        WebDavSetting previous = WebDavSetting.get();
        saveSetting(setting, previous);
        schedulePendingUpload();
        if (canDownload(setting) && (!previous.autoDownload() || !setting.sameConnection(previous) || setting.downloadItems() != previous.downloadItems())) downloadPending = true;
        runAutomatic();
    }

    private static void saveSetting(WebDavSetting setting, WebDavSetting previous) {
        setting.save();
        if (!setting.equals(previous)) {
            if (!setting.sameConnection(previous)) nextFolderCheck = 0;
            clearPendingSync();
        }
        updateUploadObservers(setting);
    }

    public static void reset() {
        WebDavSetting.reset();
        nextFolderCheck = 0;
        downloadPending = false;
        clearPendingSync();
        updateUploadObservers(WebDavSetting.get());
    }

    private static void clearPendingSync() {
        uploadRevision++;
        uploadError = 0;
        lastFailure = null;
        clearUploadSchedule();
        clearForegroundChecks();
        clearPendingRestore();
    }

    public static void onLocalChange(int item) {
        postUpload(item, false);
    }

    public static void onPlaybackExit() {
        postUpload(BackupSync.HISTORY, true);
    }

    private static void postUpload(int item, boolean immediate) {
        if (shouldUpload(item)) App.post(() -> queueUpload(item, immediate));
    }

    private static boolean shouldUpload(int item) {
        WebDavSetting setting = WebDavSetting.get();
        return setting.autoUpload() && BackupSync.includes(setting.items(), item);
    }

    private static void queueUpload(int item, boolean immediate) {
        if (!shouldUpload(item)) return;
        uploadRevision++;
        if (!WebDavSetting.hasPendingUpload()) WebDavSetting.putPendingUpload(true);
        if (!canResumeUpload(uploadError, immediate)) return;
        uploadError = 0;
        if (immediate) {
            clearUploadSchedule();
            uploadState = Upload.PLAYBACK_EXIT;
            runAutomatic();
        } else {
            schedulePendingUpload();
        }
    }

    private static boolean canResumeUpload(int error, boolean exit) {
        if (error == 0 || error == R.string.webdav_missing_config) return true;
        return exit && (error == R.string.webdav_sync_failed || error == R.string.webdav_sync_http);
    }

    private static boolean canUpload(WebDavSetting setting) {
        return uploadError == 0 && setting.autoUpload() && WebDavSetting.hasPendingUpload();
    }

    private static boolean canDownload(WebDavSetting setting) {
        return setting.autoDownload() && setting.downloadItems() != 0;
    }

    private static void schedulePendingUpload() {
        WebDavSetting setting = WebDavSetting.get();
        if (pendingRestore != null || uploadState != Upload.IDLE || !canUpload(setting) || WebDav.directory(setting.url()) == null) return;
        uploadState = Upload.SCHEDULED;
        App.post(UPLOAD, UPLOAD_DELAY);
    }

    private static void onUploadDue() {
        uploadState = Upload.NORMAL;
        runAutomatic();
    }

    private static void clearUploadSchedule() {
        App.removeCallbacks(UPLOAD);
        uploadState = Upload.IDLE;
    }

    private static void runAutomatic() {
        boolean ready = uploadState == Upload.NORMAL || uploadState == Upload.PLAYBACK_EXIT;
        boolean check = downloadPending || foregroundPending;
        if (running || pendingRestore != null || (!check && !ready)) return;
        WebDavSetting setting = WebDavSetting.get();
        Upload upload = ready && canUpload(setting) ? uploadState : Upload.IDLE;
        if (ready) uploadState = Upload.IDLE;
        int items = check && upload != Upload.PLAYBACK_EXIT ? takeDownloadItems(setting) : 0;
        if ((upload == Upload.IDLE && items == 0) || !PermissionUtil.hasLocalNetwork(App.get())) return;
        HttpUrl directory = WebDav.directory(setting.url());
        if (directory == null) return;
        long revision = uploadRevision;
        BooleanSupplier current = setting.current();
        WebDavBackup backup = backup(directory, setting, current);
        runInBackground(() -> syncAutomatic(backup, items, upload), result -> finishAutomatic(current, revision, result));
    }

    private static int takeDownloadItems(WebDavSetting setting) {
        downloadPending = false;
        foregroundPending = false;
        return setting.autoDownload() ? setting.downloadItems() : 0;
    }

    private static AutomaticResult syncAutomatic(WebDavBackup backup, int items, Upload upload) {
        Result downloadResult = items == 0 ? null : run(() -> backup.restoreRecords(items));
        Result uploadResult = null;
        if (upload == Upload.PLAYBACK_EXIT) uploadResult = run(backup::uploadOnExit);
        else if (upload == Upload.NORMAL) uploadResult = run(() -> backup.upload(true));
        return new AutomaticResult(downloadResult, uploadResult);
    }

    private static void finishAutomatic(BooleanSupplier current, long revision, AutomaticResult result) {
        if (!current.getAsBoolean()) return;
        Result upload = result.upload();
        if (upload != null) finishUpload(revision, upload.messageId());
        Result status = result.status();
        updateStatus(current, status);
        if (status.error() != null) Log.w(TAG, status.error());
    }

    public static boolean credentialsRequired() {
        return uploadError == R.string.webdav_auth_failed || WebDavSetting.getLastResult() == WebDavSetting.AUTH_REQUIRED;
    }

    public static String lastError() {
        return lastFailure != null && lastFailure.current().getAsBoolean() ? lastFailure.message() : null;
    }

    public static void checkUpload(WebDavSetting setting, Consumer<Result> callback) {
        HttpUrl directory = requireDirectory(setting, callback);
        if (directory == null) return;
        execute(() -> new WebDav(directory, setting.username(), setting.password()).checkUpload(), result -> {
            if (result.error() == null) resumeAfterAuth(setting);
            callback.accept(result);
        });
    }

    private static void resumeAfterAuth(WebDavSetting checked) {
        WebDavSetting setting = WebDavSetting.get();
        if (!checked.sameConnection(setting)) return;
        if (uploadError == R.string.webdav_auth_failed) uploadError = 0;
        if (WebDavSetting.getLastResult() != WebDavSetting.AUTH_REQUIRED) return;
        WebDavSetting.putLastResult(0);
        if (canDownload(setting)) downloadPending = true;
    }

    public static void upload(WebDavSetting setting, Consumer<Result> callback) {
        HttpUrl directory = requireDirectory(setting, callback);
        if (directory == null) return;
        saveSetting(setting, WebDavSetting.get());
        long revision = uploadRevision;
        BooleanSupplier current = setting.current();
        execute(() -> backup(directory, setting, current).upload(false), result -> complete(current, result, true, revision, callback));
    }

    public static void forceUpload(WebDavBackup.Replacement replacement, Consumer<Result> callback) {
        if (!replacement.isCurrent()) {
            callback.accept(error(R.string.webdav_sync_changed));
            return;
        }
        if (running || pendingRestore != null) {
            callback.accept(error(R.string.webdav_sync_busy));
            return;
        }
        execute(replacement::upload, result -> {
            if (replacement.isCurrent() && result.error() == null && uploadError == R.string.webdav_sync_invalid_data) uploadError = 0;
            complete(replacement::isCurrent, result, false, uploadRevision, callback);
        });
    }

    public static void delete(WebDavSetting setting, int items, Consumer<Result> callback) {
        HttpUrl directory = requireDirectory(setting, callback);
        if (directory == null) return;
        BooleanSupplier current = setting.current();
        WebDavBackup backup = backup(directory, setting, current);
        runInBackground(() -> deleteBackups(backup, items), callback);
    }

    private static Result deleteBackups(WebDavBackup backup, int items) {
        int deleted = 0;
        for (int item : WebDavBackup.ITEMS) {
            if (!BackupSync.includes(items, item)) continue;
            try {
                if (backup.delete(item)) deleted |= item;
            } catch (IOException | RuntimeException e) {
                Result result = itemError(item, failure(e));
                if (deleted != 0) return error(R.string.webdav_delete_partial, itemNames(deleted), result.error());
                return result;
            }
        }
        return deleted == 0 ? error(R.string.webdav_no_backup) : Result.SUCCESS;
    }

    public static void download(WebDavSetting setting, BiConsumer<Result, WebDavBackup.Download> callback) {
        HttpUrl directory = requireDirectory(setting, result -> callback.accept(result, null));
        if (directory == null) return;
        saveSetting(setting, WebDavSetting.get());
        downloadPending = false;
        clearForegroundChecks();
        BooleanSupplier current = setting.current();
        WebDavBackup backup = backup(directory, setting, current);
        runInBackground(() -> download(backup, setting.items()), result -> finishDownload(current, result.status(), result.download(), callback));
    }

    private static DownloadResult download(WebDavBackup backup, int items) {
        try {
            return new DownloadResult(Result.SUCCESS, backup.download(items));
        } catch (IOException | RuntimeException e) {
            return new DownloadResult(failure(e), null);
        }
    }

    private static void finishDownload(BooleanSupplier session, Result result, WebDavBackup.Download download, BiConsumer<Result, WebDavBackup.Download> callback) {
        boolean current = session.getAsBoolean();
        if (download == null) {
            if (current) updateStatus(session, result);
        } else if (!current || download.isEmpty()) {
            download.close();
            result = error(current ? R.string.webdav_no_backup : R.string.webdav_sync_changed);
            download = null;
        } else {
            pendingRestore = download;
        }
        callback.accept(result, download);
    }

    public static void restore(WebDavSetting setting, WebDavBackup.Download download, Consumer<Result> callback) {
        BooleanSupplier current = setting.current();
        if (!current.getAsBoolean() || running || pendingRestore != download) {
            discard(download);
            callback.accept(error(current.getAsBoolean() ? R.string.webdav_sync_busy : R.string.webdav_sync_changed));
            return;
        }
        pendingRestore = null;
        execute(() -> {
            try (download) {
                download.restore();
            }
        }, result -> complete(current, result, false, uploadRevision, callback));
    }

    public static void discard(WebDavBackup.Download download) {
        if (pendingRestore != download) return;
        clearPendingRestore();
        schedulePendingUpload();
        runAutomatic();
    }

    private static void clearPendingRestore() {
        if (pendingRestore == null) return;
        pendingRestore.close();
        pendingRestore = null;
    }

    private static WebDavBackup backup(HttpUrl directory, WebDavSetting setting, BooleanSupplier current) {
        return new WebDavBackup(new WebDav(directory, setting.username(), setting.password(), current), setting, current);
    }

    private static HttpUrl requireDirectory(WebDavSetting setting, Consumer<Result> callback) {
        if (running || pendingRestore != null) {
            callback.accept(error(R.string.webdav_sync_busy));
            return null;
        }
        HttpUrl directory = WebDav.directory(setting.url());
        if (directory == null) callback.accept(error(R.string.webdav_invalid_url));
        return directory;
    }

    private static void execute(Operation operation, Consumer<Result> callback) {
        runInBackground(() -> run(operation), callback);
    }

    private static <T> void runInBackground(Supplier<T> operation, Consumer<T> callback) {
        running = true;
        Task.execute(() -> {
            T result = operation.get();
            App.post(() -> {
                running = false;
                callback.accept(result);
                schedulePendingUpload();
                runAutomatic();
            });
        });
    }

    private static Result run(Operation operation) {
        try {
            operation.run();
            return Result.SUCCESS;
        } catch (IOException | RuntimeException e) {
            return failure(e);
        }
    }

    private static Result failure(Exception cause) {
        return cause instanceof WebDavBackup.UploadFailure upload ? uploadFailure(upload) : errorForCause(cause);
    }

    private static Result errorForCause(Throwable cause) {
        if (cause instanceof CancellationException) return error(R.string.webdav_sync_changed);
        if (cause instanceof WebDav.HttpFailure http) return httpError(http.code);
        if (cause instanceof ConfigFolderBackup.MissingConfig missing) return itemError(BackupSync.CONFIG, error(R.string.webdav_missing_config, missing.getMessage()));
        if (cause instanceof WebDav.MissingEtag) return error(R.string.webdav_sync_etag);
        if (cause instanceof WebDav.FileTooLarge) return error(R.string.webdav_sync_too_large);
        if (cause instanceof JsonParseException || cause instanceof IllegalArgumentException) return error(R.string.webdav_sync_invalid_data);
        Log.w(TAG, cause.getClass().getSimpleName());
        return error(R.string.webdav_sync_failed);
    }

    private static Result uploadFailure(WebDavBackup.UploadFailure failure) {
        Throwable cause = failure.getCause();
        if (failure instanceof WebDavBackup.InvalidRemote remote) {
            Result detail = new Result(invalidRemoteReason(cause), R.string.webdav_sync_invalid_data, remote.replacement);
            return itemError(failure.item, detail);
        }
        int stage = switch (failure.step) {
            case PREPARE -> R.string.webdav_upload_prepare_failed;
            case PATHS -> R.string.webdav_upload_paths_failed;
            case READ -> R.string.webdav_upload_read_failed;
            case MERGE -> R.string.webdav_upload_merge_failed;
            case WRITE -> R.string.webdav_upload_write_failed;
        };
        Result reason = errorForCause(cause);
        String detail = ResUtil.getString(stage);
        if (reason.messageId() != R.string.webdav_sync_invalid_data && reason.messageId() != R.string.webdav_sync_failed) detail = ResUtil.getString(R.string.webdav_upload_error_detail, detail, reason.error());
        return itemError(failure.item, new Result(detail, reason.messageId()));
    }

    private static String invalidRemoteReason(Throwable cause) {
        if (cause instanceof Backup.InvalidKeepUpdates) return ResUtil.getString(R.string.webdav_remote_keep_updates_invalid);
        if (cause instanceof BackupSync.InvalidData data) {
            int field = switch (data.field) {
                case CONFIG -> R.string.device_backup_config;
                case HISTORY -> R.string.device_backup_history;
                case FAVORITES -> R.string.device_backup_keep;
                case DELETIONS -> R.string.webdav_remote_deletions;
            };
            return ResUtil.getString(R.string.webdav_remote_field_invalid, ResUtil.getString(field));
        }
        if (cause instanceof EOFException || cause instanceof ZipException) return ResUtil.getString(R.string.webdav_remote_compression_invalid);
        if (cause instanceof JsonParseException || cause instanceof IllegalStateException) return ResUtil.getString(R.string.webdav_remote_json_invalid);
        return ResUtil.getString(R.string.webdav_remote_data_invalid);
    }

    private static Result itemError(int item, Result reason) {
        return new Result(ResUtil.getString(R.string.webdav_upload_item_error, itemName(item), reason.error()), reason.messageId(), reason.replacement);
    }

    public static String itemName(int item) {
        int resId = switch (item) {
            case BackupSync.CONFIG -> R.string.device_backup_config;
            case BackupSync.SETTINGS -> R.string.device_backup_settings;
            case BackupSync.HISTORY -> R.string.device_backup_history;
            case BackupSync.KEEP -> R.string.device_backup_keep;
            default -> throw new IllegalArgumentException("Invalid WebDAV item");
        };
        return ResUtil.getString(resId);
    }

    public static String itemNames(int items) {
        List<String> names = new ArrayList<>();
        for (int item : WebDavBackup.ITEMS) if (BackupSync.includes(items, item)) names.add(itemName(item));
        return String.join(" / ", names);
    }

    private static void complete(BooleanSupplier current, Result result, boolean upload, long revision, Consumer<Result> callback) {
        if (current.getAsBoolean()) {
            updateStatus(current, result);
            if (upload) finishUpload(revision, result.messageId());
        } else if (result.error() == null) {
            result = error(R.string.webdav_sync_changed);
        }
        callback.accept(result);
    }

    private static void updateStatus(BooleanSupplier current, Result result) {
        if (result.error() != null) clearForegroundChecks();
        lastFailure = result.error() == null ? null : new LastFailure(current, result.error());
        long status = result.error() == null ? System.currentTimeMillis() : result.credentialsRequired() ? WebDavSetting.AUTH_REQUIRED : -1;
        WebDavSetting.putLastResult(status);
    }

    private static void finishUpload(long revision, int error) {
        if (revision != uploadRevision && canResumeUpload(error, uploadState == Upload.PLAYBACK_EXIT)) return;
        uploadError = error;
        if (error == 0) WebDavSetting.putPendingUpload(false);
        clearUploadSchedule();
    }

    public static Result error(int message, Object... args) {
        return new Result(ResUtil.getString(message, args), message);
    }

    private static Result httpError(int code) {
        if (code == 401) return error(R.string.webdav_auth_failed);
        if (code == 412) return error(R.string.webdav_sync_conflict);
        return error(R.string.webdav_sync_http, code);
    }

    private interface Operation {

        void run() throws IOException;
    }

    private record DownloadResult(Result status, WebDavBackup.Download download) {}

    private record LastFailure(BooleanSupplier current, String message) {}

    private record AutomaticResult(Result download, Result upload) {

        private Result status() {
            if (upload == null) return download;
            if (download == null || download.error() == null) return upload;
            if (upload.error() == null) return download;
            return upload.credentialsRequired() ? combineErrors(upload, download) : combineErrors(download, upload);
        }

        private static Result combineErrors(Result first, Result second) {
            return new Result(first.error() + "\n" + second.error(), first.messageId(), first.replacement);
        }
    }

    public record Result(String error, int messageId, WebDavBackup.Replacement replacement) {

        public Result(String error, int messageId) {
            this(error, messageId, null);
        }

        @Override
        public WebDavBackup.Replacement replacement() {
            return replacement != null && replacement.isCurrent() ? replacement : null;
        }

        public static final Result SUCCESS = new Result(null, 0);

        public boolean credentialsRequired() {
            return messageId == R.string.webdav_auth_failed;
        }
    }
}
