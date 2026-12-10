package com.fongmi.android.tv.player.subtitle;

import android.util.Log;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.setting.chatgpt.ChatGptAccount;
import com.fongmi.android.tv.utils.TranslationRetryAfter;
import com.github.catvod.net.OkHttp;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Dispatcher;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class SubtitleTranslationServices {

    private static final String TAG = "SubtitleTranslation";
    private static final OkHttpClient HTTP = OkHttp.noRedirectBuilder().dispatcher(new Dispatcher()).callTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(false).build();
    private static final OkHttpClient CHATGPT_HTTP = HTTP.newBuilder().callTimeout(35, TimeUnit.SECONDS).build();
    private static final Map<Service, Call.Factory> CALLS = createCalls();
    private static Selection chatGpt;

    record Selection(SubtitleTranslationProvider provider, String cacheId) {

        boolean canCache() {
            return !(provider instanceof FallbackSubtitleTranslation fallback) || !fallback.usedFallback();
        }
    }

    interface Resolver {

        Selection resolve() throws IOException;
    }

    private SubtitleTranslationServices() {
    }

    static Selection current() throws IOException {
        List<Selection> choices = SubtitleTranslationSetting.getReadyConfigs().stream().map(SubtitleTranslationServices::select).filter(Objects::nonNull).toList();
        if (choices.isEmpty()) throw new SubtitleTranslationProvider.ConfigurationException();
        Selection first = choices.get(0);
        if (choices.size() == 1) return first;
        return new Selection(new FallbackSubtitleTranslation(choices.stream().map(Selection::provider).toList()), first.cacheId());
    }

    @Nullable
    static Selection select(Config config) {
        Service service = config.service();
        return service == Service.CHATGPT ? chatGptSelection() : create(CALLS.get(service), config);
    }

    @Nullable
    private static synchronized Selection chatGptSelection() {
        ChatGptAccount account = ChatGptAccount.get();
        ChatGptAccount.Profile active = account.active();
        if (active == null) {
            chatGpt = null;
            return null;
        }
        String id = active.clientId();
        String cacheId = SubtitleTranslationCache.hash("chatgpt-plan-v1", id);
        if (chatGpt != null && chatGpt.cacheId().equals(cacheId)) return chatGpt;
        chatGpt = new Selection(new ChatGptSubtitleTranslation(CALLS.get(Service.CHATGPT), account, id), cacheId);
        return chatGpt;
    }

    private static Map<Service, Call.Factory> createCalls() {
        EnumMap<Service, Call.Factory> calls = new EnumMap<>(Service.class);
        for (Service service : Service.values()) {
            OkHttpClient client = service == Service.CHATGPT ? CHATGPT_HTTP : HTTP;
            calls.put(service, client.newBuilder().addInterceptor(chain -> logCall(chain, service)).build());
        }
        return Map.copyOf(calls);
    }

    private static Response logCall(Interceptor.Chain chain, Service service) throws IOException {
        long start = System.nanoTime();
        try {
            Response response = chain.proceed(chain.request());
            if (!response.isSuccessful()) Log.w(TAG, requestLog(service, start) + " http=" + response.code());
            else if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, requestLog(service, start) + " http=" + response.code());
            return response;
        } catch (IOException e) {
            String failure = chain.call().isCanceled() ? "cancelled_or_timed_out" : e instanceof InterruptedIOException ? "timeout" : "network";
            Log.w(TAG, requestLog(service, start) + " failure=" + failure);
            throw e;
        }
    }

    private static String requestLog(Service service, long start) {
        return "provider=" + service.name() + " elapsedMs=" + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @Nullable
    static Selection create(Call.Factory calls, Config config) {
        Config resolved = config.withResolvedModel();
        if (resolved.service() == Service.CHATGPT || resolved.validate() != null) return null;
        HttpUrl url = Objects.requireNonNull(resolved.getUrl());
        String cacheId = cacheId(resolved, url);
        if (resolved.service() == Service.CUSTOM) return new Selection(new CustomSubtitleTranslation(calls, resolved), cacheId);
        return new Selection(new ApiProvider(calls, resolved, url), cacheId);
    }

    private record ApiProvider(Call.Factory calls, Config config, HttpUrl endpoint) implements SubtitleTranslationProvider {

        @Override
        public Service service() {
            return config.service();
        }

        @Override
        public String translate(String text, String language, TranslationCancellation cancellation) throws IOException {
            cancellation.check();
            return execute(calls, config, endpoint, SubtitleTranslationApi.request(config, endpoint, text, language), cancellation, null);
        }
    }

    static int errorMessage(Exception error) {
        if (error instanceof CustomServiceException custom) return custom.status == 422 ? R.string.translation_custom_language_unsupported : R.string.translation_custom_endpoint_unavailable;
        if (error instanceof ChatGptSubtitleTranslation.UsageLimitException) return R.string.chatgpt_rate_limit;
        if (error instanceof ChatGptSubtitleTranslation.PlanUnavailableException) return R.string.chatgpt_plan_unavailable;
        if (error instanceof SubtitleTranslationProvider.RateLimitedException) return R.string.content_translation_rate_limited;
        if (error instanceof SubtitleTranslationProvider.ConfigurationException configuration) return configuration.service == Service.CLOUDFLARE ? R.string.translation_cloudflare_authorization : R.string.content_translation_check_settings;
        return R.string.content_translation_failed;
    }

    private static String cacheId(Config config, HttpUrl endpoint) {
        String revision = config.service() == Service.GEMINI || SubtitleTranslationApi.usesResponses(config.service(), endpoint) ? "translation-service-v2" : "translation-service-v1";
        return SubtitleTranslationCache.hash(revision, config.service().name(), endpoint.toString(), config.getModel(), config.key());
    }

    static String translateTimed(Call.Factory calls, Config config, HttpUrl endpoint, String dialogue, String language, int segmentCount, TranslationCancellation cancellation, AudioTranslationRateLimit rateLimit) throws IOException {
        cancellation.check();
        Request request = SubtitleTranslationApi.timedRequest(config, endpoint, dialogue, language, segmentCount, false);
        return execute(calls, config, endpoint, request, cancellation, rateLimit);
    }

    private static String execute(Call.Factory calls, Config config, HttpUrl endpoint, Request request, TranslationCancellation cancellation, @Nullable AudioTranslationRateLimit rateLimit) throws IOException {
        return readResponse(calls, config.service(), request, cancellation, rateLimit, body -> SubtitleTranslationApi.read(config.service(), endpoint, body.string()));
    }

    interface ResponseReader<T> {

        T read(ResponseBody body) throws IOException;
    }

    static <T> T readResponse(Call.Factory calls, Service service, Request request, TranslationCancellation cancellation, ResponseReader<T> reader) throws IOException {
        return readResponse(calls, service, request, cancellation, null, reader);
    }

    static <T> T readResponse(Call.Factory calls, Service service, Request request, TranslationCancellation cancellation, @Nullable AudioTranslationRateLimit rateLimit, ResponseReader<T> reader) throws IOException {
        if (rateLimit != null) rateLimit.check();
        if (service == Service.CUSTOM) checkCustomRateLimit(request.url(), rateLimit);
        try (Response response = cancellation.track(calls.newCall(request)).execute()) {
            int status = response.code();
            if (service == Service.CUSTOM) checkCustomResponse(request.url(), response);
            if (isRateLimited(service, response)) throw rateLimited(service, response, rateLimit);
            if (service.hasKey() && (status == HttpURLConnection.HTTP_UNAUTHORIZED || status == HttpURLConnection.HTTP_FORBIDDEN)) throw new SubtitleTranslationProvider.ConfigurationException(service);
            if (!response.isSuccessful()) throw new HttpException(status);
            return reader.read(response.body());
        }
    }

    private static SubtitleTranslationProvider.RateLimitedException rateLimited(Service service, Response response, @Nullable AudioTranslationRateLimit rateLimit) {
        if (rateLimit == null) return new SubtitleTranslationProvider.RateLimitedException();
        long delay = Math.max(TranslationRetryAfter.delayMillis(response.headers()), SubtitleTranslationApi.retryDelayMillis(service, response));
        return new SubtitleTranslationProvider.RateLimitedException(rateLimit.record(delay));
    }

    private static void checkCustomRateLimit(HttpUrl url, @Nullable AudioTranslationRateLimit rateLimit) throws SubtitleTranslationProvider.RateLimitedException {
        long delay = TranslationRetryAfter.remainingMillis(url);
        if (delay > 0) throw new SubtitleTranslationProvider.RateLimitedException(rateLimit != null && rateLimit.record(delay));
    }

    static boolean isRecoverableWindowFailure(Exception error) {
        if (error instanceof HttpException http) return http.status == 408 || http.status >= 500 && http.status < 600;
        return error instanceof IOException && !(error instanceof SubtitleTranslationProvider.ConfigurationException || error instanceof SubtitleTranslationProvider.RateLimitedException || error instanceof CustomServiceException);
    }

    private static void checkCustomResponse(HttpUrl url, Response response) throws CustomServiceException {
        int status = response.code();
        if (status == 404 || status == 422) throw new CustomServiceException(status);
        if (status == 429) TranslationRetryAfter.record(url, response.headers());
    }

    private static final class CustomServiceException extends IOException {

        private final int status;

        private CustomServiceException(int status) {
            this.status = status;
        }
    }

    static final class HttpException extends IOException {

        final int status;

        private HttpException(int status) {
            super("Translation HTTP " + status);
            this.status = status;
        }
    }

    private static boolean isRateLimited(Service service, Response response) {
        return response.code() == 429 || service == Service.DEEPL && response.code() == 456 || service == Service.GOOGLE_GTX && PublicSubtitleTranslationApi.isGoogleChallenge(response);
    }

    static String instruction(String language) {
        return "Translate the subtitle text into " + Locale.forLanguageTag(language).getDisplayName(Locale.ENGLISH)
                + " (" + language + "). Return only the translation and preserve line breaks.";
    }
}
