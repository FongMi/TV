package com.fongmi.android.tv.player.exo;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PriorityTaskManager;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.decoder.ffmpeg.FfmpegMotionRenderersFactory;
import androidx.media3.exoplayer.DecoderManager;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.libass.LibassPlaybackSession;
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager;
import androidx.media3.exoplayer.text.TextOutput;
import androidx.media3.exoplayer.trackselection.DecodeTrackSelector;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.mpv.MpvUtil;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.SpeedSetting;
import com.github.catvod.utils.Auth;

public final class ExoUtil {

    private static final int STUCK_REBUFFERING_TIMEOUT_MS = 15_000;

    public static ExoPlayer buildPlayer(DefaultPreloadManager.Builder preloadManagerBuilder, PriorityTaskManager priorityTaskManager) {
        ExoPlayer.Builder playerBuilder = new ExoPlayer.Builder(App.get()).setSkipSilenceEnabled(SpeedSetting.isSkipSilence()).setPriorityTaskManager(priorityTaskManager).setStuckRebufferingDetectionTimeoutMs(STUCK_REBUFFERING_TIMEOUT_MS);
        ExoPlayer player = preloadManagerBuilder.buildExoPlayer(playerBuilder);
        player.setAudioAttributes(AudioAttributes.DEFAULT, true);
        player.setHandleAudioBecomingNoisy(true);
        player.setPlayWhenReady(true);
        return player;
    }

    static LoadControl buildLoadControl(int maxPreloadBufferBytes) {
        int buffer = PlayerSetting.getBuffer();
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMsForStreaming(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS * buffer, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS * buffer, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
                .setBufferDurationsMsForLocalPlayback(DefaultLoadControl.DEFAULT_MIN_BUFFER_FOR_LOCAL_PLAYBACK_MS * buffer, DefaultLoadControl.DEFAULT_MAX_BUFFER_FOR_LOCAL_PLAYBACK_MS * buffer, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_FOR_LOCAL_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS)
                .setPlayerTargetBufferBytes(PlayerId.PRELOAD.name, maxPreloadBufferBytes)
                .build();
    }

    public static Auth.Context extractAuth(MediaItem item) {
        if (item.localConfiguration == null) return null;
        Object tag = item.localConfiguration.tag;
        if (tag instanceof MediaItemFactory.CmgTag cmg) return cmg.auth();
        if (tag instanceof MediaItemFactory.M3uTag m3u) return m3u.auth();
        return tag instanceof Auth.Context auth ? auth : null;
    }

    static void configureTrackSelector(DecodeTrackSelector trackSelector) {
        DefaultTrackSelector.Parameters.Builder builder = trackSelector.buildUponParameters();
        trackSelector.setParameters(TrackUtil.buildSelectionParameters(builder));
    }

    static boolean isVulkanEnabled() {
        return OutputSetting.isMpvVulkan() && MpvUtil.isVulkanSupported();
    }

    static RenderersFactory buildRenderersFactory() {
        return createRenderersFactory(null, 0, isVulkanEnabled());
    }

    static RenderersFactory buildRenderersFactory(@Nullable AudioProcessor audioProcessor, @Nullable TextOutput secondaryTextOutput, @Nullable LibassPlaybackSession libassPlaybackSession, DecoderManager decoderManager, int motionFps, boolean vulkanEnabled, boolean decoderPrewarmingEnabled) {
        DefaultRenderersFactory factory = createRenderersFactory(decoderManager, motionFps, vulkanEnabled)
                .setEnableRuntimeUpdates(true)
                .experimentalSetEnableMediaCodecVideoRendererPrewarming(decoderPrewarmingEnabled)
                .setSecondaryTextOutput(secondaryTextOutput);
        if (audioProcessor != null) factory.setAudioProcessors(audioProcessor);
        if (libassPlaybackSession != null) libassPlaybackSession.configureRendererFactory(factory);
        return factory;
    }

    private static FfmpegMotionRenderersFactory createRenderersFactory(@Nullable DecoderManager decoderManager, int motionFps, boolean vulkanEnabled) {
        FfmpegMotionRenderersFactory factory = new FfmpegMotionRenderersFactory(App.get(), motionFps == 0 ? 60 : motionFps, 480, motionFps != 0);
        if (decoderManager == null) factory.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON);
        else factory.setDecoderManager(decoderManager);
        factory.setVulkanEnabled(vulkanEnabled);
        factory.setEnableSurfaceControlFrameRetention(true);
        factory.setEnableOpenGlSdrOutput(true);
        factory.setAudioPassthroughEnabled(OutputSetting.isAudioPassThrough());
        factory.setDolbyVisionOutputPolicy(OutputSetting.getDolbyVisionOutputPolicy());
        factory.experimentalSetEnableDolbyVisionHdr10PlusConversion(true);
        factory.experimentalSetEnableDolbyVisionP7Fel(true);
        return factory;
    }
}
