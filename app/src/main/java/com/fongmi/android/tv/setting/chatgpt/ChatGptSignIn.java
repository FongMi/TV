package com.fongmi.android.tv.setting.chatgpt;

import androidx.annotation.Nullable;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okio.ByteString;
import okio.Okio;

public final class ChatGptSignIn implements Closeable {

    private static final String PATH = "/auth/callback";
    private static final String HOST = "127.0.0.1";
    private static final long TIMEOUT = TimeUnit.MINUTES.toNanos(5);
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String ISSUER = "https://auth.openai.com";
    static final String RESOURCE = "https://api.openai.com/v1";
    static final String PLAN_SCOPE = "chatgpt.tokens.use.direct";
    static final String NEW_CLIENT = "dynamic_agent_client";

    private final ServerSocket listener;
    private final HttpUrl redirect;
    private final HttpUrl authorization;
    private final String state = random();
    private final String nonce = random();
    private final String verifier = random();
    @Nullable private final String clientId;
    @Nullable private Call call;

    record Code(String value, String clientId) {
    }

    ChatGptSignIn(String hostId, @Nullable String clientId, boolean consent) throws IOException {
        this.clientId = clientId;
        listener = new ServerSocket();
        try {
            listener.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), 0));
            redirect = new HttpUrl.Builder().scheme("http").host(HOST).port(listener.getLocalPort()).encodedPath(PATH).build();
            authorization = buildAuthorization(hostId, consent);
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    private HttpUrl buildAuthorization(String hostId, boolean consent) {
        HttpUrl.Builder url = HttpUrl.get(ISSUER + "/api/accounts/authorize").newBuilder()
                .addQueryParameter("client_id", clientId == null ? NEW_CLIENT : clientId)
                .addQueryParameter("ext_agent_host_id", hostId)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("redirect_uri", redirect.toString())
                .addQueryParameter("scope", "openid profile email offline_access resource.invoke " + PLAN_SCOPE)
                .addQueryParameter("resource", RESOURCE)
                .addQueryParameter("state", state)
                .addQueryParameter("nonce", nonce)
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("code_challenge", challenge(verifier));
        if (clientId == null) url.addQueryParameter("agent_name_hint", "影視 TV");
        if (consent) url.addQueryParameter("prompt", "consent");
        return url.build();
    }

    public String url() {
        return authorization.toString();
    }

    String redirect() {
        return redirect.toString();
    }

    String verifier() {
        return verifier;
    }

    boolean isClosed() {
        return listener.isClosed();
    }

    synchronized Call track(Call call) {
        if (isClosed()) call.cancel();
        else this.call = call;
        return call;
    }

    String nonce() {
        return nonce;
    }

    Code awaitCode() throws IOException {
        long deadline = System.nanoTime() + TIMEOUT;
        while (!listener.isClosed()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new SocketTimeoutException("ChatGPT sign-in timed out");
            listener.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            try (Socket socket = listener.accept()) {
                Code code = readCallback(socket);
                if (code != null) return code;
            }
        }
        throw new IOException("ChatGPT sign-in closed");
    }

    @Nullable
    private Code readCallback(Socket socket) throws IOException {
        socket.setSoTimeout(2500);
        HttpUrl callback;
        try {
            String request = Okio.buffer(Okio.source(socket)).readUtf8LineStrict(16384);
            String[] parts = request.split(" ", 3);
            callback = parts.length == 3 && "GET".equals(parts[0]) && parts[1].startsWith(PATH + "?") ? redirect.resolve(parts[1]) : null;
        } catch (IOException e) {
            return null;
        }
        if (callback == null || !PATH.equals(callback.encodedPath()) || !state.equals(parameter(callback, "state"))) {
            respond(socket, false);
            return null;
        }
        if (callback.queryParameterNames().contains("error")) {
            respond(socket, false);
            throw new DeniedException();
        }
        String issued = parameter(callback, "client_id");
        String code = parameter(callback, "code");
        String registration = clientId == null ? issued : clientId;
        if (code == null || registration == null || NEW_CLIENT.equals(registration) || invalidClientId(callback, issued)) {
            respond(socket, false);
            throw new IOException("Invalid ChatGPT authorization callback");
        }
        respond(socket, true);
        return new Code(code, registration);
    }

    private boolean invalidClientId(HttpUrl callback, @Nullable String issued) {
        if (issued == null) return callback.queryParameterNames().contains("client_id");
        return clientId != null && !clientId.equals(issued);
    }

    @Nullable
    private static String parameter(HttpUrl url, String name) {
        var values = url.queryParameterValues(name);
        if (values.size() != 1) return null;
        String value = values.get(0);
        return value == null || value.isEmpty() ? null : value;
    }

    private static void respond(Socket socket, boolean accepted) {
        String body = accepted ? "Continue in the TV app. You can close this page." : "This sign-in request was not accepted. Return to the TV app.";
        try {
            socket.getOutputStream().write(("HTTP/1.1 " + (accepted ? "200 OK" : "400 Bad Request") + "\r\n"
                    + "Content-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n"
                    + "Connection: close\r\nContent-Length: " + body.length() + "\r\n\r\n" + body).getBytes(StandardCharsets.US_ASCII));
        } catch (IOException ignored) {
        }
    }

    private static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return encode(bytes);
    }

    private static String challenge(String verifier) {
        try {
            return encode(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String encode(byte[] bytes) {
        return ByteString.of(bytes).base64Url().replace("=", "");
    }

    @Override
    public synchronized void close() {
        if (call != null) call.cancel();
        call = null;
        try {
            listener.close();
        } catch (IOException ignored) {
        }
    }

    public static final class DeniedException extends IOException {
    }
}
