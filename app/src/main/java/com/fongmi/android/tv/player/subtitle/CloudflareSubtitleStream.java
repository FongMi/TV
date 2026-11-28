package com.fongmi.android.tv.player.subtitle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;

import okio.BufferedSource;

final class CloudflareSubtitleStream extends Reader {

    private static final int MAX_BUFFER_LENGTH = 512 * 1024;

    private final BufferedSource source;
    private String text = "";
    private int offset;
    private int textLength;
    private boolean done;

    CloudflareSubtitleStream(BufferedSource source) {
        this.source = source;
    }

    @Override
    public int read(char[] buffer, int start, int length) throws IOException {
        if (start < 0 || length < 0 || length > buffer.length - start) throw new IndexOutOfBoundsException();
        if (length == 0) return 0;
        while (offset == text.length() && !done) {
            String data = readEvent().strip();
            if (data.isEmpty()) continue;
            done = "[DONE]".equals(data);
            if (done) break;
            text = readContent(data);
            textLength += text.length();
            if (textLength > MAX_BUFFER_LENGTH) throw new IOException("Workers AI subtitle translation is too large");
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
            if (data.length() + line.length() - start >= MAX_BUFFER_LENGTH) throw new IOException("Workers AI subtitle event is too large");
            data.append(line, start, line.length()).append('\n');
        }
        throw new IOException("Incomplete Workers AI subtitle stream");
    }

    private static String readContent(String data) throws IOException {
        try {
            JsonObject event = JsonParser.parseString(data).getAsJsonObject();
            if (event.has("error")) throw new IOException("Workers AI subtitle stream failed");
            JsonArray choices = event.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) return "";
            return readDelta(choices.get(0).getAsJsonObject().getAsJsonObject("delta"));
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid Workers AI subtitle stream", malformed);
        }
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
