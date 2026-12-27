package com.fongmi.android.tv.playback.vod;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.playback.PlaybackResult;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.utils.SourceUrl;

import java.util.function.LongSupplier;

final class VodPreloader {

    private static final long PRELOAD_DELAY_MS = 15_000;

    private final VodPlaybackHost host;
    private final VodDataSource dataSource;
    private final VodPlaybackState state;
    private final LongSupplier clock;
    private long playedMs;
    private long playingSinceMs = C.TIME_UNSET;
    private boolean waiting;

    VodPreloader(VodPlaybackHost host, VodDataSource dataSource, VodPlaybackState state) {
        this(host, dataSource, state, SystemClock::elapsedRealtime);
    }

    VodPreloader(VodPlaybackHost host, VodDataSource dataSource, VodPlaybackState state, LongSupplier clock) {
        this.host = host;
        this.dataSource = dataSource;
        this.state = state;
        this.clock = clock;
    }

    void update(Result result) {
        clear();
        if (result.needParse() || state.isUseParse() || findNextEpisode() == null) return;
        waiting = true;
        onPlayingChanged(host.isPlayerPlaying());
    }

    void onPlayingChanged(boolean playing) {
        if (!waiting) return;
        long now = clock.getAsLong();
        if (playingSinceMs != C.TIME_UNSET) playedMs += now - playingSinceMs;
        playingSinceMs = playing ? now : C.TIME_UNSET;
    }

    void onTimeChanged() {
        if (!waiting) return;
        onPlayingChanged(host.isPlayerPlaying());
        if (playingSinceMs != C.TIME_UNSET && playedMs >= PRELOAD_DELAY_MS) preloadNext();
    }

    private void preloadNext() {
        Episode episode = findNextEpisode();
        clear();
        if (episode == null) return;
        VodPlayRequest request = state.createRequest(host.getVodKey(), state.getFlag(), episode, C.TIME_UNSET);
        state.beginPreload(request);
        dataSource.preloadContent(request);
    }

    @Nullable
    VodPlaybackState.PreloadEntry consume(Episode episode) {
        VodPlaybackState.PreloadEntry preload = state.consumePreload(host.getVodKey(), state.getFlag(), episode);
        if (preload == null) clear();
        return preload;
    }

    boolean seek(Episode episode) {
        VodPlaybackState.PreloadEntry preload = state.getPreload();
        return preload != null && preload.hasMediaPreload() && !host.usesResolvedEpisodeTransition() && preload.request().matches(host.getVodKey(), state.getFlag(), episode) && host.seekToPreloaded(preload.request());
    }

    void onResult(PlaybackResult<VodPlayRequest> preload) {
        VodPlaybackState.PreloadEntry pending = state.getPreload();
        if (preload == null || pending == null || !pending.isPending() || pending.request() != preload.request()) return;
        prepare(preload.request(), preload.result(), C.TIME_UNSET);
    }

    void onOpeningChanged() {
        VodPlaybackState.PreloadEntry preload = state.getPreload();
        if (preload == null || !preload.hasMediaPreload()) return;
        Result result = preload.result();
        long positionMs = startPositionMs(result);
        if (preload.startPositionMs() == positionMs) return;
        if (host.updatePreloadedStartPosition(preload.request(), positionMs)) state.completePreload(result, positionMs);
        else prepare(preload.request(), result, positionMs);
    }

    void onError(VodPlayRequest request) {
        VodPlaybackState.PreloadEntry preload = state.getPreload();
        if (preload == null || preload.request() != request) return;
        if (preload.isPending() || !host.usesResolvedEpisodeTransition()) clear();
        else if (preload.hasMediaPreload()) state.completePreload(preload.result(), C.TIME_UNSET);
    }

    void clear() {
        waiting = false;
        playedMs = 0;
        playingSinceMs = C.TIME_UNSET;
        dataSource.cancelPreloadContent();
        state.clearPreload();
        host.clearPreload();
    }

    @Nullable
    private Episode findNextEpisode() {
        if (state.getEpisodeEndTimer() != null || !state.hasEpisode() || !host.canPreloadNext()) return null;
        History history = state.getHistory();
        int offset = history != null && history.isRevPlay() ? -1 : 1;
        Episode episode = state.getRelativeEpisode(offset);
        return episode.isSelected() || SourceUrl.isResolved(episode.getUrl()) ? null : episode;
    }

    private void prepare(VodPlayRequest request, Result result, long positionMs) {
        Episode episode = state.findEpisode(host.getVodKey(), request);
        if (episode == null || !host.canPreloadNext() || !request.accepts(result)) {
            clear();
            return;
        }
        state.applyQuality(request, result);
        if (!isPreloadable(result)) {
            clear();
            return;
        }
        start(request, result, episode, positionMs == C.TIME_UNSET ? startPositionMs(result) : positionMs);
    }

    private boolean isPreloadable(Result result) {
        return !result.hasMsg() && !result.needParse() && !result.isUseParse() && !result.getRealUrl().isEmpty() && Source.get().canPreload(result.getUrl().uri());
    }

    private long startPositionMs(Result result) {
        return Math.max(0, VodSkipPolicy.startPositionMs(state.getHistory(), result, C.TIME_UNSET));
    }

    private void start(VodPlayRequest request, Result result, Episode episode, long positionMs) {
        Flag flag = state.findFlag(host.getVodKey(), request);
        MediaMetadata metadata = VodPlaybackMedia.metadata(state.getHistory(), flag, episode, result);
        boolean keepResolved = host.usesResolvedEpisodeTransition();
        if (keepResolved) state.completePreload(result, C.TIME_UNSET);
        if (host.preloadPlayback(result, positionMs, metadata, request)) state.completePreload(result, positionMs);
        else if (!keepResolved) clear();
    }
}
