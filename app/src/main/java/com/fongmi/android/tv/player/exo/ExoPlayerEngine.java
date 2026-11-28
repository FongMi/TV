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
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.iso.IsoDiscPreparation;
import androidx.media3.exoplayer.iso.IsoNavigationPlayerController;
import androidx.media3.exoplayer.source.DefaultPositionMediaSource;
import androidx.media3.exoplayer.source.EndTrimMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.util.EventLogger;
import androidx.media3.ui.PlayerView;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.audio.RealtimeAudioTranslation;
import com.fongmi.android.tv.player.effect.PlayerEffect;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.OutputSetting;
import com.google.gson.JsonObject;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.WebSocket;

public class ExoPlayerEngine implements PlayerEngine, AnalyticsListener {

    private final ExoErrorMessageProvider provider;
    private final ExoSubtitleController subtitles;
    private final ExoPlayerSession session;
    private final ExoPlayerEffect effect;
    private final ExoDiskPreload preload;
    private final ExoPlayer player;
    private final AudioSubtitleTranslation audioTranslation;
    private final IsoNavigationPlayerController navigation;
    private final ExoPlaybackLog playbackLog = new ExoPlaybackLog();
    private final Runnable updateLog = this::updateEventLogger;
    private final Runnable logListener = () -> App.post(updateLog);
    @Nullable private Runnable audioOutputListener;
    private EventLogger eventLogger;
    private PlaySpec spec;
    private PlaySpec preloadSpec;
    private MediaItem preloadItem;
    private boolean preloadAttached;
    private EndTrimMediaSource endingSource;
    private EndTrimMediaSource preloadEndingSource;
    private Map<Uri, SubtitleFileVersion> subtitleVersions = new HashMap<>();
    private Map<Uri, SubtitleFileVersion> preloadSubtitleVersions = new HashMap<>();
    @Nullable private String pendingSubtitleId;

    public ExoPlayerEngine(Player.Listener listener) {
        this(listener, RealtimeAudioTranslation::openSocket);
    }

    ExoPlayerEngine(Player.Listener listener, WebSocket.Factory translationSocket) {
        this.effect = new ExoPlayerEffect();
        this.preload = new ExoDiskPreload();
        this.provider = new ExoErrorMessageProvider();
        PcmSubtitleTap translationTap = new PcmSubtitleTap(effect.getAudioProcessor());
        this.session = new ExoPlayerSession(translationTap);
        this.player = session.player();
        this.audioTranslation = new AudioSubtitleTranslation(player, translationTap, translationSocket, this::getAudioTranslationOutputError);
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
        if (enabled) audioTranslation.onTunnelingEnabled();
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
        if (OutputSetting.isTunnelingEnabled()) return R.string.audio_translation_tunneling;
        return switch (player.getAudioProcessingSupport()) {
            case ExoPlayer.AUDIO_PROCESSING_SUPPORTED -> 0;
            case ExoPlayer.AUDIO_PROCESSING_UNAVAILABLE -> AudioSubtitleTranslation.OUTPUT_PENDING;
            case ExoPlayer.AUDIO_PROCESSING_UNSUPPORTED_PASSTHROUGH -> R.string.audio_translation_passthrough;
            default -> R.string.audio_translation_pcm;
        };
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
        clearPreload();
        session.setDecoderMode(trackType, androidx.media3.exoplayer.DecoderMode.fromCommonDecoderMode(mode));
    }

    @Override
    public void prepareForNewMedia() {
        subtitles.prepareForNewMedia();
    }

    @Override
    public boolean setMediaItem(PlaySpec spec, long startPositionMs) {
        cancelPendingSubtitleSelection();
        this.spec = spec;
        session.libassSubtitleController().clearPendingTrackSelections();
        session.clearPreloadAudioPreference();
        clearPreloadQueue();
        MediaItem item = MediaItemFactory.from(this.spec);
        MediaSource source = navigation.prepareMediaSource(App.get(),
                session.createMediaSource(item), ExoMediaSourceFactory.createDataSourceFactory(this.spec.getHeaders(), this.spec.getAuth()));
        if (source == null) return false;
        subtitleVersions = readSubtitleVersions(item);
        endingSource = IsoDiscPreparation.isIso(item) ? null : new EndTrimMediaSource(source, this.spec.getEnding());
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
    public boolean addSubtitle(Sub sub) {
        EndTrimMediaSource source = endingSource;
        if (source == null || navigation.isStarted() || player.isCurrentMediaItemLive()) return false;
        int state = player.getPlaybackState();
        if (state != Player.STATE_READY && state != Player.STATE_BUFFERING) return false;
        MediaItem.SubtitleConfiguration subtitle = MediaItemFactory.buildSubConfig(sub, C.SELECTION_FLAG_AUTOSELECT);
        SubtitleFileVersion version = readSubtitleVersion(subtitle.uri);
        SubtitleFileVersion previousVersion = subtitleVersions.get(subtitle.uri);
        if (previousVersion != null && !previousVersion.equals(version)) return false;
        if (selectSideloadedSubtitle(player.getCurrentTracks(), subtitle.id)) return true;
        if (!source.addSideloadedSubtitle(subtitle)) return false;
        if (version != null) subtitleVersions.put(subtitle.uri, version);
        pendingSubtitleId = subtitle.id;
        return true;
    }

    private Map<Uri, SubtitleFileVersion> readSubtitleVersions(MediaItem item) {
        Map<Uri, SubtitleFileVersion> versions = new HashMap<>();
        if (item.localConfiguration == null) return versions;
        for (MediaItem.SubtitleConfiguration subtitle : item.localConfiguration.subtitleConfigurations) {
            SubtitleFileVersion version = readSubtitleVersion(subtitle.uri);
            if (version != null) versions.put(subtitle.uri, version);
        }
        return versions;
    }

    @Nullable
    private SubtitleFileVersion readSubtitleVersion(Uri uri) {
        if (!"file".equals(uri.getScheme())) return null;
        String path = uri.getPath();
        if (path == null) return null;
        File file = new File(path);
        return new SubtitleFileVersion(file.lastModified(), file.length());
    }

    @Override
    public void cancelPendingSubtitleSelection() {
        pendingSubtitleId = null;
    }

    @Override
    public void selectPendingSubtitle(Tracks tracks) {
        if (pendingSubtitleId != null) selectSideloadedSubtitle(tracks, pendingSubtitleId);
    }

    private boolean selectSideloadedSubtitle(Tracks tracks, String id) {
        Tracks.Group group = findSideloadedSubtitle(tracks, id);
        if (group == null) return false;
        cancelPendingSubtitleSelection();
        if (group.isTrackSupported(0)) selectSubtitleTrack(group);
        return true;
    }

    @Nullable
    private Tracks.Group findSideloadedSubtitle(Tracks tracks, String id) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT || group.length != 1) continue;
            String formatId = group.getTrackFormat(0).id;
            if (formatId != null && (formatId.equals(id) || formatId.endsWith(":" + id))) return group;
        }
        return null;
    }

    private void selectSubtitleTrack(Tracks.Group group) {
        TrackSelectionOverride selection = new TrackSelectionOverride(group.getMediaTrackGroup(), 0);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(selection).build());
    }

    @Override
    public boolean canAddTranslatedSubtitle() {
        int state = player.getPlaybackState();
        return spec != null && !navigation.isStarted() && (state == Player.STATE_READY || state == Player.STATE_BUFFERING) && player.isCurrentMediaItemSeekable() && !player.isCurrentMediaItemLive() && ConcatenatingUrl.parse(spec.getUrl()).isEmpty();
    }

    @Override
    public boolean addTranslatedSubtitle(PlaySpec spec, MediaItem.SubtitleConfiguration subtitle) {
        long positionMs = player.getCurrentPosition();
        if (!session.libassSubtitleController().replaceSourcePreservingTrackSelections(() -> setMediaItem(spec, positionMs))) return false;
        player.prepare();
        return true;
    }

    @Override
    public void setEnding(long endingMs) {
        if (spec != null) spec.setEnding(endingMs);
        if (preloadSpec != null) preloadSpec.setEnding(endingMs);
        if (endingSource != null) endingSource.setEndTrimDurationMs(endingMs);
        if (preloadEndingSource != null) preloadEndingSource.setEndTrimDurationMs(endingMs);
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
        clearPreload();
        preloadSpec = spec;
        preloadItem = item;
        preloadSubtitleVersions = readSubtitleVersions(item);
        session.preload(item, startPositionMs, () -> onPreloadReady(item, spec, startPositionMs), () -> onPreloadError(item, onError));
        return true;
    }

    private void onPreloadReady(MediaItem item, PlaySpec spec, long startPositionMs) {
        if (preloadItem != item || preloadAttached || player.getPlaybackState() == Player.STATE_IDLE || player.getPlaybackState() == Player.STATE_ENDED) return;
        preloadAttached = true;
        preloadEndingSource = new EndTrimMediaSource(session.createMediaSource(item), spec.getEnding());
        player.addMediaSource(new DefaultPositionMediaSource(preloadEndingSource, startPositionMs));
    }

    private void onPreloadError(MediaItem item, Runnable onError) {
        if (preloadItem != item) return;
        clearPreload();
        onError.run();
    }

    @Override
    public boolean seekToNext() {
        int index = player.getCurrentMediaItemIndex() + 1;
        if (!preloadAttached || preloadItem == null || index >= player.getMediaItemCount() || !preloadItem.equals(player.getMediaItemAt(index))) return false;
        player.seekToPreloadedMediaItem(index, session.getPreloadStartPositionMs());
        return true;
    }

    @Override
    @Nullable
    public PlaySpec consumePreload(MediaItem item) {
        if (!preloadAttached || player.getCurrentMediaItemIndex() <= 0 || preloadItem == null || !preloadItem.equals(item)) return null;
        spec = preloadSpec;
        cancelPendingSubtitleSelection();
        endingSource = preloadEndingSource;
        subtitleVersions = preloadSubtitleVersions;
        preloadSubtitleVersions = new HashMap<>();
        preloadEndingSource = null;
        preloadSpec = null;
        preloadItem = null;
        preloadAttached = false;
        session.clearPreload();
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
        preloadSubtitleVersions.clear();
        preloadEndingSource = null;
        preloadSpec = null;
        preloadItem = null;
        preloadAttached = false;
        int index = player.getCurrentMediaItemIndex() + 1;
        if (index < player.getMediaItemCount()) player.removeMediaItems(index, player.getMediaItemCount());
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
        subtitleVersions.clear();
        clearPreloadQueue();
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

    private record SubtitleFileVersion(long modified, long length) {
    }
}
