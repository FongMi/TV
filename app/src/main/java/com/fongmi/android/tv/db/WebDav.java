package com.fongmi.android.tv.db;

import com.github.catvod.utils.Path;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.ByteString;

public final class WebDav {

    private static final int MAX_RETRIES = 3;
    private static final Pattern ETAG = Pattern.compile("(?:W/)?\"[!#-~]*\"");
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final MediaType BINARY = MediaType.get("application/octet-stream");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(180, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build();

    private final BooleanSupplier current;
    private final HttpUrl directory;
    private final String authorization;

    public WebDav(HttpUrl directory, String username, String password) {
        this(directory, username, password, () -> true);
    }

    WebDav(HttpUrl directory, String username, String password, BooleanSupplier current) {
        this.current = current;
        this.directory = directory;
        authorization = username.isEmpty() ? null : Credentials.basic(username, password, StandardCharsets.UTF_8);
    }

    public static HttpUrl directory(String value) {
        HttpUrl url = HttpUrl.parse(value.trim());
        if (url == null || !url.encodedUsername().isEmpty() || !url.encodedPassword().isEmpty() || url.query() != null || url.fragment() != null) return null;
        return url.encodedPath().endsWith("/") ? url : url.newBuilder().addPathSegment("").build();
    }

    void checkUpload() throws IOException {
        HttpUrl probe = file("fongmi-tv-check-" + UUID.randomUUID() + ".json");
        Request check = request(probe).header("If-Match", "*").put(RequestBody.create(ByteString.EMPTY, JSON)).build();
        if (retry(() -> checkUpload(check))) retry(() -> delete(request(probe).delete().build()));
    }

    private boolean checkUpload(Request check) throws IOException {
        try (Response response = CLIENT.newCall(check).execute()) {
            if (response.code() == 412) return false;
            checkWrite(response.code());
            return true;
        }
    }

    Archive read(String name, boolean download) throws IOException {
        return read(name, download, null);
    }

    Archive read(String name, boolean download, String etag) throws IOException {
        Request.Builder request = request(file(name));
        if (etag != null) request.header("If-None-Match", etag);
        Request query = (download ? request.get() : request.head()).build();
        return retry(() -> read(query, download, etag));
    }

    private Archive read(Request request, boolean download, String etag) throws IOException {
        try (Response response = CLIENT.newCall(request).execute()) {
            if (response.code() == 304 && etag != null) return new Archive(null, etag, true);
            if (response.code() == 404) return new Archive(null, null, false);
            if (response.code() != 200) throw new HttpFailure(response.code());
            if (download && response.body().contentLength() > ConfigFolderBackup.MAX_ZIP_BYTES) throw new FileTooLarge();
            File local = download ? ConfigFolderBackup.receive(response.body().byteStream()) : null;
            return new Archive(local, response.header("ETag"), true);
        }
    }

    void write(String name, Archive previous, File local) throws IOException {
        if (previous.exists() && !previous.hasStrongEtag()) throw new MissingEtag();
        HttpUrl destination = file(name);
        retry(() -> {
            upload(destination, previous, local);
            return null;
        });
    }

    private void upload(HttpUrl destination, Archive previous, File local) throws IOException {
        HttpUrl staging = file("fongmi-tv-upload-" + UUID.randomUUID() + ".tmp");
        try {
            write(request(staging).header("If-None-Match", "*").put(RequestBody.create(local, BINARY)).build());
            if (!current.getAsBoolean()) throw new CancellationException();
            Request.Builder move = request(staging).method("MOVE", null)
                    .header("Destination", destination.toString()).header("Overwrite", previous.exists() ? "T" : "F");
            if (previous.exists()) move.header("If", "<" + destination.encodedPath() + "> ([" + previous.etag() + "])");
            write(move.build());
        } catch (IOException | RuntimeException e) {
            try {
                delete(request(staging).delete().build());
            } catch (IOException | RuntimeException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    boolean deleteBackup(String name) throws IOException {
        try (Archive previous = read(name, false)) {
            if (!previous.exists()) return false;
            if (!previous.hasStrongEtag()) throw new MissingEtag();
            Request request = request(file(name)).header("If-Match", previous.etag()).delete().build();
            return retry(() -> delete(request));
        }
    }

    private void write(Request request) throws IOException {
        try (Response response = CLIENT.newCall(request).execute()) {
            checkWrite(response.code());
        }
    }

    private static void checkWrite(int code) throws HttpFailure {
        if (code != 200 && code != 201 && code != 204) throw new HttpFailure(code);
    }

    private boolean delete(Request request) throws IOException {
        try (Response response = CLIENT.newCall(request).execute()) {
            if (response.code() == 404) return false;
            if (response.code() != 200 && response.code() != 204) throw new HttpFailure(response.code());
            return true;
        }
    }

    private <T> T retry(Operation<T> operation) throws IOException {
        for (int attempt = 0; ; attempt++) {
            if (!current.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
            try {
                return operation.run();
            } catch (IOException e) {
                if (attempt == MAX_RETRIES || !retryable(e) || Thread.currentThread().isInterrupted()) throw e;
                waitForRetry(attempt);
            }
        }
    }

    private void waitForRetry(int attempt) {
        if (!current.getAsBoolean()) throw new CancellationException();
        try {
            Thread.sleep(250L << attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
    }

    private static boolean retryable(IOException error) {
        if (error instanceof HttpFailure http) return http.code == 408 || http.code == 500 || http.code == 502 || http.code == 503 || http.code == 504;
        if (error instanceof ProtocolException) return "unexpected end of stream".equals(error.getMessage());
        return error instanceof SocketException || error instanceof UnknownHostException || error instanceof InterruptedIOException || error instanceof EOFException || error.getCause() instanceof EOFException;
    }

    private interface Operation<T> {

        T run() throws IOException;
    }

    private HttpUrl file(String name) {
        return directory.newBuilder().addPathSegment(name).build();
    }

    private Request.Builder request(HttpUrl url) {
        Request.Builder request = new Request.Builder().url(url).header("Accept-Encoding", "identity");
        if (authorization != null) request.header("Authorization", authorization);
        return request;
    }

    record Archive(File file, String etag, boolean exists) implements AutoCloseable {

        Archive {
            if (etag != null && !ETAG.matcher(etag).matches()) etag = null;
        }

        boolean hasStrongEtag() {
            return etag != null && etag.startsWith("\"");
        }

        @Override
        public void close() {
            Path.clear(file);
        }
    }

    static final class MissingEtag extends IOException {}

    static final class FileTooLarge extends IOException {}

    static final class HttpFailure extends IOException {

        final int code;

        HttpFailure(int code) {
            this.code = code;
        }
    }
}
