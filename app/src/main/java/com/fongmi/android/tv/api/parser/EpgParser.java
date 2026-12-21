package com.fongmi.android.tv.api.parser;

import android.util.Log;

import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.bean.Tv;
import com.fongmi.android.tv.utils.Formatters;
import com.github.catvod.net.Download;
import com.github.catvod.utils.Archive;
import com.github.catvod.utils.Crypto;
import com.github.catvod.utils.Path;

import org.simpleframework.xml.core.Persister;
import org.simpleframework.xml.stream.InputNode;
import org.simpleframework.xml.stream.NodeBuilder;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.StringReader;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class EpgParser {

    private static final String TAG = EpgParser.class.getSimpleName();
    private static final Pattern XML_TIME = Pattern.compile("(\\d{4}(?:\\d{2}){0,5})(?:\\s*(Z|UTC|GMT|[+-]\\d{2}:?\\d{2}))?");
    private static final DateTimeFormatter XML_DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final Comparator<EpgData> START_TIME = Comparator.comparingLong(EpgData::getStartTime);

    private static OffsetDateTime parseFull(String source, ZoneId zoneId) {
        try {
            Matcher matcher = XML_TIME.matcher(source.trim());
            if (!matcher.matches()) return null;
            String time = matcher.group(1);
            LocalDateTime date = LocalDateTime.parse(time + "0101000000".substring(time.length() - 4), XML_DATE);
            String offset = matcher.group(2);
            if (offset == null) return date.atZone(zoneId).toOffsetDateTime();
            return date.atOffset(offset.equals("UTC") || offset.equals("GMT") ? ZoneOffset.UTC : ZoneOffset.of(offset));
        } catch (DateTimeException e) {
            return null;
        }
    }

    public static synchronized void start(Live live, String url) throws Exception {
        checkInterrupted();
        long t0 = System.currentTimeMillis();
        XmlData data = loadXml(url, Path.epg(Crypto.md5(url) + ".xml"));
        ProgrammeResult result = processProgramme(data, prepareLiveChannels(live), live.getZoneId());
        checkInterrupted();
        bindResultsToLive(live, result);
        Log.i(TAG, "start done elapsed=" + (System.currentTimeMillis() - t0) + "ms");
    }

    public static Epg getEpg(String xml, String key, ZoneId zoneId) {
        return getEpg(xml, key, null, zoneId);
    }

    public static Epg getEpg(String xml, String key, String date, ZoneId zoneId) {
        Map<String, Epg> days = getEpgDays(xml, key, zoneId);
        if (days.isEmpty()) return new Epg();
        return date == null ? days.values().iterator().next() : days.getOrDefault(date, new Epg());
    }

    public static Map<String, Epg> getEpgDays(String xml, String key, ZoneId zoneId) {
        try {
            XmlData data = parseXmlData(NodeBuilder.read(new StringReader(xml)));
            Map<String, Set<String>> channels = mapEpgChannels(data, key);
            return createDays(key, processProgramme(data, channels, zoneId).programmes.get(key));
        } catch (Exception e) {
            Log.w(TAG, "getEpg parse failed key=" + key + ": " + e.getMessage());
            return Map.of();
        }
    }

    private static Map<String, Set<String>> mapEpgChannels(XmlData data, String key) {
        Set<String> target = Set.of(key);
        if (data.ids.contains(key) || data.programmes.size() != 1 || hasDisplayName(data, key)) return Map.of(key, target);
        return Map.of(key, target, data.programmes.keySet().iterator().next(), target);
    }

    private static boolean hasDisplayName(XmlData data, String key) {
        return data.channels.values().stream().flatMap(List::stream).flatMap(channel -> channel.getDisplayName().stream()).anyMatch(name -> name.getText().equals(key));
    }

    private static XmlData loadXml(String url, File file) throws Exception {
        if (isFresh(file)) {
            try {
                return parseXmlData(file);
            } catch (Exception e) {
                checkInterrupted();
                Log.w(TAG, "Invalid EPG cache; retrying download");
            }
        }
        File download = File.createTempFile("epg-", ".download", Path.epg());
        File xml = null;
        try {
            Download.create(url, download).get();
            checkInterrupted();
            File source = download;
            if (isGzip(download)) {
                xml = File.createTempFile("epg-", ".xml", Path.epg());
                if (!Archive.gzipDecompress(download, xml)) throw new IOException("Invalid EPG gzip");
                source = xml;
            }
            return cacheXml(source, file);
        } finally {
            Path.clear(download);
            Path.clear(xml);
        }
    }

    private static XmlData cacheXml(File source, File file) throws Exception {
        XmlData data = parseXmlData(source);
        checkInterrupted();
        Path.move(source, file);
        return data;
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static boolean isFresh(File file) {
        return Path.exists(file) && isToday(file.lastModified()) && System.currentTimeMillis() - file.lastModified() <= TimeUnit.HOURS.toMillis(6);
    }

    private static boolean isGzip(File file) {
        try (FileInputStream fis = new FileInputStream(file)) {
            return (fis.read() | (fis.read() << 8)) == 0x8B1F;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isToday(long millis) {
        return LocalDate.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).equals(LocalDate.now());
    }

    private static Map<String, Set<String>> prepareLiveChannels(Live live) {
        Map<String, Set<String>> map = new HashMap<>();
        List<Channel> channels = live.getGroups().stream().flatMap(group -> group.getChannel().stream()).toList();
        for (Channel channel : channels) if (!channel.getTvgId().isEmpty()) map.put(channel.getTvgId(), Set.of(channel.getTvgId()));
        Set<String> ids = new HashSet<>(map.keySet());
        for (Channel channel : channels) addChannelAliases(map, ids, channel);
        return map;
    }

    private static void addChannelAliases(Map<String, Set<String>> map, Set<String> ids, Channel channel) {
        for (String alias : List.of(channel.getTvgName(), channel.getName())) if (!alias.isEmpty() && !ids.contains(alias)) map.computeIfAbsent(alias, key -> new LinkedHashSet<>()).add(channel.getTvgId());
    }

    private static XmlData parseXmlData(File file) throws Exception {
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file))) {
            return parseXmlData(NodeBuilder.read(input));
        }
    }

    private static XmlData parseXmlData(InputNode root) throws Exception {
        if (root == null || !"tv".equals(root.getName())) throw new IOException("Invalid XMLTV root");
        return new XmlData(new Persister().read(Tv.class, root, false));
    }

    private static ProgrammeResult processProgramme(XmlData data, Map<String, Set<String>> liveChannelMap, ZoneId zoneId) throws InterruptedIOException {
        ProgrammeResult result = new ProgrammeResult(new HashMap<>(), new HashMap<>());
        for (String xmlId : data.ids) processChannel(data, liveChannelMap, zoneId, xmlId, result);
        return result;
    }

    private static void processChannel(XmlData data, Map<String, Set<String>> liveChannelMap, ZoneId zoneId, String xmlId, ProgrammeResult result) throws InterruptedIOException {
        checkInterrupted();
        Set<String> targets = findTargetChannels(xmlId, liveChannelMap, data);
        if (targets.isEmpty()) return;
        List<EpgData> entries = getProgrammeData(data.programmes.getOrDefault(xmlId, List.of()), zoneId);
        String src = getChannelSource(data, xmlId);
        List<Map<String, Set<EpgData>>> schedules = new ArrayList<>(targets.size());
        for (String id : targets) {
            if (!src.isEmpty()) result.srcMap.putIfAbsent(id, src);
            if (!entries.isEmpty()) schedules.add(result.programmes.computeIfAbsent(id, key -> new TreeMap<>()));
        }
        for (EpgData entry : entries) {
            checkInterrupted();
            addProgrammeEntry(schedules, entry, zoneId);
        }
    }

    private static void addProgrammeEntry(List<Map<String, Set<EpgData>>> schedules, EpgData entry, ZoneId zoneId) {
        String date = Instant.ofEpochMilli(entry.getStartTime()).atZone(zoneId).format(Formatters.DATE);
        boolean shared = schedules.size() > 1;
        for (Map<String, Set<EpgData>> schedule : schedules) {
            Set<EpgData> day = schedule.computeIfAbsent(date, key -> new LinkedHashSet<>());
            if (!shared) day.add(entry);
            else if (!day.contains(entry)) day.add(copyEntry(entry));
        }
    }

    private static Map<String, Epg> createDays(String id, Map<String, Set<EpgData>> programmes) throws InterruptedIOException {
        if (programmes == null) return Map.of();
        Map<String, Epg> days = new LinkedHashMap<>();
        for (Map.Entry<String, Set<EpgData>> entry : programmes.entrySet()) {
            checkInterrupted();
            String date = entry.getKey();
            Epg epg = Epg.createXml(id, date);
            epg.getList().addAll(entry.getValue());
            epg.getList().sort(START_TIME);
            days.put(date, epg);
        }
        return days;
    }

    private static String getChannelSource(XmlData data, String xmlId) {
        for (Tv.Channel channel : data.channels.getOrDefault(xmlId, List.of())) if (channel.hasSrc()) return channel.getSrc();
        return "";
    }

    private static EpgData copyEntry(EpgData entry) {
        EpgData copy = new EpgData();
        copy.setTitle(entry.getTitle());
        copy.setStart(entry.getStart());
        copy.setEnd(entry.getEnd());
        copy.setStartTime(entry.getStartTime());
        copy.setEndTime(entry.getEndTime());
        return copy;
    }

    private static Set<String> findTargetChannels(String xmlId, Map<String, Set<String>> liveChannels, XmlData data) {
        Set<String> direct = liveChannels.get(xmlId);
        if (direct != null && direct.contains(xmlId)) return direct;
        Set<String> targets = new LinkedHashSet<>();
        if (direct != null) targets.addAll(direct);
        for (Tv.Channel channel : data.channels.getOrDefault(xmlId, List.of())) for (Tv.DisplayName name : channel.getDisplayName()) targets.addAll(liveChannels.getOrDefault(name.getText(), Set.of()));
        targets.removeIf(data.ids::contains);
        return targets;
    }

    private static void bindResultsToLive(Live live, ProgrammeResult result) throws InterruptedIOException {
        Map<String, Map<String, Epg>> epgMap = new HashMap<>();
        for (Map.Entry<String, Map<String, Set<EpgData>>> entry : result.programmes.entrySet()) epgMap.put(entry.getKey(), createDays(entry.getKey(), entry.getValue()));
        checkInterrupted();
        int withEpg = 0;
        int withoutEpg = 0;
        for (Group group : live.getGroups()) {
            for (Channel channel : group.getChannel()) {
                if (bindChannel(channel, epgMap, result.srcMap)) withEpg++;
                else withoutEpg++;
            }
        }
        Log.i(TAG, "bindResultsToLive with-epg=" + withEpg + " without-epg=" + withoutEpg);
    }

    private static boolean bindChannel(Channel channel, Map<String, Map<String, Epg>> epgMap, Map<String, String> srcMap) {
        String tvgId = channel.getTvgId();
        boolean bound = bindEpg(channel, epgMap.get(tvgId));
        if (channel.getLogo().isEmpty()) {
            String src = srcMap.get(tvgId);
            if (src != null) channel.setLogo(src);
        }
        return bound;
    }

    private static boolean bindEpg(Channel channel, Map<String, Epg> dateMap) {
        if (dateMap == null || channel.hasEpgOverride()) return false;
        channel.setXmlData(dateMap.values(), true);
        return true;
    }

    private static List<EpgData> getProgrammeData(List<Tv.Programme> programmes, ZoneId zoneId) throws InterruptedIOException {
        List<EpgData> entries = new ArrayList<>();
        for (Tv.Programme programme : programmes) {
            checkInterrupted();
            EpgData entry = parseProgramme(programme, zoneId);
            if (entry != null) entries.add(entry);
        }
        entries.sort(START_TIME);
        setEndTimes(entries, zoneId);
        entries.removeIf(entry -> entry.getEndTime() <= entry.getStartTime());
        return entries;
    }

    private static EpgData parseProgramme(Tv.Programme programme, ZoneId zoneId) {
        OffsetDateTime start = parseFull(programme.getStart(), zoneId);
        if (start == null) return null;
        String stop = programme.getStop();
        OffsetDateTime end = stop.isEmpty() ? null : parseFull(stop, zoneId);
        if (!stop.isEmpty() && (end == null || !end.isAfter(start))) return null;
        EpgData epgData = new EpgData();
        epgData.setTitle(programme.getTitle());
        epgData.setStart(start.atZoneSameInstant(zoneId).format(Formatters.EPG_FULL_SHORT));
        epgData.setStartTime(start.toInstant().toEpochMilli());
        if (end != null) epgData.setEndTime(end.toInstant().toEpochMilli());
        epgData.trans();
        return epgData;
    }

    private static void setEndTimes(List<EpgData> entries, ZoneId zoneId) {
        long nextStart = 0;
        for (int i = entries.size() - 1; i >= 0; i--) {
            EpgData entry = entries.get(i);
            if (i + 1 < entries.size() && entry.getStartTime() < entries.get(i + 1).getStartTime()) nextStart = entries.get(i + 1).getStartTime();
            if (entry.getEndTime() == 0) entry.setEndTime(nextStart);
            if (entry.getEndTime() > entry.getStartTime()) entry.setEnd(Instant.ofEpochMilli(entry.getEndTime()).atZone(zoneId).format(Formatters.EPG_FULL_SHORT));
        }
    }

    private static class XmlData {

        final Map<String, List<Tv.Channel>> channels;
        final Map<String, List<Tv.Programme>> programmes;
        final Set<String> ids;

        public XmlData(Tv tv) {
            this.channels = tv.getChannel().stream().collect(Collectors.groupingBy(Tv.Channel::getId, LinkedHashMap::new, Collectors.toList()));
            this.programmes = tv.getProgramme().stream().collect(Collectors.groupingBy(Tv.Programme::getChannel, LinkedHashMap::new, Collectors.toList()));
            this.ids = new LinkedHashSet<>(channels.keySet());
            this.ids.addAll(programmes.keySet());
        }
    }

    private record ProgrammeResult(Map<String, Map<String, Set<EpgData>>> programmes, Map<String, String> srcMap) {}
}
