package com.fongmi.android.tv.bean;

import android.text.TextUtils;
import android.util.Log;

import com.google.gson.annotations.SerializedName;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class Catchup {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("(\\$?\\{[^}]*\\})");
    private static final Pattern TAG_PATTERN = Pattern.compile("\\{([^}]+)\\}");

    @SerializedName("type")
    private String type;
    @SerializedName("days")
    private String days;
    @SerializedName("regex")
    private String regex;
    @SerializedName("source")
    private String source;
    @SerializedName("replace")
    private String replace;

    public static Catchup PLTV(int days) {
        Catchup item = new Catchup();
        if (days > 0) item.setDays(String.valueOf(days));
        item.setType("append");
        item.setRegex("/PLTV/");
        item.setReplace("/PLTV/,/TVOD/");
        item.setSource("?playseek=${(b)yyyyMMddHHmmss}-${(e)yyyyMMddHHmmss}");
        return item;
    }

    public static Catchup create() {
        return new Catchup();
    }

    public static Catchup decide(Catchup major, Catchup minor) {
        Catchup template = major.isEmpty() ? minor : major;
        String days = TextUtils.isEmpty(major.days) ? minor.days : major.days;
        if (template.isEmpty() && TextUtils.isEmpty(days)) return null;
        if (Objects.equals(template.days, days)) return template;
        Catchup item = new Catchup();
        item.type = template.type;
        item.days = days;
        item.regex = template.regex;
        item.source = template.source;
        item.replace = template.replace;
        return item;
    }

    public String getType() {
        return TextUtils.isEmpty(type) ? "" : type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public int getDays() {
        if (TextUtils.isEmpty(days)) return 0;
        try {
            return Math.max(0, Integer.parseInt(days.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void setDays(String days) {
        this.days = days;
    }

    public String getRegex() {
        return TextUtils.isEmpty(regex) ? "" : regex;
    }

    public void setRegex(String regex) {
        this.regex = regex;
    }

    public String getReplace() {
        return TextUtils.isEmpty(replace) ? "" : replace;
    }

    public void setReplace(String replace) {
        this.replace = replace;
    }

    public String getSource() {
        return TextUtils.isEmpty(source) ? "" : source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public boolean match(String url) {
        String regex = getRegex();
        if (url.contains(regex)) return true;
        try {
            return Pattern.compile(regex).matcher(url).find();
        } catch (PatternSyntaxException e) {
            Log.w(Catchup.class.getSimpleName(), "Invalid catchup regex");
            return false;
        }
    }

    public boolean isEmpty() {
        return getSource().isEmpty();
    }

    private boolean isDefault() {
        return getType().equals("default");
    }

    private String append(String url, String result) {
        String[] splits = getReplace().split(",", 2);
        if (splits.length == 2) url = url.replaceAll(splits[0], splits[1]);
        if (!TextUtils.isEmpty(URI.create(url).getQuery())) result = result.replace("?", "&");
        return url + result;
    }

    public String format(String url, EpgData data) {
        String result = getSource();
        Matcher matcher = TOKEN_PATTERN.matcher(result);
        while (matcher.find()) result = result.replace(matcher.group(1), format(matcher.group(1), data.getStartTime(), data.getEndTime()));
        return isDefault() ? result : append(url, result);
    }

    private String formatTime(long millis, String fmt) {
        boolean utc = fmt.endsWith("|UTC");
        if (utc) fmt = fmt.substring(0, fmt.length() - 4);
        if (fmt.equals("timestamp")) return String.valueOf(millis / 1000);
        ZoneId zoneId = utc ? ZoneId.of("UTC") : ZoneId.systemDefault();
        return DateTimeFormatter.ofPattern(fmt, Locale.getDefault()).format(Instant.ofEpochMilli(millis).atZone(zoneId));
    }

    private String format(String group, long start, long end) {
        Matcher matcher = TAG_PATTERN.matcher(group);
        if (!matcher.find()) return "";
        String tag = matcher.group(1);
        int paren = tag.indexOf(')');
        if (tag.startsWith("(b") && paren >= 0) return formatTime(start, tag.substring(paren + 1));
        if (tag.startsWith("(e") && paren >= 0) return formatTime(end, tag.substring(paren + 1));
        if (tag.startsWith("utcend:")) return String.valueOf(end / 1000);
        if (tag.startsWith("utc:")) return String.valueOf(start / 1000);
        return "";
    }
}
