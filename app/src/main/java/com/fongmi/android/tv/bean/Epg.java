package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.api.parser.EpgParser;
import com.fongmi.android.tv.utils.Formatters;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

public class Epg {

    private static final Gson GSON = new Gson();

    @SerializedName("key")
    private String key;
    @SerializedName("date")
    private String date;
    @SerializedName("epg_data")
    private List<EpgData> list;

    private transient boolean xml;

    public static Epg objectFrom(String str, String key, ZoneId zoneId) {
        return objectFrom(str, key, null, zoneId);
    }

    public static Epg objectFrom(String str, String key, String date, ZoneId zoneId) {
        JsonObject json = parseJson(str);
        if (json == null) return EpgParser.getEpg(str, key, date, zoneId);
        return objectFrom(json, key, date, zoneId);
    }

    public static List<Epg> parseDays(String str, String key, ZoneId zoneId) {
        return parseDays(str, key, null, zoneId);
    }

    public static List<Epg> parseDays(String str, String key, String date, ZoneId zoneId) {
        JsonObject json = parseJson(str);
        if (json == null) return new ArrayList<>(EpgParser.getEpgDays(str, key, zoneId).values());
        Epg epg = objectFrom(json, key, date, zoneId);
        if (date != null) epg.setDisplayDates(zoneId);
        return List.of(epg);
    }

    private static Epg objectFrom(JsonObject json, String key, String date, ZoneId zoneId) {
        try {
            Epg item = GSON.fromJson(json, Epg.class);
            if (date != null && item.list == null) return new Epg();
            if (item.getDate().isEmpty()) item.setDate(date);
            item.setTime(zoneId);
            item.setKey(key);
            return item;
        } catch (Exception e) {
            return new Epg();
        }
    }

    public static Epg create(String key, String date) {
        Epg item = new Epg();
        item.setKey(key);
        item.setDate(date);
        item.setList(new ArrayList<>());
        return item;
    }

    public static Epg createXml(String key, String date) {
        Epg item = create(key, date);
        item.xml = true;
        return item;
    }

    public boolean isXml() {
        return xml;
    }

    public String getKey() {
        return key == null ? "" : key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getDate() {
        return date == null ? "" : date;
    }

    public void setDate(String date) {
        this.date = date;
    }

    public List<EpgData> getList() {
        return list == null ? Collections.emptyList() : list;
    }

    public void setList(List<EpgData> list) {
        this.list = list;
    }

    public boolean equal(String date) {
        return getDate().equals(date);
    }

    private void setDisplayDates(ZoneId zoneId) {
        for (EpgData item : getList()) {
            if (!item.isValidRange()) continue;
            if (item.getStart().length() < 16) item.setStart(Instant.ofEpochMilli(item.getStartTime()).atZone(zoneId).format(Formatters.EPG_FULL_SHORT));
            if (item.getEnd().length() < 16) item.setEnd(Instant.ofEpochMilli(item.getEndTime()).atZone(zoneId).format(Formatters.EPG_FULL_SHORT));
        }
    }

    private void setTime(ZoneId zoneId) {
        for (EpgData item : getList()) setTime(item, zoneId);
        setList(new ArrayList<>(new LinkedHashSet<>(getList())));
    }

    private void setTime(EpgData item, ZoneId zoneId) {
        String end = item.getEnd();
        long startTime = parseEpgTime(item.getStart(), zoneId);
        long endTime = parseEpgTime(end, zoneId);
        item.setStartTime(startTime);
        item.setEndTime(endTime);
        if (startTime > 0 && endTime > 0 && endTime < startTime && end.length() < 16) item.checkDay(zoneId);
        item.trans();
    }

    public EpgData getEpgData() {
        for (EpgData item : getList()) if (item.isSelected()) return item;
        return new EpgData();
    }

    public Epg selected() {
        return selected(System.currentTimeMillis());
    }

    Epg selected(long now) {
        for (EpgData item : getList()) item.setSelected(item.isInRange(now));
        return this;
    }

    public int getSelected() {
        for (int i = 0; i < getList().size(); i++) if (getList().get(i).isSelected()) return i;
        return -1;
    }

    public int getInRange() {
        return getInRange(System.currentTimeMillis());
    }

    @Nullable
    public EpgData getCurrent() {
        int position = getInRange();
        return position < 0 ? null : getList().get(position);
    }

    int getInRange(long now) {
        for (int i = 0; i < getList().size(); i++) if (getList().get(i).isInRange(now)) return i;
        return -1;
    }

    private static JsonObject parseJson(String str) {
        if (str == null) return null;
        try {
            JsonElement element = JsonParser.parseString(str);
            return element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    private long parseEpgTime(String time, ZoneId zoneId) {
        try {
            return parseDateTime(time).atZone(zoneId).toInstant().toEpochMilli();
        } catch (DateTimeException | ArithmeticException e) {
            return 0L;
        }
    }

    private LocalDateTime parseDateTime(String time) {
        if (time.length() == 16 || time.length() >= 19) return Formatters.parseEpgDateTime(time);
        String source = getDate().concat(time);
        return LocalDateTime.parse(source, source.length() > 16 ? Formatters.EPG_DT_LONG : Formatters.EPG_DT_SHORT);
    }
}
