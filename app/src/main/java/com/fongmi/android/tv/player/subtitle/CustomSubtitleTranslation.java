package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;

final class CustomSubtitleTranslation implements SubtitleTranslationProvider {

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final int BATCH_SIZE = 16;

    private final Call.Factory calls;
    private final Config config;
    private final String sourceLanguage;
    @Nullable private final AudioTranslationRateLimit rateLimit;

    CustomSubtitleTranslation(Call.Factory calls, Config config) {
        this(calls, config, "", null);
    }

    CustomSubtitleTranslation(Call.Factory calls, Config config, String sourceLanguage, @Nullable AudioTranslationRateLimit rateLimit) {
        this.calls = calls;
        this.config = config;
        this.sourceLanguage = sourceLanguage;
        this.rateLimit = rateLimit;
    }

    @Override
    public Service service() {
        return Service.CUSTOM;
    }

    @Override
    public int batchSize() {
        return BATCH_SIZE;
    }

    @Override
    public String translate(String text, String language, TranslationCancellation cancellation) throws IOException {
        return translateSegments(List.of(text), language, List.of(), cancellation).get(0);
    }

    @Override
    public List<String> translateSegments(List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        List<String> translated = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            List<String> batch = texts.subList(start, Math.min(start + BATCH_SIZE, texts.size()));
            translated.addAll(translateBatch(batch, language, context, cancellation));
        }
        return translated;
    }

    private List<String> translateBatch(List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        cancellation.check();
        Request request = request(config, "translate").post(RequestBody.create(payload(texts, language, context).toString(), JSON)).build();
        return SubtitleTranslationServices.readResponse(calls, Service.CUSTOM, request, cancellation, rateLimit, body -> readTranslations(body.string(), texts.size()));
    }

    static Request.Builder request(Config config, String operation) {
        Request.Builder builder = new Request.Builder().url(Objects.requireNonNull(config.getUrl()).newBuilder().addPathSegment("v1").addPathSegment(operation).build());
        if (!config.key().isEmpty()) builder.header("Authorization", "Bearer " + config.key());
        return builder;
    }

    private JsonObject payload(List<String> texts, String language, List<String> context) {
        JsonObject payload = new JsonObject();
        payload.addProperty("target_language", language);
        if (!sourceLanguage.isEmpty() && !sourceLanguage.equals("auto")) payload.addProperty("source_language", sourceLanguage);
        if (!context.isEmpty()) payload.add("context", recentContext(context));
        payload.add("segments", requestSegments(texts));
        return payload;
    }

    private static JsonArray recentContext(List<String> context) {
        JsonArray previous = new JsonArray();
        for (String text : context.subList(Math.max(0, context.size() - 3), context.size())) previous.add(text);
        return previous;
    }

    private static JsonArray requestSegments(List<String> texts) {
        JsonArray segments = new JsonArray();
        for (int index = 0; index < texts.size(); index++) {
            JsonObject segment = new JsonObject();
            segment.addProperty("id", Integer.toString(index + 1));
            segment.addProperty("text", texts.get(index));
            segments.add(segment);
        }
        return segments;
    }

    private static List<String> readTranslations(String response, int count) throws IOException {
        String[] translations = new String[count];
        try {
            JsonArray segments = JsonParser.parseString(response).getAsJsonObject().getAsJsonArray("segments");
            if (segments == null || segments.size() != count) throw new IOException("Incomplete custom translation");
            for (JsonElement segment : segments) readTranslation(segment.getAsJsonObject(), translations);
        } catch (RuntimeException error) {
            throw new IOException("Invalid custom translation", error);
        }
        return Arrays.asList(translations);
    }

    private static void readTranslation(JsonObject segment, String[] translations) throws IOException {
        String id = text(segment, "id");
        int index = Integer.parseInt(id) - 1;
        if (index < 0 || index >= translations.length || !id.equals(Integer.toString(index + 1)) || translations[index] != null) throw new IOException("Invalid translation ID");
        translations[index] = text(segment, "text");
    }

    static String text(JsonObject object, String name) throws IOException {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank()) throw new IOException("Invalid " + name);
        return value.getAsString();
    }
}
