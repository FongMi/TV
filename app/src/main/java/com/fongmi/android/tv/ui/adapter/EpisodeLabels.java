package com.fongmi.android.tv.ui.adapter;

import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.EpisodeIdentity;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.setting.Setting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class EpisodeLabels {

    private static final String SIZE = "\\d+(?:[.,]\\d+)?\\s*(?:[kmgt]i?b|b)";
    private static final Pattern SIZE_TAG = Pattern.compile("(?:\\[\\s*" + SIZE + "\\s*\\]|【\\s*" + SIZE + "\\s*】|\\(\\s*" + SIZE + "\\s*\\)|（\\s*" + SIZE + "\\s*）|(?<!\\S)" + SIZE + "(?!\\S))\\s*", Pattern.CASE_INSENSITIVE);
    private static final String EPISODE_NUMBER = "(?:第\\s*[0-9一二三四五六七八九十]+\\s*[集話话期][上中下]?|(?i:s\\d{1,4}e\\d{1,4}(?:e\\d{1,4})*)(?![a-zA-Z0-9]))";
    private static final String BRACKETED_PART = "（[^（）]+）|\\([^()]+\\)|【[^【】]+】|\\[[^\\[\\]]+\\]";
    private static final String WORD_PART = "(?:(?!" + EPISODE_NUMBER + ")[\\p{L}\\p{M}\\p{N}])++(?:(?<=\\d)[.,]\\d++(?![\\p{L}\\p{N}]))*+\\+?";
    private static final Pattern NAME_PART = Pattern.compile(EPISODE_NUMBER + "|" + BRACKETED_PART + "|" + WORD_PART);

    private final Map<Episode, String> labels = new IdentityHashMap<>();

    void update(List<Episode> episodes) {
        labels.clear();
        List<String> names = new ArrayList<>(episodes.size());
        List<List<String>> parts = new ArrayList<>(episodes.size());
        for (Episode episode : episodes) {
            String name = withoutSize(episode);
            names.add(name);
            parts.add(split(name));
        }
        applyLabels(episodes, names, parts, sharedParts(parts));
    }

    boolean hasCompactNames() {
        return !labels.isEmpty();
    }

    String get(Episode episode) {
        String original = originalLabel(episode);
        return Setting.isCompactEpisodeNames() ? labels.getOrDefault(episode, original) : original;
    }

    void bindPlaybackTitle(TextView titleView, TextView subtitleView, MediaMetadata metadata, List<Episode> episodes, boolean push) {
        String title = MediaItemFactory.getDisplayTitle(metadata);
        CharSequence subtitle = metadata.subtitle;
        Episode episode = findPlaybackEpisode(episodes, TextUtils.isEmpty(subtitle) ? title : subtitle);
        if (episode != null) {
            String label = Setting.isCompactEpisodeNames() ? labels.getOrDefault(episode, episode.getName()) : episode.getName();
            boolean episodeTitle = TextUtils.isEmpty(subtitle) || push && episodes.stream().anyMatch(item -> title.equals(item.getName()));
            titleView.setText(episodeTitle ? label : title);
            subtitle = episodeTitle ? null : label;
        } else {
            titleView.setText(title);
        }
        titleView.setSelected(true);
        subtitleView.setText(subtitle);
        subtitleView.setVisibility(TextUtils.isEmpty(subtitle) ? View.GONE : View.VISIBLE);
    }

    private static Episode findPlaybackEpisode(List<Episode> episodes, CharSequence name) {
        if (TextUtils.isEmpty(name)) return null;
        for (Episode episode : episodes) if (episode.isSelected() && episode.getName().contentEquals(name)) return episode;
        return null;
    }

    private void applyLabels(List<Episode> episodes, List<String> names, List<List<String>> parts, Map<String, Integer> shared) {
        List<String> candidates = new ArrayList<>(episodes.size());
        Set<String> originals = new HashSet<>(names);
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < episodes.size(); i++) {
            String name = names.get(i);
            String candidate = episodes.size() == 1 ? EpisodeIdentity.compactName(name) : compactLabel(parts.get(i), shared, name);
            candidates.add(candidate);
            counts.merge(candidate, 1, Integer::sum);
        }
        for (int i = 0; i < episodes.size(); i++) {
            Episode episode = episodes.get(i);
            String name = names.get(i);
            String candidate = candidates.get(i);
            String label = counts.get(candidate) == 1 && !originals.contains(candidate) ? candidate : name;
            if (!label.isEmpty() && !label.equals(originalLabel(episode))) labels.put(episode, label);
        }
    }

    private static Map<String, Integer> sharedParts(List<List<String>> names) {
        if (names.size() < 2) return Collections.emptyMap();
        Map<String, Integer> shared = countParts(names.get(0));
        for (int i = 1; i < names.size() && !shared.isEmpty(); i++) {
            Map<String, Integer> counts = countParts(names.get(i));
            shared.keySet().retainAll(counts.keySet());
            shared.replaceAll((part, count) -> Math.min(count, counts.get(part)));
        }
        return shared;
    }

    private static Map<String, Integer> countParts(List<String> parts) {
        Map<String, Integer> counts = new HashMap<>();
        for (String part : parts) counts.merge(part, 1, Integer::sum);
        return counts;
    }

    private static String compactLabel(List<String> parts, Map<String, Integer> shared, String name) {
        if (shared.isEmpty()) return name;
        Map<String, Integer> remaining = new HashMap<>(shared);
        List<String> differences = new ArrayList<>();
        for (String part : parts) {
            int count = remaining.getOrDefault(part, 0);
            if (count > 0) remaining.put(part, count - 1);
            else differences.add(part);
        }
        return differences.isEmpty() ? name : TextUtils.join(" ", differences);
    }

    private static List<String> split(String name) {
        List<String> parts = new ArrayList<>();
        Matcher matcher = NAME_PART.matcher(name);
        while (matcher.find()) parts.add(matcher.group());
        return parts;
    }

    private static String withoutSize(Episode episode) {
        String description = SIZE_TAG.matcher(episode.getDesc()).replaceAll(" ");
        String name = SIZE_TAG.matcher(episode.getName()).replaceAll(" ");
        return description.concat(name).trim();
    }

    private static String originalLabel(Episode episode) {
        return episode.getDesc().concat(episode.getName());
    }
}
