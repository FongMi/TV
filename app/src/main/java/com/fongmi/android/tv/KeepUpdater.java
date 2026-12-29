package com.fongmi.android.tv;

import android.os.SystemClock;

import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.KeepEpisode;
import com.fongmi.android.tv.bean.KeepUpdate;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.db.dao.KeepDao;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.utils.Task;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

public final class KeepUpdater {

    private static final Runnable POLL = KeepUpdater::onForeground;
    private static volatile KeepUpdater running;
    private static long nextCheck;

    private final List<Result> results = new ArrayList<>();
    private final List<Keep> updates = new ArrayList<>();
    private final Set<String> timedOut = new HashSet<>();
    private final List<Keep> items;
    private final VodConfig config;
    private final Runnable onFinish;
    private ListenableFuture<KeepEpisode> task;
    private boolean manual;
    private boolean changed;
    private int position;
    private int checked;
    private int failed;

    private record Result(Keep item, KeepEpisode episode, long time, KeepUpdate.Source source) {
    }

    KeepUpdater(VodConfig config, List<Keep> items, Runnable onFinish) {
        this.config = config;
        this.items = new ArrayList<>(items);
        this.onFinish = onFinish;
    }

    public static void viewed(Keep item, Vod vod) {
        if (vod == null || Setting.isIncognito() || !item.canCheck() || !KeepEpisode.hasContent(vod)) return;
        Supplier<KeepEpisode> snapshot = KeepEpisode.snapshot(vod);
        Task.executeSerial(() -> recordView(item, snapshot.get()));
    }

    private static void recordView(Keep item, KeepEpisode episode) {
        KeepUpdate update = AppDatabase.get().getKeepDao().record(item, episode, System.currentTimeMillis(), KeepUpdate.Source.VIEW);
        if (update == null) return;
        KeepNotification.cancelIfRead();
        WebDavSync.onLocalChange(BackupSync.KEEP);
        RefreshEvent.keep();
    }

    public static void setNotifications(boolean enabled) {
        Setting.putKeepNotify(enabled);
        if (!enabled) {
            App.removeCallbacks(POLL);
            KeepNotification.cancel();
        }
        schedule();
    }

    public static void onForeground() {
        if (App.isForeground() && Setting.isKeepNotify()) schedule();
    }

    public static void schedule() {
        if (!Setting.isKeepNotify() && !Setting.isKeepRecent()) {
            if (running != null && !running.manual) cancel();
            return;
        }
        if (running != null || VodConfig.get().getSites().isEmpty()) return;
        long delay = Math.max(nextCheck - SystemClock.elapsedRealtime(), KeepUpdate.nightDelay());
        if (delay == 0) check(false);
        else if (Setting.isKeepNotify()) App.post(POLL, delay);
    }

    public static void check() {
        if (running == null) check(true);
        else if (!running.manual) running.includeSkipped();
        if (running != null) Notify.show(R.string.update_check);
    }

    private static void check(boolean manual) {
        new KeepUpdater(VodConfig.get(), Keep.getCheckList(VodConfig.getCid(), manual), null).start(manual);
    }

    private void includeSkipped() {
        manual = true;
        Set<Keep> queued = new HashSet<>(items);
        int cid = items.get(0).getCid();
        for (Keep item : Keep.getCheckList(cid, true)) if (queued.add(item)) items.add(item);
    }

    static boolean canRunInBackground() {
        return Setting.isKeepNotify() && !App.isForeground() && running == null && KeepUpdate.nightDelay() == 0;
    }

    void start(boolean manual) {
        App.removeCallbacks(POLL);
        this.manual = manual;
        running = this;
        next();
    }

    public static void cancelBackground() {
        if (running != null && running.onFinish != null && !running.manual) cancel();
    }

    public static void cancel() {
        App.removeCallbacks(POLL);
        KeepUpdater updater = running;
        running = null;
        nextCheck = 0;
        if (updater == null) return;
        if (updater.task != null) updater.task.cancel(true);
        if (updater.onFinish != null) updater.onFinish.run();
    }

    private boolean hasNext() {
        return position < items.size() && (manual || KeepUpdate.nightDelay() == 0);
    }

    private void next() {
        if (running != this) return;
        while (hasNext()) {
            Keep item = items.get(position);
            if (!manual && !item.shouldCheck(System.currentTimeMillis())) {
                items.remove(position);
                continue;
            }
            position++;
            Site site = config.getSite(item.getSiteKey());
            if (site.isEmpty()) continue;
            if (timedOut.contains(site.getKey())) {
                failed++;
                continue;
            }
            requestDetail(item, site);
            return;
        }
        if (results.isEmpty() && updates.isEmpty()) finish();
        else Task.executeSerial(this::save);
    }

    private void requestDetail(Keep item, Site site) {
        KeepUpdate.Source source = manual ? KeepUpdate.Source.MANUAL : KeepUpdate.Source.AUTO;
        task = Task.submitLarge(() -> latest(site, item.getVodId()), Constant.TIMEOUT_VOD);
        Futures.addCallback(task, Task.callback(episode -> onResult(item, site, episode, source), error -> onError(site, error)), App::post);
    }

    private KeepEpisode latest(Site site, String id) throws Exception {
        for (Vod vod : SiteApi.loadDetail(site, id).getList()) {
            if (!id.equals(vod.getId())) continue;
            if (KeepEpisode.hasContent(vod.setFlags())) return KeepEpisode.latest(vod);
        }
        throw new IOException("Missing favorite detail");
    }

    private void onResult(Keep item, Site site, KeepEpisode episode, KeepUpdate.Source source) {
        if (running != this) return;
        if (site == config.getSite(item.getSiteKey())) {
            checked++;
            results.add(new Result(item, episode, System.currentTimeMillis(), source));
        }
        next();
    }

    private void onError(Site site, Throwable error) {
        if (running != this) return;
        if (error instanceof TimeoutException || error instanceof SocketTimeoutException) timedOut.add(site.getKey());
        failed++;
        next();
    }

    private void save() {
        if (running != this) return;
        AppDatabase db = AppDatabase.get();
        if (db.runInTransaction(() -> save(db.getKeepDao()))) {
            changed = true;
            WebDavSync.onLocalChange(BackupSync.KEEP);
        }
        App.post(this::finish);
    }

    private boolean save(KeepDao dao) {
        if (running != this) return false;
        boolean saved = false;
        updates.removeIf(item -> !item.getUpdate().isSameUpdate(dao.getUpdate(item.getKey(), item.getCreateTime())));
        for (Result result : results) {
            Keep item = result.item();
            KeepUpdate update = dao.record(item, result.episode(), result.time(), result.source());
            if (update == null) continue;
            saved = true;
            if (!update.unread()) continue;
            item.setUpdate(update);
            updates.add(item);
        }
        return saved;
    }

    private void finish() {
        if (running != this) return;
        if (hasNext()) {
            results.clear();
            next();
            return;
        }
        running = null;
        nextCheck = SystemClock.elapsedRealtime() + KeepUpdate.INTERVAL;
        if (Setting.isKeepNotify()) App.post(POLL, KeepUpdate.INTERVAL);
        if (changed) RefreshEvent.keep();
        if (!updates.isEmpty() && Setting.isKeepNotify()) {
            if (!KeepNotification.cancelIfRead()) KeepNotification.show(updates);
        } else if (manual) {
            KeepNotification.showResult(updates.size(), checked, failed);
        }
        if (onFinish != null) onFinish.run();
    }
}
