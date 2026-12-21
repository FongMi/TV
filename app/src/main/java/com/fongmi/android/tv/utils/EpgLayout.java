package com.fongmi.android.tv.utils;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.databinding.AdapterEpgDataBinding;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.util.Locale;

public final class EpgLayout {

    public static int getWidth(ViewGroup parent, Epg epg, LocalDate today) {
        Context context = parent.getContext();
        AdapterEpgDataBinding row = AdapterEpgDataBinding.inflate(LayoutInflater.from(context), parent, false);
        float width = 0;
        for (EpgData item : epg.getList()) {
            width = Math.max(width, row.title.getPaint().measureText(item.getTitle()));
            width = Math.max(width, row.time.getPaint().measureText(getTime(context, item, today)));
        }
        View root = row.getRoot();
        int padding = parent.getPaddingLeft() + parent.getPaddingRight() + root.getPaddingLeft() + root.getPaddingRight();
        return Math.min((int) Math.ceil(width) + padding, ResUtil.getScreenWidth(context) / 2);
    }

    public static String getTime(Context context, EpgData item, LocalDate today) {
        return item.getTime(date -> formatDate(context, today, date));
    }

    static String formatDate(Context context, LocalDate today, LocalDate date) {
        long offset = date.toEpochDay() - today.toEpochDay();
        if (offset == 0) return context.getString(R.string.epg_today);
        if (offset == 1) return context.getString(R.string.epg_tomorrow);
        if (offset == -1) return context.getString(R.string.epg_yesterday);
        if (offset == -2) return context.getString(R.string.epg_day_before_yesterday);
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        if (offset < -2 || offset >= 7) return DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(date);
        return date.getDayOfWeek().getDisplayName(TextStyle.FULL, locale);
    }
}
