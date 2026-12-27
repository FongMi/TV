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
import androidx.media3.common.text.SubtitleSelection.PrimaryResult;
import androidx.media3.common.Tracks;
import androidx.media3.common.audio.BufferedPlaybackPcmCapture;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.common.util.Consumer;
import androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LiveWindowRecovery;
import androidx.media3.exoplayer.analytics.ActivePlaybackResources;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.CapturingAudioProcessor;
import androidx.media3.exoplayer.iso.IsoDiscPreparation;
import androidx.media3.exoplayer.iso.IsoNavigationPlayerController;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MediaSource.SideloadedSubtitleSupport;
import androidx.media3.exoplayer.source.preload.PreloadedMediaItemQueue;
import androidx.media3.exoplayer.text.SubtitleTrackInfo;
import androidx.media3.exoplayer.util.EventLogger;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.libass.LibassPlayerViewController.SubtitleDragTarget;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.audio.RealtimeAudioTranslation;
import com.fongmi.android.tv.player.effect.PlayerEffect;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.OutputSetting;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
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
    private final AudioSubtitleTranslation audioTranslation;
    private final CapturingAudioProcessor translationTap;
    private final IsoNavigationPlayerController navigation;
    private final ActivePlaybackResources playbackResources = new ActivePlaybackResources(this::onAudioOutputChanged);
    private final Runnable updateLog = this::updateEventLogger;
    private final Runnable logListener = () -> App.post(updateLog);
    @Nullable private Runnable audioOutputListener;
    private EventLogger eventLogger;

    public ExoPlayerEngine(Player.Listener listener, boolean deinterlacingEnabled) {
        this(listener, RealtimeAudioTranslation::openSocket, deinterlacingEnabled);
    }

    ExoPlayerEngine(Player.Listener listener, WebSocket.Factory translationSocket, boolean deinterlacingEnabled) {
        this.effect = new ExoPlayerEffect();
        PriorityTaskManager priorityTaskManager = new PriorityTaskManager();
        this.preload = new ExoDiskPreload(priorityTaskManager);
        this.provider = new ExoErrorMessageProvider();
        this.translationTap = new CapturingAudioProcessor(effect.getAudioProcessor());
        this.session = new ExoPlayerSession(translationTap, priorityTaskManager, deinterlacingEnabled);
        this.player = session.player();
        this.translationTap.bindToPlayer(player);
        this.audioTranslation = new AudioSubtitleTranslation(player, new BufferedPlaybackPcmCapture(translationTap), translationSocket, this::getAudioTranslationOutputError);
        this.navigation = new IsoNavigationPlayerController(player);
        this.subtitles = new ExoSubtitleController(session, navigation.getPlayer());
        this.navigation.getPlayer().addListener(listener);
        this.player.addAnalyticsListener(this);
        this.player.addAnalyticsListener(playbackResources);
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
        return !isDeinterlacingEnabled() && !session.hasPlaybackSettingsChanged();
    }

    public boolean isDeinterlacingEnabled() {
        return session.decoderManager().isMpeg2DeinterlacingEnabled();
    }

    public void setDeinterlacingEnabled(boolean enabled) {
        session.decoderManager().setMpeg2DeinterlacingEnabled(enabled);
    }

    public boolean canEnableDeinterlacing() {
        return session.decoderManager().supportsMpeg2Deinterlacing();
    }

    @Override
    public ListenableFuture<Boolean> setDolbyVisionOutputPolicy(@DolbyVisionOutputPolicy.Mode int policy) {
        session.setDolbyVisionOutputPolicy(policy);
        return Futures.immediateFuture(false);
    }

    @Override
    public ListenableFuture<Void> setAudioPassThrough(boolean enabled) {
        session.setAudioPassThrough(enabled);
        return Futures.immediateVoidFuture();
    }

    public void updatePreloadAudioPreference() {
        session.updatePreloadAudioPreference();
    }

    public void setTunnelingEnabled(boolean enabled) {
        session.setTunnelingEnabled(enabled);
    }

    public boolean canRetryAfterTunnelingChange(@Nullable PlaybackException error, boolean enabled) {
        return session.decoderManager().canRetryAfterTunnelingChange(error, enabled);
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
        return ExoPlaybackLog.snapshot(playbackResources);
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
        player.removeAnalyticsListener(playbackResources);
        playbackResources.clear();
        preload.release();
        effect.release();
        navigation.close();
        session.release();
    }

    @Override
    public List<DecoderMode> getAvailableDecoderModes(@C.TrackType int trackType) {
        return session.decoderManager().getAvailableDecoderModes(App.get(), trackType);
    }

    @Override
    @Nullable
    public DecoderMode getDecoderMode(@C.TrackType int trackType) {
        return session.decoderManager().getDecoderMode(trackType);
    }

    @Override
    public void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
        session.decoderManager().setDecoderMode(trackType, mode);
    }

    @Override
    public List<String> getDecoderNames(@C.TrackType int trackType) {
        return session.decoderManager().getDecoderNames(App.get(), trackType);
    }

    @Override
    public void setPreferredDecoderName(@C.TrackType int trackType, String name) {
        session.decoderManager().setPreferredDecoderName(trackType, name);
    }

    @Override
    public boolean canRetryAfterDecoderNameChange(@Nullable PlaybackException error, @C.TrackType int trackType) {
        return session.decoderManager().canRetryAfterDecoderNameChange(error, trackType);
    }

    @Override
    public boolean canRetryAfterDecoderChange(@Nullable PlaybackException error, @C.TrackType int trackType, DecoderMode mode) {
        return session.decoderManager().canRetryWithDecoderMode(error, trackType, mode);
    }

    @Override
    public void prepareForNewMedia() {
        setDeinterlacingEnabled(false);
        subtitles.prepareForNewMedia();
    }

    @Override
    public boolean setMediaItem(PlaySpec spec, long startPositionMs) {
        cancelPendingSubtitleSelection();
        MediaItem item = MediaItemFactory.from(spec);
        MediaSource source = navigation.prepareMediaSource(App.get(),
                session.createMediaSource(item), ExoMediaSourceFactory.createDataSourceFactory(spec.getHeaders(), spec.getAuth()));
        if (source == null) return false;
        effect.clearAudioEffect();
        session.nextPreload().setPlaybackSource(source, startPositionMs, spec.getEnding(), !IsoDiscPreparation.isIso(item));
        preload.start(player, item);
        return true;
    }

    @Nullable
    @Override
    public SubtitleTrackInfo getSubtitleTrackInfo(TrackSelectionOverride selection) {
        return session.libassSubtitleController().getSubtitleTrackInfo(selection, session.subtitleTranscriptSession());
    }

    @Override
    public SubtitleTrackInfo.LiveOutput getSubtitleLiveOutput(TrackSelectionOverride selection) {
        return session.libassSubtitleController().getSubtitleLiveOutput(selection, session.subtitleTranscriptSession());
    }

    @Override
    public Runnable observeSubtitleText(TrackSelectionOverride selection, Consumer<String> listener) {
        return session.libassSubtitleController().observeSubtitleText(selection, session.subtitleTranscriptSession(), listener);
    }

    @Override
    public long getCurrentSubtitleEndTimeUs(TrackSelectionOverride selection, String text) {
        return session.libassSubtitleController().getCurrentSubtitleEndTimeUs(selection, session.subtitleTranscriptSession(), text);
    }

    @Override
    public Runnable observeBitmapSubtitleOutput(TrackSelectionOverride selection, Consumer<CueGroup> listener) {
        return session.libassSubtitleController().observeBitmapSubtitleOutput(selection, listener);
    }

    @Nullable
    @Override
    public Uri getExternalSubtitleUri(TrackSelectionOverride selection) {
        return session.subtitleTranscriptSession().getExternalSubtitleUri(selection);
    }

    @Override
    public SideloadedSubtitleSupport getSubtitleAdditionSupport(boolean select) {
        return navigation.getSubtitleAdditionSupport(select);
    }

    @Override
    public boolean addSubtitleTrack(MediaItem.SubtitleConfiguration subtitle, boolean select, java.util.function.Consumer<@org.jspecify.annotations.Nullable TrackSelectionOverride> onCompleted) {
        return navigation.addSubtitleTrack(subtitle, select, onCompleted);
    }

    @Override
    public void cancelPendingSubtitleSelection() {
        player.cancelPendingSideloadedSubtitleSelection();
    }

    @Override
    public void setEnding(long endingMs) {
        session.nextPreload().setEndTrimDurationMs(endingMs);
        setCurrentEnding(endingMs);
    }

    @Override
    public void setCurrentEnding(long endingMs) {
        session.nextPreload().setCurrentEndTrimDurationMs(endingMs);
    }

    @Override
    public boolean isEndingManaged() {
        return session.nextPreload().isCurrentEndTrimActive();
    }

    @Override
    public long getOriginalDurationMs() {
        return session.nextPreload().getCurrentOriginalDurationMs();
    }

    @Override
    public boolean preload(PlaySpec spec, long startPositionMs, Runnable onError) {
        MediaItem item = MediaItemFactory.from(spec);
        if (!navigation.canPreload(item)) return false;
        session.preload(item, startPositionMs, spec.getEnding(), () -> navigation.canPreload(item), onError);
        return true;
    }

    @Override
    public boolean seekToNext() {
        return session.nextPreload().seekToNext();
    }

    @Override
    public boolean updatePreloadedStartPosition(long positionMs) {
        return session.nextPreload().setDefaultPositionMs(positionMs);
    }

    @Override
    public void consumePreload(Player.PositionInfo previousPosition, Player.PositionInfo position, Runnable onPromoted, Consumer<PreloadTransition> onPrepared) {
        PreloadedMediaItemQueue.Transition transition = session.nextPreload().consume(previousPosition, position);
        if (transition == null) return;
        try {
            onPromoted.run();
            prepareForNewMedia();
            effect.applyAudioEffect();
            preload.start(player, transition.source.getMediaItem());
            onPrepared.accept(new PreloadTransition(transition.previousPositionMs, transition.previousDurationMs));
        } finally {
            transition.removePreviousMediaItem();
        }
    }

    @Override
    public void clearPreload() {
        session.clearPreload();
    }

    @Override
    public void onTrackRestoreRequested() {
        session.onTrackRestoreRequested();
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

    @Nullable
    public SubtitleDragTarget getSubtitleDragTarget(PlayerView view, float x, float y, float reach) {
        return subtitles.getSubtitleDragTarget(view, x, y, reach);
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
    public PrimaryResult setPrimarySubtitleSelection(TrackSelectionOverride selection) {
        return subtitles.setPrimarySubtitleSelection(selection);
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
        var verification = SabrSource.verificationError(e);
        if (verification != null) {
            if (eventLogger != null) Log.i("TV-Playback", "event=youtubeVerification status=" + (verification.isRequired() ? "required" : "pending") + " positionMs=" + player.getCurrentPosition());
            return ErrorAction.FATAL;
        }
        if (LiveWindowRecovery.maybeRecover(player, e)) return ErrorAction.RECOVERED;
        return e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ? ErrorAction.REFRESH : ErrorAction.FATAL;
    }
}
