package com.fongmi.android.tv.player.subtitle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;

import okio.BufferedSource;

final class SubtitleTranslationStream extends Reader {

    private static final int MAX_BUFFER_LENGTH = 512 * 1024;

    private final BufferedSource source;
    private final boolean responses;
    private final String provider;
    private String text = "";
    private int offset;
    private int textLength;
    private boolean done;

    SubtitleTranslationStream(BufferedSource source, boolean responses) {
        this.source = source;
        this.responses = responses;
        provider = responses ? "OpenAI" : "Workers AI";
    }

    @Override
    public int read(char[] buffer, int start, int length) throws IOException {
        if (start < 0 || length < 0 || length > buffer.length - start) throw new IndexOutOfBoundsException();
        if (length == 0) return 0;
        while (offset == text.length() && !done) {
            String data = readEvent().strip();
            if (data.isEmpty()) continue;
            done = !responses && "[DONE]".equals(data);
            if (done) break;
            text = readContent(data);
            textLength += text.length();
            if (textLength > MAX_BUFFER_LENGTH) throw new IOException(provider + " subtitle translation is too large");
            offset = 0;
        }
        if (done) return -1;
        int count = Math.min(length, text.length() - offset);
        text.getChars(offset, offset + count, buffer, start);
        offset += count;
        return count;
    }

    private String readEvent() throws IOException {
        StringBuilder data = new StringBuilder();
        while (!source.exhausted()) {
            String line = source.readUtf8LineStrict(MAX_BUFFER_LENGTH);
            if (line.isEmpty() && data.length() > 0) return data.substring(0, data.length() - 1);
            if (!line.startsWith("data:") && !line.equals("data")) continue;
            int start = Math.min(line.length(), line.startsWith("data: ") ? 6 : 5);
            if (data.length() + line.length() - start >= MAX_BUFFER_LENGTH) throw new IOException(provider + " subtitle event is too large");
            data.append(line, start, line.length()).append('\n');
        }
        throw new IOException("Incomplete " + provider + " subtitle stream");
    }

    private String readContent(String data) throws IOException {
        try {
            JsonObject event = JsonParser.parseString(data).getAsJsonObject();
            return responses ? readOpenAiEvent(event) : readCloudflareEvent(event);
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid " + provider + " subtitle stream", malformed);
        }
    }

    private String readOpenAiEvent(JsonObject event) throws IOException {
        return switch (event.get("type").getAsString()) {
            case "response.output_text.delta" -> readOpenAiDelta(event.get("delta"));
            case "response.completed" -> {
                JsonObject response = event.getAsJsonObject("response");
                if (!"completed".equals(response.get("status").getAsString())) throw new IOException("Incomplete OpenAI subtitle stream");
                done = true;
                yield "";
            }
            case "response.incomplete", "response.refusal.delta", "response.refusal.done" -> throw new IOException("Incomplete OpenAI subtitle stream");
            case "response.failed" -> throw openAiError(event.getAsJsonObject("response").getAsJsonObject("error"));
            case "error" -> throw openAiError(event);
            default -> "";
        };
    }

    private static String readOpenAiDelta(JsonElement delta) throws IOException {
        if (delta == null || !delta.isJsonPrimitive() || !delta.getAsJsonPrimitive().isString()) throw new IOException("Invalid OpenAI subtitle content");
        return delta.getAsString();
    }

    private static IOException openAiError(JsonObject error) {
        JsonElement code = error == null ? null : error.get("code");
        if (code != null && code.isJsonPrimitive() && "rate_limit_exceeded".equals(code.getAsString())) return new SubtitleTranslationProvider.RateLimitedException();
        return new IOException("OpenAI subtitle stream failed");
    }

    private static String readCloudflareEvent(JsonObject event) throws IOException {
        if (event.has("error")) throw new IOException("Workers AI subtitle stream failed");
        JsonArray choices = event.getAsJsonArray("choices");
        if (choices == null || choices.isEmpty()) return "";
        JsonObject choice = choices.get(0).getAsJsonObject();
        SubtitleTranslationApi.checkFinishReason(choice);
        return readDelta(choice.getAsJsonObject("delta"));
    }

    private static String readDelta(JsonObject delta) throws IOException {
        JsonElement content = delta == null ? null : delta.get("content");
        if (content == null || content.isJsonNull()) return "";
        if (!content.isJsonPrimitive() || !content.getAsJsonPrimitive().isString()) throw new IOException("Invalid Workers AI subtitle content");
        return content.getAsString();
    }

    @Override
    public void close() throws IOException {
        source.close();
    }
}
