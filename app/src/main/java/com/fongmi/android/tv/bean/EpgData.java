package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.utils.Formatters;
import com.github.catvod.utils.Trans;
import com.google.gson.annotations.SerializedName;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Objects;

public class EpgData {

    @SerializedName("title")
    private String title;
    @SerializedName("start")
    private String start;
    @SerializedName("end")
    private String end;

    private boolean selected;
    private long startTime;
    private long endTime;

    public String getTitle() {
        return title == null ? "" : title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getStart() {
        return start == null ? "" : start;
    }

    public void setStart(String start) {
        this.start = start;
    }

    public String getEnd() {
        return end == null ? "" : end;
    }

    public void setEnd(String end) {
        this.end = end;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    public void setSelected(EpgData item) {
        this.selected = item.equals(this);
    }

    public long getStartTime() {
        return startTime;
    }

    public void setStartTime(long startTime) {
        this.startTime = startTime;
    }

    public long getEndTime() {
        return endTime;
    }

    public void setEndTime(long endTime) {
        this.endTime = endTime;
    }

    public boolean isValidRange() {
        return getStartTime() > 0 && getEndTime() > getStartTime();
    }

    public boolean isInRange() {
        return isInRange(System.currentTimeMillis());
    }

    boolean isInRange(long now) {
        return isValidRange() && getStartTime() <= now && now < getEndTime();
    }

    public boolean isFuture() {
        return getStartTime() > System.currentTimeMillis();
    }

    public String format() {
        if (getTitle().isEmpty()) return "";
        if (getStart().isEmpty() && getEnd().isEmpty()) return getTitle();
        return getTime() + "  " + getTitle();
    }

    public String getTime() {
        if (getStart().isEmpty() && getEnd().isEmpty()) return "";
        // 完整日期時間帶月日標籤，多日節目同時顯示時可區分；同日 end 只顯示時刻，跨日 end 帶自己的月日
        String start = formatDateTime(getStart());
        String end = sameDate() ? formatTime(getEnd()) : formatDateTime(getEnd());
        return start + " ~ " + end;
    }

    private boolean sameDate() {
        return getStart().length() >= 16 && getEnd().length() >= 16 && getStart().substring(0, 10).equals(getEnd().substring(0, 10));
    }

    private static String formatDateTime(String time) {
        String formatted = formatTime(time);
        if (formatted.equals(time) || time.length() < 16) return formatted;
        return time.substring(5, 10) + " " + formatted;
    }

    private static String formatTime(String time) {
        if (time.isEmpty()) return time;
        if (time.equals("24:00:00")) return "24:00";
        // 完整日期時間只顯示時刻，面板不顯示日期；先驗證格式，無法解析的原文保留
        if (time.length() == 16 || time.length() == 19) {
            try {
                LocalDateTime.parse(time, time.length() == 16 ? Formatters.EPG_FULL_SHORT : Formatters.EPG_FULL_LONG);
                return time.substring(11, 16);
            } catch (DateTimeParseException e) {
                return time;
            }
        }
        try {
            return LocalTime.parse(time).format(Formatters.TIME);
        } catch (DateTimeParseException e) {
            return time;
        }
    }

    public void checkDay(ZoneId zoneId) {
        setEndTime(Instant.ofEpochMilli(getEndTime()).atZone(zoneId).plusDays(1).toInstant().toEpochMilli());
    }

    public void trans() {
        if (Trans.pass()) return;
        this.title = Trans.s2t(title);
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof EpgData it)) return false;
        // 連續兩天同名同時段的舊格式節目原始時刻字串相同，須以實際起訖時間區分，否則去重會漏掉後一天那集
        return Objects.equals(getTitle(), it.getTitle()) && Objects.equals(getEnd(), it.getEnd()) && Objects.equals(getStart(), it.getStart())
                && getStartTime() == it.getStartTime() && getEndTime() == it.getEndTime();
    }

    @Override
    public int hashCode() {
        return Objects.hash(getTitle(), getEnd(), getStart(), getStartTime(), getEndTime());
    }
}
