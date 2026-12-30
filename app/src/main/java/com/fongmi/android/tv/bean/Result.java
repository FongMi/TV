package com.fongmi.android.tv.bean;

import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.util.HlsSampleAesConfig;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.gson.DanmakuAdapter;
import com.fongmi.android.tv.gson.FilterAdapter;
import com.fongmi.android.tv.gson.HeaderAdapter;
import com.fongmi.android.tv.gson.MsgAdapter;
import com.fongmi.android.tv.gson.SkipAdapter;
import com.fongmi.android.tv.gson.UrlAdapter;
import com.fongmi.android.tv.player.PlaybackReporter;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.crawler.Spider;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.Trans;
import com.google.gson.JsonObject;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;

import org.json.JSONObject;
import org.simpleframework.xml.ElementList;
import org.simpleframework.xml.Path;
import org.simpleframework.xml.Root;
import org.simpleframework.xml.core.Persister;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Root(name = "rss", strict = false)
public class Result implements Parcelable {

    public static final int YOUTUBE_DIRECT_QUALITY = 0;
    public static final int YOUTUBE_SABR_QUALITY = 1;

    @Path("class")
    @ElementList(entry = "ty", required = false, inline = true)
    @SerializedName("class")
    private List<Class> types;

    @Path("list")
    @ElementList(entry = "video", required = false, inline = true)
    @SerializedName("list")
    private List<Vod> list;

    @SerializedName("filters")
    @JsonAdapter(FilterAdapter.class)
    private LinkedHashMap<String, List<Filter>> filters;

    @SerializedName("url")
    @JsonAdapter(UrlAdapter.class)
    private Url url;

    @SerializedName("header")
    @JsonAdapter(HeaderAdapter.class)
    private Map<String, String> header;

    private transient Auth.Context auth;
    private transient Map<String, String> manifestHeaders;
    private transient HlsSampleAesConfig hlsSampleAesConfig;
    private transient SabrSource sabr;
    private transient String sabrUrl;
    private transient String youTubeVideoId;
    private transient String youTubeUrl;
    private transient String youTubeDirectQuality;
    private transient String rtspRange;
    private transient List<Episode> resolvedEpisodes;
    private transient File torrentFile;
    private transient boolean direct;
    private transient PlaybackReporter.Target playbackReporter;

    @SerializedName("playbackReport")
    private JsonObject playbackReport;

    @SerializedName("msg")
    @JsonAdapter(MsgAdapter.class)
    private String msg;

    @SerializedName("web")
    private Web web;

    @SerializedName("danmaku")
    @JsonAdapter(DanmakuAdapter.class)
    private List<Danmaku> danmaku;

    @SerializedName("subs")
    private List<Sub> subs;
    @SerializedName("skips")
    @JsonAdapter(SkipAdapter.class)
    private List<SkipSegment> skipSegments;
    @SerializedName("playUrl")
    private String playUrl;
    @SerializedName("artwork")
    private String artwork;
    @SerializedName("jxFrom")
    private String jxFrom;
    @SerializedName("flag")
    private String flag;
    @SerializedName("desc")
    private String desc;
    @SerializedName("format")
    private String format;
    @SerializedName("click")
    private String click;
    @SerializedName("key")
    private String key;
    @SerializedName("position")
    private Long position;
    @SerializedName("pagecount")
    private Long pagecount;
    @SerializedName("parse")
    private Integer parse;
    @SerializedName("code")
    private Integer code;
    @SerializedName("jx")
    private Integer jx;
    @SerializedName("drm")
    private Drm drm;
    @SerializedName("timeshift")
    private Timeshift timeshift;

    public Result() {
    }

    protected Result(Parcel in) {
        this.types = new ArrayList<>();
        in.readList(this.types, Class.class.getClassLoader());
    }

    public static Result objectFrom(String str) {
        try {
            return App.gson().fromJson(str, Result.class);
        } catch (Exception e) {
            return empty();
        }
    }

    public static Result fromJson(String str) {
        Result result = objectFrom(str);
        return result == null ? empty() : result.trans();
    }

    public boolean hasPlaybackReport() {
        return playbackReport != null;
    }

    public void bindPlaybackReporter(Spider spider, PlaybackReporter.Action action) {
        if (hasPlaybackReport()) playbackReporter = new PlaybackReporter.Target(spider, action, playbackReport);
    }

    @Nullable
    public PlaybackReporter.Target getPlaybackReporter() {
        return playbackReporter;
    }

    public static Result fromXml(String str) {
        try {
            return new Persister().read(Result.class, str, false).trans();
        } catch (Exception e) {
            return empty();
        }
    }

    public static Result fromType(int type, String str) {
        return type == 0 ? fromXml(str) : fromJson(str);
    }

    public static Result fromObject(JSONObject object) {
        return object == null ? empty() : objectFrom(object.toString());
    }

    public static Result empty() {
        return new Result();
    }

    public static Result error(String msg) {
        Result result = new Result();
        result.setParse(0);
        result.setMsg(msg);
        return result;
    }

    public static Result folder(Vod item) {
        Result result = new Result();
        Class type = new Class();
        type.setTypeFlag("1");
        type.setTypeId(item.getId());
        type.setTypeName(item.getName());
        result.setTypes(Arrays.asList(type));
        return result;
    }

    public static Result type(String json) {
        Result result = new Result();
        result.setTypes(Arrays.asList(Class.objectFrom(json)));
        return result.trans();
    }

    public static Result list(List<Vod> items) {
        Result result = new Result();
        result.setList(items);
        return result;
    }

    public static Result vod(Vod item) {
        return list(Arrays.asList(item));
    }

    public List<Class> getTypes() {
        return types == null ? Collections.emptyList() : types;
    }

    public void setTypes(List<Class> types) {
        this.types = types;
    }

    public boolean hasHomeContent() {
        return types != null || list != null;
    }

    public List<Vod> getList() {
        return list == null ? Collections.emptyList() : list;
    }

    public List<Episode> getResolvedEpisodes() {
        return resolvedEpisodes == null ? Collections.emptyList() : resolvedEpisodes;
    }

    public void setResolvedEpisodes(List<Episode> episodes) {
        this.resolvedEpisodes = episodes;
    }

    public File getTorrentFile() {
        return torrentFile;
    }

    public void setTorrentFile(File file) {
        this.torrentFile = file;
    }

    public void setList(List<Vod> list) {
        this.list = list;
    }

    public LinkedHashMap<String, List<Filter>> getFilters() {
        return filters == null ? new LinkedHashMap<>() : filters;
    }

    public Url getUrl() {
        return url == null ? Url.create() : url;
    }

    public void setUrl(String url) {
        boolean changed = !getUrl().v().equals(url);
        if (changed && getYouTubeVideoId() != null) {
            youTubeVideoId = null;
            youTubeUrl = null;
        }
        if (changed && (youTubeDirectQuality != null || getSabr() != null)) {
            if (youTubeDirectQuality != null) this.url = null;
            youTubeDirectQuality = null;
            sabr = null;
            sabrUrl = null;
        }
        this.url = getUrl().replace(url);
    }

    public synchronized Web takeWeb() {
        Web value = web;
        web = null;
        return value;
    }

    public String getMsg() {
        return TextUtils.isEmpty(msg) || getCode() != 0 ? "" : msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public List<Sub> getSubs() {
        return subs == null ? new ArrayList<>() : new ArrayList<>(subs);
    }

    public List<SkipSegment> getSkipSegments() {
        return skipSegments == null ? Collections.emptyList() : skipSegments;
    }

    public void setSubs(List<Sub> subs) {
        if (getSubs().isEmpty()) this.subs = subs;
    }

    public void addSub(Sub sub) {
        if (sub == null || sub.isEmpty()) return;
        subs = getSubs();
        subs.remove(sub);
        subs.add(0, sub);
    }

    public Map<String, String> getHeader() {
        return header == null ? new HashMap<>() : header;
    }

    @Nullable
    public Map<String, String> getManifestHeaders() {
        return manifestHeaders;
    }

    public void setManifestHeaders(@Nullable Map<String, String> headers) {
        manifestHeaders = headers;
    }

    @Nullable
    public HlsSampleAesConfig getHlsSampleAesConfig() {
        return hlsSampleAesConfig;
    }

    public void setHlsSampleAesConfig(@Nullable HlsSampleAesConfig configuration) {
        hlsSampleAesConfig = configuration;
    }

    public Auth.Context getAuth() {
        Auth.Context smb = url == null ? null : url.getSmbAuth();
        return smb == null ? auth : smb;
    }

    public void setAuth(Auth.Context auth) {
        this.auth = auth;
    }

    public SabrSource getSabr() {
        return sabrUrl != null && sabrUrl.equals(getUrl().v()) ? sabr : null;
    }

    public void useYouTubeSource(@Nullable SabrSource sabr, @Nullable Url qualities) {
        setDirect();
        this.sabr = sabr;
        if (qualities == null) {
            sabrUrl = sabr == null ? null : getUrl().v();
            youTubeDirectQuality = null;
        } else {
            url = qualities;
            sabrUrl = qualities.v(YOUTUBE_SABR_QUALITY);
            youTubeDirectQuality = qualities.n(YOUTUBE_DIRECT_QUALITY);
        }
        header = null;
        manifestHeaders = null;
        hlsSampleAesConfig = null;
        auth = null;
        click = null;
        format = null;
    }

    public void selectYouTubeQuality(int position) {
        if (youTubeDirectQuality != null && position >= 0) getUrl().set(position);
    }

    @Nullable
    public String getYouTubeVideoId() {
        return youTubeDirectQuality != null || getUrl().v().equals(youTubeUrl) ? youTubeVideoId : null;
    }

    public void setYouTubeVideoId(String videoId) {
        youTubeVideoId = videoId;
        youTubeUrl = getUrl().v();
    }

    @Nullable
    public String getYouTubeQualityVideoId() {
        return youTubeDirectQuality == null || sabr == null ? null : sabr.videoId();
    }

    @Nullable
    public String getYouTubeDirectQuality() {
        return youTubeDirectQuality;
    }

    public void setHeader(Map<String, String> header) {
        if (getHeader().isEmpty()) this.header = header;
    }

    public void addHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return;
        header = new HashMap<>(getHeader());
        header.putAll(headers);
    }

    public String getPlayUrl() {
        return TextUtils.isEmpty(playUrl) ? "" : playUrl;
    }

    public void setPlayUrl(String playUrl) {
        this.playUrl = playUrl;
    }

    public String getArtwork() {
        return TextUtils.isEmpty(artwork) ? "" : artwork;
    }

    public String getJxFrom() {
        return TextUtils.isEmpty(jxFrom) ? "" : jxFrom;
    }

    public String getFlag() {
        return TextUtils.isEmpty(flag) ? "" : flag;
    }

    public void setFlag(String flag) {
        this.flag = flag;
    }

    public String getDesc() {
        return TextUtils.isEmpty(desc) ? "" : Util.clean(desc);
    }

    public List<Danmaku> getDanmaku() {
        if (!DanmakuSetting.isLoad()) return new ArrayList<>();
        return danmaku = danmaku == null ? new ArrayList<>() : danmaku;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getClick() {
        return TextUtils.isEmpty(click) ? "" : click;
    }

    public void setClick(String click) {
        this.click = click;
    }

    public String getKey() {
        return TextUtils.isEmpty(key) ? "" : key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public Long getPosition() {
        return position;
    }

    public void setPosition(Long position) {
        this.position = position;
    }

    public Integer getPageCount() {
        if (pagecount == null) return 0;
        if (pagecount > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (pagecount < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return pagecount.intValue();
    }

    public Integer getParse() {
        return parse == null ? 0 : parse;
    }

    public void setParse(Integer parse) {
        this.parse = parse;
    }

    public void setDirect() {
        parse = 0;
        jx = 0;
        playUrl = "";
        direct = true;
    }

    public Integer getCode() {
        return code == null ? 0 : code;
    }

    public Integer getJx() {
        return jx == null ? 0 : jx;
    }

    public Drm getDrm() {
        return drm;
    }

    public void setDrm(Drm drm) {
        this.drm = drm;
    }

    public String getRtspRange() {
        return rtspRange;
    }

    public void setRtspRange(String rtspRange) {
        this.rtspRange = rtspRange;
    }

    public Timeshift getTimeshift() {
        return timeshift;
    }

    public void setTimeshift(Timeshift timeshift) {
        this.timeshift = timeshift;
    }

    public boolean hasMsg() {
        return !getMsg().isEmpty();
    }

    public boolean hasArtwork() {
        return !getArtwork().isEmpty();
    }

    public boolean hasPosition() {
        return getPosition() != null;
    }

    public boolean hasDesc() {
        return !getDesc().isEmpty();
    }

    public boolean isUseParse() {
        if (direct || !VodConfig.hasParse()) return false;
        return (getPlayUrl().isEmpty() && VodConfig.get().getFlags().contains(getFlag())) || getJx() == 1;
    }

    public boolean needParse() {
        return getParse() == 1 || getJx() == 1;
    }

    public String getRealUrl() {
        return getPlayUrl() + getUrl().v();
    }

    public Style getStyle(Style style) {
        return getList().isEmpty() ? Style.rect() : getList().get(0).getStyle(style);
    }

    public Vod getVod() {
        return getList().isEmpty() ? new Vod() : getList().get(0);
    }

    public Result clear() {
        getList().clear();
        return this;
    }

    public Result trans() {
        if (Trans.pass()) return this;
        getTypes().forEach(Class::trans);
        getList().forEach(Vod::trans);
        getSubs().forEach(Sub::trans);
        return this;
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeList(this.types);
    }

    public static final Creator<Result> CREATOR = new Creator<>() {
        @Override
        public Result createFromParcel(Parcel source) {
            return new Result(source);
        }

        @Override
        public Result[] newArray(int size) {
            return new Result[size];
        }
    };
}
