package com.fongmi.android.tv.player.mpv;

import android.content.res.AssetManager;
import android.os.Handler;

import androidx.annotation.Nullable;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvScriptClient;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.OutputSetting.Anime4kMode;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Task;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CancellationException;

final class MpvAnime4k {

    private static final String ASSETS = "mpv/anime4k";
    private static final String SCRIPT = "tv_anime4k";
    private static final String STATUS = "tv-anime4k";
    private static final long TIMEOUT_MS = 5000;
    private final MpvPlayer player;
    private final Handler handler;
    private final Runnable statusListener = this::onStatusChanged;
    private final Runnable timeout = this::onTimeout;
    @Nullable private MpvScriptClient script;
    @Nullable private SettableFuture<Void> change;
    private Anime4kMode scriptMode = Anime4kMode.OFF;
    private Anime4kMode requested;
    private boolean saveChange;
    private boolean restorePending = true;
    private int sentRevision = -1;

    MpvAnime4k(MpvPlayer player) {
        this.player = player;
        this.handler = new Handler(player.getApplicationLooper());
        player.addScriptDataListener(statusListener);
    }

    static boolean isBinding(String name) {
        return name.startsWith(SCRIPT + "/");
    }

    void restore() {
        if (!restorePending) return;
        restorePending = false;
        Anime4kMode mode = OutputSetting.getMpvAnime4kMode();
        if (mode != Anime4kMode.OFF) Futures.addCallback(request(mode, false), Task.callback(result -> {}, this::showError), MoreExecutors.directExecutor());
    }

    @Nullable
    ListenableFuture<Void> getChange() {
        return change;
    }

    ListenableFuture<Void> setMode(Anime4kMode mode) {
        restorePending = false;
        if (change != null) return Futures.immediateCancelledFuture();
        if (mode != scriptMode) return request(mode, true);
        if (mode != OutputSetting.getMpvAnime4kMode()) OutputSetting.putMpvAnime4kMode(mode);
        return Futures.immediateVoidFuture();
    }

    private ListenableFuture<Void> request(Anime4kMode mode, boolean save) {
        SettableFuture<Void> result = SettableFuture.create();
        change = result;
        requested = mode;
        saveChange = save;
        sentRevision = -1;
        handler.postDelayed(timeout, TIMEOUT_MS);
        if (script == null) load(result);
        else onStatusChanged();
        return result;
    }

    private void load(SettableFuture<Void> result) {
        ListenableFuture<File> preparation = Task.executor().submit(this::prepareScript);
        Futures.addCallback(preparation, Task.callback(this::openScript, this::finish), action -> handler.post(() -> {
            if (change == result) action.run();
        }));
    }

    private void openScript(File directory) {
        script = player.openScript(directory.getAbsolutePath(), statusListener, this::onLoadFailed);
        if (script == null) onLoadFailed();
    }

    private File prepareScript() throws IOException {
        File directory = new File(Path.files(), SCRIPT);
        AssetManager assets = App.get().getAssets();
        String[] files = assets.list(ASSETS);
        if (files == null || files.length == 0) throw new IOException(ASSETS);
        for (String name : files) if (!name.equals("LICENSE")) Path.writeAtomically(new File(directory, name), assets.open(ASSETS + "/" + name));
        return directory;
    }

    private void onStatusChanged() {
        if (change == null || script == null || !script.isLoaded()) return;
        String data = player.getScriptData(STATUS);
        if (data == null) return;
        try {
            JSONObject status = new JSONObject(data);
            int revision = status.getInt("revision");
            if (sentRevision < 0) send(revision);
            else if (revision != sentRevision) complete(status);
        } catch (JSONException e) {
            invalidateScript(e);
        }
    }

    private void send(int revision) {
        sentRevision = revision;
        if (!player.runScriptBinding(SCRIPT + "/" + requested.value)) onLoadFailed();
    }

    private void complete(JSONObject status) throws JSONException {
        String error = status.getString("error");
        if (!error.isEmpty()) {
            finish(new IllegalStateException(error));
            return;
        }
        if (!requested.value.equals(status.getString("mode"))) {
            invalidateScript(new IllegalStateException(ResUtil.getString(R.string.mpv_script_unavailable)));
            return;
        }
        scriptMode = requested;
        if (saveChange) OutputSetting.putMpvAnime4kMode(scriptMode);
        finish(null);
    }

    private void onLoadFailed() {
        invalidateScript(new IllegalStateException(ResUtil.getString(R.string.mpv_script_unavailable)));
    }

    private void onTimeout() {
        invalidateScript(new IllegalStateException(ResUtil.getString(R.string.mpv_script_timeout)));
    }

    private void invalidateScript(Throwable error) {
        closeScript();
        finish(error);
    }

    private void finish(@Nullable Throwable error) {
        SettableFuture<Void> result = clearChange();
        if (result == null) return;
        if (error == null) result.set(null);
        else result.setException(error);
    }

    @Nullable
    private SettableFuture<Void> clearChange() {
        handler.removeCallbacks(timeout);
        SettableFuture<Void> result = change;
        change = null;
        return result;
    }

    private void closeScript() {
        if (script != null) script.close();
        script = null;
        scriptMode = Anime4kMode.OFF;
    }

    private void showError(Throwable error) {
        if (!(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.player_mpv_anime4k, error));
    }

    void release() {
        player.removeScriptDataListener(statusListener);
        SettableFuture<Void> result = clearChange();
        if (result != null) result.cancel(false);
        closeScript();
    }
}
