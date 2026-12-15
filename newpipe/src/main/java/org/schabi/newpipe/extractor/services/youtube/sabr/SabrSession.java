package org.schabi.newpipe.extractor.services.youtube.sabr;

import com.google.protobuf.ByteString;

import org.schabi.newpipe.extractor.services.youtube.protos.video.Sabr;
import org.schabi.newpipe.extractor.services.youtube.stream.Itag;
import org.schabi.newpipe.extractor.services.youtube.stream.SabrData;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class SabrSession {
    public static final int MAX_RESPONSE_BYTES = 64 * 1024 * 1024;
    private static final int MAX_PENDING_RESPONSES = 3;

    private final String videoId;
    private final Sabr.Format audio;
    private final Sabr.Format video;
    private final Sabr.Client client;
    private final ByteString config;
    private final int width;
    private final int height;
    private ByteString continuation;
    private boolean verificationRequired;
    private int pendingResponses;

    public SabrSession(@Nonnull final String videoId,
                       @Nonnull final SabrData data,
                       @Nonnull final Itag audio, @Nonnull final Itag video,
                       final int width, final int height) {
        this.videoId = videoId;
        this.audio = format(audio);
        this.video = format(video);
        this.width = width;
        this.height = height;
        client = Sabr.Client.newBuilder().setId(data.getClientId())
                .setVersion(data.getClientVersion()).build();
        config = ByteString.copyFrom(Base64.getUrlDecoder().decode(data.getUstreamerConfig()));
    }

    private static Sabr.Format format(final Itag itag) {
        final Sabr.Format.Builder builder = Sabr.Format.newBuilder().setItag(itag.id);
        if (itag.lastModifiedTimestamp != null) {
            builder.setLastModified(itag.lastModifiedTimestamp);
        }
        if (itag.xtags != null && !itag.xtags.isEmpty()) {
            builder.setXtags(itag.xtags);
        }
        return builder.build();
    }

    @Nonnull
    public byte[] request(final long positionMs, final boolean initialized) throws IOException {
        checkVerification();
        final Sabr.Playback.Builder state = Sabr.Playback.newBuilder()
                .setPositionMs(positionMs).setPreferredHeight(height).setState(1).setSpeed(1)
                .setAudioBudget(1).setVideoBudget(1);
        final Sabr.Context.Builder context = Sabr.Context.newBuilder().setClient(client);
        if (continuation != null) {
            context.setContinuation(continuation);
        }
        final Sabr.Request.Builder request = Sabr.Request.newBuilder()
                .setAudio(audio).setVideo(video).setConfig(config).setContext(context);
        if (initialized) {
            state.setWidth(width).setHeight(height);
            request.addSelected(audio).addSelected(video).setPositionMs(positionMs);
        }
        return request.setPlayback(state).build().toByteArray();
    }

    @Nonnull
    public Response read(@Nonnull final InputStream body) throws IOException {
        checkVerification();
        final UmpReader reader = new UmpReader(videoId, audio.getItag(), video.getItag());
        reader.read(body);
        if (reader.isVerificationPending()) {
            pendingResponses++;
        }
        verificationRequired = reader.requiresVerification();
        checkVerification();
        return new Response(List.copyOf(reader.segments), reader.redirect, reader.next.getDelayMs(),
                reader.isVerificationPending(),
                reader.next.hasContinuation() ? reader.next.getContinuation() : null);
    }

    public void advance(@Nonnull final Response response) {
        if (!response.verificationPending()) {
            pendingResponses = 0;
        }
        if (response.continuation() != null) {
            continuation = response.continuation();
        }
    }

    private void checkVerification() throws VerificationException {
        if (verificationRequired || pendingResponses >= MAX_PENDING_RESPONSES) {
            throw new VerificationException(verificationRequired);
        }
    }

    public record Segment(int itag, int sequence, int compression, @Nonnull ByteString data) {
    }

    public record Response(@Nonnull List<Segment> segments, @Nullable String redirect,
                           int delayMs, boolean verificationPending,
                           @Nullable ByteString continuation) {
    }

    public static final class VerificationException extends IOException {
        private final boolean required;

        VerificationException(final boolean required) {
            super(required ? "YouTube requires playback verification"
                    : "YouTube playback verification is still pending");
            this.required = required;
        }

        public boolean isRequired() {
            return required;
        }
    }
}
