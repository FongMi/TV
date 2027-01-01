package com.fongmi.android.tv.bean;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.BackupFailure;
import com.fongmi.android.tv.db.BackupFailure.Reason;
import com.fongmi.android.tv.db.BackupProgress;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.SettingsRestoreJournal;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.setting.CustomTranslationSetting;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.github.catvod.utils.Prefers;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntFunction;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class Backup {

    private static final Gson GSON = new GsonBuilder().serializeNulls().setObjectToNumberStrategy(ToNumberPolicy.LAZILY_PARSED_NUMBER).create();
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
    @SerializedName("tracks")
    private List<TrackBackup> tracks;
    @SerializedName("deletions")
    private List<RecordDeletion> deletions;
    @SerializedName("prefers")
    private Map<String, ?> prefers;
    @SerializedName("prefersLongs")
    private List<String> prefersLongs;

    public static Backup create() {
        synchronized (BackupSync.class) {
            AppDatabase db = AppDatabase.get();
            SettingsRestoreJournal.recover(db);
            return db.runInTransaction(() -> create(db));
        }
    }

    private static Backup create(AppDatabase db) {
        Backup backup = new Backup();
        backup.captureSettings();
        backup.setSite(db.getSiteDao().findAll());
        backup.setLive(db.getLiveDao().findAll());
        backup.setKeep(db.getKeepDao().findAll());
        backup.keepUpdates = db.getKeepDao().getUpdates();
        backup.setConfig(db.getConfigDao().findAll());
        backup.setHistory(db.getHistoryDao().findAll());
        backup.setTracks(TrackBackup.snapshot(db, backup.getConfig(), backup.getHistory(), 0));
        backup.setDeletions(db.getRecordDeletionDao().findAll());
        BackupSync.compactHistory(backup);
        return backup;
    }

    public static Backup read(InputStream snapshot) throws IOException {
        String json = expand(snapshot);
        Backup backup = parse(json);
        if (backup == null || !backup.hasLocalRecords()) throw new BackupFailure(Reason.INVALID);
        if (backup.prefers != null && !hasSettingsObject(json)) throw new BackupFailure(Reason.INVALID);
        if (!TrackBackup.valid(backup.getTracks())) throw new BackupFailure(Reason.INVALID);
        return backup;
    }

    private static boolean hasSettingsObject(String json) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            boolean settings = false;
            while (reader.hasNext()) {
                if (reader.nextName().equals("prefers")) settings = reader.peek() == JsonToken.BEGIN_OBJECT;
                reader.skipValue();
            }
            reader.endObject();
            return settings;
        }
    }

    private boolean hasLocalRecords() {
        return !getConfig().isEmpty() && site != null && live != null && keep != null && history != null;
    }

    public static Backup parse(String json) {
        return GSON.fromJson(json, Backup.class);
    }

    public byte[] encode() throws IOException {
        byte[] json = toString().getBytes(StandardCharsets.UTF_8);
        if (json.length > MAX_SNAPSHOT_BYTES) throw new BackupFailure(Reason.TOO_LARGE);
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
                if (size > MAX_SNAPSHOT_BYTES - json.size()) throw new BackupFailure(Reason.TOO_LARGE);
                json.write(buffer, 0, size);
            }
        }
        return new String(json.toByteArray(), StandardCharsets.UTF_8);
    }

    public int restore() {
        return restore(null, Map.of(), BackupProgress.NONE);
    }

    public int restore(String installation, Map<String, String> installed, BackupProgress progress) {
        synchronized (BackupSync.class) {
            AppDatabase db = AppDatabase.get();
            SettingsRestoreJournal.recover(db, installation);
            SettingsRestore settings = prepareSettingsRestore();
            db.runInTransaction(() -> {
                restoreRecords(db, installed);
                SettingsRestoreJournal.stage(db, this, installation);
            });
            SettingsRestoreJournal.finish(db, settings, () -> WebDavSetting.clearDownloadEtags(WebDavSetting.RECORDS));
            return BackupSync.missingFiles(this, true, progress);
        }
    }

    private void restoreRecords(AppDatabase db, Map<String, String> installed) {
        List<Device> devices = db.getDeviceDao().findAll();
        List<TrackBackup> retained = TrackBackup.preserve(db);
        db.clearAllTables();
        db.getDeviceDao().insert(devices);
        db.getSiteDao().insertOrUpdate(getSite());
        db.getLiveDao().insertOrUpdate(getLive());
        db.getKeepDao().insertOrUpdate(getKeep());
        if (keepUpdates != null && !keepUpdates.isEmpty()) db.getKeepDao().saveUpdates(keepUpdates);
        db.getConfigDao().insertOrUpdate(getConfig());
        BackupSync.compactHistory(this);
        db.getHistoryDao().insertOrUpdate(getHistory());
        db.getRecordDeletionDao().insertOrUpdate(getDeletions());
        TrackBackup.restore(db, retained.stream().map(track -> track.source(installed.getOrDefault(track.source(), track.source()))).toList(), false);
        TrackBackup.restore(db, getTracks(), false);
    }

    public void captureSettings() {
        Map<String, Object> values = new TreeMap<>();
        Prefers.getPrefers().getAll().forEach((key, value) -> values.put(key, value instanceof Set<?> set ? stringSet(set) : value));
        setPrefers(values);
    }

    public byte[] settingsBytes() {
        Backup settings = new Backup();
        settings.prefers = getPrefers();
        settings.prefersLongs = prefersLongs;
        return GSON.toJson(settings).getBytes(StandardCharsets.UTF_8);
    }

    public SettingsRestore prepareSettingsRestore() {
        Map<String, ?> values = getPrefers();
        if (values.isEmpty()) return null;
        if (prefersLongs == null) throw new IllegalArgumentException("Missing preference types");
        Set<String> longs = Set.copyOf(prefersLongs);
        SharedPreferences.Editor editor = Prefers.getPrefers().edit();
        values.forEach((key, value) -> restoreSetting(editor, key, value, longs));
        return new SettingsRestore(editor, values);
    }

    private static void restoreSetting(SharedPreferences.Editor editor, String key, Object value, Set<String> longs) {
        if (value == null || WebDavSetting.isPreference(key)) return;
        switch (value) {
            case String text -> editor.putString(key, text);
            case Boolean flag -> editor.putBoolean(key, flag);
            case Number number -> restoreNumber(editor, key, number, longs);
            case Collection<?> items -> editor.putStringSet(key, stringSet(items));
            default -> throw new IllegalArgumentException(key);
        }
    }

    private static Set<String> stringSet(Collection<?> values) {
        Set<String> strings = new TreeSet<>();
        for (Object value : values) {
            if (!(value instanceof String text)) throw new IllegalArgumentException("Invalid preference set");
            strings.add(text);
        }
        return strings;
    }

    private static void restoreNumber(SharedPreferences.Editor editor, String key, Number value, Set<String> longs) {
        if (value instanceof Long number) {
            editor.putLong(key, number);
        } else if (value instanceof Integer number) {
            editor.putInt(key, number);
        } else if (value instanceof Float number) {
            editor.putFloat(key, number);
        } else {
            String number = value.toString();
            if (longs.contains(key)) editor.putLong(key, new BigDecimal(number).longValueExact());
            else if (number.indexOf('.') >= 0 || number.indexOf('E') >= 0 || number.indexOf('e') >= 0) editor.putFloat(key, parseFloat(key, number));
            else editor.putInt(key, Integer.parseInt(number));
        }
    }

    private static float parseFloat(String key, String number) {
        float value = Float.parseFloat(number);
        if (!Float.isFinite(value)) throw new IllegalArgumentException(key);
        return value;
    }

    public record SettingsRestore(SharedPreferences.Editor editor, Map<String, ?> values) {

        public boolean commit() {
            boolean changed = WebDavSetting.restore(values);
            if (!editor.commit()) throw new IllegalStateException("Unable to save restored preferences");
            if (changed) App.post(WebDavSync::onSettingsRestored);
            return changed;
        }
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

    public boolean hasTracks() {
        return tracks != null;
    }

    public List<TrackBackup> getTracks() {
        return tracks == null ? Collections.emptyList() : tracks;
    }

    public void setTracks(List<TrackBackup> tracks) {
        this.tracks = tracks;
    }

    public List<RecordDeletion> getDeletions() {
        return deletions == null ? Collections.emptyList() : deletions;
    }

    public void setDeletions(List<RecordDeletion> deletions) {
        this.deletions = deletions.isEmpty() ? null : deletions;
    }

    public Map<String, ?> getPrefers() {
        return prefers == null ? Collections.emptyMap() : prefers;
    }

    public void setPrefers(Map<String, ?> prefers) {
        this.prefers = prefers;
        prefersLongs = prefers == null ? null : prefers.entrySet().stream().filter(entry -> entry.getValue() instanceof Long).map(Map.Entry::getKey).toList();
    }

    public boolean hasLocalConfigSelection() {
        return configSelections().stream().anyMatch(url -> url.startsWith("file://"));
    }

    public List<String> configSelections() {
        Map<String, ?> values = getPrefers();
        List<String> urls = new ArrayList<>();
        for (int type = 0; type <= 2; type++) if (values.get("config_" + type) instanceof String url) urls.add(url);
        return urls;
    }

    public void remapConfigSettings(IntFunction<Map<String, String>> paths) {
        if (getPrefers().isEmpty()) return;
        Map<String, Object> values = new LinkedHashMap<>(getPrefers());
        for (int type = 0; type <= 2; type++) {
            String key = "config_" + type;
            if (values.get(key) instanceof String url) values.put(key, paths.apply(type).getOrDefault(url, url));
        }
        CustomTranslationSetting.remap(values, paths.apply(0));
        prefers = values;
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }
}
