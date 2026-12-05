package com.fongmi.android.tv.player.exo;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PriorityTaskManager;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.Consumer;
import androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController;
import androidx.media3.exoplayer.DecoderManager;
import androidx.media3.exoplayer.DecoderMode;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.libass.LibassConfiguration;
import androidx.media3.exoplayer.libass.LibassPlaybackSession;
import androidx.media3.exoplayer.libass.LibassSubtitleController;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager;
import androidx.media3.exoplayer.source.preload.PreloadException;
import androidx.media3.exoplayer.source.preload.PreloadManagerListener;
import androidx.media3.exoplayer.text.SecondaryTextOutput;
import androidx.media3.exoplayer.text.SubtitleTranscriptSession;
import androidx.media3.exoplayer.trackselection.DecodeTrackSelector;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;
import androidx.media3.exoplayer.trackselection.SecondaryTextTrackSelector;
import androidx.media3.exoplayer.trackselection.TrackSelectionUtil;
import androidx.media3.exoplayer.trackselection.TrackSelector;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.player.subtitle.ExternalFont;
import com.fongmi.android.tv.player.subtitle.SubtitleFileContent;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.setting.SubtitleSetting;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

final class ExoPlayerSession {

    private static final String TAG = ExoPlayerSession.class.getSimpleName();
    private static final int MAX_PRELOAD_BUFFER_BYTES = 64 * 1024 * 1024;
    private static final int LIBASS_MAX_RENDER_PIXELS = 1920 * 1080;
    private static final int LIBASS_MAX_BITMAP_CACHE_SIZE_MB = 48;
    private static final int LIBASS_MAX_GLYPH_COUNT = 4096;
    private static final long PRELOAD_DURATION_MS = 10_000;

    private final DecoderManager decoderManager;
    private final LibassSubtitleController libassSubtitleController;
    private final LibassPlaybackSession libassPlaybackSession;
    private final SecondaryTextOutput secondaryTextOutput;
    private final SubtitleTranscriptSession subtitleTranscriptSession;
    private final DefaultPreloadManager preloadManager;
    private final AtomicReference<AudioPreloadPreference> preloadAudioPreference = new AtomicReference<>();
    private final List<EpisodeTrackSelector> trackSelectors = new ArrayList<>(2);
    private boolean audioPassThrough;
    private @DolbyVisionOutputPolicy.Mode int dolbyVisionOutputPolicy;
    private final boolean decoderPrewarmingEnabled;
    private final int initialMotionFps;
    private final ExoPlayer player;
    private final FfmpegMotionInterpolationController motionController;

    @Nullable
    private PreloadRequest preloadRequest;

    ExoPlayerSession(AudioProcessor audioProcessor, PriorityTaskManager priorityTaskManager) {
        this.audioPassThrough = OutputSetting.isAudioPassThrough();
        this.dolbyVisionOutputPolicy = OutputSetting.getDolbyVisionOutputPolicy();
        this.initialMotionFps = OutputSetting.getMotionFps();
        this.decoderPrewarmingEnabled = PreloadSetting.shouldPrewarmDecoder();
        DecoderMode audioMode = DecoderMode.fromCommonDecoderMode(PlayerSetting.getDecoderMode(PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_AUDIO));
        DecoderMode videoMode = DecoderMode.fromCommonDecoderMode(PlayerSetting.getDecoderMode(PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_VIDEO));
        this.decoderManager = new DecoderManager(audioMode, videoMode);
        TrackSelector.Factory decodeTrackSelectorFactory = context -> createTrackSelector();
        SecondaryTextTrackSelector.Factory secondaryTextTrackSelectorFactory = new SecondaryTextTrackSelector.Factory(decodeTrackSelectorFactory);
        this.secondaryTextOutput = new SecondaryTextOutput();
        this.libassPlaybackSession = createLibassPlaybackSession();
        this.subtitleTranscriptSession = new SubtitleTranscriptSession();
        this.subtitleTranscriptSession.setLoader(new SubtitleFileContent());
        DefaultPreloadManager.Builder builder = createPreloadManagerBuilder(audioProcessor, secondaryTextTrackSelectorFactory, secondaryTextOutput);
        this.preloadManager = builder.build();
        this.preloadManager.addListener(new PreloadListener());
        this.player = ExoUtil.buildPlayer(builder, priorityTaskManager);
        this.motionController = new FfmpegMotionInterpolationController(player);
        this.subtitleTranscriptSession.setPlayer(player);
        this.decoderManager.attach(player);
        this.libassSubtitleController = new LibassSubtitleController(player, libassPlaybackSession, secondaryTextTrackSelectorFactory, secondaryTextOutput, this::canAutoSelectSubtitle);
    }

    private boolean canAutoSelectSubtitle(Format format) {
        MediaItem.SubtitleConfiguration subtitle = subtitleTranscriptSession.getExternalSubtitle(format);
        return subtitle == null || !SubtitleTranslation.isTranslated(subtitle.id);
    }

    ExoPlayer player() {
        return player;
    }

    FfmpegMotionInterpolationController motionController() {
        return motionController;
    }

    LibassPlaybackSession libassPlaybackSession() {
        return libassPlaybackSession;
    }

    SubtitleTranscriptSession subtitleTranscriptSession() {
        return subtitleTranscriptSession;
    }

    SecondaryTextOutput secondaryTextOutput() {
        return secondaryTextOutput;
    }

    LibassSubtitleController libassSubtitleController() {
        return libassSubtitleController;
    }

    boolean hasSettingsChanged() {
        return hasPlaybackSettingsChanged() || decoderPrewarmingEnabled != PreloadSetting.shouldPrewarmDecoder();
    }

    boolean hasPlaybackSettingsChanged() {
        boolean outputChanged = isTunnelingEnabled() != OutputSetting.isTunnelingEnabled() || audioPassThrough != OutputSetting.isAudioPassThrough() || dolbyVisionOutputPolicy != OutputSetting.getDolbyVisionOutputPolicy();
        return outputChanged || getConfiguredMotionFps() != OutputSetting.getMotionFps();
    }

    void setDolbyVisionOutputPolicy(@DolbyVisionOutputPolicy.Mode int policy) {
        if (dolbyVisionOutputPolicy == policy) return;
        preloadManager.setDolbyVisionOutputPolicy(policy);
        player.setDolbyVisionOutputPolicy(policy);
        dolbyVisionOutputPolicy = policy;
    }

    void setAudioPassThrough(boolean enabled) {
        if (audioPassThrough == enabled) return;
        preloadManager.setAudioPassthroughEnabled(enabled);
        player.setAudioPassthroughEnabled(enabled);
        audioPassThrough = enabled;
    }

    void setTunnelingEnabled(boolean enabled) {
        for (DecodeTrackSelector selector : trackSelectors) selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(enabled));
    }

    private boolean isTunnelingEnabled() {
        return ((DefaultTrackSelector.Parameters) player.getTrackSelectionParameters()).tunnelingEnabled;
    }

    private DecodeTrackSelector createTrackSelector() {
        EpisodeTrackSelector selector = new EpisodeTrackSelector();
        decoderManager.registerTrackSelector(selector);
        ExoUtil.configureTrackSelector(selector);
        trackSelectors.add(selector);
        return selector;
    }

    private int getConfiguredMotionFps() {
        return motionController.isSupported() ? motionController.getTargetFps() : initialMotionFps;
    }

    @Nullable
    DecoderMode decoderMode(@C.TrackType int trackType) {
        return switch (trackType) {
            case C.TRACK_TYPE_AUDIO -> decoderManager.getAudioMode();
            case C.TRACK_TYPE_VIDEO -> decoderManager.getVideoMode();
            default -> null;
        };
    }

    void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
        if (trackType == C.TRACK_TYPE_AUDIO) decoderManager.selectAudioDecoder(mode);
        else if (trackType == C.TRACK_TYPE_VIDEO) decoderManager.selectVideoDecoder(mode);
    }

    void preload(MediaItem mediaItem, long startPositionMs, Consumer<MediaSource> onReady, Runnable onError) {
        PreloadRequest request = new PreloadRequest(mediaItem, Math.max(0, startPositionMs), onReady, onError);
        clearPreload();
        preloadAudioPreference.set(findAudioPreference(mediaItem));
        preloadRequest = request;
        libassPlaybackSession.setPreloadMediaItem(mediaItem);
        subtitleTranscriptSession.setPreloadMediaItem(mediaItem);
        preloadManager.add(request.mediaItem(), 0);
        preloadManager.invalidate();
    }

    void updatePreloadAudioPreference() {
        PreloadRequest request = preloadRequest;
        if (request == null) return;
        preloadAudioPreference.set(findAudioPreference(request.mediaItem()));
        for (EpisodeTrackSelector selector : trackSelectors) selector.invalidateEpisodeSelection();
    }

    @Nullable
    private AudioPreloadPreference findAudioPreference(MediaItem mediaItem) {
        Track track = Track.find(mediaItem.mediaId).stream().filter(item -> item.getType() == C.TRACK_TYPE_AUDIO && !item.isSecondary()).findFirst().orElse(null);
        return track == null ? null : new AudioPreloadPreference(mediaItem.requestMetadata, track);
    }

    @Nullable
    MediaSource usePreloadedMediaSource(MediaItem mediaItem) {
        PreloadRequest request = preloadRequest;
        if (request != null && mediaItem.equals(request.mediaItem())) return preloadManager.getMediaSource(request.mediaItem());
        clearPreload();
        return null;
    }

    MediaSource createMediaSource(MediaItem mediaItem) {
        MediaSource preloaded = usePreloadedMediaSource(mediaItem);
        return preloaded != null ? preloaded
                : ExoMediaSourceFactory.supplier(libassPlaybackSession, subtitleTranscriptSession)
                .get().createMediaSource(mediaItem);
    }

    void clearPreload() {
        PreloadRequest request = preloadRequest;
        subtitleTranscriptSession.setPreloadMediaItem(null);
        libassPlaybackSession.setPreloadMediaItem(null);
        if (request == null) return;
        preloadRequest = null;
        preloadManager.remove(request.mediaItem());
    }

    void clearPreloadAudioPreference() {
        preloadAudioPreference.set(null);
    }

    void onTrackRestoreRequested() {
        AudioPreloadPreference preference = preloadAudioPreference.get();
        if (preference != null && preference.matches(player.getCurrentMediaItem())) {
            player.createMessage((type, payload) -> preloadAudioPreference.compareAndSet(preference, null)).send();
        }
    }

    void release() {
        preloadRequest = null;
        motionController.release();
        libassSubtitleController.close();
        subtitleTranscriptSession.close();
        preloadManager.release();
        decoderManager.detach();
        player.release();
        libassPlaybackSession.close();
    }

    private long getPreloadStartPositionMs() {
        return preloadRequest == null ? 0 : preloadRequest.startPositionMs();
    }

    private DefaultPreloadManager.Builder createPreloadManagerBuilder(AudioProcessor audioProcessor, SecondaryTextTrackSelector.Factory secondaryTextTrackSelectorFactory, SecondaryTextOutput secondaryTextOutput) {
        return new DefaultPreloadManager.Builder(App.get(), ignored -> DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(getPreloadStartPositionMs(), PRELOAD_DURATION_MS)).setMediaSourceFactorySupplier(ExoMediaSourceFactory.supplier(libassPlaybackSession, subtitleTranscriptSession)).setRenderersFactory(ExoUtil.buildRenderersFactory(audioProcessor, secondaryTextOutput, libassPlaybackSession, decoderManager, initialMotionFps, decoderPrewarmingEnabled)).setTrackSelectorFactory(secondaryTextTrackSelectorFactory).setLoadControl(ExoUtil.buildLoadControl(MAX_PRELOAD_BUFFER_BYTES));
    }

    private static LibassPlaybackSession createLibassPlaybackSession() {
        File fontConfig = ExternalFont.prepareAndroidFontConfig();
        String fontConfigPath = fontConfig != null && fontConfig.length() > 0 ? fontConfig.getAbsolutePath() : null;
        ExternalFont.Item font = SubtitleSetting.getFont();
        String fontFamily = font == null ? null : font.familyName();
        String fontsDirectory = ExternalFont.getDirectory().getAbsolutePath();
        LibassConfiguration configuration = new LibassConfiguration.Builder().setFontConfig(fontConfigPath).setFontsDirectory(fontsDirectory).setDefaultFontFamily(fontFamily).setMaximumRenderPixels(LIBASS_MAX_RENDER_PIXELS).setMaximumGlyphCount(LIBASS_MAX_GLYPH_COUNT).setMaximumBitmapCacheSizeMb(LIBASS_MAX_BITMAP_CACHE_SIZE_MB).build();
        return new LibassPlaybackSession(configuration);
    }

    private final class PreloadListener implements PreloadManagerListener {

        @Override
        public void onCompleted(@NonNull MediaItem mediaItem) {
            onPreloadReady(mediaItem);
        }

        @Override
        public void onPreloadPaused(@NonNull MediaItem mediaItem) {
            onPreloadReady(mediaItem);
        }

        private void onPreloadReady(MediaItem mediaItem) {
            PreloadRequest request = preloadRequest;
            if (request == null || !mediaItem.equals(request.mediaItem())) return;
            MediaSource source = preloadManager.getMediaSource(request.mediaItem());
            if (source == null) return;
            Log.d(TAG, "Preload ready");
            request.onReady().accept(source);
        }

        @Override
        public void onError(PreloadException exception) {
            PreloadRequest request = preloadRequest;
            if (request == null || !exception.mediaItem.equals(request.mediaItem())) return;
            Log.w(TAG, "Preload failed", exception);
            clearPreload();
            request.onError().run();
        }
    }

    private final class EpisodeTrackSelector extends DecodeTrackSelector {

        EpisodeTrackSelector() {
            super(App.get());
        }

        void invalidateEpisodeSelection() {
            invalidate(null);
        }

        @Override
        protected Parameters resolveParametersForSelection(MappedTrackInfo mappedTrackInfo, MediaSource.MediaPeriodId periodId, Timeline timeline, Parameters parameters) {
            AudioPreloadPreference preference = preloadAudioPreference.get();
            if (preference == null || !preference.matches(getMediaItem(periodId, timeline))) return parameters;
            Tracks tracks = TrackSelectionUtil.buildTracks(mappedTrackInfo, new ExoTrackSelection[mappedTrackInfo.getRendererCount()]);
            TrackSelectionOverride override = TrackUtil.findRestorationOverride(tracks, preference.track());
            return override == null ? parameters : parameters.buildUpon().setOverrideForType(override).build();
        }

        @Nullable
        private MediaItem getMediaItem(MediaSource.MediaPeriodId periodId, Timeline timeline) {
            int index = timeline.getIndexOfPeriod(periodId.periodUid);
            if (index == C.INDEX_UNSET) return null;
            int windowIndex = timeline.getPeriod(index, new Timeline.Period()).windowIndex;
            return timeline.getWindow(windowIndex, new Timeline.Window()).mediaItem;
        }
    }

    private record AudioPreloadPreference(MediaItem.RequestMetadata requestMetadata, Track track) {

        boolean matches(@Nullable MediaItem mediaItem) {
            return mediaItem != null && mediaItem.requestMetadata == requestMetadata;
        }
    }

    private record PreloadRequest(MediaItem mediaItem, long startPositionMs, Consumer<MediaSource> onReady, Runnable onError) {
    }

}
