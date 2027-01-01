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
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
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

import javax.net.ssl.SSLException;

import okhttp3.HttpUrl;

public final class WebDavSync {

    private static final String TAG = WebDavSync.class.getSimpleName();
    private static final long FOLDER_CHECK_INTERVAL = TimeUnit.MINUTES.toMillis(5);
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTINGS = (preferences, key) -> onLocalChange(BackupSync.SETTINGS);
    private static final InvalidationTracker.Observer CONFIG = new InvalidationTracker.Observer("Config") {
        @Override
        public void onInvalidated(@NonNull Set<String> tables) {
            onLocalChange(BackupSync.CONFIG);
        }
    };

    private static boolean running;
    private static int downloadPending;
    private static int downloadingItems;
    private static int observedItems;
    private static int uploadReady;
    private static int priorityItems;
    private static int confirmationItems;
    private static int uploadError;
    private static LastFailure lastFailure;
    private static WebDavBackup.Download pendingRestore;
    private static Result pendingUploadConfirmation;
    private static int changedDuringUpload;
    private static long nextFolderCheck;

    public static void onForeground() {
        if (!PermissionUtil.hasLocalNetwork(App.get())) return;
        WebDavSetting setting = WebDavSetting.get();
        updateUploadObservers(setting);
        uploadError = 0;
        long now = SystemClock.elapsedRealtime();
        if (setting.autoUpload() && setting.folders() && now >= nextFolderCheck) {
            nextFolderCheck = now + FOLDER_CHECK_INTERVAL;
            markPendingUpload(BackupSync.CONFIG);
        }
        queuePendingUpload(setting);
        requestDownload(setting, setting.downloadItems());
        runAutomatic();
    }

    public static void onBackground() {
        downloadPending = 0;
    }

    public static void onRecordsOpened(int item) {
        if (credentialsRequired()) return;
        requestDownload(WebDavSetting.get(), item);
        runAutomatic();
    }

    private static void requestDownload(WebDavSetting setting, int items) {
        if (!setting.autoDownload()) return;
        downloadPending |= items & setting.downloadItems() & ~downloadingItems;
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
        queuePendingUpload(setting);
        if (!previous.autoDownload() || !setting.sameConnection(previous) || setting.downloadItems() != previous.downloadItems()) requestDownload(setting, setting.downloadItems());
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
        clearPendingSync();
        updateUploadObservers(WebDavSetting.get());
    }

    public static void onSettingsRestored() {
        WebDavSetting setting = WebDavSetting.get();
        nextFolderCheck = 0;
        clearPendingSync();
        updateUploadObservers(setting);
        queuePendingUpload(setting);
        runAutomatic();
    }

    private static void clearPendingSync() {
        changedDuringUpload = 0;
        uploadError = 0;
        lastFailure = null;
        uploadReady = 0;
        priorityItems = 0;
        downloadPending = 0;
        downloadingItems = 0;
        pendingUploadConfirmation = null;
        confirmationItems = 0;
        clearPendingRestore();
    }

    public static void onLocalChange(int item) {
        postUpload(item, false);
    }

    public static void onPlaybackExit() {
        postUpload(BackupSync.HISTORY, true);
    }

    public static void onRecordDeletion(int item) {
        postUpload(item, true);
    }

    public static void onHistoryProgress() {
        if (!shouldUpload(WebDavSetting.get(), BackupSync.HISTORY)) return;
        App.post(() -> markPendingUpload(BackupSync.HISTORY));
    }

    private static void postUpload(int item, boolean priority) {
        if (shouldUpload(WebDavSetting.get(), item)) App.post(() -> queueUpload(item, priority));
    }

    private static boolean shouldUpload(WebDavSetting setting, int item) {
        return setting.autoUpload() && BackupSync.includes(setting.items(), item);
    }

    private static void queueUpload(int item, boolean priority) {
        WebDavSetting setting = WebDavSetting.get();
        if (!shouldUpload(setting, item)) return;
        markPendingUpload(item);
        if (priority) priorityItems |= item;
        if (credentialsRequired()) return;
        uploadError = 0;
        uploadReady |= item & setting.items();
        runAutomatic();
    }

    private static void markPendingUpload(int item) {
        synchronized (WebDavSetting.class) {
            WebDavSetting setting = WebDavSetting.get();
            int selected = item & setting.items();
            if (!setting.autoUpload() || selected == 0) return;
            if (running) changedDuringUpload |= selected;
            int pending = WebDavSetting.pendingUploadItems();
            if ((pending | selected) != pending) WebDavSetting.putPendingUploadItems(pending | selected);
        }
    }

    private static void queuePendingUpload(WebDavSetting setting) {
        if (setting.autoUpload() && uploadError == 0) uploadReady |= WebDavSetting.pendingUploadItems() & setting.items();
    }

    private static void runAutomatic() {
        if (running || pendingRestore != null || awaitingUploadConfirmation() || (uploadReady == 0 && downloadPending == 0) || !PermissionUtil.hasLocalNetwork(App.get())) return;
        WebDavSetting setting = WebDavSetting.get();
        HttpUrl directory = WebDav.directory(setting.url());
        if (directory == null) return;
        int upload = setting.autoUpload() && uploadError == 0 ? uploadReady & setting.items() & ~confirmationItems : 0;
        confirmationItems = 0;
        int priority = priorityItems & upload;
        int download = priority == 0 && setting.autoDownload() ? downloadPending & setting.downloadItems() : 0;
        uploadReady = 0;
        priorityItems &= ~upload;
        if (priority == 0) downloadPending = 0;
        if (upload == 0 && download == 0) return;
        downloadingItems = download;
        changedDuringUpload = 0;
        BooleanSupplier current = setting.current();
        WebDavBackup backup = backup(directory, setting, current);
        runInBackground(() -> syncAutomatic(backup, download, upload, priority), result -> finishAutomatic(current, priority, result));
    }

    private static AutomaticResult syncAutomatic(WebDavBackup backup, int download, int upload, int priority) {
        Result downloadResult = download == 0 ? null : run(() -> backup.restoreRecords(download));
        UploadOutcome uploadResult = upload == 0 ? null : upload(() -> backup.uploadAutomatic(priority, upload), true);
        return new AutomaticResult(downloadResult, uploadResult);
    }

    private static void finishAutomatic(BooleanSupplier current, int priority, AutomaticResult result) {
        downloadingItems = 0;
        if (!current.getAsBoolean()) return;
        UploadOutcome upload = result.upload();
        if (upload != null) {
            priorityItems |= priority & ~upload.completed();
            finishUpload(current, upload);
        }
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

    public static void checkConnection(WebDavSetting setting, Consumer<Result> callback) {
        HttpUrl directory = requireDirectory(setting, callback);
        if (directory == null) return;
        int item = Integer.lowestOneBit(setting.items());
        execute(() -> new WebDav(directory, setting.username(), setting.password()).checkConnection(WebDavBackup.name(item)), result -> {
            if (result.error() == null) resumeAfterAuth(setting);
            callback.accept(result);
        });
    }

    private static void resumeAfterAuth(WebDavSetting checked) {
        WebDavSetting setting = WebDavSetting.get();
        if (!checked.sameConnection(setting)) return;
        if (!credentialsRequired()) return;
        uploadError = 0;
        if (WebDavSetting.getLastResult() == WebDavSetting.AUTH_REQUIRED) WebDavSetting.putLastResult(0);
        queuePendingUpload(setting);
        requestDownload(setting, setting.downloadItems());
    }

    public static void upload(WebDavSetting setting, BackupProgress progress, Consumer<Result> callback) {
        HttpUrl directory = requireDirectory(setting, callback);
        if (directory == null) return;
        saveSetting(setting, WebDavSetting.get());
        changedDuringUpload = 0;
        BooleanSupplier current = setting.current();
        WebDavBackup backup = new WebDavBackup(new WebDav(directory, setting.username(), setting.password(), current), setting, current, progress);
        runInBackground(() -> upload(backup::upload, false), outcome -> {
            finishUpload(current, outcome);
            complete(current, outcome.result(), callback);
        });
    }

    private static UploadOutcome upload(Upload operation, boolean automatic) {
        try {
            WebDavBackup.UploadReport report = operation.run();
            Result result = report.error() == null ? Result.SUCCESS : failure(report.error());
            Result retry = report.retry() == null || report.retry() == report.error() ? result : failure(report.retry());
            if (automatic) return new UploadOutcome(retry, retry.messageId(), report.completed());
            List<UploadDecision> decisions = report.decisions().stream().map(WebDavSync::uploadDecision).toList();
            return new UploadOutcome(new Result(result.error(), result.messageId(), decisions, result.itemFailure()), retry.messageId(), report.completed());
        } catch (IOException | RuntimeException e) {
            Result result = failure(e);
            return new UploadOutcome(result, result.messageId(), 0);
        }
    }

    private static UploadDecision uploadDecision(WebDavBackup.UploadFailure failure) {
        Throwable cause = failure.getCause();
        String reason = failure instanceof WebDavBackup.InvalidRemote ? invalidRemoteReason(cause) : errorForCause(cause).error();
        return new UploadDecision(failure.replacement, reason);
    }

    public static void beginUploadConfirmation(Result result) {
        pendingUploadConfirmation = result;
        for (UploadDecision decision : result.decisions()) confirmationItems |= decision.replacement().item();
    }

    public static void endUploadConfirmation(Result result) {
        if (pendingUploadConfirmation != result) return;
        pendingUploadConfirmation = null;
        if (uploadReady == 0) confirmationItems = 0;
        runAutomatic();
    }

    private static boolean awaitingUploadConfirmation() {
        if (pendingUploadConfirmation != null && pendingUploadConfirmation.decisions().isEmpty()) pendingUploadConfirmation = null;
        return pendingUploadConfirmation != null;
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
        changedDuringUpload = 0;
        execute(replacement::upload, result -> {
            if (replacement.isCurrent() && result.error() == null) {
                clearUploadedItems(replacement::isCurrent, replacement.item());
                confirmationItems &= ~replacement.item();
                if (uploadError == R.string.webdav_sync_invalid_data) uploadError = 0;
            }
            complete(replacement::isCurrent, result, callback);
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

    public static void download(WebDavSetting setting, BackupProgress progress, BiConsumer<Result, WebDavBackup.Download> callback) {
        HttpUrl directory = requireDirectory(setting, result -> callback.accept(result, null));
        if (directory == null) return;
        WebDavSetting previous = WebDavSetting.get();
        saveSetting(setting, previous);
        if (!setting.equals(previous)) queuePendingUpload(setting);
        downloadPending = 0;
        BooleanSupplier current = setting.current();
        WebDavBackup backup = new WebDavBackup(new WebDav(directory, setting.username(), setting.password(), current), setting, current, progress);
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
        }, result -> finishRestore(current, download, result, callback));
    }

    private static void finishRestore(BooleanSupplier current, WebDavBackup.Download download, Result result, Consumer<Result> callback) {
        if (result.error() == null && download.webDavSettingsChanged()) callback.accept(result);
        else complete(current, result, callback);
    }

    public static void discard(WebDavBackup.Download download) {
        if (pendingRestore != download) return;
        clearPendingRestore();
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
        if (running || pendingRestore != null || awaitingUploadConfirmation()) {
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

    static Result failure(Throwable cause) {
        return cause instanceof WebDavBackup.UploadFailure upload ? uploadFailure(upload) : errorForCause(cause);
    }

    private static Result errorForCause(Throwable cause) {
        if (cause instanceof CancellationException) return error(R.string.webdav_sync_changed);
        if (cause instanceof WebDav.HttpFailure http) return httpError(http.code);
        if (cause instanceof ConfigFolderBackup.MissingConfig missing) {
            String detail = ResUtil.getString(R.string.webdav_missing_config, missing.getMessage());
            return itemError(BackupSync.CONFIG, new Result(detail, R.string.webdav_missing_config, List.of(), true));
        }
        if (cause instanceof WebDav.MissingEtag) return error(R.string.webdav_sync_etag);
        if (cause instanceof WebDav.FileTooLarge) return error(R.string.webdav_sync_too_large);
        if (cause instanceof BackupFailure failure) return error(failure.reason().message());
        if (cause instanceof ConfigFolderBackup.InstallFailure || cause instanceof SettingsRestoreJournal.CommittedRestoreException) return error(BackupFailure.forRestore(cause).message());
        if (cause instanceof InterruptedIOException) return error(R.string.backup_error_timeout);
        if (cause instanceof SSLException) return error(R.string.backup_error_tls);
        if (cause instanceof ConnectException || cause instanceof UnknownHostException || cause instanceof NoRouteToHostException) return error(R.string.backup_error_connection);
        if (cause instanceof EOFException || cause instanceof ZipException) return error(R.string.webdav_remote_compression_invalid);
        if (cause instanceof JsonParseException || cause instanceof IllegalArgumentException) return error(R.string.webdav_sync_invalid_data);
        Log.w(TAG, cause.getClass().getSimpleName());
        return error(R.string.webdav_sync_failed);
    }

    private static Result uploadFailure(WebDavBackup.UploadFailure failure) {
        Throwable cause = failure.getCause();
        if (failure instanceof WebDavBackup.InvalidRemote) {
            Result detail = new Result(invalidRemoteReason(cause), R.string.webdav_sync_invalid_data, List.of(), true);
            return itemError(failure.item, detail);
        }
        Result reason = errorForCause(cause);
        String detail = ResUtil.getString(failure.step.message);
        if (reason.messageId() != R.string.webdav_sync_invalid_data && reason.messageId() != R.string.webdav_sync_failed) detail = ResUtil.getString(R.string.webdav_upload_error_detail, detail, reason.error());
        return itemError(failure.item, new Result(detail, reason.messageId(), List.of(), failure.canSkip()));
    }

    private static String invalidRemoteReason(Throwable cause) {
        if (cause instanceof Backup.InvalidKeepUpdates) return ResUtil.getString(R.string.webdav_remote_keep_updates_invalid);
        if (cause instanceof BackupSync.InvalidData data) {
            int field = switch (data.field) {
                case CONFIG -> R.string.device_backup_config;
                case HISTORY, TRACKS -> R.string.device_backup_history;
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
        return new Result(ResUtil.getString(R.string.webdav_upload_item_error, itemName(item), reason.error()), reason.messageId(), reason.decisions, reason.itemFailure);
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

    private static void complete(BooleanSupplier current, Result result, Consumer<Result> callback) {
        if (current.getAsBoolean()) {
            updateStatus(current, result);
        } else if (result.error() == null) {
            result = error(R.string.webdav_sync_changed);
        }
        callback.accept(result);
    }

    private static void updateStatus(BooleanSupplier current, Result result) {
        if (result.credentialsRequired()) {
            downloadPending = 0;
            uploadReady = 0;
        }
        lastFailure = result.error() == null ? null : new LastFailure(current, result.error());
        long status = result.error() == null ? System.currentTimeMillis() : result.credentialsRequired() ? WebDavSetting.AUTH_REQUIRED : -1;
        WebDavSetting.putLastResult(status);
    }

    private static void finishUpload(BooleanSupplier current, UploadOutcome upload) {
        if (!current.getAsBoolean()) return;
        clearUploadedItems(current, upload.completed());
        if (changedDuringUpload != 0 && upload.uploadError() != R.string.webdav_auth_failed) return;
        uploadError = upload.uploadError();
    }

    private static void clearUploadedItems(BooleanSupplier current, int completed) {
        synchronized (WebDavSetting.class) {
            if (!current.getAsBoolean()) return;
            int uploaded = completed & ~changedDuringUpload;
            int pending = WebDavSetting.pendingUploadItems();
            if ((pending & uploaded) != 0) WebDavSetting.putPendingUploadItems(pending & ~uploaded);
            uploadReady &= ~uploaded;
            priorityItems &= ~uploaded;
        }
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

    private interface Upload {

        WebDavBackup.UploadReport run() throws IOException;
    }

    private record UploadOutcome(Result result, int uploadError, int completed) {}

    private record DownloadResult(Result status, WebDavBackup.Download download) {}

    private record LastFailure(BooleanSupplier current, String message) {}

    private record AutomaticResult(Result download, UploadOutcome upload) {

        private Result status() {
            if (upload == null) return download;
            Result uploaded = upload.result();
            if (download == null || download.error() == null) return uploaded;
            if (uploaded.error() == null) return download;
            return uploaded.credentialsRequired() ? combineErrors(uploaded, download) : combineErrors(download, uploaded);
        }

        private static Result combineErrors(Result first, Result second) {
            return new Result(first.error() + "\n" + second.error(), first.messageId());
        }
    }

    public record UploadDecision(WebDavBackup.Replacement replacement, String error) {}

    public record Result(String error, int messageId, List<UploadDecision> decisions, boolean itemFailure) {

        public Result(String error, int messageId) {
            this(error, messageId, List.of(), false);
        }

        @Override
        public List<UploadDecision> decisions() {
            return decisions.isEmpty() || decisions.get(0).replacement().isCurrent() ? decisions : List.of();
        }

        public static final Result SUCCESS = new Result(null, 0);

        public boolean credentialsRequired() {
            return messageId == R.string.webdav_auth_failed;
        }
    }
}
