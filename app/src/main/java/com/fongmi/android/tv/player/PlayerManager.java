package com.fongmi.android.tv.player;

import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import com.fongmi.android.tv.player.PlaybackPreparationTimeout;
import com.fongmi.android.tv.player.PlaybackSpeedOverride;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import com.fongmi.android.tv.player.SeekPosition;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.Clock;
import com.fongmi.android.tv.player.track.TrackSelectionRestorer;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.impl.ParseCallback;
import com.fongmi.android.tv.player.PlaybackSnapshot.SourceInfo;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.engine.PlayerEngineFactory;
import com.fongmi.android.tv.player.exo.ExoPlayerEngine;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.parse.ParseJob;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.SpeedSetting;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.common.net.HttpHeaders;


import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PlayerManager implements ParseCallback {
    private final PlaybackPreparationTimeout startupTimeout = new PlaybackPreparationTimeout(Clock.DEFAULT);
    private final Callback callback;
    private final TimeshiftPlayback timeshift;
    private PlayerEngine engine;
    private ParseJob parseJob;
    private PlaySpec spec;
    @Nullable private volatile SourceInfo playbackSource;
    private Player player;
    @Nullable private Integer suppressedRepeatMode;
    private final PlaybackReporter playbackReporter = new PlaybackReporter(this::getPlayer);
    private volatile String playbackId;
    private long playbackAttempt;
    private final PlaybackSpeedOverride speedOverride = new PlaybackSpeedOverride();

    private long pendingStartPositionMs;
    private long startupTimeoutMs = Constant.TIMEOUT_PLAY;
    private Result browseResult;
    private boolean browsePreparing;
    private boolean browseItemReady;
    private boolean refreshAttempted;
    private boolean initTrack;
    private final TrackSelectionRestorer trackSelectionRestorer = new TrackSelectionRestorer();

    public PlayerManager(Callback callback) {
        this.callback = callback;
        this.pendingStartPositionMs = C.TIME_UNSET;
        this.engine = PlayerEngineFactory.create(listener);
        this.player = engine.getPlayer();
        this.timeshift = new TimeshiftPlayback(this);
    }

    public void release() {
        playbackReporter.clear();
        playbackSource = null;
        startupTimeout.cancel();
        trackSelectionRestorer.clear();
        timeshift.clear();
        stopParse();
        speedOverride.clear();
        if (player != null) player.removeListener(listener);
        if (engine != null) engine.release();
        engine = null;
        player = null;
    }

    @Nullable
    public ExoPlayer getExoPlayer() {
        return player instanceof ExoPlayer exo ? exo : null;
    }

    public Player getPlayer() {
        return player;
    }

    public TimeshiftPlayback getTimeshift() {
        return timeshift;
    }

    @Nullable
    public String getPlaybackId() {
        return playbackId;
    }

    public long getPlaybackAttempt() {
        return playbackAttempt;
    }

    private void beginPlaybackAttempt(boolean newMedia) {
        startupTimeout.cancel();
        if (newMedia || playbackId == null) resetPlaybackAttempt();
        playbackAttempt++;
        logPlaybackAttempt();
    }

    private void resetPlaybackAttempt() {
        playbackId = UUID.randomUUID().toString();
        playbackAttempt = 0;
    }

    private void logPlaybackAttempt() {
        if (!LogSession.get().isRunning()) return;
        String playerId = Integer.toHexString(System.identityHashCode(player));
        Log.i("TV-Playback", "player=" + playerId + " event=playbackAttempt playbackId=" + playbackId + " attempt=" + playbackAttempt);
    }

    public Tracks getCurrentTracks() {
        return player.getCurrentTracks();
    }

    public int getAudioChannelCount() {
        return engine == null ? Format.NO_VALUE : engine.getAudioChannelCount();
    }

    public MediaItem getCurrentMediaItem() {
        return player.getCurrentMediaItem();
    }

    public int getPlaybackState() {
        return player.getPlaybackState();
    }

    public boolean isPlaying() {
        return player.isPlaying();
    }

    public boolean isReleased() {
        return player == null;
    }

    @Nullable
    SourceInfo getPlaybackSource() {
        return playbackSource;
    }

    private void publishPlaybackSource() {
        playbackSource = spec == null ? null : SourceInfo.from(spec);
    }

    public String getUrl() {
        return spec != null ? spec.getUrl() : null;
    }

    @Nullable
    public String getYouTubeVideoId() {
        return spec == null ? null : spec.getYouTubeVideoId();
    }

    public boolean isSabrPlayback() {
        return spec != null && spec.getSabr() != null;
    }

    public String getKey() {
        return spec != null ? spec.getKey() : null;
    }

    public void updateKey(String oldKey, String newKey) {
        if (spec == null || !oldKey.equals(spec.getKey())) return;
        spec.setKey(newKey);
        playbackReporter.updateMediaId(newKey);
        if (playbackSource != null) publishPlaybackSource();
        MediaItem current = player.getCurrentMediaItem();
        if (current != null) player.replaceMediaItem(player.getCurrentMediaItemIndex(), current.buildUpon().setMediaId(newKey).build());
    }

    public MediaMetadata getMetadata() {
        return spec != null ? spec.getMetadata() : null;
    }

    public String getMediaTitle() {
        MediaMetadata metadata = getMetadata();
        return metadata == null ? "" : MediaItemFactory.getDisplayTitle(metadata);
    }

    public void setMetadata(@NonNull MediaMetadata metadata) {
        if (spec == null || metadata.equals(spec.getMetadata())) return;
        spec.setMetadata(metadata);
        if (playbackSource != null) publishPlaybackSource();
        if (TextUtils.isEmpty(spec.getUrl())) return;
        MediaItem current = player.getCurrentMediaItem();
        if (current != null) player.replaceMediaItem(player.getCurrentMediaItemIndex(), current.buildUpon().setMediaMetadata(metadata).build());
    }

    public Map<String, String> getHeaders() {
        return spec == null || spec.getHeaders() == null ? new HashMap<>() : spec.getHeaders();
    }

    public float getSpeed() {
        return player.getPlaybackParameters().speed;
    }

    public boolean isEmpty() {
        return spec == null || TextUtils.isEmpty(spec.getUrl());
    }

    public boolean hasPlaySpec() {
        return spec != null;
    }

    public boolean canPreloadNext() {
        return false;
    }

    public boolean isPortrait() {
        return getVideoHeight() > getVideoWidth();
    }

    public boolean isLive() {
        return player.getCurrentMediaItem() != null && (timeshift.isActive() || player.isCurrentMediaItemLive());
    }

    public boolean isVod() {
        return player.getCurrentMediaItem() != null && !isLive();
    }

    public boolean canSeek() {
        return timeshift.isActive() || !isLive() && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM);
    }

    public boolean haveTrack(int type) {
        return getCurrentTracks().containsType(type);
    }

    public boolean canSetOpening(long position, long duration) {
        return position > 0 && duration > 0 && position <= Constant.getOpEdLimit(duration);
    }

    public boolean canSetEnding(long position, long duration) {
        return position > 0 && duration > 0 && duration - position <= Constant.getOpEdLimit(duration);
    }

    public int getVideoWidth() {
        return player == null ? 0 : player.getVideoSize().width;
    }

    public int getVideoHeight() {
        return player == null ? 0 : player.getVideoSize().height;
    }

    public long getPosition() {
        return timeshift.isActive() ? timeshift.getPosition() : player.getCurrentPosition();
    }

    public String getSizeText() {
        return (getVideoWidth() == 0 && getVideoHeight() == 0) ? "" : getVideoWidth() + " x " + getVideoHeight();
    }

    public int getEngine() {
        return PlayerSetting.ENGINE_EXO;
    }

    public boolean canSetTunneling() {
        return player instanceof ExoPlayer;
    }

    public void setTunnelingEnabled(boolean enabled) {
        if (!canSetTunneling() || enabled == OutputSetting.isTunnelingEnabled()) return;
        ((ExoPlayerEngine) engine).setTunnelingEnabled(enabled);
        OutputSetting.putTunnel(enabled);
    }

    public String getPositionTime(long delta) {
        return Util.timeMs(Math.max(0, SeekPosition.offsetMs(getPosition(), getSeekDuration(), delta)));
    }

    public long getSeekDuration() {
        return timeshift.isActive() ? timeshift.getDuration() : player.getDuration();
    }

    public long getDuration() {
        return timeshift.isActive() ? timeshift.getDuration() : player.getDuration();
    }

    public void setEnding(long endingMs) {
        if (spec != null) spec.setEnding(endingMs);
    }

    public boolean isEndingManaged() {
        return false;
    }

    public String getDurationTime() {
        return Util.timeMs(Math.max(0, getDuration()));
    }

    public void setSub(Sub sub) {
        if (sub == null || sub.isEmpty() || spec == null || engine == null) return;
        spec.setSub(sub);
        startCurrent();
    }

    public float setSpeed(float speed) {
        if (!applySpeed(speed)) return getSpeed();
        speedOverride.clear();
        float applied = getSpeed();
        MediaItem item = player.getCurrentMediaItem();
        if (item != null && !isEmpty() && item.mediaId.equals(getKey()) && !isLive()) callback.onSpeedChanged(applied);
        return applied;
    }

    private boolean applySpeed(float speed) {
        if (!player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) return false;
        player.setPlaybackParameters(player.getPlaybackParameters().withSpeed(SpeedSetting.clamp(speed)));
        return true;
    }

    public boolean startSpeedPress(float speed) {
        return speedOverride.start(player, SpeedSetting.clamp(speed));
    }

    public void endSpeedPress() {
        speedOverride.restore(player);
    }

    public float toggleSpeed() {
        return setSpeed(getSpeed() == 1 ? SpeedSetting.getLongPress() : 1);
    }

    public boolean supportsSkipSilence() {
        return player instanceof ExoPlayer;
    }

    public boolean isSkipSilence() {
        return player instanceof ExoPlayer exo && exo.getSkipSilenceEnabled();
    }

    public void setSkipSilenceEnabled(boolean enabled) {
        if (player instanceof ExoPlayer exo) exo.setSkipSilenceEnabled(enabled);
    }

    public void setTrack(Track track) {
        TrackSelectionOverride selection = TrackUtil.findRestorationOverride(player.getCurrentTracks(), track);
        if (selection != null) setMediaTrack(track, selection);
    }

    private void setMediaTrack(Track track, TrackSelectionOverride selection) {
        Player source = player;
        PlaySpec current = spec;
        long attempt = playbackAttempt;
        if (!TrackUtil.setTrackSelection(source, selection)) return;
        if (source != player || current != spec || attempt != playbackAttempt) return;
        clearPendingTrackRestore(track.getType(), track.getRole());
        track.key(getKey()).save();
    }

    public void play() {
        player.play();
    }

    public void pause() {
        player.pause();
    }

    public void stop() {
        stopPlayback();
    }

    public void stopForEpisodeTransition() {
        playbackSource = null;
        stopPlayback();
        spec = null;
    }

    private void stopPlayback() {
        playbackReporter.clear();
        startupTimeout.cancel();
        timeshift.clear();
        endSpeedPress();
        engine.stop();
        stopParse();
    }

    public void clearMediaItems() {
        playbackReporter.clear();
        playbackSource = null;
        startupTimeout.cancel();
        timeshift.clear();
        endSpeedPress();
        stopParse();
        clearPreload();
        player.clearMediaItems();
        applySpeed(SpeedSetting.NORMAL);
    }

    public void prepareForReplacement() {
        prepareForReplacement(false);
    }

    public void prepareForReplacement(boolean retry) {
        playbackReporter.clear();
        timeshift.clear();
        endSpeedPress();
        if (retry) startupTimeout.cancel();
        else reset();
        clearPreload();
        stopParse();
    }

    public boolean isRepeatOne() {
        return (suppressedRepeatMode == null ? player.getRepeatMode() : suppressedRepeatMode) == Player.REPEAT_MODE_ONE;
    }

    public void setRepeatOne(boolean repeat) {
        setRepeatMode(repeat ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
    }

    public void setRepeatMode(@Player.RepeatMode int repeatMode) {
        if (suppressedRepeatMode != null) suppressedRepeatMode = repeatMode;
        else player.setRepeatMode(repeatMode);
    }

    public void setEpisodeRepeatSuppressed(boolean suppressed) {
        if (suppressed && suppressedRepeatMode == null) {
            suppressedRepeatMode = player.getRepeatMode();
            player.setRepeatMode(Player.REPEAT_MODE_OFF);
        } else if (!suppressed && suppressedRepeatMode != null) {
            int repeatMode = suppressedRepeatMode;
            suppressedRepeatMode = null;
            player.setRepeatMode(repeatMode);
        }
    }

    public void replay(long positionMs) {
        timeshift.seekTo(positionMs);
        player.play();
    }

    public void seekTo(long time) {
        timeshift.seekTo(time);
    }

    public void reset() {
        startupTimeout.cancel();
        refreshAttempted = false;
    }

    public void clear() {
        spec = null;
    }

    public boolean preload(PlaySpec spec, long startPositionMs, Object tag) {
        return false;
    }

    public boolean seekToPreloaded(Object tag) {
        return false;
    }

    public boolean updatePreloadedStartPosition(Object tag, long positionMs) {
        return false;
    }

    public void clearPreload() {
    }

    public void resetTrack() {
        trackSelectionRestorer.clear();
        TrackUtil.reset(player);
    }

    private void handleRefreshError(PlaybackException e) {
        if (!refreshAttempted) {
            refreshAttempted = true;
            if (callback.onRefresh()) return;
        }
        callback.onError(engine.getErrorMessage(e));
    }

    private void onPlayTimeout() {
        stop();
        callback.onError(ResUtil.getString(R.string.error_play_timeout));
    }

    private void watchPreparation(long timeoutMs) {
        if (timeoutMs > 0 && spec != null && spec.getSabr() != null) timeoutMs = Math.max(timeoutMs, SabrSource.TOKEN_MINT_TIMEOUT_MS + Constant.TIMEOUT_PLAY);
        startupTimeout.start(player, timeoutMs, this::onPlayTimeout);
    }

    public boolean browse(Result result, String key, MediaMetadata metadata, long startPositionMs) {
        reset();
        clear();
        stopParse();
        spec = PlaySpec.from(result, key, metadata);
        publishPlaybackSource();
        boolean needsParse = result.needParse() || result.isUseParse();
        if (needsParse) player.stop();
        browseItemReady = false;
        startMediaItem(Constant.TIMEOUT_PLAY, startPositionMs, true, false);
        if (!browseItemReady) return false;
        pendingStartPositionMs = startPositionMs;
        browseResult = needsParse || player.getPlaybackState() == Player.STATE_IDLE ? result : null;
        return true;
    }

    public void prepareBrowse() {
        if (browsePreparing) return;
        Result result = browseResult;
        browseResult = null;
        if (result != null && (result.needParse() || result.isUseParse())) {
            parse(spec.getKey(), result, result.isUseParse(), spec.getMetadata(), pendingStartPositionMs);
            browseResult = result;
            browsePreparing = true;
        } else if ((result == null || browseItemReady) && player.getPlaybackState() == Player.STATE_IDLE) {
            player.prepare();
            watchPreparation(startupTimeoutMs);
            callback.onPrepare();
        }
    }

    public void cancelBrowse() {
        if (browseResult == null && !browsePreparing) return;
        stop();
        clearMediaItems();
    }

    public void start(PlaySpec spec, long timeout) {
        start(spec, timeout, C.TIME_UNSET);
    }

    public void start(PlaySpec spec, long timeout, long startPositionMs) {
        stopParse();
        this.spec = spec;
        setMediaItem(timeout, startPositionMs, true);
    }

    public void parse(String key, Result result, boolean useParse, MediaMetadata metadata) {
        parse(key, result, useParse, metadata, C.TIME_UNSET);
    }

    public void parse(String key, Result result, boolean useParse, MediaMetadata metadata, long startPositionMs) {
        parse(PlaySpec.fromParse(result, key, metadata), result, useParse, startPositionMs);
    }

    public void parse(PlaySpec spec, Result result, boolean useParse, long startPositionMs) {
        stopParse();
        pendingStartPositionMs = startPositionMs;
        this.spec = spec;
        publishPlaybackSource();
        parseJob = ParseJob.create(this).start(result, useParse);
    }

    private void stopParse() {
        if (parseJob != null) parseJob.stop();
        parseJob = null;
        pendingStartPositionMs = C.TIME_UNSET;
        browseResult = null;
        browsePreparing = false;
    }

    private void setMediaItem(long timeout, long startPositionMs, boolean newMedia) {
        if (newMedia) playbackReporter.clear();
        publishPlaybackSource();
        if (spec == null || spec.getUrl() == null) return;
        startMediaItem(timeout, startPositionMs, newMedia, true);
    }

    private void startMediaItem(long timeout, long startPositionMs, boolean newMedia, boolean prepare) {
        if (!ConcatenatingUrl.isValid(spec.getUrl())) {
            browsePreparing = false;
            callback.onError(ResUtil.getString(R.string.error_play_url));
            return;
        }
        endSpeedPress();
        startupTimeoutMs = timeout;
        if (newMedia && refreshAttempted) spec.refresh();
        MediaItem current = player.getCurrentMediaItem();
        boolean newContent = newMedia && (current == null || !TextUtils.equals(current.mediaId, spec.getKey()));
        boolean playWhenReady = player.getPlayWhenReady();
        spec.checkUa();
        if (newMedia) timeshift.start(spec);
        prepareMediaStart(newMedia, newContent);
        if (newMedia) playbackReporter.bind(spec.getPlaybackReporter(), spec.getKey());
        loadMediaItem(startPositionMs, newMedia, prepare, playWhenReady);
        if (prepare) {
            watchPreparation(timeout);
            callback.onPrepare();
        }
    }

    private void prepareMediaStart(boolean newMedia, boolean newContent) {
        Float initialSpeed = spec.getInitialSpeed();
        if (newMedia && initialSpeed != null) applySpeed(initialSpeed);
        else if (newContent) applySpeed(SpeedSetting.NORMAL);
        beginPlaybackAttempt(newMedia);
        initTrack = false;
        trackSelectionRestorer.clear();
    }

    private void loadMediaItem(long startPositionMs, boolean newMedia, boolean prepare, boolean playWhenReady) {
        if (!prepare) {
            browseItemReady = engine.setMediaItem(spec, startPositionMs);
            player.setPlayWhenReady(playWhenReady);
        } else if (browsePreparing || !newMedia) {
            prepareMediaItem(startPositionMs, playWhenReady);
        } else {
            engine.start(spec, startPositionMs);
        }
    }

    private void prepareMediaItem(long startPositionMs, boolean playWhenReady) {
        if (engine.setMediaItem(spec, startPositionMs)) {
            player.setPlayWhenReady(playWhenReady);
            player.prepare();
        }
        browseResult = null;
        browsePreparing = false;
    }

    private void startCurrent() {
        long positionMs = getPosition();
        if (timeshift.isActive()) timeshift.seekTo(positionMs);
        else setMediaItem(Constant.TIMEOUT_PLAY, positionMs, false);
    }

    void applyTimeshift(Result source) {
        boolean playWhenReady = player.getPlayWhenReady();
        spec.applyTimeshiftSource(source);
        setMediaItem(Constant.TIMEOUT_PLAY, C.TIME_UNSET, false);
        player.setPlayWhenReady(playWhenReady);
    }

    void onTimeshiftChanged() {
        callback.onTimeshiftChanged();
    }

    void onTimeshiftError() {
        Notify.show(R.string.error_play_url);
    }

    @Override
    public void onParseSuccess(Map<String, String> headers, String url, String from) {
        if (TextUtils.isEmpty(url) || !ConcatenatingUrl.isValid(url)) {
            onParseError();
            return;
        }
        parseJob = null;
        if (!TextUtils.isEmpty(from)) Notify.show(ResUtil.getString(R.string.parse_from, from));
        if (headers != null) headers.remove(HttpHeaders.RANGE);
        if (spec != null) spec.setHeaders(headers);
        if (spec != null) spec.setUrl(url);
        long position = pendingStartPositionMs;
        pendingStartPositionMs = C.TIME_UNSET;
        setMediaItem(Constant.TIMEOUT_PLAY, position, true);
    }

    @Override
    public void onParseError() {
        parseJob = null;
        browsePreparing = false;
        if (browseResult == null) pendingStartPositionMs = C.TIME_UNSET;
        callback.onError(ResUtil.getString(R.string.error_play_parse));
    }

    public interface Callback {

        default void onSpeedChanged(float speed) {
        }

        default void onTimeshiftChanged() {
        }

        default void onPreloadTransition(Object tag, long oldPositionMs, long oldDurationMs) {
        }

        void onPrepare();

        void onTracksChanged();

        void onDecodeChanged();

        void onMediaOptionsChanged();

        void onError(String msg);

        boolean onRefresh();

        void onPlayerRebuild(Player newPlayer);




    }

    private void restoreTrackSelection() {
        List<Track> tracks = Track.find(getKey());
        trackSelectionRestorer.restore(player, tracks.stream().filter(track -> !track.isSecondary()).map(TrackUtil::toTrackRestoration).toList(), selection -> {});
    }

    private void clearPendingTrackRestore(int type, int role) {
        trackSelectionRestorer.cancel(type, role == Track.ROLE_SECONDARY);
    }

    private final Player.Listener listener = new Player.Listener() {

        @Override
        public void onEvents(@NonNull Player source, @NonNull Player.Events events) {
            if (source == player) playbackReporter.onEvents();
        }

        @Override
        public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition, @NonNull Player.PositionInfo newPosition, int reason) {
            playbackReporter.onPositionDiscontinuity(oldPosition, newPosition, reason);
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_READY) refreshAttempted = false;
        }

        @Override
        public void onTracksChanged(@NonNull Tracks tracks) {
            if (tracks.isEmpty()) return;
            boolean initialize = !initTrack;
            if (initialize) {
                initTrack = true;
                restoreTrackSelection();
            } else {
                trackSelectionRestorer.onTracksChanged(player, tracks, selection -> {});
            }
            if (initialize) callback.onTracksChanged();
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException e) {
            PlaybackLog.recordError(PlaybackLog.capture(PlayerManager.this), e);
            if (LogSession.get().isRunning()) Log.e("TV-Playback", "player=" + Integer.toHexString(System.identityHashCode(player)) + " event=playerError playbackId=" + playbackId + " attempt=" + playbackAttempt + " code=" + e.getErrorCodeName());
            if (spec == null) return;
            clearPreload();
            PlayerEngine.ErrorAction action = engine.handleError(e);
            if (action != PlayerEngine.ErrorAction.RECOVERED) startupTimeout.cancel();
            switch (action) {
                case REFRESH -> handleRefreshError(e);
                case RECOVERED -> { }
                case FATAL -> callback.onError(engine.getErrorMessage(e));
            }
        }
    };
}
