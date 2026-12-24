package com.fongmi.android.tv.playback.vod;

import androidx.media3.common.C;
import androidx.media3.common.PlaybackRegionObserver;
import androidx.media3.common.PlaybackRegionObserver.Region;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.Clock;
import androidx.media3.exoplayer.ExoPlayer;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.player.PlayerManager;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class VodSkipEditor implements Player.Listener {

    private static final long ENDING_LEAD_MS = 2_000;

    private final PlayerManager manager;
    private final Player player;
    private final String playbackId;
    private final long playbackAttempt;
    private final BooleanSupplier ownsPlayback;
    private final boolean opening;
    private final long originalPosition;
    private final long duration;
    private final boolean playWhenReady;
    private PlaybackRegionObserver<Boolean> previewStop;
    private long position;
    private long pendingPreview = C.TIME_UNSET;
    private long trimmedDuration = C.TIME_UNSET;
    private boolean previewPrepared;
    private boolean previewPaused;
    private boolean previewSeeked;
    private boolean pauseAtEnd;

    VodSkipEditor(PlayerManager manager, boolean opening, long position, long duration, BooleanSupplier ownsPlayback) {
        this.manager = manager;
        this.player = manager.getPlayer();
        this.playbackId = manager.getPlaybackId();
        this.playbackAttempt = manager.getPlaybackAttempt();
        this.ownsPlayback = ownsPlayback;
        this.opening = opening;
        this.originalPosition = position;
        this.duration = duration;
        this.position = position;
        this.playWhenReady = player.getPlayWhenReady();
    }

    void begin() {
        player.addListener(this);
        player.pause();
    }

    boolean isCurrent() {
        return isSameMedia() && ownsPlayback.getAsBoolean();
    }

    private boolean isSameMedia() {
        return player == manager.getPlayer() && Objects.equals(playbackId, manager.getPlaybackId()) && playbackAttempt == manager.getPlaybackAttempt();
    }

    public boolean isOpening() {
        return opening;
    }

    public long getPosition() {
        return previewStop != null && isCurrent() ? clampPosition(player.getCurrentPosition()) : position;
    }

    public boolean isPreviewing() {
        return (pendingPreview != C.TIME_UNSET || previewStop != null) && isCurrent();
    }

    long getOriginalPosition() {
        return originalPosition;
    }

    long getDuration() {
        return duration;
    }

    long getValue(long position) {
        return opening ? position : duration - position;
    }

    public void adjust(long delta) {
        if (!isCurrent()) return;
        long target = clampPosition(getPosition() + delta);
        if (previewStop != null) {
            player.seekTo(Math.min(target, duration - 1));
            return;
        }
        position = target;
        if (pendingPreview == C.TIME_UNSET) return;
        pendingPreview = getPreviewStart();
        startPreview();
    }

    private long clampPosition(long position) {
        long min = opening ? 1 : Math.max(1, duration - Constant.getOpEdLimit(duration));
        return Math.max(min, Math.min(getPreviewEnd(), position));
    }

    private long getPreviewEnd() {
        return opening ? Math.min(duration, Constant.getOpEdLimit(duration)) : duration;
    }

    public void preview() {
        if (!isCurrent()) return;
        if (isPreviewing()) {
            previewPaused = previewStop != null;
            stopPreview();
            return;
        }
        if (!previewPrepared) preparePreview();
        pendingPreview = getPreviewStart();
        startPreview();
    }

    private long getPreviewStart() {
        long end = getPreviewEnd();
        if (previewPaused && position < end) return position;
        long start = opening ? position : position - ENDING_LEAD_MS;
        return Math.max(0, Math.min(start, end - 1_000));
    }

    private void preparePreview() {
        long playableDuration = player.getDuration();
        if (playableDuration > 0 && playableDuration < duration && manager.isEndingManaged()) trimmedDuration = playableDuration;
        ExoPlayer exo = manager.getExoPlayer();
        if (exo != null) {
            pauseAtEnd = exo.getPauseAtEndOfMediaItems();
            exo.setPauseAtEndOfMediaItems(true);
        }
        previewPrepared = true;
        manager.setEndingPreview(true);
    }

    private void startPreview() {
        long start = pendingPreview;
        if (start == C.TIME_UNSET || !isCurrent() || player.getDuration() <= Math.max(start, trimmedDuration)) return;
        pendingPreview = C.TIME_UNSET;
        trimmedDuration = C.TIME_UNSET;
        previewPaused = false;
        previewSeeked = true;
        player.seekTo(start);
        if (!isCurrent()) return;
        previewStop = new PlaybackRegionObserver<>(player, Clock.DEFAULT, List.of(new Region<>(getPreviewEnd(), C.TIME_UNSET, true)), ignored -> onPreviewEnd());
        player.play();
    }

    private boolean onPreviewEnd() {
        stopPreview();
        return true;
    }

    private void stopPreview() {
        stopPreview(getPosition());
    }

    private void stopPreview(long position) {
        if (clearPreview() && isCurrent()) {
            this.position = position;
            player.pause();
        }
    }

    private boolean clearPreview() {
        pendingPreview = C.TIME_UNSET;
        if (previewStop == null) return false;
        previewStop.close();
        previewStop = null;
        return true;
    }

    @Override
    public void onTimelineChanged(Timeline timeline, int reason) {
        startPreview();
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        if (previewStop != null && state == Player.STATE_ENDED) stopPreview();
    }

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (previewStop != null && !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) stopPreview();
    }

    @Override
    public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
        if (previewStop != null && reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) stopPreview(clampPosition(oldPosition.positionMs));
    }

    void endPreview(long position, boolean savePosition) {
        clearPreview();
        player.removeListener(this);
        boolean restorePosition = savePosition || previewPrepared;
        if (isCurrent() && (previewSeeked || restorePosition && player.getCurrentPosition() != position)) {
            player.pause();
            player.seekTo(position);
        }
    }

    void restorePlayback() {
        if (previewPrepared) restorePreviewOptions();
        if (isCurrent()) player.setPlayWhenReady(playWhenReady);
    }

    private void restorePreviewOptions() {
        if (isSameMedia()) manager.setEndingPreview(false);
        ExoPlayer exo = manager.getExoPlayer();
        if (exo != null && player == manager.getPlayer()) exo.setPauseAtEndOfMediaItems(pauseAtEnd);
    }
}
