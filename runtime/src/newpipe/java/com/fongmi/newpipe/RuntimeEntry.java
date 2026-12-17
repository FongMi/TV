package com.fongmi.newpipe;

import com.github.catvod.runtime.NewPipeRuntime;

import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubePlaylistExtractor;
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubePlaylistLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.youtube.stream.Itag;
import org.schabi.newpipe.extractor.services.youtube.stream.YoutubeBaseAudioDemuxedStream;
import org.schabi.newpipe.extractor.services.youtube.stream.YoutubeBaseDemuxedStream;
import org.schabi.newpipe.extractor.services.youtube.stream.YoutubeBaseVideoDemuxedStream;
import org.schabi.newpipe.extractor.services.youtube.stream.YoutubeSabrStream;
import org.schabi.newpipe.extractor.services.youtube.stream.YoutubeUriAudioStream;
import org.schabi.newpipe.extractor.services.youtube.stream.YoutubeUriVideoStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.StreamingProtocol;
import org.schabi.newpipe.extractor.stream.deliverysource.uri.UriDeliverySource;
import org.schabi.newpipe.extractor.stream.impl.UriManifestStream;
import org.schabi.newpipe.extractor.stream.impl.UriMuxedStream;
import org.schabi.newpipe.extractor.stream.impl.UriSubtitlesStream;
import org.schabi.newpipe.extractor.stream.interfaces.Stream;
import org.schabi.newpipe.extractor.stream.interfaces.base.BaseVideoStream;
import org.schabi.newpipe.extractor.utils.CachedJavaScriptInterpreter;
import org.schabi.newpipe.extractor.utils.JavaScript;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;

import okhttp3.Call;

public final class RuntimeEntry implements NewPipeRuntime {

    public RuntimeEntry() {
        NewPipe.init(new NewPipeImpl(), Localization.fromLocale(Locale.getDefault()));
        JavaScript.setExternalJavaScriptInterpreter(new CachedJavaScriptInterpreter());
    }

    @Override
    public void check() throws Exception {
        String id = ServiceList.YouTube.getStreamLHFactory().getId("https://youtu.be/abcdefghijk");
        if (!"abcdefghijk".equals(id)) throw new IllegalStateException("Invalid YouTube extractor");
    }

    @Override
    public Media extract(String url) throws Exception {
        StreamInfo info = StreamInfo.getInfo(url);
        String description = info.getDescription() == null ? null : info.getDescription().content();
        String thumbnail = info.getThumbnails().isEmpty() ? null : info.getThumbnails().get(info.getThumbnails().size() - 1).getUrl();
        List<Subtitle> subtitles = info.getStreams().stream().filter(UriSubtitlesStream.class::isInstance).map(UriSubtitlesStream.class::cast).map(this::subtitle).filter(Objects::nonNull).toList();
        String live = getLive(info);
        List<Stream> onDemand = live == null ? info.getStreams() : List.of();
        List<Video> videos = getSegmentStreams(onDemand, YoutubeUriVideoStream.class).map(stream -> video(stream, getUri(stream))).toList();
        List<Audio> audios = getSegmentStreams(onDemand, YoutubeUriAudioStream.class).map(stream -> audio(stream, getUri(stream))).toList();
        boolean needsAlternatives = !onDemand.isEmpty() && (videos.isEmpty() || audios.isEmpty());
        return new Media(info.getId(), info.getName(), info.getUploaderName(), description, thumbnail, info.getDuration(), live, needsAlternatives ? getProgressive(info) : null, videos, audios, sabrStreams(info.getId(), onDemand), subtitles);
    }

    private List<Sabr> sabrStreams(String id, List<Stream> source) {
        List<Sabr> streams = new ArrayList<>();
        for (Stream stream : source) {
            if (!(stream instanceof YoutubeSabrStream sabr) || !"MWEB-SABR".equals(sabr.getId())) continue;
            String url = getUri(sabr);
            if (!url.isEmpty()) streams.add(sabr(id, url, sabr));
        }
        return streams;
    }

    private Sabr sabr(String id, String url, YoutubeSabrStream stream) {
        Map<Track, Itag> formats = new IdentityHashMap<>();
        List<Audio> audios = new ArrayList<>();
        List<Video> videos = new ArrayList<>();
        for (var item : stream.getDemuxedAudioStreams()) {
            if (!hasSegmentRanges(item.getItag())) continue;
            Audio audio = audio(item, "");
            formats.put(audio.track(), item.getItag());
            audios.add(audio);
        }
        for (var item : stream.getDemuxedVideoStreams()) {
            if (!hasSegmentRanges(item.getItag())) continue;
            Video video = video(item, "");
            formats.put(video.track(), item.getItag());
            videos.add(video);
        }
        var data = stream.getSabrData();
        return new Sabr(audios, videos, new Factory() {
            @Override
            public Session open(Call.Factory calls, Audio audio, Video video) throws IOException {
                return open(calls, audio, video, null);
            }

            @Override
            public Session open(Call.Factory calls, Audio audio, Video video, PoTokenProvider provider) throws IOException {
                return new SabrConnection(calls, id, url, data, formats.get(audio.track()), formats.get(video.track()), video.width(), video.height(), provider);
            }
        });
    }

    private Video video(YoutubeBaseVideoDemuxedStream stream, String url) {
        Track track = track(stream.getItag(), url, stream.getMediaFormat().mimeType, stream.getCodec(), stream.getAverageBitrate());
        String transfer = stream.getColorInfo() == null ? null : stream.getColorInfo().transferCharacteristics;
        return new Video(track, stream.getWidth(), stream.getHeight(), stream.getFramerate(), Boolean.TRUE.equals(stream.isHdr()), transfer);
    }

    private Audio audio(YoutubeBaseAudioDemuxedStream stream, String url) {
        Track track = track(stream.getItag(), url, stream.getMediaFormat().mimeType, stream.getCodec(), stream.getAverageBitrate());
        return new Audio(track, stream.getLocale(), stream.getSampleRate(), stream.getChannelsCount(), audioRole(stream.getTrackType()));
    }

    private AudioRole audioRole(AudioTrackType type) {
        if (type == null) return null;
        return switch (type) {
            case ORIGINAL -> AudioRole.ORIGINAL;
            case DUBBED -> AudioRole.DUBBED;
            case DESCRIPTIVE -> AudioRole.DESCRIPTIVE;
            case SECONDARY -> AudioRole.SECONDARY;
        };
    }

    private Track track(Itag itag, String url, String mimeType, String codec, Integer bitrate) {
        return new Track(itag.id, url, mimeType, codec, bitrate, itag.initRangeStart, itag.initRangeEnd, itag.indexRangeStart, itag.indexRangeEnd);
    }

    private Subtitle subtitle(UriSubtitlesStream subtitle) {
        String url = getUri(subtitle);
        if (url.isEmpty()) return null;
        String language = subtitle.getLocale() == null ? "" : subtitle.getLocale().toLanguageTag();
        String label = subtitle.getName();
        if (label == null || label.isEmpty()) label = language;
        return new Subtitle(label, url, language, subtitle.getMediaFormat().mimeType);
    }

    private String getLive(StreamInfo info) {
        if (info.getStreamType() != StreamType.LIVE_STREAM) return null;
        String url = getManifest(info, StreamingProtocol.HLS);
        if (url.isEmpty()) url = getManifest(info, StreamingProtocol.DASH);
        return url;
    }

    private String getManifest(StreamInfo info, StreamingProtocol protocol) {
        for (Stream stream : info.getStreams()) {
            if (!(stream instanceof UriManifestStream) || stream.getStreamingProtocol() != protocol) continue;
            String url = getUri(stream);
            if (!url.isEmpty()) return url;
        }
        return "";
    }

    private Progressive getProgressive(StreamInfo info) {
        Comparator<UriMuxedStream> quality = Comparator.comparingInt(this::getHeight).thenComparing(UriMuxedStream::getAverageBitrate, Comparator.nullsFirst(Integer::compareTo));
        UriMuxedStream stream = info.getStreams().stream().filter(UriMuxedStream.class::isInstance).map(UriMuxedStream.class::cast).filter(this::isProgressive).max(quality).orElse(null);
        if (stream == null) return null;
        BaseVideoStream video = getProgressiveVideo(stream);
        Integer width = video == null ? null : video.getWidth();
        int height = video == null ? 0 : video.getHeight();
        return new Progressive(getUri(stream), width, height);
    }

    private boolean isProgressive(UriMuxedStream stream) {
        if (stream.getStreamingProtocol() != StreamingProtocol.PROGRESSIVE || getUri(stream).isEmpty()) return false;
        if (stream.getDemuxedAudioStreams() == null || stream.getDemuxedAudioStreams().isEmpty()) return false;
        return stream.getDemuxedVideoStreams() != null && !stream.getDemuxedVideoStreams().isEmpty();
    }

    private int getHeight(UriMuxedStream stream) {
        BaseVideoStream video = getProgressiveVideo(stream);
        return video == null ? 0 : video.getHeight();
    }

    private BaseVideoStream getProgressiveVideo(UriMuxedStream stream) {
        return stream.getDemuxedVideoStreams().stream().filter(video -> video.getHeight() != null).max(Comparator.comparingInt(BaseVideoStream::getHeight)).orElse(null);
    }

    private String getUri(Stream stream) {
        return stream.getDeliverySource() instanceof UriDeliverySource source ? source.getUri().getUri() : "";
    }

    private <T extends Stream & YoutubeBaseDemuxedStream> java.util.stream.Stream<T> getSegmentStreams(List<Stream> streams, Class<T> type) {
        return streams.stream().filter(type::isInstance).map(type::cast).filter(stream -> !getUri(stream).isEmpty() && hasSegmentRanges(stream.getItag()));
    }

    private boolean hasSegmentRanges(Itag itag) {
        return hasRange(itag.indexRangeStart, itag.indexRangeEnd) && hasRange(itag.initRangeStart, itag.initRangeEnd);
    }

    private boolean hasRange(Integer start, Integer end) {
        return start != null && end != null && start >= 0 && end >= start;
    }

    @Override
    public List<Item> playlist(String url) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        return readEpisodes(loadPlaylist(url));
    }

    private YoutubePlaylistExtractor loadPlaylist(String url) throws Exception {
        ListLinkHandler handler = YoutubePlaylistLinkHandlerFactory.getInstance().fromUrl(url);
        YoutubePlaylistExtractor extractor = new YoutubePlaylistExtractor(ServiceList.YouTube, handler);
        extractor.forceLocalization(NewPipe.getPreferredLocalization());
        extractor.fetchPage();
        return extractor;
    }

    private List<Item> readEpisodes(YoutubePlaylistExtractor extractor) throws Exception {
        List<Item> episodes = new ArrayList<>();
        ListExtractor.InfoItemsPage<StreamInfoItem> page = extractor.getInitialPage();
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            addEpisodes(episodes, page);
            if (!page.hasNextPage()) return episodes;
            page = extractor.getPage(page.getNextPage());
        }
    }

    private void addEpisodes(List<Item> episodes, ListExtractor.InfoItemsPage<StreamInfoItem> page) {
        for (StreamInfoItem item : page.getItems()) {
            if (item.getDuration() == -1) continue;
            episodes.add(new Item(item.getName(), item.getUrl()));
        }
    }
}
