package com.fongmi.android.tv.player.extractor;

import android.net.Uri;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.DecoderMode;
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

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

public class YouTube implements Source.Extractor {

    private static final String DASH_NAMESPACE = "urn:mpeg:dash:schema:mpd:2011";
    private static final String XSI_NAMESPACE = "http://www.w3.org/2001/XMLSchema-instance";
    private static final String DASH_PROFILE = "urn:mpeg:dash:profile:isoff-on-demand:2011";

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

    private String getMpd(Media info, List<Video> videoFormats, List<Audio> audioFormats, @Nullable SabrSource sabr) throws Exception {
        String duration = "PT" + Math.max(0, info.duration()) + "S";
        Document doc = newDocument();
        Element mpd = append(doc, doc, "MPD");
        attr(mpd, "xmlns:xsi", XSI_NAMESPACE);
        attr(mpd, "xmlns", DASH_NAMESPACE);
        attr(mpd, "xsi:schemaLocation", DASH_NAMESPACE + " DASH-MPD.xsd");
        attr(mpd, "type", "static");
        attr(mpd, "mediaPresentationDuration", duration);
        attr(mpd, "minBufferTime", "PT1.500S");
        attr(mpd, "profiles", DASH_PROFILE);
        Element period = append(doc, mpd, "Period");
        attr(period, "duration", duration);
        attr(period, "start", "PT0S");
        Set<Video> preferred = videoFormats.size() > 1 ? new YouTubeFormats().preferred(videoFormats) : Set.of();
        for (Video format : videoFormats) addVideo(doc, period, format, trackUrl(format.track(), sabr), !preferred.isEmpty() && !preferred.contains(format));
        for (Audio format : audioFormats) addAudio(doc, period, format, trackUrl(format.track(), sabr));
        return toDataUri(MimeTypes.APPLICATION_MPD, documentToXml(doc));
    }

    private String trackUrl(Track track, @Nullable SabrSource sabr) {
        return sabr == null ? track.url() : sabr.trackUrl(track.id());
    }

    private void addVideo(Document doc, Element period, Video format, String url, boolean alternate) {
        Element set = addAdaptationSet(doc, period, "video", format.track().mimeType());
        attr(set, "label", YouTubeFormats.hdrLabel(format));
        if (alternate) {
            Element role = append(doc, set, "Role");
            attr(role, "schemeIdUri", "urn:mpeg:dash:role:2011");
            attr(role, "value", "alternate");
        }
        Element representation = addRepresentation(doc, set, format.track().id(), format.track().bitrate(), format.track().codec(), url);
        attr(representation, "height", format.height());
        attr(representation, "width", format.width());
        attr(representation, "frameRate", format.framerate());
        attr(representation, "maxPlayoutRate", "1");
        attr(representation, "startWithSAP", "1");
        addSegmentBase(doc, representation, format.track());
    }

    private void addAudio(Document doc, Element period, Audio format, String url) {
        Locale locale = format.locale();
        Element set = addAdaptationSet(doc, period, "audio", format.track().mimeType());
        if (locale != null) attr(set, "lang", locale.toLanguageTag());
        Element representation = addRepresentation(doc, set, format.track().id(), format.track().bitrate(), format.track().codec(), url);
        attr(representation, "audioSamplingRate", format.sampleRate());
        addSegmentBase(doc, representation, format.track());
    }

    private Element addAdaptationSet(Document doc, Element period, String contentType, String mimeType) {
        Element adaptationSet = append(doc, period, "AdaptationSet");
        attr(adaptationSet, "contentType", contentType);
        attr(adaptationSet, "mimeType", mimeType);
        attr(adaptationSet, "subsegmentAlignment", "true");
        Element content = append(doc, adaptationSet, "ContentComponent");
        attr(content, "contentType", contentType);
        return adaptationSet;
    }

    private Element addRepresentation(Document doc, Element adaptationSet, int id, Integer bandwidth, String codecs, String url) {
        Element representation = append(doc, adaptationSet, "Representation");
        attr(representation, "id", id);
        attr(representation, "bandwidth", bandwidth);
        attr(representation, "codecs", codecs);
        attr(representation, "mimeType", adaptationSet.getAttribute("mimeType"));
        append(doc, representation, "BaseURL").setTextContent(url);
        return representation;
    }

    private void addSegmentBase(Document doc, Element representation, Track track) {
        Element segmentBase = append(doc, representation, "SegmentBase");
        attr(segmentBase, "indexRange", range(track.indexStart(), track.indexEnd()));
        Element initialization = append(doc, segmentBase, "Initialization");
        attr(initialization, "range", range(track.initStart(), track.initEnd()));
    }

    private List<Sub> getSubtitles(Media info) {
        List<Sub> subtitles = new ArrayList<>();
        for (var item : info.subtitles()) {
            if (MimeTypes.APPLICATION_TTML.equals(item.mimeType()) || MimeTypes.TEXT_VTT.equals(item.mimeType())) subtitles.add(Sub.from(item.label(), item.url(), item.language(), item.mimeType()));
        }
        return subtitles;
    }

    private String range(long start, long end) {
        return start + "-" + end;
    }

    private String toDataUri(String mimeType, String content) {
        return "data:" + mimeType + ";base64," + Base64.encodeToString(content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private Document newDocument() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        return factory.newDocumentBuilder().newDocument();
    }

    private String documentToXml(Document doc) throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        Transformer transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.VERSION, "1.0");
        transformer.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
        transformer.setOutputProperty(OutputKeys.STANDALONE, "no");
        StringWriter result = new StringWriter();
        transformer.transform(new DOMSource(doc), new StreamResult(result));
        return result.toString();
    }

    private Element append(Document doc, org.w3c.dom.Node parent, String name) {
        Element child = doc.createElement(name);
        parent.appendChild(child);
        return child;
    }

    private void attr(Element element, String name, String value) {
        if (value != null && !value.isEmpty()) element.setAttribute(name, value);
    }

    private void attr(Element element, String name, Integer value) {
        if (value != null && value > 0) attr(element, name, String.valueOf(value));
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
