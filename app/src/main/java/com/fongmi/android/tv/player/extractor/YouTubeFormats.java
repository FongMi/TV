package com.fongmi.android.tv.player.extractor;

import android.media.MediaCodecInfo.CodecProfileLevel;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.view.Display;

import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import androidx.media3.exoplayer.DecoderMode;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.runtime.NewPipeRuntime.Video;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class YouTubeFormats {

    private final MediaCodecList decoders;
    private final int[] hdrTypes;

    YouTubeFormats() {
        this(new MediaCodecList(MediaCodecList.REGULAR_CODECS), getHdrTypes());
    }

    YouTubeFormats(MediaCodecList decoders, int[] hdrTypes) {
        this.decoders = decoders;
        this.hdrTypes = hdrTypes;
    }

    private static int[] getHdrTypes() {
        if (App.get() == null) return new int[0];
        Display display = ResUtil.getDisplay(App.get());
        if (display == null) return new int[0];
        if (Build.VERSION.SDK_INT >= 34) return display.getMode().getSupportedHdrTypes();
        Display.HdrCapabilities capabilities = display.getHdrCapabilities();
        return capabilities == null ? new int[0] : capabilities.getSupportedHdrTypes();
    }

    @Nullable
    static String hdrLabel(Video video) {
        int transfer = transfer(video);
        if (transfer == MediaFormat.COLOR_TRANSFER_ST2084) return "HDR (PQ)";
        if (transfer == MediaFormat.COLOR_TRANSFER_HLG) return "HLG";
        return video.hdr() ? "HDR" : null;
    }

    private static int transfer(Video video) {
        if ("COLOR_TRANSFER_CHARACTERISTICS_SMPTEST2084".equals(video.transfer())) return MediaFormat.COLOR_TRANSFER_ST2084;
        if ("COLOR_TRANSFER_CHARACTERISTICS_ARIB_STD_B67".equals(video.transfer())) return MediaFormat.COLOR_TRANSFER_HLG;
        return 0;
    }

    private boolean supportsTransfer(int transfer) {
        for (int type : hdrTypes) {
            if (type == Display.HdrCapabilities.HDR_TYPE_HDR10 && transfer == MediaFormat.COLOR_TRANSFER_ST2084) return true;
            if (type == Display.HdrCapabilities.HDR_TYPE_HLG && transfer == MediaFormat.COLOR_TRANSFER_HLG) return true;
        }
        return false;
    }

    boolean supportsSabr(Video video, DecoderMode mode) throws MediaCodecUtil.DecoderQueryException {
        if (mode == DecoderMode.AUTO && supports(video)) return true;
        if (mode == DecoderMode.HARDWARE || mode == DecoderMode.SOFTWARE) return supportsPlatform(video, mode);
        if (hdrLabel(video) != null) return false;
        Format format = new Format.Builder().setSampleMimeType(MimeTypes.getMediaMimeType(video.track().codec())).setCodecs(video.track().codec()).setWidth(video.width()).setHeight(video.height()).build();
        return FfmpegLibrary.supportsVideoOutput(format);
    }

    private boolean supportsPlatform(Video video, DecoderMode mode) throws MediaCodecUtil.DecoderQueryException {
        MediaFormat format = platformFormat(video);
        if (format == null) return false;
        for (var decoder : MediaCodecUtil.getDecoderInfos(format.getString(MediaFormat.KEY_MIME), false, false)) {
            if (DecoderMode.fromMediaCodecInfo(decoder) == mode && decoder.capabilities != null && decoder.capabilities.isFormatSupported(format)) return true;
        }
        return false;
    }

    boolean supports(Video video) {
        MediaFormat format = platformFormat(video);
        return format != null && decoders.findDecoderForFormat(format) != null;
    }

    @Nullable
    private MediaFormat platformFormat(Video video) {
        String mime = MimeTypes.getMediaMimeType(video.track().codec());
        if (mime == null || video.width() == null || video.height() == null) return null;
        int transfer = transfer(video);
        if (hdrLabel(video) != null && !supportsTransfer(transfer)) return null;
        MediaFormat format = MediaFormat.createVideoFormat(mime, video.width(), video.height());
        if (video.framerate() != null) format.setInteger(MediaFormat.KEY_FRAME_RATE, video.framerate());
        if (transfer != 0) format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, transfer);
        if (MimeTypes.VIDEO_AV1.equals(mime)) {
            if (Build.VERSION.SDK_INT < 29) return null;
            if (transfer == MediaFormat.COLOR_TRANSFER_ST2084) format.setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.AV1ProfileMain10HDR10);
            else if (transfer != 0 || isAv1Main10(video.track().codec())) format.setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.AV1ProfileMain10);
        } else if (MimeTypes.VIDEO_VP9.equals(mime)) {
            if (transfer == MediaFormat.COLOR_TRANSFER_ST2084) format.setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.VP9Profile2HDR);
            else if (transfer != 0 || isVp9Profile2(video.track().codec())) format.setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.VP9Profile2);
        }
        return format;
    }

    private boolean isAv1Main10(String codec) {
        String[] parts = codec.split("\\.", 5);
        return parts.length >= 4 && parts[3].equals("10");
    }

    private boolean isVp9Profile2(String codec) {
        return codec.startsWith("vp9.2") || codec.startsWith("vp09.02");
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
