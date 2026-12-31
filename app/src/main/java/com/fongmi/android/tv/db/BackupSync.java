package com.fongmi.android.tv.db;

import android.content.SharedPreferences;
import android.util.Base64;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.KeepUpdate;
import com.fongmi.android.tv.bean.RecordDeletion;
import com.fongmi.android.tv.db.dao.KeepDao;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Prefers;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

import okio.ByteString;

public final class BackupSync {

    public static final int CONFIG = 1;
    public static final int HISTORY = 2;
    public static final int KEEP = 4;
    public static final int SETTINGS = 8;

    private static final Map<String, Class<?>> SETTINGS_TYPES = Map.ofEntries(
            Map.entry("theme_color", Integer.class), Map.entry("size", Integer.class),
            Map.entry("scale", Integer.class), Map.entry("subtitle_style", Integer.class), Map.entry("subtitle_scale", Float.class),
            Map.entry("subtitle_position", Float.class), Map.entry("subtitle_foreground_color", Integer.class),
            Map.entry("subtitle_background_color", Integer.class), Map.entry("subtitle_edge_type", Integer.class),
            Map.entry("subtitle_edge_color", Integer.class), Map.entry("subtitle_foreground_opacity", Float.class),
            Map.entry("subtitle_background_opacity", Float.class), Map.entry("subtitle_edge_opacity", Float.class),
            Map.entry("subtitle_edge_width", Float.class), Map.entry("subtitle_shadow", Float.class),
            Map.entry("danmaku_show", Boolean.class), Map.entry("danmaku_text_scale", Float.class),
            Map.entry("danmaku_transparency", Float.class), Map.entry("danmaku_text_bold", Boolean.class));

    public static boolean valid(int items) {
        return items > 0 && (items & ~(CONFIG | HISTORY | KEEP | SETTINGS)) == 0;
    }

    public static boolean includes(int items, int item) {
        return (items & item) != 0;
    }

    public static boolean recordsOnly(int items) {
        return (items & (CONFIG | SETTINGS)) == 0;
    }

    static boolean isSyncSetting(String key) {
        return key != null && SETTINGS_TYPES.containsKey(key);
    }

    public static String sourceKey(Config config) {
        return sourceKey(config.getUrl());
    }

    private static String sourceKey(String url) {
        return ByteString.encodeUtf8(url).sha256().hex();
    }

    private static boolean includesDeletion(RecordDeletion deletion, int items, String source) {
        return includes(items, deletion.getItem()) && (source.isEmpty() || deletion.getItem() != HISTORY || source.equals(sourceKey(deletion.getSource())));
    }

    public static String create(int items, String source) throws IOException {
        AppDatabase db = AppDatabase.get();
        return pack(db.runInTransaction(() -> snapshot(db, items, source, false)));
    }

    static Backup snapshot(int items, boolean withUpdates) {
        AppDatabase db = AppDatabase.get();
        return db.runInTransaction(() -> snapshot(db, items, "", withUpdates));
    }

    private static String pack(Backup backup) throws IOException {
        return Base64.encodeToString(backup.encode(), Base64.NO_WRAP);
    }

    private static Backup snapshot(AppDatabase db, int items, String source, boolean withUpdates) {
        Backup backup = new Backup();
        List<Config> configs = db.getConfigDao().findAll().stream().filter(config -> !config.isEmpty() && config.getType() >= 0 && config.getType() <= 2).toList();
        int cid = historySourceId(configs, source);
        Set<Integer> vodIds = new HashSet<>();
        for (Config config : configs) if (config.getType() == 0) vodIds.add(config.getId());
        if (includes(items, HISTORY)) backup.setHistory(snapshotHistory(db, vodIds, cid));
        if (includes(items, KEEP)) snapshotKeep(db.getKeepDao(), backup, vodIds, withUpdates);
        if (includes(items, HISTORY) || includes(items, KEEP)) backup.setDeletions(db.getRecordDeletionDao().findAll().stream().filter(deletion -> includesDeletion(deletion, items, source)).toList());
        if (includes(items, SETTINGS)) backup.setPrefers(exportSettings());
        Set<Integer> references = referencedConfigs(backup.getHistory(), backup.getKeep());
        if (cid != 0) references.add(cid);
        boolean replace = includes(items, CONFIG);
        backup.setConfig(configs.stream().filter(config -> replace || references.contains(config.getId())).map(config -> descriptor(config, replace)).toList());
        return backup;
    }

    private static List<History> snapshotHistory(AppDatabase db, Set<Integer> vodIds, int cid) {
        List<History> history = cid == 0 ? db.getHistoryDao().findAll() : db.getHistoryDao().find(cid);
        return history.stream().filter(item -> vodIds.contains(item.getCid()) && validKey(item.getKey(), item.getCid())).toList();
    }

    private static void snapshotKeep(KeepDao dao, Backup backup, Set<Integer> vodIds, boolean withUpdates) {
        List<Keep> keep = withUpdates ? dao.getFavorites() : dao.getVod();
        backup.setKeep(keep.stream().filter(item -> vodIds.contains(item.getCid()) && validKey(item.getKey(), item.getCid())).toList());
        if (withUpdates) backup.collectKeepUpdates();
    }

    private static int historySourceId(List<Config> configs, String source) {
        if (source.isEmpty()) return 0;
        for (Config config : configs) if (config.getType() == 0 && source.equals(sourceKey(config))) return config.getId();
        throw new IllegalArgumentException("Unknown history source");
    }

    private static Config descriptor(Config config, boolean details) {
        Config copy = new Config().type(config.getType()).url(config.getUrl()).name(config.getName());
        copy.setId(config.getId());
        if (details) {
            copy.setTime(config.getTime());
            copy.setHome(config.getHome());
            copy.setParse(config.getParse());
        }
        return copy;
    }

    public static Backup read(String snapshot, int items, String source) throws IOException {
        if (snapshot == null) throw new IllegalArgumentException("Missing backup");
        Backup backup = read(Base64.decode(snapshot, Base64.DEFAULT), items);
        int cid = historySourceId(backup.getConfig(), source);
        if (cid != 0 && backup.getHistory().stream().anyMatch(history -> history.getCid() != cid)) throw new IllegalArgumentException("Invalid history source");
        if (backup.getDeletions().stream().anyMatch(deletion -> !includesDeletion(deletion, items, source))) throw new IllegalArgumentException("Invalid deletion source");
        return backup;
    }

    static Backup read(byte[] snapshot, int items) throws IOException {
        return read(new ByteArrayInputStream(snapshot), items);
    }

    static Backup read(InputStream snapshot, int items) throws IOException {
        return read(snapshot, items, false);
    }

    static Backup readWebDav(InputStream snapshot, int item) throws IOException {
        return read(snapshot, item, item == KEEP);
    }

    private static Backup read(InputStream snapshot, int items, boolean attachKeepUpdates) throws IOException {
        String json = Backup.expand(snapshot);
        JsonObject data = JsonParser.parseString(json).getAsJsonObject();
        if (!valid(items) || !hasArray(data, Field.CONFIG)) throw new InvalidData(Field.CONFIG);
        if (includes(items, HISTORY) && !hasArray(data, Field.HISTORY)) throw new InvalidData(Field.HISTORY);
        if (includes(items, KEEP) && !hasArray(data, Field.FAVORITES)) throw new InvalidData(Field.FAVORITES);
        if (includes(items, SETTINGS) && (!data.has("prefers") || !data.get("prefers").isJsonObject())) throw new IllegalArgumentException("prefers");
        Backup backup = Backup.parse(json);
        validateRecords(backup, items);
        if (includes(items, SETTINGS)) importSettings(backup.getPrefers());
        if (attachKeepUpdates && data.has("keepUpdates")) backup.attachKeepUpdates();
        return backup;
    }

    private static boolean hasArray(JsonObject data, Field field) {
        return data.has(field.key) && data.get(field.key).isJsonArray();
    }

    private static void validateRecords(Backup backup, int items) {
        Set<Integer> ids = new HashSet<>();
        Set<Integer> vodIds = new HashSet<>();
        Set<String> urls = new HashSet<>();
        for (Config config : backup.getConfig()) {
            if (config == null || config.isEmpty() || config.getId() <= 0 || !ids.add(config.getId()) || config.getType() < 0 || config.getType() > 2) throw new InvalidData(Field.CONFIG);
            if (!urls.add(config.getType() + ":" + config.getUrl())) throw new InvalidData(Field.CONFIG);
            if (config.getType() == 0) vodIds.add(config.getId());
        }
        if (includes(items, HISTORY)) validateHistory(backup.getHistory(), vodIds);
        if (includes(items, KEEP)) validateKeep(backup.getKeep(), vodIds);
        Set<RecordDeletion.Identity> deleted = new HashSet<>();
        for (RecordDeletion deletion : backup.getDeletions()) if (deletion == null || !deletion.valid() || !includes(items, deletion.getItem()) || !deleted.add(deletion.identity())) throw new InvalidData(Field.DELETIONS);
    }

    private static void validateHistory(List<History> records, Set<Integer> ids) {
        Set<String> keys = new HashSet<>();
        for (History record : records) if (record == null || !validKey(record.getKey(), record.getCid()) || !keys.add(record.getKey()) || !ids.contains(record.getCid())) throw new InvalidData(Field.HISTORY);
    }

    private static void validateKeep(List<Keep> records, Set<Integer> ids) {
        Set<String> keys = new HashSet<>();
        for (Keep record : records) if (record == null || !validKey(record.getKey(), record.getCid()) || !keys.add(record.getKey()) || record.getType() != 0 || !ids.contains(record.getCid())) throw new InvalidData(Field.FAVORITES);
    }

    enum Field {
        CONFIG("config"), HISTORY("history"), FAVORITES("keep"), DELETIONS("deletions");

        private final String key;

        Field(String key) {
            this.key = key;
        }
    }

    static final class InvalidData extends IllegalArgumentException {

        final Field field;

        private InvalidData(Field field) {
            super(field.key);
            this.field = field;
        }
    }

    private static boolean validKey(String key, int cid) {
        if (key == null) return false;
        String[] parts = key.split(AppDatabase.SYMBOL);
        return parts.length == 3 && parts[2].equals(Integer.toString(cid));
    }

    static Backup combineRecords(Backup local, Backup remote, int item) {
        Map<String, Config> configs = new LinkedHashMap<>();
        Map<String, History> history = new LinkedHashMap<>();
        Map<String, Keep> keep = new LinkedHashMap<>();
        collectRecords(local, item, configs, history, keep);
        if (remote != null) collectRecords(remote, item, configs, history, keep);
        Map<RecordDeletion.Identity, RecordDeletion> deletions = new LinkedHashMap<>();
        collectDeletions(local, item, deletions);
        if (remote != null) collectDeletions(remote, item, deletions);
        Map<Integer, String> sources = new HashMap<>();
        configs.forEach((url, config) -> sources.put(config.getId(), url));
        Backup backup = new Backup();
        backup.setConfig(new ArrayList<>(configs.values()));
        if (item == HISTORY) {
            history.values().removeIf(entry -> removed(deletions, sources.get(entry.getCid()), HISTORY, entry.getKey(), entry.getCid(), entry.getCreateTime()));
            backup.setHistory(new ArrayList<>(history.values()));
        } else {
            keep.values().removeIf(entry -> removed(deletions, sources.get(entry.getCid()), KEEP, entry.getKey(), entry.getCid(), entry.getCreateTime()));
            backup.setKeep(new ArrayList<>(keep.values()));
            backup.collectKeepUpdates();
        }
        backup.setDeletions(new ArrayList<>(deletions.values()));
        return backup;
    }

    private static void collectDeletions(Backup backup, int item, Map<RecordDeletion.Identity, RecordDeletion> deletions) {
        for (RecordDeletion deletion : backup.getDeletions()) if (deletion.getItem() == item) deletions.merge(deletion.identity(), deletion, BackupSync::latestDeletion);
    }

    private static RecordDeletion latestDeletion(RecordDeletion first, RecordDeletion second) {
        return first.getTime() >= second.getTime() ? first : second;
    }

    private static boolean removed(Map<RecordDeletion.Identity, RecordDeletion> deletions, String source, int item, String key, int cid, long time) {
        RecordDeletion.Identity identity = RecordDeletion.identity(source, item, key, cid);
        RecordDeletion deletion = deletions.get(identity);
        if (deletion == null) return false;
        if (deletion.getTime() >= time) return true;
        deletions.remove(identity);
        return false;
    }

    private static void collectRecords(Backup backup, int item, Map<String, Config> configs, Map<String, History> history, Map<String, Keep> keep) {
        Map<Integer, Integer> ids = new HashMap<>();
        for (Config config : backup.getConfig()) {
            Config target = configs.computeIfAbsent(config.getUrl(), url -> {
                Config copy = descriptor(config, false);
                copy.setId(configs.size() + 1);
                return copy;
            });
            ids.put(config.getId(), target.getId());
        }
        if (item == HISTORY) {
            for (History entry : backup.getHistory()) {
                History mapped = entry.cid(ids.get(entry.getCid()));
                history.merge(mapped.getKey(), mapped, (first, second) -> first.getCreateTime() > second.getCreateTime() ? first : second);
            }
        } else {
            for (Keep entry : backup.getKeep()) {
                Keep mapped = entry.cid(ids.get(entry.getCid()));
                keep.merge(mapped.getKey(), mapped, BackupSync::latestKeep);
            }
        }
    }

    private static Keep latestKeep(Keep first, Keep second) {
        if (first.getCreateTime() != second.getCreateTime()) return first.getCreateTime() > second.getCreateTime() ? first : second;
        KeepUpdate update = first.getUpdate();
        if (update != null && update.shouldReplace(second.getUpdate())) second.setUpdate(update);
        return second;
    }

    public static int overwrite(Backup backup, int items) {
        return overwrite(backup, items, "");
    }

    public static synchronized int overwrite(Backup backup, int items, String source) {
        SharedPreferences.Editor settings = includes(items, SETTINGS) ? importSettings(backup.getPrefers()) : null;
        int theme = settings == null ? 0 : Setting.getThemeColor();
        AppDatabase db = AppDatabase.get();
        db.runInTransaction(() -> applyRecords(db, backup, items, source, false));
        WebDavSetting.clearDownloadEtags(items);
        if (settings != null) settings.apply();
        boolean themeChanged = settings != null && theme != Setting.getThemeColor();
        App.post(() -> refresh(items, themeChanged));
        return missingFiles(backup);
    }

    static synchronized void restoreWebDav(Map<Integer, Backup> backups, Map<String, String> installed, Map<String, String> previous, BooleanSupplier current, Runnable saved) {
        if (backups.isEmpty()) return;
        if (!current.getAsBoolean()) throw new CancellationException();
        SharedPreferences.Editor settings = backups.containsKey(SETTINGS) ? importSettings(backups.get(SETTINGS).getPrefers()) : null;
        int theme = settings == null ? 0 : Setting.getThemeColor();
        AppDatabase db = AppDatabase.get();
        db.beginTransaction();
        boolean finished = false;
        try {
            restorePaths(db, backups, previous, installed);
            if (!installed.isEmpty()) restoreSources(db, backups.get(CONFIG), installed, previous);
            backups.forEach((item, backup) -> applyRecords(db, backup, item, "", recordsOnly(item)));
            synchronized (WebDavSetting.class) {
                if (!current.getAsBoolean()) throw new CancellationException();
                db.setTransactionSuccessful();
                finished = true;
                db.endTransaction();
                if (settings != null) settings.apply();
                saved.run();
            }
        } finally {
            if (!finished) db.endTransaction();
        }
        int restored = backups.keySet().stream().reduce(0, (items, item) -> items | item);
        boolean themeChanged = settings != null && theme != Setting.getThemeColor();
        App.post(() -> refresh(restored, themeChanged));
    }

    static void remap(Backup backup, IntFunction<Map<String, String>> paths) {
        for (Config config : backup.getConfig()) {
            String url = config.getUrl();
            config.setUrl(paths.apply(config.getType()).getOrDefault(url, url));
        }
        if (backup.getDeletions().isEmpty()) return;
        Map<String, String> vod = paths.apply(0);
        backup.setDeletions(backup.getDeletions().stream().map(deletion -> deletion.source(vod.getOrDefault(deletion.getSource(), deletion.getSource()))).toList());
    }

    private static void restorePaths(AppDatabase db, Map<Integer, Backup> backups, Map<String, String> previous, Map<String, String> installed) {
        if (previous.isEmpty() && installed.isEmpty()) return;
        Map<Integer, Map<String, String>> sources = new HashMap<>();
        IntFunction<Map<String, String>> paths = type -> sources.computeIfAbsent(type, key -> sourcePaths(db, key, previous, installed));
        for (Backup backup : backups.values()) remap(backup, paths);
        if (!previous.isEmpty() && (backups.containsKey(HISTORY) || backups.containsKey(KEEP))) restoreDeletions(db, paths.apply(0), backups.keySet());
    }

    static Config latestConfig(String origin, Config first, Config second) {
        if (first == null) return second;
        if (second == null) return first;
        if (first.getTime() == second.getTime()) return origin.equals(first.getUrl()) ? second : first;
        return first.getTime() > second.getTime() ? first : second;
    }

    private static Map<String, String> sourcePaths(AppDatabase db, int type, Map<String, String> previous, Map<String, String> installed) {
        if (previous.isEmpty()) return installed;
        Map<String, Config> configs = new HashMap<>();
        for (Config config : db.getConfigDao().findByType(type)) configs.put(config.getUrl(), config);
        Map<String, String> paths = new HashMap<>(installed);
        previous.forEach((origin, local) -> {
            Config config = latestConfig(origin, configs.get(origin), configs.get(local));
            if (installed.containsKey(origin)) paths.put(local, installed.get(origin));
            else if (config != null && origin.equals(config.getUrl())) paths.put(local, origin);
            else paths.put(origin, local);
        });
        return paths;
    }

    private static void restoreSources(AppDatabase db, Backup backup, Map<String, String> installed, Map<String, String> previous) {
        Set<String> vod = new HashSet<>();
        for (Config config : backup.getConfig()) if (config.getType() == 0) vod.add(config.getUrl());
        Map<String, String> sources = new LinkedHashMap<>();
        installed.forEach((origin, local) -> {
            if (!vod.contains(local)) return;
            sources.put(origin, local);
            if (previous.containsKey(origin)) sources.put(previous.get(origin), local);
        });
        sources.forEach((source, local) -> restoreSource(db, source, local));
        restoreDeletions(db, sources, Set.of(HISTORY, KEEP));
    }

    private static void restoreSource(AppDatabase db, String source, String url) {
        if (source.equals(url)) return;
        Config origin = db.getConfigDao().find(source, 0);
        if (origin == null) return;
        Config local = db.getConfigDao().find(url, 0);
        if (local == null || origin.getId() == VodConfig.getCid()) {
            if (local != null) mergeSource(db, local, origin);
            db.getConfigDao().update(origin.url(url));
        } else {
            mergeSource(db, origin, local);
        }
    }

    private static void mergeSource(AppDatabase db, Config from, Config to) {
        for (History item : db.getHistoryDao().find(from.getId())) moveHistory(db, item, to.getId());
        for (Keep item : db.getKeepDao().getVod(from.getId())) moveKeep(db, item, to.getId());
        db.getConfigDao().delete(from.getUrl(), 0);
    }

    private static void moveHistory(AppDatabase db, History item, int cid) {
        int oldCid = item.getCid();
        String oldKey = item.getKey();
        item.cid(cid);
        if (allowRecord(db, HISTORY, cid, item.getKey(), item.getCreateTime())) {
            History local = db.getHistoryDao().find(cid, item.getKey());
            if (local == null || local.getCreateTime() < item.getCreateTime()) db.getHistoryDao().insertOrUpdate(item);
            db.getTrackDao().move(oldKey, item.getKey());
        }
        db.getHistoryDao().delete(oldCid, oldKey);
        db.getTrackDao().delete(oldKey);
    }

    private static void moveKeep(AppDatabase db, Keep item, int cid) {
        KeepDao dao = db.getKeepDao();
        int oldCid = item.getCid();
        String oldKey = item.getKey();
        item.cid(cid);
        if (allowRecord(db, KEEP, cid, item.getKey(), item.getCreateTime())) restoreKeep(dao, item, oldKey);
        dao.delete(oldCid, oldKey);
    }

    private static void restoreKeep(KeepDao dao, Keep item, String oldKey) {
        String key = item.getKey();
        long time = item.getCreateTime();
        Keep local = dao.find(item.getCid(), key);
        if (local != null && local.getCreateTime() > time) return;
        if (dao.find(key) != null) throw new IllegalArgumentException("keep");
        if (local == null || local.getCreateTime() < time) dao.insertOrUpdate(item);
        KeepUpdate update = dao.getUpdate(oldKey, time);
        if (update != null && update.shouldReplace(dao.getUpdate(key, time))) dao.moveUpdate(oldKey, time, key, time);
    }

    private static void restoreDeletions(AppDatabase db, Map<String, String> paths, Set<Integer> items) {
        if (paths.isEmpty()) return;
        Set<String> installed = new HashSet<>(paths.values());
        for (RecordDeletion deletion : db.getRecordDeletionDao().findAll()) {
            String source = deletion.getSource();
            String url = paths.getOrDefault(source, source);
            if (!items.contains(deletion.getItem()) || !installed.contains(url)) continue;
            if (!source.equals(url) && db.getConfigDao().find(source, 0) == null) db.getRecordDeletionDao().delete(deletion);
            applyDeletion(db, deletion.source(url));
        }
    }

    public static synchronized int merge(Backup backup, int items, String source) {
        AppDatabase db = AppDatabase.get();
        db.runInTransaction(() -> applyRecords(db, backup, items, source, true));
        App.post(() -> refresh(items, false));
        return missingFiles(backup);
    }

    public static synchronized String exchange(Backup backup, int items, String source, int limit) throws IOException {
        AppDatabase db = AppDatabase.get();
        String snapshot = db.runInTransaction(() -> {
            applyRecords(db, backup, items, source, true);
            String result = pack(snapshot(db, items, source, false));
            if (result.length() > limit) throw new IOException("Backup too large");
            return result;
        });
        App.post(() -> refresh(items, false));
        return snapshot;
    }

    private static int missingFiles(Backup backup) {
        return (int) backup.getConfig().stream().map(Config::getUrl).distinct().filter(BackupSync::missingFile).count();
    }

    private static void applyRecords(AppDatabase db, Backup backup, int items, String source, boolean merge) {
        boolean replaceConfigs = includes(items, CONFIG);
        if (!replaceConfigs && !includes(items, HISTORY) && !includes(items, KEEP)) return;
        Records records = selectRecords(db, backup, items, source, merge);
        List<Config> selected = replaceConfigs ? List.of(VodConfig.get().getConfig(), LiveConfig.get().getConfig(), WallConfig.get().getConfig()) : List.of();
        Set<Integer> references = referencedConfigs(records.history(), records.keep());
        int cid = historySourceId(backup.getConfig(), source);
        if (cid != 0 && !merge) references.add(cid);
        Map<Integer, Integer> ids = importConfigs(db, backup.getConfig(), references, replaceConfigs);
        if (merge) mergeRecords(db, records, ids);
        else replaceRecords(db, records, ids, items, cid);
        for (RecordDeletion deletion : backup.getDeletions()) if (includesDeletion(deletion, items, source)) applyDeletion(db, deletion);
        if (replaceConfigs) replaceConfigList(db, selected, new HashSet<>(ids.values()));
    }

    private static Records selectRecords(AppDatabase db, Backup backup, int items, String source, boolean merge) {
        List<History> history = includes(items, HISTORY) ? backup.getHistory() : List.of();
        List<Keep> keep = includes(items, KEEP) ? backup.getKeep() : List.of();
        if (!merge) return new Records(history, keep);
        Map<Integer, String> sources = new HashMap<>();
        for (Config config : backup.getConfig()) sources.put(config.getId(), config.getUrl());
        Map<RecordDeletion.Identity, RecordDeletion> deletions = mergedDeletions(db, backup, items, source);
        history = history.stream().filter(entry -> !removed(deletions, sources.get(entry.getCid()), HISTORY, entry.getKey(), entry.getCid(), entry.getCreateTime())).toList();
        keep = keep.stream().filter(entry -> !removed(deletions, sources.get(entry.getCid()), KEEP, entry.getKey(), entry.getCid(), entry.getCreateTime())).toList();
        return new Records(history, keep);
    }

    private static void mergeRecords(AppDatabase db, Records records, Map<Integer, Integer> ids) {
        for (History record : records.history()) mergeHistory(db, record.cid(ids.get(record.getCid())));
        for (Keep record : records.keep()) mergeKeep(db, record.cid(ids.get(record.getCid())));
    }

    private static void replaceRecords(AppDatabase db, Records records, Map<Integer, Integer> ids, int items, int cid) {
        if (includes(items, HISTORY)) replaceHistory(db, records.history(), ids, cid == 0 ? 0 : ids.get(cid));
        if (includes(items, KEEP)) replaceKeep(db, records.keep(), ids);
    }

    private record Records(List<History> history, List<Keep> keep) {
    }

    private static Map<RecordDeletion.Identity, RecordDeletion> mergedDeletions(AppDatabase db, Backup backup, int items, String source) {
        Map<RecordDeletion.Identity, RecordDeletion> deletions = new HashMap<>();
        for (RecordDeletion deletion : db.getRecordDeletionDao().findAll()) deletions.put(deletion.identity(), deletion);
        for (RecordDeletion deletion : backup.getDeletions()) if (includesDeletion(deletion, items, source)) deletions.merge(deletion.identity(), deletion, BackupSync::latestDeletion);
        return deletions;
    }

    static void mergeHistory(AppDatabase db, History history) {
        History local = db.getHistoryDao().find(history.getCid(), history.getKey());
        if (local != null && local.getCreateTime() > history.getCreateTime()) return;
        if (!allowRecord(db, HISTORY, history.getCid(), history.getKey(), history.getCreateTime())) return;
        db.getHistoryDao().insertOrUpdate(history);
    }

    static void mergeKeep(AppDatabase db, Keep keep) {
        KeepDao dao = db.getKeepDao();
        Keep local = dao.find(keep.getCid(), keep.getKey());
        if (local != null && local.getCreateTime() > keep.getCreateTime()) return;
        if (!allowRecord(db, KEEP, keep.getCid(), keep.getKey(), keep.getCreateTime())) return;
        if (dao.find(keep.getKey()) != null) throw new IllegalArgumentException("keep");
        keep.setSkipCheck(local != null && local.getCreateTime() == keep.getCreateTime() && local.isSkipCheck());
        dao.insertOrUpdate(keep);
        KeepUpdate update = keep.getUpdate();
        if (update != null && dao.getUpdate(keep.getKey(), keep.getCreateTime()) == null) dao.saveUpdate(update.forSync(keep.getKey()));
    }

    private static boolean allowRecord(AppDatabase db, int item, int cid, String key, long time) {
        RecordDeletion deletion = RecordDeletion.find(db, item, cid, key);
        if (deletion == null) return true;
        if (deletion.getTime() >= time) return false;
        db.getRecordDeletionDao().delete(deletion);
        return true;
    }

    private static void applyDeletion(AppDatabase db, RecordDeletion deletion) {
        Config config = db.getConfigDao().find(deletion.getSource(), 0);
        if (config != null) {
            int cid = config.getId();
            String key = deletion.getKey() + AppDatabase.SYMBOL + cid;
            if (deletion.getItem() == HISTORY) {
                History history = db.getHistoryDao().find(cid, key);
                if (history != null && history.getCreateTime() > deletion.getTime()) return;
                if (history != null) {
                    db.getHistoryDao().delete(cid, key);
                    db.getTrackDao().delete(key);
                }
            } else {
                Keep keep = db.getKeepDao().find(cid, key);
                if (keep != null && keep.getCreateTime() > deletion.getTime()) return;
                if (keep != null) db.getKeepDao().delete(cid, key);
            }
        }
        db.getRecordDeletionDao().remember(deletion);
    }

    private static void restoreRecord(AppDatabase db, int item, int cid, String key) {
        RecordDeletion deletion = RecordDeletion.find(db, item, cid, key);
        if (deletion != null) db.getRecordDeletionDao().delete(deletion);
    }

    private static Map<Integer, Integer> importConfigs(AppDatabase db, List<Config> configs, Set<Integer> references, boolean replace) {
        Map<Integer, Integer> ids = new HashMap<>();
        for (Config config : configs) if (replace || references.contains(config.getId())) ids.put(config.getId(), importConfig(db, config, replace));
        return ids;
    }

    private static int importConfig(AppDatabase db, Config source, boolean replace) {
        Config target = db.getConfigDao().find(source.getUrl(), source.getType());
        if (target == null) {
            target = descriptor(source, replace);
            target.setId(0);
            target.setTime(Math.min(target.getTime(), System.currentTimeMillis()));
            return Math.toIntExact(db.getConfigDao().insert(target));
        }
        if (replace) {
            target.setName(source.getName());
            target.setHome(source.getHome());
            target.setParse(source.getParse());
            target.setTime(Math.min(source.getTime(), System.currentTimeMillis()));
            db.getConfigDao().update(target);
        }
        return target.getId();
    }

    private static void replaceHistory(AppDatabase db, List<History> records, Map<Integer, Integer> ids, int cid) {
        List<History> history = new ArrayList<>(records.size());
        Set<String> keys = new HashSet<>();
        for (History record : records) {
            History mapped = record.cid(ids.get(record.getCid()));
            if (!keys.add(mapped.getKey())) throw new IllegalArgumentException("history");
            restoreRecord(db, HISTORY, mapped.getCid(), mapped.getKey());
            history.add(mapped);
        }
        if (cid == 0) db.getHistoryDao().delete();
        else db.getHistoryDao().delete(cid);
        db.getHistoryDao().insertOrUpdate(history);
    }

    private static void replaceKeep(AppDatabase db, List<Keep> records, Map<Integer, Integer> ids) {
        KeepDao dao = db.getKeepDao();
        Map<String, Keep> keep = new LinkedHashMap<>();
        Set<String> live = new HashSet<>();
        for (Keep record : dao.getLive()) live.add(record.getKey());
        for (Keep record : records) {
            Keep mapped = record.cid(ids.get(record.getCid()));
            if (live.contains(mapped.getKey()) || keep.putIfAbsent(mapped.getKey(), mapped) != null) throw new IllegalArgumentException("keep");
            restoreRecord(db, KEEP, mapped.getCid(), mapped.getKey());
        }
        for (Keep local : dao.getVod()) {
            Keep mapped = keep.get(local.getKey());
            if (mapped == null || mapped.getCreateTime() != local.getCreateTime()) dao.delete(local.getCid(), local.getKey());
            else mapped.setSkipCheck(local.isSkipCheck());
        }
        dao.insertOrUpdate(new ArrayList<>(keep.values()));
    }

    private static void replaceConfigList(AppDatabase db, List<Config> selected, Set<Integer> importedIds) {
        Set<Integer> retained = referencedConfigs(db.getHistoryDao().findAll(), db.getKeepDao().getVod());
        retained.addAll(importedIds);
        for (Config config : selected) retained.add(config.getId());
        for (Config config : db.getConfigDao().findAll()) if (!retained.contains(config.getId())) db.getConfigDao().delete(config.getUrl(), config.getType());
        for (Config config : selected) preserveSelection(db, config);
    }

    private static void preserveSelection(AppDatabase db, Config config) {
        if (config.isEmpty()) return;
        Config selected = db.getConfigDao().findById(config.getId());
        Config latest = db.getConfigDao().findOne(config.getType());
        if (selected == null || latest == null || latest.getId() == selected.getId()) return;
        selected.setTime(Math.max(System.currentTimeMillis(), latest.getTime() + 1));
        db.getConfigDao().update(selected);
    }

    private static Set<Integer> referencedConfigs(List<History> history, List<Keep> keep) {
        Set<Integer> ids = new HashSet<>();
        for (History record : history) ids.add(record.getCid());
        for (Keep record : keep) ids.add(record.getCid());
        return ids;
    }

    private static Map<String, Object> exportSettings() {
        Map<String, ?> prefs = Prefers.getPrefers().getAll();
        Map<String, Object> values = new HashMap<>();
        SETTINGS_TYPES.forEach((key, type) -> {
            Object value = prefs.get(key);
            if (type.isInstance(value)) values.put(key, value);
        });
        return values;
    }

    private static SharedPreferences.Editor importSettings(Map<String, ?> values) {
        SharedPreferences.Editor editor = Prefers.getPrefers().edit();
        SETTINGS_TYPES.forEach((key, type) -> importSetting(editor, key, type, values.get(key)));
        return editor;
    }

    private static void importSetting(SharedPreferences.Editor editor, String key, Class<?> type, Object value) {
        if (value == null) editor.remove(key);
        else if (type == Boolean.class && value instanceof Boolean flag) editor.putBoolean(key, flag);
        else if (type == Float.class && value instanceof Number number && Float.isFinite(number.floatValue())) editor.putFloat(key, number.floatValue());
        else if (type == Integer.class && value instanceof Number number) editor.putInt(key, new JsonPrimitive(number).getAsBigDecimal().intValueExact());
        else throw new IllegalArgumentException(key);
    }

    private static boolean missingFile(String url) {
        return url.startsWith("file://") && !Path.local(url).canRead();
    }

    private static void refresh(int items, boolean themeChanged) {
        if (includes(items, CONFIG)) ConfigEvent.common();
        if (includes(items, HISTORY)) RefreshEvent.history();
        if (includes(items, KEEP)) RefreshEvent.keep();
        if (includes(items, SETTINGS)) RefreshEvent.size();
        if (themeChanged) RefreshEvent.theme();
    }
}
