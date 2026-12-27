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

import android.os.CancellationSignal;

import androidx.annotation.Nullable;
import androidx.media3.common.util.Util;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

final class FetcherUtil {

    private static final int SEGMENT_DURATION_MS = 60_000;
    static final long MAX_RESPONSE_BYTES = 8L * 1024 * 1024;

    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36";

    static Map<String, String> headers(String origin, String referer) {
        return Map.of("Origin", origin, "Referer", referer, "User-Agent", UA);
    }

    static String md5Hex(String input) throws IOException {
        try {
            return Util.toHexString(MessageDigest.getInstance("MD5").digest(Util.getUtf8Bytes(input)));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("MD5 not available", e);
        }
    }

    static int segmentCount(long durationMs) {
        long count = durationMs / SEGMENT_DURATION_MS;
        if (durationMs % SEGMENT_DURATION_MS != 0) count++;
        return (int) Math.max(1, Math.min(count, Integer.MAX_VALUE));
    }

    static String fetchString(OkHttpClient client, String url, Map<String, String> headers) throws IOException {
        return Util.fromUtf8Bytes(fetchBytes(client, url, headers));
    }

    static byte[] fetchBytes(OkHttpClient client, String url, Map<String, String> headers) throws IOException {
        return fetchBytes(client, url, headers, null);
    }

    static byte[] fetchBytes(OkHttpClient client, String url, Map<String, String> headers, @Nullable CancellationSignal signal) throws IOException {
        Request.Builder requestBuilder = new Request.Builder().url(url);
        for (Map.Entry<String, String> header : headers.entrySet()) requestBuilder.header(header.getKey(), header.getValue());
        try (Response response = execute(client, requestBuilder.build(), signal)) {
            return boundedBody(response).source().readByteArray();
        }
    }

    static Response execute(OkHttpClient client, Request request, @Nullable CancellationSignal signal) throws IOException {
        Call call = client.newCall(request);
        if (signal != null) signal.setOnCancelListener(call::cancel);
        return call.execute();
    }

    static ResponseBody boundedBody(Response response) throws IOException {
        String url = response.request().url().toString();
        if (!response.isSuccessful()) throw new IOException("HTTP " + response.code() + " for " + url);
        ResponseBody body = response.body();
        if (body.contentLength() > MAX_RESPONSE_BYTES) throw new IOException("Danmaku response exceeds limit for " + url);
        BufferedSource source = body.source();
        if (source.request(MAX_RESPONSE_BYTES + 1)) throw new IOException("Danmaku response exceeds limit for " + url);
        return body;
    }
}
