package com.fongmi.android.tv.setting.chatgpt;

import android.util.Log;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.github.catvod.net.OkHttp;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

import okhttp3.Call;
import okhttp3.Dispatcher;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class ChatGptAccount {

    private static final String TAG = "ChatGptAuth";
    private static final String OAUTH = ChatGptSignIn.ISSUER + "/api/accounts/oauth/";
    public static final String USAGE_URL = "https://chatgpt.com/settings/usage";
    private static final Gson GSON = new Gson();
    private static final Set<String> INVALID_REFRESH_CODES = Set.of("invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused");
    private final OkHttpClient http;
    private final ChatGptCredentialStore store;
    private volatile State state;
    private boolean persisted;

    private static final class Holder {
        static final ChatGptAccount INSTANCE = new ChatGptAccount();
    }

    public record Profile(String clientId, String label) {
    }

    @Keep
    private record Token(String access, String refresh, String identity, long expiry) {
    }

    @Keep
    private record Registration(String subject, String email, boolean declined, @Nullable Token token) {
        Registration withoutToken() {
            return new Registration(subject, email, declined, null);
        }
    }

    @Keep
    private record State(String hostId, @Nullable String activeId, Map<String, Registration> registrations) {
    }

    private ChatGptAccount() {
        this(new ChatGptCredentialStore(new File(App.get().getNoBackupFilesDir(), "chatgpt-translation")),
                OkHttp.noRedirectBuilder().dispatcher(new Dispatcher()).callTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(false).build());
    }

    ChatGptAccount(ChatGptCredentialStore store, OkHttpClient http) {
        this.store = store;
        this.http = http;
        state = load();
    }

    public static ChatGptAccount get() {
        return Holder.INSTANCE;
    }

    private State load() {
        try {
            State saved = GSON.fromJson(store.read(), State.class);
            if (saved != null && saved.hostId() != null && saved.registrations() != null) {
                persisted = true;
                return saved;
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return new State("urn:uuid:" + UUID.randomUUID(), null, Map.of());
    }

    @Nullable
    public Profile active() {
        State current = state;
        if (current.activeId() == null) return null;
        Registration registration = current.registrations().get(current.activeId());
        return registration == null || registration.token() == null ? null : profile(current, current.activeId(), registration);
    }

    public List<Profile> profiles() {
        State current = state;
        return current.registrations().entrySet().stream().map(entry -> profile(current, entry.getKey(), entry.getValue())).toList();
    }

    private static Profile profile(State current, String clientId, Registration registration) {
        String label = registration.email().isBlank() ? "ChatGPT" : registration.email();
        boolean duplicate = current.registrations().values().stream().filter(item -> item.email().equals(registration.email())).count() > 1;
        if (duplicate) label += " (" + clientId.substring(Math.max(0, clientId.length() - 8)) + ")";
        return new Profile(clientId, label);
    }

    public synchronized ChatGptSignIn begin(@Nullable String clientId) throws IOException {
        if (state.activeId() != null) throw new IOException("Another ChatGPT account is active");
        Registration saved = clientId == null ? null : state.registrations().get(clientId);
        if (clientId != null && saved == null) throw new NotConnectedException();
        if (!persisted) save(state);
        return new ChatGptSignIn(state.hostId(), clientId, saved != null && saved.declined());
    }

    public void complete(ChatGptSignIn attempt) throws IOException {
        try {
            completeSignIn(attempt);
            Log.i(TAG, "stage=sign_in outcome=connected");
        } catch (IOException e) {
            Log.w(TAG, "stage=sign_in outcome=" + signInOutcome(attempt, e));
            throw e;
        }
    }

    private static String signInOutcome(ChatGptSignIn attempt, IOException error) {
        if (error instanceof ChatGptSignIn.DeniedException) return "denied";
        if (error instanceof PermissionException) return "permission_missing";
        if (attempt.isClosed()) return "cancelled";
        if (error instanceof SocketTimeoutException) return "timeout";
        return "failed";
    }

    private void completeSignIn(ChatGptSignIn attempt) throws IOException {
        ChatGptSignIn.Code code = attempt.awaitCode();
        FormBody form = tokenForm("authorization_code", code.clientId()).add("code", code.value())
                .add("code_verifier", attempt.verifier()).add("redirect_uri", attempt.redirect()).build();
        JsonObject result = request(attempt.track(http.newCall(post("token", form))), "token_exchange");
        String idToken = ChatGptIdentity.field(result, "id_token");
        Request keys = new Request.Builder().url(ChatGptSignIn.ISSUER + "/.well-known/jwks.json").build();
        JsonObject jwks = request(attempt.track(http.newCall(keys)), "identity_keys");
        ChatGptIdentity identity = ChatGptIdentity.verify(idToken, jwks, code.clientId(), attempt.nonce(), System.currentTimeMillis());
        boolean allowed = hasPlanPermission(result);
        Token token = allowed ? readToken(result, idToken) : null;
        synchronized (this) {
            if (attempt.isClosed() || state.activeId() != null) throw new IOException("ChatGPT sign-in closed");
            Registration saved = state.registrations().get(code.clientId());
            if (saved != null && !identity.subject().equals(saved.subject())) throw new IOException("Unexpected ChatGPT account");
            update(code.clientId(), new Registration(identity.subject(), identity.email(), !allowed, token), allowed ? code.clientId() : null);
        }
        if (!allowed) throw new PermissionException();
    }

    public synchronized String accessToken(String clientId, UnaryOperator<Call> track) throws IOException {
        Registration registration = activeRegistration(clientId);
        Token token = registration.token();
        if (token.expiry() - System.currentTimeMillis() > TimeUnit.MINUTES.toMillis(1)) return token.access();
        return refresh(clientId, registration, token, track);
    }

    private String refresh(String clientId, Registration registration, Token previous, UnaryOperator<Call> track) throws IOException {
        FormBody form = tokenForm("refresh_token", clientId).add("refresh_token", previous.refresh()).build();
        JsonObject result;
        try {
            result = request(track.apply(http.newCall(post("token", form))), "token_refresh");
        } catch (OAuthException e) {
            if (INVALID_REFRESH_CODES.contains(e.code)) {
                update(clientId, registration.withoutToken(), null);
                Log.w(TAG, "stage=token_refresh outcome=sign_in_required");
                throw new NotConnectedException();
            }
            throw e;
        }
        if (!hasPlanPermission(result)) {
            update(clientId, new Registration(registration.subject(), registration.email(), true, null), null);
            Log.w(TAG, "stage=token_refresh outcome=permission_missing");
            throw new NotConnectedException();
        }
        Token token = readToken(result, previous.identity());
        update(clientId, new Registration(registration.subject(), registration.email(), false, token), clientId);
        Log.i(TAG, "stage=token_refresh outcome=refreshed");
        return token.access();
    }

    public synchronized void expireAccessToken(String clientId, String accessToken) throws IOException {
        if (!clientId.equals(state.activeId())) return;
        Registration registration = activeRegistration(clientId);
        Token token = registration.token();
        if (!token.access().equals(accessToken) || token.expiry() == 0) return;
        Token expired = new Token(token.access(), token.refresh(), token.identity(), 0);
        update(clientId, new Registration(registration.subject(), registration.email(), false, expired), clientId);
    }

    public synchronized boolean signOut(String clientId) throws IOException {
        Registration registration = activeRegistration(clientId);
        boolean revoked = revoke(clientId, registration.token().refresh());
        update(clientId, registration.withoutToken(), null);
        Log.i(TAG, "stage=sign_out outcome=" + (revoked ? "revoked" : "signed_out_locally"));
        return revoked;
    }

    private boolean revoke(String clientId, String token) {
        FormBody form = new FormBody.Builder().add("client_id", clientId).add("token", token).add("token_type_hint", "refresh_token").build();
        try (Response response = http.newCall(post("revoke", form)).execute()) {
            if (response.code() != 200) Log.w(TAG, "stage=token_revoke http=" + response.code());
            return response.code() == 200;
        } catch (IOException e) {
            Log.w(TAG, "stage=token_revoke outcome=network_failure");
            return false;
        }
    }

    private Registration activeRegistration(String clientId) throws NotConnectedException {
        Registration registration = state.registrations().get(clientId);
        if (!clientId.equals(state.activeId()) || registration == null || registration.token() == null) throw new NotConnectedException();
        return registration;
    }

    private void update(String clientId, Registration registration, @Nullable String activeId) throws IOException {
        Map<String, Registration> registrations = new LinkedHashMap<>(state.registrations());
        registrations.put(clientId, registration);
        save(new State(state.hostId(), activeId, registrations));
    }

    private void save(State value) throws IOException {
        store.write(GSON.toJson(value));
        state = value;
        persisted = true;
    }

    private static FormBody.Builder tokenForm(String grant, String clientId) {
        return new FormBody.Builder().add("grant_type", grant).add("client_id", clientId).add("resource", ChatGptSignIn.RESOURCE);
    }

    private static Request post(String path, FormBody form) {
        return new Request.Builder().url(OAUTH + path).post(form).build();
    }

    private static JsonObject request(Call call, String stage) throws IOException {
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) Log.w(TAG, "stage=" + stage + " http=" + response.code());
            String body = Objects.requireNonNull(response.body()).string();
            if (!response.isSuccessful()) throw new OAuthException(response.code(), errorCode(body));
            return JsonParser.parseString(body).getAsJsonObject();
        } catch (IOException e) {
            if (!(e instanceof OAuthException)) Log.w(TAG, "stage=" + stage + " outcome=io_failure");
            throw e;
        } catch (RuntimeException e) {
            Log.w(TAG, "stage=" + stage + " outcome=invalid_response");
            throw new IOException("Invalid ChatGPT account response");
        }
    }

    private static String errorCode(String body) {
        try {
            return ChatGptIdentity.field(JsonParser.parseString(body).getAsJsonObject(), "error");
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static boolean hasPlanPermission(JsonObject result) {
        String[] scopes = ChatGptIdentity.field(result, "scope").split("\\s+");
        return List.of(scopes).contains(ChatGptSignIn.PLAN_SCOPE);
    }

    private static Token readToken(JsonObject result, String identity) throws IOException {
        String access = ChatGptIdentity.field(result, "access_token");
        String refresh = ChatGptIdentity.field(result, "refresh_token");
        try {
            long seconds = result.get("expires_in").getAsLong();
            if (access.isBlank() || refresh.isBlank() || !("Bearer".equalsIgnoreCase(ChatGptIdentity.field(result, "token_type"))) || seconds <= 0 || seconds > TimeUnit.DAYS.toSeconds(1)) throw new IllegalArgumentException();
            return new Token(access, refresh, identity, System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(seconds));
        } catch (RuntimeException e) {
            throw new IOException("Invalid ChatGPT credentials");
        }
    }

    private static final class OAuthException extends IOException {
        private final String code;

        OAuthException(int status, String code) {
            super("ChatGPT authorization HTTP " + status);
            this.code = code;
        }
    }

    public static final class PermissionException extends IOException {
    }

    public static final class NotConnectedException extends IOException {
    }
}
