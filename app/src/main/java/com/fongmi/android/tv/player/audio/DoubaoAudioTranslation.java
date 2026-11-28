package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

import okhttp3.Request;
import okhttp3.WebSocket;
import okio.ByteString;

final class DoubaoAudioTranslation implements AudioTranslationProtocol {

    private static final String URL = "wss://openspeech.bytedance.com/api/v4/ast/v2/translate";
    private static final String RESOURCE = "volc.service_type.10053";
    private static final int START_SESSION = 100;
    private static final int FINISH_SESSION = 102;
    private static final int TASK_REQUEST = 200;
    private static final int SESSION_STARTED = 150;
    private static final int SESSION_CANCELED = 151;
    private static final int SESSION_FINISHED = 152;
    private static final int SESSION_FAILED = 153;
    private static final int TRANSLATION_START = 653;
    private static final int TRANSLATION_DELTA = 654;
    private static final int TRANSLATION_END = 655;
    private static final int SAMPLE_RATE = 16_000;
    private final String key;
    private final String sourceLanguage;
    private final String targetLanguage;
    private final byte[] metadata;

    DoubaoAudioTranslation(String key, String sourceLanguage, String targetLanguage) {
        this.key = key;
        this.sourceLanguage = sourceLanguage;
        this.targetLanguage = targetLanguage;
        this.metadata = sessionMetadata();
    }

    private static byte[] sessionMetadata() {
        String id = UUID.randomUUID().toString();
        byte[] buffer = new byte[CodedOutputStream.computeStringSize(6, id)];
        CodedOutputStream output = CodedOutputStream.newInstance(buffer);
        try {
            output.writeString(6, id);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return buffer;
    }

    @Override
    public int sampleRate() {
        return SAMPLE_RATE;
    }

    @Override
    public int frameDurationMs() {
        return 80;
    }

    @Override
    public boolean returnsSourceEndTime() {
        return true;
    }

    @Override
    public Request request() {
        return new Request.Builder().url(URL).header("X-Api-Key", key).header("X-Api-Resource-Id", RESOURCE).build();
    }

    @Override
    public boolean start(WebSocket socket) throws IOException {
        return socket.send(packet(START_SESSION, audioFormat(), languages()));
    }

    @Override
    public boolean sendAudio(WebSocket socket, byte[] pcm) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(pcm.length + 4);
        CodedOutputStream audio = CodedOutputStream.newInstance(bytes);
        audio.writeByteArray(14, pcm);
        audio.flush();
        return socket.send(packet(TASK_REQUEST, bytes.toByteArray(), null));
    }

    @Override
    public boolean finishAudio(WebSocket socket) throws IOException {
        return socket.send(packet(FINISH_SESSION, null, null));
    }

    private ByteString packet(int event, @Nullable byte[] audio, @Nullable byte[] request) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(metadata.length + (audio == null ? 0 : audio.length) + 64);
        CodedOutputStream output = CodedOutputStream.newInstance(bytes);
        output.writeByteArray(1, metadata);
        output.writeEnum(2, event);
        if (audio != null) output.writeByteArray(4, audio);
        if (request != null) output.writeByteArray(6, request);
        output.flush();
        return ByteString.of(bytes.toByteArray());
    }

    private static byte[] audioFormat() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CodedOutputStream audio = CodedOutputStream.newInstance(bytes);
        audio.writeString(4, "wav");
        audio.writeString(5, "raw");
        audio.writeInt32(7, SAMPLE_RATE);
        audio.writeInt32(8, 16);
        audio.writeInt32(9, 1);
        audio.flush();
        return bytes.toByteArray();
    }

    private byte[] languages() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CodedOutputStream request = CodedOutputStream.newInstance(bytes);
        request.writeString(1, "s2t");
        request.writeString(2, sourceLanguage);
        request.writeString(3, targetLanguage);
        request.flush();
        return bytes.toByteArray();
    }

    @Nullable
    @Override
    public Event read(ByteString message) throws IOException {
        CodedInputStream reply = CodedInputStream.newInstance(message.asByteBuffer());
        int event = 0;
        String text = "";
        int endTimeMs = -1;
        for (int tag = reply.readTag(); tag != 0; tag = reply.readTag()) {
            switch (tag) {
                case 16 -> event = reply.readEnum();
                case 34 -> text = reply.readStringRequireUtf8();
                case 48 -> endTimeMs = reply.readInt32();
                default -> {
                    if (!reply.skipField(tag)) throw new IOException("Invalid AST response");
                }
            }
        }
        return switch (event) {
            case SESSION_STARTED -> new Event(Type.READY);
            case SESSION_FINISHED -> new Event(Type.FINISHED);
            case SESSION_CANCELED, SESSION_FAILED -> new Event(Type.FAILED, event);
            case TRANSLATION_START -> new Event(Type.NEW_SEGMENT);
            case TRANSLATION_DELTA -> new Event(Type.APPEND, text);
            case TRANSLATION_END -> new Event(Type.FINAL, text, 0, endTimeMs);
            default -> null;
        };
    }
}
