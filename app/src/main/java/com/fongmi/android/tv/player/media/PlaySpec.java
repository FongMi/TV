package com.fongmi.android.tv.player.media;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;

import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Timeshift;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.UriUtil;
import com.google.common.net.HttpHeaders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlaySpec {

    private static final List<String> MANIFEST_KEYS = List.of("format", "type", "ext", "output", "fmt", "manifest_type");
    private static final Pattern LEGACY_MANIFEST_HINT = Pattern.compile("(?:^|&)[^&=]+=(m3u8|mpd)(?=-|&|$)");

    private Map<String, String> headers;
    private final List<Danmaku> danmakus;
    private MediaMetadata metadata;
    private List<Sub> subs;
    private final List<MediaItem.SubtitleConfiguration> translatedSubtitles = new ArrayList<>();
    private final Map<TranslationKey, MediaItem.SubtitleConfiguration> subtitleTranslations = new HashMap<>();
    private String format;
    private String key;
    private String url;
    private final Drm drm;
    @Nullable private Drm timeshiftDrm;
    private Auth.Context auth;
    private SabrSource sabr;
    private Timeshift timeshift;
    private String rtspRange;
    private long endingMs;
    private Float initialSpeed;
    private int isoEditionIndex = C.INDEX_UNSET;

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
        PlaySpec spec = new PlaySpec(key, result.getRealUrl(), result.getHeader(), result.getFormat(), result.getDrm(), result.getSubs(), result.getDanmaku(), metadata);
        spec.sabr = result.getSabr();
        spec.auth = result.getAuth();
        spec.timeshift = result.getTimeshift();
        spec.rtspRange = result.getRtspRange();
        return spec;
    }

    public static PlaySpec fromParse(Result result, String key, MediaMetadata metadata) {
        PlaySpec spec = new PlaySpec(key, null, null, result.getFormat(), result.getDrm(), result.getSubs(), result.getDanmaku(), metadata);
        spec.auth = result.getAuth();
        spec.timeshift = result.getTimeshift();
        spec.rtspRange = result.getRtspRange();
        return spec;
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
        this.url = url;
        sabr = null;
    }

    public SabrSource getSabr() {
        return sabr;
    }

    public Uri getUri() {
        String source = auth == null ? url : auth.getUrl(url, headers == null ? Map.of() : headers);
        return ConcatenatingUrl.matches(source) ? Uri.parse(source) : UriUtil.uri(source);
    }

    public Auth.Context getAuth() {
        return auth;
    }

    @Nullable
    public String getRtspRange() {
        String range = rtspRange == null && headers != null ? headers.get(MediaItem.RequestMetadata.EXTRA_RTSP_RANGE) : rtspRange;
        if (range == null || range.isEmpty()) return null;
        String scheme = UriUtil.scheme(url);
        return "rtsp".equals(scheme) || "rtspt".equals(scheme) ? range : null;
    }

    public Timeshift getTimeshift() {
        return timeshift;
    }

    public void applyTimeshiftSource(Result source) {
        url = source.getRealUrl();
        sabr = source.getSabr();
        format = source.getFormat();
        headers = new HashMap<>(source.getHeader());
        timeshiftDrm = source.getDrm();
        rtspRange = source.getRtspRange();
    }

    public int getIsoEditionIndex() {
        return isoEditionIndex;
    }

    public void setIsoEditionIndex(int isoEditionIndex) {
        this.isoEditionIndex = isoEditionIndex;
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

    public void refresh() {
        headers = new HashMap<>(headers == null ? Map.of() : headers);
        headers.keySet().removeIf(HttpHeaders.CACHE_CONTROL::equalsIgnoreCase);
        headers.put(HttpHeaders.CACHE_CONTROL, "no-cache");
    }

    @Nullable
    public String getFormat() {
        if (sabr != null) return MimeTypes.APPLICATION_MPD;
        String mime = format == null ? "" : format.trim();
        if (!mime.isEmpty() && !MimeTypes.APPLICATION_OCTET_STREAM.equalsIgnoreCase(mime)) return normalizeFormat(mime);
        if (url == null) return null;
        Uri uri = UrlUtil.resolveProxy(UriUtil.uri(url));
        if (!uri.isHierarchical()) return null;
        String path = uri.getPath();
        return path != null && path.contains("/proxy/mpd/") ? MimeTypes.APPLICATION_MPD : null;
    }

    @Nullable
    public static String getManifestHint(Uri uri) {
        uri = UrlUtil.resolveProxy(uri);
        if (!uri.isHierarchical()) return null;
        String query = uri.getEncodedQuery();
        if (query == null) return null;
        for (String key : MANIFEST_KEYS) {
            String hint = uri.getQueryParameter(key);
            if (hint == null) continue;
            String type = normalizeFormat(hint);
            if (MimeTypes.APPLICATION_M3U8.equals(type) || MimeTypes.APPLICATION_MPD.equals(type)) return type;
        }
        Matcher matcher = LEGACY_MANIFEST_HINT.matcher(query);
        return matcher.find() ? normalizeFormat(matcher.group(1)) : null;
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
