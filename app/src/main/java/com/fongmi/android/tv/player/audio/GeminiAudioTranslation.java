package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import okhttp3.Request;
import okhttp3.WebSocket;
import okio.ByteString;

final class GeminiAudioTranslation implements AudioTranslationProtocol {

    private static final String URL = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
    private final String key;
    private final String targetLanguage;

    GeminiAudioTranslation(String key, String targetLanguage) {
        this.key = key;
        this.targetLanguage = switch (targetLanguage) {
            case "zh-TW" -> "zh-Hant";
            case "zh-CN" -> "zh-Hans";
            default -> targetLanguage;
        };
    }

    @Override
    public int sampleRate() {
        return 16_000;
    }

    @Override
    public int frameDurationMs() {
        return 100;
    }

    @Override
    public boolean acknowledgesFinish() {
        return false;
    }

    @Override
    public Request request() {
        return new Request.Builder().url(URL).header("x-goog-api-key", key).build();
    }

    @Override
    public boolean start(WebSocket socket) {
        return resume(socket, "");
    }

    @Override
    public boolean resume(WebSocket socket, String handle) {
        var translation = Map.of("targetLanguageCode", targetLanguage, "echoTargetLanguage", true);
        var generation = Map.of("responseModalities", List.of("AUDIO"), "translationConfig", translation);
        var setup = Map.of(
                "model", "models/gemini-4-live-translate",
                "outputAudioTranscription", Map.of(),
                "generationConfig", generation,
                "contextWindowCompression", Map.of("slidingWindow", Map.of()),
                "sessionResumption", handle.isEmpty() ? Map.of() : Map.of("handle", handle));
        return socket.send(TranslationMessages.encode(Map.of("setup", setup)));
    }

    @Override
    public boolean sendAudio(WebSocket socket, byte[] pcm) {
        return socket.send(TranslationMessages.encode(Map.of("realtimeInput", Map.of("audio", Map.of(
                "mimeType", "audio/pcm;rate=16000", "data", TranslationMessages.encodeAudio(pcm))))));
    }

    @Override
    public boolean finishAudio(WebSocket socket) {
        return socket.send("{\"realtimeInput\":{\"audioStreamEnd\":true}}");
    }

    @Nullable
    @Override
    public Event read(String message) {
        JsonObject response = JsonParser.parseString(message).getAsJsonObject();
        if (response.has("setupComplete")) return new Event(Type.READY);
        JsonObject goAway = TranslationMessages.object(response, "goAway");
        if (goAway != null) return Event.goAway(Math.max(0, Duration.parse("PT" + TranslationMessages.text(goAway, "timeLeft")).toMillis()));
        JsonObject error = TranslationMessages.object(response, "error");
        if (error != null) {
            int status = TranslationMessages.number(error, "code", 0);
            return new Event(TranslationMessages.error(status), status);
        }
        JsonObject resumption = TranslationMessages.object(response, "sessionResumptionUpdate");
        if (resumption != null) return new Event(Type.RESUMPTION, flag(resumption, "resumable") ? TranslationMessages.text(resumption, "newHandle") : "");
        return readServerContent(TranslationMessages.object(response, "serverContent"));
    }

    @Nullable
    private static Event readServerContent(@Nullable JsonObject content) {
        if (content == null) return null;
        JsonObject transcript = TranslationMessages.object(content, "outputTranscription");
        String text = transcript == null ? "" : TranslationMessages.text(transcript, "text");
        if (!text.isEmpty()) return new Event(Type.APPEND, text);
        return flag(content, "turnComplete") || flag(content, "interrupted") ? new Event(Type.NEW_SEGMENT) : null;
    }

    private static boolean flag(JsonObject content, String key) {
        return content.has(key) && content.get(key).getAsBoolean();
    }

    @Nullable
    @Override
    public Event read(ByteString message) {
        return read(message.utf8());
    }
}
