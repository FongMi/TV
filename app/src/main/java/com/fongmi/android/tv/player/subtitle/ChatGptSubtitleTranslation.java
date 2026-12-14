package com.fongmi.android.tv.player.subtitle;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.setting.chatgpt.ChatGptAccount;
import com.fongmi.android.tv.utils.TranslationRetryAfter;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.Map;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

final class ChatGptSubtitleTranslation implements SubtitleTranslationProvider {

    private static final String API = "https://api.openai.com/v1";
    private static final Gson GSON = new Gson();
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final int MAX_EVENT_LENGTH = 512 * 1024;

    private final Call.Factory http;
    private final ChatGptAccount account;
    private final String clientId;
    private volatile String model;

    ChatGptSubtitleTranslation(Call.Factory http, ChatGptAccount account, String clientId) {
        this.http = http;
        this.account = account;
        this.clientId = clientId;
    }

    @Override
    public Service service() {
        return Service.CHATGPT;
    }

    @Override
    public String translate(String text, String language, TranslationCancellation cancellation) throws IOException {
        cancellation.check();
        try {
            String access = account.accessToken(clientId, cancellation::track);
            cancellation.check();
            String selectedModel = model == null ? selectModel(access, cancellation) : model;
            return translate(access, selectedModel, text, language, cancellation);
        } catch (ChatGptAccount.NotConnectedException e) {
            throw new ConfigurationException();
        }
    }

    private String selectModel(String access, TranslationCancellation cancellation) throws IOException {
        Request request = request("/models", access).build();
        try (Response response = cancellation.track(http.newCall(request)).execute()) {
            return model = readModel(body(response, access).string());
        }
    }

    private String translate(String access, String model, String text, String language, TranslationCancellation cancellation) throws IOException {
        Request request = request("/responses", access).header("Accept", "text/event-stream")
                .post(RequestBody.create(GSON.toJson(responseBody(model, text, language)), JSON)).build();
        try (Response response = cancellation.track(http.newCall(request)).execute()) {
            return readStream(body(response, access).source());
        }
    }

    static Map<String, ?> responseBody(String model, String text, String language) {
        return Map.of("model", model, "store", false, "stream", true, "instructions", SubtitleTranslationServices.instruction(language),
                "input", List.of(Map.of("role", "user", "content", text)));
    }

    private static Request.Builder request(String path, String access) {
        return new Request.Builder().url(API + path).header("Authorization", "Bearer " + access);
    }

    private ResponseBody body(Response response, String access) throws IOException {
        int status = response.code();
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED) {
            account.expireAccessToken(clientId, access);
            throw new ConfigurationException();
        }
        ResponseBody body = response.body();
        if (!response.isSuccessful()) throw serviceError(readError(body), status, TranslationRetryAfter.delayMillis(response.headers()));
        if (body == null) throw new IOException("Missing ChatGPT response");
        return body;
    }

    static String readModel(String body) throws IOException {
        try {
            for (JsonElement element : JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("models")) {
                JsonObject model = element.getAsJsonObject();
                String slug = field(model, "slug");
                if ("list".equals(field(model, "visibility")) && !slug.isEmpty()) return slug;
            }
        } catch (RuntimeException e) {
            throw new IOException("Invalid ChatGPT model catalog");
        }
        throw new ConfigurationException();
    }

    static String readStream(BufferedSource source) throws IOException {
        StringBuilder text = new StringBuilder();
        StringBuilder data = new StringBuilder();
        while (!source.exhausted()) {
            String line = source.readUtf8LineStrict(MAX_EVENT_LENGTH);
            if (line.startsWith("data:")) {
                if (data.length() + line.length() > MAX_EVENT_LENGTH) throw new IOException("ChatGPT stream event is too large");
                if (data.length() > 0) data.append('\n');
                data.append(line.substring(line.startsWith("data: ") ? 6 : 5));
            } else if (line.isEmpty() && data.length() > 0) {
                if (appendEvent(text, data.toString())) return text.toString();
                data.setLength(0);
            }
        }
        throw new IOException("ChatGPT stream ended before completion");
    }

    private static boolean appendEvent(StringBuilder text, String data) throws IOException {
        try {
            JsonObject event = JsonParser.parseString(data).getAsJsonObject();
            return switch (field(event, "type")) {
                case "response.output_text.delta" -> {
                    String delta = field(event, "delta");
                    if (text.length() + delta.length() > MAX_EVENT_LENGTH) throw new IOException("ChatGPT translation is too large");
                    text.append(delta);
                    yield false;
                }
                case "response.completed" -> {
                    if (text.toString().isBlank()) throw new IOException("Empty ChatGPT translation");
                    yield true;
                }
                case "response.failed" -> throw serviceError(errorCode(event.getAsJsonObject("response")), 0, -1);
                case "response.incomplete" -> throw new IOException("Incomplete ChatGPT translation");
                case "error" -> throw serviceError(field(event, "code"), 0, -1);
                default -> false;
            };
        } catch (RuntimeException e) {
            throw new IOException("Invalid ChatGPT stream event");
        }
    }

    private static IOException serviceError(String code, int status, long retryDelayMs) {
        return switch (code) {
            case "subscription_sharing_usage_limit_exceeded" -> new UsageLimitException();
            case "rate_limit_exceeded" -> new RateLimitedException(retryDelayMs, true);
            case "subscription_sharing_user_not_eligible", "subscription_sharing_not_enabled", "chatpass_v2_scope_not_authorized", "chatpass_v2_invalid_authorization_context" -> new PlanUnavailableException();
            default -> switch (status) {
                case HttpURLConnection.HTTP_FORBIDDEN -> new ConfigurationException(Service.CHATGPT);
                case 429 -> new RateLimitedException(retryDelayMs, true);
                default -> new IOException(status == 0 ? "ChatGPT stream failed" : "ChatGPT translation HTTP " + status);
            };
        };
    }

    private static String readError(ResponseBody body) throws IOException {
        if (body == null) return "";
        try {
            return errorCode(JsonParser.parseString(body.string()).getAsJsonObject());
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static String errorCode(JsonObject response) {
        return response == null ? "" : field(response.getAsJsonObject("error"), "code");
    }

    static final class UsageLimitException extends IOException {
    }

    static final class PlanUnavailableException extends IOException {
    }

    private static String field(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
