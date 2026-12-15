package com.fongmi.android.tv.player.media;

import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.LocalClearKeyLicense;
import androidx.media3.common.util.PlaybackRequestHeaders;
import androidx.media3.common.util.TrackLanguage;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.IsoUri;
import androidx.media3.exoplayer.hls.CmgConfiguration;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.SubtitleFile;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Auth;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.IntStream;

public final class MediaItemFactory {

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
        Uri uri = source;
        if (spec.getIsoEditionIndex() != C.INDEX_UNSET) uri = IsoUri.withEditionIndex(uri, spec.getIsoEditionIndex());
        MediaItem item = new MediaItem.Builder().setUri(uri)
                .setTag(spec.getSabr() == null ? spec.getAuth() : spec.getSabr())
                .setSubtitleConfigurations(buildSubtitleConfigs(spec))
                .setDrmConfiguration(buildDrmConfig(spec.getDrm()))
                .setRequestMetadata(buildRequestMetadata(spec, source))
                .setMediaMetadata(spec.getMetadata())
                .setAdblock(Setting.isAdblock())
                .setMimeType(spec.getFormat())
                .setImageDurationMs(15000)
                .setMediaId(spec.getKey()).build();
        return withProxyConfiguration(item);
    }

    public static MediaItem withProxyConfiguration(MediaItem item) {
        MediaItem.LocalConfiguration local = item.localConfiguration;
        if (!isProxy(item) || local.tag != null && !(local.tag instanceof Auth.Context)) return item;
        CmgConfiguration cmg = getCmgConfiguration(local.uri);
        return cmg == null ? item : item.buildUpon().setTag(new CmgTag((Auth.Context) local.tag, cmg)).build();
    }

    @Nullable
    public static CmgConfiguration getCmgConfiguration(Uri uri) {
        return ConcatenatingUrl.matches(uri.toString()) ? null : CmgConfiguration.fromMediaUri(UrlUtil.resolveProxy(uri));
    }

    public static boolean isProxy(MediaItem item) {
        return item.localConfiguration != null && "proxy".equals(item.localConfiguration.uri.getScheme());
    }

    public static boolean canReadIndependently(MediaItem item) {
        MediaItem.LocalConfiguration local = item.localConfiguration;
        if (local == null || ConcatenatingUrl.matches(local.uri.toString())) return false;
        return !isProxy(item) || local.tag == null || local.tag instanceof Auth.Context;
    }

    public record CmgTag(Auth.Context auth, CmgConfiguration configuration) implements CmgConfiguration.Provider {

        @Override
        public CmgConfiguration getCmgConfiguration() {
            return configuration;
        }
    }

    private static MediaItem.RequestMetadata buildRequestMetadata(PlaySpec spec, Uri source) {
        return new MediaItem.RequestMetadata.Builder().setMediaUri(source).setRtspRange(spec.getRtspRange()).setExtras(PlaybackRequestHeaders.toBundle(spec.getHeaders())).build();
    }

    private static List<MediaItem.SubtitleConfiguration> buildSubtitleConfigs(PlaySpec spec) {
        List<MediaItem.SubtitleConfiguration> configs = new ArrayList<>(getOriginalSubtitleConfigs(spec.getSubs()));
        configs.addAll(spec.getTranslatedSubtitles());
        return configs;
    }

    public static List<MediaItem.SubtitleConfiguration> getOriginalSubtitleConfigs(List<Sub> subs) {
        if (subs == null) return List.of();
        List<Sub> valid = subs.stream().filter(sub -> sub != null && !sub.isEmpty()).toList();
        if (valid.isEmpty()) return List.of();
        SubtitleFlags flags = SubtitleFlags.create(valid);
        return IntStream.range(0, valid.size()).mapToObj(i -> buildSubConfig(valid.get(i), flags.get(valid.get(i), i))).toList();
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

    private static int findPreferredSubtitleIndex(List<Sub> subs) {
        Locale preference = Locale.getDefault();
        int bestIndex = C.INDEX_UNSET;
        int bestScore = 0;
        for (int i = 0; i < subs.size(); i++) {
            int score = TrackLanguage.getMatchScore(preference, subs.get(i).getLang());
            if (score > bestScore) {
                bestIndex = i;
                bestScore = score;
            }
        }
        return bestIndex;
    }

    private static MediaItem.DrmConfiguration buildDrmConfig(Drm drm) {
        if (drm == null) return null;
        UUID scheme = LocalClearKeyLicense.parse(drm.getKey()).isEmpty() ? drm.getUUID() : C.CLEARKEY_UUID;
        return new MediaItem.DrmConfiguration.Builder(scheme).setMultiSession(!C.CLEARKEY_UUID.equals(scheme)).setForceDefaultLicenseUri(drm.isForceKey()).setLicenseRequestHeaders(drm.getHeader()).setLicenseUri(drm.getKey()).build();
    }

    private record SubtitleFlags(boolean hasExplicitFlags, int defaultIndex) {

        static SubtitleFlags create(List<Sub> subs) {
            if (subs.size() == 1) return new SubtitleFlags(false, C.INDEX_UNSET);
            if (hasExplicitFlags(subs)) return new SubtitleFlags(true, C.INDEX_UNSET);
            int preferredIndex = findPreferredSubtitleIndex(subs);
            return new SubtitleFlags(false, preferredIndex == C.INDEX_UNSET ? 0 : preferredIndex);
        }

        private static boolean hasExplicitFlags(List<Sub> subs) {
            return subs.stream().anyMatch(sub -> sub.getRawFlag() != 0);
        }

        int get(Sub sub, int index) {
            if (sub.getRawFlag() != 0) return sub.getFlag();
            if (hasExplicitFlags) return C.SELECTION_FLAG_AUTOSELECT;
            if (defaultIndex == C.INDEX_UNSET) return sub.getFlag();
            return index == defaultIndex ? C.SELECTION_FLAG_DEFAULT : C.SELECTION_FLAG_AUTOSELECT;
        }
    }
}
