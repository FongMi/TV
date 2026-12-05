package com.fongmi.android.tv.player.exo;

import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.DecoderMode;
import androidx.media3.common.DiscMenuController;
import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.PriorityTaskManager;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.audio.BufferedPlaybackPcmCapture;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.NullableType;
import androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.CapturingAudioProcessor;
import androidx.media3.exoplayer.iso.IsoDiscPreparation;
import androidx.media3.exoplayer.iso.IsoNavigationPlayerController;
import androidx.media3.exoplayer.source.EndTrimMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.preload.PreloadedMediaItemQueue;
import androidx.media3.exoplayer.text.SecondaryTextOutput;
import androidx.media3.exoplayer.util.EventLogger;
import androidx.media3.ui.PlayerView;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.audio.RealtimeAudioTranslation;
import com.fongmi.android.tv.player.effect.PlayerEffect;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.OutputSetting;
import com.google.gson.JsonObject;

import java.util.List;

import okhttp3.WebSocket;

public class ExoPlayerEngine implements PlayerEngine, AnalyticsListener {

    private final ExoErrorMessageProvider provider;
    private final ExoSubtitleController subtitles;
    private final ExoPlayerSession session;
    private final ExoPlayerEffect effect;
    private final ExoDiskPreload preload;
    private final ExoPlayer player;
    private final PreloadedMediaItemQueue preloadQueue;
    private final AudioSubtitleTranslation audioTranslation;
    private final CapturingAudioProcessor translationTap;
    private final IsoNavigationPlayerController navigation;
    private final ExoPlaybackLog playbackLog = new ExoPlaybackLog();
    private final Runnable updateLog = this::updateEventLogger;
    private final Runnable logListener = () -> App.post(updateLog);
    @Nullable private Runnable audioOutputListener;
    private EventLogger eventLogger;
    private PlaySpec preloadSpec;
    private EndTrimMediaSource endingSource;

    public ExoPlayerEngine(Player.Listener listener) {
        this(listener, RealtimeAudioTranslation::openSocket);
    }

    ExoPlayerEngine(Player.Listener listener, WebSocket.Factory translationSocket) {
        this.effect = new ExoPlayerEffect();
        PriorityTaskManager priorityTaskManager = new PriorityTaskManager();
        this.preload = new ExoDiskPreload(priorityTaskManager);
        this.provider = new ExoErrorMessageProvider();
        this.translationTap = new CapturingAudioProcessor(effect.getAudioProcessor());
        this.session = new ExoPlayerSession(translationTap, priorityTaskManager);
        this.player = session.player();
        this.preloadQueue = new PreloadedMediaItemQueue(player);
        this.translationTap.bindToPlayer(player);
        this.audioTranslation = new AudioSubtitleTranslation(player, new BufferedPlaybackPcmCapture(translationTap), translationSocket, this::getAudioTranslationOutputError);
        this.navigation = new IsoNavigationPlayerController(player);
        this.subtitles = new ExoSubtitleController(session, navigation.getPlayer());
        this.navigation.getPlayer().addListener(listener);
        this.player.addAnalyticsListener(this);
        this.player.addAnalyticsListener(playbackLog);
        this.effect.setPlayer(player);
        LogSession.get().addListener(logListener);
        updateEventLogger();
    }

    private void updateEventLogger() {
        boolean enabled = LogSession.get().isRunning();
        if (enabled && eventLogger == null) {
            eventLogger = new EventLogger("EventLogger-" + Integer.toHexString(System.identityHashCode(navigation.getPlayer())));
            player.addAnalyticsListener(eventLogger);
        } else if (!enabled && eventLogger != null) {
            player.removeAnalyticsListener(eventLogger);
            eventLogger = null;
        }
    }

    @Override
    public void onAudioTrackInitialized(@NonNull EventTime eventTime, @NonNull AudioSink.AudioTrackConfig audioTrackConfig) {
        onAudioOutputChanged();
    }

    @Override
    public void onAudioTrackReleased(@NonNull EventTime eventTime, @NonNull AudioSink.AudioTrackConfig audioTrackConfig) {
        onAudioOutputChanged();
    }

    private void onAudioOutputChanged() {
        effect.applyAudioEffect();
        audioTranslation.onOutputChanged();
        if (audioOutputListener != null) audioOutputListener.run();
    }

    @Override
    public void setAudioOutputListener(@Nullable Runnable listener) {
        audioOutputListener = listener;
    }

    @Override
    public void onAudioSinkError(@NonNull EventTime eventTime, @NonNull Exception error) {
        if (eventLogger == null) return;
        String message = String.valueOf(error.getMessage());
        int end = message.offsetByCodePoints(0, Math.min(1024, message.codePointCount(0, message.length())));
        AudioAttributes attributes = player.getAudioAttributes();
        Log.e("TV-Playback", "player=" + Integer.toHexString(System.identityHashCode(navigation.getPlayer())) + " event=audioSinkError"
                + " elapsedRealtimeMs=" + eventTime.realtimeMs + " positionMs=" + eventTime.currentPlaybackPositionMs
                + " playerAudioSessionId=" + player.getAudioSessionId() + " tunnelingSettingEnabled=" + OutputSetting.isTunnelingEnabled()
                + " playerAudioUsage=" + attributes.usage + " playerAudioFlags=" + attributes.flags
                + " error=" + message.substring(0, end) + (end < message.length() ? " [truncated]" : ""));
    }

    @Override
    public void onTracksChanged(@NonNull EventTime eventTime, @NonNull Tracks tracks) {
        effect.applyVideoEffect();
    }

    @Override
    public Type getType() {
        return Type.EXO;
    }

    @Override
    public boolean needsRebuild() {
        return session.hasSettingsChanged();
    }

    @Override
    public boolean canReuseForPreload() {
        return !session.hasPlaybackSettingsChanged();
    }

    public void setDolbyVisionOutputPolicy(@DolbyVisionOutputPolicy.Mode int policy) {
        session.setDolbyVisionOutputPolicy(policy);
    }

    public void setAudioPassThrough(boolean enabled) {
        session.setAudioPassThrough(enabled);
    }

    public void updatePreloadAudioPreference() {
        session.updatePreloadAudioPreference();
    }

    public void setTunnelingEnabled(boolean enabled) {
        session.setTunnelingEnabled(enabled);
    }

    @Override
    public Player getPlayer() {
        return navigation.getPlayer();
    }

    public ExoPlayer getExoPlayer() {
        return player;
    }

    @Override
    public int getAudioSubtitleTranslationError() {
        int error = getAudioTranslationOutputError();
        return error == AudioSubtitleTranslation.OUTPUT_PENDING ? R.string.audio_translation_pcm : error;
    }

    private int getAudioTranslationOutputError() {
        return AudioSubtitleTranslation.getOutputError(translationTap.getStatus());
    }

    @Override
    public AudioSubtitleTranslation getAudioSubtitleTranslation() {
        return audioTranslation;
    }

    public FfmpegMotionInterpolationController getMotionInterpolationController() {
        return session.motionController();
    }

    @Override
    public JsonObject getPlaybackLog() {
        return playbackLog.snapshot();
    }

    @Override
    public DiscMenuController getDiscMenuController() {
        return navigation;
    }

    @Override
    public int getAudioChannelCount() {
        Format format = player.getAudioFormat();
        return format == null ? Format.NO_VALUE : format.channelCount;
    }

    @Override
    public PlayerEffect getEffect() {
        return effect;
    }

    @Override
    public void release() {
        audioTranslation.stop();
        LogSession.get().removeListener(logListener);
        App.removeCallbacks(updateLog);
        if (eventLogger != null) {
            Log.i("TV-Playback", "player=" + Integer.toHexString(System.identityHashCode(navigation.getPlayer())) + " event=engineRelease");
            player.removeAnalyticsListener(eventLogger);
            eventLogger = null;
        }
        subtitles.release();
        player.removeAnalyticsListener(this);
        player.removeAnalyticsListener(playbackLog);
        playbackLog.clear();
        preload.release();
        effect.release();
        navigation.close();
        session.release();
    }

    @Override
    public List<DecoderMode> getSupportedDecoderModes(@C.TrackType int trackType) {
        return getDecoderMode(trackType) == null ? List.of() : List.of(DecoderMode.values());
    }

    @Override
    @Nullable
    public DecoderMode getDecoderMode(@C.TrackType int trackType) {
        androidx.media3.exoplayer.DecoderMode mode = session.decoderMode(trackType);
        return mode == null ? null : mode.toCommonDecoderMode();
    }

    @Override
    public void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
        session.setDecoderMode(trackType, androidx.media3.exoplayer.DecoderMode.fromCommonDecoderMode(mode));
    }

    @Override
    public void prepareForNewMedia() {
        subtitles.prepareForNewMedia();
    }

    @Override
    public boolean setMediaItem(PlaySpec spec, long startPositionMs) {
        cancelPendingSubtitleSelection();
        clearPreloadQueue();
        MediaItem item = MediaItemFactory.from(spec);
        MediaSource source = navigation.prepareMediaSource(App.get(),
                session.createMediaSource(item), ExoMediaSourceFactory.createDataSourceFactory(spec.getHeaders(), spec.getAuth()));
        if (source == null) return false;
        endingSource = IsoDiscPreparation.isIso(item) ? null : new EndTrimMediaSource(source, spec.getEnding());
        if (endingSource != null) source = endingSource;
        effect.clearAudioEffect();
        player.setMediaSource(source, startPositionMs);
        preload.start(player, item);
        return true;
    }

    @Override
    public boolean supportsCurrentSubtitleText(TrackSelectionOverride selection) {
        return session.libassSubtitleController().supportsCurrentSubtitleText(selection, session.subtitleTranscriptSession());
    }

    @Override
    public String getCurrentSubtitleText(TrackSelectionOverride selection) {
        return session.libassSubtitleController().getCurrentSubtitleText(selection, session.subtitleTranscriptSession());
    }

    @Override
    public boolean supportsBitmapSubtitleOutput() {
        return true;
    }

    @Override
    public Runnable observeBitmapSubtitleOutput(TrackSelectionOverride selection, Consumer<CueGroup> listener) {
        if (getSubtitleSelectionState().isActiveSecondary(selection)) {
            SecondaryTextOutput output = session.secondaryTextOutput();
            SecondaryTextOutput.Listener observer = listener::accept;
            output.addListener(observer);
            return () -> output.removeListener(observer);
        }
        ExoPlayer player = session.player();
        Player.Listener observer = new Player.Listener() {
            @Override
            public void onCues(@NonNull CueGroup cueGroup) {
                listener.accept(cueGroup);
            }
        };
        player.addListener(observer);
        listener.accept(player.getCurrentCues());
        return () -> player.removeListener(observer);
    }

    @Nullable
    @Override
    public Uri getExternalSubtitleUri(TrackSelectionOverride selection) {
        Format format = selection.mediaTrackGroup.getFormat(selection.trackIndices.get(0));
        MediaItem.SubtitleConfiguration source = session.subtitleTranscriptSession().getExternalSubtitle(format);
        return source == null ? null : source.uri;
    }

    @Override
    public int getMatroskaSubtitleTrackNumber(TrackSelectionOverride selection) {
        return session.libassSubtitleController().getMatroskaSubtitleTrackNumber(selection, session.subtitleTranscriptSession());
    }

    @Override
    public SubtitleAddition addSubtitle(Sub sub, Consumer<Boolean> onCompleted) {
        int state = player.getPlaybackState();
        if (navigation.isStarted() || (state != Player.STATE_READY && state != Player.STATE_BUFFERING)) return SubtitleAddition.REJECTED;
        return switch (player.getSideloadedSubtitleSupport()) {
            case DYNAMIC_ADDITION -> addSideloadedSubtitle(sub, onCompleted);
            case MEDIA_ITEM_CONFIGURATION -> SubtitleAddition.MEDIA_ITEM_CONFIGURATION;
            case UNAVAILABLE -> SubtitleAddition.REJECTED;
        };
    }

    private SubtitleAddition addSideloadedSubtitle(Sub sub, Consumer<Boolean> onCompleted) {
        MediaItem.SubtitleConfiguration subtitle = MediaItemFactory.buildSubConfig(sub, C.SELECTION_FLAG_AUTOSELECT);
        return player.addSideloadedSubtitle(subtitle, true, true, group -> onCompleted.accept(group != null)) ? SubtitleAddition.SUBMITTED : SubtitleAddition.REJECTED;
    }

    @Override
    public void cancelPendingSubtitleSelection() {
        player.cancelPendingSideloadedSubtitleSelection();
    }

    @Override
    public boolean canAddTranslatedSubtitle() {
        int state = player.getPlaybackState();
        return !navigation.isStarted() && (state == Player.STATE_READY || state == Player.STATE_BUFFERING) && player.isCurrentMediaItemSeekable() && !player.isCurrentMediaItemLive() && player.canAddSideloadedSubtitle();
    }

    @Override
    public boolean addTranslatedSubtitle(MediaItem.SubtitleConfiguration subtitle, Consumer<@NullableType TrackSelectionOverride> onCompleted) {
        return player.addSideloadedSubtitle(subtitle, false, group -> onCompleted.accept(group == null ? null : new TrackSelectionOverride(group, 0)));
    }

    @Override
    public void setEnding(long endingMs) {
        if (endingSource != null) endingSource.setEndTrimDurationMs(endingMs);
        preloadQueue.setEndTrimDurationMs(endingMs);
    }

    @Override
    public boolean isEndingManaged() {
        return endingSource != null && endingSource.isEndTrimActive();
    }

    @Override
    public long getOriginalDurationMs() {
        return endingSource == null ? C.TIME_UNSET : endingSource.getOriginalDurationMs();
    }

    @Override
    public boolean preload(PlaySpec spec, long startPositionMs, Runnable onError) {
        if (navigation.isStarted() || player.getMediaItemCount() == 0 || player.getPlaybackState() == Player.STATE_IDLE || player.isCurrentMediaItemLive()) return false;
        MediaItem item = MediaItemFactory.from(spec);
        if (IsoDiscPreparation.isIso(item)) return false;
        preloadQueue.expect(item);
        preloadSpec = spec;
        session.preload(item, startPositionMs, source -> onPreloadReady(item, source, startPositionMs), () -> onPreloadError(item, onError));
        return true;
    }

    private void onPreloadReady(MediaItem item, MediaSource source, long startPositionMs) {
        if (preloadQueue.isExpected(item)) preloadQueue.enqueue(item, source, startPositionMs, preloadSpec.getEnding());
    }

    private void onPreloadError(MediaItem item, Runnable onError) {
        if (!preloadQueue.isExpected(item)) return;
        clearPreload();
        onError.run();
    }

    @Override
    public boolean seekToNext() {
        return preloadQueue.seekToNext();
    }

    public boolean updatePreloadedStartPosition(long positionMs) {
        return preloadQueue.setDefaultPositionMs(positionMs);
    }

    @Override
    @Nullable
    public PlaySpec consumePreload(MediaItem item) {
        EndTrimMediaSource consumed = preloadQueue.consume(item);
        if (consumed == null) return null;
        PlaySpec spec = preloadSpec;
        cancelPendingSubtitleSelection();
        endingSource = consumed;
        preloadSpec = null;
        session.detachPreload();
        prepareForNewMedia();
        effect.applyAudioEffect();
        preload.start(player, item);
        int index = player.getCurrentMediaItemIndex();
        if (index > 0) player.removeMediaItems(0, index);
        return spec;
    }

    @Override
    public void clearPreload() {
        clearPreloadQueue();
        session.clearPreload();
    }

    @Override
    public void onTrackRestoreRequested() {
        session.onTrackRestoreRequested();
    }

    private void clearPreloadQueue() {
        preloadSpec = null;
        preloadQueue.clear();
    }

    @Override
    public void bindPlayerView(PlayerView playerView) {
        playerView.setBackendPlayer(player);
        subtitles.bindPlayerView(playerView);
    }

    @Override
    public void applySubtitleStyle() {
        subtitles.applySubtitleStyle();
    }

    @Override
    public void setSubtitleOutputVisibility(boolean primaryVisible, boolean secondaryVisible) {
        subtitles.setSubtitleOutputVisibility(primaryVisible, secondaryVisible);
    }

    @Override
    public SubtitleSelectionState getSubtitleSelectionState() {
        return subtitles.getSubtitleSelectionState();
    }

    @Override
    public SubtitleContent getSubtitleContent(TrackSelectionOverride selection) {
        return session.libassSubtitleController().getSubtitleContent(selection, session.subtitleTranscriptSession());
    }

    @Override
    public SubtitleOffsets getSubtitleOffsets() {
        return player.getSubtitleOffsets();
    }

    @Override
    public void setSubtitleOffsets(SubtitleOffsets offsets) {
        player.setSubtitleOffsets(offsets);
    }

    @Override
    public boolean supportsSubtitleOffsets() {
        return true;
    }

    @Override
    public boolean supportsSubtitleTranscript() {
        return true;
    }

    @Override
    public void setSubtitleContentEnabled(boolean enabled) {
        session.subtitleTranscriptSession().setContentEnabled(enabled);
    }

    @Override
    public boolean canRetrySubtitleContent(Format format) {
        return session.subtitleTranscriptSession().canRetryContent(format);
    }

    @Override
    public void retrySubtitleContent(Format format) {
        session.subtitleTranscriptSession().retryContent(format);
    }

    @Override
    public void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        subtitles.setSecondarySubtitleSelection(selection);
    }

    @Override
    public void restoreSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        subtitles.restoreSecondarySubtitleSelection(selection);
    }

    @Override
    public void stop() {
        cancelPendingSubtitleSelection();
        clearPreload();
        preload.stop();
        if (navigation.isStarted()) navigation.close();
        player.stop();
    }

    @Override
    public String getErrorMessage(PlaybackException e) {
        return provider.get(e);
    }

    @Override
    public ErrorAction handleError(PlaybackException e) {
        return switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> seekToDefaultPosition();
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> ErrorAction.REFRESH;
            default -> ErrorAction.FATAL;
        };
    }

    private ErrorAction seekToDefaultPosition() {
        player.seekToDefaultPosition();
        player.prepare();
        return ErrorAction.RECOVERED;
    }
}
