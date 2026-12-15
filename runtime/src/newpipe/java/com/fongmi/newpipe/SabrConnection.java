package com.fongmi.newpipe;

import com.github.catvod.net.NetOptions;
import com.github.catvod.runtime.NewPipeRuntime;
import com.github.catvod.runtime.NewPipeRuntime.Receiver;
import com.github.catvod.runtime.NewPipeRuntime.Segment;
import com.github.catvod.runtime.NewPipeRuntime.VerificationException;
import com.google.protobuf.ByteString;

import org.brotli.dec.BrotliInputStream;
import org.schabi.newpipe.extractor.services.youtube.sabr.SabrSession;
import org.schabi.newpipe.extractor.services.youtube.stream.Itag;
import org.schabi.newpipe.extractor.services.youtube.stream.SabrData;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class SabrConnection implements NewPipeRuntime.Session {

    private static final NetOptions NO_REDIRECT = NetOptions.from("{\"redirect\":0}");

    private final Call.Factory calls;
    private final SabrSession session;
    private final String nonce;
    private HttpUrl url;
    private int number;

    public SabrConnection(Call.Factory calls, String id, String url, SabrData data, Itag audio, Itag video, int width, int height) throws IOException {
        this(calls, id, url, data, audio, video, width, height, null);
    }

    SabrConnection(Call.Factory calls, String id, String url, SabrData data, Itag audio, Itag video, int width, int height, NewPipeRuntime.PoTokenProvider provider) throws IOException {
        this.calls = calls;
        this.session = new SabrSession(id, data, audio, video, width, height, provider == null ? null : provider::poToken);
        this.nonce = data.getContentPlaybackNonce();
        this.url = parseEndpoint(url);
    }

    @Override
    public boolean load(long positionMs, boolean initialized, Receiver receiver) throws IOException {
        try {
            SabrSession.Response response = request(positionMs, initialized);
            if (response.delayMs() < 0 || response.delayMs() > 30000) throw new IOException("Invalid SABR delay");
            HttpUrl next = response.redirect() == null ? url : parseEndpoint(response.redirect());
            boolean progress = receiver.store(decode(response.segments()), response.delayMs());
            session.advance(response);
            url = next;
            session.checkVerification();
            return progress || response.redirect() != null || response.delayMs() > 0 || response.verificationPending();
        } catch (SabrSession.VerificationException e) {
            throw new VerificationException(e.isRequired(), e);
        }
    }

    @Override
    public boolean isVerificationPending() {
        return session.isVerificationPending();
    }

    private HttpUrl parseEndpoint(String value) throws IOException {
        HttpUrl endpoint = HttpUrl.parse(value);
        if (endpoint == null || !endpoint.isHttps() || !endpoint.host().endsWith(".googlevideo.com") || endpoint.port() != 443) throw new IOException("Invalid SABR endpoint");
        return endpoint;
    }

    private HttpUrl endpoint() {
        HttpUrl.Builder builder = url.newBuilder().setQueryParameter("rn", String.valueOf(number++));
        if (url.queryParameter("alr") == null) builder.addQueryParameter("alr", "yes");
        if (url.queryParameter("cpn") == null) builder.addQueryParameter("cpn", nonce);
        return builder.build();
    }

    private SabrSession.Response request(long positionMs, boolean initialized) throws IOException {
        RequestBody body = RequestBody.create(session.request(positionMs, initialized), MediaType.get("application/x-protobuf"));
        Request request = new Request.Builder().url(endpoint()).post(body).tag(NetOptions.class, NO_REDIRECT).header("Accept", "application/vnd.yt-ump").header("Accept-Encoding", "identity").build();
        try (Response response = calls.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new IOException("YouTube SABR HTTP " + response.code());
            MediaType type = response.body().contentType();
            if (type == null || !"vnd.yt-ump".equals(type.subtype())) throw new IOException("Unexpected SABR response");
            return session.read(response.body().byteStream());
        }
    }

    private List<Segment> decode(List<SabrSession.Segment> items) throws IOException {
        List<Segment> segments = new ArrayList<>(items.size());
        int remaining = SabrSession.MAX_RESPONSE_BYTES;
        for (SabrSession.Segment item : items) {
            byte[] data = decode(item, remaining);
            remaining -= data.length;
            segments.add(new Segment(item.itag(), item.sequence(), data));
        }
        return segments;
    }

    private byte[] decode(SabrSession.Segment segment, int remaining) throws IOException {
        if (segment.compression() == 0) {
            if (segment.data().size() > remaining) throw new IOException("Oversized SABR response");
            return segment.data().toByteArray();
        }
        InputStream bytes = segment.data().newInput();
        try (InputStream input = switch (segment.compression()) {
            case 1 -> new GZIPInputStream(bytes);
            case 2 -> new BrotliInputStream(bytes);
            default -> throw new IOException("Unsupported SABR compression");
        }) {
            ByteString.Output output = ByteString.newOutput(8192);
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > remaining) throw new IOException("Oversized SABR response");
                output.write(buffer, 0, count);
            }
            return output.toByteString().toByteArray();
        }
    }
}
