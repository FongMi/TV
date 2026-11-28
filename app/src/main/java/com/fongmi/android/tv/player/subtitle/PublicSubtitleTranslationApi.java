package com.fongmi.android.tv.player.subtitle;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;

final class PublicSubtitleTranslationApi {

    private static final int MYMEMORY_MAX_BYTES = 500;

    private PublicSubtitleTranslationApi() {
    }

    static Request request(Service service, HttpUrl url, String text, String language) throws IOException {
        return switch (service) {
            case MYMEMORY -> myMemory(url, text, language);
            case GOOGLE_GTX -> google(url, text, language);
            default -> throw new IllegalArgumentException(service.name());
        };
    }

    private static Request myMemory(HttpUrl url, String text, String language) throws IOException {
        if (text.getBytes(StandardCharsets.UTF_8).length > MYMEMORY_MAX_BYTES) throw new IOException("MyMemory subtitle exceeds the request limit");
        HttpUrl query = url.newBuilder().addQueryParameter("q", text).addQueryParameter("langpair", "autodetect|" + language).build();
        return new Request.Builder().url(query).build();
    }

    private static Request google(HttpUrl url, String text, String language) {
        HttpUrl query = url.newBuilder().addQueryParameter("client", "gtx").addQueryParameter("sl", "auto").addQueryParameter("tl", language)
                .addQueryParameter("dt", "t").addQueryParameter("q", text).build();
        return new Request.Builder().url(query).build();
    }

    static String read(Service service, JsonElement response) throws IOException {
        return switch (service) {
            case MYMEMORY -> readMyMemory(response.getAsJsonObject());
            case GOOGLE_GTX -> readGoogle(response);
            default -> throw new IllegalArgumentException(service.name());
        };
    }

    private static String readMyMemory(JsonObject response) throws IOException {
        int status = response.get("responseStatus").getAsInt();
        JsonElement quota = response.get("quotaFinished");
        if (status == 429 || quota != null && !quota.isJsonNull() && quota.getAsBoolean()) throw new SubtitleTranslationProvider.RateLimitedException();
        if (status != 200) throw new IOException("MyMemory status " + status);
        return readString(response.getAsJsonObject("responseData").get("translatedText"));
    }

    private static String readGoogle(JsonElement response) throws IOException {
        StringBuilder text = new StringBuilder();
        for (JsonElement segment : response.getAsJsonArray().get(0).getAsJsonArray()) {
            JsonElement translation = segment.getAsJsonArray().get(0);
            if (!translation.isJsonNull()) text.append(readString(translation));
        }
        return text.toString();
    }

    private static String readString(JsonElement value) throws IOException {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IOException("Invalid translation text");
        return value.getAsString();
    }

    static boolean isGoogleChallenge(Response response) {
        String location = response.header("Location");
        if (!response.isRedirect() || location == null) return false;
        HttpUrl target = response.request().url().resolve(location);
        return target != null && "www.google.com".equals(target.host()) && target.encodedPath().startsWith("/sorry/");
    }
}
