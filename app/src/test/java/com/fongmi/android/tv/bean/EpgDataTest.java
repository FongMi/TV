package com.fongmi.android.tv.bean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

public class EpgDataTest {

    private static long time(String value) {
        return LocalDateTime.parse(value).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
    }

    private static EpgData data(long startTime, long endTime) {
        EpgData data = new EpgData();
        data.setStartTime(startTime);
        data.setEndTime(endTime);
        return data;
    }

    @Test
    public void validRangeAllowsNormalProgram() {
        assertTrue(data(time("2026-12-16T19:00"), time("2026-12-16T19:30")).isValidRange());
    }

    @Test
    public void validRangeAllowsCrossMidnightProgram() {
        assertTrue(data(time("2026-12-15T23:05"), time("2026-12-16T00:05")).isValidRange());
    }

    @Test
    public void validRangeRejectsFailedEndParse() {
        assertFalse(data(time("2026-12-16T19:00"), 0).isValidRange());
    }

    @Test
    public void validRangeRejectsFailedStartParse() {
        assertFalse(data(0, time("2026-12-16T19:30")).isValidRange());
    }

    @Test
    public void validRangeRejectsReversedRange() {
        assertFalse(data(time("2026-12-16T19:30"), time("2026-12-16T19:00")).isValidRange());
    }

    @Test
    public void validRangeRejectsZeroLengthRange() {
        long time = time("2026-12-16T19:00");
        assertFalse(data(time, time).isValidRange());
    }

    // 以下為 JSON 解析到節目表選取的回歸測試，固定日期與時區
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static Channel channel(String... jsonDays) {
        Channel channel = new Channel();
        for (String json : jsonDays) channel.setData(Epg.objectFrom(json, "key", ZONE));
        return channel;
    }

    @Test
    public void headerDifferentDayStillFindsProgramByActualDate() {
        Channel channel = channel("{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17));
        assertEquals(1, day.getList().size());
        assertEquals("News", day.getList().get(0).getTitle());
        assertEquals(time("2026-12-17T10:00"), day.getList().get(0).getStartTime());
        assertEquals(time("2026-12-17T10:30"), day.getList().get(0).getEndTime());
        assertTrue(channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().isEmpty());
    }

    @Test
    public void invalidStartDoesNotStealCurrentProgram() {
        Channel channel = channel("{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"Bad\",\"start\":\"2026-02-30 08:00\",\"end\":\"2026-12-16 20:00\"},{\"title\":\"Now\",\"start\":\"2026-12-16 19:00\",\"end\":\"2026-12-16 20:00\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).selected(time("2026-12-16T19:30"));
        assertEquals("Now", day.getEpgData().getTitle());
        assertEquals(1, day.getInRange(time("2026-12-16T19:30")));
    }

    @Test
    public void crossDaySameNameProgramsAreDistinguishable() {
        Channel channel = channel(
                "{\"date\":\"2026-12-15\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-15 10:00\",\"end\":\"2026-12-15 10:30\"}]}",
                "{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-16 10:00\",\"end\":\"2026-12-16 10:30\"}]}");
        EpgData yesterday = channel.getData(ZONE, LocalDate.of(2026, 12, 15)).getList().get(0);
        EpgData today = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().get(0);
        assertEquals("12-15 10:00 ~ 10:30", yesterday.getTime());
        assertEquals("12-16 10:00 ~ 10:30", today.getTime());
        assertEquals(time("2026-12-15T10:00"), yesterday.getStartTime());
        assertEquals(time("2026-12-15T10:30"), yesterday.getEndTime());
        assertEquals(time("2026-12-16T10:00"), today.getStartTime());
        assertEquals(time("2026-12-16T10:30"), today.getEndTime());
    }

    @Test
    public void crossMidnightProgramAppearsOnBothDays() {
        Channel channel = channel("{\"date\":\"2026-12-15\",\"epg_data\":[{\"title\":\"Late\",\"start\":\"2026-12-15 23:00\",\"end\":\"2026-12-16 00:30\"}]}");
        assertEquals(1, channel.getData(ZONE, LocalDate.of(2026, 12, 15)).getList().size());
        EpgData nextDay = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().get(0);
        assertEquals("12-15 23:00 ~ 12-16 00:30", nextDay.getTime());
    }
}
