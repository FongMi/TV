package com.fongmi.android.tv.player.audio;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.utils.TranslationRetryAfter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.Objects;

import okhttp3.Request;
import okhttp3.WebSocket;
import okio.ByteString;

final class CustomRealtimeAudioTranslation implements AudioTranslationProtocol {

    private static final int SAMPLE_RATE = 16_000;
    private static final int FRAME_DURATION_MS = 20;
    private static final int BYTES_PER_MS = SAMPLE_RATE * Short.BYTES / 1_000;

    private final Request request;
    private final String sourceLanguage;
    private final String targetLanguage;
    private volatile long sentBytes;
    private boolean ready;
    private TimedCaption lastCaption;

    CustomRealtimeAudioTranslation(String endpoint, String key, String sourceLanguage, String targetLanguage) {
        var config = new SubtitleTranslationSetting.Config(SubtitleTranslationSetting.Service.CUSTOM, endpoint, key, "");
        Request.Builder request = new Request.Builder().url(Objects.requireNonNull(config.getUrl()).newBuilder()
                .addPathSegments("v1/audio/translate/realtime").build());
        if (!key.isEmpty()) request.header("Authorization", "Bearer " + key);
        this.request = request.build();
        this.sourceLanguage = sourceLanguage;
        this.targetLanguage = targetLanguage;
    }

    @Override
    public int sampleRate() {
        return SAMPLE_RATE;
    }

    @Override
    public int frameDurationMs() {
        return FRAME_DURATION_MS;
    }

    @Override
    public boolean returnsSourceEndTime() {
        return true;
    }

    @Override
    public Request request() {
        return request;
    }

    @Override
    public boolean start(WebSocket socket) {
        JsonObject event = new JsonObject();
        event.addProperty("type", "start");
        if (!sourceLanguage.isEmpty() && !sourceLanguage.equals("auto")) event.addProperty("source_language", sourceLanguage);
        event.addProperty("target_language", targetLanguage);
        return socket.send(event.toString());
    }

    @Override
    public boolean sendAudio(WebSocket socket, byte[] pcm) {
        sentBytes += pcm.length;
        return socket.send(ByteString.of(pcm));
    }

    @Override
    public boolean finishAudio(WebSocket socket) {
        return socket.send("{\"type\":\"finish\"}");
    }

    @Override
    public Event read(String message) throws IOException {
        try {
            JsonObject event = JsonParser.parseString(message).getAsJsonObject();
            return switch (text(event, "type")) {
                case "ready" -> onReady();
                case "caption" -> onCaption(event);
                case "finished" -> onFinished();
                case "error" -> readError(event);
                default -> throw new IOException("Unknown realtime translation event");
            };
        } catch (RuntimeException error) {
            throw new IOException("Invalid realtime translation event", error);
        }
    }

    @Override
    public Event read(ByteString message) throws IOException {
        throw new IOException("Expected a realtime translation text message");
    }

    private Event onReady() throws IOException {
        if (ready) throw new IOException("Duplicate realtime translation ready");
        ready = true;
        return new Event(Type.READY);
    }

    private Event onFinished() throws IOException {
        if (!ready || lastCaption != null && !lastCaption.complete()) throw new IOException("Unfinished realtime translation caption");
        return new Event(Type.FINISHED);
    }

    private Event onCaption(JsonObject event) throws IOException {
        TimedCaption caption = readCaption(event);
        if (!ready || caption.endMs() > sentBytes / BYTES_PER_MS || !follows(caption)) throw new IOException("Invalid realtime translation caption order");
        lastCaption = caption;
        return new Event(caption);
    }

    private boolean follows(TimedCaption caption) {
        if (lastCaption == null) return true;
        if (caption.id().equals(lastCaption.id())) return !lastCaption.complete() && caption.startMs() == lastCaption.startMs() && caption.endMs() >= lastCaption.endMs();
        return lastCaption.complete() && caption.startMs() >= lastCaption.startMs();
    }

    private static TimedCaption readCaption(JsonObject event) throws IOException {
        int start = milliseconds(event, "start_ms");
        int end = milliseconds(event, "end_ms");
        JsonElement complete = event.get("final");
        if (start < 0 || end <= start || complete == null || !complete.isJsonPrimitive() || !complete.getAsJsonPrimitive().isBoolean()) throw new IOException("Invalid realtime translation caption");
        return new TimedCaption(text(event, "id"), start, end, text(event, "text").strip(), complete.getAsBoolean());
    }

    private Event readError(JsonObject event) throws IOException {
        return switch (text(event, "code")) {
            case "unauthorized", "forbidden" -> new Event(Type.ACCESS);
            case "rate_limited" -> readRateLimit(event);
            case "unsupported_language" -> new Event(Type.FAILED, 422);
            default -> new Event(Type.FAILED);
        };
    }

    private Event readRateLimit(JsonObject event) {
        JsonElement delay = event.get("retry_after_seconds");
        if (delay != null && delay.isJsonPrimitive() && delay.getAsJsonPrimitive().isNumber()) {
            long seconds = delay.getAsBigDecimal().longValueExact();
            TranslationRetryAfter.recordDelay(request.url(), seconds);
        }
        return new Event(Type.LIMIT);
    }

    private static String text(JsonObject event, String name) throws IOException {
        JsonElement value = event.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank()) throw new IOException("Invalid " + name);
        return value.getAsString();
    }

    private static int milliseconds(JsonObject event, String name) throws IOException {
        JsonElement value = event.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IOException("Invalid " + name);
        return value.getAsBigDecimal().intValueExact();
    }
}
