package com.fongmi.android.tv.bean;

import android.util.Base64;

import androidx.media3.common.C;

import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.dao.TrackDao;
import com.google.gson.annotations.SerializedName;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record TrackBackup(
        @SerializedName("source") String source,
        @SerializedName("key") String key,
        @SerializedName("type") int type,
        @SerializedName("role") int role,
        @SerializedName("ordinal") int ordinal,
        @SerializedName("name") String name,
        @SerializedName("format") String format,
        @SerializedName("label") String label,
        @SerializedName("language") String language,
        @SerializedName("mimeType") String mimeType,
        @SerializedName("selected") boolean selected,
        @SerializedName("time") long time) {

    private static final String DETACHED = "tv-backup-track/";

    public static List<TrackBackup> snapshot(AppDatabase db, List<Config> configs, List<History> history, int sourceId) {
        return capture(db, configs, history, sourceId, false);
    }

    public static List<TrackBackup> preserve(AppDatabase db) {
        return capture(db, db.getConfigDao().findAll(), List.of(), 0, true);
    }

    private static List<TrackBackup> capture(AppDatabase db, List<Config> configs, List<History> history, int sourceId, boolean preserve) {
        Map<Integer, String> sources = new HashMap<>();
        Map<String, Long> times = new HashMap<>();
        for (Config config : configs) if (config.getType() == 0 && !config.isEmpty()) sources.put(config.getId(), config.getUrl());
        for (History item : history) times.put(item.getKey(), item.getCreateTime());
        Map<Identity, TrackBackup> saved = new LinkedHashMap<>();
        for (Track track : db.getTrackDao().findAll()) {
            TrackBackup entry = capture(track, sources, times, sourceId, preserve);
            if (entry == null) continue;
            if (track.getKey().startsWith(DETACHED)) saved.putIfAbsent(entry.identity(), entry);
            else saved.put(entry.identity(), entry);
        }
        return new ArrayList<>(saved.values());
    }

    private static TrackBackup capture(Track track, Map<Integer, String> sources, Map<String, Long> times, int sourceId, boolean preserve) {
        String key = track.getKey();
        if (key == null || key.isEmpty() || !preserve && !supported(track.getType(), track.getRole())) return null;
        if (key.startsWith(DETACHED)) return captureDetached(track, sources.get(sourceId), sourceId == 0);
        int cid = configId(key);
        if (sourceId != 0 && cid != sourceId) return null;
        if (!preserve && cid != 0 && !sources.containsKey(cid)) return null;
        String source = sources.getOrDefault(cid, "");
        return capture(track, source, source.isEmpty() ? key : mediaKey(key), Math.max(0, times.getOrDefault(key, 0L)));
    }

    private static TrackBackup captureDetached(Track track, String selectedSource, boolean allSources) {
        String key = track.getKey();
        int end = key.indexOf('/', DETACHED.length());
        if (end < 0 || end == key.length() - 1) return null;
        try {
            String source = new String(Base64.decode(key.substring(DETACHED.length(), end), Base64.URL_SAFE | Base64.NO_WRAP), StandardCharsets.UTF_8);
            if (!allSources && !source.equals(selectedSource)) return null;
            return capture(track, source, key.substring(end + 1), 0);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static TrackBackup capture(Track track, String source, String key, long time) {
        return new TrackBackup(source, key, track.getType(), track.getRole(), track.getOrdinal(), track.getName(), track.getFormat(), track.getLabel(), track.getLanguage(), track.getMimeType(), track.isSelected(), trackTime(track, time));
    }

    private static long trackTime(Track track, long historyTime) {
        return track.isSecondary() && track.getUpdateTime() != 0 ? track.getUpdateTime() : historyTime;
    }

    public static boolean valid(List<TrackBackup> tracks) {
        Set<Identity> identities = new HashSet<>();
        for (TrackBackup track : tracks) if (track == null || !track.valid() || !identities.add(track.identity())) return false;
        return true;
    }

    private boolean valid() {
        if (source == null || key == null || key.isEmpty() || key.startsWith(DETACHED) || time < 0 || !supported(type, role)) return false;
        return configId(key) == 0 && (source.isEmpty() || key.indexOf(AppDatabase.SYMBOL) > 0);
    }

    static boolean supported(int type, int role) {
        return (type == C.TRACK_TYPE_AUDIO || type == C.TRACK_TYPE_TEXT) && (role == Track.ROLE_PRIMARY || type == C.TRACK_TYPE_TEXT && role == Track.ROLE_SECONDARY);
    }

    private static int configId(String key) {
        int last = key.lastIndexOf(AppDatabase.SYMBOL);
        if (last <= 0 || last == key.indexOf(AppDatabase.SYMBOL)) return 0;
        try {
            return Math.max(0, Integer.parseInt(key.substring(last + AppDatabase.SYMBOL.length())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String detachedKey(AppDatabase db, String key) {
        int cid = configId(key);
        if (cid == 0) return null;
        String source = db.getConfigDao().findVodUrl(cid);
        return source == null || source.isEmpty() ? null : detachedKey(source, mediaKey(key));
    }

    private static String detachedKey(String source, String key) {
        return DETACHED + Base64.encodeToString(source.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP) + "/" + key;
    }

    private static String mediaKey(String key) {
        return key.substring(0, key.lastIndexOf(AppDatabase.SYMBOL));
    }

    public static void detach(AppDatabase db, List<Config> configs) {
        Map<Integer, String> sources = new HashMap<>();
        for (Config config : configs) if (config.getType() == 0) sources.put(config.getId(), config.getUrl());
        if (sources.isEmpty()) return;
        TrackDao dao = db.getTrackDao();
        for (Track track : dao.findAll()) {
            String key = track.getKey();
            if (key == null || key.startsWith(DETACHED)) continue;
            String source = sources.get(configId(key));
            if (source != null) dao.insert(track.key(detachedKey(source, mediaKey(key))));
        }
    }

    public static void restore(AppDatabase db, List<TrackBackup> tracks, boolean merge) {
        restore(db, tracks, merge, false);
    }

    public static void copyMapped(AppDatabase db, Map<String, String> paths) {
        if (paths.isEmpty()) return;
        List<TrackBackup> copy = preserve(db).stream().filter(track -> paths.containsKey(track.source())).map(track -> track.source(paths.get(track.source()))).toList();
        restore(db, copy, false, true);
    }

    private static void restore(AppDatabase db, List<TrackBackup> tracks, boolean merge, boolean keepExisting) {
        if (tracks.isEmpty()) return;
        Map<String, Integer> ids = new HashMap<>();
        for (Config config : db.getConfigDao().findByType(0)) ids.put(config.getUrl(), config.getId());
        for (TrackBackup track : tracks) track.restore(db, ids, merge, keepExisting);
    }

    private void restore(AppDatabase db, Map<String, Integer> ids, boolean merge, boolean keepExisting) {
        if (source.isEmpty() && ids.containsValue(configId(key))) return;
        int cid = ids.getOrDefault(source, 0);
        String mediaKey = source.isEmpty() ? key : cid == 0 ? detachedKey(source, key) : key + AppDatabase.SYMBOL + cid;
        TrackDao dao = db.getTrackDao();
        if (keepExisting && dao.find(mediaKey, type, role) != null) return;
        if (merge && hasNewerTrack(db, cid, mediaKey)) return;
        Track track = new Track(type, name, format).key(mediaKey);
        track.setRole(role);
        track.setOrdinal(ordinal);
        track.setLabel(label);
        track.setLanguage(language);
        track.setMimeType(mimeType);
        track.setSelected(selected);
        if (track.isSecondary()) track.setUpdateTime(time);
        dao.insert(track);
        if (cid != 0) dao.delete(detachedKey(source, key), type, role);
    }

    private boolean hasNewerTrack(AppDatabase db, int cid, String mediaKey) {
        TrackDao dao = db.getTrackDao();
        Track existing = dao.find(mediaKey, type, role);
        if (existing == null && cid != 0 && role == Track.ROLE_SECONDARY) existing = dao.find(detachedKey(source, key), type, role);
        if (existing == null) return false;
        History history = cid == 0 ? null : db.getHistoryDao().find(cid, mediaKey);
        return olderThan(trackTime(existing, history == null ? 0 : history.getCreateTime()), existing.isSelected());
    }

    private boolean olderThan(long otherTime, boolean otherSelected) {
        if (time != otherTime) return time < otherTime;
        return role == Track.ROLE_SECONDARY && selected && !otherSelected;
    }

    public TrackBackup latest(TrackBackup other) {
        return olderThan(other.time, other.selected) ? other : this;
    }

    public TrackBackup source(String value) {
        return source.equals(value) ? this : new TrackBackup(value, key, type, role, ordinal, name, format, label, language, mimeType, selected, time);
    }

    public Identity identity() {
        return new Identity(source, key, type, role);
    }

    public record Identity(String source, String key, int type, int role) {
    }
}
