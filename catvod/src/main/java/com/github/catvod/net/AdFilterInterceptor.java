package com.github.catvod.net;

import androidx.annotation.NonNull;

import com.github.catvod.utils.M3U8;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Patch: intercept m3u8 playlist responses and strip injected ad segments.
 * Applied to the global catvod OkHttp client, so all playback (ExoPlayer via
 * OkHttpDataSource) benefits. Non-playlist responses pass through untouched.
 */
public class AdFilterInterceptor implements Interceptor {

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Response response = chain.proceed(chain.request());
        ResponseBody body = response.body();
        if (body == null) return response;
        // gate by URL to avoid buffering big video segment responses
        String url = response.request().url().toString();
        if (!url.contains(".m3u8")) return response;
        // CRITICAL: body.string() consumes and closes the response body. The original code
        // returned the consumed response on pass-through paths, serving an EMPTY playlist to
        // ExoPlayer (0 KB/s forever) and to the speed test (everything "timeout"). Every path
        // that reads the body MUST rebuild it before returning.
        MediaType type = body.contentType() != null ? body.contentType() : MediaType.parse("application/vnd.apple.mpegurl");
        String content = body.string();
        if (!content.startsWith("#EXTM3U")) {
            return response.newBuilder().body(ResponseBody.create(type, content)).build();
        }
        String filtered = M3U8.filter(content);
        return response.newBuilder().body(ResponseBody.create(type, filtered)).build();
    }
}
