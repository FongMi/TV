package com.github.catvod.utils;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Patch: strip injected ad segments from HLS media playlists.
 * Pirate streams often splice 3rd-party (gambling/porn) segments into the m3u8.
 * Heuristic: keep only segments from the dominant host; drop foreign segments
 * with their tags; drop discontinuity tags adjacent to dropped blocks.
 */
public class M3U8 {

    public static String filter(String content) {
        try {
            if (content == null || !content.contains("#EXTINF")) return content;
            String[] lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n");
            List<Object> items = new ArrayList<>(); // String (tag line) or List<String> (entry: EXTINF...url)
            List<String> entry = null;
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("#EXTINF")) {
                    entry = new ArrayList<>();
                    entry.add(line);
                    items.add(entry);
                } else if (entry != null && entry.get(entry.size() - 1).startsWith("#")) {
                    entry.add(line); // tags between EXTINF and url belong to the entry
                } else if (!line.startsWith("#")) {
                    if (entry != null && entry.size() > 1) entry = null; // entry already closed, stray url
                    if (entry != null) {
                        entry.add(line);
                        entry = null;
                    } else {
                        items.add(line); // stray url without EXTINF, keep as-is
                    }
                } else {
                    items.add(line); // standalone tag
                }
            }
            // resolve hosts of entries
            int dropped = 0;
            Map<String, Integer> hosts = new HashMap<>();
            List<String> entryHosts = new ArrayList<>();
            for (Object obj : items) {
                if (obj instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<String> e = (List<String>) obj;
                    String host = hostOf(e.get(e.size() - 1));
                    entryHosts.add(host);
                    if (host != null) hosts.put(host, hosts.getOrDefault(host, 0) + 1);
                }
            }
            String dominant = null;
            int max = 0;
            for (Map.Entry<String, Integer> e : hosts.entrySet()) if (e.getValue() > max) { max = e.getValue(); dominant = e.getKey(); }
            if (dominant == null || entryHosts.size() - max == 0) return content; // nothing foreign
            boolean[] drop = new boolean[items.size()];
            int idx = 0;
            for (Object obj : items) {
                if (obj instanceof List) {
                    String host = entryHosts.get(idx);
                    drop[idx] = host != null && !host.equals(dominant);
                    if (drop[idx]) dropped++;
                    idx++;
                }
            }
            if (dropped == 0) return content;
            StringBuilder sb = new StringBuilder();
            int entryIdx = -1, lastKeptEntry = -1;
            for (int i = 0; i < items.size(); i++) {
                Object obj = items.get(i);
                if (obj instanceof List) {
                    entryIdx++;
                    @SuppressWarnings("unchecked")
                    List<String> e = (List<String>) obj;
                    if (drop[i]) continue;
                    for (String line : e) sb.append(line).append("\n");
                    lastKeptEntry = entryIdx;
                } else {
                    String line = (String) obj;
                    if (line.startsWith("#EXT-X-DISCONTINUITY")) {
                        // drop discontinuities adjacent to removed blocks
                        boolean prevDropped = lastKeptEntry >= 0 && lastKeptEntry != entryIdx && entryIdx > lastKeptEntry;
                        boolean nextDropped = false;
                        int nextEntry = entryIdx + 1;
                        for (int j = i + 1; j < items.size(); j++) {
                            if (items.get(j) instanceof List) { nextDropped = drop[j]; break; }
                        }
                        // prevDropped: some entries before were dropped since last kept one
                        if (prevDropped || nextDropped) continue;
                    }
                    sb.append(line).append("\n");
                }
            }
            return sb.toString();
        } catch (Throwable e) {
            return content;
        }
    }

    private static String hostOf(String url) {
        try {
            if (url.startsWith("http://") || url.startsWith("https://")) return new URI(url).getHost();
            return null; // relative -> same as playlist host
        } catch (Throwable e) {
            return null;
        }
    }
}
