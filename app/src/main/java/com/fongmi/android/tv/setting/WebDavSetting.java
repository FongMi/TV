package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.db.BackupSync;
import com.github.catvod.utils.Prefers;

import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

public record WebDavSetting(String url, String username, String password, int items, boolean folders, boolean autoUpload, boolean autoDownload) {

    public static final String LAST_RESULT = "last_result";
    public static final long AUTH_REQUIRED = -2;
    public static final int RECORDS = BackupSync.HISTORY | BackupSync.KEEP;

    static final String PREFIX = "webdav_";

    private static final String URL = PREFIX + "url";
    private static final String USERNAME = PREFIX + "username";
    private static final String PASSWORD = PREFIX + "password";
    private static final String AUTO_UPLOAD = PREFIX + "auto_upload";
    private static final String AUTO_DOWNLOAD = PREFIX + "auto_download";
    private static final String ITEMS = PREFIX + "items";
    private static final String FOLDERS = PREFIX + "folders";
    private static final Set<String> SETTINGS = Set.of(URL, USERNAME, PASSWORD, AUTO_UPLOAD, AUTO_DOWNLOAD, ITEMS, FOLDERS);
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
        SharedPreferences preferences = Prefers.getPrefers();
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
        SharedPreferences.Editor editor = Prefers.getPrefers().edit();
        SETTINGS.forEach(editor::remove);
        editor.apply();
    }

    public static boolean isPreference(String key) {
        return key != null && SETTINGS.contains(key);
    }

    public static synchronized boolean restore(Map<String, ?> values) {
        if (SETTINGS.stream().noneMatch(values::containsKey)) return false;
        WebDavSetting previous = get();
        int items = values.get(ITEMS) instanceof Number number && BackupSync.valid(number.intValue()) ? number.intValue() : previous.items();
        WebDavSetting setting = previous.restoreConnection(values).options(items,
                BackupSync.includes(items, BackupSync.CONFIG) && (values.get(FOLDERS) instanceof Boolean value ? value : previous.folders()),
                values.get(AUTO_UPLOAD) instanceof Boolean value ? value : previous.autoUpload(),
                values.get(AUTO_DOWNLOAD) instanceof Boolean value ? value : previous.autoDownload());
        if (setting.equals(previous)) return false;
        revision++;
        setting.save(previous);
        return true;
    }

    private WebDavSetting restoreConnection(Map<String, ?> values) {
        if (values.get(URL) instanceof String url && values.get(USERNAME) instanceof String username && values.get(PASSWORD) instanceof String password) return connection(url, username, password);
        return this;
    }

    private void save(WebDavSetting previous) {
        boolean sameConnection = sameConnection(previous);
        int pending = autoUpload ? items : 0;
        if (autoUpload && previous.autoUpload() && sameConnection) {
            int changed = items & ~previous.items();
            if (folders != previous.folders()) changed |= BackupSync.CONFIG;
            pending &= pendingUploadItems() | changed;
        }
        SharedPreferences.Editor editor = preferences().edit().putInt(PENDING_UPLOAD, pending);
        if (!sameConnection) {
            editor.remove(LAST_RESULT);
            for (int item : new int[]{BackupSync.CONFIG, BackupSync.SETTINGS, BackupSync.HISTORY, BackupSync.KEEP}) editor.remove(UPLOAD_HASH + item);
        }
        if (!sameConnection || autoDownload != previous.autoDownload() || downloadItems() != previous.downloadItems()) clearDownloadEtags(editor, RECORDS);
        editor.apply();
        Prefers.getPrefers().edit().putString(URL, url).putString(USERNAME, username).putString(PASSWORD, password)
                .putInt(ITEMS, items).putBoolean(FOLDERS, folders)
                .putBoolean(AUTO_UPLOAD, autoUpload).putBoolean(AUTO_DOWNLOAD, autoDownload).apply();
    }

    public boolean sameConnection(WebDavSetting other) {
        return url.equals(other.url()) && username.equals(other.username()) && password.equals(other.password());
    }

    public static int pendingUploadItems() {
        Object pending = preferences().getAll().get(PENDING_UPLOAD);
        if (pending instanceof Integer items) return items;
        return Boolean.TRUE.equals(pending) ? get().items() : 0;
    }

    public static void putPendingUploadItems(int items) {
        preferences().edit().putInt(PENDING_UPLOAD, items).apply();
    }

    public static String getDownloadEtag(int item) {
        return preferences().getString(DOWNLOAD_ETAG + item, null);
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
