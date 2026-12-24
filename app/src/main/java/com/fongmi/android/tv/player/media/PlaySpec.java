package com.fongmi.android.tv.player.media;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaEdition;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MediaSegment;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.HlsSampleAesConfig;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;

import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Timeshift;
import com.fongmi.android.tv.player.PlaybackReporter;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.setting.Setting;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.UriUtil;
import com.google.common.net.HttpHeaders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class PlaySpec {

    private Map<String, String> headers;
    @Nullable private Map<String, String> manifestHeaders;
    @Nullable private HlsSampleAesConfig hlsSampleAesConfig;
    private final List<Danmaku> danmakus;
    private MediaMetadata metadata;
    private List<Sub> subs;
    private final List<MediaItem.SubtitleConfiguration> translatedSubtitles = new ArrayList<>();
    private final Map<TranslationKey, MediaItem.SubtitleConfiguration> subtitleTranslations = new HashMap<>();
    private String format;
    private String key;
    private String url;
    private Concatenation concatenation;
    private final Drm drm;
    @Nullable private Drm timeshiftDrm;
    private Auth.Context auth;
    private SabrSource sabr;
    private String youTubeVideoId;
    private Timeshift timeshift;
    private String rtspRange;
    private long endingMs;
    private Float initialSpeed;
    @Nullable private PlaybackReporter.Target playbackReporter;
    @Nullable private MediaEdition isoEdition;

    private PlaySpec(String key, String url, Map<String, String> headers, String format, Drm drm, List<Sub> subs, List<Danmaku> danmakus, MediaMetadata metadata) {
        this.key = key;
        this.url = url;
        this.drm = drm;
        this.subs = subs;
        this.format = format;
        this.headers = headers;
        this.danmakus = initDanmakus(danmakus);
        this.metadata = metadata;
    }

    private static List<Danmaku> initDanmakus(List<Danmaku> items) {
        List<Danmaku> danmakus = items == null ? new ArrayList<>() : new ArrayList<>(items);
        danmakus.forEach(item -> item.setSelected(false));
        if (!danmakus.isEmpty()) danmakus.get(0).setSelected(true);
        return danmakus;
    }

    public static PlaySpec from(String key, String url, Map<String, String> headers, MediaMetadata metadata) {
        return new PlaySpec(key, url, headers, null, null, null, null, metadata);
    }

    public static PlaySpec from(Result result, String key, MediaMetadata metadata) {
        return from(result, key, metadata, false);
    }

    public static PlaySpec fromParse(Result result, String key, MediaMetadata metadata) {
        return from(result, key, metadata, true);
    }

    private static PlaySpec from(Result result, String key, MediaMetadata metadata, boolean parse) {
        PlaySpec spec = new PlaySpec(key, parse ? null : result.getRealUrl(), parse ? null : result.getHeader(), result.getFormat(), result.getDrm(), result.getSubs(), result.getDanmaku(), metadata);
        if (!parse) {
            spec.sabr = result.getSabr();
            spec.youTubeVideoId = result.getYouTubeVideoId();
            spec.manifestHeaders = result.getManifestHeaders();
            spec.hlsSampleAesConfig = result.getHlsSampleAesConfig();
        }
        spec.auth = result.getAuth();
        spec.timeshift = result.getTimeshift();
        spec.rtspRange = result.getRtspRange();
        spec.playbackReporter = result.getPlaybackReporter();
        return spec;
    }

    @Nullable
    public PlaybackReporter.Target getPlaybackReporter() {
        return playbackReporter;
    }

    public String getKey() {
        return key;
    }

    public long getEnding() {
        return endingMs;
    }

    public PlaySpec setEnding(long endingMs) {
        this.endingMs = Math.max(0, endingMs);
        return this;
    }

    @Nullable
    public Float getInitialSpeed() {
        return initialSpeed;
    }

    public PlaySpec setInitialSpeed(@Nullable Float initialSpeed) {
        this.initialSpeed = initialSpeed;
        return this;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        if (!Objects.equals(this.url, url)) hlsSampleAesConfig = null;
        this.url = url;
        sabr = null;
        youTubeVideoId = null;
    }

    public SabrSource getSabr() {
        return sabr;
    }

    @Nullable
    public String getYouTubeVideoId() {
        return youTubeVideoId;
    }

    public Uri getUri() {
        String source = auth == null || auth.isSmb() ? url : auth.getUrl(url, headers == null ? Map.of() : headers);
        return ConcatenatingUrl.matches(source) ? Uri.parse(source) : UriUtil.uri(source);
    }

    public List<MediaSegment> getSegments(Uri source) {
        if (!ConcatenatingUrl.matches(source.toString())) return List.of();
        if (concatenation == null || !concatenation.uri().equals(source)) concatenation = new Concatenation(source, ConcatenatingUrl.parse(source.toString(), UriUtil::uri));
        return concatenation.segments();
    }

    public Auth.Context getAuth() {
        return auth;
    }

    @Nullable
    public String getRtspRange() {
        return RtspMediaSource.resolveRange(UriUtil.scheme(url), rtspRange, headers == null ? null : headers::get);
    }

    public Timeshift getTimeshift() {
        return timeshift;
    }

    public void applyTimeshiftSource(Result source) {
        url = source.getRealUrl();
        sabr = source.getSabr();
        youTubeVideoId = source.getYouTubeVideoId();
        format = source.getFormat();
        headers = new HashMap<>(source.getHeader());
        manifestHeaders = source.getManifestHeaders();
        hlsSampleAesConfig = source.getHlsSampleAesConfig();
        timeshiftDrm = source.getDrm();
        rtspRange = source.getRtspRange();
    }

    @Nullable
    public MediaEdition getIsoEdition() {
        return isoEdition;
    }

    public void setIsoEdition(@Nullable MediaEdition isoEdition) {
        this.isoEdition = isoEdition;
    }

    public Map<String, String> getHeaders() {
        if (auth == null) return headers;
        Map<String, String> additions = auth.getHeaders(url, headers == null ? Map.of() : headers);
        if (additions.isEmpty()) return headers;
        Map<String, String> prepared = headers == null ? new HashMap<>() : new HashMap<>(headers);
        prepared.putAll(additions);
        return prepared;
    }

    public void setHeaders(Map<String, String> headers) {
        this.headers = headers;
    }

    @Nullable
    public Map<String, String> getManifestHeaders() {
        if (manifestHeaders == null || auth == null) return manifestHeaders;
        Map<String, String> prepared = new HashMap<>(manifestHeaders);
        prepared.putAll(auth.getHeaders(url, manifestHeaders));
        return prepared;
    }

    @Nullable
    public HlsSampleAesConfig getHlsSampleAesConfig() {
        return getDrm() == null ? hlsSampleAesConfig : null;
    }

    public boolean hasM3uOptions() {
        return hasCustomM3uRequests() || getHlsSampleAesConfig() != null;
    }

    public boolean hasCustomM3uRequests() {
        Drm drm = getDrm();
        return manifestHeaders != null || drm != null && drm.hasLicenseFormat();
    }

    public void refresh() {
        headers = new HashMap<>(headers == null ? Map.of() : headers);
        headers.keySet().removeIf(HttpHeaders.CACHE_CONTROL::equalsIgnoreCase);
        headers.put(HttpHeaders.CACHE_CONTROL, "no-cache");
    }

    @Nullable
    public String getFormat() {
        if (sabr != null) return MimeTypes.APPLICATION_MPD;
        if (getHlsSampleAesConfig() != null) return MimeTypes.APPLICATION_M3U8;
        String mime = format == null ? "" : format.trim();
        return mime.isEmpty() || MimeTypes.APPLICATION_OCTET_STREAM.equalsIgnoreCase(mime) ? null : normalizeFormat(mime);
    }

    private static String normalizeFormat(String format) {
        return switch (format.toLowerCase(Locale.ROOT)) {
            case "hls", "m3u8", "application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/x-mpegurl", "audio/mpegurl" -> MimeTypes.APPLICATION_M3U8;
            case "dash", "mpd", "application/dash+xml" -> MimeTypes.APPLICATION_MPD;
            default -> format;
        };
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public Drm getDrm() {
        return timeshiftDrm == null ? drm : timeshiftDrm;
    }

    public List<Sub> getSubs() {
        return subs;
    }

    public void keepSubtitleSource(MediaItem.SubtitleConfiguration source) {
        if (subs != null && subs.stream().anyMatch(sub -> sub != null && source.uri.equals(sub.getUri()))) return;
        Sub subtitle = Sub.from(source.label, source.uri.toString(), source.language, source.mimeType);
        subs = subs == null ? new ArrayList<>() : new ArrayList<>(subs);
        subs.add(subtitle);
    }

    public List<MediaItem.SubtitleConfiguration> getTranslatedSubtitles() {
        return Collections.unmodifiableList(translatedSubtitles);
    }

    public void addTranslatedSubtitle(MediaItem.SubtitleConfiguration subtitle) {
        translatedSubtitles.add(subtitle);
    }

    public void rememberSubtitleTranslation(SubtitleTranslation.Source source, String language, MediaItem.SubtitleConfiguration subtitle) {
        subtitleTranslations.put(new TranslationKey(source, language), subtitle);
    }

    @Nullable
    public MediaItem.SubtitleConfiguration getSubtitleTranslation(SubtitleTranslation.Source source, String language) {
        return subtitleTranslations.get(new TranslationKey(source, language));
    }

    private record TranslationKey(SubtitleTranslation.Source source, String language) {
    }

    private record Concatenation(Uri uri, List<MediaSegment> segments) {
    }

    public List<Danmaku> getDanmakus() {
        return Collections.unmodifiableList(danmakus);
    }

    @Nullable
    public Danmaku getSelectedDanmaku() {
        return danmakus.stream().filter(Danmaku::isSelected).findFirst().orElse(null);
    }

    public MediaMetadata getMetadata() {
        return metadata;
    }

    public void setMetadata(MediaMetadata metadata) {
        this.metadata = metadata;
    }

    public PlaySpec checkUa() {
        if (headers == null) headers = new HashMap<>();
        if (headers.keySet().stream().noneMatch(HttpHeaders.USER_AGENT::equalsIgnoreCase)) headers.put(HttpHeaders.USER_AGENT, Setting.getUa().isEmpty() ? MediaItemFactory.getDefaultUserAgent() : Setting.getUa());
        return this;
    }

    public void setSub(Sub sub) {
        if (sub == null || sub.isEmpty()) return;
        if (subs == null) subs = new ArrayList<>();
        Uri uri = sub.getUri();
        subs.removeIf(item -> item == null || item.isEmpty() || uri.equals(item.getUri()));
        clearForcedSubtitles();
        subs.add(0, sub);
    }

    private void clearForcedSubtitles() {
        for (Sub sub : subs) if (sub.isForced()) sub.setFlag(C.SELECTION_FLAG_AUTOSELECT);
    }

    public void selectDanmaku(Danmaku item) {
        if (item == null || item.isEmpty()) return;
        int index = danmakus.indexOf(item);
        if (index < 0) danmakus.add(index = 0, item);
        for (int i = 0; i < danmakus.size(); i++) danmakus.get(i).setSelected(i == index);
    }

    public void toggleDanmaku(Danmaku item) {
        if (item == null || item.isEmpty()) return;
        if (item.equals(getSelectedDanmaku())) clearDanmaku();
        else selectDanmaku(item);
    }

    public void clearDanmaku() {
        danmakus.forEach(item -> item.setSelected(false));
    }

    public void addDanmaku(Danmaku item) {
        if (item == null || item.isEmpty() || danmakus.contains(item)) return;
        item.setSelected(false);
        danmakus.add(item);
    }
}
