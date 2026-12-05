package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;

import java.io.IOException;

import okhttp3.Request;
import okhttp3.WebSocket;
import okio.ByteString;

interface AudioTranslationProtocol {

    enum Type {
        READY, NEW_SEGMENT, APPEND, UPDATE, FINAL, CAPTION, FINISHED, GO_AWAY, RESUMPTION, FAILED, ACCESS, LIMIT
    }

    record TimedCaption(String id, int startMs, int endMs, String text, boolean complete) {
    }

    record Event(Type type, String text, int code, int sourceEndTimeMs, int streamTimeMs, @Nullable TimedCaption caption, long timeLeftMs) {

        Event(Type type, String text, int code, int sourceEndTimeMs, int streamTimeMs) {
            this(type, text, code, sourceEndTimeMs, streamTimeMs, null, 0);
        }

        Event(TimedCaption caption) {
            this(Type.CAPTION, caption.text(), 0, caption.endMs(), -1, caption, 0);
        }

        Event(Type type, String text, int code, int sourceEndTimeMs) {
            this(type, text, code, sourceEndTimeMs, -1);
        }

        Event(Type type) {
            this(type, "", 0, -1);
        }

        Event(Type type, String text) {
            this(type, text, 0, -1);
        }

        Event(Type type, int code) {
            this(type, "", code, -1);
        }

        static Event goAway(long timeLeftMs) {
            return new Event(Type.GO_AWAY, "", 0, -1, -1, null, timeLeftMs);
        }
    }

    int sampleRate();

    Request request();

    default int frameDurationMs() {
        return 0;
    }

    default boolean returnsSourceEndTime() {
        return false;
    }

    default boolean acknowledgesFinish() {
        return true;
    }

    boolean start(WebSocket socket) throws IOException;

    default boolean resume(WebSocket socket, String handle) throws IOException {
        throw new IOException("Session resumption is unsupported");
    }

    boolean sendAudio(WebSocket socket, byte[] pcm) throws IOException;

    boolean finishAudio(WebSocket socket) throws IOException;

    @Nullable
    default Event read(String message) throws IOException {
        return null;
    }

    @Nullable
    default Event read(ByteString message) throws IOException {
        return null;
    }
}
