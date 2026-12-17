package com.fongmi.android.tv.player.media;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.Util;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.SubtitleFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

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
        Uri uri = spec.getUri();
        return new MediaItem.Builder().setUri(uri)
                .setTag(spec.getSabr() != null ? spec.getSabr() : spec.getAuth())
                .setSubtitleConfigurations(buildSubtitleConfigs(spec))
                .setDrmConfiguration(buildDrmConfig(spec.getDrm()))
                .setRequestMetadata(buildRequestMetadata(spec, uri))
                .setMediaMetadata(spec.getMetadata())
                .setMimeType(spec.getFormat())
                .setImageDurationMs(15000)
                .setMediaId(spec.getKey()).build();
    }

    private static MediaItem.RequestMetadata buildRequestMetadata(PlaySpec spec, Uri source) {
        Bundle headers = toBundle(spec.getHeaders());
        headers.remove("rtsp_range");
        return new MediaItem.RequestMetadata.Builder().setMediaUri(source).setExtras(headers).build();
    }

    private static Bundle toBundle(Map<String, String> headers) {
        Bundle bundle = new Bundle();
        if (headers != null) headers.forEach(bundle::putString);
        return bundle;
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
