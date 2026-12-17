package com.fongmi.android.tv.player.extractor;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.ColorInfo;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import androidx.media3.exoplayer.DecoderMode;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.mediacodec.VideoDecoderSupport;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.engine.PlayerEngine.Type;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.runtime.NewPipeRuntime.Video;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class YouTubeFormats {

    private final VideoDecoderSupport decoders;

    YouTubeFormats() {
        decoders = new VideoDecoderSupport(App.get() == null ? null : ResUtil.getDisplay(App.get()));
    }

    @Nullable
    static String hdrLabel(Video video) {
        int transfer = transfer(video);
        if (transfer == C.COLOR_TRANSFER_ST2084) return "HDR (PQ)";
        if (transfer == C.COLOR_TRANSFER_HLG) return "HLG";
        return video.hdr() ? "HDR" : null;
    }

    @Nullable
    static ColorInfo colorInfo(Video video) {
        int transfer = transfer(video);
        return transfer == Format.NO_VALUE ? null : new ColorInfo.Builder().setColorTransfer(transfer).build();
    }

    private static int transfer(Video video) {
        if ("COLOR_TRANSFER_CHARACTERISTICS_SMPTEST2084".equals(video.transfer())) return C.COLOR_TRANSFER_ST2084;
        if ("COLOR_TRANSFER_CHARACTERISTICS_ARIB_STD_B67".equals(video.transfer())) return C.COLOR_TRANSFER_HLG;
        return Format.NO_VALUE;
    }

    boolean supports(Video video, Type type, androidx.media3.common.DecoderMode mode) throws MediaCodecUtil.DecoderQueryException {
        if (type == Type.EXO) return supportsSabr(video, DecoderMode.fromCommonDecoderMode(mode));
        Format format = toFormat(video);
        if (mode == androidx.media3.common.DecoderMode.HARDWARE) return decoders.supports(format, hdrLabel(video) != null, DecoderMode.HARDWARE);
        return FfmpegLibrary.supportsFormat(format);
    }

    boolean supportsSabr(Video video, DecoderMode mode) throws MediaCodecUtil.DecoderQueryException {
        Format format = toFormat(video);
        boolean hdr = hdrLabel(video) != null;
        if (mode == DecoderMode.AUTO && decoders.supports(format, hdr)) return true;
        if (mode == DecoderMode.HARDWARE || mode == DecoderMode.SOFTWARE) return decoders.supports(format, hdr, mode);
        return !hdr && FfmpegLibrary.supportsVideoOutput(format);
    }

    boolean supports(Video video) {
        return decoders.supports(toFormat(video), hdrLabel(video) != null);
    }

    private Format toFormat(Video video) {
        Format.Builder format = new Format.Builder().setSampleMimeType(MimeTypes.getMediaMimeType(video.track().codec())).setCodecs(video.track().codec()).setColorInfo(colorInfo(video));
        if (video.width() != null) format.setWidth(video.width());
        if (video.height() != null) format.setHeight(video.height());
        if (video.framerate() != null) format.setFrameRate(video.framerate());
        return format.build();
    }

    Set<Video> preferred(List<Video> videos) {
        if (videos.stream().noneMatch(video -> hdrLabel(video) != null)) return Set.of();
        Set<Video> hdr = videos.stream().filter(video -> hdrLabel(video) != null && supports(video)).collect(Collectors.toSet());
        Set<Video> sdr = videos.stream().filter(video -> hdrLabel(video) == null).collect(Collectors.toSet());
        if (hdr.isEmpty()) return sdr;
        int height = hdr.stream().mapToInt(Video::height).max().orElse(0);
        return sdr.stream().anyMatch(video -> video.height() != null && video.height() > height && supports(video)) ? sdr : hdr;
    }
}
