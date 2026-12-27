package com.fongmi.android.tv.bean;

import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.media3.common.util.HlsSampleAesConfig;
import androidx.media3.common.util.Util;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.gson.HeaderAdapter;
import com.fongmi.android.tv.utils.Formatters;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.Trans;
import com.google.common.net.HttpHeaders;
import com.google.gson.JsonElement;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

public class Channel {

    public static final String EPG_DATE = "{date}";
    public static final String M3U_KEY_PREFIX = "m3u:";
    public static final String SAMPLE_AES_KEY = "hls.sample_aes.key";
    public static final String SAMPLE_AES_IV = "hls.sample_aes.iv";

    @SerializedName("urls")
    private List<String> urls;
    @SerializedName("number")
    private String number;
    @SerializedName("logo")
    private String logo;
    @SerializedName("epg")
    private String epg;
    @SerializedName("name")
    private String name;
    @SerializedName("ua")
    private String ua;
    @SerializedName("click")
    private String click;
    @SerializedName("format")
    private String format;
    @SerializedName("origin")
    private String origin;
    @SerializedName("referer")
    private String referer;
    @SerializedName("tvgId")
    private String tvgId;
    @SerializedName("tvgName")
    private String tvgName;
    @SerializedName("catchup")
    private Catchup catchup;
    @SerializedName("timeshift")
    private Timeshift timeshift;
    @SerializedName("header")
    @JsonAdapter(HeaderAdapter.class)
    private Map<String, String> header;
    @SerializedName("parse")
    private Integer parse;
    @SerializedName("drm")
    private Drm drm;

    private boolean selected;
    private Group group;
    private String show;
    private int index;
    private volatile List<Epg> dataList;
    private transient String m3uKey;
    private transient Map<Integer, M3uLine> m3uLines;
    private transient boolean legacyFavorite;
    private transient boolean epgFromLive;
    private transient Auth.Context auth;

    public Channel() {
    }

    public Channel(String name) {
        this.name = name;
    }

    public static Channel objectFrom(JsonElement element) {
        return App.gson().fromJson(element, Channel.class);
    }

    public static Channel create(int number) {
        return new Channel().setNumber(number);
    }

    public static Channel create(String name) {
        return new Channel(name);
    }

    public static Channel create(Channel channel) {
        return new Channel().copy(channel);
    }

    public List<String> getUrls() {
        return urls = urls == null ? new ArrayList<>() : urls;
    }

    public void setUrls(List<String> urls) {
        if (this.urls != urls) m3uLines = null;
        this.urls = urls;
    }

    public Map<String, String> getM3uProperties(int line) {
        M3uLine options = m3uLines == null ? null : m3uLines.get(line);
        return options == null ? Map.of() : options.properties();
    }

    public void addM3uLine(String url, Map<String, String> properties, M3uHeaders headers, @Nullable Drm drm, boolean invalidLicenseUrl) {
        List<String> lines = getUrls();
        lines.add(url);
        if (!properties.isEmpty() || !headers.isEmpty() || drm != null || invalidLicenseUrl) setM3uLine(lines.size() - 1, new M3uLine(Map.copyOf(properties), headers, drm, invalidLicenseUrl));
    }

    public void appendM3uLines(Channel item) {
        List<String> lines = getUrls();
        int offset = lines.size();
        lines.addAll(item.getUrls());
        if (item.m3uLines != null) item.m3uLines.forEach((line, options) -> setM3uLine(offset + line, options));
    }

    private void setM3uLine(int line, M3uLine options) {
        if (m3uLines == null) m3uLines = new HashMap<>();
        m3uLines.put(line, options);
    }

    @Nullable
    private M3uLine getM3uLine() {
        return m3uLines == null ? null : m3uLines.get(getIndex());
    }

    private record M3uLine(Map<String, String> properties, M3uHeaders headers, @Nullable Drm drm, boolean invalidLicenseUrl) {
    }

    public record M3uHeaders(Map<String, String> common, Map<String, String> manifest, Map<String, String> stream, Map<String, String> inline) {

        private boolean isEmpty() {
            return common.isEmpty() && manifest.isEmpty() && stream.isEmpty() && inline.isEmpty();
        }

        private boolean hasScopedHeaders() {
            return !manifest.isEmpty() || !stream.isEmpty();
        }

        private Map<String, String> resolve(Map<String, String> defaults, Map<String, String> scoped) {
            Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            headers.putAll(defaults);
            headers.putAll(common);
            headers.putAll(scoped);
            headers.putAll(inline);
            return headers;
        }
    }

    public String getNumber() {
        return TextUtils.isEmpty(number) ? "" : number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public Channel setNumber(int number) {
        setNumber(String.format(Locale.getDefault(), "%03d", number));
        return this;
    }

    public String getLogo() {
        return TextUtils.isEmpty(logo) ? "" : logo;
    }

    public void setLogo(String logo) {
        this.logo = logo;
    }

    public String getEpg() {
        return TextUtils.isEmpty(epg) ? "" : epg;
    }

    public void setEpg(String epg) {
        this.epg = epg;
        this.epgFromLive = false;
    }

    public boolean hasEpgOverride() {
        return !epgFromLive && getEpg().startsWith("http");
    }

    public int getEpgHistoryDays() {
        if (!getEpg().contains(EPG_DATE)) return 0;
        int days = getCatchup().getDays();
        return days > 0 && hasCatchup() && !getCatchup().isEmpty() ? days : 0;
    }

    public long getCatchupStart(LocalDate today, ZoneId zoneId) {
        int days = getCatchup().getDays();
        return days == 0 ? 0 : today.minusDays(days).atStartOfDay(zoneId).toInstant().toEpochMilli();
    }

    public String getName() {
        return name == null ? "" : name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getShow() {
        return TextUtils.isEmpty(show) ? getName() : show;
    }

    public void setShow(String show) {
        this.show = show;
    }

    public String getUa() {
        return TextUtils.isEmpty(ua) ? "" : ua;
    }

    public void setUa(String ua) {
        this.ua = ua;
    }

    public String getClick() {
        return TextUtils.isEmpty(click) ? "" : click;
    }

    public void setClick(String click) {
        this.click = click;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getOrigin() {
        return TextUtils.isEmpty(origin) ? "" : origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public String getReferer() {
        return TextUtils.isEmpty(referer) ? "" : referer;
    }

    public void setReferer(String referer) {
        this.referer = referer;
    }

    public String getTvgId() {
        return tvgId == null || tvgId.isEmpty() ? getTvgName() : tvgId;
    }

    public void setTvgId(String tvgId) {
        this.tvgId = tvgId;
    }

    public String getTvgName() {
        return tvgName == null || tvgName.isEmpty() ? getName() : tvgName;
    }

    public void setTvgName(String tvgName) {
        this.tvgName = tvgName;
    }

    public Catchup getCatchup() {
        return catchup == null ? new Catchup() : catchup;
    }

    public void setCatchup(Catchup catchup) {
        this.catchup = catchup;
    }

    public Map<String, String> getHeader() {
        return header == null ? new HashMap<>() : header;
    }

    public void setHeader(Map<String, String> header) {
        this.header = header;
    }

    public Integer getParse() {
        return parse == null ? 0 : parse;
    }

    public void setParse(Integer parse) {
        this.parse = parse;
    }

    public Drm getDrm() {
        M3uLine line = getM3uLine();
        return line == null ? drm : line.drm();
    }

    public void setDrm(Drm drm) {
        this.drm = drm;
    }

    public Group getGroup() {
        return group;
    }

    public void setGroup(Group group) {
        this.group = group;
    }

    public Epg getData() {
        return getData(ZoneId.systemDefault());
    }

    public synchronized void setData(Epg data) {
        List<Epg> days = new ArrayList<>(getDataList());
        days.removeIf(epg -> epg.equal(data.getDate()));
        days.add(data);
        dataList = days;
    }

    public synchronized void setXmlData(Collection<Epg> days, boolean replace) {
        Map<String, Epg> merged = new LinkedHashMap<>();
        for (Epg epg : getDataList()) merged.put(epg.getDate(), epg);
        for (Epg epg : days) {
            if (replace) merged.put(epg.getDate(), epg);
            else merged.putIfAbsent(epg.getDate(), epg);
        }
        List<Epg> result = new ArrayList<>(merged.values());
        if (replace) result.sort(Comparator.comparing(Epg::getDate));
        dataList = result;
    }

    public Epg getData(ZoneId zoneId) {
        return getData(zoneId, LocalDate.now(zoneId));
    }

    Epg getData(ZoneId zoneId, LocalDate day) {
        return getData(zoneId, day, false);
    }

    public Epg getGuide(ZoneId zoneId) {
        return getData(zoneId, LocalDate.now(zoneId), true);
    }

    private Epg getData(ZoneId zoneId, LocalDate day, boolean guide) {
        String date = day.format(Formatters.DATE);
        long midnight = day.atStartOfDay(zoneId).toInstant().toEpochMilli();
        long nextMidnight = day.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli();
        long guideEnd = guide && getEpg().contains(EPG_DATE) ? day.plusDays(2).atStartOfDay(zoneId).toInstant().toEpochMilli() : nextMidnight;
        boolean showHistory = guide && getEpgHistoryDays() > 0;
        Set<EpgData> programs = new LinkedHashSet<>();
        for (Epg epg : getDataList()) {
            if (guide && epg.isXml()) programs.addAll(epg.getList());
            else addPrograms(programs, epg, date, midnight, nextMidnight, guideEnd, showHistory);
        }
        Epg result = Epg.create(getTvgId(), date);
        result.getList().addAll(programs);
        result.getList().sort(Comparator.comparingLong(EpgData::getStartTime));
        return result;
    }

    private static void addPrograms(Set<EpgData> programs, Epg epg, String date, long midnight, long nextMidnight, long guideEnd, boolean showHistory) {
        List<EpgData> entries = epg.getList();
        boolean headerToday = epg.equal(date);
        boolean includeHistory = showHistory || headerToday || entries.stream().anyMatch(item -> startsWithin(item, midnight, nextMidnight));
        for (EpgData item : entries) {
            boolean include = item.isValidRange() ? item.getStartTime() < guideEnd && (includeHistory || item.getEndTime() > midnight) : headerToday;
            if (include) programs.add(item);
        }
    }

    private static boolean startsWithin(EpgData item, long start, long end) {
        return item.isValidRange() && item.getStartTime() >= start && item.getStartTime() < end;
    }

    public List<Epg> getDataList() {
        List<Epg> days = dataList;
        return days == null ? Collections.emptyList() : Collections.unmodifiableList(days);
    }

    public synchronized void setDataList(List<Epg> list) {
        this.dataList = new ArrayList<>(list);
    }

    public int getIndex() {
        return index;
    }

    public void setIndex(int index) {
        this.index = Math.max(index, 0);
    }

    public void setIndex(String line) {
        int position = findLine(line);
        if (position != -1) setIndex(position);
    }

    public int findLine(String line) {
        int exact = getUrls().indexOf(line);
        if (exact != -1) return exact;
        for (int i = 0; i < getUrls().size(); i++) {
            String url = getUrls().get(i);
            int separator = url.indexOf('$');
            if (separator != -1 && line.equals(url.substring(0, separator))) return i;
        }
        return -1;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    public void setSelected(Channel item) {
        this.selected = item.equals(this);
    }

    public int getLineVisible() {
        return isOnly() ? View.GONE : View.VISIBLE;
    }

    public void loadLogo(ImageView view) {
        ImgUtil.load(getName(), getLogo(), view, false);
    }

    public void switchLine(boolean next) {
        List<?> urls = getUrls();
        if (urls.isEmpty()) return;
        int size = urls.size();
        int step = next ? 1 : -1;
        setIndex((getIndex() + step + size) % size);
    }

    public String getCurrent() {
        String url = getLineUrl();
        return (getDrm() != null) ? url : url.split("\\$")[0];
    }

    public String getLineUrl() {
        return getUrls().isEmpty() ? "" : getUrls().get(getIndex());
    }

    public boolean isOnly() {
        return getUrls().size() == 1;
    }

    public boolean isLast() {
        return getUrls().isEmpty() || getIndex() == getUrls().size() - 1;
    }

    public boolean isRtsp() {
        return getCurrent().startsWith("rtsp");
    }

    public boolean hasCatchup() {
        Catchup catchup = getCatchup();
        if (!catchup.isEmpty() && catchup.getRegex().isEmpty()) return true;
        String url = getCurrent();
        if (catchup.isEmpty() && url.contains("/PLTV/")) {
            catchup = Catchup.PLTV(catchup.getDays());
            setCatchup(catchup);
        }
        return catchup.getRegex().isEmpty() ? !catchup.isEmpty() : catchup.match(url);
    }

    public String getLine() {
        return getLine(getIndex());
    }

    public String getLine(int position) {
        if (getUrls().size() <= 1) return "";
        String[] sp = getUrls().get(position).split("\\$");
        if (sp.length > 1 && !sp[1].isEmpty()) return sp[1];
        return ResUtil.getString(R.string.live_line, position + 1);
    }

    public Channel group(Group group) {
        setGroup(group);
        return this;
    }

    public void live(Live live) {
        auth = live.getAuth();
        applyPlaybackDefaults(live);
        if (live.getEpg().contains("{") && !getEpg().startsWith("http")) {
            setEpg(live.getEpgApi().replace("{id}", getTvgId()).replace("{name}", getTvgName()).replace("{epg}", getEpg()));
            epgFromLive = true;
        }
        if (live.getLogo().contains("{") && !getLogo().startsWith("http")) setLogo(live.getLogo().replace("{id}", getTvgId()).replace("{name}", getTvgName()).replace("{logo}", getLogo()));
    }

    public void applyPlaybackDefaults(Live live) {
        if (!live.getUa().isEmpty() && getUa().isEmpty()) setUa(live.getUa());
        if (!live.getClick().isEmpty() && getClick().isEmpty()) setClick(live.getClick());
        if (!live.getHeader().isEmpty() && getHeader().isEmpty()) setHeader(live.getHeader());
        if (!live.getOrigin().isEmpty() && getOrigin().isEmpty()) setOrigin(live.getOrigin());
        if (!live.getCatchup().isEmpty() && getCatchup().isEmpty()) setCatchup(Catchup.decide(getCatchup(), live.getCatchup()));
        if (!live.getReferer().isEmpty() && getReferer().isEmpty()) setReferer(live.getReferer());
    }

    public Map<String, String> getHeaders() {
        M3uLine line = getM3uLine();
        return line == null ? getDefaultHeaders() : line.headers().resolve(getDefaultHeaders(), line.headers().stream());
    }

    @Nullable
    public Map<String, String> getManifestHeaders() {
        M3uLine line = getM3uLine();
        return line == null || !line.headers().hasScopedHeaders() ? null : line.headers().resolve(getDefaultHeaders(), line.headers().manifest());
    }

    private Map<String, String> getDefaultHeaders() {
        Map<String, String> headers = new HashMap<>(getHeader());
        if (!getUa().isEmpty()) headers.put(HttpHeaders.USER_AGENT, getUa());
        if (!getOrigin().isEmpty()) headers.put(HttpHeaders.ORIGIN, getOrigin());
        if (!getReferer().isEmpty()) headers.put(HttpHeaders.REFERER, getReferer());
        return headers;
    }

    public Channel copy(Channel item) {
        m3uKey = item.m3uKey;
        legacyFavorite = item.legacyFavorite;
        setCatchup(item.getCatchup());
        timeshift = item.timeshift;
        setReferer(item.getReferer());
        setTvgName(item.getTvgName());
        setHeader(item.getHeader());
        setNumber(item.getNumber());
        setOrigin(item.getOrigin());
        setFormat(item.getFormat());
        setParse(item.getParse());
        setClick(item.getClick());
        setTvgId(item.getTvgId());
        setLogo(item.getLogo());
        setName(item.getName());
        setShow(item.getShow());
        setUrls(item.getUrls());
        m3uLines = item.m3uLines == null ? null : new HashMap<>(item.m3uLines);
        setDataList(item.getDataList());
        setDrm(item.drm);
        epg = item.getEpg();
        epgFromLive = item.epgFromLive;
        auth = item.auth;
        setUa(item.getUa());
        return this;
    }

    public void applyAuth(Result result) {
        result.setAuth(auth == null ? Auth.Context.NONE : auth);
        result.addHeaders(result.getAuth().getHeaders(result.getRealUrl(), result.getHeader()));
    }

    public Result result() {
        if (hasInvalidM3uLicenseUrl()) return Result.error(ResUtil.getString(R.string.error_live_license_url));
        Result result = new Result();
        result.setTimeshift(timeshift);
        result.setDrm(getDrm());
        result.setUrl(getCurrent());
        result.setClick(getClick());
        result.setParse(getParse());
        result.setFormat(getFormat());
        result.setHeader(getHeaders());
        result.setManifestHeaders(getManifestHeaders());
        result.setHlsSampleAesConfig(getHlsSampleAesConfig());
        return result;
    }

    private boolean hasInvalidM3uLicenseUrl() {
        M3uLine line = getM3uLine();
        return line != null && line.invalidLicenseUrl();
    }

    @Nullable
    private HlsSampleAesConfig getHlsSampleAesConfig() {
        Map<String, String> options = getM3uProperties(getIndex());
        if (options.isEmpty()) return null;
        return new HlsSampleAesConfig(Util.getBytesFromHexString(options.get(SAMPLE_AES_KEY)), Util.getBytesFromHexString(options.get(SAMPLE_AES_IV)));
    }

    public Channel trans() {
        if (Trans.pass()) return this;
        this.show = Trans.s2t(name);
        return this;
    }

    public boolean hasM3uKey() {
        return m3uKey != null;
    }

    public String getSelectionKey() {
        return hasM3uKey() ? m3uKey : getName();
    }

    public void setM3uKey(String key, boolean legacyFavorite) {
        m3uKey = key;
        this.legacyFavorite = legacyFavorite;
    }

    public boolean isFavorite(Predicate<String> exists) {
        return exists.test(getSelectionKey()) || legacyFavorite && exists.test(getName());
    }

    @Nullable
    public String getLegacyFavoriteKey() {
        return legacyFavorite ? getName() : null;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof Channel it)) return false;
        if (hasM3uKey() || it.hasM3uKey()) return Objects.equals(m3uKey, it.m3uKey);
        String name1 = getName(), name2 = it.getName();
        String number1 = getNumber(), number2 = it.getNumber();
        if (!name1.isEmpty() && !name2.isEmpty()) return Objects.equals(name1, name2);
        if (!number1.isEmpty() && !number2.isEmpty()) return Objects.equals(number1, number2);
        return false;
    }

    @Override
    public int hashCode() {
        if (hasM3uKey()) return m3uKey.hashCode();
        String name = getName(), number = getNumber();
        if (!name.isEmpty()) return Objects.hash(name);
        if (!number.isEmpty()) return Objects.hash(number);
        return 0;
    }
}
