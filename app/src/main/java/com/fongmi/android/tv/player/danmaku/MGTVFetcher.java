/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */
package com.fongmi.android.tv.player.danmaku;

import android.net.Uri;
import android.os.CancellationSignal;

import androidx.annotation.Nullable;
import androidx.media3.common.util.Util;
import androidx.media3.ui.danmaku.Danmaku;
import androidx.media3.ui.danmaku.fetcher.Fetcher;
import androidx.media3.ui.danmaku.parser.MGTVParser;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;

public final class MGTVFetcher implements Fetcher {

    public static final MGTVFetcher INSTANCE = new MGTVFetcher();

    private static final Pattern RE_URL = Pattern.compile("mgtv\\.com/b/(\\d+)/(\\d+)\\.html");
    private static final Pattern RE_NUXT_BLOCK = Pattern.compile("<script[^>]*>window\\.__NUXT__=([\\s\\S]{1,51200}?)</script>");
    private static final Pattern RE_DURATION_SECONDS = Pattern.compile("(?:\\\"duration\\\"|duration)\\s*:\\s*\\\"(\\d+) min\\\"");
    private static final Pattern RE_DURATION_CLOCK = Pattern.compile("(\\d{1,2}:\\d{2}:\\d{2}|\\d+:\\d{2})");
    private static final String CDN_INFO_URL = "https://galaxy.bz.mgtv.com/getctlbarrage?version=8.1.39&abroad=0&os=10.0&platform=0&deviceid=5408f92e-8772-4f65-a8ec-1699b6764bcb&vid=%s&cid=%s";
    private static final String FALLBACK_SEGMENT_URL = "https://galaxy.bz.mgtv.com/cdn/opbarrage?vid=%s&cid=%s&time=%d";
    private static final Map<String, String> HEADERS = FetcherUtil.headers("https://www.mgtv.com", "https://www.mgtv.com/");

    private MGTVFetcher() {
    }

    static int extractDuration(String html) {
        Matcher durationMatcher = RE_DURATION_SECONDS.matcher(html);
        if (!durationMatcher.find()) return extractClockDuration(html);
        try {
            return Integer.parseInt(durationMatcher.group(1));
        } catch (NumberFormatException e) {
            return extractClockDuration(html);
        }
    }

    private static int extractClockDuration(String html) {
        Matcher nuxtMatcher = RE_NUXT_BLOCK.matcher(html);
        if (!nuxtMatcher.find()) return 0;
        Matcher matcher = RE_DURATION_CLOCK.matcher(nuxtMatcher.group(1));
        return matcher.find() ? parseDurationSec(matcher.group(1)) : 0;
    }

    private static int parseDurationSec(String duration) {
        String[] parts = duration.split(":");
        try {
            if (parts.length == 3) return Integer.parseInt(parts[0]) * 3600 + Integer.parseInt(parts[1]) * 60 + Integer.parseInt(parts[2]);
            return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static List<String> parseCdnBases(String json) {
        JSONObject response;
        try {
            response = new JSONObject(json);
        } catch (JSONException e) {
            return List.of();
        }
        if (response.has("status") && response.optInt("status", -1) != 0) return List.of();
        JSONObject data = response.optJSONObject("data");
        if (data == null) return List.of();
        String cdnList = data.optString("cdn_list", "");
        String version = data.optString("cdn_version", "");
        if (cdnList.isEmpty() || version.isEmpty()) return List.of();
        List<String> bases = new ArrayList<>();
        for (String cdn : cdnList.split(",")) {
            String host = cdn.trim();
            if (host.isEmpty()) continue;
            String base = host.replaceAll("/+$", "") + "/" + version;
            if (!base.startsWith("http")) base = "https://" + base;
            if (base.startsWith("https://")) bases.add(base);
        }
        return bases;
    }

    private static boolean hasNullItems(byte[] data) throws IOException {
        try {
            JSONObject payload = new JSONObject(Util.fromUtf8Bytes(data)).optJSONObject("data");
            return payload != null && payload.has("items") && payload.isNull("items");
        } catch (JSONException e) {
            throw new IOException("Cannot parse MGTV fallback response", e);
        }
    }

    @Override
    public boolean accepts(Uri uri) {
        String host = uri.getHost();
        return host != null && host.endsWith(".mgtv.com");
    }

    @Override
    public Session prepare(Uri uri, OkHttpClient client, long durationMs) throws IOException {
        String url = uri.toString();
        Matcher matcher = RE_URL.matcher(url);
        if (!matcher.find()) throw new IOException("Not an MGTV URL: " + url);
        String cid = matcher.group(1);
        String vid = matcher.group(2);
        long resolvedDurationMs = durationMs;
        if (resolvedDurationMs <= 0) {
            String pageHtml = FetcherUtil.fetchString(client, url, HEADERS);
            int durationSec = extractDuration(pageHtml);
            if (durationSec <= 0) throw new IOException("Cannot extract duration from MGTV page: " + url);
            resolvedDurationMs = durationSec * 1000L;
        }
        return new MGTVSession(vid, cid, FetcherUtil.segmentCount(resolvedDurationMs), getCdnBases(client, vid, cid), client);
    }

    private static List<String> getCdnBases(OkHttpClient client, String vid, String cid) {
        try {
            String url = String.format(Locale.US, CDN_INFO_URL, vid, cid);
            return parseCdnBases(FetcherUtil.fetchString(client, url, HEADERS));
        } catch (IOException e) {
            return List.of();
        }
    }

    private static final class MGTVSession implements Session {

        private final String vid;
        private final String cid;
        private final int segmentCount;
        private final List<String> segmentBaseUrls;
        private final OkHttpClient client;
        private final AtomicBoolean canceled = new AtomicBoolean();

        MGTVSession(String vid, String cid, int segmentCount, List<String> segmentBaseUrls, OkHttpClient client) {
            this.vid = vid;
            this.cid = cid;
            this.segmentCount = segmentCount;
            this.segmentBaseUrls = segmentBaseUrls;
            this.client = client;
        }

        @Override
        public int segmentCount() {
            return segmentCount;
        }

        @Override
        public void cancel() {
            canceled.set(true);
        }

        @Override
        public List<Danmaku> fetchSegment(int segmentNumber) throws IOException {
            return fetchSegment(segmentNumber, new CancellationSignal());
        }

        @Override
        public List<Danmaku> fetchSegment(int segmentNumber, CancellationSignal signal) throws IOException {
            List<String> segmentUrls = new ArrayList<>(segmentBaseUrls.size());
            for (String segmentBaseUrl : segmentBaseUrls) segmentUrls.add(segmentBaseUrl + "/" + (segmentNumber - 1) + ".json");
            boolean fallback = segmentUrls.isEmpty();
            if (fallback) segmentUrls.add(String.format(Locale.US, FALLBACK_SEGMENT_URL, vid, cid, (long) (segmentNumber - 1) * 60_000L));
            return fetchFirstAvailableSegment(segmentUrls, fallback, signal);
        }

        private List<Danmaku> fetchFirstAvailableSegment(List<String> segmentUrls, boolean fallback, CancellationSignal signal) throws IOException {
            @Nullable IOException failure = null;
            for (String segmentUrl : segmentUrls) {
                if (canceled.get() || signal.isCanceled()) throw new IOException("MGTV danmaku segment load canceled");
                try {
                    byte[] data = FetcherUtil.fetchBytes(client, segmentUrl, HEADERS, signal);
                    if (fallback && hasNullItems(data)) throw new IOException("MGTV fallback returned no segment items");
                    return MGTVParser.INSTANCE.parse(new ByteArrayInputStream(data));
                } catch (IOException e) {
                    if (canceled.get() || signal.isCanceled()) throw e;
                    if (failure != null) e.addSuppressed(failure);
                    failure = e;
                }
            }
            if (failure != null) throw failure;
            throw new IOException("No MGTV danmaku segment URL available");
        }
    }
}
