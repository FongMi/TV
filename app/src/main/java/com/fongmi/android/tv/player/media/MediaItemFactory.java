package com.fongmi.android.tv.player.media;

import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MediaSegment;
import androidx.media3.common.util.HlsSampleAesConfig;
import androidx.media3.common.util.LocalClearKeyLicense;
import androidx.media3.common.util.PlaybackRequestHeaders;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.IsoUri;
import androidx.media3.exoplayer.hls.CmgConfiguration;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.SubtitleFile;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Auth;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class MediaItemFactory {

    private static final String CMG_PAGE = "https://www.yangshipin.cn/tv/home";

    public static MediaMetadata buildMetadata(String title, String artist, String artUri) {
        title = TextUtils.isEmpty(title) ? "" : title;
        artist = TextUtils.isEmpty(artist) ? "" : artist;
        String subtitle = title.isEmpty() || title.equals(artist) ? "" : artist;
        return new MediaMetadata.Builder().setTitle(title).setArtist(artist).setSubtitle(subtitle).setArtworkUri(getArtworkUri(artUri)).build();
    }

    public static MediaMetadata buildLiveMetadata(String title, @Nullable EpgData data, String artUri) {
        String details = data == null ? "" : data.format();
        return buildMetadata(title, details, artUri).buildUpon().setStation(title).setDisplayTitle(title).setMediaType(MediaMetadata.MEDIA_TYPE_TV_CHANNEL).build();
    }

    public static Uri getArtworkUri(String artUri) {
        artUri = ImgUtil.cache(artUri);
        return TextUtils.isEmpty(artUri) ? null : Uri.parse(artUri);
    }

    public static String getDisplayTitle(MediaMetadata metadata) {
        if (!TextUtils.isEmpty(metadata.displayTitle)) return metadata.displayTitle.toString();
        if (!TextUtils.isEmpty(metadata.title)) return metadata.title.toString();
        return TextUtils.isEmpty(metadata.artist) ? "" : metadata.artist.toString();
    }

    public static String getDefaultUserAgent() {
        return Util.getUserAgent(App.get(), BuildConfig.APPLICATION_ID);
    }

    public static MediaItem from(PlaySpec spec) {
        Uri source = spec.getUri();
        Uri uri = IsoUri.withEditionSelection(source, spec.getIsoEdition());
        MediaItem item = new MediaItem.Builder().setUri(uri)
                .setTag(getPlaybackTag(spec))
                .setSubtitleConfigurations(buildSubtitleConfigs(spec))
                .setDrmConfiguration(buildDrmConfig(spec.getDrm()))
                .setRequestMetadata(buildRequestMetadata(spec, source))
                .setMediaMetadata(spec.getMetadata())
                .setAdblock(Setting.isAdblock())
                .setMimeType(spec.getFormat())
                .setImageDurationMs(15000)
                .setMediaId(spec.getKey()).build();
        return withCmgConfiguration(item);
    }

    public static MediaItem withCmgConfiguration(MediaItem item) {
        MediaItem.LocalConfiguration local = item.localConfiguration;
        if (local == null || MediaSegment.hasSegments(item) || local.tag != null && !(local.tag instanceof Auth.Context) && !(local.tag instanceof M3uTag)) return item;
        CmgConfiguration cmg = getCmgConfiguration(local.uri);
        if (cmg == null) return item;
        M3uTag m3u = getM3uTag(item);
        CmgTag tag = new CmgTag(m3u == null ? (Auth.Context) local.tag : m3u.auth(), cmg, m3u);
        return item.buildUpon().setTag(tag).build();
    }

    private static Object getPlaybackTag(PlaySpec spec) {
        if (spec.getSabr() != null) return spec.getSabr();
        if (!spec.hasM3uOptions()) return spec.getAuth();
        return new M3uTag(spec.getAuth(), spec.getManifestHeaders(), spec.getDrm());
    }

    @Nullable
    public static CmgConfiguration getCmgConfiguration(Uri uri) {
        if (ConcatenatingUrl.matches(uri.toString())) return null;
        Uri source = UrlUtil.resolveProxy(uri);
        if (!source.isHierarchical() || !("1".equals(source.getQueryParameter("cmg")) || isYangshipin(source))) return null;
        String pid = source.getQueryParameter("pid");
        return new CmgConfiguration(TextUtils.isEmpty(pid) ? CMG_PAGE : CMG_PAGE + "?pid=" + Uri.encode(pid));
    }

    private static boolean isYangshipin(Uri uri) {
        String host = uri.getHost();
        String path = uri.getPath();
        if (host == null || path == null || !path.toLowerCase(Locale.ROOT).endsWith(".m3u8")) return false;
        return "ysp.cctv.cn".equalsIgnoreCase(host) || host.toLowerCase(Locale.ROOT).endsWith(".ysp.cctv.cn");
    }

    public static boolean isProxy(MediaItem item) {
        return item.localConfiguration != null && "proxy".equals(item.localConfiguration.uri.getScheme());
    }

    public static boolean hasCustomProxyConfiguration(MediaItem item) {
        MediaItem.LocalConfiguration local = item.localConfiguration;
        return local != null && "proxy".equals(local.uri.getScheme()) && local.tag != null && !(local.tag instanceof Auth.Context) && !(local.tag instanceof M3uTag);
    }

    @Nullable
    public static M3uTag getM3uTag(MediaItem item) {
        if (item.localConfiguration == null) return null;
        Object tag = item.localConfiguration.tag;
        if (tag instanceof CmgTag cmg) return cmg.m3u();
        return tag instanceof M3uTag m3u ? m3u : null;
    }

    public record CmgTag(Auth.Context auth, CmgConfiguration configuration, @Nullable M3uTag m3u) implements CmgConfiguration.Provider {

        @Override
        public CmgConfiguration getCmgConfiguration() {
            return configuration;
        }
    }

    public record M3uTag(Auth.Context auth, @Nullable Map<String, String> manifestHeaders, @Nullable Drm drm) {

        @Override
        public String toString() {
            return "M3uTag";
        }
    }

    private static MediaItem.RequestMetadata buildRequestMetadata(PlaySpec spec, Uri source) {
        MediaItem.RequestMetadata metadata = new MediaItem.RequestMetadata.Builder().setMediaUri(source).setRtspRange(spec.getRtspRange()).setExtras(PlaybackRequestHeaders.toBundle(spec.getHeaders())).build();
        metadata = MediaSegment.withSegments(metadata, spec.getSegments(source));
        HlsSampleAesConfig config = spec.getHlsSampleAesConfig();
        return config == null ? metadata : HlsSampleAesConfig.withKeyAndIv(metadata, config.getKey(), config.getIv());
    }

    private static List<MediaItem.SubtitleConfiguration> buildSubtitleConfigs(PlaySpec spec) {
        List<MediaItem.SubtitleConfiguration> configs = new ArrayList<>(getOriginalSubtitleConfigs(spec.getSubs()));
        configs.addAll(spec.getTranslatedSubtitles());
        return configs;
    }

    public static List<MediaItem.SubtitleConfiguration> getOriginalSubtitleConfigs(List<Sub> subs) {
        if (subs == null) return List.of();
        List<MediaItem.SubtitleConfiguration> configs = subs.stream().filter(sub -> sub != null && !sub.isEmpty()).map(sub -> buildSubConfig(sub, sub.getRawFlag())).toList();
        int selected = getDefaultSubtitleIndex(configs);
        List<MediaItem.SubtitleConfiguration> result = new ArrayList<>(configs.size());
        for (int i = 0; i < configs.size(); i++) {
            MediaItem.SubtitleConfiguration config = configs.get(i);
            int flag = i == selected ? C.SELECTION_FLAG_DEFAULT : C.SELECTION_FLAG_AUTOSELECT;
            result.add(config.selectionFlags == 0 ? config.buildUpon().setSelectionFlags(flag).build() : config);
        }
        return List.copyOf(result);
    }

    private static int getDefaultSubtitleIndex(List<MediaItem.SubtitleConfiguration> configs) {
        Locale locale = Locale.getDefault();
        int selected = 0;
        int best = 0;
        for (int i = 0; i < configs.size(); i++) {
            MediaItem.SubtitleConfiguration config = configs.get(i);
            if (config.selectionFlags != 0) return C.INDEX_UNSET;
            int score = LangUtil.getMatchScore(locale, config.language);
            if (score > best) {
                best = score;
                selected = i;
            }
        }
        return selected;
    }

    public static MediaItem.SubtitleConfiguration buildSubConfig(Sub sub) {
        return buildSubConfig(sub, sub.getFlag());
    }

    private static MediaItem.SubtitleConfiguration buildSubConfig(Sub sub, int flag) {
        Uri uri = sub.getUri();
        String mimeType = sub.getFormat();
        String id = "external:" + UUID.nameUUIDFromBytes(uri.toString().getBytes(StandardCharsets.UTF_8));
        if (TextUtils.isEmpty(mimeType)) mimeType = SubtitleFile.getMimeType(uri.getPath());
        return new MediaItem.SubtitleConfiguration.Builder(uri).setId(id).setLabel(sub.getName()).setMimeType(mimeType).setSelectionFlags(flag).setLanguage(sub.getLang()).build();
    }

    private static MediaItem.DrmConfiguration buildDrmConfig(Drm drm) {
        if (drm == null) return null;
        UUID scheme = LocalClearKeyLicense.parse(drm.getKey()).isEmpty() ? drm.getUUID() : C.CLEARKEY_UUID;
        return new MediaItem.DrmConfiguration.Builder(scheme).setMultiSession(!C.CLEARKEY_UUID.equals(scheme)).setForceDefaultLicenseUri(drm.isForceKey()).setLicenseRequestHeaders(drm.getHeader()).setLicenseUri(drm.getKey()).build();
    }
}
