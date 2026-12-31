package com.fongmi.android.tv.bean;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.github.catvod.utils.Prefers;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import com.google.gson.annotations.SerializedName;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class Backup {

    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LAZILY_PARSED_NUMBER).create();
    private static final int MAX_SNAPSHOT_BYTES = 24 * 1024 * 1024;

    @SerializedName("site")
    private List<Site> site;
    @SerializedName("live")
    private List<Live> live;
    @SerializedName("keep")
    private List<Keep> keep;
    @SerializedName("keepUpdates")
    private List<KeepUpdate> keepUpdates;
    @SerializedName("config")
    private List<Config> config;
    @SerializedName("history")
    private List<History> history;
    @SerializedName("deletions")
    private List<RecordDeletion> deletions;
    @SerializedName("prefers")
    private Map<String, ?> prefers;

    public static Backup create() {
        AppDatabase db = AppDatabase.get();
        return db.runInTransaction(() -> create(db));
    }

    private static Backup create(AppDatabase db) {
        Backup backup = new Backup();
        backup.setPrefers(Prefers.getPrefers().getAll());
        backup.setSite(db.getSiteDao().findAll());
        backup.setLive(db.getLiveDao().findAll());
        backup.setKeep(db.getKeepDao().findAll());
        backup.keepUpdates = db.getKeepDao().getUpdates();
        backup.setConfig(db.getConfigDao().findAll());
        backup.setHistory(db.getHistoryDao().findAll());
        backup.setDeletions(db.getRecordDeletionDao().findAll());
        return backup;
    }

    public static Backup read(InputStream snapshot) throws IOException {
        Backup backup = parse(expand(snapshot));
        if (backup == null || !backup.hasLocalRecords()) throw new IOException("Invalid backup");
        return backup;
    }

    private boolean hasLocalRecords() {
        return !getConfig().isEmpty() && site != null && live != null && keep != null && history != null;
    }

    public static Backup parse(String json) {
        return GSON.fromJson(json, Backup.class);
    }

    public byte[] encode() throws IOException {
        byte[] json = toString().getBytes(StandardCharsets.UTF_8);
        if (json.length > MAX_SNAPSHOT_BYTES) throw new IOException("Backup too large");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(json);
        }
        return bytes.toByteArray();
    }

    public static String expand(InputStream snapshot) throws IOException {
        ByteArrayOutputStream json = new ByteArrayOutputStream();
        try (GZIPInputStream gzip = new GZIPInputStream(snapshot)) {
            byte[] buffer = new byte[8192];
            int size;
            while ((size = gzip.read(buffer)) != -1) {
                if (size > MAX_SNAPSHOT_BYTES - json.size()) throw new IOException("Backup too large");
                json.write(buffer, 0, size);
            }
        }
        return new String(json.toByteArray(), StandardCharsets.UTF_8);
    }

    public void restore() {
        AppDatabase db = AppDatabase.get();
        db.runInTransaction(() -> restoreRecords(db));
        WebDavSetting.clearDownloadEtags(WebDavSetting.RECORDS);
        getPrefers().forEach(this::restoreSetting);
    }

    private void restoreRecords(AppDatabase db) {
        List<Device> devices = db.getDeviceDao().findAll();
        db.clearAllTables();
        db.getDeviceDao().insert(devices);
        db.getSiteDao().insertOrUpdate(getSite());
        db.getLiveDao().insertOrUpdate(getLive());
        db.getKeepDao().insertOrUpdate(getKeep());
        if (keepUpdates != null && !keepUpdates.isEmpty()) db.getKeepDao().saveUpdates(keepUpdates);
        db.getConfigDao().insertOrUpdate(getConfig());
        db.getHistoryDao().insertOrUpdate(getHistory());
        db.getRecordDeletionDao().insertOrUpdate(getDeletions());
    }

    private void restoreSetting(String key, Object value) {
        if (value instanceof Number number && isLongSetting(key)) Prefers.put(key, number.longValue());
        else Prefers.put(key, value);
    }

    private boolean isLongSetting(String key) {
        return key.equals("danmaku_duration") || key.equals("danmaku_fixed_duration") || key.equals("keep_notice") || key.startsWith("module_update_");
    }

    public List<Site> getSite() {
        return site == null ? Collections.emptyList() : site;
    }

    public void setSite(List<Site> site) {
        this.site = site;
    }

    public List<Live> getLive() {
        return live == null ? Collections.emptyList() : live;
    }

    public void setLive(List<Live> live) {
        this.live = live;
    }

    public List<Keep> getKeep() {
        return keep == null ? Collections.emptyList() : keep;
    }

    public void setKeep(List<Keep> keep) {
        this.keep = keep;
    }

    public void collectKeepUpdates() {
        keepUpdates = getKeep().stream().filter(item -> item.getUpdate() != null).map(item -> item.getUpdate().forSync(item.getKey())).toList();
    }

    public void attachKeepUpdates() {
        if (keepUpdates == null) throw new InvalidKeepUpdates();
        Map<String, Keep> favorites = new HashMap<>();
        for (Keep item : getKeep()) favorites.put(item.getKey(), item);
        for (KeepUpdate update : keepUpdates) {
            if (update == null || !update.isValid()) throw new InvalidKeepUpdates();
            Keep item = favorites.remove(update.key());
            if (item == null || item.getCreateTime() != update.createTime()) throw new InvalidKeepUpdates();
            item.setUpdate(update);
        }
    }

    public static final class InvalidKeepUpdates extends IllegalArgumentException {

        private InvalidKeepUpdates() {
            super("keepUpdates");
        }
    }

    public List<Config> getConfig() {
        return config == null ? Collections.emptyList() : config;
    }

    public void setConfig(List<Config> config) {
        this.config = config;
    }

    public List<History> getHistory() {
        return history == null ? Collections.emptyList() : history;
    }

    public void setHistory(List<History> history) {
        this.history = history;
    }

    public List<RecordDeletion> getDeletions() {
        return deletions == null ? Collections.emptyList() : deletions;
    }

    public void setDeletions(List<RecordDeletion> deletions) {
        this.deletions = deletions.isEmpty() ? null : deletions;
    }

    public Map<String, ?> getPrefers() {
        return prefers == null ? new HashMap<>() : prefers;
    }

    public void setPrefers(Map<String, ?> prefers) {
        this.prefers = prefers;
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }
}
