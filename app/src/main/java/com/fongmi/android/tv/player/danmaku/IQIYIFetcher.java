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
import androidx.media3.ui.danmaku.Danmaku;
import androidx.media3.ui.danmaku.fetcher.Fetcher;
import androidx.media3.ui.danmaku.parser.IQIYIParser;

import org.brotli.dec.BrotliInputStream;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;

public final class IQIYIFetcher implements Fetcher {

    public static final IQIYIFetcher INSTANCE = new IQIYIFetcher();

    private static final Pattern RE_TVID = Pattern.compile("(?:\"tvId\"|\"tv_id\")\\s*:\\s*\"?(\\d{8,})\"?");
    private static final Pattern RE_DURATION = Pattern.compile("\"videoDuration\"\\s*:\\s*\"?(\\d+)\"?");
    private static final String ACCEL_JS_URL = "https://mesh.if.iqiyi.com/player/lw/lwplay/accelerator.js?apiVer=3";
    private static final String SEGMENT_URL = "https://cmts.iqiyi.com/bullet/%s/%s/%s_60_%d_%s.br";
    private static final Map<String, String> HEADERS = FetcherUtil.headers("https://www.iqiyi.com", "https://www.iqiyi.com/");

    private IQIYIFetcher() {
    }

    private static String resolveLink(String url, OkHttpClient client) throws IOException {
        if (!url.contains("mesh.if.iqiyi.com")) return url;
        String json = FetcherUtil.fetchString(client, url, HEADERS);
        try {
            String link = new JSONObject(json).getJSONObject("data").optString("pageurl_iqiyi_pc", "");
            if (!link.isEmpty()) return link;
        } catch (JSONException e) {
            throw new IOException("Cannot resolve mesh.if.iqiyi.com URL: " + url, e);
        }
        throw new IOException("Cannot resolve mesh.if.iqiyi.com URL: " + url);
    }

    @Nullable
    private static String extractTvid(String javascript) {
        Matcher matcher = RE_TVID.matcher(javascript);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static int extractDuration(String javascript) {
        Matcher matcher = RE_DURATION.matcher(javascript);
        if (!matcher.find()) return 0;
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String generateToken(String tvid, int segmentNumber) throws IOException {
        String input = tvid + "_60_" + segmentNumber + "cbzuw1259a";
        String hex = FetcherUtil.md5Hex(input);
        return hex.substring(hex.length() - 8);
    }

    @Override
    public boolean accepts(Uri uri) {
        String host = uri.getHost();
        return host != null && host.endsWith(".iqiyi.com");
    }

    @Override
    public Session prepare(Uri uri, OkHttpClient client, long durationMs) throws IOException {
        String pageUrl = resolveLink(uri.toString(), client);
        Map<String, String> refHeaders = new HashMap<>(HEADERS);
        refHeaders.put("Referer", pageUrl);
        String acceleratorJavascript = FetcherUtil.fetchString(client, ACCEL_JS_URL, refHeaders);
        String tvid = extractTvid(acceleratorJavascript);
        if (tvid == null) throw new IOException("Cannot extract tvid from iQIYI accelerator.js");
        long resolvedDurationMs = durationMs;
        if (resolvedDurationMs <= 0) {
            int durationSec = extractDuration(acceleratorJavascript);
            if (durationSec <= 0) throw new IOException("Cannot extract duration from iQIYI accelerator.js");
            resolvedDurationMs = durationSec * 1000L;
        }
        int segmentCount = FetcherUtil.segmentCount(resolvedDurationMs);
        return new IQIYISession(tvid, segmentCount, client);
    }

    private record IQIYISession(String tvid, int segmentCount, OkHttpClient client) implements Session {

        @Override
        public List<Danmaku> fetchSegment(int segmentNumber) throws IOException {
            return fetchSegment(segmentNumber, new CancellationSignal());
        }

        @Override
        public List<Danmaku> fetchSegment(int segmentNumber, CancellationSignal signal) throws IOException {
            String dir1 = tvid.substring(tvid.length() - 4, tvid.length() - 2);
            String dir2 = tvid.substring(tvid.length() - 2);
            String token = generateToken(tvid, segmentNumber);
            String segmentUrl = String.format(Locale.US, SEGMENT_URL, dir1, dir2, tvid, segmentNumber, token);
            byte[] data = FetcherUtil.fetchBytes(client, segmentUrl, HEADERS, signal);
            try (BrotliInputStream inputStream = new BrotliInputStream(new ByteArrayInputStream(data))) {
                return IQIYIParser.INSTANCE.parse(inputStream);
            }
        }
    }
}
