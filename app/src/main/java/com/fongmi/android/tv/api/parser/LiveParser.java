package com.fongmi.android.tv.api.parser;

import android.net.Uri;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;

import com.fongmi.android.tv.api.loader.BaseLoader;
import com.fongmi.android.tv.bean.Catchup;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.ClearKey;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.exception.ExtractException;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.Crypto;
import com.github.catvod.utils.Json;
import com.google.common.net.HttpHeaders;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.Response;

public class LiveParser {

    private static final String TAG = LiveParser.class.getSimpleName();
    private static final Gson GSON = new Gson();
    private static final Pattern URL_SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*://");
    private static final Pattern SAMPLE_AES_VALUE = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Pattern M3U = Pattern.compile("^(?!.*#genre#).*#EXTM3U.*", Pattern.MULTILINE);
    private static final Pattern LINE = Pattern.compile("[^\\r\\n]+");
    private static final Pattern ATTRIBUTE = Pattern.compile("\\s+([^\\s=\"]+)=(?:\"([^\"]*)\"|([^\\s\"]+))");

    public static void start(Live live) throws Exception {
        if (!live.getGroups().isEmpty()) return;
        String text = getText(live);
        if (Json.isArray(text)) json(live, text);
        else text(live, text);
    }

    private static String getText(Live live) throws Exception {
        live.setAuth(null);
        if (!live.getApi().isEmpty()) return live.spider().liveContent(live.getUrl());
        BaseLoader.get().requireProxy(live.getUrl());
        String url = UrlUtil.convert(live.getUrl());
        if (!url.startsWith("http")) return "";
        Map<String, String> headers = live.getHeaders();
        try (Response response = OkHttp.newCall(url, headers, Auth.Context.NONE).execute()) {
            String text = response.body().string();
            if (live.getUrl().startsWith("proxy://") && !response.isSuccessful()) throw new ExtractException(text);
            if (response.isSuccessful()) live.setAuth(Auth.capture(live.getUrl(), headers, response.request().url().toString(), response.request().header(HttpHeaders.AUTHORIZATION)));
            return text;
        }
    }

    public static void text(Live live, String text) {
        if (!live.getGroups().isEmpty()) return;
        if (text.contains("#EXTM3U") && M3U.matcher(text).find()) m3u(live, text);
        else txt(live, text);
        apply(live);
    }

    private static void json(Live live, String text) {
        live.getGroups().addAll(Group.arrayFrom(text));
        apply(live);
    }

    private static void apply(Live live) {
        int number = 0;
        for (Group group : live.getGroups()) {
            for (Channel channel : group.trans().getChannel()) {
                if (channel.getNumber().isEmpty()) channel.setNumber(++number);
                channel.trans().live(live);
            }
        }
    }

    private static String getLine(Matcher lines) {
        String line = lines.group();
        return lines.start() == 0 && line.startsWith("\ufeff") ? line.substring(1) : line;
    }

    private static void m3u(Live live, String text) {
        Map<Group, List<M3uEntry>> entries = new IdentityHashMap<>();
        Map<String, Group> groupsByTitle = new HashMap<>();
        Map<String, Group> groupsByName = new HashMap<>();
        Setting setting = new Setting(true);
        Catchup catchup = Catchup.create();
        M3uEntry entry = null;
        Matcher lines = LINE.matcher(text);
        Matcher attributes = ATTRIBUTE.matcher("");
        while (lines.find()) {
            if (Thread.interrupted()) break;
            String line = getLine(lines);
            if (line.startsWith("#EXTM3U")) {
                M3uMetadata header = M3uMetadata.read(attributes, line, false);
                catchup = header.getCatchup();
                if (live.getEpg().isEmpty()) live.setEpg(header.getEpg());
            } else if (line.startsWith("#EXTINF:")) {
                setting.clearSampleAes();
                if (entry != null && !entry.hasLines()) setting.clear();
                M3uMetadata metadata = M3uMetadata.read(attributes, line, true);
                Group group = groupsByTitle.computeIfAbsent(metadata.group, title -> findM3uGroup(live, groupsByName, title));
                entry = new M3uEntry(metadata, catchup);
                entries.computeIfAbsent(group, item -> new ArrayList<>()).add(entry);
            } else if (!setting.read(line) && !line.startsWith("#") && line.contains("://")) {
                if (entry != null) setting.addM3uLine(entry.channel, line);
                setting.clear();
            }
        }
        finishM3u(live, entries);
    }

    private static Group findM3uGroup(Live live, Map<String, Group> groupsByName, String title) {
        Group group = Group.create(title, live.isPass());
        Group existing = groupsByName.putIfAbsent(group.getName(), group);
        if (existing != null) return existing;
        live.getGroups().add(group);
        return group;
    }

    private static void finishM3u(Live live, Map<Group, List<M3uEntry>> entries) {
        Map<String, Integer> names = new HashMap<>();
        for (Group group : live.getGroups()) {
            List<M3uEntry> channels = mergeM3uEntries(live, entries.getOrDefault(group, List.of()));
            for (M3uEntry entry : channels) names.merge(entry.station.name(), 1, Integer::sum);
            entries.put(group, channels);
        }
        for (Group group : live.getGroups()) publishM3uGroup(live, group, entries.getOrDefault(group, List.of()), names);
    }

    private static List<M3uEntry> mergeM3uEntries(Live live, List<M3uEntry> entries) {
        Map<M3uCandidate, Map<M3uStation, M3uStation>> matches = indexM3uCandidates(live, entries);
        List<M3uEntry> channels = new ArrayList<>(entries.size());
        Map<M3uVariant, M3uEntry> variants = new HashMap<>();
        for (M3uEntry entry : entries) {
            if (!entry.hasLines()) continue;
            M3uStation station = entry.station;
            M3uCandidate candidate = entry.candidate;
            if (candidate != null) {
                Map<M3uStation, M3uStation> stationMatches = matches.get(candidate);
                if (stationMatches != null) station = stationMatches.get(station);
                M3uEntry first = variants.putIfAbsent(new M3uVariant(station, candidate.playback()), entry);
                if (first != null) {
                    first.addLines(entry.channel);
                    continue;
                }
            }
            entry.setStation(station);
            channels.add(entry);
        }
        return channels;
    }

    private static Map<M3uCandidate, Map<M3uStation, M3uStation>> indexM3uCandidates(Live live, List<M3uEntry> entries) {
        Map<String, Integer> names = new HashMap<>();
        for (M3uEntry entry : entries) if (entry.hasLines()) names.merge(entry.station.name(), 1, Integer::sum);
        Map<M3uCandidate, Set<M3uStation>> candidates = new HashMap<>();
        for (M3uEntry entry : entries) {
            if (!entry.hasLines() || names.get(entry.station.name()) == 1) continue;
            candidates.computeIfAbsent(entry.preparePlayback(live), key -> new HashSet<>()).add(entry.station);
        }
        Map<M3uCandidate, Map<M3uStation, M3uStation>> matches = new HashMap<>();
        candidates.forEach((key, stations) -> {
            if (stations.size() > 1) matches.put(key, indexM3uStations(stations));
        });
        return matches;
    }

    private static Map<M3uStation, M3uStation> indexM3uStations(Set<M3uStation> stations) {
        List<M3uStation> ordered = new ArrayList<>(stations);
        ordered.sort(Comparator.comparingInt(M3uStation::specificity).reversed());
        Map<M3uStation, M3uStation> matches = new HashMap<>();
        for (M3uStation station : ordered) {
            int stationMask = station.fieldMask();
            for (int mask = 0; mask <= stationMask; mask++) {
                if ((mask & stationMask) != mask) continue;
                M3uStation partial = mask == stationMask ? station : station.withFields(mask);
                if (stations.contains(partial)) matches.merge(partial, station, (best, other) -> best.includes(other) ? best : partial);
            }
        }
        return matches;
    }

    private static void publishM3uGroup(Live live, Group group, List<M3uEntry> channels, Map<String, Integer> names) {
        Map<M3uStation, Integer> variants = new HashMap<>();
        for (M3uEntry entry : channels) if (entry.candidate != null) variants.merge(entry.station, 1, Integer::sum);
        for (M3uEntry entry : channels) {
            String key = entry.getKey(live, group, variants.getOrDefault(entry.station, 0) > 1);
            entry.channel.setM3uKey(key, names.get(entry.station.name()) == 1);
            group.getChannel().add(entry.channel);
        }
    }

    private static class M3uEntry {

        private final Channel channel;
        private M3uStation station;
        private M3uCandidate candidate;

        private M3uEntry(M3uMetadata metadata, Catchup catchup) {
            station = new M3uStation(metadata.name, metadata.id, metadata.alias, metadata.number);
            channel = Channel.create(station.name());
            channel.setUa(metadata.ua);
            channel.setLogo(metadata.logo);
            channel.setCatchup(Catchup.decide(metadata.getCatchup(), catchup));
        }

        private boolean hasLines() {
            return !channel.getUrls().isEmpty();
        }

        private M3uCandidate preparePlayback(Live live) {
            channel.applyPlaybackDefaults(live);
            return candidate = new M3uCandidate(station.name(), M3uPlayback.from(channel));
        }

        private void setStation(M3uStation station) {
            this.station = station;
            channel.setTvgId(station.id());
            channel.setTvgName(station.alias());
            channel.setNumber(station.number());
        }

        private void addLines(Channel item) {
            channel.appendM3uLines(item);
            if (channel.getLogo().isEmpty()) channel.setLogo(item.getLogo());
        }

        private String getKey(Live live, Group group, boolean includePlayback) {
            String playback = includePlayback ? GSON.toJson(candidate.playback().identity()) : "";
            String identity = GSON.toJson(List.of(live.getName(), group.getName(), station.name(), station.id(), station.alias(), station.number(), playback));
            return Channel.M3U_KEY_PREFIX + Crypto.sha256(identity);
        }
    }

    private record M3uCandidate(String name, M3uPlayback playback) {
    }

    private record M3uVariant(M3uStation station, M3uPlayback playback) {
    }

    private record M3uPlayback(M3uArchive archive, Map<String, String> headers, String format, String click, int parse, List<?> license, @Nullable Map<String, String> manifest) {

        private static M3uPlayback from(Channel channel) {
            Catchup catchup = channel.getCatchup();
            M3uArchive archive = new M3uArchive(catchup.getType(), catchup.getDays(), catchup.getRegex(), catchup.getSource(), catchup.getReplace());
            Drm drm = channel.getDrm();
            String format = channel.getFormat();
            Map<String, String> manifest = channel.getManifestHeaders();
            return new M3uPlayback(archive, new TreeMap<>(channel.getHeaders()), format == null ? "" : format, channel.getClick(), channel.getParse(),
                    drm == null ? List.of() : getLicenseIdentity(drm), manifest == null ? null : new TreeMap<>(manifest));
        }

        private static List<?> getLicenseIdentity(Drm drm) {
            List<?> identity = List.of(drm.getType(), drm.getKey(), drm.isForceKey(), new TreeMap<>(drm.getHeader()));
            return drm.hasLicenseFormat() ? List.of(identity, drm.getRequestTemplate(), drm.getResponseFormat()) : identity;
        }

        private List<?> identity() {
            List<?> settings = List.of(archive.identity(), headers, format, click, parse, license);
            return manifest == null ? settings : List.of(settings, manifest);
        }
    }

    private record M3uArchive(String type, int days, String regex, String source, String replace) {

        private List<?> identity() {
            return List.of(type, days, regex, source, replace);
        }
    }

    private record M3uStation(String name, String id, String alias, String number) {

        private static final int ID = 1;
        private static final int ALIAS = 2;
        private static final int NUMBER = 4;

        private int fieldMask() {
            int mask = 0;
            if (!id.isEmpty()) mask |= ID;
            if (!alias.isEmpty()) mask |= ALIAS;
            if (!number.isEmpty()) mask |= NUMBER;
            return mask;
        }

        private int specificity() {
            return Integer.bitCount(fieldMask());
        }

        private M3uStation withFields(int mask) {
            return new M3uStation(name, (mask & ID) == 0 ? "" : id, (mask & ALIAS) == 0 ? "" : alias, (mask & NUMBER) == 0 ? "" : number);
        }

        boolean includes(M3uStation other) {
            return includes(id, other.id) && includes(alias, other.alias) && includes(number, other.number);
        }

        private static boolean includes(String value, String other) {
            return other.isEmpty() || value.equals(other);
        }
    }

    private static class M3uMetadata {

        private String name = "";
        private String group = "";
        private String id = "";
        private String alias = "";
        private String number = "";
        private String ua = "";
        private String logo = "";
        private String tvgUrl = "";
        private String urlTvg = "";
        private String catchupType = "";
        private String catchupSource = "";
        private String catchupReplace = "";
        private String catchupDays;

        private static M3uMetadata read(Matcher attributes, String line, boolean channel) {
            M3uMetadata metadata = new M3uMetadata();
            int separator = channel ? findNameSeparator(line) : -1;
            if (separator != -1) metadata.name = line.substring(separator + 1).trim();
            attributes.reset(line).region(0, separator == -1 ? line.length() : separator);
            while (attributes.find()) metadata.readAttribute(attributes);
            return metadata;
        }

        private void readAttribute(Matcher attribute) {
            String quoted = attribute.group(2);
            String value = (quoted == null ? attribute.group(3) : quoted).trim();
            switch (attribute.group(1)) {
                case "group-title" -> group = value;
                case "tvg-id" -> id = value;
                case "tvg-name" -> alias = value;
                case "tvg-chno" -> number = value;
                case "http-user-agent" -> ua = value;
                case "tvg-logo" -> logo = value;
                case "tvg-url", "x-tvg-url" -> tvgUrl = value;
                case "url-tvg", "x-url-tvg" -> urlTvg = value;
                case "catchup" -> catchupType = value;
                case "catchup-source" -> catchupSource = value;
                case "catchup-replace" -> catchupReplace = value;
                case "catchup-days" -> {
                    if (catchupDays == null) catchupDays = value;
                }
            }
        }

        private static int findNameSeparator(String line) {
            boolean quoted = false;
            for (int i = 0; i < line.length(); i++) {
                char character = line.charAt(i);
                if (character == '"') quoted = !quoted;
                else if (character == ',' && !quoted) return i;
            }
            return -1;
        }

        private String getEpg() {
            return tvgUrl.isEmpty() ? urlTvg : tvgUrl;
        }

        private Catchup getCatchup() {
            Catchup item = Catchup.create();
            item.setType(catchupType);
            item.setDays(catchupDays == null ? "" : catchupDays);
            item.setSource(catchupSource);
            item.setReplace(catchupReplace);
            return item;
        }
    }

    private static void txt(Live live, String text) {
        Setting setting = new Setting(false);
        Matcher lines = LINE.matcher(text);
        while (lines.find()) {
            if (Thread.interrupted()) break;
            String line = getLine(lines);
            if (setting.read(line)) continue;
            if (line.startsWith("#KODIPROP:") || line.startsWith("#EXTVLCOPT:")) continue;
            int separator = line.indexOf(',');
            if (separator == -1) continue;
            String name = line.substring(0, separator), source = line.substring(separator + 1);
            if (isTxtGroup(source)) {
                live.getGroups().add(Group.create(name, live.isPass()));
                setting.clear();
            } else if (source.contains("://")) {
                if (live.getGroups().isEmpty()) live.getGroups().add(Group.create());
                Group group = live.getGroups().get(live.getGroups().size() - 1);
                Channel channel = group.find(Channel.create(name));
                for (String url : source.split("#")) setting.addTxtLine(channel, url);
            }
        }
    }

    private static boolean isTxtGroup(String source) {
        int separator = source.indexOf(',');
        return (separator == -1 ? source : source.substring(0, separator)).trim().equals("#genre#");
    }

    private static class Setting {

        private static final int LICENSE_SECTION_COUNT = 4;
        private static final Channel.M3uHeaders EMPTY_HEADERS = new Channel.M3uHeaders(Map.of(), Map.of(), Map.of(), Map.of());

        private final boolean m3u;
        private final Map<String, String> header = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final Map<String, String> drmHeader = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final Map<String, String> commonHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final Map<String, String> manifestHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final Map<String, String> streamHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private String ua;
        private String key;
        private String type;
        private String click;
        private String format;
        private String origin;
        private String referer;
        private String requestTemplate;
        private String responseFormat;
        private String sampleAesKey;
        private String sampleAesIv;
        private Integer parse;
        private boolean forceKey;
        private boolean invalidLicenseUrl;
        private boolean invalidLicenseValue;

        private Setting(boolean m3u) {
            this.m3u = m3u;
        }

        private boolean read(String line) {
            if (line.startsWith("#EXTHTTP:")) {
                readJsonHeaders(line.substring("#EXTHTTP:".length()).trim());
                return true;
            }
            int separator = line.indexOf('=');
            if (separator == -1) return false;
            String name = line.substring(0, separator);
            String value = line.substring(separator + 1).trim();
            switch (name) {
                case "ua", "#EXTVLCOPT:http-user-agent" -> ua = value.replace("\"", "");
                case "referer", "#EXTVLCOPT:http-referrer" -> referer = value.replace("\"", "");
                case "origin", "#EXTVLCOPT:http-origin" -> origin = value;
                case "#EXTVLCOPT:http-cookie" -> header.put(HttpHeaders.COOKIE, value.replace("\"", ""));
                case "parse" -> readParse(value);
                case "click" -> click = value;
                case "format", "#KODIPROP:inputstream.adaptive.manifest_type" -> format = getMimeType(value);
                case "header" -> readJsonHeaders(value);
                case "forceKey" -> forceKey = Boolean.parseBoolean(value);
                case "#KODIPROP:inputstream.adaptive.license_key" -> readLicense(value);
                case "#KODIPROP:inputstream.adaptive.license_type" -> type = value;
                case "#KODIPROP:inputstream.adaptive.drm_legacy" -> readLegacyLicense(value);
                case "#KODIPROP:inputstream.adaptive.manifest_headers" -> readHeaderPairs(manifestHeaders, value, true);
                case "#KODIPROP:inputstream.adaptive.stream_headers" -> readHeaderPairs(streamHeaders, value, true);
                case "#KODIPROP:inputstream.adaptive.common_headers" -> readHeaderPairs(commonHeaders, value, true);
                case "#KODIPROP:" + Channel.SAMPLE_AES_KEY -> sampleAesKey = value;
                case "#KODIPROP:" + Channel.SAMPLE_AES_IV -> sampleAesIv = value;
                default -> {
                    return false;
                }
            }
            return true;
        }

        private void addTxtLine(Channel channel, String line) {
            int separator = line.indexOf('|');
            if (separator != -1) readUrlHeaders(header, line.substring(separator + 1));
            channel.getUrls().add(separator == -1 ? line : line.substring(0, separator));
            if (ua != null) channel.setUa(ua);
            if (origin != null) channel.setOrigin(origin);
            if (referer != null) channel.setReferer(referer);
            if (!header.isEmpty() || !commonHeaders.isEmpty() || !streamHeaders.isEmpty()) channel.setHeader(mergeTxtHeaders());
            Drm drm = getDrm();
            if (drm != null) channel.setDrm(drm);
            copyOptions(channel);
        }

        private Map<String, String> mergeTxtHeaders() {
            Map<String, String> headers = new LinkedHashMap<>(header);
            headers.putAll(commonHeaders);
            headers.putAll(streamHeaders);
            return headers;
        }

        private void addM3uLine(Channel channel, String line) {
            int separator = line.indexOf('|');
            String url = separator == -1 ? line : line.substring(0, separator);
            Map<String, String> inline = separator == -1 ? Map.of() : readInlineHeaders(line.substring(separator + 1));
            Drm drm = getDrm();
            boolean invalidLicense = hasInvalidLicenseUrl();
            channel.addM3uLine(url, drm == null && !invalidLicense ? getSampleAes() : Map.of(), getM3uHeaders(inline), drm, invalidLicense);
            copyOptions(channel);
        }

        private Map<String, String> readInlineHeaders(String value) {
            Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            readUrlHeaders(headers, value);
            return headers;
        }

        private void copyOptions(Channel channel) {
            if (parse != null) channel.setParse(parse);
            if (click != null) channel.setClick(click);
            if (format != null) channel.setFormat(format);
        }

        private Drm getDrm() {
            if (key == null || type == null || type.isEmpty()) return null;
            return Drm.create(key, type, Map.copyOf(drmHeader), forceKey).setLicenseFormat(requestTemplate, responseFormat);
        }

        private Channel.M3uHeaders getM3uHeaders(Map<String, String> inline) {
            if (ua == null && origin == null && referer == null && header.isEmpty() && commonHeaders.isEmpty() && manifestHeaders.isEmpty() && streamHeaders.isEmpty() && inline.isEmpty()) return EMPTY_HEADERS;
            Map<String, String> shared = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            shared.putAll(header);
            if (ua != null) shared.put(HttpHeaders.USER_AGENT, ua);
            if (origin != null) shared.put(HttpHeaders.ORIGIN, origin);
            if (referer != null) shared.put(HttpHeaders.REFERER, referer);
            shared.putAll(commonHeaders);
            return new Channel.M3uHeaders(Map.copyOf(shared), Map.copyOf(manifestHeaders), Map.copyOf(streamHeaders), Map.copyOf(inline));
        }

        private Map<String, String> getSampleAes() {
            if (sampleAesKey == null || sampleAesIv == null) return Map.of();
            if (!SAMPLE_AES_VALUE.matcher(sampleAesKey).matches() || !SAMPLE_AES_VALUE.matcher(sampleAesIv).matches()) return Map.of();
            return Map.of(Channel.SAMPLE_AES_KEY, sampleAesKey, Channel.SAMPLE_AES_IV, sampleAesIv);
        }

        private void readParse(String value) {
            try {
                parse = Integer.parseInt(value);
            } catch (NumberFormatException e) {
                Log.w(TAG, "Invalid playlist parse option");
                parse = null;
            }
        }

        private static String getMimeType(String value) {
            return switch (value) {
                case "mpd", "dash" -> MimeTypes.APPLICATION_MPD;
                case "hls" -> MimeTypes.APPLICATION_M3U8;
                default -> value;
            };
        }

        private void readLicense(String value) {
            clearLicense();
            if (value.isEmpty()) return;
            try {
                if (isHttpLicense(value)) readHttpLicense(value);
                else key = readClearKey(value);
            } catch (IllegalArgumentException | IllegalStateException | JsonParseException e) {
                Log.w(TAG, "Invalid playlist DRM configuration");
                clearLicense();
                invalidLicenseValue = true;
            }
        }

        private boolean hasInvalidLicenseUrl() {
            if (invalidLicenseUrl) return true;
            if (!invalidLicenseValue) return false;
            UUID scheme = Drm.getUUID(type);
            return C.WIDEVINE_UUID.equals(scheme) || C.PLAYREADY_UUID.equals(scheme);
        }

        private boolean isHttpLicense(String value) {
            return m3u ? value.regionMatches(true, 0, "http", 0, 4) || URL_SCHEME.matcher(value).find() : value.startsWith("http");
        }

        private void readLegacyLicense(String value) {
            int separator = value.indexOf('|');
            if (separator == -1) {
                Log.w(TAG, "Invalid playlist legacy DRM configuration");
                type = null;
                clearLicense();
            } else {
                type = value.substring(0, separator).trim();
                readLicense(value.substring(separator + 1).trim());
            }
        }

        private void readHttpLicense(String value) {
            String[] parts = value.split("\\|", LICENSE_SECTION_COUNT);
            key = m3u ? getHttpLicenseUrl(parts[0].trim()) : parts[0].trim();
            if (key == null) {
                invalidLicenseUrl = true;
                return;
            }
            if (parts.length > 1) readHeaderPairs(drmHeader, parts[1], false);
            if (parts.length > 2) requestTemplate = Uri.decode(parts[2].trim());
            if (parts.length > 3) responseFormat = parts[3].trim();
        }

        private static String getHttpLicenseUrl(String value) {
            Uri uri = Uri.parse(value);
            if (uri.getEncodedAuthority() == null || uri.getEncodedUserInfo() != null) return null;
            HttpUrl url = HttpUrl.parse(value);
            if (url == null || !url.username().isEmpty() || !url.password().isEmpty()) return null;
            return url.newBuilder().fragment(null).build().toString();
        }

        private static String readClearKey(String value) {
            if (value.startsWith("{")) {
                try {
                    ClearKey.objectFrom(value);
                    return value;
                } catch (Exception e) {
                    return ClearKey.get(value).toString();
                }
            }
            return ClearKey.get(value).toString();
        }

        private void readJsonHeaders(String value) {
            try {
                header.putAll(Json.toMap(Json.parse(value)));
            } catch (RuntimeException e) {
                Log.w(TAG, "Invalid playlist request headers");
            }
        }

        private void readUrlHeaders(Map<String, String> headers, String value) {
            if (m3u) for (String part : value.split("&")) readM3uUrlOptions(headers, part);
            else for (String part : value.split("\\|")) readHeaderPairs(headers, unwrapUrlHeaders(part), true);
        }

        private void readM3uUrlOptions(Map<String, String> headers, String value) {
            int start = 0;
            int pipe;
            while ((pipe = value.indexOf('|', start)) != -1) {
                String option = unwrapUrlHeaders(value.substring(start, pipe));
                if (startsIncompleteLicense(option)) break;
                readHeaderPair(headers, option, true);
                start = pipe + 1;
            }
            readHeaderPair(headers, unwrapUrlHeaders(value.substring(start)), true);
        }

        private static boolean startsIncompleteLicense(String option) {
            int separator = option.indexOf('=');
            if (separator == -1 || !"drmLicense".equals(decodeHeaderPart(option.substring(0, separator), true))) return false;
            return decodeHeaderPart(option.substring(separator + 1), true).split("\\|", LICENSE_SECTION_COUNT).length < LICENSE_SECTION_COUNT;
        }

        private static String unwrapUrlHeaders(String value) {
            String options = value.trim();
            return options.startsWith("headers=") ? options.substring("headers=".length()) : options;
        }

        private void readHeaderPairs(Map<String, String> headers, String value, boolean allowDrmOptions) {
            for (String pair : value.split("&")) readHeaderPair(headers, pair, allowDrmOptions);
        }

        private void readHeaderPair(Map<String, String> headers, String pair, boolean allowDrmOptions) {
            int separator = pair.indexOf('=');
            if (separator == -1) return;
            String name = decodeHeaderPart(pair.substring(0, separator), allowDrmOptions);
            String content = decodeHeaderPart(pair.substring(separator + 1), allowDrmOptions);
            if (allowDrmOptions && "drmScheme".equals(name)) type = content;
            else if (allowDrmOptions && "drmLicense".equals(name)) readLicense(content);
            else if (!name.isEmpty()) headers.put(name, content);
        }

        private static String decodeHeaderPart(String value, boolean unquote) {
            return Uri.decode(unquote ? value.trim().replace("\"", "") : value.trim());
        }

        private void clear() {
            ua = null;
            type = null;
            parse = null;
            click = null;
            format = null;
            origin = null;
            referer = null;
            forceKey = false;
            clearLicense();
            clearSampleAes();
            header.clear();
            commonHeaders.clear();
            manifestHeaders.clear();
            streamHeaders.clear();
        }

        private void clearLicense() {
            key = null;
            invalidLicenseUrl = false;
            invalidLicenseValue = false;
            requestTemplate = null;
            responseFormat = null;
            drmHeader.clear();
        }

        private void clearSampleAes() {
            sampleAesKey = null;
            sampleAesIv = null;
        }
    }
}
