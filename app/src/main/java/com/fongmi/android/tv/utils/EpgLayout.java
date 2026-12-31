package com.fongmi.android.tv.utils;

import android.content.Context;

import com.fongmi.android.tv.R;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;

public final class EpgLayout {

    public static String getDateLabel(Context context, LocalDate today, LocalDate date) {
        String text = formatDate(context, today, date);
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        return text + "\n" + date.getDayOfWeek().getDisplayName(TextStyle.SHORT, locale);
    }

    static String formatDate(Context context, LocalDate today, LocalDate date) {
        if (date.getYear() != today.getYear()) return Formatters.DATE.format(date);
        long offset = date.toEpochDay() - today.toEpochDay();
        if (offset == 0) return context.getString(R.string.epg_today);
        if (offset == 1) return context.getString(R.string.epg_tomorrow);
        if (offset == -1) return context.getString(R.string.epg_yesterday);
        return Formatters.EPG_DATE.format(date);
    }
}
