package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.utils.Formatters;
import com.github.catvod.utils.Trans;
import com.google.gson.annotations.SerializedName;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.function.Function;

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
        return getTime(Formatters.EPG_DATE::format);
    }

    public String getTime(Function<LocalDate, String> dateLabel) {
        String start = getStart();
        String end = getEnd();
        if (start.isEmpty() && end.isEmpty()) return "";
        return formatTime(start, true, dateLabel) + " ~ " + formatTime(end, !sameDate(start, end), dateLabel);
    }

    private static boolean sameDate(String start, String end) {
        return start.length() >= 16 && end.length() >= 16 && start.regionMatches(0, end, 0, 10);
    }

    private static String formatTime(String time, boolean showDate, Function<LocalDate, String> dateLabel) {
        if (time.isEmpty()) return time;
        if (time.equals("24:00:00")) return "24:00";
        if (time.length() == 16 || time.length() == 19) {
            try {
                LocalDateTime value = LocalDateTime.parse(time, time.length() == 16 ? Formatters.EPG_FULL_SHORT : Formatters.EPG_FULL_LONG);
                String clock = time.substring(11, 16);
                return showDate ? dateLabel.apply(value.toLocalDate()) + " " + clock : clock;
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
        if (getStartTime() != it.getStartTime() || getEndTime() != it.getEndTime() || !getTitle().equals(it.getTitle())) return false;
        return isValidRange() || getStart().equals(it.getStart()) && getEnd().equals(it.getEnd());
    }

    @Override
    public int hashCode() {
        return isValidRange() ? Objects.hash(getTitle(), getStartTime(), getEndTime()) : Objects.hash(getTitle(), getStart(), getEnd(), getStartTime(), getEndTime());
    }
}
