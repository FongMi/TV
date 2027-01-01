package com.fongmi.android.tv.bean;

import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.impl.Diffable;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.setting.SpeedSetting;
import com.fongmi.android.tv.utils.SourceUrl;
import com.github.catvod.utils.Task;
import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

@Entity
public class History implements Diffable<History> {

    public static final long AUTO_SKIP = -1L;
    private static final Comparator<History> RECENT_FIRST = Comparator.comparingLong(History::getCreateTime).reversed().thenComparing(History::getKey);

    @NonNull
    @PrimaryKey
    @SerializedName("key")
    private String key;
    @SerializedName("vodPic")
    private String vodPic;
    @SerializedName("vodName")
    private String vodName;
    @SerializedName("vodFlag")
    private String vodFlag;
    @SerializedName("vodRemarks")
    private String vodRemarks;
    @SerializedName("episodeUrl")
    private String episodeUrl;
    @SerializedName("revSort")
    private boolean revSort;
    @SerializedName("revPlay")
    private boolean revPlay;
    @SerializedName("createTime")
    private long createTime;
    @SerializedName("opening")
    private long opening;
    @SerializedName("ending")
    private long ending;
    @SerializedName("position")
    private long position;
    @SerializedName("duration")
    private long duration;
    @SerializedName("speed")
    private float speed;
    @SerializedName("scale")
    private int scale;
    @SerializedName("cid")
    private int cid;

    private transient long saveTime;

    public History() {
        this.speed = SpeedSetting.NORMAL;
        this.scale = -1;
        this.ending = C.TIME_UNSET;
        this.opening = C.TIME_UNSET;
        this.position = C.TIME_UNSET;
        this.duration = C.TIME_UNSET;
    }

    public static History objectFrom(String str) {
        return App.gson().fromJson(str, History.class);
    }

    public static List<History> get() {
        return get(VodConfig.getCid());
    }

    public static List<History> get(int cid) {
        return AppDatabase.get().getHistoryDao().find(cid, System.currentTimeMillis() - Constant.HISTORY_TIME);
    }

    public static History find(String key) {
        return AppDatabase.get().getHistoryDao().find(VodConfig.getCid(), key);
    }

    public static List<History> findByName(String name) {
        try {
            return AppDatabase.get().getHistoryDao().findByName(VodConfig.getCid(), name);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public static void delete(int cid) {
        AppDatabase.get().getHistoryDao().delete(cid);
    }

    public static void clear(int cid) {
        Task.executeSerial(() -> {
            AppDatabase db = AppDatabase.get();
            boolean removed = db.runInTransaction(() -> {
                boolean recorded = RecordDeletion.rememberHistory(db, cid, db.getHistoryDao().find(cid));
                db.getHistoryDao().delete(cid);
                return recorded;
            });
            if (removed) WebDavSync.onRecordDeletion(BackupSync.HISTORY);
        });
    }

    @NonNull
    public String getKey() {
        return key;
    }

    public void setKey(@NonNull String key) {
        this.key = key;
    }

    public String getVodPic() {
        return vodPic;
    }

    public void setVodPic(String vodPic) {
        this.vodPic = vodPic;
    }

    public String getVodName() {
        return vodName;
    }

    public void setVodName(String vodName) {
        this.vodName = vodName;
    }

    public String getVodFlag() {
        return vodFlag;
    }

    public void setVodFlag(String vodFlag) {
        this.vodFlag = vodFlag;
    }

    public String getVodRemarks() {
        return vodRemarks == null ? "" : vodRemarks;
    }

    public void setVodRemarks(String vodRemarks) {
        this.vodRemarks = vodRemarks;
    }

    public String getEpisodeUrl() {
        return episodeUrl == null ? "" : episodeUrl;
    }

    public void setEpisodeUrl(String episodeUrl) {
        this.episodeUrl = episodeUrl;
    }

    public boolean isRevSort() {
        return revSort;
    }

    public void setRevSort(boolean revSort) {
        this.revSort = revSort;
    }

    public boolean isRevPlay() {
        return revPlay;
    }

    public void setRevPlay(boolean revPlay) {
        this.revPlay = revPlay;
    }

    public long getCreateTime() {
        return createTime;
    }

    public void setCreateTime(long createTime) {
        this.createTime = createTime;
    }

    public void markSaveScheduled() {
        saveTime = System.currentTimeMillis();
    }

    public long getOpening() {
        return opening;
    }

    public static boolean isAutoSkip(long value) {
        return value == C.TIME_UNSET || value == AUTO_SKIP;
    }

    public void setOpening(long opening) {
        this.opening = opening;
    }

    public long getEnding() {
        return ending;
    }

    public void setEnding(long ending) {
        this.ending = ending;
    }

    public long getPosition() {
        return position;
    }

    public void setPosition(long position) {
        this.position = position;
    }

    public long getDuration() {
        return duration;
    }

    public void setDuration(long duration) {
        this.duration = duration;
    }

    public float getSpeed() {
        return Float.isFinite(speed) && speed > 0 ? speed : SpeedSetting.NORMAL;
    }

    public void setSpeed(float speed) {
        this.speed = speed;
    }

    public int getScale() {
        return scale;
    }

    public void setScale(int scale) {
        this.scale = scale;
    }

    public int getCid() {
        return cid;
    }

    public void setCid(int cid) {
        this.cid = cid;
    }

    public History cid(int cid) {
        setKey(getSiteKey().concat(AppDatabase.SYMBOL).concat(getVodId()).concat(AppDatabase.SYMBOL) + cid);
        setCid(cid);
        return this;
    }

    public String getSiteName() {
        return VodConfig.get().getSite(getSiteKey()).getName();
    }

    public String getSiteKey() {
        return getKey().split(AppDatabase.SYMBOL)[0];
    }

    public String getVodId() {
        return getKey().split(AppDatabase.SYMBOL)[1];
    }

    public Flag getFlag() {
        return Flag.create(getVodFlag());
    }

    public Episode getEpisode() {
        return Episode.create(getVodRemarks(), getEpisodeUrl());
    }

    public int getSiteVisible() {
        return TextUtils.isEmpty(getSiteName()) ? View.GONE : View.VISIBLE;
    }

    public int getRevPlayText() {
        return isRevPlay() ? R.string.play_backward : R.string.play_forward;
    }

    public int getRevPlayHint() {
        return isRevPlay() ? R.string.play_backward_hint : R.string.play_forward_hint;
    }

    public static boolean hasSimilarDuration(long first, long second) {
        return first > 0 && second > 0 && Math.abs(first - second) <= TimeUnit.MINUTES.toMillis(10);
    }

    public boolean sameSeries(History item) {
        if (cid != item.cid || TextUtils.isEmpty(vodName) || !vodName.equals(item.getVodName()) || !hasSimilarDuration(duration, item.duration)) return false;
        Integer first = episodeSeason();
        Integer second = item.episodeSeason();
        return first == null || second == null || first.equals(second);
    }

    @Nullable
    private Integer episodeSeason() {
        if (TextUtils.isEmpty(vodRemarks)) return null;
        EpisodeIdentity episode = EpisodeIdentity.fromHistory(this);
        if (episode == null) return null;
        return episode.season() < 0 ? 1 : episode.season();
    }

    public static Map<History, History> replacements(List<History> items) {
        Map<String, List<History>> titles = new HashMap<>();
        Map<History, History> replaced = new HashMap<>();
        List<History> ordered = new ArrayList<>(items);
        ordered.sort(RECENT_FIRST);
        for (History item : ordered) {
            if (TextUtils.isEmpty(item.vodName) || item.duration <= 0) continue;
            List<History> kept = titles.computeIfAbsent(item.vodName, name -> new ArrayList<>());
            History latest = kept.stream().filter(item::sameSeries).findFirst().orElse(null);
            if (latest == null) kept.add(item);
            else replaced.put(item, latest);
        }
        return replaced;
    }

    private void copyTo(History item) {
        if (getEnding() != C.TIME_UNSET) item.setEnding(getEnding());
        if (getOpening() != C.TIME_UNSET) item.setOpening(getOpening());
    }

    public boolean canSave() {
        return getPosition() >= 0 && getDuration() > 0;
    }

    public boolean canScheduleSave() {
        return System.currentTimeMillis() - saveTime > TimeUnit.SECONDS.toMillis(5);
    }

    public History copy() {
        History item = new History();
        item.key = key;
        item.vodPic = vodPic;
        item.vodName = vodName;
        item.vodFlag = vodFlag;
        item.vodRemarks = vodRemarks;
        item.episodeUrl = episodeUrl;
        item.revSort = revSort;
        item.revPlay = revPlay;
        item.createTime = createTime;
        item.opening = opening;
        item.ending = ending;
        item.position = position;
        item.duration = duration;
        item.speed = speed;
        item.scale = scale;
        item.cid = cid;
        return item;
    }

    private List<History> matchingRecords(AppDatabase db) {
        if (TextUtils.isEmpty(vodName) || duration <= 0) return List.of();
        return db.getHistoryDao().findByName(cid, vodName).stream().filter(item -> !equals(item) && sameSeries(item)).toList();
    }

    private boolean merge(AppDatabase db) {
        List<History> matches = matchingRecords(db);
        if (matches.isEmpty()) return true;
        History latest = matches.get(0);
        if (RECENT_FIRST.compare(latest, this) < 0) return false;
        if (getEnding() == C.TIME_UNSET) setEnding(latest.getEnding());
        if (getOpening() == C.TIME_UNSET) setOpening(latest.getOpening());
        for (History item : matches) item.replaceWith(db, this);
        return true;
    }

    public void replaceWith(AppDatabase db, History latest) {
        Config config = db.getConfigDao().findById(cid);
        if (config != null && config.getType() == 0 && !config.isEmpty()) {
            RecordDeletion deletion = RecordDeletion.replacedHistory(config.getUrl(), this, latest);
            if (deletion.valid()) db.getRecordDeletionDao().remember(deletion);
        }
        db.getHistoryDao().delete(cid, key);
    }

    public void replace(String key) {
        if (getKey().equals(key)) return;
        if (Setting.isIncognito()) {
            delete();
        } else {
            AppDatabase db = AppDatabase.get();
            if (db.runInTransaction(() -> replace(db, key))) WebDavSync.onLocalChange(BackupSync.HISTORY);
        }
        setKey(key);
    }

    private boolean replace(AppDatabase db, String newKey) {
        History current = db.getHistoryDao().find(cid, key);
        if (current == null || createTime > current.getCreateTime()) current = this;
        boolean recorded = RecordDeletion.rememberHistory(db, cid, List.of(current));
        delete();
        RecordDeletion deletion = RecordDeletion.find(db, BackupSync.HISTORY, cid, newKey);
        if (deletion != null) createTime = Math.max(createTime, deletion.getTime() + 1);
        return recorded;
    }

    public History save() {
        return save(canSave());
    }

    public History save(boolean merge) {
        return save(merge, false);
    }

    public History save(boolean merge, boolean exit) {
        saveTime = System.currentTimeMillis();
        AppDatabase db = AppDatabase.get();
        boolean saved = db.runInTransaction(() -> {
            History current = db.getHistoryDao().find(cid, key);
            if (current != null && current.getCreateTime() > createTime) return false;
            RecordDeletion deletion = RecordDeletion.find(db, BackupSync.HISTORY, cid, key);
            if (deletion != null && deletion.getTime() >= createTime) return false;
            if (merge && !merge(db)) return false;
            if (deletion != null) db.getRecordDeletionDao().delete(deletion);
            db.getHistoryDao().insertOrUpdate(this);
            return true;
        });
        if (saved && exit) WebDavSync.onPlaybackExit();
        else if (saved) WebDavSync.onHistoryProgress();
        return this;
    }

    public History remove() {
        AppDatabase db = AppDatabase.get();
        boolean removed = db.runInTransaction(() -> {
            History current = db.getHistoryDao().find(cid, key);
            if (current == null) return false;
            List<History> records = new ArrayList<>();
            records.add(current);
            for (History item : current.matchingRecords(db)) if (RECENT_FIRST.compare(current, item) < 0) records.add(item);
            boolean recorded = RecordDeletion.rememberHistory(db, cid, records);
            records.forEach(History::delete);
            return recorded;
        });
        if (removed) WebDavSync.onRecordDeletion(BackupSync.HISTORY);
        return this;
    }

    public History delete() {
        AppDatabase db = AppDatabase.get();
        db.getHistoryDao().delete(getCid(), getKey());
        Track.delete(db, getKey());
        return this;
    }

    @Nullable
    public Resume findEpisode(List<Flag> flags) {
        Flag first = Flag.firstWithEpisodes(flags);
        if (first == null) return null;
        selectEpisode(first, first.getEpisodes().get(0));
        List<History> histories = findByName(getVodName());
        for (History item : histories) {
            if (!getKey().equals(item.getKey())) continue;
            EpisodeIdentity.Match match = EpisodeIdentity.findSaved(flags, item);
            if (match == null) continue;
            item.copyTo(this);
            setPosition(item.getPosition());
            setDuration(item.getDuration());
            selectEpisode(match.flag(), match.episode());
            return null;
        }
        return findResume(histories, flags, null);
    }

    @Nullable
    public Resume findSavedResume(List<Flag> flags) {
        if (SourceUrl.isResolved(getEpisodeUrl()) || TextUtils.isEmpty(getVodName())) return null;
        EpisodeIdentity.Match saved = EpisodeIdentity.findSaved(flags, this);
        if (saved == null) return null;
        return findResume(findByName(getVodName()), List.of(saved.flag()), saved);
    }

    @Nullable
    private Resume findResume(List<History> histories, List<Flag> flags, @Nullable EpisodeIdentity.Match saved) {
        EpisodeIdentity.Match selected = saved;
        List<Progress> progress = new ArrayList<>();
        for (History item : histories) {
            if (saved != null && item.createTime <= createTime) break;
            if (getKey().equals(item.getKey()) || SourceUrl.isResolved(item.getEpisodeUrl())) continue;
            EpisodeIdentity.Match match = EpisodeIdentity.findResume(flags, item.getVodRemarks(), item.getVodFlag(), getVodName());
            if (match == null || selected != null && match.episode() != selected.episode()) continue;
            if (selected == null) {
                selected = match;
                selectEpisode(match.flag(), match.episode());
            }
            if (item.position <= 0 || item.position >= item.duration) break;
            progress.add(new Progress(item.position, item.duration));
        }
        if (saved != null && position > 0 && position < duration) progress.add(new Progress(position, duration));
        if (selected == null || progress.isEmpty()) return null;
        return new Resume(selected.flag(), selected.episode(), progress);
    }

    public record Progress(long position, long duration) {}

    public record Resume(Flag flag, Episode episode, List<Progress> progress) {}

    public void selectEpisode(Flag flag, Episode episode) {
        setVodFlag(flag.getFlag());
        setEpisodeUrl(episode.getUrl());
        setVodRemarks(episode.getName());
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof History it)) return false;
        return Objects.equals(getKey(), it.getKey());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getKey());
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }

    @Override
    public boolean isSameItem(History other) {
        return equals(other);
    }

    @Override
    public boolean isSameContent(History other) {
        return Objects.equals(getVodName(), other.getVodName()) && Objects.equals(getVodPic(), other.getVodPic()) && getCreateTime() == other.getCreateTime();
    }
}
