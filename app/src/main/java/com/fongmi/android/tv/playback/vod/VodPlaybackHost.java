package com.fongmi.android.tv.playback.vod;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;

import java.util.List;

public interface VodPlaybackHost {

    String getVodKey();

    String getVodId();

    void setVodId(String id);

    String getVodName();

    String getVodPic();

    String getVodMark();

    default void clearVodMark() {
    }

    String getVodPlayId();

    void clearVodPlayId();

    String getHistoryKey();

    default History takeCastHistory() {
        return null;
    }

    boolean isSiteChangeable();

    boolean isFromCollect();

    boolean isHostFinishing();

    boolean isPlayerEmpty();

    boolean hasPlaybackSession();

    boolean isLivePlayback();

    boolean canTrackPlaybackProgress();

    default boolean isIsoNavigationPlayback() {
        return false;
    }

    boolean canPreloadNext();

    boolean usesResolvedEpisodeTransition();

    boolean isPlayerPlaying();

    long getPlayerPosition();

    long getPlayerDuration();

    void usePushId(String id);

    default void openPush(String target) {
        throw new UnsupportedOperationException();
    }

    void onPlaybackRequested();

    void prepareSource(Vod item);

    default void showSourceEpisodeSelection(String message) {
        showDetailMessage(message);
    }

    default void showSourceSwitchFailure(String message) {
        resetPlaybackForError(message, false);
    }

    default boolean isSourcePlaybackReady() {
        return false;
    }

    default boolean canSeekSourceResume(long position) {
        return false;
    }

    default void seekSourceResume(long position) {
        seekPlayback(position);
    }

    void stopPlaybackForRefresh();

    default void stopPlaybackForEpisodeTransition() {
        stopPlaybackForRefresh();
    }

    @Nullable
    default PlaybackException getNativePlaybackError() {
        return null;
    }

    void resetPlaybackForError(String msg, boolean resetTracks);

    void replay(long position);

    void seekPlayback(long position);

    void onEpisodeEndTimerChanged(boolean armed);

    void finishAtEpisodeEnd();

    default void setPlaybackEnding(long endingMs) {
    }

    default boolean isPlaybackEndingManaged() {
        return false;
    }

    default boolean isSeekPreviewActive() {
        return false;
    }

    @Nullable
    default Player getNativeSkipPlayer() {
        return null;
    }

    void startPlayback(Result result, boolean useParse, long startPositionMs, MediaMetadata metadata);

    boolean preloadPlayback(Result result, long startPositionMs, MediaMetadata metadata, VodPlayRequest request);

    default boolean updatePreloadedStartPosition(VodPlayRequest request, long positionMs) {
        return false;
    }

    default boolean seekToPreloaded(VodPlayRequest request) {
        return false;
    }

    void clearPreload();

    void loadDanmaku(Result result, History history, Episode episode);

    void renderDetail(Vod item, History history);

    void renderVodUpdate(Vod item);

    void renderEmptyDetail();

    void renderFallbackName(String name);

    void renderFlags(List<Flag> items);

    void renderEpisodes(List<Episode> items);

    void renderFlagSelection(Flag item);

    void renderEpisodeSelection(Episode item);

    void renderReverseEpisodes(List<Episode> items, boolean scroll);

    void renderQuality(Result result, boolean visible);

    void renderQualityVisible(boolean visible);

    void renderSources(List<Vod> items);

    void renderHistory(History history);

    void renderUseParse(boolean useParse);

    void renderArtwork(String url);

    void renderDescription(String desc);

    void renderPlaybackMetadata(MediaMetadata metadata);

    void onDetailFallbackScheduled();

    void onDetailFallbackCancelled();

    void showDetailMessage(String msg);

    void showSwitchLine(Flag flag);

    void showSwitchSource(Vod item);

    void showNoNext(boolean reversed);

    void showNoPrev(boolean reversed);

    void finishVod();
}
