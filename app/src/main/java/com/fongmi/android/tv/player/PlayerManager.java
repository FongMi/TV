package com.fongmi.android.tv.player;

import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.DecoderMode;
import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.media3.common.DiscMenuController;
import androidx.media3.common.DiscMenuState;
import androidx.media3.common.Format;
import androidx.media3.common.MediaChapter;
import androidx.media3.common.MediaEdition;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackPreparationTimeout;
import androidx.media3.common.PlaybackSpeedOverride;
import androidx.media3.common.Player;
import androidx.media3.common.PlayerTransferState.PlaybackSnapshot;
import androidx.media3.common.SeekPosition;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelection.PrimaryResult;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.PlaybackRequestHeaders;
import androidx.media3.common.util.TrackSelectionMatcher;
import androidx.media3.common.util.TrackSelectionRestorer;
import androidx.media3.common.util.TrackSelectionUtil;
import androidx.media3.decoder.ffmpeg.FfmpegDolbyVisionP7FelRenderer;
import androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.iso.IsoDiscPreparation;
import androidx.media3.exoplayer.iso.IsoNavigationPlayerController;
import androidx.media3.exoplayer.source.MediaSource.SideloadedSubtitleSupport;
import androidx.media3.exoplayer.text.SideloadedSubtitleRequests;
import androidx.media3.exoplayer.text.SubtitleTrackInfo;
import androidx.media3.exoplayer.text.SubtitleTrackInfo.LiveOutput;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvPlayer.AudioPassthroughChange;
import androidx.media3.mpvplayer.MpvPlayer.VideoOutputOption;
import androidx.media3.transformer.AudioClipReader;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.danmaku.DanmakuConfig;
import androidx.media3.ui.libass.LibassPlayerViewController.SubtitleDragTarget;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.impl.ParseCallback;
import com.fongmi.android.tv.player.PlaybackSnapshot.SourceInfo;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.audio.AudioTranslationService.Route;
import com.fongmi.android.tv.player.effect.PlayerEffectManager;
import com.fongmi.android.tv.player.effect.audio.AudioEffectBands;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.engine.PlayerEngineFactory;
import com.fongmi.android.tv.player.exo.ExoCommand;
import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.fongmi.android.tv.player.exo.ExoPlayerEngine;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.mpv.MpvPlayerEngine;
import com.fongmi.android.tv.player.mpv.MpvScriptSession;
import com.fongmi.android.tv.player.mpv.MpvScripts;
import com.fongmi.android.tv.player.mpv.MpvUtil;
import com.fongmi.android.tv.player.parse.ParseJob;
import com.fongmi.android.tv.player.subtitle.LiveBitmapSubtitleOcr;
import com.fongmi.android.tv.player.subtitle.LiveSubtitleTranslation;
import com.fongmi.android.tv.player.subtitle.PrefetchedAudioSubtitleTranslation;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.OutputSetting.Anime4kMode;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.setting.SpeedSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.ui.custom.LiveSubtitleOverlay;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SubtitleOffsetUtil;
import com.fongmi.android.tv.utils.UrlUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.runtime.OcrRuntime;
import com.github.catvod.utils.RuntimeModule;
import com.google.common.net.HttpHeaders;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.gson.JsonObject;

import org.json.JSONException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public class PlayerManager implements ParseCallback {

    private final PlayerEffectManager effects;
    private final PlaybackPreparationTimeout startupTimeout = new PlaybackPreparationTimeout(Clock.DEFAULT);
    private final Callback callback;
    private final TimeshiftPlayback timeshift;
    private final SubtitleTranslation subtitleTranslation;
    private final LiveSubtitleTranslation liveSubtitleTranslation;
    private final PrefetchedAudioSubtitleTranslation prefetchedAudioTranslation;
    private final SideloadedSubtitleRequests<ManualSubtitleAddition> manualSubtitleAdditions = new SideloadedSubtitleRequests<>(this::isCurrentManualSubtitleAddition);
    private final SideloadedSubtitleRequests<PendingSubtitlePublication> pendingSubtitlePublications = new SideloadedSubtitleRequests<>(publication -> isCurrentTranslationMedia(publication.scope()));
    private long translatedSubtitleSelectionGeneration;
    @Nullable private AudioTranslationRun audioTranslationRun;
    @Nullable private AudioEpisodeTranslation audioEpisodeTranslation;
    private long audioSubtitleOffsetMs;
    private final LiveSubtitleOverlay liveSubtitleOverlay = new LiveSubtitleOverlay();
    @Nullable private LiveBitmapTranslation liveBitmapTranslation;
    private PreloadRequest preloadRequest;
    @Nullable private Integer suppressedRepeatMode;
    @Nullable private AudioLanguageChoice audioLanguageChoice;
    private PlayerEngine engine;
    private ParseJob parseJob;
    private PlaySpec spec;
    @Nullable private volatile SourceInfo playbackSource;
    private Player player;
    private final PlaybackReporter playbackReporter = new PlaybackReporter(this::getPlayer);
    private volatile String playbackId;
    private long playbackAttempt;
    private long subtitleSelectionRevision;
    @Nullable private PlaySpec translatedTrackSpec;
    @Nullable private Track originalPrimarySubtitle;
    @Nullable private Track originalSecondarySubtitle;
    private final PlaybackSpeedOverride speedOverride = new PlaybackSpeedOverride();
    private long danmakuTimeOffsetMs;

    private long pendingStartPositionMs;
    private long startupTimeoutMs = Constant.TIMEOUT_PLAY;
    private Result browseResult;
    private boolean browsePreparing;
    private boolean browseItemReady;
    private boolean danmakuEnabled;
    private boolean refreshAttempted;
    @Nullable private MediaItem mpvDrmFailedItem;
    private boolean initTrack;
    private final TrackSelectionRestorer trackSelectionRestorer = new TrackSelectionRestorer();

    public PlayerManager(Callback callback) {
        this(callback, new SubtitleTranslation(), new LiveSubtitleTranslation());
    }

    PlayerManager(Callback callback, SubtitleTranslation subtitleTranslation, LiveSubtitleTranslation liveSubtitleTranslation) {
        this(callback, subtitleTranslation, liveSubtitleTranslation, new PrefetchedAudioSubtitleTranslation());
    }

    PlayerManager(Callback callback, SubtitleTranslation subtitleTranslation, LiveSubtitleTranslation liveSubtitleTranslation,
                  PrefetchedAudioSubtitleTranslation prefetchedAudioTranslation) {
        this.callback = callback;
        this.subtitleTranslation = subtitleTranslation;
        this.liveSubtitleTranslation = liveSubtitleTranslation;
        this.prefetchedAudioTranslation = prefetchedAudioTranslation;
        this.pendingStartPositionMs = C.TIME_UNSET;
        this.engine = PlayerEngineFactory.create(listener);
        this.effects = new PlayerEffectManager(() -> engine);
        this.danmakuEnabled = DanmakuSetting.isShow();
        this.player = engine.getPlayer();
        this.timeshift = new TimeshiftPlayback(this);
    }

    public void release() {
        playbackReporter.clear();
        playbackSource = null;
        startupTimeout.cancel();
        advanceSubtitleSelectionRevision();
        cancelSubtitleTranslation();
        trackSelectionRestorer.clear();
        liveSubtitleOverlay.bind(null);
        timeshift.clear();
        stopParse();
        speedOverride.clear();
        if (player != null) player.removeListener(listener);
        if (engine != null) engine.release();
        subtitleTranslation.retainPublications(List.of());
        engine = null;
        player = null;
    }

    public Player getPlayer() {
        return player;
    }

    @Nullable
    public ExoPlayer getExoPlayer() {
        return engine instanceof ExoPlayerEngine exo ? exo.getExoPlayer() : null;
    }

    @Nullable
    public SubtitleDragTarget getSubtitleDragTarget(PlayerView view, float x, float y, float reach) {
        return engine instanceof ExoPlayerEngine exo ? exo.getSubtitleDragTarget(view, x, y, reach) : null;
    }

    @Nullable
    public Player getVideoSettingEventSource() {
        ExoPlayer exo = getExoPlayer();
        return exo == null ? player : exo;
    }

    @Nullable
    public FfmpegMotionInterpolationController getExoMotionController() {
        return engine instanceof ExoPlayerEngine exo ? exo.getMotionInterpolationController() : null;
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

    @Nullable
    public JsonObject getPlaybackLog() {
        return engine == null ? null : engine.getPlaybackLog();
    }

    private void beginPlaybackAttempt(boolean newMedia) {
        startupTimeout.cancel();
        cancelTextSubtitleTranslation();
        cancelAudioTranslationForSourceChange();
        if (newMedia || playbackId == null) resetPlaybackAttempt();
        playbackAttempt++;
        manualSubtitleAdditions.clear();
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

    @Nullable
    public DiscMenuController getDiscMenuController() {
        return engine != null ? engine.getDiscMenuController() : null;
    }

    public boolean runMpvScript(MpvScripts.Item item) {
        return engine instanceof MpvPlayerEngine mpv && mpv.runScript(item);
    }

    public ExoCommand.Result runExoCommand(MpvScripts.Item item, PlayerView playerView) {
        if (!(engine instanceof ExoPlayerEngine) || !item.enabled || !item.isCommand()) return ExoCommand.Result.UNAVAILABLE;
        return ExoCommand.execute(this, playerView, item.command);
    }

    public MpvScriptSession.Status getMpvScriptStatus(String id) {
        return engine instanceof MpvPlayerEngine mpv ? mpv.getScriptStatus(id) : null;
    }

    public List<String> getMpvScriptBindings() throws JSONException {
        return engine instanceof MpvPlayerEngine mpv ? mpv.getScriptBindings() : List.of();
    }

    public void reloadMpvScripts(boolean reloadStartupScripts, String reloadButtonId) {
        if (engine instanceof MpvPlayerEngine mpv) mpv.reloadScripts(reloadStartupScripts, reloadButtonId);
    }

    private void setPlayer(Player player) {
        startupTimeout.cancel();
        speedOverride.clear();
        trackSelectionRestorer.clear();
        initTrack = false;
        this.player = player;
        if (suppressedRepeatMode != null) player.setRepeatMode(Player.REPEAT_MODE_OFF);
        callback.onPlayerRebuild(player);
    }

    public Tracks getCurrentTracks() {
        return player.getCurrentTracks();
    }

    public int getAudioChannelCount() {
        return engine == null ? Format.NO_VALUE : engine.getAudioChannelCount();
    }

    public List<MediaChapter> getCurrentMediaChapters() {
        return player.getCurrentMediaChapters();
    }

    public List<MediaEdition> getCurrentMediaEditions() {
        return player.getCurrentMediaEditions();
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

    public List<Danmaku> getDanmakus() {
        return spec != null ? spec.getDanmakus() : List.of();
    }

    private void notifyDanmakuSourceChanged() {
        callback.onDanmakuSourceChanged(getSelectedDanmakuUri());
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
        return PreloadSetting.shouldPreloadNextEpisode() && engine != null && IsoNavigationPlayerController.canPreloadNext(player);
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

    public boolean haveEdition() {
        return !getCurrentMediaEditions().isEmpty();
    }

    public boolean haveChapter() {
        return !getCurrentMediaChapters().isEmpty();
    }

    public boolean haveDanmaku() {
        return spec != null && spec.getSelectedDanmaku() != null;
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

    @Nullable
    public DecoderMode getDecoderMode(@C.TrackType int trackType) {
        return engine == null ? null : engine.getDecoderMode(trackType);
    }

    public List<DecoderMode> getAvailableDecoderModes(@C.TrackType int trackType) {
        return engine == null ? List.of() : engine.getAvailableDecoderModes(trackType);
    }

    public void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
        DecoderMode previous = getDecoderMode(trackType);
        if (previous == null || !getAvailableDecoderModes(trackType).contains(mode)) return;
        boolean hasPreferredDecoder = !getPreferredDecoderName(trackType).isEmpty();
        if (previous == mode && !hasPreferredDecoder) return;
        int engineType = getEngine();
        PlaybackException error = player.getPlayerError();
        boolean retry = engine.canRetryAfterDecoderChange(error, trackType, mode);
        changeDecoder(retry ? error : null, () -> {
            engine.setDecoderMode(trackType, mode);
            PlayerSetting.putDecoderMode(engineType, trackType, mode);
        });
    }

    public List<String> getDecoderNames(@C.TrackType int trackType) {
        return engine == null ? List.of() : engine.getDecoderNames(trackType);
    }

    public String getPreferredDecoderName(@C.TrackType int trackType) {
        int engineType = getEngine();
        return engineType == PlayerSetting.ENGINE_MPV ? MpvUtil.getPreferredDecoderName(trackType) : PlayerSetting.getPreferredDecoderName(engineType, trackType);
    }

    public void setPreferredDecoderName(@C.TrackType int trackType, String name) {
        if (engine == null || name.equals(getPreferredDecoderName(trackType)) || !getDecoderNames(trackType).contains(name)) return;
        int engineType = getEngine();
        PlaybackException error = player.getPlayerError();
        changeDecoder(engine.canRetryAfterDecoderNameChange(error, trackType) ? error : null, () -> {
            engine.setPreferredDecoderName(trackType, name);
            PlayerSetting.putPreferredDecoderName(engineType, trackType, name);
        });
    }

    private void changeDecoder(@Nullable PlaybackException failure, Runnable change) {
        Player source = player;
        long attempt = playbackAttempt;
        change.run();
        if (source == player && attempt == playbackAttempt && canRetryPreparation(source, failure)) {
            source.prepare();
            if (source == player && attempt == playbackAttempt) watchPreparation(Constant.TIMEOUT_PLAY);
        }
        callback.onDecodeChanged();
    }

    private boolean canRetryPreparation(Player source, @Nullable PlaybackException failure) {
        return failure != null && source.getPlayerError() == failure && source.getPlaybackState() == Player.STATE_IDLE && source.isCommandAvailable(Player.COMMAND_PREPARE);
    }

    public boolean canSetAudioSetting() {
        return effects.canSetAudioSetting();
    }

    public AudioEffectBands getAudioSettingBands() {
        return effects.getAudioSettingBands();
    }

    public int getAudioSettingError() {
        return effects.getAudioSettingError();
    }

    @Nullable
    public Runnable observeAudioOutput(Runnable listener) {
        PlayerEngine current = engine;
        if (current == null) return null;
        current.setAudioOutputListener(listener);
        return () -> current.setAudioOutputListener(null);
    }

    public boolean canSetVideoSetting() {
        return effects.canSetVideoSetting();
    }

    public int getVideoSettingError() {
        return effects.getVideoSettingError();
    }

    public boolean supportsVideoSharpness() {
        return effects.supportsVideoSharpness();
    }

    public int getEngine() {
        return isMpvEngine() ? PlayerSetting.ENGINE_MPV : PlayerSetting.ENGINE_EXO;
    }

    public void setEngine(int targetEngine) {
        if (targetEngine == PlayerSetting.ENGINE_MPV && !MpvUtil.checkInstalled()) return;
        PlayerSetting.putEngine(targetEngine);
        if (isEmpty() || PlayerEngineFactory.matches(engine, spec)) return;
        if (getYouTubeVideoId() != null && callback.onRefresh()) return;
        restartCurrent();
    }

    public boolean isExoDeinterlacingEnabled() {
        return engine instanceof ExoPlayerEngine exo && exo.isDeinterlacingEnabled();
    }

    public boolean canSetExoDeinterlacing(@Nullable Player source) {
        if (isReleased() || isEmpty() || !(engine instanceof ExoPlayerEngine exo) || exo.getExoPlayer() != source) return false;
        return exo.canEnableDeinterlacing() && (exo.isDeinterlacingEnabled() || getPreferredDecoderName(C.TRACK_TYPE_VIDEO).isEmpty());
    }

    public void setExoDeinterlacing(@Nullable Player source, boolean enabled) {
        if (engine instanceof ExoPlayerEngine exo && canSetExoDeinterlacing(source)) exo.setDeinterlacingEnabled(enabled);
    }

    public void setVulkanEnabled(@Nullable Player source, boolean enabled) {
        if (isReleased() || source == null || source != getVideoSettingEventSource() || OutputSetting.isMpvVulkan() == enabled) return;
        OutputSetting.putMpvVulkan(enabled);
        if (isEmpty()) return;
        if (source instanceof ExoPlayer exo && switchFelOutput(exo, enabled)) return;
        restartCurrent();
    }

    private boolean switchFelOutput(ExoPlayer exo, boolean enabled) {
        FfmpegMotionInterpolationController motion = getExoMotionController();
        if (motion == null || motion.isUpdatePending() || motion.getTargetFps() != 0) return false;
        return FfmpegDolbyVisionP7FelRenderer.maybeSetVulkanEnabled(exo, enabled);
    }

    public ListenableFuture<Void> setMpvVideoOutput(@Nullable Player source, VideoOutputOption option, boolean enabled) {
        if (isReleased() || !(engine instanceof MpvPlayerEngine mpv) || mpv.getPlayer() != source) return Futures.immediateCancelledFuture();
        return mpv.setVideoOutput(option, enabled);
    }

    @Nullable
    public Boolean getPendingMpvVideoOutput(@Nullable Player source, VideoOutputOption option) {
        return engine instanceof MpvPlayerEngine mpv && mpv.getPlayer() == source ? mpv.getPendingVideoOutput(option) : null;
    }

    public ListenableFuture<Void> setMpvAnime4k(@Nullable Player source, Anime4kMode mode) {
        if (isReleased() || !(engine instanceof MpvPlayerEngine mpv) || mpv.getPlayer() != source) return Futures.immediateCancelledFuture();
        return mpv.setAnime4k(mode);
    }

    @Nullable
    public ListenableFuture<Void> getMpvAnime4kChange(@Nullable Player source) {
        return engine instanceof MpvPlayerEngine mpv && mpv.getPlayer() == source ? mpv.getAnime4kChange() : null;
    }

    public ListenableFuture<Void> setAudioPassThrough(@Nullable Player source, boolean enabled) {
        if (isReleased() || player != source) return Futures.immediateCancelledFuture();
        return Futures.transform(engine.setAudioPassThrough(enabled), result -> {
            if (player == source) OutputSetting.putAudioPassThrough(enabled);
            return null;
        }, MoreExecutors.directExecutor());
    }

    @Nullable
    public AudioPassthroughChange getAudioPassThroughChange(@Nullable Player source) {
        return source instanceof MpvPlayer mpv && player == source ? mpv.getPendingAudioPassthroughChange() : null;
    }

    public ListenableFuture<Void> setDolbyVisionOutputPolicy(@Nullable Player source, @DolbyVisionOutputPolicy.Mode int policy) {
        if (isReleased() || source != getVideoSettingEventSource()) return Futures.immediateCancelledFuture();
        return Futures.transform(engine.setDolbyVisionOutputPolicy(policy), reloaded -> {
            if (source == getVideoSettingEventSource()) onDolbyVisionOutputApplied(policy, reloaded);
            return null;
        }, MoreExecutors.directExecutor());
    }

    private void onDolbyVisionOutputApplied(@DolbyVisionOutputPolicy.Mode int policy, boolean reloaded) {
        OutputSetting.putDolbyVisionOutputPolicy(policy);
        if (!reloaded) return;
        initTrack = false;
        trackSelectionRestorer.clear();
        if (player.getPlaybackState() == Player.STATE_BUFFERING) watchPreparation(Constant.TIMEOUT_PLAY);
    }

    public boolean canSetTunneling() {
        return engine instanceof ExoPlayerEngine && OutputSetting.getRender() == OutputSetting.RENDER_SURFACE;
    }

    public void setTunnelingEnabled(boolean enabled) {
        if (!canSetTunneling() || enabled == OutputSetting.isTunnelingEnabled()) return;
        ExoPlayerEngine exo = (ExoPlayerEngine) engine;
        PlaybackException error = player.getPlayerError();
        changeDecoder(exo.canRetryAfterTunnelingChange(error, enabled) ? error : null, () -> {
            exo.setTunnelingEnabled(enabled);
            OutputSetting.putTunnel(enabled);
        });
    }

    public String getPositionTime(long delta) {
        return Util.timeMs(Math.max(0, SeekPosition.offsetMs(getPosition(), getSeekDuration(), delta)));
    }

    public long getSeekDuration() {
        return timeshift.isActive() ? timeshift.getDuration() : player.getDuration();
    }

    public long getDuration() {
        if (timeshift.isActive()) return timeshift.getDuration();
        long duration = getOriginalDurationMs();
        return duration == C.TIME_UNSET ? player.getDuration() : duration;
    }

    long getOriginalDurationMs() {
        return engine.getOriginalDurationMs();
    }

    public void setEnding(long endingMs) {
        if (spec != null) spec.setEnding(endingMs);
        if (preloadRequest != null) {
            preloadRequest.spec().setEnding(endingMs);
            engine.updatePreloadedEnding(endingMs);
        }
        if (engine != null) engine.setEnding(endingMs);
    }

    public boolean isEndingManaged() {
        return engine != null && engine.isEndingManaged();
    }

    public void setEndingPreview(boolean preview) {
        if (spec != null && engine != null) engine.setCurrentEnding(preview ? 0 : spec.getEnding());
    }

    public String getDurationTime() {
        return Util.timeMs(Math.max(0, getDuration()));
    }

    public void setSub(Sub sub) {
        if (sub == null || sub.isEmpty() || spec == null || engine == null) return;
        invalidateSubtitleTranslationSelection();
        engine.cancelPendingSubtitleSelection();
        PlaySpec current = spec;
        SideloadedSubtitleSupport support = engine.getSubtitleAdditionSupport(true);
        if (support == SideloadedSubtitleSupport.MEDIA_ITEM_CONFIGURATION) {
            current.setSub(sub);
            startCurrent();
        } else if (support != SideloadedSubtitleSupport.DYNAMIC_ADDITION || !addAndSelectSubtitle(current, sub)) {
            Notify.show(R.string.error_subtitle_add);
        }
    }

    private boolean addAndSelectSubtitle(PlaySpec current, Sub sub) {
        ManualSubtitleAddition addition = new ManualSubtitleAddition(current, sub, playbackAttempt, subtitleSelectionRevision);
        return manualSubtitleAdditions.add(MediaItemFactory.buildSubConfig(sub), true, addition, engine::addSubtitleTrack, this::completeManualSubtitleAddition);
    }

    private boolean isCurrentManualSubtitleAddition(ManualSubtitleAddition addition) {
        return spec == addition.spec() && playbackAttempt == addition.attempt() && subtitleSelectionRevision == addition.revision();
    }

    private void completeManualSubtitleAddition(MediaItem.SubtitleConfiguration unused, ManualSubtitleAddition addition, @Nullable TrackSelectionOverride selection, boolean current) {
        if (!current) return;
        if (selection != null) addition.spec().setSub(addition.sub());
        else Notify.show(R.string.error_subtitle_add);
    }

    public long getSubtitleSelectionRevision() {
        return subtitleSelectionRevision;
    }

    @Nullable
    public SubtitleTranslationScope getSubtitleTranslationScope() {
        if (spec == null || parseJob != null || engine == null || player.getPlaybackState() != Player.STATE_READY) return null;
        MediaItem item = player.getCurrentMediaItem();
        if (item == null || item.localConfiguration == null || !Objects.equals(item.mediaId, spec.getKey())) return null;
        boolean canAddTrack = canAddTranslatedSubtitle();
        SubtitleSelectionState selection = getSubtitleSelectionState();
        List<MediaItem.SubtitleConfiguration> sources = new ArrayList<>();
        if (canAddTrack) sources.addAll(MediaItemFactory.getOriginalSubtitleConfigs(spec.getSubs()).stream().filter(SubtitleTranslation::supports).distinct().toList());
        List<MediaItem.SubtitleConfiguration> translated = List.copyOf(spec.getTranslatedSubtitles());
        List<SubtitleTranslationTrack> tracks = new ArrayList<>(2);
        addSubtitleTranslationTrack(tracks, sources, translated, selection.primarySelection, false, canAddTrack);
        addSubtitleTranslationTrack(tracks, sources, translated, selection.activeSecondarySelection, true, canAddTrack);
        if (sources.isEmpty() && tracks.isEmpty() && translated.isEmpty()) return null;
        return new SubtitleTranslationScope(item, spec, player, playbackId, playbackAttempt, subtitleSelectionRevision, List.copyOf(sources), List.copyOf(tracks), translated);
    }

    private void addSubtitleTranslationTrack(List<SubtitleTranslationTrack> tracks, List<MediaItem.SubtitleConfiguration> sources, List<MediaItem.SubtitleConfiguration> translated, @Nullable TrackSelectionOverride selection, boolean secondary, boolean canAddTrack) {
        Format format = TrackSelectionMatcher.getFormat(selection);
        if (format == null) return;
        SubtitleTrackInfo info = engine.getSubtitleTrackInfo(selection);
        if (info == null) return;
        Uri sidecar = info.externalUri;
        if (sidecar != null && translated.stream().anyMatch(source -> source.uri.equals(sidecar))) return;
        if (canAddTrack && sidecar != null) addSelectedLocalSubtitle(sources, sidecar, format);
        SubtitleTranslation.EmbeddedSource embedded = canAddTrack && info.embeddedMimeType != null ? new SubtitleTranslation.EmbeddedSource(info.matroskaTrackNumber, info.embeddedMimeType) : null;
        boolean wholeSidecar = sidecar != null && sources.stream().anyMatch(source -> source.uri.equals(sidecar));
        if (embedded != null || info.liveOutput != LiveOutput.NONE || wholeSidecar) tracks.add(new SubtitleTranslationTrack(selection, secondary, sidecar, embedded, info.liveOutput));
    }

    private void addSelectedLocalSubtitle(List<MediaItem.SubtitleConfiguration> sources, Uri uri, Format format) {
        if (!"file".equals(uri.getScheme()) || format.sampleMimeType == null || sources.stream().anyMatch(source -> source.uri.equals(uri))) return;
        String label = TextUtils.isEmpty(format.label) ? uri.getLastPathSegment() : format.label;
        MediaItem.SubtitleConfiguration source = MediaItemFactory.buildSubConfig(Sub.from(label, uri.toString(), format.language, format.sampleMimeType));
        if (SubtitleTranslation.supports(source)) sources.add(source);
    }

    public void startSubtitleTranslation(SubtitleTranslationScope scope, MediaItem.SubtitleConfiguration source, String language, String label) {
        startSubtitleTranslation(scope, source, language, label, C.INDEX_UNSET);
    }

    private void startSubtitleTranslation(SubtitleTranslationScope scope, MediaItem.SubtitleConfiguration source, String language, String label, int role) {
        if (!isCurrentTranslationScope(scope) || !scope.sources().contains(source) || !canAddTranslatedSubtitle()) return;
        SubtitleTranslation.Source origin = new SubtitleTranslation.Source(source.uri, null);
        boolean started = subtitleTranslation.start(scope.item(), source, language, label, () -> isCurrentTranslationScope(scope), track -> publishTranslatedSubtitle(scope, origin, source, track, language, role));
        if (started) onWholeTrackTranslationStarted();
    }

    public void startEmbeddedSubtitleTranslation(SubtitleTranslationScope scope, SubtitleTranslationTrack track, @Nullable OcrRuntime.Model model, String language, String label) {
        startEmbeddedSubtitleTranslation(scope, track, model, language, label, C.INDEX_UNSET);
    }

    private void startEmbeddedSubtitleTranslation(SubtitleTranslationScope scope, SubtitleTranslationTrack track, @Nullable OcrRuntime.Model model, String language, String label, int role) {
        SubtitleTranslation.EmbeddedSource embedded = track.embedded();
        if (embedded == null || !scope.tracks().contains(track) || !isCurrentTranslationTrack(scope, track) || !canAddTranslatedSubtitle()) return;
        if (embedded.isBitmap() != (model != null)) return;
        Uri uri = scope.item().localConfiguration.uri;
        SubtitleTranslation.Source origin = new SubtitleTranslation.Source(uri, embedded);
        boolean started = subtitleTranslation.startEmbedded(uri, embedded, model, language, label, () -> isCurrentTranslationTrack(scope, track), translated -> publishTranslatedSubtitle(scope, origin, null, translated, language, role));
        if (started) onWholeTrackTranslationStarted();
    }

    private void onWholeTrackTranslationStarted() {
        translatedSubtitleSelectionGeneration++;
        stopAudioSubtitleTranslation();
        liveSubtitleTranslation.cancel();
    }

    @Nullable
    public SubtitleTranslation.Progress getSubtitleTranslationProgress() {
        return subtitleTranslation.getProgress();
    }

    @Nullable
    public Service getActiveSubtitleTranslationService() {
        Service service = subtitleTranslation.getService();
        return service == null ? liveSubtitleTranslation.getService() : service;
    }

    public void cancelSubtitleTranslation() {
        cancelTextSubtitleTranslation();
        stopAudioSubtitleTranslation();
    }

    public boolean hasActiveTextSubtitleTranslation() {
        return getSubtitleTranslationProgress() != null || isLiveSubtitleTranslationRunning() || isTranslatedTrackSelected();
    }

    public void stopTextSubtitleTranslation() {
        cancelTextSubtitleTranslation();
        restoreSelectedTranslatedTracks();
    }

    private void restoreSelectedTranslatedTracks() {
        SubtitleSelectionState selection = getSubtitleSelectionState();
        if (isTranslatedSelection(selection.activeSecondarySelection)) restoreOriginalSubtitle(selection.activeSecondarySelection, Track.ROLE_SECONDARY);
        if (isTranslatedSelection(selection.primarySelection)) restoreOriginalSubtitle(selection.primarySelection, Track.ROLE_PRIMARY);
    }

    public boolean isTranslatedTrackSelected() {
        SubtitleSelectionState selection = getSubtitleSelectionState();
        return isTranslatedSelection(selection.primarySelection) || isTranslatedSelection(selection.activeSecondarySelection);
    }

    private boolean isTranslatedSelection(@Nullable TrackSelectionOverride selection) {
        if (spec == null || engine == null || spec.getTranslatedSubtitles().isEmpty()) return false;
        Format format = TrackSelectionMatcher.getFormat(selection);
        if (format == null) return false;
        if (SubtitleTranslation.isTranslated(format.id)) return true;
        Uri uri = engine.getExternalSubtitleUri(selection);
        return uri != null && spec.getTranslatedSubtitles().stream().anyMatch(subtitle -> subtitle.uri.equals(uri));
    }

    private void rememberOriginalSubtitles() {
        if (spec == null || player == null) return;
        if (translatedTrackSpec != spec) {
            translatedTrackSpec = spec;
            originalPrimarySubtitle = null;
            originalSecondarySubtitle = null;
        }
        SubtitleSelectionState selection = getSubtitleSelectionState();
        TrackSelectionOverride primary = selection.primarySelection;
        TrackSelectionOverride secondary = selection.activeSecondarySelection;
        if (!isTranslatedSelection(primary)) originalPrimarySubtitle = primary == null ? null : TrackUtil.fromSelection(player.getCurrentTracks(), primary, Track.ROLE_PRIMARY);
        if (!isTranslatedSelection(secondary)) originalSecondarySubtitle = secondary == null ? null : TrackUtil.fromSelection(player.getCurrentTracks(), secondary, Track.ROLE_SECONDARY);
    }

    private void restoreOriginalSubtitle(TrackSelectionOverride translated, int role) {
        Track original = translatedTrackSpec != spec ? null : role == Track.ROLE_PRIMARY ? originalPrimarySubtitle : originalSecondarySubtitle;
        if (original != null && TrackUtil.findSelection(player, original) != null) {
            setTrack(original);
        } else {
            Track active = TrackUtil.fromSelection(player.getCurrentTracks(), translated, role);
            if (active != null) setTrack(active.toggle());
        }
    }

    private void cancelTextSubtitleTranslation() {
        translatedSubtitleSelectionGeneration++;
        subtitleTranslation.cancel();
        liveSubtitleTranslation.cancel();
    }

    public boolean hasAudioSubtitleSource() {
        return getAudioTranslationSource() != null;
    }

    public int getAudioSubtitleTranslationError() {
        return engine != null && hasAudioSubtitleSource() ? engine.getAudioSubtitleTranslationError() : R.string.audio_translation_pcm;
    }

    public String getAudioTranslationTrackLanguage(AudioTranslationService service) {
        return player == null ? "" : service.trackLanguage(AudioTranslationService.selectedAudioLanguage(player.getCurrentTracks()));
    }

    public String getRememberedAudioTranslationLanguage(AudioTranslationService service) {
        if (audioLanguageChoice == null || player == null || !audioLanguageChoice.playbackId().equals(playbackId) || audioLanguageChoice.service() != service) return "";
        return audioLanguageChoice.track().equals(TrackSelectionUtil.getFirstSelectedTrack(player.getCurrentTracks(), C.TRACK_TYPE_AUDIO)) ? audioLanguageChoice.language() : "";
    }

    private record AudioLanguageChoice(String playbackId, TrackSelectionOverride track, AudioTranslationService service, String language) {
    }

    public boolean isAudioSubtitleTranslationEnabled() {
        return audioTranslationRun != null;
    }

    @Nullable
    public AudioTranslationService getActiveAudioTranslationService() {
        AudioTranslationRun run = audioTranslationRun;
        if (run == null) return null;
        Route route = run.routes.get(run.routeIndex);
        Integer active = route.prefetch() ? prefetchedAudioTranslation.activeRouteIndex() : null;
        return active == null ? route.service() : run.routes.get(active).service();
    }

    @Nullable
    public String getAudioTranslationTargetLanguage() {
        return audioTranslationRun == null ? null : audioTranslationRun.language;
    }

    public boolean setAudioTranslationTargetLanguage(String language) {
        AudioTranslationRun run = audioTranslationRun;
        if (run == null || !AudioTranslationService.TARGET_LANGUAGES.contains(language)) return false;
        if (run.language.equals(language)) return true;
        AudioTranslationSource source = getAudioTranslationSource();
        if (source == null) return false;
        List<Route> routes = run.routes.subList(run.routeIndex, run.routes.size());
        if (!run.initialSource.equals(source)) routes = routes.stream().map(source::resolveRoute).toList();
        return startAudioTranslation(source, routes, language);
    }

    public long getAudioSubtitleOffsetMs() {
        return audioSubtitleOffsetMs;
    }

    public void setAudioSubtitleOffsetMs(long offsetMs) {
        long limit = SubtitleOffsetUtil.MAX_AUDIO_TRANSLATION_OFFSET_MS;
        long offset = Math.max(-limit, Math.min(limit, offsetMs));
        if (audioSubtitleOffsetMs == offset) return;
        audioSubtitleOffsetMs = offset;
        prefetchedAudioTranslation.setSubtitleOffsetMs(audioSubtitleOffsetMs);
        AudioSubtitleTranslation realtime = getAudioSubtitleTranslation();
        if (realtime != null) realtime.setSubtitleOffsetMs(audioSubtitleOffsetMs);
    }

    private boolean isRealtimeAudioTranslationRunning() {
        AudioSubtitleTranslation translation = getAudioSubtitleTranslation();
        return translation != null && translation.isEnabled();
    }

    public boolean canPrefetchAudioTranslation() {
        return getPrefetchAudioTrack(player) != null;
    }

    @Nullable
    private TrackSelectionOverride getPrefetchAudioTrack(@Nullable Player source) {
        if (source == null || spec == null || (source == player && timeshift.isActive())) return null;
        MediaItem item = source.getCurrentMediaItem();
        if (item == null || MediaItemFactory.hasCustomProxyConfiguration(item)) return null;
        return AudioClipReader.getPlaybackAudioTrack(source, item, UrlUtil::resolveProxy);
    }

    @Nullable
    public AudioTranslationService getPreferredAudioTranslationService() {
        if (!hasAudioSubtitleSource()) return null;
        List<AudioTranslationService> services = getAudioTranslationServices(canPrefetchAudioTranslation(), getAudioSubtitleTranslationError() == 0);
        return services.isEmpty() ? null : services.get(0);
    }

    public boolean isOpenAiPrefetchMissingSilero() {
        return canPrefetchAudioTranslation() && !prefetchedAudioTranslation.isSpeechDetectorAvailable() && AudioTranslationSetting.getOption(AudioTranslationService.OPENAI).isReady();
    }

    private List<AudioTranslationService> getAudioTranslationServices(boolean canPrefetch, boolean canRealtime) {
        List<AudioTranslationService> services = AudioTranslationSetting.getReadyServices(canPrefetch, canRealtime);
        if (!canPrefetch || prefetchedAudioTranslation.isSpeechDetectorAvailable()) return services;
        return services.stream().filter(service -> service != AudioTranslationService.OPENAI).toList();
    }

    public List<Route> getAudioTranslationRoutes(AudioTranslationService first, String sourceLanguage, String targetLanguage) {
        if (!hasAudioSubtitleSource()) return List.of();
        boolean canPrefetch = canPrefetchAudioTranslation();
        boolean canRealtime = getAudioSubtitleTranslationError() == 0;
        List<AudioTranslationService> services = getAudioTranslationServices(canPrefetch, canRealtime);
        if (services.isEmpty() || services.get(0) != first) return List.of();
        return Route.forPlayback(services, canPrefetch, canRealtime, sourceLanguage, AudioTranslationService.selectedAudioLanguage(player.getCurrentTracks()), targetLanguage);
    }

    public boolean startAudioTranslation(List<Route> routes, String language) {
        if (routes.isEmpty() || (!routes.get(0).prefetch() && !AudioTranslationService.TARGET_LANGUAGES.contains(language))) return false;
        AudioTranslationSource source = getAudioTranslationSource();
        if (source == null || !startAudioTranslation(source, routes, language)) return false;
        audioEpisodeTranslation = null;
        AudioTranslationRun run = Objects.requireNonNull(audioTranslationRun);
        rememberAudioSourceLanguage(run.routes.get(run.routeIndex), source.track());
        if (prefetchedAudioTranslation.isSpeechModuleMissing() && !isOpenAiPrefetchMissingSilero()) Notify.show(Notify.getMissingModuleMessage(RuntimeModule.SILERO));
        return true;
    }

    private void rememberAudioSourceLanguage(Route route, TrackSelectionOverride track) {
        if (route.prefetch() || route.service().sourceLanguages().isEmpty() || playbackId == null) return;
        audioLanguageChoice = new AudioLanguageChoice(playbackId, track, route.service(), route.sourceLanguage());
    }

    private boolean startAudioTranslation(AudioTranslationSource source, List<Route> routes, String language) {
        AudioTranslationRun previous = audioTranslationRun;
        AudioTranslationRun run = new AudioTranslationRun(source, List.copyOf(routes), language);
        audioTranslationRun = run;
        boolean started = startNextAudioRoute(run, source, 0);
        if (!started) audioTranslationRun = prefetchedAudioTranslation.isRunning() || isRealtimeAudioTranslationRunning() ? previous : null;
        else if (previous == null) onAudioSubtitleTranslationStarted();
        updateSubtitleOutputVisibility();
        return started;
    }

    private void onAudioSubtitleTranslationStarted() {
        cancelTextSubtitleTranslation();
        restoreSelectedTranslatedTracks();
    }

    private boolean startNextAudioRoute(AudioTranslationRun run, AudioTranslationSource source, int start) {
        for (int index = start; index < run.routes.size(); index++) if (startAudioRoute(run, source, index)) return true;
        return false;
    }

    private boolean startAudioRoute(AudioTranslationRun run, AudioTranslationSource source, int index) {
        Route route = run.routes.get(index);
        if (!route.prefetch() && !AudioTranslationService.TARGET_LANGUAGES.contains(run.language)) return false;
        if (!run.initialSource.equals(source)) route = source.resolveRoute(route);
        AudioTranslationService.Selection selection = AudioTranslationSetting.select(route.service(), route.sourceLanguage());
        if (selection == null) return false;
        run.routeIndex = index;
        AudioSubtitleTranslation.FailureListener failed = (error, tryNext) -> scheduleAudioTranslationFailure(run, index, tryNext ? index + 1 : C.INDEX_UNSET, error);
        if (route.prefetch()) return startPrefetchedAudioTranslation(run, source, index, selection);
        return startRealtimeAudioTranslation(selection.withTargetLanguage(run.language), failed);
    }

    private boolean startPrefetchedAudioTranslation(AudioTranslationRun run, AudioTranslationSource source, int index, AudioTranslationService.Selection selection) {
        if (!selection.service().supportsPrefetch() || !source.track().equals(getPrefetchAudioTrack(source.player()))) return false;
        var config = AudioTranslationSetting.prefetchConfig(selection);
        if (config.validate() != null) return false;
        PlaySpec sourceSpec = spec;
        MediaItem item = source.item();
        TrackSelectionOverride track = source.track();
        DataSource.Factory dataSource = ExoMediaSourceFactory.createDataSourceFactoryForMediaItem(item);
        BooleanSupplier current = () -> spec == sourceSpec && source.equals(getAudioTranslationSource());
        var routes = new ArrayList<PrefetchedAudioSubtitleTranslation.Route>();
        routes.add(new PrefetchedAudioSubtitleTranslation.Route(index, config, selection.sourceLanguage()));
        collectPrefetchedRoutes(run, source, index + 1, routes);
        Runnable stopped = () -> onPrefetchedAudioTranslationStopped(run, index);
        BiConsumer<Integer, Integer> failed = (last, error) -> scheduleAudioTranslationFailure(run, index, last == C.INDEX_UNSET ? C.INDEX_UNSET : last + 1, error);
        if (!prefetchedAudioTranslation.start(source.player(), item, dataSource, track, routes, run.language, current, liveSubtitleOverlay::show, stopped, failed)) return false;
        AudioSubtitleTranslation realtime = getAudioSubtitleTranslation();
        if (realtime != null) realtime.stop();
        return true;
    }

    private void collectPrefetchedRoutes(AudioTranslationRun run, AudioTranslationSource source, int start, List<PrefetchedAudioSubtitleTranslation.Route> routes) {
        for (int index = start; index < run.routes.size(); index++) {
            Route route = run.routes.get(index);
            if (!route.prefetch()) return;
            if (!run.initialSource.equals(source)) route = source.resolveRoute(route);
            var selection = AudioTranslationSetting.select(route.service(), route.sourceLanguage());
            if (selection == null || !selection.service().supportsPrefetch()) continue;
            var config = AudioTranslationSetting.prefetchConfig(selection);
            if (config.validate() == null) routes.add(new PrefetchedAudioSubtitleTranslation.Route(index, config, selection.sourceLanguage()));
        }
    }

    private boolean startRealtimeAudioTranslation(AudioTranslationService.Selection selection, AudioSubtitleTranslation.FailureListener failed) {
        if (!selection.service().supportsRealtime() || getAudioSubtitleTranslationError() != 0) return false;
        List<String> languages = selection.service().sourceLanguages();
        if (!languages.isEmpty() && !languages.contains(selection.sourceLanguage())) return false;
        AudioSubtitleTranslation translation = getAudioSubtitleTranslation();
        if (translation == null) return false;
        translation.setSubtitleOffsetMs(audioSubtitleOffsetMs);
        translation.start(selection, liveSubtitleOverlay::show, failed);
        if (!translation.isEnabled()) return false;
        prefetchedAudioTranslation.cancel();
        return true;
    }

    private void scheduleAudioTranslationFailure(AudioTranslationRun run, int index, int nextIndex, int error) {
        AudioTranslationSource source = getAudioTranslationSource();
        App.post(() -> onAudioSubtitleTranslationFailed(run, source, index, nextIndex, error));
    }

    private void onPrefetchedAudioTranslationStopped(AudioTranslationRun run, int index) {
        if (isCurrentAudioRoute(run, index)) finishAudioTranslation();
    }

    private void onAudioSubtitleTranslationFailed(AudioTranslationRun run, @Nullable AudioTranslationSource source, int index, int nextIndex, int error) {
        if (!isCurrentAudioRoute(run, index)) return;
        boolean currentSource = Objects.equals(source, getAudioTranslationSource());
        if (nextIndex != C.INDEX_UNSET && currentSource && source != null && source.player() == run.initialSource.player() && startNextAudioRoute(run, source, nextIndex)) return;
        finishAudioTranslation();
        if (currentSource) Notify.show(error);
    }

    private boolean isCurrentAudioRoute(AudioTranslationRun run, int index) {
        return audioTranslationRun == run && run.routeIndex == index;
    }

    @Nullable
    private AudioTranslationSource getAudioTranslationSource() {
        if (player == null || player.getPlaybackState() == Player.STATE_IDLE || player.getPlaybackState() == Player.STATE_ENDED) return null;
        MediaItem item = player.getCurrentMediaItem();
        TrackSelectionOverride track = TrackSelectionUtil.getFirstSelectedTrack(player.getCurrentTracks(), C.TRACK_TYPE_AUDIO);
        return item == null || track == null ? null : new AudioTranslationSource(player, playbackAttempt, item, track);
    }

    private record AudioTranslationSource(Player player, long attempt, MediaItem item, TrackSelectionOverride track) {

        private Route resolveRoute(Route route) {
            String language = track.mediaTrackGroup.getFormat(track.trackIndices.get(0)).language;
            return Route.resolve(route.service(), route.prefetch(), language);
        }

        private boolean isTrackChangeOf(AudioTranslationSource previous) {
            return player == previous.player && attempt == previous.attempt && item.equals(previous.item) && !track.equals(previous.track);
        }
    }

    private static final class AudioTranslationRun {

        private final AudioTranslationSource initialSource;
        private final List<Route> routes;
        private final String language;
        private int routeIndex;

        private AudioTranslationRun(AudioTranslationSource initialSource, List<Route> routes, String language) {
            this.initialSource = initialSource;
            this.routes = routes;
            this.language = language;
        }
    }

    private record AudioEpisodeTranslation(PlaySpec spec, MediaItem item, List<Route> routes, String language) {}

    private void rememberAudioTranslationForEpisode() {
        AudioTranslationRun run = audioTranslationRun;
        if (spec == null || run == null || !run.routes.get(run.routeIndex).prefetch()) return;
        audioEpisodeTranslation = new AudioEpisodeTranslation(spec, run.initialSource.item(), run.routes, run.language);
    }

    private void resumeAudioTranslationForEpisode() {
        AudioEpisodeTranslation episode = audioEpisodeTranslation;
        if (episode == null || spec == null || spec == episode.spec()) return;
        if (!TextUtils.equals(spec.getKey(), episode.spec().getKey())) {
            audioEpisodeTranslation = null;
            return;
        }
        if (player.getPlaybackState() != Player.STATE_READY) return;
        AudioTranslationSource source = getAudioTranslationSource();
        if (source == null || source.item() == episode.item()) return;
        audioEpisodeTranslation = null;
        List<Route> routes = episode.routes().stream().map(source::resolveRoute).toList();
        if (!startAudioTranslation(source, routes, episode.language())) Notify.show(R.string.content_translation_failed);
    }

    @Nullable
    private AudioSubtitleTranslation getAudioSubtitleTranslation() {
        return engine == null ? null : engine.getAudioSubtitleTranslation();
    }

    public void stopAudioSubtitleTranslation() {
        boolean active = isAudioSubtitleTranslationEnabled();
        audioEpisodeTranslation = null;
        audioTranslationRun = null;
        prefetchedAudioTranslation.cancel();
        AudioSubtitleTranslation translation = getAudioSubtitleTranslation();
        if (translation != null) translation.stop();
        if (active) updateSubtitleOutputVisibility();
    }

    private void onAudioTranslationTrackChanged() {
        AudioTranslationRun run = audioTranslationRun;
        if (run == null || !run.routes.get(run.routeIndex).prefetch()) return;
        AudioTranslationSource source = getAudioTranslationSource();
        if (source == null || !source.isTrackChangeOf(run.initialSource)) return;
        List<Route> routes = run.routes.subList(run.routeIndex, run.routes.size()).stream().map(source::resolveRoute).toList();
        if (!startAudioTranslation(source, routes, run.language)) stopAudioSubtitleTranslation();
    }

    private void cancelAudioTranslationForSourceChange() {
        prefetchedAudioTranslation.cancel();
        prefetchedAudioTranslation.resetCueIndex();
        if (!isRealtimeAudioTranslationRunning()) finishAudioTranslation();
    }

    private void finishAudioTranslation() {
        if (!isAudioSubtitleTranslationEnabled()) return;
        audioTranslationRun = null;
        updateSubtitleOutputVisibility();
    }

    public boolean isLiveSubtitleTranslationRunning() {
        return liveSubtitleTranslation.isRunning();
    }

    @Nullable
    public String getLiveSubtitleTranslationLanguage() {
        return liveSubtitleTranslation.getLanguage();
    }

    public boolean setLiveSubtitleTranslationLanguage(String language) {
        return liveSubtitleTranslation.setLanguage(language);
    }

    public boolean startLiveSubtitleTranslation(SubtitleTranslationScope scope, SubtitleTranslationTrack track, String language) {
        if (!track.live() || track.isLiveBitmap() || !scope.tracks().contains(track) || !isCurrentLiveTranslationTrack(scope, track)) return false;
        LiveTextTranslation source = new LiveTextTranslation(track.selection());
        return liveSubtitleTranslation.start(language, () -> isCurrentLiveTranslationTrack(scope, track), source::getText, source::remainingCueMs, source::currentDialogue, liveSubtitleOverlay::show, source::start, source::stop);
    }

    public boolean startLiveBitmapSubtitleTranslation(SubtitleTranslationScope scope, SubtitleTranslationTrack track, OcrRuntime.Model model, String language) {
        if (!track.isLiveBitmap() || !scope.tracks().contains(track) || !isCurrentLiveTranslationTrack(scope, track)) return false;
        LiveBitmapTranslation source = new LiveBitmapTranslation(track, model);
        boolean started = liveSubtitleTranslation.start(language, () -> isCurrentTranslationTrack(scope, track), source::getText, source::show, source::start, source::stop);
        if (!started) source.ocr.close();
        return started;
    }

    private boolean isCurrentLiveTranslationTrack(SubtitleTranslationScope scope, SubtitleTranslationTrack track) {
        return isCurrentTranslationTrack(scope, track) && engine.getSubtitleLiveOutput(track.selection()) == track.liveOutput();
    }

    private void replaceWithLiveSubtitleTranslation() {
        translatedSubtitleSelectionGeneration++;
        stopAudioSubtitleTranslation();
        subtitleTranslation.cancel();
        updateSubtitleOutputVisibility();
    }

    private void updateSubtitleOutputVisibility() {
        if (engine == null) return;
        if (isAudioSubtitleTranslationEnabled() || (isLiveSubtitleTranslationRunning() && liveBitmapTranslation == null)) {
            engine.setSubtitleOutputVisibility(false, false);
            return;
        }
        if (liveBitmapTranslation != null && isLiveSubtitleTranslationRunning()) {
            boolean showOriginal = !liveSubtitleOverlay.hasText();
            boolean secondary = liveBitmapTranslation.track.secondary();
            engine.setSubtitleOutputVisibility(showOriginal || secondary, showOriginal || !secondary);
            return;
        }
        SubtitleSelectionState selection = getSubtitleSelectionState();
        boolean primaryTranslated = isTranslatedSelection(selection.primarySelection);
        boolean secondaryTranslated = isTranslatedSelection(selection.activeSecondarySelection);
        boolean showingOriginal = !primaryTranslated && !secondaryTranslated;
        engine.setSubtitleOutputVisibility(showingOriginal || primaryTranslated, showingOriginal || secondaryTranslated);
    }

    private boolean isCurrentTranslationScope(SubtitleTranslationScope scope) {
        return subtitleSelectionRevision == scope.selectionRevision() && isCurrentTranslationMedia(scope);
    }

    private boolean isCurrentTranslationMedia(SubtitleTranslationScope scope) {
        if (parseJob != null || player != scope.player() || spec != scope.spec() || !Objects.equals(playbackId, scope.playbackId()) || playbackAttempt != scope.attempt()) return false;
        MediaItem item = player.getCurrentMediaItem();
        return item != null && item.localConfiguration != null && item.mediaId.equals(scope.item().mediaId) && item.localConfiguration.uri.equals(scope.item().localConfiguration.uri);
    }

    private boolean isCurrentTranslationTrack(SubtitleTranslationScope scope, SubtitleTranslationTrack track) {
        if (!isCurrentTranslationScope(scope)) return false;
        SubtitleSelectionState selection = getSubtitleSelectionState();
        return track.secondary() ? selection.isActiveSecondary(track.selection()) : selection.isPrimary(track.selection());
    }

    private void advanceSubtitleSelectionRevision() {
        subtitleSelectionRevision++;
        manualSubtitleAdditions.clear();
    }

    private void invalidateSubtitleTranslationSelection() {
        advanceSubtitleSelectionRevision();
        cancelTextSubtitleTranslation();
    }

    private void onSubtitleSourceChanged() {
        subtitleTranslation.cancelIfStale();
        liveSubtitleTranslation.cancelIfStale();
        updateSubtitleOutputVisibility();
    }

    private SubtitleTranslation.PublishResult publishTranslatedSubtitle(SubtitleTranslationScope scope, SubtitleTranslation.Source origin, @Nullable MediaItem.SubtitleConfiguration source, MediaItem.SubtitleConfiguration translated, String language, int role) {
        if (!isCurrentTranslationScope(scope) || !canAddTranslatedSubtitle()) return SubtitleTranslation.PublishResult.REJECTED;
        PlaySpec current = scope.spec();
        PendingSubtitlePublication publication = new PendingSubtitlePublication(scope, origin, source, language, role, translatedSubtitleSelectionGeneration);
        MediaItem.SubtitleConfiguration existing = findPublishedSubtitle(current, translated.id);
        if (existing != null) return reusePublishedSubtitle(existing, publication);
        if (pendingSubtitlePublications.replacePending(translated.id, publication)) return SubtitleTranslation.PublishResult.PENDING;
        rememberOriginalSubtitles();
        return pendingSubtitlePublications.add(translated, false, publication, engine::addSubtitleTrack, this::completeSubtitlePublication) ? SubtitleTranslation.PublishResult.PENDING : SubtitleTranslation.PublishResult.REJECTED;
    }

    private SubtitleTranslation.PublishResult reusePublishedSubtitle(MediaItem.SubtitleConfiguration translated, PendingSubtitlePublication publication) {
        int role = publication.role();
        Track track = findTranslatedSubtitle(translated, role == C.INDEX_UNSET ? Track.ROLE_PRIMARY : role);
        if (track == null) return SubtitleTranslation.PublishResult.REJECTED;
        rememberPublishedSubtitle(publication, translated);
        if (role != C.INDEX_UNSET) setTrack(track);
        return SubtitleTranslation.PublishResult.ALREADY_PRESENT;
    }

    private void completeSubtitlePublication(MediaItem.SubtitleConfiguration translated, PendingSubtitlePublication publication, @Nullable TrackSelectionOverride selection, boolean currentMedia) {
        SubtitleTranslationScope scope = publication.scope();
        boolean currentSelection = currentMedia && isCurrentSubtitlePublicationSelection(publication);
        if (selection == null) {
            rejectSubtitlePublication(translated.uri, currentSelection);
            return;
        }
        if (!currentMedia) return;
        scope.spec().addTranslatedSubtitle(translated);
        rememberPublishedSubtitle(publication, translated);
        if (!currentSelection) return;
        subtitleTranslation.onPlaybackPublicationCompleted(true);
        if (publication.role() == C.INDEX_UNSET) return;
        Track track = TrackUtil.fromSelection(player.getCurrentTracks(), selection, publication.role());
        if (track != null) setTrack(track);
    }

    private void rejectSubtitlePublication(Uri uri, boolean currentSelection) {
        if (!ownsSubtitlePublication(uri)) subtitleTranslation.releasePlaybackPublication(uri);
        if (currentSelection && player.getPlayerError() == null) subtitleTranslation.onPlaybackPublicationCompleted(false);
    }

    private boolean isCurrentSubtitlePublicationSelection(PendingSubtitlePublication publication) {
        return publication.generation() == translatedSubtitleSelectionGeneration && subtitleSelectionRevision == publication.scope().selectionRevision() && player.getPlaybackState() != Player.STATE_ENDED;
    }

    private boolean ownsSubtitlePublication(Uri uri) {
        if (spec != null && spec.getTranslatedSubtitles().stream().anyMatch(track -> track.uri.equals(uri))) return true;
        return pendingSubtitlePublications.getPendingSubtitles().stream().anyMatch(track -> track.uri.equals(uri));
    }

    private void retainSubtitlePublications() {
        List<MediaItem.SubtitleConfiguration> retained = new ArrayList<>(spec.getTranslatedSubtitles());
        retained.addAll(pendingSubtitlePublications.getPendingSubtitles());
        subtitleTranslation.retainPublications(retained);
    }

    private void rememberPublishedSubtitle(PendingSubtitlePublication publication, MediaItem.SubtitleConfiguration translated) {
        PlaySpec spec = publication.scope().spec();
        if (publication.source() != null) spec.keepSubtitleSource(publication.source());
        spec.rememberSubtitleTranslation(publication.origin(), publication.language(), translated);
    }

    @Nullable
    private MediaItem.SubtitleConfiguration findPublishedSubtitle(PlaySpec spec, String id) {
        return spec.getTranslatedSubtitles().stream().filter(track -> id.equals(track.id)).findFirst().orElse(null);
    }

    public boolean canReuseSubtitle(SubtitleTranslationScope scope, SubtitleTranslationTarget target, String language) {
        return getReusableSubtitle(scope, target, language) != null;
    }

    public boolean selectReusableSubtitle(SubtitleTranslationScope scope, SubtitleTranslationTarget target, String language) {
        Track track = getReusableSubtitle(scope, target, language);
        if (track == null) return false;
        stopAudioSubtitleTranslation();
        setTrack(track);
        return true;
    }

    @Nullable
    private Track getReusableSubtitle(SubtitleTranslationScope scope, SubtitleTranslationTarget target, String language) {
        if (!isCurrentTranslationScope(scope)) return null;
        SubtitleTranslation.Source source = target.origin(scope);
        if (source == null) return null;
        MediaItem.SubtitleConfiguration translated = scope.spec().getSubtitleTranslation(source, language);
        return translated == null ? null : findTranslatedSubtitle(translated, target.role());
    }

    @Nullable
    private Track findTranslatedSubtitle(MediaItem.SubtitleConfiguration subtitle, int role) {
        Tracks tracks = player.getCurrentTracks();
        TrackSelectionOverride selection = TrackSelectionMatcher.findExternalSubtitle(tracks, subtitle.uri, engine::getExternalSubtitleUri);
        return selection == null ? null : TrackUtil.fromSelection(tracks, selection, role);
    }

    public void startWholeSubtitleTranslation(SubtitleTranslationScope scope, SubtitleTranslationTarget target, @Nullable OcrRuntime.Model model, String language, String label) {
        if (target.source() != null) startSubtitleTranslation(scope, target.source(), language, label, target.role());
        else if (target.track() != null) startEmbeddedSubtitleTranslation(scope, target.track(), model, language, label, target.role());
    }

    private boolean canAddTranslatedSubtitle() {
        return !timeshift.isActive() && engine.getSubtitleAdditionSupport(false) == SideloadedSubtitleSupport.DYNAMIC_ADDITION;
    }

    public record SubtitleTranslationTrack(TrackSelectionOverride selection, boolean secondary, @Nullable Uri sidecar, @Nullable SubtitleTranslation.EmbeddedSource embedded, LiveOutput liveOutput) {

        public boolean isBitmap() {
            return embedded != null && embedded.isBitmap();
        }

        public boolean live() {
            return liveOutput != LiveOutput.NONE;
        }

        public boolean isLiveBitmap() {
            return liveOutput == LiveOutput.BITMAP;
        }
    }

    public record SubtitleTranslationTarget(@Nullable SubtitleTranslationTrack track, @Nullable MediaItem.SubtitleConfiguration source) {

        private int role() {
            return track != null && track.secondary() ? Track.ROLE_SECONDARY : Track.ROLE_PRIMARY;
        }

        @Nullable
        private SubtitleTranslation.Source origin(SubtitleTranslationScope scope) {
            if (source != null) return new SubtitleTranslation.Source(source.uri, null);
            if (track != null && track.embedded() != null) return new SubtitleTranslation.Source(scope.item().localConfiguration.uri, track.embedded());
            return track == null || track.sidecar() == null ? null : new SubtitleTranslation.Source(track.sidecar(), null);
        }
    }

    public record SubtitleTranslationScope(MediaItem item, PlaySpec spec, Player player, String playbackId, long attempt, long selectionRevision, List<MediaItem.SubtitleConfiguration> sources, List<SubtitleTranslationTrack> tracks, List<MediaItem.SubtitleConfiguration> translated) {

        @Nullable
        public SubtitleTranslationTarget getTarget() {
            if (tracks.isEmpty()) return sources.size() == 1 ? new SubtitleTranslationTarget(null, sources.get(0)) : null;
            SubtitleTranslationTrack track = tracks.get(0);
            MediaItem.SubtitleConfiguration source = sources.stream().filter(item -> item.uri.equals(track.sidecar())).findFirst().orElse(null);
            return new SubtitleTranslationTarget(track, source);
        }
    }

    public boolean selectChapter(MediaChapter chapter) {
        return player.selectChapter(chapter);
    }

    public void selectEdition(MediaEdition edition) {
        player.selectEdition(edition);
    }

    public DanmakuConfig getDanmakuConfig() {
        return DanmakuSetting.getConfig().buildUpon().setTimeOffsetMs(danmakuTimeOffsetMs).build();
    }

    public void setDanmakuConfig(DanmakuConfig config) {
        danmakuTimeOffsetMs = config.timeOffsetMs;
        callback.onDanmakuConfigChanged(config);
    }

    public void setDanmakuEnabled(boolean enabled) {
        if (danmakuEnabled == enabled) return;
        danmakuEnabled = enabled;
        callback.onDanmakuEnabledChanged(danmakuEnabled);
    }

    public void applySubtitleStyle() {
        if (engine != null) engine.applySubtitleStyle();
        liveSubtitleOverlay.applyStyle();
    }

    public SubtitleSelectionState getSubtitleSelectionState() {
        return engine == null ? SubtitleSelectionState.EMPTY : engine.getSubtitleSelectionState();
    }

    public SubtitleContent getSubtitleContent(TrackSelectionOverride selection) {
        return engine == null ? SubtitleContent.UNSUPPORTED : engine.getSubtitleContent(selection);
    }

    public boolean canRetrySubtitleContent(Format format) {
        return engine != null && engine.canRetrySubtitleContent(format);
    }

    public void retrySubtitleContent(Format format) {
        if (engine != null) engine.retrySubtitleContent(format);
    }

    public void setSubtitleContentEnabled(boolean enabled) {
        if (engine != null) engine.setSubtitleContentEnabled(enabled);
    }

    public boolean supportsSubtitleTranscript() {
        return engine != null && engine.supportsSubtitleTranscript();
    }

    public void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        if (!applySecondarySubtitle(selection, false)) return;
        if (selection == null) {
            Track.delete(getKey(), C.TRACK_TYPE_TEXT, Track.ROLE_SECONDARY);
            return;
        }
        Track track = TrackUtil.fromSelection(player.getCurrentTracks(), selection, Track.ROLE_SECONDARY);
        if (track != null) track.key(getKey()).save();
    }

    public void sendDanmaku(String text) {
        callback.onDanmakuSent(text);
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
        return effects.supportsSkipSilence();
    }

    public boolean isSkipSilence() {
        return effects.isSkipSilence();
    }

    public void setSkipSilenceEnabled(boolean enabled) {
        effects.setSkipSilenceEnabled(enabled);
    }

    public void setTrack(Track track) {
        if (track.isSecondary()) setSecondaryTrack(track);
        else setPrimaryTrack(track);
    }

    private void setSecondaryTrack(Track track) {
        TrackSelectionOverride selection = track.isSelected() ? TrackUtil.findSelection(player, track) : null;
        if (track.isSelected() && selection == null) return;
        if (applySecondarySubtitle(selection, true)) track.key(getKey()).save();
    }

    private boolean applySecondarySubtitle(@Nullable TrackSelectionOverride selection, boolean restore) {
        if (engine == null) return false;
        SubtitleSelectionState state = getSubtitleSelectionState();
        if (selection != null && !state.secondaryCandidates.contains(selection)) return false;
        if (spec != null && !spec.getTranslatedSubtitles().isEmpty()) rememberOriginalSubtitles();
        PlayerEngine current = engine;
        PlaySpec source = spec;
        long attempt = playbackAttempt;
        if (restore) current.restoreSecondarySubtitleSelection(selection);
        else current.setSecondarySubtitleSelection(selection);
        if (current != engine || source != spec || attempt != playbackAttempt || !isSecondaryRequested(selection)) return false;
        clearPendingTrackRestore(C.TRACK_TYPE_TEXT, Track.ROLE_SECONDARY);
        TrackSelectionOverride previous = state.requestedSecondarySelection == null ? state.activeSecondarySelection : state.requestedSecondarySelection;
        if (!Objects.equals(previous, selection)) invalidateSubtitleTranslationSelection();
        updateSubtitleOutputVisibility();
        return true;
    }

    private boolean isSecondaryRequested(@Nullable TrackSelectionOverride selection) {
        return Objects.equals(selection, getSubtitleSelectionState().requestedSecondarySelection);
    }

    private void setPrimaryTrack(Track track) {
        TrackSelectionOverride selection = TrackUtil.findRestorationOverride(player.getCurrentTracks(), track);
        if (selection == null) return;
        if (track.getType() == C.TRACK_TYPE_TEXT) setPrimarySubtitleTrack(track, selection);
        else setMediaTrack(track, selection);
    }

    private void setMediaTrack(Track track, TrackSelectionOverride selection) {
        Player source = player;
        PlaySpec current = spec;
        long attempt = playbackAttempt;
        if (!TrackSelectionUtil.setTrackSelectionOverride(source, selection)) return;
        if (source != player || current != spec || attempt != playbackAttempt) return;
        clearPendingTrackRestore(track.getType(), track.getRole());
        track.key(getKey()).save();
        if (track.getType() == C.TRACK_TYPE_AUDIO) refreshPreloadAudioSelection();
    }

    private void setPrimarySubtitleTrack(Track track, TrackSelectionOverride selection) {
        if (!player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return;
        if (spec != null && !spec.getTranslatedSubtitles().isEmpty()) rememberOriginalSubtitles();
        Tracks tracks = player.getCurrentTracks();
        String key = getKey();
        PlayerEngine currentEngine = engine;
        PlaySpec source = spec;
        long attempt = playbackAttempt;
        PrimaryResult result = currentEngine.setPrimarySubtitleSelection(selection);
        if (currentEngine != engine || source != spec || attempt != playbackAttempt || !Objects.equals(key, getKey())) return;
        if (!result.applied) return;
        clearPendingTrackRestore(track.getType(), track.getRole());
        invalidateSubtitleTranslationSelection();
        currentEngine.cancelPendingSubtitleSelection();
        updateSubtitleOutputVisibility();
        if (result.promotedSelection != null && savePromotedSubtitle(tracks, result.promotedSelection, key)) return;
        track.key(key).save();
    }

    private boolean savePromotedSubtitle(Tracks tracks, TrackSelectionOverride promotion, @Nullable String key) {
        clearPendingTrackRestore(C.TRACK_TYPE_TEXT, Track.ROLE_SECONDARY);
        Track primary = TrackUtil.fromSelection(tracks, promotion, Track.ROLE_PRIMARY);
        Track secondary = TrackUtil.fromSelection(tracks, promotion, Track.ROLE_SECONDARY);
        if (primary == null || secondary == null) return false;
        secondary.setSelected(false);
        secondary.key(key).save();
        primary.key(key).save();
        return true;
    }

    public void setVideoSetting(int preset) {
        effects.setVideoSetting(preset);
    }

    public void refreshVideoSetting() {
        effects.refreshVideoSetting();
    }

    public void previewVideoSetting(boolean original) {
        effects.previewVideoSetting(original);
    }

    public void setAudioSetting(int preset) {
        effects.setAudioSetting(preset);
    }

    public void refreshAudioSetting() {
        effects.refreshAudioSetting();
    }

    public void previewAudioSetting(boolean original) {
        effects.previewAudioSetting(original);
    }

    private boolean isMpvEngine() {
        return engine != null && engine.getType() == PlayerEngine.Type.MPV;
    }

    public void play() {
        player.play();
    }

    public void pause() {
        player.pause();
    }

    public void stop() {
        cancelSubtitleTranslation();
        stopPlayback(false);
    }

    public void stopForEpisodeTransition() {
        playbackSource = null;
        rememberAudioTranslationForEpisode();
        cancelTextSubtitleTranslation();
        cancelAudioTranslationForSourceChange();
        AudioSubtitleTranslation translation = getAudioSubtitleTranslation();
        if (translation != null) translation.resetForEpisode();
        stopPlayback(true);
        spec = null;
        updateSubtitleOutputVisibility();
    }

    private void stopPlayback(boolean episodeTransition) {
        playbackReporter.clear();
        startupTimeout.cancel();
        advanceSubtitleSelectionRevision();
        timeshift.clear();
        endSpeedPress();
        boolean preservePreload = episodeTransition && preloadRequest != null;
        preloadRequest = null;
        if (preservePreload) engine.stopForEpisodeTransition();
        else engine.stop();
        stopParse();
    }

    public void clearMediaItems() {
        playbackReporter.clear();
        playbackSource = null;
        startupTimeout.cancel();
        advanceSubtitleSelectionRevision();
        cancelSubtitleTranslation();
        timeshift.clear();
        endSpeedPress();
        stopParse();
        clearPreload();
        player.clearMediaItems();
        applySpeed(SpeedSetting.NORMAL);
        setDanmakuConfig(DanmakuSetting.getConfig());
    }

    public void prepareForReplacement(boolean retry) {
        playbackReporter.clear();
        cancelSubtitleTranslation();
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

    public long getTextOffsetMs() {
        return player.isCommandAvailable(Player.COMMAND_GET_TEXT_OFFSET) ? player.getTextOffsetMs() : 0;
    }

    public void setTextOffsetMs(long offsetMs) {
        if (player.isCommandAvailable(Player.COMMAND_SET_TEXT_OFFSET)) player.setTextOffsetMs(offsetMs);
    }

    public SubtitleOffsets getSubtitleOffsets() {
        return engine == null ? SubtitleOffsets.ZERO : engine.getSubtitleOffsets();
    }

    public void setSubtitleOffsets(SubtitleOffsets offsets) {
        if (engine != null && engine.supportsSubtitleOffsets()) engine.setSubtitleOffsets(offsets);
    }

    public boolean supportsSubtitleOffsets() {
        return engine != null && engine.supportsSubtitleOffsets();
    }

    public long getAudioOffsetMs() {
        return player.isCommandAvailable(Player.COMMAND_GET_AUDIO_OFFSET) ? player.getAudioOffsetMs() : 0;
    }

    public void setAudioOffsetMs(long offsetMs) {
        if (player.isCommandAvailable(Player.COMMAND_SET_AUDIO_OFFSET)) player.setAudioOffsetMs(offsetMs);
    }

    public void reset() {
        startupTimeout.cancel();
        refreshAttempted = false;
    }

    public void clear() {
        playbackReporter.clear();
        playbackSource = null;
        cancelSubtitleTranslation();
        spec = null;
        updateSubtitleOutputVisibility();
    }

    public boolean preload(PlaySpec spec, long startPositionMs, Object tag) {
        if (!canPreloadNext() || spec == null || !ConcatenatingUrl.isValid(spec.getUrl()) || !PlayerEngineFactory.canPreload(engine, spec)) return false;
        clearPreload();
        PreloadRequest request = new PreloadRequest(spec.checkUa(), tag);
        preloadRequest = request;
        if (!engine.preload(request.spec(), Math.max(0, startPositionMs), () -> onPreloadError(request))) onPreloadError(request);
        return preloadRequest == request;
    }

    public boolean seekToPreloaded(Object tag) {
        return preloadRequest != null && preloadRequest.tag() == tag && engine.seekToNext();
    }

    public boolean updatePreloadedStartPosition(Object tag, long positionMs) {
        return preloadRequest != null && preloadRequest.tag() == tag && engine.updatePreloadedStartPosition(positionMs);
    }

    public void clearPreload() {
        preloadRequest = null;
        if (engine != null) engine.clearPreload();
    }

    public void bindPlayerView(PlayerView playerView) {
        if (engine != null) engine.bindPlayerView(playerView);
        liveSubtitleOverlay.bind(playerView);
    }

    public void unbindPlayerView(PlayerView playerView) {
        liveSubtitleOverlay.unbind(playerView);
    }

    public void resetTrack() {
        invalidateSubtitleTranslationSelection();
        engine.cancelPendingSubtitleSelection();
        trackSelectionRestorer.clear();
        TrackSelectionUtil.resetTrackSelections(player);
        refreshPreloadAudioSelection();
    }

    private void handleRefreshError(PlaybackException e) {
        if (!refreshAttempted) {
            refreshAttempted = true;
            if (callback.onRefresh()) return;
        }
        callback.onError(engine.getErrorMessage(e));
    }

    private void fallbackToExoForDrm() {
        PlaybackSnapshot snapshot = capturePlaybackSnapshot();
        PlaySpec source = spec.checkUa();
        mpvDrmFailedItem = MediaItemFactory.from(source);
        long startPositionMs = prepareSourceRestart(snapshot, false);
        replaceEngine(PlayerEngineFactory.create(PlayerEngine.Type.EXO, listener));
        engine.prepareForNewMedia();
        beginPlaybackAttempt(false);
        boolean sourceReady = engine.setMediaItem(source, startPositionMs);
        restorePlaybackSettings(snapshot);
        if (sourceReady) player.prepare();
        watchPreparation(startupTimeoutMs);
    }

    private void restartCurrent() {
        if (spec == null || spec.getUrl() == null) return;
        endSpeedPress();
        PlayerEngine.Type previousType = engine.getType();
        PlaybackSnapshot snapshot = capturePlaybackSnapshot();
        boolean iso = IsoDiscPreparation.isIso(MediaItemFactory.from(spec));
        ensureEngine(spec.checkUa(), isExoDeinterlacingEnabled());
        boolean engineChanged = previousType != engine.getType();
        spec.setIsoEdition(iso ? snapshot.getEditionForRestart(engineChanged) : null);
        long startPositionMs = prepareSourceRestart(snapshot, engineChanged);
        setMediaItem(Constant.TIMEOUT_PLAY, startPositionMs, false);
        restorePlaybackSettings(snapshot);
    }

    private long prepareSourceRestart(PlaybackSnapshot snapshot, boolean useLiveDefaultPosition) {
        return timeshift.isActive() ? timeshift.onSourceRestart(snapshot.sourcePositionMs) : snapshot.getResumePositionMs(useLiveDefaultPosition);
    }

    private PlaybackSnapshot capturePlaybackSnapshot() {
        callback.onPlaybackRestarting();
        SubtitleOffsets offsets = player.isCommandAvailable(Player.COMMAND_GET_TEXT_OFFSET) ? getSubtitleOffsets() : null;
        return PlaybackSnapshot.fromPlayer(player, getPosition(), offsets);
    }

    private void restorePlaybackSettings(PlaybackSnapshot snapshot) {
        snapshot.applySettingsTo(player, supportsSubtitleOffsets() ? this::setSubtitleOffsets : null);
    }

    private void onPlayTimeout() {
        stop();
        callback.onError(ResUtil.getString(R.string.error_play_timeout));
    }

    private void watchPreparation(long timeoutMs) {
        if (timeoutMs > 0 && spec != null && spec.getSabr() != null) timeoutMs = Math.max(timeoutMs, SabrSource.TOKEN_MINT_TIMEOUT_MS + Constant.TIMEOUT_PLAY);
        startupTimeout.start(player, timeoutMs, this::onPlayTimeout);
    }

    private void ensureEngine(PlaySpec spec, boolean deinterlacingEnabled) {
        if (isMpvDrmFailedSource(spec)) {
            if (engine.getType() != PlayerEngine.Type.EXO || engine.needsRebuild()) replaceEngine(PlayerEngineFactory.create(PlayerEngine.Type.EXO, listener, deinterlacingEnabled));
            return;
        }
        mpvDrmFailedItem = null;
        if (PlayerEngineFactory.matches(engine, spec)) return;
        replaceEngine(PlayerEngineFactory.create(spec, listener, deinterlacingEnabled));
    }

    private boolean isMpvDrmFailedSource(PlaySpec spec) {
        if (mpvDrmFailedItem == null) return false;
        MediaItem item = MediaItemFactory.from(spec);
        MediaItem.LocalConfiguration source = item.localConfiguration;
        MediaItem.LocalConfiguration failed = mpvDrmFailedItem.localConfiguration;
        if (source == null || failed == null) return false;
        if (!source.uri.equals(failed.uri) || source.tag != failed.tag || !Objects.equals(source.mimeType, failed.mimeType)) return false;
        return Objects.equals(source.drmConfiguration, failed.drmConfiguration) && PlaybackRequestHeaders.from(item).equals(PlaybackRequestHeaders.from(mpvDrmFailedItem));
    }

    private void replaceEngine(PlayerEngine replacement) {
        advanceSubtitleSelectionRevision();
        cancelSubtitleTranslation();
        PlayerEngine old = engine;
        player.removeListener(listener);
        engine = replacement;
        setPlayer(engine.getPlayer());
        old.release();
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
        playbackReporter.clear();
        cancelTextSubtitleTranslation();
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
        if (newMedia) mpvDrmFailedItem = null;
        MediaItem current = player.getCurrentMediaItem();
        boolean newContent = newMedia && (current == null || !TextUtils.equals(current.mediaId, spec.getKey()));
        boolean playWhenReady = player.getPlayWhenReady();
        AudioEpisodeTranslation episode = audioEpisodeTranslation;
        ensureEngine(spec.checkUa(), !newMedia && isExoDeinterlacingEnabled());
        if (newMedia) {
            audioEpisodeTranslation = episode;
            timeshift.start(spec);
        }
        prepareMediaStart(newMedia, newContent);
        if (newMedia) playbackReporter.bind(spec.getPlaybackReporter(), spec.getKey());
        loadMediaItem(startPositionMs, newMedia, prepare, playWhenReady);
        notifyDanmakuSourceChanged();
        if (prepare) {
            watchPreparation(timeout);
            callback.onPrepare();
        }
    }

    private void prepareMediaStart(boolean newMedia, boolean newContent) {
        Float initialSpeed = spec.getInitialSpeed();
        if (newMedia && initialSpeed != null) applySpeed(initialSpeed);
        else if (newContent) applySpeed(SpeedSetting.NORMAL);
        if (newContent) setDanmakuConfig(DanmakuSetting.getConfig());
        beginPlaybackAttempt(newMedia);
        if (newMedia) engine.prepareForNewMedia();
        preloadRequest = null;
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

    private void refreshPreloadAudioSelection() {
        if (engine instanceof ExoPlayerEngine exo) exo.updatePreloadAudioPreference();
    }

    private void onPreloadError(PreloadRequest preload) {
        if (preloadRequest != preload) return;
        clearPreload();
        callback.onPreloadError(preload.tag());
    }

    @Nullable
    public Uri getSelectedDanmakuUri() {
        Danmaku item = spec != null ? spec.getSelectedDanmaku() : null;
        Uri uri = item == null ? null : item.getUri();
        return timeshift.isReplaying() && LiveDanmaku.isLive(uri) ? null : uri;
    }

    public void setDanmaku(Danmaku item) {
        if (spec == null) return;
        spec.selectDanmaku(item);
        notifyDanmakuSourceChanged();
    }

    public void clearDanmaku() {
        if (spec == null) return;
        spec.clearDanmaku();
        notifyDanmakuSourceChanged();
    }

    public void toggleDanmaku(Danmaku item) {
        if (spec == null) return;
        spec.toggleDanmaku(item);
        notifyDanmakuSourceChanged();
    }

    public void addDanmaku(Danmaku item) {
        if (spec != null) spec.addDanmaku(item);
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

        default void onPreloadError(Object tag) {
        }

        default void onPreloadTransition(Object tag, long oldPositionMs, long oldDurationMs) {
        }

        default void onPlaybackRestarting() {
        }

        void onPrepare();

        void onTracksChanged();

        void onDecodeChanged();

        void onMediaOptionsChanged();

        void onError(String msg);

        boolean onRefresh();

        void onPlayerRebuild(Player newPlayer);

        void onDanmakuSourceChanged(@Nullable Uri uri);

        void onDanmakuConfigChanged(DanmakuConfig config);

        void onDanmakuEnabledChanged(boolean enabled);

        void onDanmakuSent(String text);
    }

    private record PreloadRequest(PlaySpec spec, Object tag) {
    }

    private final class LiveTextTranslation implements Player.Listener {

        private static final long PREFETCH_INTERVAL_MS = 400;
        private static final long MAX_DIALOGUE_GAP_US = 4_000_000;

        private final TrackSelectionOverride selection;
        private final Player source = player;
        private final Runnable update = this::update;
        @Nullable private Runnable detach;
        private boolean observing;
        private LiveSubtitleTranslation.Cue cue = new LiveSubtitleTranslation.Cue("");

        private LiveTextTranslation(TrackSelectionOverride selection) {
            this.selection = selection;
        }

        private void start() {
            replaceWithLiveSubtitleTranslation();
            observing = true;
            source.addListener(this);
            Runnable remove = engine.observeSubtitleText(selection, this::onTextChanged);
            if (observing) detach = remove;
            else remove.run();
            scheduleUpdate(0);
        }

        private void onTextChanged(String text) {
            cue = new LiveSubtitleTranslation.Cue(text);
            liveSubtitleTranslation.onInputChanged();
            scheduleUpdate(0);
        }

        @Nullable
        private String getText() {
            return cue.text().isEmpty() || player.getPlaybackState() == Player.STATE_READY ? cue.text() : null;
        }

        private long remainingCueMs(String currentText) {
            long endTimeUs = engine.getCurrentSubtitleEndTimeUs(selection, currentText);
            if (endTimeUs == C.TIME_UNSET) return Long.MAX_VALUE;
            return (long) ((endTimeUs - player.getCurrentPosition() * 1_000) / (1_000d * player.getPlaybackParameters().speed));
        }

        @Override
        public void onIsPlayingChanged(boolean playing) {
            scheduleUpdate(0);
        }

        @Override
        public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
            cue = new LiveSubtitleTranslation.Cue(cue.text());
            liveSubtitleTranslation.cancelPrefetch();
            scheduleUpdate(0);
        }

        private void scheduleUpdate(long delayMs) {
            App.removeCallbacks(update);
            if (observing && !source.isCurrentMediaItemLive() && (delayMs == 0 || source.isPlaying())) App.post(update, delayMs);
        }

        private void update() {
            if (!observing || source != player || !liveSubtitleTranslation.isRunning()) return;
            if (liveSubtitleTranslation.usesDialogueContext()) liveSubtitleTranslation.onInputChanged();
            if (!observing || !source.isPlaying()) return;
            liveSubtitleTranslation.prefetch(this::findUpcomingTexts);
            scheduleUpdate(PREFETCH_INTERVAL_MS);
        }

        private LiveSubtitleTranslation.Cue currentDialogue(String text) {
            SubtitleContent content = engine.getSubtitleContent(selection);
            int index = content.getCurrentTextIndex(source.getCurrentPosition() * 1_000, text);
            if (index != C.INDEX_UNSET) cue = dialogue(content.entries, index);
            else if (!isWaitingForSubtitleIndex(content)) cue = new LiveSubtitleTranslation.Cue(text);
            return cue;
        }

        private boolean isWaitingForSubtitleIndex(SubtitleContent content) {
            return content.entries.isEmpty() && (content.state == SubtitleContent.State.LOADING || content.state == SubtitleContent.State.PARTIAL);
        }

        private List<LiveSubtitleTranslation.Cue> findUpcomingTexts() {
            if (!observing || source != player || !source.isPlaying() || source.isCurrentMediaItemLive()) return List.of();
            SubtitleContent content = engine.getSubtitleContent(selection);
            long positionUs = source.getCurrentPosition() * 1_000;
            long deadlineUs = positionUs + (long) (LiveSubtitleTranslation.PREFETCH_WINDOW_MS * 1_000 * source.getPlaybackParameters().speed);
            List<SubtitleContent.Entry> entries = content.entries;
            List<LiveSubtitleTranslation.Cue> upcoming = new ArrayList<>(LiveSubtitleTranslation.PREFETCH_CUE_COUNT);
            content.visitUpcomingTextIndices(positionUs, deadlineUs, index -> {
                LiveSubtitleTranslation.Cue cue = dialogue(entries, index);
                if (!upcoming.contains(cue)) upcoming.add(cue);
                return upcoming.size() < LiveSubtitleTranslation.PREFETCH_CUE_COUNT;
            });
            return upcoming;
        }

        private LiveSubtitleTranslation.Cue dialogue(List<SubtitleContent.Entry> entries, int index) {
            SubtitleContent.Entry cue = entries.get(index);
            if (index > 0 && liveSubtitleTranslation.usesDialogueContext()) {
                SubtitleContent.Entry previous = entries.get(index - 1);
                if (!previous.image && previous.endTimeUs != C.TIME_UNSET && previous.endTimeUs <= cue.startTimeUs && cue.startTimeUs - previous.endTimeUs <= MAX_DIALOGUE_GAP_US) return new LiveSubtitleTranslation.Cue(cue.text, previous.text);
            }
            return new LiveSubtitleTranslation.Cue(cue.text);
        }

        private void stop() {
            observing = false;
            App.removeCallbacks(update);
            source.removeListener(this);
            if (detach != null) {
                detach.run();
                detach = null;
            }
            updateSubtitleOutputVisibility();
        }
    }

    private final class LiveBitmapTranslation {

        private final SubtitleTranslationTrack track;
        private final LiveBitmapSubtitleOcr ocr;
        @Nullable private Runnable detach;

        private LiveBitmapTranslation(SubtitleTranslationTrack track, OcrRuntime.Model model) {
            this.track = track;
            this.ocr = new LiveBitmapSubtitleOcr(model, liveSubtitleTranslation::onInputChanged, this::onError);
        }

        private void start() {
            liveBitmapTranslation = this;
            replaceWithLiveSubtitleTranslation();
            detach = engine.observeBitmapSubtitleOutput(track.selection(), ocr::onCues);
        }

        @Nullable
        private String getText() {
            String text = ocr.getText();
            return text.isEmpty() || player.getPlaybackState() == Player.STATE_READY ? text : null;
        }

        private void show(String text) {
            liveSubtitleOverlay.show(text.equals(ocr.getText().strip()) ? "" : text, track.secondary());
            updateSubtitleOutputVisibility();
        }

        private void onError(Exception error) {
            liveSubtitleTranslation.cancelIfStale();
            if (liveBitmapTranslation != this) return;
            liveSubtitleTranslation.cancel();
            Notify.show(Notify.getError(error));
        }

        private void stop() {
            if (detach != null) detach.run();
            ocr.close();
            liveBitmapTranslation = null;
            updateSubtitleOutputVisibility();
        }
    }

    private record ManualSubtitleAddition(PlaySpec spec, Sub sub, long attempt, long revision) {
    }

    private record PendingSubtitlePublication(SubtitleTranslationScope scope, SubtitleTranslation.Source origin, @Nullable MediaItem.SubtitleConfiguration source, String language, int role, long generation) {
    }

    private void restoreTrackSelection() {
        List<Track> tracks = Track.find(getKey());
        trackSelectionRestorer.restore(player, tracks.stream().map(TrackUtil::toTrackRestoration).toList(), engine::restoreSecondarySubtitleSelection, this::isSecondaryRequested);
        engine.onTrackRestoreRequested();
    }

    private void clearPendingTrackRestore(int type, int role) {
        trackSelectionRestorer.cancel(type, role == Track.ROLE_SECONDARY);
    }

    private void adoptPreloadedSource(PreloadRequest preload) {
        if (preloadRequest != preload || playbackSource == null) return;
        rememberAudioTranslationForEpisode();
        spec = preload.spec();
        publishPlaybackSource();
    }

    private void applyPreloadTransition(PreloadRequest preload, PlayerEngine.PreloadTransition transition) {
        if (preloadRequest != preload || playbackSource == null || spec != preload.spec()) return;
        preloadRequest = null;
        playbackReporter.finish(transition.previousPositionMs(), transition.previousDurationMs());
        playbackReporter.bind(spec.getPlaybackReporter(), spec.getKey());
        retainSubtitlePublications();
        beginPlaybackAttempt(true);
        endSpeedPress();
        initTrack = false;
        trackSelectionRestorer.clear();
        reset();
        callback.onPreloadTransition(preload.tag(), transition.previousPositionMs(), transition.previousDurationMs());
        notifyDanmakuSourceChanged();
        if (!player.getCurrentTracks().isEmpty()) {
            initTrack = true;
            restoreTrackSelection();
            callback.onTracksChanged();
        }
    }

    private final Player.Listener listener = new Player.Listener() {

        @Override
        public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
            if (player != PlayerManager.this.player) return;
            playbackReporter.onEvents();
            boolean sourceChanged = events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_TRACKS_CHANGED, Player.EVENT_TRACK_SELECTION_PARAMETERS_CHANGED);
            if (sourceChanged) onSubtitleSourceChanged();
            if (sourceChanged || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) resumeAudioTranslationForEpisode();
        }

        @Override
        public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition, @NonNull Player.PositionInfo newPosition, int reason) {
            playbackReporter.onPositionDiscontinuity(oldPosition, newPosition, reason);
            PreloadRequest preload = preloadRequest;
            if (preload == null || playbackSource == null) return;
            engine.consumePreload(oldPosition, newPosition, () -> adoptPreloadedSource(preload), transition -> applyPreloadTransition(preload, transition));
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_ENDED) {
                advanceSubtitleSelectionRevision();
                rememberAudioTranslationForEpisode();
                if (liveBitmapTranslation != null) liveBitmapTranslation.ocr.clear();
            } else if (state == Player.STATE_READY) {
                liveSubtitleTranslation.onInputChanged();
                refreshAttempted = false;
                MediaItem item = player.getCurrentMediaItem();
                if (item != null && spec != null && Objects.equals(item.mediaId, spec.getKey())) retainSubtitlePublications();
            }
        }

        @Override
        public void onDiscMenuStateChanged(@NonNull DiscMenuState state) {
            if (state.phase == DiscMenuState.PHASE_OPENING) {
                clearPreload();
            }
        }

        @Override
        public void onTracksChanged(@NonNull Tracks tracks) {
            if (tracks.isEmpty()) return;
            boolean initialize = !initTrack;
            if (initialize) {
                initTrack = true;
                restoreTrackSelection();
            } else {
                trackSelectionRestorer.onTracksChanged(player, tracks, engine::restoreSecondarySubtitleSelection, PlayerManager.this::isSecondaryRequested);
            }
            onAudioTranslationTrackChanged();
            if (initialize) callback.onTracksChanged();
        }

        @Override
        public void onMediaChaptersChanged(@NonNull List<MediaChapter> chapters) {
            callback.onMediaOptionsChanged();
        }

        @Override
        public void onMediaEditionsChanged(@NonNull List<MediaEdition> editions) {
            callback.onMediaOptionsChanged();
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException e) {
            cancelSubtitleTranslation();
            PlaybackLog.recordError(PlaybackLog.capture(PlayerManager.this), e);
            if (LogSession.get().isRunning()) Log.e("TV-Playback", "player=" + Integer.toHexString(System.identityHashCode(player)) + " event=playerError playbackId=" + playbackId + " attempt=" + playbackAttempt + " code=" + e.getErrorCodeName());
            if (spec == null) return;
            clearPreload();
            if (engine.getType() == PlayerEngine.Type.MPV && e.errorCode == PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED) {
                fallbackToExoForDrm();
                return;
            }
            PlayerEngine.ErrorAction action = engine.handleError(e);
            if (action != PlayerEngine.ErrorAction.RECOVERED) startupTimeout.cancel();
            switch (action) {
                case REFRESH -> handleRefreshError(e);
                case RECOVERED -> notifyDanmakuSourceChanged();
                case FATAL -> callback.onError(engine.getErrorMessage(e));
            }
        }
    };
}
