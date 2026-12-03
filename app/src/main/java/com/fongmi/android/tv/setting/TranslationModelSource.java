package com.fongmi.android.tv.setting;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okio.BufferedSource;

final class TranslationModelSource {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 6;
    private static final int MAX_BYTES = 512 * 1024;
    private static final Pattern MODEL = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9_.:-]{0,127}");
    private static final Pattern CLOUDFLARE_MODEL = Pattern.compile("@cf/[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}/[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}");
    private static final Pattern OPENAI_REASONING_MODEL = Pattern.compile("o[1-9](?:-.*)?");
    private static final Pattern SPECIALTY = Pattern.compile("(?:^|[-.])(?:audio|realtime|transcribe|tts|image|search|codex|moderation|live|robotics|embedding)(?:[-.]|$)");

    private TranslationModelSource() {
    }

    @Nullable
    static HttpUrl url(Config config) {
        HttpUrl url = config.getUrl();
        if (url == null || !url.isHttps() || url.port() != 443) return null;
        if (config.service() != Service.INDEX_TRANSLATE && config.key().isEmpty()) return null;
        if (config.key().chars().anyMatch(value -> value <= 32 || value >= 127)) return null;
        if (!url.username().isEmpty() || !url.password().isEmpty() || url.query() != null || url.fragment() != null) return null;
        HttpUrl official = HttpUrl.get(config.getDefaultEndpoint());
        if (!url.host().equals(official.host())) return null;
        return switch (config.service()) {
            case CLOUDFLARE -> cloudflareSearch(url);
            case OPENAI, DEEPSEEK, DOUBAO, INDEX_TRANSLATE -> official.newBuilder().addPathSegment("models").build();
            case GEMINI -> official.newBuilder().addPathSegment("models").addQueryParameter("pageSize", String.valueOf(PAGE_SIZE)).build();
            case CLAUDE -> official.newBuilder().addPathSegment("models").addQueryParameter("limit", String.valueOf(PAGE_SIZE)).build();
            default -> null;
        };
    }

    private static HttpUrl cloudflareSearch(HttpUrl url) {
        return url.newBuilder().addPathSegments("models/search").addQueryParameter("format", "openrouter").addQueryParameter("task", "Text Generation")
                .addQueryParameter("hide_experimental", "true").addQueryParameter("per_page", String.valueOf(PAGE_SIZE)).build();
    }

    static Request request(Config config, HttpUrl url) {
        Request.Builder request = new Request.Builder().url(url);
        return switch (config.service()) {
            case INDEX_TRANSLATE -> request.build();
            case GEMINI -> request.header("x-goog-api-key", config.key()).build();
            case CLAUDE -> request.header("x-api-key", config.key()).header("anthropic-version", "2026-10-21").build();
            default -> request.header("Authorization", "Bearer " + config.key()).build();
        };
    }

    static List<String> fetch(Call.Factory calls, Config config, HttpUrl url) throws IOException, JSONException {
        LinkedHashSet<String> models = new LinkedHashSet<>();
        HttpUrl current = url;
        for (int page = 1; page <= MAX_PAGES && current != null; page++) {
            JSONObject content = read(calls, request(config, current));
            JSONArray items = items(config.service(), content);
            addPage(models, config.service(), items);
            current = next(config.service(), url, content, items.length(), page);
        }
        if (current != null) throw new IOException("Model list exceeds page limit");
        return List.copyOf(models);
    }

    private static void addPage(LinkedHashSet<String> models, Service service, JSONArray items) throws JSONException {
        for (int i = 0; i < items.length(); i++) addModel(models, service, items.getJSONObject(i));
    }

    private static JSONObject read(Call.Factory calls, Request request) throws IOException, JSONException {
        try (Response response = calls.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new IOException("Model list HTTP " + response.code());
            BufferedSource source = response.body().source();
            if (source.request(MAX_BYTES + 1L)) throw new IOException("Model list is too large");
            return new JSONObject(source.readUtf8());
        }
    }

    private static JSONArray items(Service service, JSONObject content) throws JSONException {
        if (service == Service.CLOUDFLARE) return cloudflareItems(content);
        return content.getJSONArray(service == Service.GEMINI ? "models" : "data");
    }

    private static JSONArray cloudflareItems(JSONObject content) throws JSONException {
        if (content.has("success") && !content.getBoolean("success")) throw new JSONException("Model search failed");
        JSONArray data = content.optJSONArray("data");
        if (data != null) return data;
        JSONObject result = content.optJSONObject("result");
        return result == null ? content.getJSONArray("result") : result.getJSONArray("data");
    }

    private static void addModel(LinkedHashSet<String> models, Service service, JSONObject item) {
        Object value = item.opt(service == Service.GEMINI ? "name" : "id");
        if (!(value instanceof String id)) return;
        if (service == Service.GEMINI && id.startsWith("models/")) id = id.substring("models/".length());
        if (pattern(service).matcher(id).matches() && supportsText(service, id, item)) models.add(id);
    }

    private static Pattern pattern(Service service) {
        return service == Service.CLOUDFLARE ? CLOUDFLARE_MODEL : MODEL;
    }

    static boolean isCloudflareModel(String model) {
        return CLOUDFLARE_MODEL.matcher(model).matches();
    }

    private static boolean supportsText(Service service, String id, JSONObject item) {
        return switch (service) {
            case OPENAI -> (id.startsWith("gpt-") || OPENAI_REASONING_MODEL.matcher(id).matches()) && !SPECIALTY.matcher(id).find();
            case GEMINI -> id.startsWith("gemini-") && contains(item.optJSONArray("supportedGenerationMethods"), "generateContent") && !SPECIALTY.matcher(id).find();
            case CLAUDE -> "active".equals(item.optString("lifecycle", "active"));
            case DEEPSEEK -> hasText(item);
            case DOUBAO -> hasText(item.optJSONObject("modalities"));
            case INDEX_TRANSLATE -> id.startsWith("Index-Translate-") && hasText(item);
            case CLOUDFLARE -> supportsCloudflareJson(item);
            default -> false;
        };
    }

    private static boolean supportsCloudflareJson(JSONObject item) {
        JSONObject architecture = item.optJSONObject("architecture");
        JSONObject modalities = architecture == null ? item : architecture;
        if (!contains(modalities.optJSONArray("input_modalities"), "text") || !contains(modalities.optJSONArray("output_modalities"), "text")) return false;
        JSONArray features = item.optJSONArray("supported_features");
        return contains(features, "json_mode") || contains(features, "response_format") || contains(item.optJSONArray("supported_parameters"), "response_format");
    }

    private static boolean hasText(@Nullable JSONObject modalities) {
        if (modalities == null) return true;
        JSONArray input = modalities.optJSONArray("input_modalities");
        JSONArray output = modalities.optJSONArray("output_modalities");
        return (input == null || contains(input, "text")) && (output == null || contains(output, "text"));
    }

    private static boolean contains(@Nullable JSONArray items, String value) {
        if (items == null) return false;
        for (int i = 0; i < items.length(); i++) if (value.equals(items.optString(i))) return true;
        return false;
    }

    @Nullable
    private static HttpUrl next(Service service, HttpUrl first, JSONObject content, int count, int page) throws JSONException {
        String token = switch (service) {
            case GEMINI -> content.optString("nextPageToken");
            case CLAUDE -> content.optBoolean("has_more") ? content.getString("last_id") : "";
            default -> "";
        };
        if (!token.isEmpty()) return first.newBuilder().addQueryParameter(service == Service.GEMINI ? "pageToken" : "after_id", token).build();
        if (service != Service.CLOUDFLARE) return null;
        JSONObject info = content.optJSONObject("result_info");
        int pages = info == null ? 0 : info.optInt("total_pages");
        return (pages > 0 ? page < pages : count == PAGE_SIZE) ? first.newBuilder().addQueryParameter("page", String.valueOf(page + 1)).build() : null;
    }
}
