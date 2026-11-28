package com.fongmi.android.tv.player.exo;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.HlsAdTimeline;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Timeline;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.hls.HlsManifest;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.ClippingMediaSource;
import androidx.media3.exoplayer.source.ContentTypeResolvingMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.ForwardingMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.transformer.AudioEncoderSettings;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultDecoderFactory;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExoPlayerAssetLoader;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.InAppMp4Muxer;
import androidx.media3.transformer.Transformer;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

public final class AudioSubtitleClip implements AutoCloseable {

    private static final int SPEECH_BITRATE = 64_000;

    private final File file;
    private final int channelCount;
    @Nullable private final HlsManifest snapshot;
    @Nullable private final HlsAdTimeline adTimeline;
    @Nullable private Transformer transformer;

    public AudioSubtitleClip() throws IOException {
        this(Format.NO_VALUE);
    }

    public AudioSubtitleClip(int channelCount) throws IOException {
        this(channelCount, null, null);
    }

    public AudioSubtitleClip(int channelCount, @Nullable HlsManifest snapshot, @Nullable HlsAdTimeline adTimeline) throws IOException {
        file = File.createTempFile("audio-subtitle-", ".m4a", App.get().getCacheDir());
        this.channelCount = channelCount;
        this.snapshot = snapshot;
        this.adTimeline = adTimeline;
    }

    @Nullable
    public static HlsManifest getHlsSnapshot(Timeline timeline, int windowIndex) {
        if (windowIndex < 0 || windowIndex >= timeline.getWindowCount()) return null;
        Object manifest = timeline.getWindow(windowIndex, new Timeline.Window()).manifest;
        return manifest instanceof HlsManifest hls && hls.isSinglePlaylistVod() ? hls : null;
    }

    public static boolean canRead(@Nullable MediaItem item) {
        if (item == null || !MediaItem.ClippingConfiguration.UNSET.equals(item.clippingConfiguration)) return false;
        MediaItem.LocalConfiguration config = item.localConfiguration;
        if (config == null || config.drmConfiguration != null || config.adsConfiguration != null) return false;
        String scheme = config.uri.getScheme();
        if (!"https".equals(scheme) && !"http".equals(scheme) && !"file".equals(scheme) && !"content".equals(scheme)) return false;
        int type = Util.inferContentTypeForUriAndMimeType(config.uri, config.mimeType);
        return type == C.CONTENT_TYPE_HLS || (type == C.CONTENT_TYPE_OTHER && !ConcatenatingUrl.matches(config.uri.toString()));
    }

    public void start(MediaItem item, DataSource.Factory dataSource, long startMs, long endMs, Consumer<File> ready, Consumer<Exception> failed) {
        ExoPlayerAssetLoader.Factory loader = new ExoPlayerAssetLoader.Factory(
                App.get(), new DefaultDecoderFactory.Builder(App.get()).build(), Clock.DEFAULT, createMediaSourceFactory(dataSource));
        Transformer.Builder builder = new Transformer.Builder(App.get()).setAssetLoaderFactory(loader).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setMuxerFactory(new InAppMp4Muxer.Factory().setAttemptStreamableOutputEnabled(false));
        if (channelCount == 1 || channelCount == 2) {
            AudioEncoderSettings settings = new AudioEncoderSettings.Builder().setBitrate(SPEECH_BITRATE).build();
            builder.setEncoderFactory(new DefaultEncoderFactory.Builder(App.get()).setRequestedAudioEncoderSettings(settings).build());
        }
        transformer = builder.addListener(new Transformer.Listener() {
            @Override
            public void onCompleted(Composition composition, ExportResult result) {
                transformer = null;
                if (result.audioMimeType == null || file.length() == 0) failed.accept(new IOException("Missing audio clip"));
                else ready.accept(file);
            }

            @Override
            public void onError(Composition composition, ExportResult result, ExportException exception) {
                transformer = null;
                failed.accept(exception);
            }
        }).build();
        transformer.start(editedAudio(item, startMs, endMs), file.getAbsolutePath());
    }

    private MediaSource.Factory createMediaSourceFactory(DataSource.Factory dataSource) {
        if (snapshot == null && adTimeline == null) {
            DefaultMediaSourceFactory factory = new DefaultMediaSourceFactory(dataSource, ExoMediaSourceFactory.createDefaultExtractorsFactory());
            return new ContentTypeResolvingMediaSource.Factory(factory, dataSource);
        }
        HlsMediaSource.Factory factory = new HlsMediaSource.Factory(dataSource);
        return new ForwardingMediaSourceFactory(factory) {
            @Override
            public MediaSource createMediaSource(MediaItem item) {
                MediaSource source = snapshot == null ? factory.createMediaSource(item, adTimeline) : factory.createMediaSource(item, snapshot);
                return new ClippingMediaSource.Builder(source).setClippingConfiguration(item.clippingConfiguration).build();
            }
        };
    }

    private static EditedMediaItem editedAudio(MediaItem item, long startMs, long endMs) {
        MediaItem.ClippingConfiguration range = new MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs).setEndPositionMs(endMs).build();
        MediaItem clipped = item.buildUpon().setClippingConfiguration(range).setSubtitleConfigurations(List.of()).build();
        SonicAudioProcessor audio = new SonicAudioProcessor();
        audio.setOutputSampleRateHz(16_000);
        return new EditedMediaItem.Builder(clipped).setRemoveVideo(true).setEffects(new Effects(List.of(audio), List.of())).build();
    }

    @Override
    public void close() {
        if (transformer != null) transformer.cancel();
        transformer = null;
        file.delete();
    }
}
