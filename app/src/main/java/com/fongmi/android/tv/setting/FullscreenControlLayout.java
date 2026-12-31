package com.fongmi.android.tv.setting;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

public final class FullscreenControlLayout {

    public static final String VOD_PREFERENCE_KEY = "fullscreen_vod_controls";
    public static final String LIVE_PREFERENCE_KEY = "fullscreen_live_controls";
    public static final String CAST_PREFERENCE_KEY = "fullscreen_cast_controls";
    public static final String ICON_MODE_KEY = "fullscreen_control_icon_mode";
    private static final String VERSION = "v2";
    private static final String COMMANDS = "COMMANDS";
    private static final String SCRIPT_PREFIX = "script:";

    private FullscreenControlLayout() {
    }

    public static String scriptKey(String id) {
        return SCRIPT_PREFIX + id;
    }

    public static List<Entry> read(String value, List<Entry> defaults) {
        Map<String, Entry> remaining = new LinkedHashMap<>();
        for (Entry entry : defaults) remaining.put(entry.key(), entry);
        List<Entry> layout = new ArrayList<>(defaults.size());
        for (String token : tokens(value)) {
            Entry entry = readEntry(token, remaining);
            if (entry != null) layout.add(entry);
        }
        addMissingEntries(layout, remaining.values());
        return layout;
    }

    private static String[] tokens(String value) {
        return value.startsWith(VERSION + ",") ? value.substring(VERSION.length() + 1).split(",") : new String[0];
    }

    @Nullable
    private static Entry readEntry(String token, Map<String, Entry> remaining) {
        if (token.isEmpty()) return null;
        char prefix = token.charAt(0);
        boolean overrides = prefix == '-' || prefix == '+';
        Entry entry = remaining.remove(getKey(token));
        return entry != null && overrides ? entry.withOverride(prefix == '+') : entry;
    }

    private static void addMissingEntries(List<Entry> layout, Collection<Entry> remaining) {
        int commandStart = findCommandTail(layout);
        if (commandStart == layout.size()) {
            layout.addAll(remaining);
            return;
        }
        for (Entry entry : remaining) {
            if (entry.key().startsWith(SCRIPT_PREFIX)) layout.add(entry);
            else layout.add(commandStart++, entry);
        }
    }

    private static int findCommandTail(List<Entry> layout) {
        int start = layout.size();
        while (start > 0 && layout.get(start - 1).key().startsWith(SCRIPT_PREFIX)) start--;
        return start > 0 && COMMANDS.equals(layout.get(start - 1).key()) ? start - 1 : start;
    }

    public static String write(String previous, List<Entry> layout) {
        Set<String> keys = new HashSet<>();
        for (Entry entry : layout) keys.add(entry.key());
        StringJoiner value = new StringJoiner(",").add(VERSION);
        Set<String> seen = new HashSet<>();
        Iterator<Entry> entries = layout.iterator();
        for (String token : tokens(previous)) {
            String key = getKey(token);
            if (key.isEmpty() || VERSION.equals(key) || !seen.add(key)) continue;
            if (keys.contains(key)) value.add(entries.next().token());
            else value.add(token);
        }
        while (entries.hasNext()) value.add(entries.next().token());
        return value.toString();
    }

    private static String getKey(String token) {
        return token.startsWith("-") || token.startsWith("+") ? token.substring(1) : token;
    }

    public record Entry(String key, int viewId, String label, boolean defaultVisible, @Nullable Boolean visibilityOverride) {

        public Entry(String key, int viewId, String label, boolean defaultVisible) {
            this(key, viewId, label, defaultVisible, null);
        }

        public boolean visible() {
            return visibilityOverride == null ? defaultVisible : visibilityOverride;
        }

        public Entry withVisibility(boolean visible) {
            return withOverride(visible == defaultVisible ? null : visible);
        }

        private Entry withOverride(@Nullable Boolean visible) {
            return new Entry(key, viewId, label, defaultVisible, visible);
        }

        private String token() {
            return visibilityOverride == null ? key : (visibilityOverride ? "+" : "-") + key;
        }
    }
}
