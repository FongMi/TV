package com.fongmi.android.tv.bean;

import com.fongmi.android.tv.api.parser.EpgParser;
import com.fongmi.android.tv.utils.Formatters;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

public class Epg {

    @SerializedName("key")
    private String key;
    @SerializedName("date")
    private String date;
    @SerializedName("epg_data")
    private List<EpgData> list;

    private int width;

    public static Epg objectFrom(String str, String key, ZoneId zoneId) {
        return objectFrom(str, key, null, zoneId);
    }

    public static Epg objectFrom(String str, String key, String date, ZoneId zoneId) {
        if (!isJsonObject(str)) return EpgParser.getEpg(str, key, date, zoneId);
        try {
            Epg item = new Gson().fromJson(str, Epg.class);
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

    public int getWidth() {
        return width;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public boolean equal(String date) {
        return getDate().equals(date);
    }

    private void setTime(ZoneId zoneId) {
        for (EpgData item : getList()) setTime(item, zoneId);
        // 解析出實際起訖後再去重，同名同時段但不同日期的節目不會被誤刪
        setList(new ArrayList<>(new LinkedHashSet<>(getList())));
    }

    private void setTime(EpgData item, ZoneId zoneId) {
        item.setStartTime(parseEpgTime(item.getStart(), zoneId));
        item.setEndTime(parseEpgTime(item.getEnd(), zoneId));
        // 跨日推算只限成功解析且省略日期的舊格式 end；完整日期倒序不推算，解析失敗（0）不推算
        if (item.getStartTime() > 0 && item.getEndTime() > 0 && item.getEndTime() < item.getStartTime()) {
            if (item.getEnd().length() < 16) item.checkDay(zoneId);
            else item.setEndTime(item.getStartTime());
        }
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

    int getInRange(long now) {
        for (int i = 0; i < getList().size(); i++) if (getList().get(i).isInRange(now)) return i;
        return -1;
    }

    private static boolean isJsonObject(String str) {
        try {
            return str != null && JsonParser.parseString(str).isJsonObject();
        } catch (Exception e) {
            return false;
        }
    }

    // start/end 寫完整日期時間時用自己的日期；只寫時刻時拼表頭 date，維持舊行為
    private long parseEpgTime(String time, ZoneId zoneId) {
        try {
            if (time.length() >= 19) return LocalDateTime.parse(time, Formatters.EPG_FULL_LONG).atZone(zoneId).toInstant().toEpochMilli();
            if (time.length() == 16) return LocalDateTime.parse(time, Formatters.EPG_FULL_SHORT).atZone(zoneId).toInstant().toEpochMilli();
            String source = getDate().concat(time);
            var fmt = source.length() > 16 ? Formatters.EPG_DT_LONG : Formatters.EPG_DT_SHORT;
            return LocalDateTime.parse(source, fmt).atZone(zoneId).toInstant().toEpochMilli();
        } catch (Exception ignored) {
            return 0L;
        }
    }
}
