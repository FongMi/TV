package com.fongmi.android.tv;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.KeepUpdate;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.github.catvod.utils.Task;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.concurrent.CancellationException;

public class KeepJobService extends JobService {

    private static final String TAG = KeepJobService.class.getSimpleName();
    private static final int ID = 9531;

    private ListenableFuture<KeepUpdater> task;
    private JobParameters params;
    private VodConfig local;

    public static void schedule() {
        Context context = App.get().getBaseContext();
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!Setting.isKeepNotify()) {
            scheduler.cancel(ID);
        } else if (scheduler.getPendingJob(ID) == null) {
            ComponentName service = new ComponentName(context, KeepJobService.class);
            JobInfo job = new JobInfo.Builder(ID, service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(KeepUpdate.INTERVAL).setPersisted(true).build();
            if (scheduler.schedule(job) == JobScheduler.RESULT_FAILURE) Log.w(TAG, "Failed to schedule favorites");
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (this.params != null || !KeepUpdater.canRunInBackground()) return false;
        this.params = params;
        VodConfig local = this.local = new VodConfig();
        task = Task.submitLarge(() -> load(local), Constant.TIMEOUT_VOD);
        Futures.addCallback(task, Task.callback(updater -> onLoaded(params, updater), error -> onError(params, error)), App::post);
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (this.params == null) return false;
        this.params = null;
        task.cancel(true);
        KeepUpdater.cancelBackground();
        release();
        KeepUpdater.onForeground();
        return false;
    }

    private KeepUpdater load(VodConfig local) throws Exception {
        Config config = Config.vod();
        if (config.isEmpty()) return null;
        VodConfig vod = loadConfig(config, local);
        if (vod == null || Thread.currentThread().isInterrupted()) return null;
        List<Keep> items = Keep.getCheckList(config.getId());
        return items.isEmpty() ? null : new KeepUpdater(vod, items, this::finish);
    }

    private VodConfig loadConfig(Config config, VodConfig local) throws Exception {
        VodConfig vod = VodConfig.get();
        if (vod.getSites().isEmpty()) {
            if (HomeActivity.isRunning() || PlaybackService.isRunning() || !Setting.isKeepNotify()) return null;
            if (Keep.getCheckList(config.getId()).isEmpty() || Thread.currentThread().isInterrupted()) return null;
            vod = vod.loadSites(local.config(config));
        }
        Config selected = vod.getSelectedConfig();
        if (!config.equals(selected) || !config.getUrl().equals(selected.getUrl())) return null;
        return vod.getSites().isEmpty() ? null : vod;
    }

    private void onLoaded(JobParameters params, KeepUpdater updater) {
        if (this.params != params) return;
        if (updater == null || !KeepUpdater.canRunInBackground()) finish();
        else updater.start(false);
    }

    private void onError(JobParameters params, Throwable error) {
        if (this.params != params) return;
        if (!(error instanceof CancellationException)) Log.w(TAG, "Failed to load favorites", error);
        finish();
    }

    private void finish() {
        if (params == null) return;
        release();
        jobFinished(params, false);
        params = null;
    }

    private void release() {
        if (Server.get().stopLocal(local) && !App.isForeground()) HomeActivity.releaseResources();
        task = null;
        local = null;
    }
}
