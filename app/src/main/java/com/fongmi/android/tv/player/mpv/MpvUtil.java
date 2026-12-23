package com.fongmi.android.tv.player.mpv;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.mpvplayer.MpvAndroidOptions;
import androidx.media3.mpvplayer.MpvDecoderMode;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvPlayerConfig;
import androidx.media3.mpvplayer.MpvSubtitleOptions;
import androidx.media3.ui.CaptionStyleCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.subtitle.ExternalFont;
import com.fongmi.android.tv.player.subtitle.SubtitleFileContent;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.setting.SubtitleSetting;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.RuntimeModule;
import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.List;

public final class MpvUtil {

    private static final String ASSET_CA_FILE = "cacert.pem";
    private static final int SUBTITLE_REFERENCE_HEIGHT = 720;
    private static final int SUBTITLE_BOTTOM_MARGIN = 29;
    private static final Supplier<ImmutableSet<String>> SYSTEM_DECODERS = Suppliers.memoize(MpvUtil::getSystemDecoderNames);
    private static String runtimeError;

    public static boolean checkInstalled() {
        if (RuntimeModule.MPV.isInstalled()) return true;
        Notify.show(ResUtil.getString(R.string.error_module_missing, RuntimeModule.MPV.title));
        return false;
    }

    public static boolean isAvailable() {
        try {
            boolean available = MpvPlayer.isAvailable();
            if (available) runtimeError = null;
            return available;
        } catch (RuntimeException | LinkageError e) {
            String error = Notify.getError(e);
            if (error == null) error = ResUtil.getString(R.string.error_mpv_runtime, Notify.getError(R.string.module_failed_title, e));
            if (!error.equals(runtimeError)) Notify.show(error);
            runtimeError = error;
            return false;
        }
    }

    public static boolean loadRuntime() {
        synchronized (RuntimeModule.MPV) {
            try {
                if (RuntimeModule.MPV.isRestartRequired()) throw new IllegalStateException(ResUtil.getString(R.string.module_restart));
                RuntimeModule.MPV.load();
                return true;
            } catch (IOException e) {
                throw new IllegalStateException("Unable to prepare MPV module", e);
            }
        }
    }

    public static boolean isVulkanSupported() {
        return MpvAndroidOptions.supportsVulkan(App.get());
    }

    public static boolean isMotionEnabled() {
        return getMotionFps() > 0;
    }

    static int getMotionFps() {
        return isVulkanSupported() ? OutputSetting.getMotionFps() : 0;
    }

    static MpvPlayer buildPlayer(Player.Listener listener, MpvPlayerConfig config) {
        MpvDecoderMode mode = MpvDecoderMode.fromCommonDecoderMode(PlayerSetting.getDecoderMode(PlayerSetting.ENGINE_MPV, C.TRACK_TYPE_VIDEO));
        MpvPlayer player = new MpvPlayer.Builder(App.get()).setVideoDecoderMode(mode).setConfig(config).build();
        player.setDecoderMode(C.TRACK_TYPE_AUDIO, PlayerSetting.getDecoderMode(PlayerSetting.ENGINE_MPV, C.TRACK_TYPE_AUDIO));
        String audioDecoder = getPreferredDecoderName(C.TRACK_TYPE_AUDIO);
        String videoDecoder = getPreferredDecoderName(C.TRACK_TYPE_VIDEO);
        if (!audioDecoder.isEmpty()) player.setPreferredDecoderName(C.TRACK_TYPE_AUDIO, audioDecoder);
        if (!videoDecoder.isEmpty()) player.setPreferredDecoderName(C.TRACK_TYPE_VIDEO, videoDecoder);
        player.setSubtitleContentLoader(new SubtitleFileContent());
        player.setTrackSelectionParameters(TrackUtil.buildSelectionParameters(player.getTrackSelectionParameters().buildUpon()));
        player.addListener(listener);
        return player;
    }

    public static String getPreferredDecoderName(@C.TrackType int trackType) {
        String name = PlayerSetting.getPreferredDecoderName(PlayerSetting.ENGINE_MPV, trackType);
        return name.isEmpty() || SYSTEM_DECODERS.get().contains(name) ? name : "";
    }

    private static ImmutableSet<String> getSystemDecoderNames() {
        ImmutableSet.Builder<String> names = ImmutableSet.builder();
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) if (!info.isEncoder()) names.add(info.getName());
        return names.build();
    }

    public static void applySubtitleStyle(MpvPlayer player) {
        player.setSubtitleOptions(buildSubtitleOptions(SubtitleSetting.getFont()));
    }

    static int getPreloadSeconds() {
        return PreloadSetting.isEnabled() ? PreloadSetting.getTimeSeconds() : 0;
    }

    static MpvPlayerConfig buildConfig(boolean gpuNext, boolean vulkan, int preloadSeconds, String proxyUrl, int motionFps, boolean vulkanSupported) {
        ExternalFont.Item font = SubtitleSetting.getFont();
        File cacheDir = Path.mpvCache();
        File defaultFontsDirectory = ExternalFont.getDirectory();
        ExternalFont.prepareAndroidFontConfig();
        MpvPlayerConfig.Builder builder = new MpvPlayerConfig.Builder().setDefaultFontDirectories(defaultFontsDirectory, defaultFontsDirectory).addConfigDirectory(Path.mpv());
        builder.setSecondarySubtitleAutoSelectionExclusion(subtitle -> SubtitleTranslation.isTranslated(subtitle.id));
        builder.setAndroidSubtitleLayoutDefaults(SUBTITLE_REFERENCE_HEIGHT * SubtitleSetting.DEFAULT_TEXT_SIZE_FRACTION, SUBTITLE_BOTTOM_MARGIN);
        MpvAndroidOptions.Builder android = new MpvAndroidOptions.Builder().setShaderCacheDirectory(cacheDir).setAudioPassthroughEnabled(OutputSetting.isAudioPassThrough()).setDolbyVisionOutputPolicy(OutputSetting.getDolbyVisionOutputPolicy());
        android.setPreferDirectVideoOutput(OutputSetting.isMpvDirectVideoOutput());
        builder.addAndroidPlaybackDefaults(android, gpuNext, vulkan, motionFps, vulkanSupported);
        builder.setProxyUrl(proxyUrl);
        builder.setEnableDolbyVisionHdr10PlusConversion(true);
        builder.addTlsCaFileFromAsset(App.get(), ASSET_CA_FILE, Path.files(ASSET_CA_FILE)).addAndroidSubtitleOptions(App.get(), buildSubtitleOptions(font));
        if (preloadSeconds > 0) builder.addDiskCacheOptions(cacheDir, preloadSeconds);
        return builder.build();
    }

    public static List<MpvScripts.Item> readScripts() {
        try {
            return MpvScripts.read();
        } catch (JSONException e) {
            Notify.show(Notify.getError(R.string.mpv_script_error, e));
            return List.of();
        }
    }

    static MpvSubtitleOptions buildSubtitleOptions(@Nullable ExternalFont.Item font) {
        MpvSubtitleOptions.Builder builder = new MpvSubtitleOptions.Builder();
        builder.setPosition(100.0);
        builder.setVerticalOffset(SubtitleSetting.getPosition());
        builder.setScale(SubtitleSetting.getAppliedScale());
        builder.setBitmapSubtitleBrightness(SubtitleSetting.getBitmapBrightness());
        builder.setSecondarySubtitlePosition(100.0);
        builder.setSecondaryVerticalOffset(100.0 - SubtitleSetting.getSecondaryPosition());
        builder.setSecondaryAssStyleOverride(SubtitleSetting.isStyleForced());
        if (font != null) builder.setFontFamily(font.familyName()).setFontFile(font.subtitleFontFile());
        setCaptionStyle(builder);
        return builder.build();
    }

    private static void setCaptionStyle(MpvSubtitleOptions.Builder builder) {
        if (SubtitleSetting.isCustomStyle()) {
            builder.setCustomStyle(
                    SubtitleSetting.getTextColor(),
                    SubtitleSetting.getBackgroundColor(),
                    SubtitleSetting.getEdgeType(),
                    SubtitleSetting.getEdgeColor(),
                    SubtitleSetting.getEdgeWidth(),
                    SubtitleSetting.getShadow());
        } else if (SubtitleSetting.isSystemStyle()) {
            builder.setSystemCaptionStyle();
        } else {
            CaptionStyleCompat style = SubtitleSetting.getStyle();
            builder.setDefaultStyle(style.foregroundColor, style.backgroundColor, style.edgeType, style.edgeColor, style.edgeWidth, style.shadowOffset);
        }
    }
}
