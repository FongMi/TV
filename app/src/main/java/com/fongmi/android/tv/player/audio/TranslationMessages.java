package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Base64;
import java.util.Map;

final class TranslationMessages {

    private static final Gson JSON = new Gson();

    private TranslationMessages() {
    }

    static String encode(Map<String, ?> message) {
        return JSON.toJson(message);
    }

    static String encodeAudio(byte[] pcm) {
        return Base64.getEncoder().encodeToString(pcm);
    }

    @Nullable
    static JsonObject object(JsonObject parent, String key) {
        JsonElement value = parent.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    static String text(JsonObject parent, String key) {
        JsonElement value = parent.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    static int number(JsonObject parent, String key, int fallback) {
        JsonElement value = parent.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsInt() : fallback;
    }

    static AudioTranslationProtocol.Type error(int status) {
        return switch (status) {
            case 401, 403 -> AudioTranslationProtocol.Type.ACCESS;
            case 429, 456 -> AudioTranslationProtocol.Type.LIMIT;
            default -> AudioTranslationProtocol.Type.FAILED;
        };
    }
}
