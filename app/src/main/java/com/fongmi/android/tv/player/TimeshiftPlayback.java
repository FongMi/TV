package com.fongmi.android.tv.player;

import androidx.annotation.NonNull;
import androidx.media3.common.SimpleBasePlayer.State;
import androidx.media3.common.TimeshiftTimeline;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.HandlerWrapper;

import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Timeshift;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.github.catvod.net.OkHttp;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;

public final class TimeshiftPlayback {

    private final PlayerManager owner;
    private final Call.Factory requests;
    private final Clock clock;
    private final HandlerWrapper handler;
    private final Runnable update = this::updateWindow;
    private final TimeshiftTimeline timeline;
    private Timeshift config;
    private Call call;
    private SettableFuture<Void> pending;

    TimeshiftPlayback(PlayerManager owner) {
        this(owner, OkHttp.client(), Clock.DEFAULT);
    }

    TimeshiftPlayback(PlayerManager owner, Call.Factory requests, Clock clock) {
        this.owner = owner;
        this.requests = requests;
        this.clock = clock;
        this.timeline = new TimeshiftTimeline(clock);
        this.handler = clock.createHandler(owner.getPlayer().getApplicationLooper(), null);
    }

    void start(PlaySpec spec) {
        clear();
        Timeshift config = spec.getTimeshift();
        if (config == null || !config.isValid(clock.currentTimeMillis())) return;
        this.config = config;
        timeline.start(MediaItemFactory.from(spec));
        updateWindow();
    }

    void clear() {
        cancel();
        handler.removeCallbacks(update);
        boolean active = isActive();
        config = null;
        timeline.clear();
        if (active) owner.onTimeshiftChanged();
    }

    private void cancel() {
        if (call != null) call.cancel();
        if (pending != null) pending.cancel(false);
        call = null;
        pending = null;
    }

    public boolean isActive() {
        return config != null;
    }

    public boolean isReplaying() {
        return timeline.isReplaying();
    }

    void onSourceRestart() {
        timeline.onSourceRestart();
    }

    private void updateWindow() {
        if (!isActive()) return;
        long end = clock.currentTimeMillis();
        timeline.updateWindow(config.getStart(end), end);
        owner.onTimeshiftChanged();
        handler.postDelayed(update, 1000);
    }

    long getDuration() {
        return timeline.getDurationMs();
    }

    long getPosition() {
        return timeline.getPositionMs(owner.getPlayer());
    }

    public State getState(State state) {
        return timeline.projectState(owner.getPlayer(), state);
    }

    public ListenableFuture<?> seekTo(long position) {
        cancel();
        long time = timeline.getSeekTimeMs(position);
        SettableFuture<Void> future = SettableFuture.create();
        pending = future;
        call = requests.newCall(new Request.Builder().url(config.getUrl(time)).build());
        call.enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException error) {
                handler.post(() -> fail(future));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try (response) {
                    Result result = readSource(response);
                    handler.post(() -> apply(future, result, time));
                } catch (Exception error) {
                    handler.post(() -> fail(future));
                }
            }
        });
        return future;
    }

    private Result readSource(Response response) throws IOException {
        if (!response.isSuccessful() || response.body() == null) throw new IOException("Invalid timeshift response");
        Result result = Result.fromJson(response.body().string());
        if (result.hasMsg() || result.needParse() || result.getRealUrl().isEmpty()) throw new IOException("Missing direct timeshift source");
        return result;
    }

    private void apply(SettableFuture<Void> future, Result result, long time) {
        if (pending != future) return;
        call = null;
        pending = null;
        timeline.onSourceResolved(time);
        owner.applyTimeshift(result.getRealUrl(), result.getFormat(), result.getHeader());
        future.set(null);
    }

    private void fail(SettableFuture<Void> future) {
        if (pending != future) return;
        call = null;
        pending = null;
        owner.onTimeshiftError();
        future.set(null);
    }

}
