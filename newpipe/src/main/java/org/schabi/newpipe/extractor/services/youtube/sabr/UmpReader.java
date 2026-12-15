package org.schabi.newpipe.extractor.services.youtube.sabr;

import org.schabi.newpipe.extractor.services.youtube.protos.video.Sabr;

import com.google.protobuf.ByteString;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class UmpReader {
    private static final int MEDIA_HEADER = 20;
    private static final int MEDIA = 21;
    private static final int MEDIA_END = 22;
    private static final int NEXT_REQUEST = 35;
    private static final int REDIRECT = 43;
    private static final int ERROR = 44;
    private static final int RELOAD = 46;
    private static final int PROTECTION = 58;
    private static final int MAX_CONTROL_BYTES = 256 * 1024;

    private final String videoId;
    private final int audio;
    private final int video;
    private final Map<Integer, Part> pending = new HashMap<>();
    private int protection;
    final List<SabrSession.Segment> segments = new ArrayList<>();
    Sabr.NextRequest next = Sabr.NextRequest.getDefaultInstance();
    String redirect;

    UmpReader(final String videoId, final int audio, final int video) {
        this.videoId = videoId;
        this.audio = audio;
        this.video = video;
    }

    int protectionStatus() {
        return protection;
    }

    boolean requiresVerification() {
        return protection == 3;
    }

    boolean isVerificationPending() {
        return protection == 2;
    }

    void read(final InputStream input) throws IOException {
        final DataInputStream body = new DataInputStream(input);
        final byte[] buffer = new byte[8192];
        int remaining = SabrSession.MAX_RESPONSE_BYTES;
        int first;
        while ((first = body.read()) >= 0) {
            final int type = readNumber(first, body);
            final int length = body.readUnsignedByte();
            final int size = readNumber(length, body);
            remaining -= numberSize(first) + numberSize(length);
            if (size < 0 || size > remaining || (type != MEDIA && size > MAX_CONTROL_BYTES)) {
                throw new IOException("Invalid UMP part size");
            }
            remaining -= size;
            if (type == MEDIA) {
                readMedia(body, size, buffer);
            } else {
                final byte[] payload = new byte[size];
                body.readFully(payload);
                readControl(type, payload);
            }
            if (requiresVerification()) {
                return;
            }
        }
        if (!pending.isEmpty()) {
            throw new EOFException("Unfinished SABR segments");
        }
    }

    private static int numberSize(final int first) {
        return first < 128 ? 1 : first < 192 ? 2 : first < 224 ? 3 : first < 240 ? 4 : 5;
    }

    private static int readNumber(final int first, final DataInputStream body) throws IOException {
        final int count = numberSize(first) - 1;
        final int bits = count == 4 ? 0 : 7 - count;
        int value = first & ((1 << bits) - 1);
        for (int i = 0; i < count; i++) {
            value |= body.readUnsignedByte() << (bits + i * 8);
        }
        return value;
    }

    private void readControl(final int type, final byte[] payload) throws IOException {
        switch (type) {
            case MEDIA_HEADER -> start(Sabr.MediaHeader.parseFrom(payload));
            case MEDIA_END -> finish(payload);
            case NEXT_REQUEST -> next = Sabr.NextRequest.parseFrom(payload);
            case REDIRECT -> redirect = Sabr.Redirect.parseFrom(payload).getUrl();
            case ERROR, RELOAD -> throw new IOException("YouTube SABR playback error " + type);
            case PROTECTION -> protection = Sabr.Protection.parseFrom(payload).getStatus();
        }
    }

    private void start(final Sabr.MediaHeader header) throws IOException {
        if (header.hasVideoId() && !videoId.equals(header.getVideoId())) {
            throw new IOException("Mismatched SABR video");
        }
        final int id = header.getId();
        if (id < 0 || id > 255 || pending.putIfAbsent(id, new Part(header)) != null) {
            throw new IOException("Invalid SABR media header");
        }
    }

    private void readMedia(final DataInputStream body, final int size, final byte[] buffer)
            throws IOException {
        if (size == 0) {
            throw new IOException("Missing SABR media ID");
        }
        final Part part = pending.get(body.readUnsignedByte());
        if (part == null) {
            throw new IOException("Missing SABR media header");
        }
        int left = size - 1;
        while (left > 0) {
            final int count = Math.min(buffer.length, left);
            body.readFully(buffer, 0, count);
            part.bytes.write(buffer, 0, count);
            left -= count;
        }
    }

    private void finish(final byte[] payload) throws IOException {
        final Part part = payload.length == 1 ? pending.remove(payload[0] & 255) : null;
        if (part == null || part.bytes.size() == 0) {
            throw new IOException("Invalid SABR segment end");
        }
        final Sabr.MediaHeader header = part.header;
        final int itag = header.hasItag() ? header.getItag() : header.getFormat().getItag();
        if (itag != audio && itag != video) {
            return;
        }
        final int sequence = header.getInitialization() ? 0 : header.getSequence();
        if (!header.getInitialization() && sequence < 1) {
            throw new IOException("Invalid SABR VOD sequence");
        }
        if (header.getCompression() == 0 && header.hasLength()
                && header.getLength() != part.bytes.size()) {
            throw new EOFException("Incomplete SABR segment");
        }
        segments.add(new SabrSession.Segment(itag, sequence, header.getCompression(),
                part.bytes.toByteString()));
    }

    private record Part(Sabr.MediaHeader header, ByteString.Output bytes) {
        Part(final Sabr.MediaHeader header) {
            this(header, ByteString.newOutput(8192));
        }
    }
}
