package com.fongmi.android.tv.bean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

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
}
