package com.fongmi.android.tv.player.mpv;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.DecoderMode;
import androidx.media3.common.DiscMenuController;
import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.media3.common.Format;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.text.SubtitleSelection.PrimaryResult;
import androidx.media3.common.Tracks;
import androidx.media3.common.audio.BufferedPlaybackPcmCapture;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.common.util.Consumer;
import androidx.media3.exoplayer.text.SubtitleTrackInfo;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvPlayer.VideoOutputOption;
import androidx.media3.mpvplayer.MpvPlayerConfig;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.audio.RealtimeAudioTranslation;
import com.fongmi.android.tv.player.effect.PlayerEffect;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.OutputSetting.Anime4kMode;
import com.fongmi.android.tv.setting.SubtitleSetting;
import com.fongmi.android.tv.utils.UrlUtil;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import org.json.JSONException;

import java.util.List;

import okhttp3.WebSocket;

public class MpvPlayerEngine implements PlayerEngine, Player.Listener {

    private final MpvErrorMessageProvider provider;
    private final MpvPlayerEffect effect;
    private final MpvScriptSession scripts;
    private final MpvAnime4k anime4k;
    private final MpvPlayer player;
    private final AudioSubtitleTranslation audioTranslation;
    private final String proxyUrl;
    private final int preloadSeconds;
    private final Runnable updateLog = this::updateLogLevel;
    private final Runnable logListener = () -> App.post(updateLog);
    @Nullable private Runnable audioOutputListener;

    public MpvPlayerEngine(Player.Listener listener) {
        this(listener, RealtimeAudioTranslation::openSocket);
    }

    MpvPlayerEngine(Player.Listener listener, WebSocket.Factory translationSocket) {
        List<MpvScripts.Item> scriptItems = MpvUtil.readScripts();
        this.proxyUrl = UrlUtil.getProxyPrefix();
        this.preloadSeconds = MpvUtil.getPreloadSeconds();
        int motionFps = OutputSetting.getMotionFps();
        boolean vulkanSupported = MpvUtil.isVulkanSupported();
        MpvPlayerConfig config = MpvUtil.buildConfig(OutputSetting.isMpvGpuNext(), OutputSetting.isMpvVulkan(), preloadSeconds, proxyUrl, motionFps, vulkanSupported);
        this.player = MpvUtil.buildPlayer(listener, config);
        this.player.setMediaUriResolver(UrlUtil::resolveProxy);
        this.player.setDiscDataSourceFactoryProvider(ExoMediaSourceFactory::createDataSourceFactoryForMediaItem);
        this.player.setTrackSourceProvider(MpvSabrSource::getSource, MpvSabrSource::create);
        this.audioTranslation = new AudioSubtitleTranslation(player, new BufferedPlaybackPcmCapture(player.getPlaybackPcmCapture()), translationSocket, this::getAudioTranslationOutputError);
        this.scripts = new MpvScriptSession(player, scriptItems);
        this.anime4k = new MpvAnime4k(player);
        this.provider = new MpvErrorMessageProvider();
        this.effect = new MpvPlayerEffect(player);
        this.player.setAudioOutputListener(this::onAudioOutputChanged);
        this.player.addListener(this);
        applySecondarySubtitleMode(SubtitleSetting.getSecondaryMode());
        LogSession.get().addListener(logListener);
        updateLogLevel();
    }

    private void updateLogLevel() {
        player.setVerboseLoggingEnabled(LogSession.get().isRunning());
    }

    public static boolean isAvailable() {
        return MpvUtil.isAvailable();
    }

    @Override
    public Type getType() {
        return Type.MPV;
    }

    @Override
    public boolean needsRebuild() {
        if (preloadSeconds != MpvUtil.getPreloadSeconds() || !proxyUrl.equals(UrlUtil.getProxyPrefix())) return true;
        if (player.prefersDirectVideoOutput() != OutputSetting.isMpvDirectVideoOutput()) return true;
        return !player.matchesAndroidOutputPreferences(OutputSetting.isMpvGpuNext(), OutputSetting.isMpvVulkan(), MpvUtil.getMotionFps(), OutputSetting.isAudioPassThrough(), OutputSetting.getDolbyVisionOutputPolicy());
    }

    @Override
    public ListenableFuture<Boolean> setDolbyVisionOutputPolicy(@DolbyVisionOutputPolicy.Mode int policy) {
        return player.setDolbyVisionOutputPolicy(policy);
    }

    @Override
    public ListenableFuture<Void> setAudioPassThrough(boolean enabled) {
        return player.setAudioPassthroughEnabled(enabled);
    }

    @Nullable
    public Boolean getPendingVideoOutput(VideoOutputOption option) {
        return player.getPendingVideoOutput(option);
    }

    public ListenableFuture<Void> setVideoOutput(VideoOutputOption option, boolean enabled) {
        return Futures.transform(player.setVideoOutput(option, enabled), result -> {
            onVideoOutputApplied(option, enabled);
            return null;
        }, MoreExecutors.directExecutor());
    }

    private void onVideoOutputApplied(VideoOutputOption option, boolean enabled) {
        switch (option) {
            case GPU_NEXT -> OutputSetting.putMpvGpuNext(enabled);
            case VULKAN -> OutputSetting.putMpvVulkan(enabled);
            case DIRECT_MEDIACODEC -> OutputSetting.putMpvDirectVideoOutput(enabled);
        }
        effect.applyVideoEffect();
    }

    public ListenableFuture<Void> setAnime4k(Anime4kMode mode) {
        return anime4k.setMode(mode);
    }

    @Nullable
    public ListenableFuture<Void> getAnime4kChange() {
        return anime4k.getChange();
    }

    @Override
    public Player getPlayer() {
        return player;
    }

    @Override
    public DiscMenuController getDiscMenuController() {
        return player;
    }

    @Override
    public int getAudioChannelCount() {
        return player.getAudioChannelCount();
    }

    @Override
    public void setAudioOutputListener(@Nullable Runnable listener) {
        audioOutputListener = listener;
    }

    private void onAudioOutputChanged() {
        effect.applyAudioEffect();
        audioTranslation.onOutputChanged();
        if (audioOutputListener != null) audioOutputListener.run();
    }

    @Override
    public AudioSubtitleTranslation getAudioSubtitleTranslation() {
        return audioTranslation;
    }

    @Override
    public int getAudioSubtitleTranslationError() {
        int error = getAudioTranslationOutputError();
        return error == AudioSubtitleTranslation.OUTPUT_PENDING ? R.string.audio_translation_pcm : error;
    }

    private int getAudioTranslationOutputError() {
        return AudioSubtitleTranslation.getOutputError(player.getPlaybackPcmCapture().getStatus());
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
        anime4k.release();
        scripts.release();
        player.removeListener(this);
        player.setAudioOutputListener(null);
        player.release();
    }

    @Override
    public void applySubtitleStyle() {
        MpvUtil.applySubtitleStyle(player);
    }

    @Override
    public void setSubtitleOutputVisibility(boolean primaryVisible, boolean secondaryVisible) {
        player.setSubtitleOutputVisibility(primaryVisible, secondaryVisible);
    }

    public boolean runScript(MpvScripts.Item item) {
        return scripts.run(item);
    }

    public MpvScriptSession.Status getScriptStatus(String id) {
        return scripts.status(id);
    }

    public List<String> getScriptBindings() throws JSONException {
        return scripts.bindings();
    }

    public void reloadScripts(boolean reloadStartupScripts, String reloadButtonId) {
        scripts.reload(MpvUtil.readScripts(), reloadStartupScripts, reloadButtonId);
    }

    @Override
    public SubtitleSelectionState getSubtitleSelectionState() {
        return player.getSubtitleSelectionState();
    }

    @Override
    public SubtitleContent getSubtitleContent(TrackSelectionOverride selection) {
        return player.getSubtitleContentForSelection(selection);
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
    public void setSubtitleContentEnabled(boolean enabled) {
        player.setSubtitleContentEnabled(enabled);
    }

    @Override
    public boolean supportsSubtitleTranscript() {
        return true;
    }

    @Override
    public boolean canRetrySubtitleContent(Format format) {
        return player.canRetrySubtitleContent(format);
    }

    @Override
    public void retrySubtitleContent(Format format) {
        player.retrySubtitleContent(format);
    }

    @Override
    public PrimaryResult setPrimarySubtitleSelection(TrackSelectionOverride selection) {
        return player.applyPrimaryTextTrackSelectionOverride(selection);
    }

    @Override
    public void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        int mode = SubtitleSetting.getSecondaryMode();
        if (mode == SubtitleSetting.SECONDARY_MODE_DEFAULT) player.resetSecondaryTextTrackSelection();
        else player.setSecondaryTextTrackSelection(mode == SubtitleSetting.SECONDARY_MODE_AUTO, selection);
    }

    @Override
    public void restoreSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        player.setSecondaryTextTrackSelection(false, selection);
    }

    @Override
    public void prepareForNewMedia() {
        applySecondarySubtitleMode(SubtitleSetting.getSecondaryMode());
    }

    @Nullable
    @Override
    public SubtitleTrackInfo getSubtitleTrackInfo(TrackSelectionOverride selection) {
        return player.getSubtitleTrackInfo(selection);
    }

    @Override
    public SubtitleTrackInfo.LiveOutput getSubtitleLiveOutput(TrackSelectionOverride selection) {
        return player.getSubtitleLiveOutput(selection);
    }

    @Override
    public Runnable observeSubtitleText(TrackSelectionOverride selection, Consumer<String> listener) {
        return player.observeSubtitleText(selection, listener);
    }

    @Override
    public long getCurrentSubtitleEndTimeUs(TrackSelectionOverride selection, String text) {
        return player.getCurrentSubtitleEndTimeUs(selection, text);
    }

    @Override
    public Runnable observeBitmapSubtitleOutput(TrackSelectionOverride selection, Consumer<CueGroup> listener) {
        return player.observeBitmapSubtitleOutput(selection, listener);
    }

    @Nullable
    @Override
    public Uri getExternalSubtitleUri(TrackSelectionOverride selection) {
        return player.getExternalSubtitleUri(selection);
    }

    @Override
    public void setEnding(long endingMs) {
        player.setEndTrimDurationMs(endingMs);
    }

    @Override
    public boolean isEndingManaged() {
        return player.isEndTrimManaged();
    }

    @Override
    public long getOriginalDurationMs() {
        return player.getUntrimmedDurationMs();
    }

    @Override
    public List<DecoderMode> getAvailableDecoderModes(@C.TrackType int trackType) {
        return player.getAvailableDecoderModes(trackType);
    }

    @Override
    @Nullable
    public DecoderMode getDecoderMode(@C.TrackType int trackType) {
        return player.getDecoderMode(trackType);
    }

    @Override
    public void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
        player.setDecoderMode(trackType, mode);
    }

    @Override
    public List<String> getDecoderNames(@C.TrackType int trackType) {
        return player.getMediaCodecDecoderNames(trackType);
    }

    @Override
    public void setPreferredDecoderName(@C.TrackType int trackType, String name) {
        player.setPreferredDecoderName(trackType, name);
    }

    @Override
    public boolean canRetryAfterDecoderNameChange(@Nullable PlaybackException error, @C.TrackType int trackType) {
        return player.canRetryAfterDecoderNameChange(error, trackType);
    }

    @Override
    public boolean canRetryAfterDecoderChange(@Nullable PlaybackException error, @C.TrackType int trackType, DecoderMode mode) {
        return player.canRetryWithDecoderMode(error, trackType, mode);
    }

    @Override
    public void onTracksChanged(@NonNull Tracks tracks) {
        effect.applyVideoEffect();
        if (tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) anime4k.restore();
    }

    public static boolean supportsDrm(PlaySpec spec) {
        return MpvPlayer.supportsDrm(MediaItemFactory.from(spec));
    }

    @Override
    public boolean setMediaItem(PlaySpec spec, long startPositionMs) {
        effect.applyVideoEffect();
        effect.clearAudioEffect();
        player.setMediaItem(MediaItemFactory.from(spec), startPositionMs);
        setEnding(spec.getEnding());
        return true;
    }

    @Override
    public boolean canReuseForPreload() {
        return !needsRebuild();
    }

    @Override
    public boolean preload(PlaySpec spec, long startPositionMs, Runnable onError) {
        return player.prefetchFile(MediaItemFactory.from(spec), startPositionMs, spec.getEnding(), onError);
    }

    @Override
    public boolean updatePreloadedStartPosition(long positionMs) {
        return player.updatePrefetchedStartPosition(positionMs);
    }

    @Override
    public void updatePreloadedEnding(long endingMs) {
        player.updatePrefetchedEndTrim(endingMs);
    }

    @Override
    public void clearPreload() {
        player.clearFilePrefetch();
    }

    @Override
    public void stopForEpisodeTransition() {
        player.stopForMediaItemTransition();
    }

    @Override
    public void stop() {
        player.stop();
    }

    @Override
    public String getErrorMessage(PlaybackException e) {
        return provider.get(e);
    }

    @Override
    public ErrorAction handleError(PlaybackException e) {
        return ErrorAction.FATAL;
    }

    private void applySecondarySubtitleMode(int mode) {
        if (mode == SubtitleSetting.SECONDARY_MODE_DEFAULT) player.resetSecondaryTextTrackSelection();
        else player.setSecondaryTextTrackAutoSelectionEnabled(mode == SubtitleSetting.SECONDARY_MODE_AUTO);
    }
}
