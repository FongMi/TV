package com.fongmi.android.tv.playback.vod;

import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.media3.common.C;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.SourceUrl;
import com.github.catvod.utils.Task;

public class VodHistoryPolicy {

    record Selection(History history, @Nullable History.Resume resume) {}

    Selection findOrCreate(String key, String mark, Vod item, History history, boolean opening) {
        History.Resume resume = null;
        if (history == null) {
            history = History.find(key);
            if (history == null) {
                history = create(key, item);
                resume = history.findEpisode(item.getFlags());
            } else if (opening && item.getName().equals(history.getVodName())) {
                resume = history.findSavedResume(item.getFlags());
            }
        } else if (!key.equals(history.getKey())) {
            history.setKey(key);
            history.setCid(VodConfig.getCid());
        }
        if (!TextUtils.isEmpty(mark)) history.setVodRemarks(mark);
        if (Setting.isIncognito()) history.delete();
        item.checkName(history.getVodName());
        history.setVodName(item.getName());
        history.setVodPic(item.getPic());
        return new Selection(history, resume);
    }

    private History create(String key, Vod item) {
        History history = new History();
        history.setKey(key);
        history.setCid(VodConfig.getCid());
        history.setVodName(item.getName());
        return history;
    }

    public void save(History history, boolean exit) {
        save(history, exit, true);
    }

    public void save(History history, boolean exit, boolean merge) {
        if (history == null || !history.canSave() || Setting.isIncognito()) return;
        savePlayback(history, exit, merge);
    }

    private void savePlayback(History history, boolean exit, boolean merge) {
        History copy = copyForSave(history);
        Task.executeSerial(() -> {
            copy.save(merge, exit);
            if (exit) RefreshEvent.history();
        });
    }

    public void saveProgress(History history, boolean exit, long time, long position, long duration, boolean merge) {
        applyProgress(history, time, position, duration);
        save(history, exit, merge);
    }

    public void saveVisit(History history, boolean exit, long time) {
        if (history == null || Setting.isIncognito()) return;
        history.setCreateTime(time);
        history.setPosition(C.TIME_UNSET);
        history.setDuration(C.TIME_UNSET);
        savePlayback(history, exit, false);
    }

    public void saveDiscVisit(History history, boolean exit, long time) {
        if (history == null || Setting.isIncognito()) return;
        history.setCreateTime(time);
        savePlayback(history, exit, false);
    }

    public void saveCurrent(History history) {
        saveCurrent(history, false);
    }

    public void saveCurrent(History history, boolean refresh) {
        if (history == null || Setting.isIncognito()) return;
        History copy = copyForSave(history);
        Task.executeSerial(() -> {
            copy.save();
            if (refresh) RefreshEvent.history();
        });
    }

    public void updateEpisode(History history, Flag flag, Episode episode) {
        if (history == null || flag == null || episode == null) return;
        if (!matchesEpisode(history, flag, episode)) {
            history.setPosition(C.TIME_UNSET);
            history.setDuration(C.TIME_UNSET);
        }
        history.selectEpisode(flag, episode);
    }

    private boolean matchesEpisode(History history, Flag flag, Episode episode) {
        if (!flag.getFlag().equals(history.getVodFlag())) return false;
        String previous = history.getEpisodeUrl();
        String current = episode.getUrl();
        return !current.isEmpty() && (current.equals(previous) || SourceUrl.same(previous, current));
    }

    public void updateProgress(History history, long time, long position, long duration) {
        if (position < 0 || duration <= 0) return;
        applyProgress(history, time, position, duration);
        if (history != null && history.canSave() && history.canScheduleSave()) saveCurrent(history);
    }

    private void applyProgress(History history, long time, long position, long duration) {
        if (history == null || position < 0 || duration <= 0) return;
        history.setCreateTime(time);
        history.setPosition(position);
        history.setDuration(duration);
    }

    private History copyForSave(History history) {
        history.markSaveScheduled();
        return history.copy();
    }
}
