package com.fongmi.android.tv.bean;

import androidx.annotation.NonNull;
import androidx.room.Entity;

import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.BackupSync;
import com.google.gson.annotations.SerializedName;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Entity(primaryKeys = {"source", "item", "key"})
public class RecordDeletion {

    @NonNull
    @SerializedName("source")
    private final String source;
    @SerializedName("item")
    private final int item;
    @NonNull
    @SerializedName("key")
    private final String key;
    @SerializedName("time")
    private final long time;

    public RecordDeletion(@NonNull String source, int item, @NonNull String key, long time) {
        this.source = source;
        this.item = item;
        this.key = key;
        this.time = time;
    }

    @NonNull
    public String getSource() {
        return source;
    }

    public int getItem() {
        return item;
    }

    @NonNull
    public String getKey() {
        return key;
    }

    public long getTime() {
        return time;
    }

    public RecordDeletion source(String url) {
        return source.equals(url) ? this : new RecordDeletion(url, item, key, time);
    }

    public Identity identity() {
        return new Identity(source, item, key);
    }

    public boolean valid() {
        return source != null && !source.isEmpty() && (item == BackupSync.HISTORY || item == BackupSync.KEEP) && key != null && key.split(AppDatabase.SYMBOL, -1).length == 2 && time > 0;
    }

    public static Identity identity(String source, int item, String key, int cid) {
        return new Identity(source, item, recordKey(key, cid));
    }

    public static RecordDeletion find(AppDatabase db, int item, int cid, String key) {
        return db.getRecordDeletionDao().find(cid, item, recordKey(key, cid));
    }

    public static RecordDeletion replacedHistory(String source, History previous, History latest) {
        return new RecordDeletion(source, BackupSync.HISTORY, recordKey(previous.getKey(), previous.getCid()), latest.getCreateTime());
    }

    public static boolean rememberHistory(AppDatabase db, int cid, List<History> records) {
        if (records.isEmpty()) return false;
        Config config = db.getConfigDao().findById(cid);
        if (config == null || config.getType() != 0) return false;
        long time = System.currentTimeMillis();
        boolean changed = false;
        for (History record : records) changed |= remember(db, config, BackupSync.HISTORY, record.getKey(), Math.max(time, record.getCreateTime()));
        return changed;
    }

    public static boolean rememberKeep(AppDatabase db, List<Keep> records) {
        if (records.isEmpty()) return false;
        Map<Integer, Config> configs = new HashMap<>();
        for (Config config : db.getConfigDao().findByType(0)) configs.put(config.getId(), config);
        long time = System.currentTimeMillis();
        boolean changed = false;
        for (Keep record : records) {
            Config config = configs.get(record.getCid());
            if (config != null) changed |= remember(db, config, BackupSync.KEEP, record.getKey(), Math.max(time, record.getCreateTime()));
        }
        return changed;
    }

    private static boolean remember(AppDatabase db, Config config, int item, String key, long time) {
        String record = recordKey(key, config.getId());
        if (record.isEmpty() || config.isEmpty()) return false;
        db.getRecordDeletionDao().remember(config.getUrl(), item, record, time);
        return true;
    }

    private static String recordKey(String key, int cid) {
        String suffix = AppDatabase.SYMBOL + cid;
        if (key == null || !key.endsWith(suffix)) return "";
        String record = key.substring(0, key.length() - suffix.length());
        return record.split(AppDatabase.SYMBOL, -1).length == 2 ? record : "";
    }

    public record Identity(String source, int item, String key) {}
}
