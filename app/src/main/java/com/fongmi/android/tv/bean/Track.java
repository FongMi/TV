package com.fongmi.android.tv.bean;

import android.text.TextUtils;

import androidx.media3.common.C;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.db.dao.TrackDao;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity(indices = @Index(value = {"key", "type", "role"}, unique = true))
public class Track {

    public static final int ROLE_PRIMARY = 0;
    public static final int ROLE_SECONDARY = 1;

    @PrimaryKey(autoGenerate = true)
    private int id;
    private int type;
    private int role;
    private int ordinal;
    private String key;
    private String name;
    private String format;
    private String label;
    private String language;
    private String mimeType;
    private boolean selected;
    @ColumnInfo(defaultValue = "0")
    private long updateTime;

    public Track(int type, String name, String format) {
        this.type = type;
        this.name = name;
        this.format = format;
        this.role = ROLE_PRIMARY;
        this.ordinal = -1;
    }

    public static List<Track> find(String key) {
        if (TextUtils.isEmpty(key)) return Collections.emptyList();
        AppDatabase db = AppDatabase.get();
        TrackDao dao = db.getTrackDao();
        List<Track> tracks = dao.find(key);
        String detached = TrackBackup.detachedKey(db, key);
        if (detached == null) return tracks;
        List<Track> retained = dao.find(detached);
        if (retained.isEmpty()) return tracks;
        List<Track> available = new ArrayList<>(tracks);
        for (Track item : retained) if (tracks.stream().noneMatch(track -> track.type == item.type && track.role == item.role)) available.add(item.key(key));
        return available;
    }

    public static void delete(String key) {
        if (TextUtils.isEmpty(key)) return;
        delete(AppDatabase.get(), key);
        WebDavSync.onLocalChange(BackupSync.HISTORY);
    }

    static void delete(AppDatabase db, String key) {
        String detached = TrackBackup.detachedKey(db, key);
        if (detached != null) db.getTrackDao().delete(detached);
        db.getTrackDao().delete(key);
    }

    public static void clearSecondary(String key) {
        Track track = new Track(C.TRACK_TYPE_TEXT, null, null);
        track.setRole(ROLE_SECONDARY);
        track.key(key).save();
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public int getType() {
        return type;
    }

    public void setType(int type) {
        this.type = type;
    }

    public int getRole() {
        return role;
    }

    public void setRole(int role) {
        this.role = role;
    }

    public int getOrdinal() {
        return ordinal;
    }

    public void setOrdinal(int ordinal) {
        this.ordinal = ordinal;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    public long getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(long updateTime) {
        this.updateTime = updateTime;
    }

    public Track key(String key) {
        setKey(key);
        return this;
    }

    public boolean isSecondary() {
        return role == ROLE_SECONDARY;
    }

    public Track toggle() {
        setSelected(!isSelected());
        return this;
    }

    public Track save() {
        if (TextUtils.isEmpty(getKey())) return this;
        AppDatabase db = AppDatabase.get();
        db.runInTransaction(() -> save(db));
        if (TrackBackup.supported(type, role)) WebDavSync.onLocalChange(BackupSync.HISTORY);
        return this;
    }

    private void save(AppDatabase db) {
        TrackDao dao = db.getTrackDao();
        String detached = TrackBackup.detachedKey(db, key);
        if (isSecondary()) {
            Track previous = dao.find(key, type, role);
            if (previous == null && detached != null) previous = dao.find(detached, type, role);
            updateTime = Math.max(System.currentTimeMillis(), previous == null ? 0 : previous.updateTime + 1);
        }
        dao.insert(this);
        if (detached != null) dao.delete(detached, type, role);
    }
}
