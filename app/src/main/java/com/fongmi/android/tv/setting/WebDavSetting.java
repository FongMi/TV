package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.db.BackupSync;

import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

public record WebDavSetting(String url, String username, String password, int items, boolean folders, boolean autoUpload, boolean autoDownload) {

    public static final String LAST_RESULT = "last_result";
    public static final long AUTH_REQUIRED = -2;
    public static final int RECORDS = BackupSync.HISTORY | BackupSync.KEEP;

    private static final String URL = "url";
    private static final String USERNAME = "username";
    private static final String PASSWORD = "password";
    private static final String AUTO_UPLOAD = "auto_upload";
    private static final String AUTO_DOWNLOAD = "auto_download";
    private static final String ITEMS = "items";
    private static final String FOLDERS = "folders";
    private static final String PENDING_UPLOAD = "pending_upload";
    private static final String DOWNLOAD_ETAG = "download_etag_";
    private static final String CONFIG_PATHS = "config_paths";
    private static final String UPLOAD_HASH = "upload_hash_";

    private static volatile long revision;

    public WebDavSetting {
        if (!url.isEmpty() && !url.endsWith("/")) url += "/";
    }

    public BooleanSupplier current() {
        long expected = revision;
        return () -> expected == revision && equals(get());
    }

    public static WebDavSetting get() {
        SharedPreferences preferences = preferences();
        int items = preferences.getInt(ITEMS, RECORDS);
        boolean folders = BackupSync.includes(items, BackupSync.CONFIG) && preferences.getBoolean(FOLDERS, false);
        return new WebDavSetting(preferences.getString(URL, ""), preferences.getString(USERNAME, ""), preferences.getString(PASSWORD, ""), items, folders,
                preferences.getBoolean(AUTO_UPLOAD, false), preferences.getBoolean(AUTO_DOWNLOAD, false));
    }

    public WebDavSetting connection(String url, String username, String password) {
        return new WebDavSetting(url, username, password, items, folders, autoUpload, autoDownload);
    }

    public WebDavSetting options(int items, boolean folders, boolean upload, boolean download) {
        return new WebDavSetting(url, username, password, items, folders, upload, download);
    }

    public int downloadItems() {
        return items & RECORDS;
    }

    public void save() {
        synchronized (WebDavSetting.class) {
            WebDavSetting previous = get();
            if (!equals(previous)) revision++;
            save(previous);
        }
    }

    public static synchronized void reset() {
        revision++;
        preferences().edit().clear().apply();
    }

    private void save(WebDavSetting previous) {
        boolean sameConnection = sameConnection(previous);
        boolean pending = autoUpload && (hasPendingUpload() || !previous.autoUpload() || !sameConnection || items != previous.items() || folders != previous.folders());
        SharedPreferences.Editor editor = preferences().edit().putString(URL, url).putString(USERNAME, username).putString(PASSWORD, password)
                .putInt(ITEMS, items).putBoolean(FOLDERS, folders)
                .putBoolean(AUTO_UPLOAD, autoUpload).putBoolean(AUTO_DOWNLOAD, autoDownload).putBoolean(PENDING_UPLOAD, pending);
        if (!sameConnection) {
            editor.remove(LAST_RESULT);
            for (int item : new int[]{BackupSync.CONFIG, BackupSync.SETTINGS, BackupSync.HISTORY, BackupSync.KEEP}) editor.remove(UPLOAD_HASH + item);
        }
        if (!sameConnection || autoDownload != previous.autoDownload() || downloadItems() != previous.downloadItems()) clearDownloadEtags(editor, RECORDS);
        editor.apply();
    }

    public boolean sameConnection(WebDavSetting other) {
        return url.equals(other.url()) && username.equals(other.username()) && password.equals(other.password());
    }

    public static boolean hasPendingUpload() {
        return preferences().getBoolean(PENDING_UPLOAD, false);
    }

    public static void putPendingUpload(boolean pending) {
        preferences().edit().putBoolean(PENDING_UPLOAD, pending).apply();
    }

    public static String getDownloadEtag(int item) {
        return preferences().getString(DOWNLOAD_ETAG + item, null);
    }

    public static void putDownloadEtag(int item, String etag) {
        preferences().edit().putString(DOWNLOAD_ETAG + item, etag).apply();
    }

    public static void clearDownloadEtags(int items) {
        if (!BackupSync.includes(items, RECORDS)) return;
        SharedPreferences.Editor editor = preferences().edit();
        clearDownloadEtags(editor, items);
        editor.apply();
    }

    private static void clearDownloadEtags(SharedPreferences.Editor editor, int items) {
        if (BackupSync.includes(items, BackupSync.HISTORY)) editor.remove(DOWNLOAD_ETAG + BackupSync.HISTORY);
        if (BackupSync.includes(items, BackupSync.KEEP)) editor.remove(DOWNLOAD_ETAG + BackupSync.KEEP);
    }

    public static long getLastResult() {
        return preferences().getLong(LAST_RESULT, 0);
    }

    public static void putLastResult(long result) {
        preferences().edit().putLong(LAST_RESULT, result).apply();
    }

    private static String configPathsKey() {
        WebDavSetting setting = get();
        return CONFIG_PATHS + setting.url() + "\n" + setting.username();
    }

    public static String getConfigPaths() {
        return preferences().getString(configPathsKey(), "{}");
    }

    public static void putConfigPaths(String paths) {
        preferences().edit().putString(configPathsKey(), paths).apply();
    }

    public static String getUploadHash(int item) {
        return preferences().getString(UPLOAD_HASH + item, "");
    }

    public static void putUploadHash(int item, String hash) {
        preferences().edit().putString(UPLOAD_HASH + item, hash).apply();
    }

    public static void clearBackupState(int item) {
        SharedPreferences.Editor editor = preferences().edit().remove(UPLOAD_HASH + item);
        clearDownloadEtags(editor, item);
        editor.apply();
    }

    public static void saveRestoreState(Set<Integer> items, Map<Integer, String> etags, String paths) {
        SharedPreferences.Editor editor = preferences().edit();
        if (paths != null) editor.putString(configPathsKey(), paths);
        if (items.contains(BackupSync.CONFIG)) clearDownloadEtags(editor, RECORDS);
        etags.forEach((item, etag) -> editor.putString(DOWNLOAD_ETAG + item, etag));
        for (int item : items) editor.remove(UPLOAD_HASH + item);
        editor.apply();
    }

    public static SharedPreferences preferences() {
        return App.get().getSharedPreferences("webdav", Context.MODE_PRIVATE);
    }
}
