package com.fongmi.android.tv.player.mpv;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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
import androidx.media3.common.audio.BufferedPlaybackPcmCapture;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.NullableType;
import androidx.media3.exoplayer.text.SubtitleTrackInfo;
import androidx.media3.mpvplayer.MpvDecoderMode;
import androidx.media3.mpvplayer.MpvEdl;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvPlayer.VideoOutputOption;
import androidx.media3.mpvplayer.MpvPlayerConfig;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.audio.RealtimeAudioTranslation;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.effect.PlayerEffect;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.server.LogSession;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.SubtitleSetting;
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
    private final MpvPlayer player;
    private final AudioSubtitleTranslation audioTranslation;
    private boolean audioPassThrough;
    private @DolbyVisionOutputPolicy.Mode int dolbyVisionOutputPolicy;
    private boolean gpuNext;
    private boolean vulkan;
    private int configuredMotionFps;
    private final Runnable motionListener = this::updateMotionFps;
    private final Runnable updateLog = this::updateLogLevel;
    private final Runnable logListener = () -> App.post(updateLog);
    @Nullable private Runnable audioOutputListener;

    public MpvPlayerEngine(Player.Listener listener) {
        this(listener, RealtimeAudioTranslation::openSocket);
    }

    MpvPlayerEngine(Player.Listener listener, WebSocket.Factory translationSocket) {
        List<MpvScripts.Item> scriptItems = MpvUtil.readScripts();
        this.gpuNext = OutputSetting.isMpvGpuNext();
        this.vulkan = OutputSetting.isMpvVulkan();
        this.audioPassThrough = OutputSetting.isAudioPassThrough();
        this.dolbyVisionOutputPolicy = OutputSetting.getDolbyVisionOutputPolicy();
        MpvUtil.VideoOptions videoOptions = MpvUtil.getVideoOptions();
        MpvPlayerConfig config = MpvUtil.buildConfig(videoOptions);
        this.configuredMotionFps = videoOptions.motionFps();
        this.player = MpvUtil.buildPlayer(listener, config);
        this.audioTranslation = new AudioSubtitleTranslation(player, new BufferedPlaybackPcmCapture(player.getPlaybackPcmCapture()), translationSocket, this::getAudioTranslationOutputError);
        this.player.addMotionInterpolationListener(motionListener);
        this.scripts = new MpvScriptSession(player, scriptItems);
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

    private void updateMotionFps() {
        if (!player.isMotionInterpolationSupported() || player.isMotionInterpolationUpdatePending()) return;
        int fps = player.getMotionInterpolationFps();
        if (fps == OutputSetting.getMotionFps()) configuredMotionFps = fps;
    }

    @Override
    public boolean needsRebuild() {
        boolean outputChanged = audioPassThrough != OutputSetting.isAudioPassThrough() || dolbyVisionOutputPolicy != OutputSetting.getDolbyVisionOutputPolicy();
        return outputChanged || configuredMotionFps != MpvUtil.getMotionFps() || gpuNext != OutputSetting.isMpvGpuNext() || vulkan != OutputSetting.isMpvVulkan();
    }

    public ListenableFuture<Boolean> setDolbyVisionOutputPolicy(@DolbyVisionOutputPolicy.Mode int policy) {
        return Futures.transform(player.setDolbyVisionOutputPolicy(policy), reloaded -> {
            dolbyVisionOutputPolicy = policy;
            return reloaded;
        }, MoreExecutors.directExecutor());
    }

    public ListenableFuture<Void> setAudioPassThrough(boolean enabled) {
        return Futures.transform(player.setAudioPassthroughEnabled(enabled), result -> {
            audioPassThrough = enabled;
            return null;
        }, MoreExecutors.directExecutor());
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
        if (option == VideoOutputOption.GPU_NEXT) {
            gpuNext = enabled;
            OutputSetting.putMpvGpuNext(gpuNext);
        } else {
            vulkan = enabled;
            OutputSetting.putMpvVulkan(vulkan);
        }
        effect.applyVideoEffect();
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
        scripts.release();
        player.removeMotionInterpolationListener(motionListener);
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
    public void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        int mode = SubtitleSetting.getSecondaryMode();
        applySecondarySubtitleMode(mode);
        if (mode != SubtitleSetting.SECONDARY_MODE_DEFAULT) player.setSecondaryTextTrackSelectionOverride(selection);
    }

    @Override
    public void restoreSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        player.setSecondaryTextTrackAutoSelectionEnabled(false);
        player.setSecondaryTextTrackSelectionOverride(selection);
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
    public Runnable observeBitmapSubtitleOutput(TrackSelectionOverride selection, Consumer<CueGroup> listener) {
        return player.observeBitmapSubtitleOutput(selection, listener);
    }

    @Nullable
    @Override
    public Uri getExternalSubtitleUri(TrackSelectionOverride selection) {
        return player.getExternalSubtitleUri(selection);
    }

    @Override
    public boolean canAddTranslatedSubtitle() {
        int state = player.getPlaybackState();
        return (state == Player.STATE_READY || state == Player.STATE_BUFFERING) && player.canAddSubtitle();
    }

    @Override
    public boolean addTranslatedSubtitle(MediaItem.SubtitleConfiguration subtitle, Consumer<@NullableType TrackSelectionOverride> onCompleted) {
        return player.addSubtitleUnselected(subtitle, onCompleted);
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
    public SubtitleAddition addSubtitle(Sub sub, Consumer<Boolean> onCompleted) {
        int state = player.getPlaybackState();
        if (state != Player.STATE_READY && state != Player.STATE_BUFFERING) return SubtitleAddition.REJECTED;
        return player.addSubtitle(MediaItemFactory.buildSubConfig(sub), selection -> onCompleted.accept(selection != null)) ? SubtitleAddition.SUBMITTED : SubtitleAddition.REJECTED;
    }

    @Override
    public List<DecoderMode> getSupportedDecoderModes(@C.TrackType int trackType) {
        return trackType == C.TRACK_TYPE_VIDEO ? List.of(DecoderMode.AUTO, DecoderMode.HARDWARE, DecoderMode.FFMPEG) : List.of();
    }

    @Override
    @Nullable
    public DecoderMode getDecoderMode(@C.TrackType int trackType) {
        if (trackType != C.TRACK_TYPE_VIDEO) return null;
        return player.getVideoDecoderMode().toCommonDecoderMode();
    }

    @Override
    public void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
        if (!getSupportedDecoderModes(trackType).contains(mode)) return;
        player.setVideoDecoderMode(MpvDecoderMode.fromCommonDecoderMode(mode));
    }

    @Override
    public void onTracksChanged(@NonNull Tracks tracks) {
        effect.applyVideoEffect();
    }

    private MediaItem createMediaItem(PlaySpec spec) {
        MediaItem item = MediaItemFactory.from(spec);
        List<ConcatenatingUrl.Segment> segments = ConcatenatingUrl.parse(item.localConfiguration.uri.toString());
        if (segments.isEmpty()) return item;
        MpvEdl.Builder edl = new MpvEdl.Builder();
        for (ConcatenatingUrl.Segment segment : segments) edl.addSegment(Uri.parse(segment.url()), segment.durationMs());
        return item.buildUpon().setUri(edl.build()).build();
    }

    @Override
    public boolean setMediaItem(PlaySpec spec, long startPositionMs) {
        effect.applyVideoEffect();
        effect.clearAudioEffect();
        player.setDiscDataSourceFactory(ExoMediaSourceFactory.createDataSourceFactory(spec.getHeaders(), spec.getAuth()));
        player.setMediaItem(createMediaItem(spec), startPositionMs);
        setEnding(spec.getEnding());
        return true;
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
