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

    @Test
    public void crossMidnightSameNameTwoDaysBothKept() {
        // 連續兩天同名同時段跨午夜舊格式：原始時刻字串相同，靠實際起訖區分，12-17 表須保留兩筆
        Channel channel = channel(
                "{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"Night News\",\"start\":\"23:00\",\"end\":\"00:30\"}]}",
                "{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"Night News\",\"start\":\"23:00\",\"end\":\"00:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17)).selected(time("2026-12-17T23:15"));
        assertEquals(2, day.getList().size());
        assertEquals(time("2026-12-16T23:00"), day.getList().get(0).getStartTime());
        assertEquals(time("2026-12-17T00:30"), day.getList().get(0).getEndTime());
        assertEquals(time("2026-12-17T23:00"), day.getList().get(1).getStartTime());
        assertEquals(time("2026-12-18T00:30"), day.getList().get(1).getEndTime());
        assertFalse(day.getList().get(0).equals(day.getList().get(1)));
        // 23:15 選中的是 12-17 開播那筆
        assertEquals(time("2026-12-17T23:00"), day.getEpgData().getStartTime());
        assertEquals(1, day.getInRange(time("2026-12-17T23:15")));
    }

    @Test
    public void multiDayJsonHistoryRowKeptInPanelList() {
        // 同一份多日 JSON（表頭 12-17）同時含昨天與今天同名節目，走面板實際查找流程：
        // Epg.objectFrom → Channel.setData → getData(zone, day).selected(now)，兩列都須保留
        Channel channel = channel("{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-16 10:00\",\"end\":\"2026-12-16 10:30\"},{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17)).selected(time("2026-12-17T10:15"));
        assertEquals(2, day.getList().size());
        EpgData yesterday = day.getList().get(0);
        EpgData today = day.getList().get(1);
        // 日期標籤可區分
        assertEquals("12-16 10:00 ~ 10:30", yesterday.getTime());
        assertEquals("12-17 10:00 ~ 10:30", today.getTime());
        // 回放起訖對應各自日期
        assertEquals(time("2026-12-16T10:00"), yesterday.getStartTime());
        assertEquals(time("2026-12-16T10:30"), yesterday.getEndTime());
        assertEquals(time("2026-12-17T10:00"), today.getStartTime());
        assertEquals(time("2026-12-17T10:30"), today.getEndTime());
        // 兩列都可選：區間有效、互不等同，目前節目選中的是今天那列，昨天那列可單獨選中回放
        assertTrue(yesterday.isValidRange());
        assertTrue(today.isValidRange());
        assertFalse(yesterday.equals(today));
        assertEquals(time("2026-12-17T10:00"), day.getEpgData().getStartTime());
        yesterday.setSelected(yesterday);
        today.setSelected(yesterday);
        assertTrue(yesterday.isSelected());
        assertFalse(today.isSelected());
    }

    @Test
    public void multiDayJsonHeaderFirstDayHistoryRowKeptOnSecondDay() {
        // 表頭是首日的同一份多日 JSON：12/17 與 12/18 各一筆 10:00–10:30 News，
        // 在 12/18 查詢時回放清單仍保留兩筆，選到的回放起訖各自對應正確日期
        Channel channel = channel("{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"},{\"title\":\"News\",\"start\":\"2026-12-18 10:00\",\"end\":\"2026-12-18 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 18)).selected(time("2026-12-18T10:15"));
        assertEquals(2, day.getList().size());
        EpgData firstDay = day.getList().get(0);
        EpgData secondDay = day.getList().get(1);
        assertEquals("12-17 10:00 ~ 10:30", firstDay.getTime());
        assertEquals("12-18 10:00 ~ 10:30", secondDay.getTime());
        assertEquals(time("2026-12-17T10:00"), firstDay.getStartTime());
        assertEquals(time("2026-12-17T10:30"), firstDay.getEndTime());
        assertEquals(time("2026-12-18T10:00"), secondDay.getStartTime());
        assertEquals(time("2026-12-18T10:30"), secondDay.getEndTime());
        assertFalse(firstDay.equals(secondDay));
        // 目前節目選中的是 12/18 那筆，12/17 那筆可單獨選中回放
        assertEquals(time("2026-12-18T10:00"), day.getEpgData().getStartTime());
        assertEquals(1, day.getInRange(time("2026-12-18T10:15")));
        firstDay.setSelected(firstDay);
        secondDay.setSelected(firstDay);
        assertTrue(firstDay.isSelected());
        assertFalse(secondDay.isSelected());
    }

    @Test
    public void separateDailyTableYesterdayFinishedRowNotCarriedIntoToday() {
        // 獨立每日表（?date={date}）：12/17 表含已播完的 10:00–10:30 與跨午夜 23:00–00:30，
        // 12/18 另有自己的節目。顯示 12/18 面板時只帶入跨午夜那筆，
        // 昨日已播完的 10:00–10:30 不得因跨午夜節目被誤判多日表而一併帶入
        Channel channel = channel(
                "{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"Morning\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"},{\"title\":\"Late\",\"start\":\"2026-12-17 23:00\",\"end\":\"2026-12-18 00:30\"}]}",
                "{\"date\":\"2026-12-18\",\"epg_data\":[{\"title\":\"Today\",\"start\":\"2026-12-18 10:00\",\"end\":\"2026-12-18 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 18));
        assertEquals(2, day.getList().size());
        assertEquals("Late", day.getList().get(0).getTitle());
        assertEquals(time("2026-12-17T23:00"), day.getList().get(0).getStartTime());
        assertEquals(time("2026-12-18T00:30"), day.getList().get(0).getEndTime());
        assertEquals("Today", day.getList().get(1).getTitle());
        assertEquals(time("2026-12-18T10:00"), day.getList().get(1).getStartTime());
    }

    @Test
    public void separateOldTableHistoryRowNotCarriedIntoToday() {
        // 單獨的舊表（不含當天節目）歷史列不帶入當天面板，避免快取舊表污染
        Channel channel = channel(
                "{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"}]}",
                "{\"date\":\"2026-12-18\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-18 10:00\",\"end\":\"2026-12-18 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 18));
        assertEquals(1, day.getList().size());
        assertEquals(time("2026-12-18T10:00"), day.getList().get(0).getStartTime());
    }
}
