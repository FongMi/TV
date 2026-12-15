package com.fongmi.android.tv.player.extractor;

import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.DecoderMode;
import androidx.media3.exoplayer.dash.manifest.SingleSegmentDashManifest;
import androidx.media3.exoplayer.dash.manifest.SingleSegmentDashManifest.Representation;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Url;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.exception.ExtractException;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.runtime.NewPipeRuntime;
import com.github.catvod.runtime.NewPipeRuntime.Audio;
import com.github.catvod.runtime.NewPipeRuntime.Media;
import com.github.catvod.runtime.NewPipeRuntime.Progressive;
import com.github.catvod.runtime.NewPipeRuntime.Sabr;
import com.github.catvod.runtime.NewPipeRuntime.Track;
import com.github.catvod.runtime.NewPipeRuntime.Video;
import com.github.catvod.utils.UriUtil;


import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.stream.Collectors;

public class YouTube implements Source.Extractor {

    private static final Comparator<Video> VIDEO_QUALITY = Comparator.comparingInt(Video::height)
            .thenComparing(video -> YouTubeFormats.hdrLabel(video) != null)
            .thenComparing(Video::framerate, Comparator.nullsFirst(Integer::compareTo))
            .reversed();

    @Override
    public boolean match(Uri uri) {
        return isYouTube(uri);
    }

    static boolean isYouTube(Uri uri) {
        String host = UriUtil.host(uri);
        return host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be") || host.endsWith(".youtu.be");
    }

    @Override
    public String fetch(String url) throws Exception {
        Playback playback = resolve(NewPipeRuntime.get().extract(url), false);
        if (playback.sabr() != null) throw new ExtractException(ResUtil.getString(R.string.error_play_url));
        return playback.url();
    }

    @Override
    public String fetch(Result result) throws Exception {
        Media info = NewPipeRuntime.get().extract(result.getUrl().v());
        Playback playback = resolve(info, !result.getUrl().isMulti());
        List<Sub> subtitles = getSubtitles(info);
        Vod vod = convert(info).trans();
        if (playback.sabr() != null && playback.qualities() == null) result.setUrl(playback.url());
        result.useYouTubeSource(playback.sabr(), playback.qualities());
        result.setSubs(subtitles);
        result.setList(List.of(vod));
        return playback.url();
    }

    private Playback resolve(Media info, boolean offerQualities) throws Exception {
        if (info.live() != null) {
            if (info.live().isEmpty()) throw new ExtractException(ResUtil.getString(R.string.error_play_url));
            return new Playback(info.live(), null);
        }
        List<Audio> audio = info.audios();
        List<Video> video = info.videos();
        if (audio.isEmpty() || video.isEmpty()) {
            Progressive progressive = info.progressive();
            if (progressive != null) return progressivePlayback(info, progressive, offerQualities);
            SabrSource sabr = getSabr(info, 0);
            if (sabr != null) return new Playback(getSabrMpd(info, sabr), sabr);
        }
        if (audio.isEmpty() && video.isEmpty()) throw new ExtractException(ResUtil.getString(R.string.error_play_url));
        return new Playback(getMpd(info, video, audio, null), null);
    }

    private Playback progressivePlayback(Media info, Progressive progressive, boolean offerQualities) throws Exception {
        String url = progressive.url();
        int height = progressive.height();
        SabrSource sabr = offerQualities && height > 0 ? getSabr(info, height) : null;
        if (sabr == null) return new Playback(url, null);
        Url qualities = Url.create().add(height + "p", url).add(sabr.video().height() + "p SABR", getSabrMpd(info, sabr));
        return new Playback(url, sabr, qualities);
    }

    private String getSabrMpd(Media info, SabrSource sabr) throws Exception {
        return getMpd(info, List.of(sabr.video()), List.of(sabr.audio()), sabr);
    }

    private Vod convert(Media info) {
        Vod vod = new Vod();
        vod.setName(info.title());
        vod.setDirector(info.author());
        if (info.description() != null) vod.setContent(info.description());
        if (info.thumbnail() != null) vod.setPic(info.thumbnail());
        return vod;
    }

    @Nullable
    private SabrSource getSabr(Media info, int directHeight) throws MediaCodecUtil.DecoderQueryException {
        for (Sabr sabr : info.streams()) {
            Audio audio = selectAudio(sabr);
            if (audio == null) continue;
            Video video = selectVideo(sabr, directHeight);
            if (video != null) return new SabrSource(info.id(), audio, video, sabr.factory());
        }
        return null;
    }

    @Nullable
    private Audio selectAudio(Sabr sabr) {
        boolean preferAac = OutputSetting.isPreferAAC();
        Comparator<Audio> quality = Comparator.comparing(Audio::original).thenComparing(format -> preferAac && isAac(format)).thenComparingInt(format -> format.track().bitrate());
        return sabr.audios().stream().filter(this::isSabrAudio).max(quality).orElse(null);
    }

    @Nullable
    private Video selectVideo(Sabr sabr, int directHeight) throws MediaCodecUtil.DecoderQueryException {
        List<Video> candidates = sabr.videos().stream().filter(this::isSabrVideo).filter(video -> video.height() > directHeight).sorted(VIDEO_QUALITY).collect(Collectors.toList());
        if (candidates.isEmpty()) return null;
        DecoderMode mode = DecoderMode.fromCommonDecoderMode(PlayerSetting.getDecoderMode(PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_VIDEO));
        YouTubeFormats formats = new YouTubeFormats();
        for (var video : candidates) if (formats.supportsSabr(video, mode)) return video;
        return null;
    }

    private boolean isAac(Audio format) {
        return MimeTypes.AUDIO_MP4.equals(format.track().mimeType()) && format.track().codec().startsWith("mp4a.");
    }

    private boolean isSabrAudio(Audio format) {
        if (format.track().codec() == null || format.track().bitrate() == null) return false;
        return isAac(format) || MimeTypes.AUDIO_WEBM.equals(format.track().mimeType()) && "opus".equals(format.track().codec());
    }

    private boolean isSabrVideo(Video format) {
        if (format.track().codec() == null || format.width() == null || format.height() == null || format.track().bitrate() == null) return false;
        String mime = format.track().mimeType();
        if (MimeTypes.VIDEO_MP4.equals(mime)) return format.track().codec().startsWith("avc1.") || format.track().codec().startsWith("av01.");
        return MimeTypes.VIDEO_WEBM.equals(mime) && MimeTypes.VIDEO_VP9.equals(MimeTypes.getMediaMimeType(format.track().codec()));
    }

    private String getMpd(Media info, List<Video> videoFormats, List<Audio> audioFormats, @Nullable SabrSource sabr) throws IOException {
        Set<Video> preferred = videoFormats.size() > 1 ? new YouTubeFormats().preferred(videoFormats) : Set.of();
        List<Representation> video = videoFormats.stream().map(format -> buildVideo(format, sabr, !preferred.isEmpty() && !preferred.contains(format))).toList();
        List<Representation> audio = audioFormats.stream().map(format -> buildAudio(format, sabr)).toList();
        return SingleSegmentDashManifest.writeDataUri(info.duration(), video, audio).toString();
    }

    private Representation buildVideo(Video video, @Nullable SabrSource sabr, boolean alternate) {
        Track track = video.track();
        Format.Builder format = buildTrackFormat(track).setLabel(YouTubeFormats.hdrLabel(video));
        if (video.height() != null) format.setHeight(video.height());
        if (video.width() != null) format.setWidth(video.width());
        if (video.framerate() != null) format.setFrameRate(video.framerate());
        return buildRepresentation(track, format.build(), sabr, alternate);
    }

    private Representation buildAudio(Audio audio, @Nullable SabrSource sabr) {
        Track track = audio.track();
        Format.Builder format = buildTrackFormat(track);
        if (audio.locale() != null) format.setLanguage(audio.locale().toLanguageTag());
        if (audio.sampleRate() != null) format.setSampleRate(audio.sampleRate());
        return buildRepresentation(track, format.build(), sabr, false);
    }

    private Format.Builder buildTrackFormat(Track track) {
        Format.Builder format = new Format.Builder().setContainerMimeType(track.mimeType()).setCodecs(track.codec());
        if (track.id() > 0) format.setId(track.id());
        if (track.bitrate() != null) format.setAverageBitrate(track.bitrate());
        return format;
    }

    private Representation buildRepresentation(Track track, Format format, @Nullable SabrSource sabr, boolean alternate) {
        String url = sabr == null ? track.url() : sabr.trackUrl(track.id());
        return new Representation(format, url, track.initStart(), track.initEnd(), track.indexStart(), track.indexEnd(), alternate);
    }

    private List<Sub> getSubtitles(Media info) {
        List<Sub> subtitles = new ArrayList<>();
        for (var item : info.subtitles()) if (MimeTypes.APPLICATION_TTML.equals(item.mimeType()) || MimeTypes.TEXT_VTT.equals(item.mimeType())) subtitles.add(Sub.from(item.label(), item.url(), item.language(), item.mimeType()));
        return subtitles;
    }

    private record Playback(String url, @Nullable SabrSource sabr, @Nullable Url qualities) {
        private Playback(String url, @Nullable SabrSource sabr) {
            this(url, sabr, null);
        }
    }

    public record Parser(String url) implements Callable<List<Episode>> {

        public static boolean match(String url) {
            Uri uri = UriUtil.uri(url);
            String scheme = UriUtil.scheme(uri);
            return ("http".equals(scheme) || "https".equals(scheme)) && isYouTube(uri) && !TextUtils.isEmpty(uri.getQueryParameter("list"));
        }

        public static Parser get(String url) {
            return new Parser(url);
        }

        @Override
        public List<Episode> call() throws Exception {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            List<Episode> episodes = new ArrayList<>();
            for (var item : NewPipeRuntime.get().playlist(url)) episodes.add(Episode.create(item.name(), item.url()));
            if (episodes.isEmpty()) throw new ExtractException(ResUtil.getString(R.string.error_play_url));
            return episodes;
        }
    }
}
