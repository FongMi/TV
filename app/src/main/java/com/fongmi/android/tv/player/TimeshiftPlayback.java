package com.fongmi.android.tv.player;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.SimpleBasePlayer.State;
import com.fongmi.android.tv.player.TimeshiftSession;
import androidx.media3.common.util.Clock;

import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Timeshift;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.github.catvod.net.OkHttp;
import com.google.common.base.Supplier;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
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
    private final TimeshiftSession<Result> session;

    TimeshiftPlayback(PlayerManager owner) {
        this(owner, OkHttp.client(), Clock.DEFAULT);
    }

    TimeshiftPlayback(PlayerManager owner, Call.Factory requests, Clock clock) {
        this.owner = owner;
        this.requests = requests;
        this.clock = clock;
        this.session = new TimeshiftSession<>(owner.getPlayer().getApplicationLooper(), clock, owner::onTimeshiftChanged, owner::applyTimeshift, owner::onTimeshiftError);
    }

    void start(PlaySpec spec) {
        Timeshift config = spec.getTimeshift();
        if (config == null || !config.isValid(clock.currentTimeMillis())) clear();
        else session.start(MediaItemFactory.from(spec), config::getStart, time -> resolveSource(config, time));
    }

    void clear() {
        session.clear();
    }

    public boolean isActive() {
        return session.isActive();
    }

    public boolean isReplaying() {
        return session.isReplaying();
    }

    long onSourceRestart(long sourcePositionMs) {
        return session.onSourceRestart(sourcePositionMs);
    }

    long getDuration() {
        return session.getDurationMs();
    }

    long getPosition() {
        return session.getPositionMs(owner.getPlayer());
    }

    public State getState(State state) {
        return session.projectState(owner.getPlayer(), state);
    }

    public ListenableFuture<?> seekTo(long position) {
        return seekTo(position, () -> {
            if (position == C.TIME_UNSET) owner.getPlayer().seekToDefaultPosition();
            else owner.getPlayer().seekTo(position);
            return Futures.immediateVoidFuture();
        });
    }

    public ListenableFuture<?> seekTo(long position, Supplier<ListenableFuture<?>> forwardSeek) {
        return session.seekTo(position, forwardSeek);
    }

    private ListenableFuture<Result> resolveSource(Timeshift config, long time) {
        SettableFuture<Result> future = SettableFuture.create();
        Call call = requests.newCall(new Request.Builder().url(config.getUrl(time)).build());
        future.addListener(() -> {
            if (future.isCancelled()) call.cancel();
        }, MoreExecutors.directExecutor());
        call.enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException error) {
                future.setException(error);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try (response) {
                    future.set(readSource(response));
                } catch (Exception error) {
                    future.setException(error);
                }
            }
        });
        return future;
    }

    private Result readSource(Response response) throws IOException {
        if (!response.isSuccessful() || response.body() == null) throw new IOException("Invalid timeshift response");
        Result result = Result.fromJson(response.body().string());
        if (result.hasMsg() || result.needParse()) throw new IOException("Missing direct timeshift source");
        String url = result.getRealUrl();
        if (url.isEmpty() || !ConcatenatingUrl.isValid(url)) throw new IOException("Invalid timeshift URL");
        return result;
    }
}
