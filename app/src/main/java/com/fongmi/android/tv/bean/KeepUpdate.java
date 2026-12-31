package com.fongmi.android.tv.bean;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Embedded;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

import com.fongmi.android.tv.utils.Util;
import com.google.gson.annotations.SerializedName;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.TimeUnit;

@Entity(foreignKeys = @ForeignKey(entity = Keep.class, parentColumns = "key", childColumns = "key", onDelete = ForeignKey.CASCADE))
public record KeepUpdate(
        @PrimaryKey @NonNull @SerializedName("key") String key,
        @SerializedName("createTime") long createTime,
        @Embedded @NonNull @SerializedName("episode") KeepEpisode episode,
        @SerializedName("time") long time,
        @SerializedName("unread") boolean unread,
        @ColumnInfo(defaultValue = "0") @SerializedName("episodeTime") long episodeTime,
        @ColumnInfo(defaultValue = "0") @SerializedName("checkTime") long checkTime,
        @ColumnInfo(defaultValue = "-1") @SerializedName("updateHour") int updateHour) {

    public static final long INTERVAL = TimeUnit.HOURS.toMillis(1);
    private static final int START_HOUR = 7;
    private static final int END_HOUR = 23;
    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private static final long DAILY_AFTER = 7 * DAY;
    private static final long STOP_AFTER = 14 * DAY;

    public enum Source {
        AUTO, MANUAL, VIEW
    }

    public static KeepUpdate create(Keep item, KeepEpisode episode, long time, Source source) {
        return new KeepUpdate(item.getKey(), item.getCreateTime(), episode, 0, false, time, source == Source.VIEW ? 0 : time, -1);
    }

    private static int hourOf(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).getHour();
    }

    private static boolean isNight(int hour) {
        return hour < START_HOUR || hour >= END_HOUR;
    }

    public static long nightDelay() {
        ZonedDateTime now = ZonedDateTime.now();
        if (!isNight(now.getHour())) return 0;
        ZonedDateTime morning = now.plusDays(now.getHour() >= END_HOUR ? 1 : 0).with(LocalTime.of(START_HOUR, 0));
        return morning.toInstant().toEpochMilli() - now.toInstant().toEpochMilli();
    }

    private int learnHour(long time, Source source) {
        if (updateHour != -1 || source != Source.AUTO) return updateHour;
        int hour = hourOf(time);
        return isNight(hour) ? -1 : hour;
    }

    @Nullable
    public KeepUpdate next(KeepEpisode latest, long time, Source source) {
        int order = latest.compareTo(episode);
        if (order < 0) return null;
        boolean viewed = source == Source.VIEW;
        long checked = viewed ? checkTime : time;
        if (order > 0) return new KeepUpdate(key, createTime, latest, time, !viewed, time, checked, learnHour(time, source));
        if (episodeTime == 0) return new KeepUpdate(key, createTime, episode, this.time, unread && !viewed, time, checked, updateHour);
        if (viewed && unread) return new KeepUpdate(key, createTime, episode, this.time, false, episodeTime, checkTime, updateHour);
        if (viewed || isStopped()) return null;
        if (Util.isLeanback() && time - episodeTime < DAILY_AFTER - DAY) return null;
        return new KeepUpdate(key, createTime, episode, this.time, unread, episodeTime, time, updateHour);
    }

    private boolean isStopped() {
        return checkTime - episodeTime >= STOP_AFTER;
    }

    public boolean shouldCheck(long now) {
        if (episodeTime == 0) return true;
        if (isStopped()) return false;
        if (updateHour != -1 && Math.abs(hourOf(now) - updateHour) > 1) return false;
        if (checkTime == 0 || now < checkTime) return true;
        long age = now - episodeTime;
        if (age < DAILY_AFTER || age >= STOP_AFTER) return Util.isLeanback() || now - checkTime >= INTERVAL;
        return now - checkTime >= DAY;
    }

    public boolean isValid() {
        return episode != null && episode.isValid() && time >= 0 && (!unread || time > 0);
    }

    public KeepUpdate forSync(String key) {
        return new KeepUpdate(key, createTime, episode, time, unread, 0, 0, -1);
    }

    public boolean shouldReplace(@Nullable KeepUpdate other) {
        if (other == null) return true;
        int order = episode.compareTo(other.episode);
        if (order != 0) return order > 0;
        if (time != 0 && other.time != 0 && unread != other.unread) return !unread;
        return time > other.time;
    }

    public boolean isSameUpdate(KeepUpdate other) {
        return other != null && createTime == other.createTime && time == other.time && unread == other.unread && key.equals(other.key) && episode.equals(other.episode);
    }

    public String getLabel() {
        return episode.label();
    }
}
