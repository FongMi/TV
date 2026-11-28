package com.fongmi.android.tv.player.mpv;

import android.content.pm.PackageManager;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.ProgressiveIsoCache;
import androidx.media3.datasource.cache.Cache;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.mpvplayer.MpvAndroidOptions;
import androidx.media3.mpvplayer.MpvDecoderMode;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvPlayerConfig;
import androidx.media3.mpvplayer.MpvSubtitleOptions;
import androidx.media3.ui.CaptionStyleCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.fongmi.android.tv.player.subtitle.AndroidFontConfig;
import com.fongmi.android.tv.player.subtitle.ExternalFont;
import com.fongmi.android.tv.player.subtitle.SubtitleFileContent;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.setting.SubtitleSetting;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.Proxy;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.RuntimeModule;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class MpvUtil {

    private static final List<String> SUBTITLE_LAYOUT_OPTIONS = List.of(
            "sub-font", "sub-font-file", "sub-font-size", "sub-font-size-em", "sub-font-provider", "sub-fonts-dir", "embeddedfonts",
            "sub-color", "sub-back-color", "sub-border-style", "sub-outline-color", "sub-outline-size", "sub-shadow-offset",
            "sub-spacing", "sub-line-spacing", "sub-blur", "sub-bold", "sub-italic", "sub-align-x", "sub-align-y", "sub-justify",
            "sub-margin-x", "sub-margin-y", "sub-margin-y-offset", "sub-use-margins", "sub-ass-force-margins",
            "sub-scale", "sub-scale-signs", "sub-scale-by-window", "sub-scale-with-window", "sub-ass-scale-with-window",
            "sub-pos", "sub-offset-y", "secondary-sub-pos", "secondary-sub-offset-y", "secondary-sub-scale",
            "sub-ass", "sub-ass-override", "secondary-sub-ass-override", "sub-ass-style-overrides", "sub-ass-styles", "sub-ass-justify",
            "sub-ass-use-video-data", "sub-ass-video-aspect-override", "sub-ass-vsfilter-color-compat", "sub-vsfilter-bidi-compat", "sub-hinting", "sub-shaper");
    private static final List<String> CACHE_OPTIONS = List.of("cache", "cache-on-disk", "demuxer-cache-dir", "cache-secs");
    private static final List<String> MOTION_OPTIONS = List.of("motion-interpolation", "video-sync", "display-fps-override");
    private static final List<String> PLAYER_OPTIONS = List.of("vo", "gpu-api", "gpu-context", "force-window", "audio-spdif", "android-dolby-vision-output", "demuxer-dovi-profile7");
    private static final List<String> IMAGE_SUBTITLE_OPTIONS = List.of("image-subs-brightness", "image-subs-override", "image-subs-color");
    private static final List<String> PLAYBACK_OPTIONS = List.of("pause", "loop-file", "speed", "pitch", "audio-delay", "sub-delay", "secondary-sub-delay", "panscan", "video-scale-x", "video-scale-y", "slang");
    private static final List<String> VIDEO_EFFECT_OPTIONS = List.of("brightness", "contrast", "saturation", "gamma", "hue", "sharpen");

    private static final String ASSET_CA_FILE = "cacert.pem";
    private static final int SUBTITLE_REFERENCE_HEIGHT = 720;
    private static final int SUBTITLE_BOTTOM_MARGIN = 29;
    private static final int VULKAN_1_2 = 0x00402000;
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
        return App.get().getPackageManager().hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_2);
    }

    public static boolean isMotionEnabled() {
        return getMotionFps() > 0;
    }

    static int getMotionFps() {
        return getMotionFps(isVulkanSupported());
    }

    private static int getMotionFps(boolean vulkanSupported) {
        return vulkanSupported ? OutputSetting.getMotionFps() : 0;
    }

    static MpvPlayer buildPlayer(Player.Listener listener, MpvPlayerConfig config) {
        MpvDecoderMode mode = MpvDecoderMode.fromCommonDecoderMode(PlayerSetting.getDecoderMode(PlayerSetting.ENGINE_MPV, C.TRACK_TYPE_VIDEO));
        MpvPlayer player = new MpvPlayer.Builder(App.get()).setVideoDecoderMode(mode).setConfig(config).build();
        player.setSubtitleContentLoader(new SubtitleFileContent());
        setPreferredTextLanguages(player);
        player.addListener(listener);
        return player;
    }

    public static void applySubtitleStyle(MpvPlayer player) {
        player.setSubtitleOptions(buildSubtitleOptions(SubtitleSetting.getFont()));
    }

    static List<String> getManagedOptionNames() {
        List<String> options = new ArrayList<>(PLAYER_OPTIONS);
        options.add("hwdec-software-fallback");
        options.addAll(PLAYBACK_OPTIONS);
        options.addAll(VIDEO_EFFECT_OPTIONS);
        options.addAll(SUBTITLE_LAYOUT_OPTIONS);
        if (PreloadSetting.isEnabled()) options.addAll(CACHE_OPTIONS);
        if (isMotionEnabled()) options.addAll(MOTION_OPTIONS);
        options.addAll(IMAGE_SUBTITLE_OPTIONS);
        if (SubtitleSetting.getSecondaryMode() != SubtitleSetting.SECONDARY_MODE_DEFAULT) options.add("secondary-sid");
        return options;
    }

    private static DataSource.Factory createDataSourceFactory() {
        Cache cache = ExoMediaSourceFactory.getCache();
        CacheDataSource.Factory factory = new CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(new OkHttpDataSource.Factory(OkHttp.player())).setCacheWriteDataSinkFactory(null).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
        return ProgressiveIsoCache.withDiskCache(factory, cache);
    }

    static MpvPlayerConfig buildConfig(VideoOptions videoOptions) {
        ExternalFont.Item font = SubtitleSetting.getFont();
        File cacheDir = Path.mpvCache();
        File defaultFontsDirectory = ExternalFont.getDirectory();
        AndroidFontConfig.prepare();
        MpvPlayerConfig.Builder builder = new MpvPlayerConfig.Builder().setDataSourceFactory(createDataSourceFactory()).setDefaultFontDirectories(defaultFontsDirectory, defaultFontsDirectory).addConfigDirectory(Path.mpv());
        builder.setSecondarySubtitleAutoSelectionExclusion(subtitle -> SubtitleTranslation.isTranslated(subtitle.id));
        builder.addPreInitStringOption("config-ignore-options", String.join(",", SUBTITLE_LAYOUT_OPTIONS));
        builder.addPreInitStringOption("sub-font-size-em", Double.toString(SUBTITLE_REFERENCE_HEIGHT * SubtitleSetting.DEFAULT_TEXT_SIZE_FRACTION));
        builder.addPreInitStringOption("sub-margin-y", Integer.toString(SUBTITLE_BOTTOM_MARGIN));
        addAndroidOptions(builder, cacheDir, videoOptions);
        builder.addPreInitStringOption("proxy-url", "http://127.0.0.1:" + Proxy.getPort() + "/proxy?");
        builder.addTlsCaFileFromAsset(App.get(), ASSET_CA_FILE, Path.files(ASSET_CA_FILE)).addAndroidSubtitleOptions(App.get(), buildSubtitleOptions(font));
        if (PreloadSetting.isEnabled()) builder.addDiskCacheOptions(cacheDir, PreloadSetting.getTimeSeconds());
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

    static VideoOptions getVideoOptions() {
        boolean vulkanSupported = isVulkanSupported();
        int fps = getMotionFps(vulkanSupported);
        boolean motion = fps > 0;
        return new VideoOptions(fps, OutputSetting.isMpvGpuNext() || motion, vulkanSupported && (OutputSetting.isMpvVulkan() || motion), vulkanSupported);
    }

    static void addAndroidOptions(MpvPlayerConfig.Builder config, File shaderCacheDirectory, VideoOptions videoOptions) {
        MpvAndroidOptions.Builder options = new MpvAndroidOptions.Builder().setShaderCacheDirectory(shaderCacheDirectory).setAudioPassthroughEnabled(OutputSetting.isAudioPassThrough()).setDolbyVisionOutputPolicy(OutputSetting.getDolbyVisionOutputPolicy());
        options.setGpuNextEnabled(videoOptions.gpuNext());
        options.setVulkanEnabled(videoOptions.vulkan());
        config.addAndroidDefaults(options.build()).setMotionInterpolationFps(videoOptions.motionFps()).setAllowMotionInterpolationOutputChange(videoOptions.vulkanSupported());
    }

    record VideoOptions(int motionFps, boolean gpuNext, boolean vulkan, boolean vulkanSupported) {}

    static void setPreferredTextLanguages(MpvPlayer player) {
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setPreferredTextLanguages(LangUtil.getPreferredTextLanguages()).build());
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
