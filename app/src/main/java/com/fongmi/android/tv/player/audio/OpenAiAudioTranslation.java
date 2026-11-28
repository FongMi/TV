package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Map;

import okhttp3.Request;
import okhttp3.WebSocket;

final class OpenAiAudioTranslation implements AudioTranslationProtocol {

    private static final String URL = "wss://api.openai.com/v1/realtime/translations?model=gpt-realtime-translate";
    private final String key;
    private final String targetLanguage;

    OpenAiAudioTranslation(String key, String targetLanguage) {
        this.key = key;
        this.targetLanguage = targetLanguage;
    }

    @Override
    public int sampleRate() {
        return 24_000;
    }

    @Override
    public Request request() {
        return new Request.Builder().url(URL).header("Authorization", "Bearer " + key).build();
    }

    @Override
    public boolean start(WebSocket socket) {
        var audio = Map.of("output", Map.of("language", targetLanguage));
        return socket.send(TranslationMessages.encode(Map.of("type", "session.update", "session", Map.of("audio", audio))));
    }

    @Override
    public boolean sendAudio(WebSocket socket, byte[] pcm) {
        return socket.send(TranslationMessages.encode(Map.of("type", "session.input_audio_buffer.append", "audio", TranslationMessages.encodeAudio(pcm))));
    }

    @Override
    public boolean finishAudio(WebSocket socket) {
        return socket.send("{\"type\":\"session.close\"}");
    }

    @Nullable
    @Override
    public Event read(String message) {
        JsonObject event = JsonParser.parseString(message).getAsJsonObject();
        return switch (TranslationMessages.text(event, "type")) {
            case "session.updated" -> new Event(Type.READY);
            case "session.output_transcript.delta" -> new Event(Type.APPEND, TranslationMessages.text(event, "delta"), 0, -1,
                    TranslationMessages.number(event, "elapsed_ms", -1));
            case "error" -> new Event(errorType(event));
            case "session.closed" -> new Event(Type.FINISHED);
            default -> null;
        };
    }

    private static Type errorType(JsonObject event) {
        JsonObject error = TranslationMessages.object(event, "error");
        if (error == null) return Type.FAILED;
        return switch (TranslationMessages.text(error, "code")) {
            case "rate_limit_exceeded", "insufficient_quota" -> Type.LIMIT;
            case "invalid_api_key", "insufficient_permissions" -> Type.ACCESS;
            default -> Type.FAILED;
        };
    }
}
